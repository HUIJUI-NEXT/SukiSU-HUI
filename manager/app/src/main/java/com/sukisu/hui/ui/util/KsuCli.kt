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

/**
 * @author weishu
 * @date 2023/1/1.
 */
private const val TAG = "KsuCli"

/**
 * 调 ksud 时用的可执行路径。
 *
 * 这里必须返回**真实可执行的路径**，而不是靠 app 自己判断：`/data/adb` 是 700 root:root，
 * app 进程（uid 10367）连 `ls /data/adb/ksud` 都是 Permission denied，
 * `File.canExecute()` 必然 false —— 之前加过这个判断，结果它永远走不到 system 分支，
 * 继续用不存在的 libksud.so，所有 ksud 调用以 127 结束。
 *
 * 现在的做法：第一次调用前在 **root 会话里**探测一次并缓存结果。root 上下文读得到
 * /data/adb，判断才准确。缓存为空时先返回内置路径，探测完成后自动改正。
 */
@Volatile
private var cachedKsudPath: String? = null

/**
 * 当前生效的 ksud 路径。
 *
 * 默认给 **系统 /data/adb/ksud**，而不是内置 libksud.so：
 *  - 内置那份只有 kmi/native 全量构建才有，本机 `-Phui.skipNative=true` 的 APK 里没有；
 *  - 系统 ksud 由 LKM 安装，路径固定，两种构建下都在；
 *  - root 会话探测成功后会用探测结果覆盖（内置存在时优先内置，版本与内核更匹配）。
 *
 * 之所以把默认值反过来：探测可能因为权限、时序或 libsu 退出码问题失败，
 * 一旦失败就落到内置路径，而内置路径在这台设备上并不存在 -> 127。
 * 默认系统路径则不会出现这种“探测失败就必坏”的情况。
 */
fun getKsuDaemonPath(): String =
    cachedKsudPath ?: SYSTEM_KSUD

private const val SYSTEM_KSUD = "/data/adb/ksud"

/**
 * 在已经建好的 root 会话里判断该用哪个 ksud。
 *
 * 关键点：判断必须发生在 su 上下文里。/data/adb 是 700 root:root，app 进程
 * 连 `ls` 都是 Permission denied，所以 app 侧任何 File 检查都会得出错误结论。
 */
private fun detectKsudInRootShell(shell: Shell) {
    if (cachedKsudPath != null) return
    val bundled = ksuApp.applicationInfo.nativeLibraryDir + File.separator + "libksud.so"
    val resolved = runCatching {
        // 一条命令同时给出两个答案，输出两行：第一行内置那份、第二行系统那份。
        // 每行都以 echo 结尾保证退出码 0 —— libsu 的 fastCmd 把非零当失败，
        // 之前用 `[ -x X ] && echo Y` 在条件不成立时整行返回 1，
        // 输出也就只剩一行，flags.size < 2 被判成 null。
        val script = "if [ -x ${shellQuoteOf(bundled)} ]; then echo 1; else echo 0; fi\n" +
            "if [ -x /data/adb/ksud ]; then echo 1; else echo 0; fi"
        val out = ShellUtils.fastCmd(shell, script)
        val flags = out.lineSequence().map { it.trim() }.filter { it == "0" || it == "1" }.toList()
        Log.d(TAG, "ksud probe raw='$out' flags=$flags isRoot=${shell.isRoot}")
        when {
            flags.size < 2 -> null
            flags[0] == "1" -> bundled
            flags[1] == "1" -> "/data/adb/ksud"
            else -> null
        }
    }.getOrNull()
    if (resolved != null) {
        cachedKsudPath = resolved
        Log.i(TAG, "ksud resolved in root shell: $resolved")
    } else {
        Log.w(TAG, "ksud not found in root shell (bundled=$bundled, system=/data/adb/ksud)")
    }
}

private fun shellQuoteOf(value: String): String = "\"" + value.replace("\"", "\\\"") + "\""

fun invalidateKsudPath() {
    cachedKsudPath = null
}

// Single-quote a value for safe interpolation
fun String.shellQuote(): String = "'" + replace("'", "'\\''") + "'"

