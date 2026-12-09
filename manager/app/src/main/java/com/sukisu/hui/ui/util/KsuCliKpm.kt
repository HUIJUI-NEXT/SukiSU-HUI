package com.sukisu.hui.ui.util

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.Parcelable
import android.os.SystemClock
import android.provider.OpenableColumns
import android.system.Os
import android.util.Log
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ShellUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import com.sukisu.hui.BuildConfig
import com.sukisu.hui.Natives
import com.sukisu.hui.R
import com.sukisu.hui.core.tasks.BootKernelVersion
import com.sukisu.hui.core.tasks.ExtractImage
import com.sukisu.hui.core.tasks.ProbeResult
import com.sukisu.hui.core.utils.DataSourceChannel
import com.sukisu.hui.data.registry.DownloadVerificationException
import com.sukisu.hui.data.registry.RegistryDownloadStore
import com.sukisu.hui.data.registry.copyForInstall
import com.sukisu.hui.ksuApp
import com.sukisu.hui.ui.screen.susfs.util.SuSFSConfig
import okhttp3.OkHttpClient
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

private const val TAG = "KsuCliKpm"

internal fun installBootWithKpm(
    bootUri: Uri?, lkm: LkmSelection, ota: Boolean, partition: String?,
    allowShell: Boolean, enableAdb: Boolean, forceBackup: Boolean, blockModules: String,
    spoofRelease: String, spoofVersion: String, kpmBoot: Uri?,
    onStdout: (String) -> Unit, onStderr: (String) -> Unit,
    kpmUndo: Boolean,
): FlashResult {
    fun failIfNeeded(result: FlashResult): Boolean {
        if (result.code != 0) onStderr(result.err)
        return result.code != 0
    }
    if (bootUri == null) {
        if (ota) return FlashResult(1, "Combined KPM installation to the inactive slot is not supported yet; no changes made", false)
        // Do not discover an invalid manual boot only after updating LKM.
        if (kpmBoot != null) {
            try {
                val header = ByteArray(64)
                val input = ksuApp.contentResolver.openInputStream(kpmBoot)
                    ?: error("Cannot open the selected boot.img")
                input.use { java.io.DataInputStream(it).readFully(header) }
                check(String(header, 0, 8, Charsets.US_ASCII) == "ANDROID!" &&
                    ByteBuffer.wrap(header).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(8) > 0) {
                    "Select boot.img containing a kernel, not init_boot.img"
                }
            } catch (e: Exception) {
                return FlashResult(1, e.message ?: "Cannot read manual boot.img", false)
            }
        }
        val lkmResult = installBoot(null, lkm, false, partition, allowShell, enableAdb, forceBackup,
            blockModules, spoofRelease, spoofVersion, onStdout, onStderr, kpmEnabled = false)
        if (failIfNeeded(lkmResult)) return lkmResult
        onStdout("- LKM installation completed. Starting additional KPM operation.")
        if (kpmBoot != null) onStdout("- Manual boot selected: KPM output will be exported, not flashed to the device.")
        val result = patchKpmBoot(kpmBoot, onStdout, onStderr, undo = kpmUndo)
        return result.copy(showReboot = result.code == 0 && lkmResult.showReboot)
    }
    val work = File.createTempFile("lkm-kpm-", ".dir", ksuApp.cacheDir)
    check(work.delete() && work.mkdirs()) { "Cannot create combined patch directory" }
    return try {
        if (kpmBoot == null) {
            val header = ByteArray(64)
            val count = ksuApp.contentResolver.openInputStream(bootUri)?.use { input ->
                java.io.DataInputStream(input).readFully(header)
                header.size
            } ?: 0
            check(count == header.size && String(header, 0, 8, Charsets.US_ASCII) == "ANDROID!" &&
                ByteBuffer.wrap(header).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(8) > 0) {
                "Selected image has no boot kernel. Expand manual boot selection and choose the matching boot.img."
            }
        }
        val lkmResult = installBoot(bootUri, lkm, ota, partition, allowShell, enableAdb, forceBackup,
            blockModules, spoofRelease, spoofVersion, onStdout, onStderr,
            kpmEnabled = false, outputDir = work)
        if (failIfNeeded(lkmResult)) return lkmResult
        val lkmOutput = lkmResult.outputFile ?: File(work, "lkm-patched.img")
        check(lkmOutput.isFile) { "LKM patched image was not produced" }
        check(flashWithIO("chmod 644 ${SuSFSConfig.shellQuote(lkmOutput.absolutePath)}", onStdout, onStderr).isSuccess) {
            "Cannot read LKM output"
        }
        val kpmInput = kpmBoot ?: Uri.fromFile(lkmOutput)
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        check(downloads.exists() || downloads.mkdirs()) { "Cannot create Downloads directory" }
        val finalOutput = File(downloads, "SukiSU_HUI_KPM_boot_${System.currentTimeMillis()}.img")
        val result = patchKpmBoot(kpmInput, onStdout, onStderr, finalOutput, undo = kpmUndo)
        if (kpmBoot != null || result.code != 0) {
            // A separate init_boot/vendor_boot artifact must not disappear
            // when the temporary directory is cleaned up.
            val savedLkm = File(downloads, "SukiSU_HUI_LKM_${System.currentTimeMillis()}.img")
            check(flashWithIO("chmod 644 ${SuSFSConfig.shellQuote(lkmOutput.absolutePath)}", onStdout, onStderr).isSuccess) { "Cannot export LKM output" }
            lkmOutput.copyTo(savedLkm)
            onStdout("- LKM output: ${savedLkm.absolutePath}")
        }
        result
    } catch (e: Exception) {
        val message = e.message ?: "Combined LKM/KPM operation failed"
        onStderr(message)
        FlashResult(1, message, false)
    } finally {
        removeAsRoot(work.absolutePath)
    }
}

