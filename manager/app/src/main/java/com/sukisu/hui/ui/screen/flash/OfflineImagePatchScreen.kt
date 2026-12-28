package com.sukisu.hui.ui.screen.flash

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.sukisu.hui.R
import com.sukisu.hui.ui.navigation3.LocalNavigator
import com.sukisu.hui.ui.util.patchHuiImage
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun OfflineImagePatchScreen(
    request: FlashIt.PatchLocalImage,
    onBackEnabledChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    var resultPath by rememberSaveable(request) { mutableStateOf<String?>(null) }
    var failure by rememberSaveable(request) { mutableStateOf<String?>(null) }
    var exportMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var exporting by remember { mutableStateOf(false) }
    val result = resultPath?.let(::File)?.takeIf { it.isFile }
    val patching = result == null && failure == null
    val canClose = !patching && !exporting
    val close: () -> Unit = {
        if (canClose) {
            result?.delete()
            result?.parentFile?.delete()
            navigator.pop()
        }
    }

    val saveImage = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { destination ->
        if (destination != null && result != null) {
            exporting = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val stream = context.contentResolver.openOutputStream(destination, "w")
                            ?: error(context.getString(R.string.install_image_export_failed))
                        stream.use { out -> result.inputStream().use { input -> input.copyTo(out) } }
                    }
                    exportMessage = context.getString(R.string.install_image_saved)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    exportMessage = context.getString(R.string.install_image_export_failed)
                } finally {
                    exporting = false
                }
            }
        }
    }

    SideEffect { onBackEnabledChange(canClose) }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        onBackCompleted = close,
    )
    LaunchedEffect(request) {
        if (patching) {
            try {
                resultPath = patchHuiImage(context, request.boot, request.lkm).absolutePath
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = error.message ?: context.getString(R.string.install_patch_failed)
            }
        }
    }

    Scaffold { padding ->
        PatchImageContent(
            padding, patching, exporting, canClose, result != null, failure, exportMessage,
            save = { saveImage.launch("SukiSU_HUI_patched.img") },
            close = close,
        )
    }
}

@Composable
private fun PatchImageContent(
    padding: PaddingValues,
    patching: Boolean,
    exporting: Boolean,
    canClose: Boolean,
    hasOutput: Boolean,
    failure: String?,
    exportMessage: String?,
    save: () -> Unit,
    close: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.install_offline_title), style = MaterialTheme.typography.headlineMedium)
        Text(stringResource(R.string.install_offline_summary), style = MaterialTheme.typography.bodyMedium)
        if (patching || exporting) CircularProgressIndicator()
        failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        exportMessage?.let { Text(it) }
        if (hasOutput) {
            Button(onClick = save, enabled = !exporting) {
                Text(stringResource(R.string.install_image_save))
            }
        }
        TextButton(onClick = close, enabled = canClose) {
            Text(stringResource(android.R.string.cancel))
        }
    }
}
