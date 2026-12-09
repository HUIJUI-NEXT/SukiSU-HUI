package com.sukisu.hui.ui.screen.susfs.component.miuix

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.miuix.AppCard
import com.sukisu.hui.ui.screen.susfs.util.BackupData
import com.sukisu.hui.ui.screen.susfs.util.SuSFSManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text
import java.io.File

/** Launchers and the action row used by [BackupRestoreComponentMiuix]. */

/** Writes a fresh backup into the document the user picked. */
@Composable
internal fun rememberMiuixBackupCreateLauncher(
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
internal fun rememberMiuixRestoreOpenLauncher(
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
internal fun BackupRestoreButtonRowMiuix(
    enabled: Boolean,
    onBackupClick: () -> Unit,
    onRestoreClick: () -> Unit
) {
    AppCard(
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
            Button(
                onClick = onBackupClick,
                enabled = enabled,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                cornerRadius = 8.dp
            ) {
                Text(
                    text = stringResource(R.string.susfs_backup_title)
                )
            }
            Button(
                onClick = onRestoreClick,
                enabled = enabled,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                cornerRadius = 8.dp
            ) {
                Text(
                    text = stringResource(R.string.susfs_restore_title)
                )
            }
        }
    }
}