// Extension helpers (mirror the feature helpers above). The ksud
// subcommand is `extension <get|set|check|list|...>`.
//
// All probe helpers go through withNewRootShell() rather than the
// shared KsuCli.SHELL, so callers can fan out concurrently without
// racing on a single shell's command queue (each shell accepts
// exactly one command at a time, and libsu's job output is a
// per-shell buffer).

suspend fun getExtensionStatus(extension: String): String = withContext(Dispatchers.IO) {
    val out = withNewRootShell {
        newJob()
            .add("${getKsuDaemonPath()} extension check $extension")
            .to(ArrayList<String>(), null)
            .exec()
            .out
    }
    out.firstOrNull()?.trim().orEmpty()
}

suspend fun getExtensionPersistValue(extension: String): Long? = readExtensionValue("--config $extension")

suspend fun getExtensionValue(extension: String): Long? = readExtensionValue(extension)

private suspend fun readExtensionValue(args: String): Long? = withContext(Dispatchers.IO) {
    val out = withNewRootShell {
        newJob()
            .add("${getKsuDaemonPath()} extension get $args")
            .to(ArrayList<String>(), null)
            .exec()
            .out
    }
    out.firstOrNull { it.trim().startsWith("Value:") }
        ?.substringAfter("Value:")
        ?.trim()
        ?.toLongOrNull()
}

/**
 * Pull the state of every extension in a single `ksud extension list`
 * shell call, then parse the trailing `EXTENSION_LIST_V1 ...` machine
 * block that the kernel-side CLI prints after the human-readable part.
 *
 * ABI 2+ kernels additionally emit `EXTENSION_LIST_V3` rows built from the
 * kernel's handler table. When those are present they are the whole answer:
 * they include handlers this build has no [ExtensionId] for, and they carry
 * every field, so no V1/V2 merge is needed. One shell pays the libksud.so
 * startup + root handshake + teardown cost once per refresh, and the parse
 * is linear in the number of extensions.
 */
suspend fun getExtensionOverview(): Map<String, ExtensionOverviewEntry> = withContext(Dispatchers.IO) {
    val out = withNewRootShell {
        newJob()
            .add("${getKsuDaemonPath()} extension list")
            .to(ArrayList<String>(), null)
            .exec()
            .out
    }
    parseExtensionOverview(out)
}

/**
 * Toggle a sticky extension's value through the kernel.
 *
 * The numeric id comes from the kernel's own handler table, so this works
 * for extensions this manager build has no compiled-in id for; ksud
 * resolves it through KSU_EXTENSION_ENUM before falling back to its static
 * table. Passing the id (rather than the wire name) also keeps an
 * unknown extension's name out of the shell command line.
 */
suspend fun setExtensionValue(extensionId: Int, value: Long): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        val result = withNewRootShell {
            newJob()
                .add("${getKsuDaemonPath()} extension set $extensionId $value")
                .to(ArrayList<String>(), null)
                .exec()
        }
        check(result.isSuccess) {
            result.err.joinToString("\n").ifBlank { "extension set failed (${result.code})" }
        }
    }
}

