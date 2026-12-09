package com.sukisu.hui.ui.component.appearance

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as MaterialText
import androidx.compose.material3.TextButton as MaterialTextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.material.ExpressiveDialog
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Colour set the colour picker draws with, resolved once per ui mode. */
internal data class ColorPickerPalette(
    val onSurface: Color,
    val outline: Color,
    val surface: Color,
    val primary: Color,
    val errorColor: Color,
)

@Composable
internal fun colorPickerPalette(miuix: Boolean): ColorPickerPalette {
    val onSurface = if (miuix) {
        MiuixTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val outline = if (miuix) {
        MiuixTheme.colorScheme.outline
    } else {
        MaterialTheme.colorScheme.outline
    }
    val surface = if (miuix) {
        MiuixTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val primary = if (miuix) {
        MiuixTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.primary
    }
    val errorColor = if (miuix) {
        MiuixTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.error
    }
    return ColorPickerPalette(
        onSurface = onSurface,
        outline = outline,
        surface = surface,
        primary = primary,
        errorColor = errorColor,
    )
}

/** Hue and alpha gradient bars with their captions. */
@Composable
internal fun ColorPickerGradientBars(
    hue: Float,
    saturation: Float,
    value: Float,
    alpha: Float,
    surface: Color,
    outline: Color,
    onSurface: Color,
    miuix: Boolean,
    onHueChange: (Float) -> Unit,
    onAlphaChange: (Float) -> Unit,
) {
    GradientBar(
        brush = Brush.horizontalGradient(HueColors),
        fraction = hue / 360f,
        thumbColor = surface,
        outline = outline,
        onChange = { onHueChange((it * 360f).coerceIn(0f, 360f)) },
    )
    PickerLabel(
        text = stringResource(R.string.appearance_picker_hue),
        color = onSurface.copy(alpha = 0.7f),
        miuix = miuix,
    )

    GradientBar(
        brush = Brush.horizontalGradient(
            listOf(
                Color.hsv(hue, saturation, value).copy(alpha = 0f),
                Color.hsv(hue, saturation, value),
            )
        ),
        fraction = alpha,
        thumbColor = surface,
        outline = outline,
        onChange = { onAlphaChange(it.coerceIn(0f, 1f)) },
    )
    PickerLabel(
        text = stringResource(R.string.appearance_picker_alpha),
        color = onSurface.copy(alpha = 0.7f),
        miuix = miuix,
    )
}

/** Dialog chrome (miuix overlay vs material dialog) around the shared picker body. */
@Composable
internal fun ColorPickerDialogChrome(
    miuix: Boolean,
    title: String,
    clearable: Boolean,
    confirmEnabled: Boolean,
    onDismissRequest: () -> Unit,
    onClear: () -> Unit,
    onConfirm: () -> Unit,
    body: @Composable () -> Unit,
) {
    if (miuix) {
        OverlayDialog(
            show = true,
            title = title,
            onDismissRequest = onDismissRequest,
            insideMargin = DpSize(0.dp, 24.dp),
            content = {
                Column(modifier = Modifier.padding(horizontal = 24.dp)) {
                    body()
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s)) {
                        if (clearable) {
                            MiuixTextButton(
                                text = stringResource(R.string.appearance_override_clear),
                                onClick = onClear,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        MiuixTextButton(
                            text = stringResource(R.string.cancel),
                            onClick = onDismissRequest,
                            modifier = Modifier.weight(1f),
                        )
                        MiuixTextButton(
                            text = stringResource(R.string.appearance_picker_apply),
                            onClick = onConfirm,
                            modifier = Modifier.weight(1f),
                            enabled = confirmEnabled,
                            colors = top.yukonga.miuix.kmp.basic.ButtonDefaults.textButtonColorsPrimary(),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            },
        )
    } else {
        ExpressiveDialog(
            onDismissRequest = onDismissRequest,
            title = { MaterialText(title) },
            text = {
                Column {
                    body()
                    if (clearable) {
                        Spacer(Modifier.height(8.dp))
                        MaterialTextButton(onClick = onClear) {
                            MaterialText(stringResource(R.string.appearance_override_clear))
                        }
                    }
                }
            },
            confirmButton = {
                MaterialTextButton(
                    onClick = onConfirm,
                    enabled = confirmEnabled,
                ) {
                    MaterialText(stringResource(R.string.appearance_picker_apply))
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
