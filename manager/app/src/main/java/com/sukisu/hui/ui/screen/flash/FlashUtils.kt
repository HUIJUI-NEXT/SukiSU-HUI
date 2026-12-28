package com.sukisu.hui.ui.screen.flash

import android.net.Uri
import android.content.Context
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Adb
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.RemoveModerator
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import com.sukisu.hui.R
import com.sukisu.hui.ksuApp
import com.sukisu.hui.data.repository.isAutoDeleteModuleZipEnabled
import com.sukisu.hui.hotops.ModuleCompat
import com.sukisu.hui.hotops.TaskCenter
import com.sukisu.hui.hotops.TaskKind
import com.sukisu.hui.hotops.TaskRisk
import com.sukisu.hui.ui.util.FlashResult
import com.sukisu.hui.ui.util.LkmSelection
import com.sukisu.hui.ui.util.downloadBoot
import com.sukisu.hui.ui.util.flashModule
import com.sukisu.hui.ui.util.directInstallHui
import com.sukisu.hui.ui.util.patchKpmBoot
import com.sukisu.hui.ui.util.restoreBoot
import com.sukisu.hui.ui.util.uninstallPermanently
import com.sukisu.hui.ui.util.uninstallTemporarily
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

enum class FlashingStatus {
    FLASHING,
    SUCCESS,
    FAILED
}

enum class UninstallType(val icon: ImageVector, val title: Int, val message: Int) {
    TEMPORARY(
        Icons.Rounded.RemoveModerator,
        R.string.settings_uninstall_temporary,
        R.string.settings_uninstall_temporary_message
    ),
    PERMANENT(
        Icons.Rounded.DeleteForever,
        R.string.settings_uninstall_permanent,
        R.string.settings_uninstall_permanent_message
    ),
    RESTORE_STOCK_IMAGE(
        Icons.Rounded.RestartAlt,
        R.string.settings_restore_stock_image,
        R.string.settings_restore_stock_image_message
    ),
    NONE(Icons.Rounded.Adb, 0, 0)
}

@Parcelize
sealed class FlashIt : Parcelable {
    @Parcelize
    data class FlashBoot(
        val boot: Uri? = null,
        val lkm: LkmSelection,
        val ota: Boolean,
        val partition: String? = null,
        val allowShell: Boolean = false,
        val enableAdb: Boolean = false,
        val backup: Boolean = false,
        val blockModules: String = "",
        val spoofRelease: String = "",
        val spoofVersion: String = "",
        val kpmEnabled: Boolean = false,
        val kpmUndo: Boolean = false,
        val kpmBoot: Uri? = null,
    ) : FlashIt()

    @Parcelize
    data class PatchLocalImage(val boot: Uri, val lkm: LkmSelection) : FlashIt()

    @Parcelize
    data class DownloadBoot(
        val url: String,
        val partition: String,
        val lkm: LkmSelection,
        val allowShell: Boolean = false,
        val enableAdb: Boolean = false,
        val backup: Boolean = false,
        val blockModules: String = "",
        val spoofRelease: String = "",
        val spoofVersion: String = "",
        val kpmEnabled: Boolean = false,
        val kpmUndo: Boolean = false,
        val kpmBoot: Uri? = null,
    ) : FlashIt()

    @Parcelize
    data class PatchKpmBoot(val boot: Uri? = null, val undo: Boolean = false) : FlashIt()

    @Parcelize
    data class FlashModules(val uris: List<Uri>) : FlashIt()

    @Parcelize
    data object FlashRestore : FlashIt()

    @Parcelize
    data class FlashUninstall(val temporary: Boolean = false) : FlashIt()
}

/** Read-only module checks shared by every module flash entry point. */
suspend fun preflightModules(context: Context, uris: List<Uri>): Result<List<String>> =
    withContext(Dispatchers.IO) {
        runCatching {
            require(uris.isNotEmpty()) { "No module archive selected" }
            val installed = ModuleCompat.installed()
            val notices = mutableListOf<String>()
            uris.forEachIndexed { index, uri ->
                val temp = File.createTempFile("hui-module-preflight-", ".zip", context.cacheDir)
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        temp.outputStream().use { output -> input.copyTo(output) }
                    } ?: error("Cannot open module archive ${index + 1}")
                    val meta = ModuleCompat.readFromZip(temp).getOrThrow()
                    val report = ModuleCompat.check(meta, installed)
                    if (report.blocked) {
                        error("${meta.name}: conflicts with ${report.hardConflicts.joinToString()}")
                    }
                    if (report.missingRequirements.isNotEmpty()) {
                        notices += "${meta.name}: missing ${report.missingRequirements.joinToString() }"
                    }
                    if (report.softConflicts.isNotEmpty()) {
                        notices += "${meta.name}: dependants ${report.softConflicts.joinToString() }"
                    }
                } finally {
                    temp.delete()
                }
            }
            notices
        }
    }