data class FlashResult(val code: Int, val err: String, val showReboot: Boolean, val outputFile: File? = null) {
    constructor(result: Shell.Result, showReboot: Boolean) : this(result.code, result.err.joinToString("\n"), showReboot)
    constructor(result: Shell.Result) : this(result, result.isSuccess)
}

object KsuCli {
    val SHELL: Shell = createRootShell()
    val GLOBAL_MNT_SHELL: Shell = createRootShell(true)
}

fun getRootShell(globalMnt: Boolean = false): Shell {
    return if (globalMnt) KsuCli.GLOBAL_MNT_SHELL else {
        KsuCli.SHELL
    }
}

inline fun <T> withNewRootShell(
    globalMnt: Boolean = false,
    block: Shell.() -> T
): T {
    return createRootShell(globalMnt).use(block)
}

fun Uri.getFileName(context: Context): String? = runCatching {
    context.contentResolver.query(
        this,
        arrayOf(OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null,
    )?.use { cursor ->
        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
    }
}.getOrNull()

fun createRootShell(globalMnt: Boolean = false): Shell {
    Shell.enableVerboseLogging = BuildConfig.DEBUG
    val builder = Shell.Builder.create()
    // libksud.so 只有 kmi/native 全量构建才会产出；本机构建（-Phui.skipNative=true）
    // 里没有它，直接走 su 分支。否则 libsu 会先抛一次 NoShellException 再回退，
    // 白白多起一个进程，日志里还会留一条误导性的 "ksu failed"。
    //
    // 注意这里只判断**内置**那份（app 自己的私有目录，读得到）。系统 /data/adb/ksud
    // 对 app 是 Permission denied，不能在这一层判断，交给 detectKsudInRootShell()。
    val bundledPath = ksuApp.applicationInfo.nativeLibraryDir + File.separator + "libksud.so"
    val hasBundled = File(bundledPath).let { it.isFile && it.canExecute() }
    if (!hasBundled) {
        val shell = try {
            if (globalMnt) builder.build("su", "-mm") else builder.build("su")
        } catch (e: Throwable) {
            Log.e(TAG, "su failed: ", e)
            builder.build("sh")
        }
        detectKsudInRootShell(shell)
        return shell
    }
    return try {
        if (globalMnt) {
            builder.build(bundledPath, "debug", "su", "-g")
        } else {
            builder.build(bundledPath, "debug", "su")
        }
    } catch (e: Throwable) {
        Log.w(TAG, "ksu failed: ", e)
        try {
            if (globalMnt) {
                builder.build("su", "-mm")
            } else {
                builder.build("su")
            }
        } catch (e: Throwable) {
            Log.e(TAG, "su failed: ", e)
            builder.build("sh")
        }
    }
}

fun execKsud(args: String, newShell: Boolean = false, globalMnt: Boolean = false): Boolean {
    return if (newShell) {
        withNewRootShell(globalMnt = globalMnt) {
            ShellUtils.fastCmdResult(this, "${getKsuDaemonPath()} $args")
        }
    } else {
        ShellUtils.fastCmdResult(getRootShell(globalMnt), "${getKsuDaemonPath()} $args")
    }
}

suspend fun getFeatureStatus(feature: String): String = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    val out = shell.newJob()
        .add("${getKsuDaemonPath()} feature check $feature").to(ArrayList<String>(), null).exec().out
    out.firstOrNull()?.trim().orEmpty()
}

suspend fun getFeaturePersistValue(feature: String): Long? = readFeatureValue("--config $feature")

// Current value in kernel
suspend fun getFeatureValue(feature: String): Long? = readFeatureValue(feature)

private suspend fun readFeatureValue(args: String): Long? = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    val out = shell.newJob()
        .add("${getKsuDaemonPath()} feature get $args").to(ArrayList<String>(), null).exec().out
    val valueLine = out.firstOrNull { it.trim().startsWith("Value:") } ?: return@withContext null
    valueLine.substringAfter("Value:").trim().toLongOrNull()
}

fun install() {
    val start = SystemClock.elapsedRealtime()
    val libadbroot = File(ksuApp.applicationInfo.nativeLibraryDir, "libadbroot.so").absolutePath
    val result = execKsud("install --libadbroot $libadbroot --data-path ${ksuApp.applicationInfo.deviceProtectedDataDir}", true)
    Log.w(TAG, "install result: $result, cost: ${SystemClock.elapsedRealtime() - start}ms")
}