/**
 * One row of the `ksud extension list` machine block. Field names match the
 * on-wire format exactly.
 *
 * The kernel decides what each extension can do and ksud forwards it, so the
 * capability fields ([sticky], [persistent], [perUid], [needsReboot]) are
 * read from the output instead of being derived from [ExtensionId]. They stay
 * at their defaults when the kernel predates extension ABI 1 and only the V1
 * row is available.
 */
data class ExtensionOverviewEntry(
    val name: String,
    val id: Int,
    val supported: Boolean,
    val forced: Boolean,
    val value: Long,
    val managed: Boolean,
    val sticky: Boolean,
    
    val apiVersion: Int = 0,
    
    val persistent: Boolean = false,
    
    val perUid: Boolean = false,
    
    val needsReboot: Boolean = false,
)

private val EXT_V1_LINE = Regex(
    """^EXTENSION_LIST_V1\s+name=(\S+)\s+id=(\d+)\s+supported=(\d+)\s+forced=(\d+)\s+value=(\d+)\s+managed=(\d+)\s+sticky=(\d+)\s*$"""
)

private val EXT_V2_LINE = Regex(
    """^EXTENSION_LIST_V2\s+name=(\S+)\s+id=(\d+)\s+caps=0x([0-9a-fA-F]+)\s+api=(\d+)\s+sticky=(\d+)\s+persist=(\d+)\s+per_uid=(\d+)\s+reboot=(\d+)\s*$"""
)

/**
 * ABI 2+ rows. They enumerate the kernel's handler table, so a V3 row can
 * exist for an extension this manager has never heard of. Every field is
 * present, which is why the parser returns the V3 set as-is instead of
 * merging it with V1/V2.
 */
private val EXT_V3_LINE = Regex(
    """^EXTENSION_LIST_V3\s+name=(\S+)\s+id=(\d+)\s+caps=0x([0-9a-fA-F]+)\s+api=(\d+)\s+supported=(\d+)\s+forced=(\d+)\s+value=(\d+)\s+managed=(\d+)\s+sticky=(\d+)\s+persist=(\d+)\s+per_uid=(\d+)\s+reboot=(\d+)\s*$"""
)

internal fun parseExtensionOverview(lines: List<String>): Map<String, ExtensionOverviewEntry> {
    val parsed = LinkedHashMap<String, ExtensionOverviewEntry>()
    // V2 rows travel separately so V1 keeps its frozen layout for older
    // consumers. They are merged by wire name once the block is read,
    // which also makes the parser order-independent.
    val caps = HashMap<String, ExtensionOverviewEntry>()
    val enumerated = LinkedHashMap<String, ExtensionOverviewEntry>()
    for (line in lines) {
        if (line.startsWith("EXTENSION_LIST_END")) break
        // A `EXTENSION_LIST_V1 ...` line is the first line of an
        // extension row; parse it directly. We don't gate on a
        // separate "entered the block" flag because the very first
        // V1 line is the one that starts the block.
        if (line.startsWith("EXTENSION_LIST_V1")) {
            val m = EXT_V1_LINE.matchEntire(line) ?: continue
            val entry = ExtensionOverviewEntry(
                name = m.groupValues[1],
                id = m.groupValues[2].toIntOrNull() ?: continue,
                supported = m.groupValues[3] == "1",
                forced = m.groupValues[4] == "1",
                value = m.groupValues[5].toLongOrNull() ?: 0L,
                managed = m.groupValues[6] == "1",
                sticky = m.groupValues[7] == "1",
            )
            parsed[entry.name] = entry
            continue
        }
        if (line.startsWith("EXTENSION_LIST_V2")) {
            val m = EXT_V2_LINE.matchEntire(line) ?: continue
            val name = m.groupValues[1]
            caps[name] = ExtensionOverviewEntry(
                name = name,
                id = m.groupValues[2].toIntOrNull() ?: continue,
                supported = false, // V1 owns these; only the caps fields are read
                forced = false,
                value = 0L,
                managed = false,
                sticky = m.groupValues[5] == "1",
                apiVersion = m.groupValues[4].toIntOrNull() ?: 0,
                persistent = m.groupValues[6] == "1",
                perUid = m.groupValues[7] == "1",
                needsReboot = m.groupValues[8] == "1",
            )
            continue
        }
        if (line.startsWith("EXTENSION_LIST_V3")) {
            val m = EXT_V3_LINE.matchEntire(line) ?: continue
            val entry = ExtensionOverviewEntry(
                name = m.groupValues[1],
                id = m.groupValues[2].toIntOrNull() ?: continue,
                supported = m.groupValues[5] == "1",
                forced = m.groupValues[6] == "1",
                value = m.groupValues[7].toLongOrNull() ?: 0L,
                managed = m.groupValues[8] == "1",
                sticky = m.groupValues[9] == "1",
                apiVersion = m.groupValues[4].toIntOrNull() ?: 0,
                persistent = m.groupValues[10] == "1",
                perUid = m.groupValues[11] == "1",
                needsReboot = m.groupValues[12] == "1",
            )
            enumerated[entry.name] = entry
            continue
        }
    }
    // V3 is authoritative when present: it includes handlers the static
    // enum does not know about, and it carries every field itself.
    if (enumerated.isNotEmpty()) return enumerated
    if (caps.isEmpty()) return parsed
    return parsed.mapValues { (name, entry) ->
        val v2 = caps[name] ?: return@mapValues entry
        entry.copy(
            sticky = v2.sticky,
            apiVersion = v2.apiVersion,
            persistent = v2.persistent,
            perUid = v2.perUid,
            needsReboot = v2.needsReboot,
        )
    }
}