fun flashModulesSequentially(
    uris: List<Uri>,
    onStdout: (String) -> Unit,
    onStderr: (String) -> Unit,
    deleteInstalledZips: Boolean = false,
): FlashResult {
    var needsReboot = false
    for (uri in uris) {
        flashModule(uri, onStdout, onStderr, deleteSourceOnSuccess = deleteInstalledZips).apply {
            needsReboot = needsReboot || showReboot
            if (code != 0) {
                return FlashResult(code, err, needsReboot)
            }
        }
    }
    return FlashResult(0, "", needsReboot)
}

fun flashIt(
    flashIt: FlashIt,
    onStdout: (String) -> Unit,
    onStderr: (String) -> Unit
): FlashResult {
    return when (flashIt) {
        is FlashIt.FlashBoot -> {
            if (flashIt.boot != null || flashIt.ota || flashIt.kpmEnabled ||
                flashIt.allowShell || flashIt.enableAdb
            ) {
                FlashResult(1, ksuApp.getString(R.string.install_direct_unsupported), false)
            } else {
                directInstallHui(ksuApp, flashIt.lkm, flashIt.partition, onStdout, onStderr)
            }
        }

        is FlashIt.PatchLocalImage -> FlashResult(1, ksuApp.getString(R.string.install_patch_failed), false)

        is FlashIt.DownloadBoot -> downloadBoot(
            flashIt.url,
            flashIt.partition,
            flashIt.lkm,
            flashIt.allowShell,
            flashIt.enableAdb,
            flashIt.backup,
            flashIt.blockModules,
            flashIt.spoofRelease,
            flashIt.spoofVersion,
            onStdout,
            onStderr,
            kpmEnabled = flashIt.kpmEnabled,
            kpmUndo = flashIt.kpmUndo,
            kpmBoot = flashIt.kpmBoot,
        )

        is FlashIt.FlashModules -> {
            flashModulesSequentially(
                uris = flashIt.uris,
                onStdout = onStdout,
                onStderr = onStderr,
                deleteInstalledZips = isAutoDeleteModuleZipEnabled(),
            )
        }

        is FlashIt.PatchKpmBoot -> patchKpmBoot(flashIt.boot, onStdout, onStderr, undo = flashIt.undo)
        FlashIt.FlashRestore -> restoreBoot(onStdout, onStderr)
        is FlashIt.FlashUninstall ->
            if (flashIt.temporary) uninstallTemporarily(onStdout, onStderr)
            else uninstallPermanently(onStdout, onStderr)
    }
}