fun listModules(): String {
    val shell = getRootShell()

    val out = shell.newJob()
        .add("${getKsuDaemonPath()} module list").to(ArrayList(), null).exec().out
    return out.joinToString("\n").ifBlank { "[]" }
}

fun getModuleCount(): Int {
    val result = listModules()
    runCatching {
        val array = JSONArray(result)
        return array.length()
    }.getOrElse { return 0 }
}

fun getSuperuserCount(): Int {
    return Natives.getSuperuserCount()
}

fun toggleModule(id: String, enable: Boolean): Boolean {
    val cmd = if (enable) {
        "module enable $id"
    } else {
        "module disable $id"
    }
    val result = execKsud(cmd, true)
    Log.i(TAG, "$cmd result: $result")
    return result
}

fun undoUninstallModule(id: String): Boolean {
    val cmd = "module undo-uninstall $id"
    val result = execKsud(cmd, true)
    Log.i(TAG, "undo uninstall module $id result: $result")
    return result
}

fun uninstallModule(id: String): Boolean {
    val cmd = "module uninstall $id"
    val result = execKsud(cmd, true)
    Log.i(TAG, "uninstall module $id result: $result")
    return result
}

internal fun flashWithIO(
    cmd: String,
    onStdout: (String) -> Unit,
    onStderr: (String) -> Unit,
    session: Shell? = null,
): Shell.Result {

    val stdoutCallback: CallbackList<String?> = object : CallbackList<String?>() {
        override fun onAddElement(s: String?) {
            onStdout(s ?: "")
        }
    }

    val stderrCallback: CallbackList<String?> = object : CallbackList<String?>() {
        override fun onAddElement(s: String?) {
            onStderr(s ?: "")
        }
    }

    fun run(shell: Shell): Shell.Result = shell.newJob().add(cmd).to(stdoutCallback, stderrCallback).exec()
    return if (session != null) run(session) else withNewRootShell { run(this) }
}

fun flashModule(
    uri: Uri,
    onStdout: (String) -> Unit,
    onStderr: (String) -> Unit,
    deleteSourceOnSuccess: Boolean = false,
): FlashResult {
    // Registry downloads live in app-private storage and carry their expected size + SHA-256;
    // the exact copy handed to ksud is re-hashed right before installing.
    val storeRoot = File(ksuApp.filesDir, RegistryDownloadStore.DIR_NAME)
    val expected = if (uri.scheme == ContentResolver.SCHEME_FILE) {
        uri.path?.let { RegistryDownloadStore.expectedFor(storeRoot, File(it)) }
    } else {
        null
    }
    val file = File.createTempFile("module-", ".zip", ksuApp.cacheDir)
    try {
        try {
            val input = ksuApp.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open $uri")
            input.use { copyForInstall(it, file, expected) }
        } catch (e: IOException) {
            Log.w("KernelSU", "module $uri not installed: ${e.message}")
            if (e is DownloadVerificationException) {
                // Corrupted or tampered after download: never keep it around for a retry.
                uri.path?.let { RegistryDownloadStore.delete(storeRoot, File(it)) }
            }
            val message = "! ${e.message ?: "Failed to read module"}"
            onStderr(message)
            return FlashResult(1, message, false)
        }
        val cmd = "module install ${file.absolutePath}"
        val result = flashWithIO("${getKsuDaemonPath()} $cmd", onStdout, onStderr)
        Log.i("KernelSU", "install module $uri result: $result")
        if (shouldDeleteSourceAfterInstall(deleteSourceOnSuccess, result.isSuccess)) {
            val name = runCatching { uri.getFileName(ksuApp) }.getOrNull()
                ?: uri.lastPathSegment?.substringAfterLast('/').orEmpty()
            val deleted = deleteInstalledModuleZip(uri)
            // The flash screen only renders stdout, so report both outcomes there.
            onStdout(
                ksuApp.getString(
                    if (deleted) R.string.module_zip_deleted else R.string.module_zip_delete_failed,
                    name,
                )
            )
        }
        return FlashResult(result, result.isSuccess && moduleNeedsReboot(file))
    } finally {
        file.delete()
    }
}

