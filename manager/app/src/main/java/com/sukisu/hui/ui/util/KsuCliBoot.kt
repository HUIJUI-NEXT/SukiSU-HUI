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

private const val TAG = "KsuCliBoot"

fun restoreBoot(
    onStdout: (String) -> Unit, onStderr: (String) -> Unit
): FlashResult {
    val result = flashWithIO("${getKsuDaemonPath()} boot-restore -f", onStdout, onStderr)
    return FlashResult(result)
}

fun uninstallPermanently(
    onStdout: (String) -> Unit, onStderr: (String) -> Unit
): FlashResult {
    val result = flashWithIO("${getKsuDaemonPath()} uninstall --package-name ${BuildConfig.APPLICATION_ID}", onStdout, onStderr)
    return FlashResult(result)
}

/**
 * 临时卸载：只把内核模块从当前内核里卸掉，userspace 数据、模块目录、boot 镜像都不动。
 * 下次重启时模块会按原来的方式重新加载，所以不需要刷任何分区。
 *
 * ksud 里对应的子命令是 `unload`（LKM Only）；非 LKM 内核上它会直接报错，
 * 这里把错误原样交给调用方显示，不吞掉。
 */
fun uninstallTemporarily(
    onStdout: (String) -> Unit, onStderr: (String) -> Unit
): FlashResult {
    val result = flashWithIO("${getKsuDaemonPath()} unload", onStdout, onStderr)
    return FlashResult(result, showReboot = false)
}

@Parcelize
sealed class LkmSelection : Parcelable {
    @Parcelize
    data class LkmUri(val uri: Uri) : LkmSelection()

    @Parcelize
    data class KmiString(val value: String) : LkmSelection()

    @Parcelize
    data object KmiNone : LkmSelection()
}

private fun writeLkmFile(lkm: LkmSelection): File? {
    if (lkm !is LkmSelection.LkmUri) return null
    val file = File(ksuApp.cacheDir, "kernelsu-tmp-lkm.ko")
    ksuApp.contentResolver.openInputStream(lkm.uri)?.use { input ->
        file.outputStream().use { output -> input.copyTo(output) }
    }
    return file
}

private fun bootPatchFlags(
    allowShell: Boolean,
    enableAdb: Boolean,
    forceBackup: Boolean,
    blockModules: String,
): String = buildString {
    if (allowShell) append(" --allow-shell")
    if (enableAdb) append(" --enable-adbd")
    if (forceBackup) append(" --backup")
    // Names are validated in the UI before install; pass them through without
    // mutating. Drop the flag entirely (never inject) if anything slips through.
    val names = parseBlockModules(blockModules)
    if (names.isNotEmpty() && names.all(::isValidBlockModuleName)) {
        append(" --block-module ${names.joinToString(",")}")
    }
}

private fun String.shellArg(): String = "'${replace("'", "'\\''")}'"

fun installBoot(
    bootUri: Uri?,
    lkm: LkmSelection,
    ota: Boolean,
    partition: String?,
    allowShell: Boolean,
    enableAdb: Boolean,
    forceBackup: Boolean,
    blockModules: String,
    spoofRelease: String,
    spoofVersion: String,
    onStdout: (String) -> Unit,
    onStderr: (String) -> Unit,
    kpmEnabled: Boolean = false,
    kpmUndo: Boolean = false,
    kpmBoot: Uri? = null,
    outputDir: File? = null,
): FlashResult {
    if (kpmEnabled) return installBootWithKpm(
        bootUri, lkm, ota, partition, allowShell, enableAdb, forceBackup,
        blockModules, spoofRelease, spoofVersion, kpmBoot, onStdout, onStderr, kpmUndo,
    )
    val resolver = ksuApp.contentResolver

    val bootFile = bootUri?.let { uri ->
        with(resolver.openInputStream(uri)) {
            val bootFile = File(ksuApp.cacheDir, "boot.img")
            bootFile.outputStream().use { output ->
                this?.copyTo(output)
            }

            bootFile
        }
    }

    var cmd = "boot-patch"

    cmd += if (bootFile == null) {
        // no boot.img, use -f to flash
        " -f"
    } else {
        " -b ${bootFile.absolutePath}"
    }
    cmd += bootPatchFlags(allowShell, enableAdb, forceBackup, blockModules)

    cmd += " --spoof-release ${spoofRelease.trim().shellArg()}"
    cmd += " --spoof-version ${spoofVersion.trim().shellArg()}"

    if (ota) {
        cmd += " -u"
    }

    val lkmFile = writeLkmFile(lkm)
    if (lkmFile != null) {
        cmd += " -m ${lkmFile.absolutePath}"
    } else if (lkm is LkmSelection.KmiString) {
        cmd += " --kmi ${lkm.value}"
    }

    if (bootFile != null) {
        val downloadsDir =
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val destination = outputDir ?: downloadsDir
        cmd += " -o ${destination.absolutePath.shellArg()}"
        if (outputDir != null) cmd += " --out-name lkm-patched.img"
    }

    partition?.let { part ->
        cmd += " --partition $part"
    }

    val result = flashWithIO("${getKsuDaemonPath()} $cmd", onStdout, onStderr)
    Log.i("KernelSU", "install boot result: ${result.isSuccess}")

    bootFile?.delete()
    lkmFile?.delete()

    // if boot uri is empty, it is direct install, when success, we should show reboot button
    val showReboot = bootUri == null && result.isSuccess // we create a temporary val here, to avoid calc showReboot double
    if (showReboot) { // because we decide do not update ksud when startActivity
        install() // install ksud here
    }
     return FlashResult(result.code, result.err.joinToString("\n"), showReboot,
        outputDir?.let { File(it, "lkm-patched.img") }?.takeIf { result.isSuccess })
}

