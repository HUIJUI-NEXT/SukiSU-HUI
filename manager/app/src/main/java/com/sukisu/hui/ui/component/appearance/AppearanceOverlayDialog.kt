package com.sukisu.hui.ui.component.appearance

import com.sukisu.hui.design.tokens.HuiSpacing
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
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
import com.sukisu.hui.ui.util.AppearanceOverlayData
import com.sukisu.hui.ui.util.AppearanceOverlayStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Editor for the static appearance overlay. The JSON is validated only on Apply/Import, never
 * per keystroke and never during composition.
 */
@Composable
fun AppearanceOverlayDialog(
    show: Boolean,
    initialJson: String,
    onDismissRequest: () -> Unit,
    onApply: (AppearanceOverlayData) -> Unit,
    onReset: () -> Unit,
) {
    if (!show) return

    val resources = LocalResources.current
    val miuix = LocalUiMode.current == UiMode.Miuix
    var text by rememberSaveable(initialJson) {
        mutableStateOf(
            if (initialJson.isBlank()) {
                AppearanceOverlayStore.encodePretty(AppearanceOverlayData())
            } else {
                runCatching {
                    AppearanceOverlayStore.parse(initialJson).getOrThrow()
                }.map { AppearanceOverlayStore.encodePretty(it.data) }
                    .getOrDefault(initialJson)
            }
        )
    }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingExport by rememberSaveable { mutableStateOf("") }

    fun apply() {
        AppearanceOverlayStore.parse(text)
            .onSuccess {
                error = null
                onApply(it.data)
                onDismissRequest()
            }
            .onFailure {
                error = resources.getString(
                    R.string.appearance_overlay_invalid,
                    it.message.orEmpty(),
                )
            }
    }

    val exportFileName = stringResource(R.string.appearance_overlay_file_name)
    val fileLaunchers = rememberOverlayFileLaunchers(
        exportPayload = { pendingExport },
        onLoaded = { raw ->
            text = AppearanceOverlayStore.parse(raw).getOrNull()
                ?.let { AppearanceOverlayStore.encodePretty(it.data) }
                ?: raw
            error = null
        },
        onReadFailed = {
            error = resources.getString(R.string.appearance_overlay_read_failed)
        },
    )
    val editor: @Composable () -> Unit = {
        AppearanceEditor(
            text = text,
            onTextChange = { text = it; error = null },
            error = error,
            miuix = miuix,
            onPreset = { preset ->
                // Presets describe text colours; keep the user's current image effects.
                val currentImage = AppearanceOverlayStore.parse(text).getOrNull()?.data?.image
                text = AppearanceOverlayStore.encodePretty(
                    preset.data.copy(image = currentImage),
                )
                error = null
            },
            onImport = { fileLaunchers.importFile() },
            onExport = {
                pendingExport = text
                fileLaunchers.exportFile(exportFileName)
            },
            onReset = {
                onReset()
                onDismissRequest()
            },
        )
    }

    AppearanceOverlayDialogChrome(
        onDismissRequest = onDismissRequest,
        onApply = { apply() },
        editor = editor,
    )
}

@Composable
private fun AppearanceEditor(
    text: String,
    onTextChange: (String) -> Unit,
    error: String?,
    miuix: Boolean,
    onPreset: (OverlayPreset) -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onReset: () -> Unit,
) {
    val (onSurface, primary, surface, errorColor, outlineColor) = overlayEditorPalette(miuix)

    Column {
        SchemaNote(
            text = stringResource(R.string.appearance_overlay_schema_hint),
            color = onSurface.copy(alpha = 0.8f),
            miuix = miuix,
        )
        Spacer(Modifier.height(10.dp))
        EditorNote(
            text = stringResource(R.string.appearance_overlay_presets),
            color = primary,
            miuix = miuix,
        )
        Spacer(Modifier.height(2.dp))
        OverlayPresetList(
            surface = surface,
            outlineColor = outlineColor,
            primary = primary,
            miuix = miuix,
            onPreset = onPreset,
        )
        Spacer(Modifier.height(6.dp))
        EditorNote(
            text = stringResource(R.string.appearance_preset_apply_summary),
            color = onSurface.copy(alpha = 0.65f),
            miuix = miuix,
        )
        Spacer(Modifier.height(10.dp))
        EditorNote(
            text = stringResource(R.string.appearance_overlay_editor_label),
            color = onSurface,
            miuix = miuix,
        )
        Spacer(Modifier.height(4.dp))
        OverlayJsonField(
            text = text,
            onTextChange = onTextChange,
            surface = surface,
            outlineColor = outlineColor,
            onSurface = onSurface,
            primary = primary,
        )
        if (error != null) {
            Spacer(Modifier.height(6.dp))
            EditorNote(text = error, color = errorColor, miuix = miuix)
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Spacer(Modifier.height(6.dp))
            EditorNote(
                text = stringResource(R.string.appearance_overlay_sharpen_api_notice),
                color = primary,
                miuix = miuix,
            )
        }
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(outlineColor.copy(alpha = 0.18f)),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextAction(
                text = stringResource(R.string.appearance_overlay_import),
                color = primary,
                miuix = miuix,
                onClick = onImport,
            )
            TextAction(
                text = stringResource(R.string.appearance_overlay_export),
                color = primary,
                miuix = miuix,
                onClick = onExport,
            )
            Spacer(Modifier.weight(1f))
            TextAction(
                text = stringResource(R.string.appearance_overlay_reset),
                color = errorColor,
                miuix = miuix,
                onClick = onReset,
            )
        }
    }
}

@Composable
internal fun PresetEntry(
    title: String,
    color: androidx.compose.ui.graphics.Color,
    miuix: Boolean,
    onClick: () -> Unit,
) {
    if (miuix) {
        MiuixText(
            text = title,
            color = color,
            style = MiuixTheme.textStyles.body1,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        )
    } else {
        MaterialText(
            text = title,
            color = color,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun SchemaNote(
    text: String,
    color: androidx.compose.ui.graphics.Color,
    miuix: Boolean,
) {
    if (miuix) {
        MiuixText(
            text = text,
            color = color,
            style = MiuixTheme.textStyles.body2.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 15.sp,
            ),
        )
    } else {
        MaterialText(
            text = text,
            color = color,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 15.sp,
            ),
        )
    }
}

@Composable
private fun EditorNote(
    text: String,
    color: androidx.compose.ui.graphics.Color,
    miuix: Boolean,
) {
    if (miuix) {
        MiuixText(
            text = text,
            color = color,
            style = MiuixTheme.textStyles.body2,
        )
    } else {
        MaterialText(
            text = text,
            color = color,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun TextAction(
    text: String,
    color: androidx.compose.ui.graphics.Color,
    miuix: Boolean,
    onClick: () -> Unit,
) {
    if (miuix) {
        MiuixText(
            text = text,
            color = color,
            style = MiuixTheme.textStyles.body2,
            modifier = Modifier
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        )
    } else {
        MaterialText(
            text = text,
            color = color,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}