private val MODULE_ID_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9._-]+$")

// A hot installed module goes live without leaving the "update" flag behind
private fun moduleNeedsReboot(zip: File): Boolean {
    val id = runCatching {
        ZipFile(zip).use { archive ->
            val entry = archive.getEntry("module.prop") ?: return@use null
            archive.getInputStream(entry).bufferedReader().useLines { lines ->
                lines.map { it.trim() }.firstOrNull { it.startsWith("id=") }?.substringAfter('=')?.trim()
            }
        }
    }.getOrNull()
    if (id == null || !MODULE_ID_REGEX.matches(id)) return true
    val dir = "/data/adb/modules/$id"
    // Any failure to check counts as needing a reboot
    return !ShellUtils.fastCmdResult(getRootShell(), "[ -d $dir ] && [ ! -e $dir/update ]")
}

fun runModuleAction(
    moduleId: String, onStdout: (String) -> Unit, onStderr: (String) -> Unit
): Boolean {
    if (!MODULE_ID_REGEX.matches(moduleId)) {
        Log.e(TAG, "runModuleAction: rejecting invalid module id: $moduleId")
        return false
    }
    val stdoutCallback: CallbackList<String?> = object : CallbackList<String?>() {
        override fun onAddElement(s: String?) {
            onStdout(s ?: "")
        }
    }

    val stderrCallback: CallbackList<String?> = object : CallbackList<String?>() {
        override fun onAddElement(s: String?) {
            onStderr(s ?: "")
        }
    }

    val result = withNewRootShell(true) {
        newJob().add("${getKsuDaemonPath()} module action '$moduleId'")
            .to(stdoutCallback, stderrCallback).exec()
    }

    Log.i("KernelSU", "Module runAction result: $result")

    return result.isSuccess
}

/**
 * Runs a prepared one-shot script command (see ScriptCommand) in a new root shell in the
 * global mount namespace, like a module action. Returns the exit code.
 */
fun runOneshotScript(
    command: String, onStdout: (String) -> Unit, onStderr: (String) -> Unit
): Int {
    val stdoutCallback: CallbackList<String?> = object : CallbackList<String?>() {
        override fun onAddElement(s: String?) {
            onStdout(s ?: "")
        }
    }

    val stderrCallback: CallbackList<String?> = object : CallbackList<String?>() {
        override fun onAddElement(s: String?) {
            onStderr(s ?: "")
        }
    }

    val result = withNewRootShell(true) {
        newJob().add(command).to(stdoutCallback, stderrCallback).exec()
    }
    Log.i(TAG, "one-shot script exit code: ${result.code}")
    return result.code
}

/** Removes a script's extraction directory, including files the script created as root. */
fun removeAsRoot(path: String): Boolean {
    return ShellUtils.fastCmdResult(getRootShell(), "rm -rf ${path.shellQuote()}")
}


fun reboot(reason: String = "") {
    if (reason == "soft_reboot") {
        execKsud("soft-reboot", newShell = true, globalMnt = true)
        return
    }
    val shell = getRootShell()
    if (reason == "recovery") {
        // KEYCODE_POWER = 26, hide incorrect "Factory data reset" message
        ShellUtils.fastCmd(shell, "/system/bin/input keyevent 26")
    }
    ShellUtils.fastCmd(shell, "/system/bin/svc power reboot $reason || /system/bin/reboot $reason")
}

fun rootAvailable(): Boolean {
    val shell = getRootShell()
    return shell.isRoot
}

suspend fun getCurrentKmi(): String = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    val cmd = "boot-info current-kmi"
    ShellUtils.fastCmd(shell, "${getKsuDaemonPath()} $cmd")
}

suspend fun getSupportedKmis(): List<String> = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    val cmd = "boot-info supported-kmis"
    val out = shell.newJob().add("${getKsuDaemonPath()} $cmd").to(ArrayList(), null).exec().out
    out.filter { it.isNotBlank() }.map { it.trim() }
}