@Composable
fun FlashEffect(
    flashIt: FlashIt,
    taskCenter: TaskCenter,
    text: String,
    logContent: StringBuilder,
    onTextUpdate: (String) -> Unit,
    onShowRebootChange: (Boolean) -> Unit,
    onFlashingStatusChange: (FlashingStatus) -> Unit,
    enabled: Boolean = true
) {
    LaunchedEffect(enabled, flashIt) {
        if (!enabled || text.isNotEmpty()) {
            return@LaunchedEffect
        }
        val (taskKind, taskTitle, taskRisk) = when (flashIt) {
            is FlashIt.FlashModules -> Triple(TaskKind.INSTALL_MODULE, "刷入 ${flashIt.uris.size} 个模块", TaskRisk.HIGH)
            is FlashIt.FlashBoot, is FlashIt.DownloadBoot -> Triple(TaskKind.FLASH_BOOT, "刷写启动镜像", TaskRisk.CRITICAL)
            is FlashIt.PatchLocalImage -> return@LaunchedEffect
            is FlashIt.PatchKpmBoot -> Triple(TaskKind.PATCH_KPM, if (flashIt.undo) "撤销 KPM 启动镜像补丁" else "应用 KPM 启动镜像补丁", TaskRisk.CRITICAL)
            FlashIt.FlashRestore -> Triple(TaskKind.RESTORE_BOOT, "恢复原始启动镜像", TaskRisk.CRITICAL)
            is FlashIt.FlashUninstall -> Triple(
                TaskKind.REMOVE_ROOT,
                if (flashIt.temporary) "临时卸载 Root" else "永久卸载 Root",
                TaskRisk.CRITICAL,
            )
        }
        val taskId = runCatching {
            taskCenter.start(taskKind, taskTitle, taskRisk).also {
                taskCenter.update(it.id, stage = "执行中", detail = "特权操作已开始")
            }.id
        }.getOrNull()
        var currentText = buildString {
            if (logContent.isNotEmpty()) append(logContent.toString())
            append(text)
        }
        val mainHandler = Handler(Looper.getMainLooper())
        withContext(Dispatchers.IO) {
            try {
                flashIt(flashIt, onStdout = {
                val tempText = "$it\n"
                if (tempText.startsWith("[H[J")) { // clear command
                    currentText = tempText.substring(6)
                } else {
                    currentText += tempText
                }
                mainHandler.post {
                    onTextUpdate(currentText)
                }
                logContent.append(it).append("\n")
            }, onStderr = {
                logContent.append(it).append("\n")
                }).apply {
                if (code != 0) {
                    currentText += "Error code: $code.\n $err Please save and check the log.\n"
                    mainHandler.post {
                        onTextUpdate(currentText)
                    }
                }
                if (showReboot) {
                    currentText += "\n\n\n"
                    mainHandler.post {
                        onTextUpdate(currentText)
                        onShowRebootChange(true)
                    }
                }
                mainHandler.post {
                    onFlashingStatusChange(if (code == 0) FlashingStatus.SUCCESS else FlashingStatus.FAILED)
                }
                    taskId?.let { id ->
                    runCatching {
                        if (code == 0) {
                            taskCenter.succeed(id, if (showReboot) "操作完成，需重启生效" else "操作完成")
                        } else {
                            taskCenter.fail(id, "刷写失败，退出码 $code${err.takeIf(String::isNotBlank)?.let { ": ${it.take(500)}" }.orEmpty()}")
                        }
                    }
                    }
                }
            } catch (cancelled: CancellationException) {
                taskId?.let { id ->
                    runCatching { taskCenter.fail(id, "操作被中断，实际执行结果未知") }
                }
                throw cancelled
            } catch (error: Exception) {
                logContent.append("Operation failed: ").append(error.message ?: error.javaClass.simpleName).append('\n')
                currentText += "Operation failed: ${error.message ?: error.javaClass.simpleName}\n"
                mainHandler.post {
                    onTextUpdate(currentText)
                    onFlashingStatusChange(FlashingStatus.FAILED)
                }
                taskId?.let { id ->
                    runCatching {
                        taskCenter.fail(id, "操作异常：${(error.message ?: error.javaClass.simpleName).take(500)}")
                    }
                }
            }
        }
    }
}

fun saveLog(
    logContent: StringBuilder,
    scope: CoroutineScope,
    showMessage: (String) -> Unit
): () -> Unit {
    return {
        scope.launch {
            val format = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss", Locale.getDefault())
            val date = format.format(Date())
            val file = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "SukiSU_HUI_install_log_${date}.log"
            )
            file.writeText(logContent.toString())
            showMessage("Log saved to ${file.absolutePath}")
        }
    }
}

private const val JAILBREAK_WARNING_COUNTDOWN = 10

@Composable
fun JailbreakFlashWarningDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    var countdown by remember { mutableIntStateOf(JAILBREAK_WARNING_COUNTDOWN) }

    LaunchedEffect(Unit) {
        while (countdown > 0) {
            delay(1000.milliseconds)
            countdown--
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(android.R.string.dialog_alert_title)) },
        text = {
            Text(
                stringResource(R.string.jailbreak_flash_warning),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = countdown == 0
            ) {
                Text(
                    if (countdown > 0)
                        stringResource(R.string.jailbreak_flash_warning_countdown, countdown)
                    else
                        stringResource(R.string.install_next)
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        }
    )
}
