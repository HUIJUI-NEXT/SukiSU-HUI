package com.sukisu.hui.ui.screen.susfs.component.material

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sukisu.hui.ui.screen.susfs.util.BackupData
import com.sukisu.hui.ui.screen.susfs.util.SuSFSManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BackupRestoreComponentMaterial(
    isLoading: Boolean,
    onLoadingChange: (Boolean) -> Unit,
    onConfigReload: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var internalLoading by remember { mutableStateOf(false) }
    val actualLoading = isLoading || internalLoading

    var showBackupDialog by remember { mutableStateOf(false) }
    var showRestoreDialog by remember { mutableStateOf(false) }
    var showRestoreConfirmDialog by remember { mutableStateOf(false) }
    var selectedBackupFile by remember { mutableStateOf<String?>(null) }
    var backupInfo by remember { mutableStateOf<BackupData?>(null) }

    DisposableEffect(selectedBackupFile) {
        val path = selectedBackupFile
        onDispose {
            if (path != null) {
                // Use an independent IO task: leaving this composable cancels its UI scope.
                kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { File(path).delete() }
            }
        }
    }

    // 备份文件选择器
    val backupFileLauncher = rememberBackupCreateLauncher(
        scope = coroutineScope,
        onInternalLoading = { internalLoading = it },
        onLoadingChange = onLoadingChange,
        onDone = { showBackupDialog = false }
    )

    // 还原文件选择器
    val restoreFileLauncher = rememberRestoreOpenLauncher(
        scope = coroutineScope,
        onInternalLoading = { internalLoading = it },
        onLoadingChange = onLoadingChange,
        onPrepared = { path, info ->
            selectedBackupFile = path
            backupInfo = info
            showRestoreConfirmDialog = true
        },
        onDone = { showRestoreDialog = false }
    )

    // 备份对话框
    BackupDialogMaterial(
        show = showBackupDialog,
        enabled = !actualLoading,
        onDismiss = { showBackupDialog = false },
        onBackup = {
            val dateFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
            val timestamp = dateFormat.format(Date())
            backupFileLauncher.launch("SuSFS_Config_$timestamp.susfs_backup")
        }
    )

    // 还原对话框
    RestoreDialogMaterial(
        show = showRestoreDialog,
        enabled = !actualLoading,
        onDismiss = { showRestoreDialog = false },
        onSelectFile = {
            restoreFileLauncher.launch(arrayOf("application/json", "*/*"))
        }
    )

    // 还原确认对话框
    RestoreConfirmDialogMaterial(
        show = showRestoreConfirmDialog,
        backupInfo = backupInfo,
        enabled = !actualLoading,
        onDismiss = {
            showRestoreConfirmDialog = false
            selectedBackupFile = null
            backupInfo = null
        },
        onConfirm = {
            selectedBackupFile?.let { filePath ->
                coroutineScope.launch {
                    try {
                        internalLoading = true
                        onLoadingChange(true)
                        val success = SuSFSManager.restoreFromBackup(context, filePath)
                        if (success) {
                            onConfigReload()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        e.printStackTrace()
                    } finally {
                        internalLoading = false
                        onLoadingChange(false)
                        showRestoreConfirmDialog = false
                        selectedBackupFile = null
                        backupInfo = null
                    }
                }
            }
        }
    )

    // 按钮行
    BackupRestoreButtonRowMaterial(
        enabled = !actualLoading,
        onBackupClick = { showBackupDialog = true },
        onRestoreClick = { showRestoreDialog = true }
    )
}