suspend fun isAbDevice(): Boolean = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    val cmd = "boot-info is-ab-device"
    ShellUtils.fastCmd(shell, "${getKsuDaemonPath()} $cmd").trim().toBoolean()
}

suspend fun getDefaultPartition(): String = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    if (shell.isRoot) {
        val cmd = "boot-info default-partition"
        ShellUtils.fastCmd(shell, "${getKsuDaemonPath()} $cmd").trim()
    } else {
        if (!Os.uname().release.contains("android12-")) "init_boot" else "boot"
    }
}

suspend fun getSlotSuffix(ota: Boolean): String = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    val cmd = if (ota) {
        "boot-info slot-suffix --ota"
    } else {
        "boot-info slot-suffix"
    }
    ShellUtils.fastCmd(shell, "${getKsuDaemonPath()} $cmd").trim()
}

suspend fun getAvailablePartitions(): List<String> = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    val cmd = "boot-info available-partitions"
    val out = shell.newJob().add("${getKsuDaemonPath()} $cmd").to(ArrayList(), null).exec().out
    out.filter { it.isNotBlank() }.map { it.trim() }
}

fun hasMagisk(): Boolean {
    val shell = getRootShell(true)
    val result = shell.newJob().add("which magisk").exec()
    Log.i(TAG, "has magisk: ${result.isSuccess}")
    return result.isSuccess
}

fun isSepolicyValid(rules: String?): Boolean {
    if (rules == null) {
        return true
    }
    val shell = getRootShell()
    val result =
        shell.newJob().add("${getKsuDaemonPath()} sepolicy check ${rules.shellQuote()}").to(ArrayList(), null)
            .exec()
    return result.isSuccess
}

fun getSepolicy(pkg: String): String {
    val shell = getRootShell()
    val result =
        shell.newJob().add("${getKsuDaemonPath()} profile get-sepolicy ${pkg.shellQuote()}").to(ArrayList(), null)
            .exec()
    Log.i(TAG, "code: ${result.code}, out: ${result.out}, err: ${result.err}")
    return result.out.joinToString("\n")
}

fun setSepolicy(pkg: String, rules: String): Boolean {
    val shell = getRootShell()
    val result = shell.newJob().add("${getKsuDaemonPath()} profile set-sepolicy ${pkg.shellQuote()} ${rules.shellQuote()}")
        .to(ArrayList(), null).exec()
    Log.i(TAG, "set sepolicy result: ${result.code}")
    return result.isSuccess
}

fun listAppProfileTemplates(): List<String> {
    val shell = getRootShell()
    return shell.newJob().add("${getKsuDaemonPath()} profile list-templates").to(ArrayList(), null)
        .exec().out
}

fun getAppProfileTemplate(id: String): String {
    val shell = getRootShell()
    return shell.newJob().add("${getKsuDaemonPath()} profile get-template ${id.shellQuote()}")
        .to(ArrayList(), null).exec().out.joinToString("\n")
}

fun setAppProfileTemplate(id: String, template: String): Boolean {
    val shell = getRootShell()
    val cmd = """${getKsuDaemonPath()} profile set-template ${id.shellQuote()} ${template.shellQuote()}"""
    return shell.newJob().add(cmd)
        .to(ArrayList(), null).exec().isSuccess
}

fun deleteAppProfileTemplate(id: String): Boolean {
    val shell = getRootShell()
    return shell.newJob().add("${getKsuDaemonPath()} profile delete-template ${id.shellQuote()}")
        .to(ArrayList(), null).exec().isSuccess
}

fun forceStopApp(packageName: String, userId: Int? = null) {
    val shell = getRootShell()
    val userArg = userId?.let { " --user $it" } ?: ""
    val result = shell.newJob().add("am force-stop$userArg $packageName").exec()
    Log.i(TAG, "force stop $packageName result: $result")
}

fun launchApp(packageName: String, userId: Int? = null) {
    val shell = getRootShell()
    val userArg = userId?.let { " --user $it" } ?: ""
    val result =
        shell.newJob()
            .add("cmd package resolve-activity --brief$userArg $packageName | tail -n 1 | xargs cmd activity start-activity$userArg -n")
            .exec()
    Log.i(TAG, "launch $packageName result: $result")
}

