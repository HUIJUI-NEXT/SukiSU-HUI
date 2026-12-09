package com.sukisu.hui.ui.screen.appearanceoverlay

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider as MaterialDivider
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.appearance.OverlayPresets
import com.sukisu.hui.ui.component.appearance.titleRes
import com.sukisu.hui.ui.component.material.CapsuleSlider
import com.sukisu.hui.ui.component.material.IconTile
import com.sukisu.hui.ui.component.material.SegmentedColumn
import com.sukisu.hui.ui.component.material.SegmentedItemContainer
import com.sukisu.hui.ui.component.material.SegmentedListItem
import com.sukisu.hui.ui.component.miuix.AppCard
import com.sukisu.hui.ui.theme.backgroundAwareCardColors
import com.sukisu.hui.ui.util.AppearanceEffectKey
import com.sukisu.hui.ui.util.AppearanceOverlayData
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.HorizontalDivider as MiuixDivider
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.Slider as MiuixSlider
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

/**
 * Controls of the appearance overlay screen: the image-effect sliders and their commit path, the
 * preset list, and the advanced entry points.
 *
 * A slider writes a draft while it is dragged and calls back into the overlay state only when the
 * gesture ends, so all of that plumbing sits together here rather than next to the layout.
 */

@Composable
internal fun OverlayEffectsCardMaterial(
    sharpenState: SliderState,
    saturationState: SliderState,
    contrastState: SliderState,
    brightnessState: SliderState,
    sharpenSupported: Boolean,
    blurActive: Boolean,
    onCommit: (AppearanceEffectKey, Float, Float) -> Unit,
) {
    SegmentedColumn(modifier = Modifier.padding(horizontal = 16.dp)) {
        item {
            OverlaySectionHeader(
                title = stringResource(R.string.appearance_section_image_effects),
                summary = stringResource(R.string.appearance_section_image_effects_summary),
                icon = Icons.Rounded.Tune,
            )
        }
        item {
            SegmentedItemContainer {
                Column {
                    OverlayEffectSliderMaterial(
                        icon = Icons.Rounded.AutoAwesome,
                        titleRes = R.string.appearance_effect_sharpen,
                        summaryRes = R.string.appearance_effect_sharpen_summary,
                        state = sharpenState,
                        defaultValue = 0f,
                        key = AppearanceEffectKey.SHARPEN,
                        onCommit = onCommit,
                        enabled = sharpenSupported,
                    )
                    if (!sharpenSupported) {
                        OverlayEffectNoticeMaterial(R.string.appearance_overlay_sharpen_api_notice)
                    } else if (blurActive && sharpenState.value > 0f) {
                        OverlayEffectNoticeMaterial(R.string.appearance_effect_sharpen_blur_notice)
                    }
                    MaterialDivider()
                    OverlayEffectSliderMaterial(
                        icon = Icons.Rounded.Colorize,
                        titleRes = R.string.appearance_effect_saturation,
                        summaryRes = R.string.appearance_effect_saturation_summary,
                        state = saturationState,
                        defaultValue = 100f,
                        key = AppearanceEffectKey.SATURATION,
                        onCommit = onCommit,
                    )
                    MaterialDivider()
                    OverlayEffectSliderMaterial(
                        icon = Icons.Rounded.Palette,
                        titleRes = R.string.appearance_effect_contrast,
                        summaryRes = R.string.appearance_effect_contrast_summary,
                        state = contrastState,
                        defaultValue = 100f,
                        key = AppearanceEffectKey.CONTRAST,
                        onCommit = onCommit,
                    )
                    MaterialDivider()
                    OverlayEffectSliderMaterial(
                        icon = Icons.Rounded.Tune,
                        titleRes = R.string.appearance_effect_brightness,
                        summaryRes = R.string.appearance_effect_brightness_summary,
                        state = brightnessState,
                        defaultValue = 0f,
                        key = AppearanceEffectKey.BRIGHTNESS,
                        onCommit = onCommit,
                    )
                }
            }
        }
    }
}

@Composable
private fun OverlayEffectNoticeMaterial(textRes: Int) {
    MaterialText(
        text = stringResource(textRes),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(
            horizontal = 16.dp,
            vertical = 4.dp,
        ),
    )
}