// KPM控制
// KPM module names may contain spaces ("ABC EFG"): always pass names, paths and
// args through shellQuote, otherwise the shell splits them into multiple argv and
// ksud (clap) only takes the first token, so info/unload/control hit the wrong
// module or fail.
fun loadKpmModule(path: String, args: String? = null): Boolean {
    val shell = getRootShell()
    val cmd = "${getKsuDaemonPath()} kpm load ${SuSFSConfig.shellQuote(path)} ${SuSFSConfig.shellQuote(args ?: "")}"
    return ShellUtils.fastCmdResult(shell, cmd)
}

fun unloadKpmModule(name: String): Boolean {
    val shell = getRootShell()
    val cmd = "${getKsuDaemonPath()} kpm unload ${SuSFSConfig.shellQuote(name)}"
    return ShellUtils.fastCmdResult(shell, cmd)
}

fun getKpmModuleCount(): Int {
    val shell = getRootShell()
    val cmd = "${getKsuDaemonPath()} kpm num"
    val result = ShellUtils.fastCmd(shell, cmd)
    return result.trim().toIntOrNull() ?: 0
}

fun runCmd(shell: Shell, cmd: String): String {
    return shell.newJob()
        .add(cmd)
        .to(mutableListOf<String>(), null)
        .exec().out
        .joinToString("\n")
}

suspend fun streamFile(path: String): List<String> = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    val outLines = mutableListOf<String>()

    val stdoutCallback: CallbackList<String?> = object : CallbackList<String?>() {
        override fun onAddElement(s: String?) {
            if (s != null) outLines.add(s)
        }
    }

    val stderrCallback: CallbackList<String?> = object : CallbackList<String?>() {
        override fun onAddElement(s: String?) {
            // ignore stderr for now
        }
    }

    shell.newJob().add("cat $path || true").to(stdoutCallback, stderrCallback).exec()
    outLines
}

fun listKpmModules(): String {
    return listKpmModules(getRootShell().newJob().add("${getKsuDaemonPath()} kpm list"))
}

internal fun listKpmModules(job: Shell.Job): String {
    val result = job.to(ArrayList(), ArrayList()).exec()
    check(result.isSuccess) {
        result.err.joinToString("\n").ifBlank { "KPM list failed (${result.code})" }
    }
    // ksud can report a kernel error on stdout while exiting successfully.
    check(result.out.none { it.trimStart().startsWith("Failed to get kpm list:") }) {
        result.out.joinToString("\n")
    }
    return result.out.joinToString("\n").trim()
}

fun getKpmModuleInfo(name: String): String {
    val shell = getRootShell()
    val cmd = "${getKsuDaemonPath()} kpm info ${SuSFSConfig.shellQuote(name)}"
    return try {
        runCmd(shell, cmd).trim()
    } catch (e: Exception) {
        Log.e(TAG, "Failed to get KPM module info: $name", e)
        ""
    }
}

fun controlKpmModule(name: String, args: String? = null): Int {
    val shell = getRootShell()
    val cmd = "${getKsuDaemonPath()} kpm control ${SuSFSConfig.shellQuote(name)} ${SuSFSConfig.shellQuote(args ?: "")}"
    val result = runCmd(shell, cmd)
    return result.trim().toIntOrNull() ?: -1
}