fun restartApp(packageName: String, userId: Int? = null) {
    forceStopApp(packageName, userId)
    launchApp(packageName, userId)
}

// A single module name as accepted by ksud's --block-module parser.
internal fun isValidBlockModuleName(name: String): Boolean =
    name.isNotEmpty() && name.length <= 64 &&
        name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' }


fun parseBlockModules(input: String): List<String> =
    input.split(',').map { it.trim() }.filter { it.isNotEmpty() }

// The kernel copies the block_modules= value into a 256-byte buffer, leaving
// 255 bytes; a longer list would be silently truncated, leaving some modules
// unblocked. Reject it here too.
private const val MAX_BLOCK_MODULES_LEN = 255


fun isBlockModulesValid(input: String): Boolean {
    val names = parseBlockModules(input)
    return names.all(::isValidBlockModuleName) &&
        names.joinToString(",").length <= MAX_BLOCK_MODULES_LEN
}

// Known vendor anti-root kernel modules that `--block-module` is meant for.
internal val KNOWN_BLOCKABLE_MODULES = listOf(
    "vr", "vklp", "oplus_secure_guard", "oplus_secure_guard_new", "mkp"
)

// Return the known anti-root modules currently loaded on this device (per
// /proc/modules), so the install screen can pre-fill only the relevant ones.
// Modules other modules use are left out: blocking one keeps its users from
// loading as well, so ksuinit refuses to block it in first stage anyway.
suspend fun getLoadedBlockableModules(): List<String> = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    val out = shell.newJob().add("cat /proc/modules").to(ArrayList(), null).exec().out
    // <name> <size> <refcount> <used by, or "-"> <state> <address>
    val unused = out.mapNotNull { line ->
        val fields = line.trim().split(Regex("\\s+"))
        fields.getOrNull(0)?.takeIf { fields.getOrNull(3) == "-" }
    }.toHashSet()
    KNOWN_BLOCKABLE_MODULES.filter { it in unused }
}


data class BootConfig(
    val allowShell: Boolean = false,
    val spoofRelease: String = "",
    val spoofVersion: String = "",
)

// 读取镜像中的 ksu_config 参数
suspend fun getBootConfig(): BootConfig = withContext(Dispatchers.IO) {
    val shell = getRootShell()
    val cmd = "${getKsuDaemonPath()} boot-info read-config"
    val out = shell.newJob().add(cmd).to(ArrayList(), null).exec().out

    var allowShell = false
    var spoofRelease = ""
    var spoofVersion = ""

    for (line in out) {
        when {
            line.startsWith("allow_shell=") -> allowShell = line.substringAfter("=").trim() == "1"
            line.startsWith("spoof_release=") -> {
                spoofRelease = parseQuotedValue(line.substringAfter("spoof_release="))
            }
            line.startsWith("spoof_version=") -> {
                spoofVersion = parseQuotedValue(line.substringAfter("spoof_version="))
            }
        }
    }

    BootConfig(allowShell, spoofRelease, spoofVersion)
}

private fun parseQuotedValue(value: String): String {
    val trimmed = value.trim()
    val inner = when {
        trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"") ->
            trimmed.substring(1, trimmed.length - 1)
        trimmed.length >= 2 && trimmed.startsWith("'") && trimmed.endsWith("'") ->
            trimmed.substring(1, trimmed.length - 1)
        else -> trimmed
    }
    // ksud boot-patch escapes '"' and '\' inside quoted values; undo it here
    if ('\\' !in inner) return inner
    val sb = StringBuilder(inner.length)
    var i = 0
    while (i < inner.length) {
        val c = inner[i]
        if (c == '\\' && i + 1 < inner.length && (inner[i + 1] == '"' || inner[i + 1] == '\\')) {
            sb.append(inner[i + 1])
            i += 2
        } else {
            sb.append(c)
            i += 1
        }
    }
    return sb.toString()
}

data class DynamicManagerEntry(val packageName: String, val certSize: Int, val hash: String, val uid: Int)
data class DynamicManagerState(val enabled: Boolean, val entries: List<DynamicManagerEntry>)
data class DynamicManagerSignature(val certSize: Int, val hash: String)

