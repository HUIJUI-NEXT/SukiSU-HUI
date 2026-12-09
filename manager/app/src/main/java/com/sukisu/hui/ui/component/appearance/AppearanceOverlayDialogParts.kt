package com.sukisu.hui.ui.component.appearance

import com.sukisu.hui.design.tokens.HuiRadius
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as MaterialText
import androidx.compose.material3.TextButton as MaterialTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sukisu.hui.R
import com.sukisu.hui.ui.LocalUiMode
import com.sukisu.hui.ui.UiMode
import com.sukisu.hui.ui.component.material.ExpressiveDialog
import com.sukisu.hui.ui.util.AppearanceOverlayStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Colour set the overlay editor draws with, resolved once per ui mode. */
internal data class OverlayEditorPalette(
    val onSurface: Color,
    val primary: Color,
    val surface: Color,
    val errorColor: Color,
    val outlineColor: Color,
)

@Composable
internal fun overlayEditorPalette(miuix: Boolean): OverlayEditorPalette {
    val onSurface = if (miuix) {
        MiuixTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val primary = if (miuix) {
        MiuixTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.primary
    }
    val surface = if (miuix) {
        MiuixTheme.colorScheme.surfaceContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val errorColor = if (miuix) {
        MiuixTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.error
    }
    val outlineColor = if (miuix) {
        MiuixTheme.colorScheme.outline
    } else {
        MaterialTheme.colorScheme.outline
    }
    return OverlayEditorPalette(
        onSurface = onSurface,
        primary = primary,
        surface = surface,
        errorColor = errorColor,
        outlineColor = outlineColor,
    )
}

/** Import / export launchers for the overlay JSON document. */
internal class OverlayFileLaunchers(
    val importFile: () -> Unit,
    val exportFile: (String) -> Unit,
)

@Composable
internal fun rememberOverlayFileLaunchers(
    exportPayload: () -> String,
    onLoaded: (String) -> Unit,
    onReadFailed: () -> Unit,
): OverlayFileLaunchers {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        AppearanceOverlayStore.readText(stream)
                    } ?: error("empty")
                }
            }
            loaded.onSuccess { raw -> onLoaded(raw) }.onFailure { onReadFailed() }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val textToWrite = exportPayload()
        scope.launch {
            val written = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(textToWrite.toByteArray(Charsets.UTF_8))
                    } ?: error("empty")
                }
            }
            if (written.isFailure) {
                Toast.makeText(
                    context,
                    R.string.appearance_overlay_write_failed,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    return OverlayFileLaunchers(
        importFile = {
            importLauncher.launch(
                arrayOf("application/json", "text/plain", "application/octet-stream"),
            )
        },
        exportFile = { fileName -> exportLauncher.launch(fileName) },
    )
}

/** Dialog chrome (miuix overlay vs material dialog) around the shared editor body. */
@Composable
internal fun AppearanceOverlayDialogChrome(
    onDismissRequest: () -> Unit,
    onApply: () -> Unit,
    editor: @Composable () -> Unit,
) {
    when (LocalUiMode.current) {
        UiMode.Miuix -> OverlayDialog(
            show = true,
            title = stringResource(R.string.appearance_overlay_dialog_title),
            summary = stringResource(R.string.appearance_overlay_dialog_message),
            onDismissRequest = onDismissRequest,
            insideMargin = DpSize(0.dp, 24.dp),
            content = {
                Column(modifier = Modifier.heightIn(max = 520.dp)) {
                    LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                        item { editor() }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.padding(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        MiuixTextButton(
                            text = stringResource(R.string.cancel),
                            onClick = onDismissRequest,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(20.dp))
                        MiuixTextButton(
                            text = stringResource(R.string.appearance_overlay_apply),
                            onClick = onApply,
                            modifier = Modifier.weight(1f),
                            colors = top.yukonga.miuix.kmp.basic.ButtonDefaults.textButtonColorsPrimary(),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            },
        )

        UiMode.Material -> ExpressiveDialog(
            onDismissRequest = onDismissRequest,
            title = { MaterialText(stringResource(R.string.appearance_overlay_dialog_title)) },
            text = { editor() },
            confirmButton = {
                MaterialTextButton(onClick = onApply) {
                    MaterialText(stringResource(R.string.appearance_overlay_apply))
                }
            },
            dismissButton = {
                MaterialTextButton(onClick = onDismissRequest) {
                    MaterialText(stringResource(R.string.cancel))
                }
            },
        )
    }
}

/** The static preset list; each row replaces the text colours of the overlay document. */
@Composable
internal fun OverlayPresetList(
    surface: Color,
    outlineColor: Color,
    primary: Color,
    miuix: Boolean,
    onPreset: (OverlayPreset) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(surface, RoundedCornerShape(HuiRadius.small))
            .border(1.dp, outlineColor.copy(alpha = 0.2f), RoundedCornerShape(HuiRadius.small)),
    ) {
        OverlayPresets.forEachIndexed { index, preset ->
            if (index > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(outlineColor.copy(alpha = 0.18f)),
                )
            }
            PresetEntry(
                title = stringResource(preset.titleRes),
                color = primary,
                miuix = miuix,
                onClick = { onPreset(preset) },
            )
        }
    }
}

/** The raw JSON editor box. */
@Composable
internal fun OverlayJsonField(
    text: String,
    onTextChange: (String) -> Unit,
    surface: Color,
    outlineColor: Color,
    onSurface: Color,
    primary: Color,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .background(surface, RoundedCornerShape(HuiRadius.small))
            .border(1.dp, outlineColor.copy(alpha = 0.25f), RoundedCornerShape(HuiRadius.small))
            .padding(12.dp),
    ) {
        BasicTextField(
            value = text,
            onValueChange = onTextChange,
            textStyle = TextStyle(
                color = onSurface,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
            ),
            cursorBrush = SolidColor(primary),
            modifier = Modifier.fillMaxWidth().heightIn(max = 196.dp),
        )
    }
}