fun getKpmVersion(): String {
    val shell = getRootShell()
    val cmd = "${getKsuDaemonPath()} kpm version"
    val result = ShellUtils.fastCmd(shell, cmd)
    return result.trim()
}

fun getSuSFSStatus(): String {
    val shell = getRootShell()
    return ShellUtils.fastCmd(shell, "${getKsuDaemonPath()} susfs status").trim()
}

fun getSuSFSVersion(): String {
    val shell = getRootShell()
    val result = ShellUtils.fastCmd(shell, "${getKsuDaemonPath()} susfs version")
    return result
}

fun getSuSFSVariant(): String {
    val shell = getRootShell()
    return ShellUtils.fastCmd(shell, "${getKsuDaemonPath()} susfs variant").trim()
}

fun getSuSFSImplementation(): String {
    val shell = getRootShell()
    return ShellUtils.fastCmd(shell, "${getKsuDaemonPath()} susfs implementation").trim()
}

fun getSuSFSFeatures(): String {
    val shell = getRootShell()
    val cmd = "${getKsuDaemonPath()} susfs features"
    return runCmd(shell, cmd)
}

fun spoofKernelUname(release: String, version: String): Boolean {
    fun shellQuote(value: String): String = "'${value.replace("'", "'\\''")}'"

    val shell = getRootShell()
    val cmd = "${getKsuDaemonPath()} kernel spoof-uname --release ${shellQuote(release)} --version ${shellQuote(version)}"
    val result = ShellUtils.fastCmdResult(shell, cmd)
    Log.i(TAG, "kernel spoof-uname result: $result")
    return result
}

fun spoofCpu(
    cpu: Int,
    midr: String,
    bogomips: Int,
    hwcap: String,
    hwcap2: String,
): Boolean {
    val shell = getRootShell()
    fun shellQuote(value: String): String = "'${value.replace("'", "'\\''")}'"
    val cmd = buildString {
        append("${getKsuDaemonPath()} kernel spoof-cpu")
        append(" --cpu $cpu")
        append(" --midr ${shellQuote(midr)}")
        if (bogomips > 0) append(" --bogomips $bogomips")
        if (hwcap.isNotBlank()) append(" --hwcap ${shellQuote(hwcap)}")
        if (hwcap2.isNotBlank()) append(" --hwcap2 ${shellQuote(hwcap2)}")
    }
    val result = ShellUtils.fastCmdResult(shell, cmd)
    Log.i(TAG, "kernel spoof-cpu result: $result")
    return result
}

fun addUmountPath(path: String, flags: Int): Boolean {
    val shell = getRootShell()
    val flagsArg = if (flags >= 0) "--flags $flags" else ""
    val cmd = "${getKsuDaemonPath()} umount add ${path.ksuShellQuote()} $flagsArg"
    val result = ShellUtils.fastCmdResult(shell, cmd)
    Log.i(TAG, "add umount path $path result: $result")
    return result
}

fun removeUmountPath(path: String): Boolean {
    val shell = getRootShell()
    val cmd = "${getKsuDaemonPath()} umount remove ${path.ksuShellQuote()}"
    val result = ShellUtils.fastCmdResult(shell, cmd)
    Log.i(TAG, "remove umount path $path result: $result")
    return result
}


private fun String.ksuShellQuote(): String = "'" + replace("'", "'\\''") + "'"

fun listUmountPaths(): String {
    val shell = getRootShell()
    val cmd = "${getKsuDaemonPath()} umount list"
    return try {
        runCmd(shell, cmd).trim()
    } catch (e: Exception) {
        Log.e(TAG, "Failed to list umount paths", e)
        ""
    }
}

fun clearCustomUmountPaths(): Boolean {
    val shell = getRootShell()
    val cmd = "${getKsuDaemonPath()} umount clear-custom"
    val result = ShellUtils.fastCmdResult(shell, cmd)
    Log.i(TAG, "clear custom umount paths result: $result")
    return result
}

fun saveUmountConfig(): Boolean {
    val shell = getRootShell()
    val cmd = "${getKsuDaemonPath()} umount save"
    val result = ShellUtils.fastCmdResult(shell, cmd)
    Log.i(TAG, "save umount config result: $result")
    return result
}

fun applyUmountConfigToKernel(): Boolean {
    val shell = getRootShell()
    val cmd = "${getKsuDaemonPath()} umount apply"
    val result = ShellUtils.fastCmdResult(shell, cmd)
    Log.i(TAG, "apply umount config to kernel result: $result")
    return result
}