@Composable
private fun OverlayEffectSliderMaterial(
    icon: ImageVector,
    titleRes: Int,
    summaryRes: Int,
    state: SliderState,
    defaultValue: Float,
    key: AppearanceEffectKey,
    onCommit: (AppearanceEffectKey, Float, Float) -> Unit,
    enabled: Boolean = true,
) {
    OverlaySliderBlock(
        icon = icon,
        title = stringResource(titleRes),
        summary = stringResource(summaryRes),
        value = state.value,
        onReset = {
            state.value = defaultValue
            onCommit(key, defaultValue, defaultValue)
        },
    ) {
        CapsuleSlider(
            state = state,
            enabled = enabled,
            onValueChangeFinished = {
                val rounded = state.value.roundToInt().toFloat()
                state.value = rounded
                onCommit(key, rounded, defaultValue)
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun OverlaySliderBlock(
    icon: ImageVector,
    title: String,
    summary: String,
    value: Float,
    onReset: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MaterialIcon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                MaterialText(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                MaterialText(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            MaterialText(
                text = value.roundToInt().toString(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 6.dp),
            )
            androidx.compose.material3.TextButton(
                onClick = onReset,
            ) {
                MaterialText(stringResource(R.string.appearance_effect_reset))
            }
        }
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
internal fun OverlayPresetsCardMaterial(
    data: AppearanceOverlayData,
    actions: AppearanceOverlayActions,
) {
    SegmentedColumn(modifier = Modifier.padding(horizontal = 16.dp)) {
        item {
            OverlaySectionHeader(
                title = stringResource(R.string.appearance_section_presets),
                summary = stringResource(R.string.appearance_section_presets_summary),
                icon = Icons.Rounded.AutoAwesome,
            )
        }
        OverlayPresets.forEach { preset ->
            item {
                SegmentedListItem(
                    onClick = {
                        actions.onUpdate(preset.data.copy(image = data.image))
                    },
                    headlineContent = { MaterialText(stringResource(preset.titleRes)) },
                    supportingContent = {
                        MaterialText(stringResource(R.string.appearance_preset_apply_summary))
                    },
                    leadingContent = {
                        IconTile(Icons.Rounded.AutoAwesome, stringResource(preset.titleRes))
                    },
                )
            }
        }
    }
}

@Composable
internal fun OverlayAdvancedCardMaterial(actions: AppearanceOverlayActions) {
    SegmentedColumn(modifier = Modifier.padding(horizontal = 16.dp)) {
        item {
            SegmentedListItem(
                onClick = actions.onOpenJson,
                headlineContent = {
                    MaterialText(stringResource(R.string.appearance_advanced_json))
                },
                supportingContent = {
                    MaterialText(stringResource(R.string.appearance_advanced_json_summary))
                },
                leadingContent = {
                    IconTile(
                        Icons.Rounded.Description,
                        stringResource(R.string.appearance_advanced_json),
                    )
                },
            )
        }
        item {
            SegmentedListItem(
                onClick = actions.onRequestClear,
                headlineContent = { MaterialText(stringResource(R.string.appearance_clear_all)) },
                supportingContent = {
                    MaterialText(stringResource(R.string.appearance_clear_all_summary))
                },
                leadingContent = {
                    IconTile(
                        Icons.Rounded.Delete,
                        stringResource(R.string.appearance_clear_all),
                    )
                },
            )
        }
    }
}

@Composable
internal fun OverlayEffectsCardMiuix(
    sharpenDraft: Float,
    saturationDraft: Float,
    contrastDraft: Float,
    brightnessDraft: Float,
    onSharpenDraft: (Float) -> Unit,
    onSaturationDraft: (Float) -> Unit,
    onContrastDraft: (Float) -> Unit,
    onBrightnessDraft: (Float) -> Unit,
    sharpenSupported: Boolean,
    backgroundBlurred: Boolean,
    onCommit: (AppearanceEffectKey, Float, Float) -> Unit,
) {
    OverlayCard(
        title = stringResource(R.string.appearance_section_image_effects),
        summary = stringResource(R.string.appearance_section_image_effects_summary),
        icon = Icons.Rounded.Tune,
    ) {
        OverlayEffectSliderMiuix(
            titleRes = R.string.appearance_effect_sharpen,
            summaryRes = R.string.appearance_effect_sharpen_summary,
            value = sharpenDraft,
            valueRange = 0f..100f,
            key = AppearanceEffectKey.SHARPEN,
            defaultValue = 0f,
            enabled = sharpenSupported,
            onDraft = onSharpenDraft,
            onCommit = onCommit,
        )
        if (!sharpenSupported) {
            OverlayEffectNoticeMiuix(R.string.appearance_overlay_sharpen_api_notice)
        } else if (backgroundBlurred && sharpenDraft > 0f) {
            OverlayEffectNoticeMiuix(R.string.appearance_effect_sharpen_blur_notice)
        }
        MiuixDivider()
        OverlayEffectSliderMiuix(
            titleRes = R.string.appearance_effect_saturation,
            summaryRes = R.string.appearance_effect_saturation_summary,
            value = saturationDraft,
            valueRange = 20f..200f,
            key = AppearanceEffectKey.SATURATION,
            defaultValue = 100f,
            onDraft = onSaturationDraft,
            onCommit = onCommit,
        )
        MiuixDivider()
        OverlayEffectSliderMiuix(
            titleRes = R.string.appearance_effect_contrast,
            summaryRes = R.string.appearance_effect_contrast_summary,
            value = contrastDraft,
            valueRange = 20f..200f,
            key = AppearanceEffectKey.CONTRAST,
            defaultValue = 100f,
            onDraft = onContrastDraft,
            onCommit = onCommit,
        )
        MiuixDivider()
        OverlayEffectSliderMiuix(
            titleRes = R.string.appearance_effect_brightness,
            summaryRes = R.string.appearance_effect_brightness_summary,
            value = brightnessDraft,
            valueRange = -100f..100f,
            key = AppearanceEffectKey.BRIGHTNESS,
            defaultValue = 0f,
            onDraft = onBrightnessDraft,
            onCommit = onCommit,
        )
    }
}

@Composable
private fun OverlayEffectNoticeMiuix(textRes: Int) {
    MiuixText(
        text = stringResource(textRes),
        fontSize = 12.sp,
        color = colorScheme.primary,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    )
}

@Composable
private fun OverlayEffectSliderMiuix(
    titleRes: Int,
    summaryRes: Int,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    key: AppearanceEffectKey,
    defaultValue: Float,
    onDraft: (Float) -> Unit,
    onCommit: (AppearanceEffectKey, Float, Float) -> Unit,
    enabled: Boolean = true,
) {
    OverlaySliderRow(
        title = stringResource(titleRes),
        summary = stringResource(summaryRes),
        value = value,
        valueRange = valueRange,
        enabled = enabled,
        onValueChange = onDraft,
        onValueChangeFinished = {
            val rounded = value.roundToInt().toFloat()
            onDraft(rounded)
            onCommit(key, rounded, defaultValue)
        },
        onReset = {
            onDraft(defaultValue)
            onCommit(key, defaultValue, defaultValue)
        },
    )
}

@Composable
private fun OverlaySliderRow(
    title: String,
    summary: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    onReset: () -> Unit,
    enabled: Boolean = true,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                MiuixText(
                    text = title,
                    fontSize = 15.sp,
                    color = colorScheme.onSurface,
                )
                MiuixText(
                    text = summary,
                    fontSize = 12.sp,
                    color = colorScheme.onSurfaceVariantSummary,
                )
            }
            MiuixText(
                text = value.roundToInt().toString(),
                fontSize = 14.sp,
                color = colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(end = 6.dp),
            )
            MiuixIconButton(onClick = onReset) {
                MiuixIcon(
                    imageVector = Icons.Rounded.Restore,
                    contentDescription = stringResource(R.string.appearance_effect_reset),
                    tint = colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        MiuixSlider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            enabled = enabled,
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MiuixText(
                text = valueRange.start.roundToInt().toString(),
                fontSize = 11.sp,
                color = colorScheme.onSurfaceVariantSummary,
            )
            MiuixText(
                text = valueRange.endInclusive.roundToInt().toString(),
                fontSize = 11.sp,
                color = colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
internal fun OverlayPresetsCardMiuix(
    data: AppearanceOverlayData,
    actions: AppearanceOverlayActions,
) {
    OverlayCard(
        title = stringResource(R.string.appearance_section_presets),
        summary = stringResource(R.string.appearance_section_presets_summary),
        icon = Icons.Rounded.AutoAwesome,
    ) {
        OverlayPresets.forEachIndexed { index, preset ->
            if (index > 0) MiuixDivider()
            BasicComponent(
                title = stringResource(preset.titleRes),
                summary = stringResource(R.string.appearance_preset_apply_summary),
                onClick = {
                    actions.onUpdate(preset.data.copy(image = data.image))
                },
            )
        }
    }
}

@Composable
internal fun OverlayAdvancedCardMiuix(actions: AppearanceOverlayActions) {
    AppCard(colors = backgroundAwareCardColors()) {
        BasicComponent(
            title = stringResource(R.string.appearance_advanced_json),
            summary = stringResource(R.string.appearance_advanced_json_summary),
            startAction = {
                MiuixIcon(
                    imageVector = Icons.Rounded.Description,
                    contentDescription = null,
                    tint = colorScheme.onBackground,
                    modifier = Modifier.padding(end = 6.dp),
                )
            },
            onClick = actions.onOpenJson,
        )
        MiuixDivider()
        BasicComponent(
            title = stringResource(R.string.appearance_clear_all),
            summary = stringResource(R.string.appearance_clear_all_summary),
            startAction = {
                MiuixIcon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = null,
                    tint = colorScheme.error,
                    modifier = Modifier.padding(end = 6.dp),
                )
            },
            onClick = actions.onRequestClear,
        )
    }
}