fun downloadBoot(
    url: String,
    partition: String,
    lkm: LkmSelection,
    allowShell: Boolean,
    enableAdb: Boolean,
    forceBackup: Boolean,
    blockModules: String,
    spoofRelease: String,
    spoofVersion: String,
    onStdout: (String) -> Unit,
    onStderr: (String) -> Unit,
    kpmEnabled: Boolean = false,
    kpmUndo: Boolean = false,
    kpmBoot: Uri? = null,
): FlashResult {
    val bootFile = File(ksuApp.cacheDir, "download-boot.img")
    var probedKmi: String?
    try {
        onStdout("- Downloading and extracting boot image")
        val channel = DataSourceChannel(newDownloadClient(), url)
        val magic = readMagic(channel)
        val image = ExtractImage(bootFile, onStdout)
        // Extract the KMI here while the payload is open. ZipFile closes the
        // channel it is built on, so probe on a separate channel.
        val probeChannel = DataSourceChannel(newDownloadClient(), url)
        probedKmi = probeChannel.use { probeChannel ->
            if (magic == "CrAU") {
                ExtractImage.probePayload(
                    probeChannel,
                    withKmi = lkm is LkmSelection.KmiNone,
                    onProgress = onStdout,
                ).kmi
            } else {
                ExtractImage.probe(
                    probeChannel,
                    withKmi = lkm is LkmSelection.KmiNone,
                    onProgress = onStdout,
                ).kmi
            }
        }
        if (magic == "CrAU") {
            image.consumePayload(channel, partition)
        } else {
            image.consume(channel, partition)
        }
    } catch (e: Exception) {
        bootFile.delete()
        return FlashResult(-1, e.message ?: "Download failed", false)
    }

    // init_boot/vendor_boot carry no kernel, so their KMI comes from the
    // payload's boot probe and must be passed explicitly. A remote download
    // is unrelated to this device, so ksud must not use the local kernel.
    val autoKmi = if (lkm is LkmSelection.KmiNone) {
        (probedKmi ?: BootKernelVersion.parseKmiFromBoot(bootFile))?.also {
            onStdout("- Auto detected KMI: $it")
        }
    } else {
        null
    }
    if (autoKmi == null && lkm is LkmSelection.KmiNone) {
        bootFile.delete()
        return FlashResult(-1, "Failed to determine KMI from the package", false)
    }

    if (kpmEnabled) {
        try {
            var selectedBoot = kpmBoot
            var downloadedKernelBoot: File? = null
            if (selectedBoot == null && partition != "boot") {
                downloadedKernelBoot = File.createTempFile("kpm-remote-boot-", ".img", ksuApp.cacheDir)
                val kernelChannel = DataSourceChannel(newDownloadClient(), url)
                val extractor = ExtractImage(downloadedKernelBoot, onStdout)
                if (readMagic(kernelChannel) == "CrAU") extractor.consumePayload(kernelChannel, "boot")
                else extractor.consume(kernelChannel, "boot")
                selectedBoot = Uri.fromFile(downloadedKernelBoot)
            }
            try {
                val resolvedLkm = autoKmi?.let { LkmSelection.KmiString(it) } ?: lkm
                return installBootWithKpm(Uri.fromFile(bootFile), resolvedLkm, false, partition,
                    allowShell, enableAdb, forceBackup, blockModules, spoofRelease, spoofVersion,
                    selectedBoot, onStdout, onStderr, kpmUndo)
            } finally {
                downloadedKernelBoot?.delete()
            }
        } catch (e: Exception) {
            return FlashResult(1, e.message ?: "Cannot prepare remote boot for KPM", false)
        } finally {
            bootFile.delete()
        }
    }

    var cmd = "${getKsuDaemonPath()} boot-patch -b ${bootFile.absolutePath}"
    cmd += bootPatchFlags(allowShell, enableAdb, forceBackup, blockModules)

    cmd += " --spoof-release ${spoofRelease.trim().shellArg()}"
    cmd += " --spoof-version ${spoofVersion.trim().shellArg()}"

    val lkmFile = writeLkmFile(lkm)
    if (lkmFile != null) {
        cmd += " -m ${lkmFile.absolutePath}"
    } else if (lkm is LkmSelection.KmiString) {
        cmd += " --kmi ${lkm.value}"
    }
    if (autoKmi != null) cmd += " --kmi $autoKmi"
    cmd += " --partition $partition"
    // ksud defaults to cwd, which is read-only in the su session; use Downloads.
    val downloadsDir =
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    cmd += " -o $downloadsDir"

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

    val result = Shell.getShell().newJob().add(cmd).to(stdoutCallback, stderrCallback).exec()
    lkmFile?.delete()
    bootFile.delete()
    return FlashResult(result, false)
}

suspend fun probeRemoteBootPartitions(url: String): ProbeResult = withContext(Dispatchers.IO) {
    Log.d(TAG, "probe start: $url")
    val channel = DataSourceChannel(newDownloadClient(), url)
    Log.d(TAG, "probe connected, size=${channel.size()}")
    val magic = readMagic(channel)
    Log.d(TAG, "probe magic: $magic")
    // Only list the partitions here; the KMI is extracted later when the
    // payload is downloaded for patching.
    val result = if (magic == "CrAU") {
        ExtractImage.probePayload(channel, withKmi = false)
    } else {
        ExtractImage.probe(channel, withKmi = false)
    }
    Log.d(TAG, "probe partitions: ${result.partitions}")
    result
}

private fun newDownloadClient(): OkHttpClient {
    return OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()
}

private fun readMagic(channel: DataSourceChannel): String {
    val buffer = ByteBuffer.allocate(4)
    channel.read(buffer)
    channel.position(0)
    return String(buffer.array(), StandardCharsets.ISO_8859_1)
}
