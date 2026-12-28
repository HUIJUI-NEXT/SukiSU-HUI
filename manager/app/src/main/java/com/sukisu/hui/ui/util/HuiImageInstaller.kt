package com.sukisu.hui.ui.util

import android.content.Context
import android.net.Uri
import android.os.Build
import com.sukisu.hui.R
import com.sukisu.hui.data.kernel.BundledKernels
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ShellUtils
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

private const val MAX_BOOT_IMAGE_BYTES = 256L * 1024 * 1024
private const val PATCH_TIMEOUT_MINUTES = 3L

internal fun huiInstallHelper(context: Context): File? =
    File(context.applicationInfo.nativeLibraryDir, "libksud.so")
        .takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && it.isFile && it.canExecute() }

internal suspend fun patchHuiImage(
    context: Context,
    boot: Uri,
    lkm: LkmSelection,
): File = runInterruptible(Dispatchers.IO) {
    val helper = huiInstallHelper(context)
        ?: error(context.getString(R.string.install_offline_helper_unavailable))
    val moduleUri = (lkm as? LkmSelection.LkmUri)?.uri
        ?: error(context.getString(R.string.install_trusted_module_required))
    val entry = BundledKernels.trustedExtractedEntry(context, moduleUri)
        ?: error(context.getString(R.string.install_trusted_module_required))
    val work = File.createTempFile("hui-patch-", ".tmp", context.cacheDir)
    check(work.delete() && work.mkdir())
    val input = File(work, "source.img")
    val output = File(work, "hui-patched.img")
    val log = File(work, "patch.log")
    var ready = false
    try {
        require(boot.scheme == "content") { context.getString(R.string.install_image_unreadable) }
        val source = context.contentResolver.openInputStream(boot)
            ?: error(context.getString(R.string.install_image_unreadable))
        source.use { stream ->
            input.outputStream().use { destination ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    if (Thread.interrupted()) throw InterruptedException()
                    val count = stream.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_BOOT_IMAGE_BYTES) { context.getString(R.string.install_image_unreadable) }
                    destination.write(buffer, 0, count)
                }
            }
        }
        require(input.hasBootImageHeader()) { context.getString(R.string.install_image_unreadable) }
        val module = BundledKernels.extract(context, entry)
            ?: error(context.getString(R.string.install_trusted_module_required))
        val process = ProcessBuilder(
            helper.absolutePath, "boot-patch", "--export-only", "--boot", input.absolutePath,
            "--module", module.absolutePath, "--kmi", entry.kmi,
            "--out", work.absolutePath, "--out-name", output.name,
        ).directory(work).redirectErrorStream(true).redirectOutput(log).start()
        try {
            check(process.waitFor(PATCH_TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                context.getString(R.string.install_patch_failed)
            }
            check(process.exitValue() == 0 && output.hasBootImageHeader()) {
                context.getString(R.string.install_patch_failed) + "\n" +
                    log.inputStream().bufferedReader().use { reader ->
                        val excerpt = CharArray(3072)
                        val count = reader.read(excerpt)
                        if (count > 0) String(excerpt, 0, count).trim() else ""
                    }
            }
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
        ready = true
        output
    } finally {
        input.delete()
        log.delete()
        if (!ready) work.deleteRecursively()
    }
}

private fun File.hasBootImageHeader(): Boolean =
    isFile && length() in 4096L..MAX_BOOT_IMAGE_BYTES && inputStream().buffered().use { stream ->
        "ANDROID!".all { expected -> stream.read() == expected.code }
    }

internal fun isHuiBootloaderConfirmedUnlocked(flashLocked: String, deviceState: String): Boolean =
    (flashLocked.isEmpty() || flashLocked == "0") &&
        (deviceState.isEmpty() || deviceState == "unlocked") &&
        (flashLocked == "0" || deviceState == "unlocked")

internal fun isHuiActiveSlotConfirmed(suffix: String, slot: String, abUpdate: String): Boolean = when (suffix) {
    "_a", "_b" -> slot.isEmpty() || "_$slot" == suffix
    "" -> slot.isEmpty() && abUpdate in setOf("", "false", "0")
    else -> false
}

internal fun directInstallHui(
    context: Context,
    lkm: LkmSelection,
    partition: String?,
    onStdout: (String) -> Unit,
    onStderr: (String) -> Unit,
): FlashResult {
    fun failure(message: Int): FlashResult = FlashResult(1, context.getString(message), false)
    val helper = huiInstallHelper(context) ?: return failure(R.string.install_offline_helper_unavailable)
    val target = partition?.takeIf { it == "boot" || it == "init_boot" }
        ?: return failure(R.string.install_direct_unsupported)
    val kmi = BundledKernels.runningKmi()
    val entry = BundledKernels.matchExact(context, kmi) ?: return failure(R.string.install_trusted_module_required)
    val moduleUri = (lkm as? LkmSelection.LkmUri)?.uri ?: return failure(R.string.install_trusted_module_required)
    if (!BundledKernels.isCompatibleExtractedModule(context, moduleUri, kmi)) {
        return failure(R.string.install_trusted_module_required)
    }
    val module = BundledKernels.extract(context, entry) ?: return failure(R.string.install_trusted_module_required)
    val root = runCatching { Shell.Builder.create().build("su") }.getOrNull()
        ?: return failure(R.string.install_direct_root_required)
    return root.use { session ->
        if (!session.isRoot) return@use failure(R.string.install_direct_root_required)
        val flashLocked = ShellUtils.fastCmd(session, "getprop ro.boot.flash.locked").trim()
        val verifiedState = ShellUtils.fastCmd(session, "getprop ro.boot.vbmeta.device_state").trim()
        if (!isHuiBootloaderConfirmedUnlocked(flashLocked, verifiedState)) {
            return@use failure(R.string.install_direct_unlocked_required)
        }
        val suffix = ShellUtils.fastCmd(session, "getprop ro.boot.slot_suffix").trim()
        val slot = ShellUtils.fastCmd(session, "getprop ro.boot.slot").trim()
        val abUpdate = ShellUtils.fastCmd(session, "getprop ro.build.ab_update").trim()
        if (!isHuiActiveSlotConfirmed(suffix, slot, abUpdate) ||
            !ShellUtils.fastCmdResult(session, "test -b /dev/block/by-name/$target$suffix")
        ) {
            return@use failure(R.string.install_direct_unsupported)
        }
        val command = listOf(
            helper.absolutePath, "boot-patch", "--flash", "--module", module.absolutePath,
            "--kmi", kmi, "--partition", target,
        ).joinToString(" ") { it.shellQuote() }
        val result = flashWithIO(command, onStdout, onStderr, session)
        FlashResult(result, result.isSuccess)
    }
}
