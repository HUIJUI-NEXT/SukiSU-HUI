package com.sukisu.hui.ui.screen.kpm

import android.annotation.SuppressLint
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sukisu.hui.R
import com.sukisu.hui.hotops.TaskCenter
import com.sukisu.hui.hotops.TaskCenterRegistry
import com.sukisu.hui.hotops.TaskKind
import com.sukisu.hui.hotops.TaskRisk
import com.sukisu.hui.ui.LocalUiMode
import com.sukisu.hui.ui.UiMode
import com.sukisu.hui.ui.component.ConfigResult
import com.sukisu.hui.ui.component.ConfigRuntimeStatus
import com.sukisu.hui.ui.component.dialog.ConfirmResult
import com.sukisu.hui.ui.component.dialog.rememberConfirmDialog
import com.sukisu.hui.ui.component.resolveRuntimeStatus
import com.sukisu.hui.ui.screen.susfs.util.SuSFSConfig
import com.sukisu.hui.ui.util.getRootShell
import com.sukisu.hui.ui.util.listKpmModules
import com.sukisu.hui.ui.util.loadKpmModule
import com.sukisu.hui.ui.util.unloadKpmModule
import com.sukisu.hui.ui.viewmodel.KpmViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.time.Duration.Companion.milliseconds

@SuppressLint("LocalContextGetResourceValueCall")
@Composable
fun KpmScreen(bottomInnerPadding: Dp = 0.dp) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val taskCenter = remember(appContext) {
        TaskCenterRegistry.forFile(File(appContext.filesDir, "tasks/operations.json"))
    }
    val viewModel = viewModel<KpmViewModel>()
    val lifecycleOwner = LocalLifecycleOwner.current
    val confirmDialog = rememberConfirmDialog()
    var pickingFile by remember { mutableStateOf(false) }
    var confirmingUninstall by remember { mutableStateOf(false) }

    val showToast: suspend (String) -> Unit = { message ->
        withContext(Dispatchers.Main) {
            Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    val selectPatchLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        pickingFile = false
        if (uri != null) viewModel.runOperation {
            var stagedFile: File? = null
            try {
                val (file, name) = withContext(Dispatchers.IO) {
                    val file = File.createTempFile("kpm-", ".kpm", appContext.cacheDir)
                    stagedFile = file
                    val input = requireNotNull(appContext.contentResolver.openInputStream(uri))
                    input.use { source -> file.outputStream().use { source.copyTo(it) } }
                    require(isValidKpmFile(file)) { appContext.getString(R.string.invalid_file_type) }
                    val name = requireNotNull(extractModuleName(file)) {
                        appContext.getString(R.string.kpm_install_failed)
                    }
                    require(isSafeKpmModuleId(name)) { appContext.getString(R.string.invalid_file_type) }
                    file to name
                }
                // Store the file before publishing a dialog that can confirm installation.
                viewModel.prepareInstall(file, name)
                stagedFile = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast(e.localizedMessage ?: appContext.getString(R.string.kpm_install_failed))
            } finally {
                stagedFile?.delete()
            }
        }
    }

    LaunchedEffect(lifecycleOwner, viewModel) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                viewModel.fetchModuleList(silent = true)
                delay(5000.milliseconds)
            }
        }
    }

    val actions = KpmActions(
        onRefresh = { viewModel.fetchModuleList() },
        onSearchTextChange = viewModel::updateSearchText,
        onRequestInstall = {
            if (!pickingFile && !viewModel.uiState.value.isBusy) {
                pickingFile = true
                try {
                    // Providers do not consistently label .kpm files as octet-stream.
                    selectPatchLauncher.launch("*/*")
                } catch (e: Exception) {
                    pickingFile = false
                    Toast.makeText(context, e.localizedMessage, Toast.LENGTH_SHORT).show()
                }
            }
        },
        onConfirmInstall = { isEmbed ->
            val file = viewModel.getTempFile()
            val moduleId = viewModel.uiState.value.tempModuleName
            if (file != null && moduleId != null) viewModel.runOperation {
                try {
                    handleModuleInstall(appContext, file, moduleId, isEmbed, viewModel, showToast, taskCenter)
                } finally {
                    viewModel.dismissInstallDialog()
                    viewModel.clearTempFile()
                }
            }
        },
        onDismissInstallDialog = {
            if (!viewModel.uiState.value.isBusy) {
                viewModel.dismissInstallDialog()
                viewModel.clearTempFile()
            }
        },
        onRequestUninstall = { moduleId ->
            if (!confirmingUninstall && !viewModel.uiState.value.isBusy) {
                confirmingUninstall = true
                scope.launch {
                    try {
                        val result = confirmDialog.awaitConfirm(
                            title = context.getString(R.string.confirm_uninstall_title_with_filename),
                            content = context.getString(R.string.confirm_uninstall_content, moduleId),
                            confirm = context.getString(R.string.uninstall),
                            dismiss = context.getString(R.string.cancel)
                        )
                        if (result == ConfirmResult.Confirmed) viewModel.runOperation {
                            handleModuleUninstall(appContext, moduleId, showToast, viewModel, taskCenter)
                        }
                    } finally {
                        confirmingUninstall = false
                    }
                }
            }
        },
        onShowInputDialog = viewModel::showInputDialog,
        onHideInputDialog = viewModel::hideInputDialog,
        onInputArgsChange = viewModel::updateInputArgs,
        onExecuteControl = {
            viewModel.runOperation {
                val result = viewModel.executeControl()
                showToast(if (result == 0) appContext.getString(R.string.kpm_control_success)
                    else appContext.getString(R.string.config_exit_code, result))
            }
        }
    )
    when (LocalUiMode.current) {
        UiMode.Miuix -> KpmMiuix(viewModel, actions, bottomInnerPadding)
        UiMode.Material -> KpmMaterial(viewModel, actions, bottomInnerPadding)
    }
}