private suspend fun runDynamicManagerCommand(vararg args: String): String = withContext(Dispatchers.IO) {
    val command = "${getKsuDaemonPath()} " + args.joinToString(" ") { it.ksudShellArg() }
    val output = runCmd(getRootShell(), "$command; printf '\\n__KSUD_EXIT_CODE__:%s' $? ")
    val marker = Regex("\\n__KSUD_EXIT_CODE__:(\\d+)$").find(output)
        ?: error("ksud command did not return an exit status")
    check(marker.groupValues[1] == "0") { output.substringBefore(marker.value).ifBlank { "ksud command failed" } }
    output.substringBefore(marker.value)
}

internal fun String.ksudShellArg(): String = "'${replace("'", "'\\''")}'"

suspend fun getDynamicManagers(): DynamicManagerState {
    val lines = runDynamicManagerCommand("manager", "list").lines()
    val enabled = lines.firstOrNull { it.startsWith("enabled:") }
        ?.substringAfter(':')?.trim()?.toBooleanStrictOrNull() ?: false
    val entries = lines.drop(1).filter { it.isNotBlank() }.mapNotNull { line ->
        val fields = line.split('\t')
        if (fields.size < 4) return@mapNotNull null
        DynamicManagerEntry(
            packageName = fields[0],
            certSize = fields[1].toIntOrNull() ?: return@mapNotNull null,
            hash = fields[2],
            uid = fields[3].toIntOrNull() ?: return@mapNotNull null,
        )
    }
    return DynamicManagerState(enabled, entries)
}

suspend fun setDynamicManagersEnabled(enabled: Boolean) {
    runDynamicManagerCommand("manager", "set-enabled", enabled.toString())
}

suspend fun removeDynamicManager(packageName: String) {
    runDynamicManagerCommand("manager", "remove", packageName)
}

suspend fun getDynamicManagerSignature(apkPath: String): DynamicManagerSignature {
    val output = runDynamicManagerCommand("debug", "get-sign", apkPath)
    val size = Regex("size:\\s*(0x[0-9a-fA-F]+|[0-9]+)").find(output)?.groupValues?.get(1)
        ?: error("Could not parse signature size")
    val certSize = if (size.startsWith("0x")) size.substring(2).toLong(16).toInt() else size.toInt()
    val hash = Regex("hash:\\s*([0-9a-fA-F]{64})").find(output)?.groupValues?.get(1)
        ?: error("Could not parse signature hash")
    return DynamicManagerSignature(certSize, hash)
}

suspend fun addDynamicManager(packageName: String, signature: DynamicManagerSignature) {
    runDynamicManagerCommand("manager", "add", packageName, signature.certSize.toString(), signature.hash)
}

data class ZygiskProcess(
    val name: String = "",
    val pid: Int = 0,
) {
    /** "zygiskd64 · PID 1234"; name is the executable ksud found under /proc/<pid>/exe. */
    val label: String
        get() = when {
            name.isEmpty() -> "PID $pid"
            pid > 0 -> "$name · PID $pid"
            else -> name
        }
}

data class ZygoteAbiStatus(
    /// `32` or `64`.
    val abi: String = "",
    /// `injected`, `not_injected` or `unknown`.
    val status: String = "",
)

data class BuiltinZygiskStatus(
    val enabled: Boolean = false,
    val monitorRunning: Boolean = false,
    val daemonRunning: Boolean = false,
    /// Whether any ABI's zygote carries the loader. Without it the modules are not
    /// usable yet, even with the monitor and a daemon running.
    val zygoteInjected: Boolean = false,
    /// ksud's own verdict: monitor, daemon and zygote injection all in place.
    val fullyActive: Boolean = false,
    /// Per-ABI zygote state, so the dashboard can tell 32-bit and 64-bit apart.
    val zygotes: List<ZygoteAbiStatus> = emptyList(),
    val monitor: ZygiskProcess? = null,
    val daemons: List<ZygiskProcess> = emptyList(),
    val version: String = "",
)

data class BuiltinZygiskConfig(
    val anonymousMemory: Boolean = false,
    val customLinker: Boolean = false,
    // "bytehook" or "lsplt"
    val pltEngine: String = "bytehook",
)

