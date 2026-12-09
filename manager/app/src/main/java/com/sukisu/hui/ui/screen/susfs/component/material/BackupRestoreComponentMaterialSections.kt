package com.sukisu.hui.ui.screen.susfs.component.material

import com.sukisu.hui.design.tokens.HuiSpacing
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.screen.susfs.util.BackupData
import com.sukisu.hui.ui.screen.susfs.util.SuSFSManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date

/** Launchers, dialogs and the action row used by [BackupRestoreComponentMaterial]. */

/** Writes a fresh backup into the document the user picked. */
@Composable
internal fun rememberBackupCreateLauncher(
    scope: CoroutineScope,
    onInternalLoading: (Boolean) -> Unit,
    onLoadingChange: (Boolean) -> Unit,
    onDone: () -> Unit
): ActivityResultLauncher<String> {
    val context = LocalContext.current
    return rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let { fileUri ->
            scope.launch {
                try {
                    onInternalLoading(true)
                    onLoadingChange(true)
                    withContext(Dispatchers.IO) {
                        val tempFile = File.createTempFile("susfs_backup_", ".json", context.cacheDir)
                        try {
                            if (SuSFSManager.createBackup(context, tempFile.absolutePath)) {
                                val output = context.contentResolver.openOutputStream(fileUri)
                                    ?: throw java.io.IOException("Unable to open backup destination")
                                output.use { stream -> tempFile.inputStream().use { it.copyTo(stream) } }
                            }
                        } finally {
                            tempFile.delete()
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e.printStackTrace()
                } finally {
                    onInternalLoading(false)
                    onLoadingChange(false)
                    onDone()
                }
            }
        }
    }
}

/** Stages the picked document and validates it before the confirmation dialog opens. */
@Composable
internal fun rememberRestoreOpenLauncher(
    scope: CoroutineScope,
    onInternalLoading: (Boolean) -> Unit,
    onLoadingChange: (Boolean) -> Unit,
    onPrepared: (String, BackupData) -> Unit,
    onDone: () -> Unit
): ActivityResultLauncher<Array<String>> {
    val context = LocalContext.current
    return rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { fileUri ->
            scope.launch {
                try {
                    onInternalLoading(true)
                    onLoadingChange(true)
                    val prepared = withContext(Dispatchers.IO) {
                        val tempFile = File.createTempFile("susfs_restore_", ".json", context.cacheDir)
                        try {
                            val input = context.contentResolver.openInputStream(fileUri)
                                ?: throw java.io.IOException("Unable to open backup file")
                            input.use { stream -> tempFile.outputStream().use { stream.copyTo(it) } }
                            val backup = SuSFSManager.validateBackupFile(tempFile.absolutePath)
                            if (backup == null) {
                                tempFile.delete()
                                null
                            } else tempFile.absolutePath to backup
                        } catch (e: Exception) {
                            tempFile.delete()
                            throw e
                        }
                    }
                    if (prepared != null) {
                        onPrepared(prepared.first, prepared.second)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e.printStackTrace()
                } finally {
                    onInternalLoading(false)
                    onLoadingChange(false)
                    onDone()
                }
            }
        }
    }
}

@Composable
internal fun BackupDialogMaterial(
    show: Boolean,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onBackup: () -> Unit
) {
    if (!show) return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.susfs_backup_title)) },
        text = { Text(stringResource(R.string.susfs_backup_description)) },
        confirmButton = {
            TextButton(
                onClick = onBackup,
                enabled = enabled
            ) {
                Text(stringResource(R.string.susfs_backup_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
internal fun RestoreDialogMaterial(
    show: Boolean,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onSelectFile: () -> Unit
) {
    if (!show) return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.susfs_restore_title)) },
        text = { Text(stringResource(R.string.susfs_restore_description)) },
        confirmButton = {
            TextButton(
                onClick = onSelectFile,
                enabled = enabled
            ) {
                Text(stringResource(R.string.susfs_restore_select_file))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
internal fun RestoreConfirmDialogMaterial(
    show: Boolean,
    backupInfo: BackupData?,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    if (!show || backupInfo == null) return
    val info = backupInfo
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.susfs_restore_confirm_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.s)) {
                Text(stringResource(R.string.susfs_restore_confirm_description))
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)
                    ) {
                        val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", LocalLocale.current.platformLocale)
                        Text(
                            text = stringResource(
                                R.string.susfs_backup_info_date,
                                dateFormat.format(Date(info.timestamp))
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = stringResource(R.string.susfs_backup_info_device, info.deviceInfo),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = stringResource(R.string.susfs_backup_info_version, info.version),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = enabled
            ) {
                Text(stringResource(R.string.susfs_restore_confirm))
            }
        },
        dismissButton = {
            TextButton(
                enabled = enabled,
                onClick = onDismiss
            ) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
internal fun BackupRestoreButtonRowMaterial(
    enabled: Boolean,
    onBackupClick: () -> Unit,
    onRestoreClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .padding(top = 12.dp)
            .fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap)
        ) {
            OutlinedButton(
                onClick = onBackupClick,
                enabled = enabled,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Backup, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.susfs_backup_title))
            }
            OutlinedButton(
                onClick = onRestoreClick,
                enabled = enabled,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Restore, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.susfs_restore_title))
            }
        }
    }
}