private suspend fun handleModuleInstall(
    context: Context,
    tempFile: File,
    moduleId: String,
    isEmbed: Boolean,
    viewModel: KpmViewModel,
    showToast: suspend (String) -> Unit,
    taskCenter: TaskCenter,
) {
    var saved = false
    val task = runCatching {
        taskCenter.start(TaskKind.INSTALL_KPM, "安装 KPM 模块 $moduleId", TaskRisk.HIGH)
            .also { taskCenter.update(it.id, stage = "安装中", detail = "用户已确认 KPM 安装") }
    }.getOrNull()
    try {
        val result = withContext(Dispatchers.IO) {
            require(isSafeKpmModuleId(moduleId))
            if (isEmbed) {
                val targetPath = "/data/adb/kpm/$moduleId.kpm"
                val copy = getRootShell().newJob().add(
                    "mkdir -p /data/adb/kpm && cp ${SuSFSConfig.shellQuote(tempFile.absolutePath)} ${SuSFSConfig.shellQuote(targetPath)}"
                ).to(ArrayList(), ArrayList()).exec()
                check(copy.isSuccess) {
                    copy.err.joinToString("\n").ifBlank { context.getString(R.string.config_exit_code, copy.code) }
                }
                saved = true
            }
            check(loadKpmModule(tempFile.absolutePath)) { context.getString(R.string.config_command_rejected) }
            val runtime = resolveRuntimeStatus(null, true, probeKpmModule(moduleId))
            ConfigResult(moduleId, saved, runtime)
        }
        viewModel.setOperationResult(result)
        task?.let {
            runCatching {
                if (result.runtime == ConfigRuntimeStatus.APPLIED || result.runtime == ConfigRuntimeStatus.REBOOT_REQUIRED) {
                    taskCenter.succeed(it.id, "KPM 已安装${if (result.saved == true) "并写入持久目录" else "；持久状态需复核"}")
                } else {
                    taskCenter.fail(it.id, "KPM 安装结果：${result.runtime.name}${result.reason?.let { reason -> "；$reason" }.orEmpty()}")
                }
            }
        }
        showToast(result.description(context))
    } catch (e: CancellationException) {
        task?.let { runCatching { taskCenter.fail(it.id, "KPM 操作被中断，实际执行结果未知") } }
        throw e
    } catch (e: Exception) {
        val result = ConfigResult(moduleId, saved, ConfigRuntimeStatus.FAILED,
            e.localizedMessage ?: context.getString(R.string.config_command_rejected))
        viewModel.setOperationResult(result)
        task?.let { runCatching { taskCenter.fail(it.id, "KPM 安装失败：${(e.localizedMessage ?: e.javaClass.simpleName).take(400)}") } }
        showToast(result.description(context))
    }
}

private suspend fun handleModuleUninstall(
    context: Context,
    moduleId: String,
    showToast: suspend (String) -> Unit,
    viewModel: KpmViewModel,
    taskCenter: TaskCenter,
) {
    val task = runCatching {
        taskCenter.start(TaskKind.UNINSTALL_KPM, "卸载 KPM 模块 $moduleId", TaskRisk.HIGH)
            .also { taskCenter.update(it.id, stage = "卸载中", detail = "用户已确认 KPM 卸载") }
    }.getOrNull()
    try {
        val result = withContext(Dispatchers.IO) {
            require(isSafeKpmModuleId(moduleId))
            check(unloadKpmModule(moduleId)) { context.getString(R.string.config_command_rejected) }
            // ksud can exit successfully even when the kernel rejects unloading.
            // Confirm removal before deleting the boot-time copy.
            val loaded = probeKpmModule(moduleId)
            check(loaded == false) { context.getString(R.string.config_command_rejected) }
            val removal = getRootShell().newJob().add(
                "rm -f -- ${SuSFSConfig.shellQuote("/data/adb/kpm/$moduleId.kpm")}"
            ).to(ArrayList(), ArrayList()).exec()
            ConfigResult(moduleId, if (removal.isSuccess) false else null,
                ConfigRuntimeStatus.APPLIED,
                if (removal.isSuccess) null else removal.err.joinToString("\n").ifBlank {
                    context.getString(R.string.config_exit_code, removal.code)
                })
        }
        viewModel.setOperationResult(result)
        task?.let {
            runCatching {
                if (result.runtime == ConfigRuntimeStatus.APPLIED && result.saved == false) {
                    taskCenter.succeed(it.id, "KPM 已卸载并移除持久副本")
                } else {
                    taskCenter.fail(it.id, "KPM 已尝试卸载，但持久状态未确认${result.reason?.let { reason -> "；$reason" }.orEmpty()}")
                }
            }
        }
        showToast(result.description(context))
    } catch (e: CancellationException) {
        task?.let { runCatching { taskCenter.fail(it.id, "KPM 操作被中断，实际执行结果未知") } }
        throw e
    } catch (e: Exception) {
        val result = ConfigResult(moduleId, null, ConfigRuntimeStatus.FAILED,
            e.localizedMessage ?: context.getString(R.string.config_command_rejected))
        viewModel.setOperationResult(result)
        task?.let { runCatching { taskCenter.fail(it.id, "KPM 卸载失败：${(e.localizedMessage ?: e.javaClass.simpleName).take(400)}") } }
        showToast(result.description(context))
    }
}

private fun probeKpmModule(moduleId: String): Boolean? = try {
    listKpmModules().lineSequence().any { it.trim() == moduleId }
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}
