package com.sukisu.hui.ui.screen.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Style
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.design.style.HuiVisualStyle
import com.sukisu.hui.design.style.LocalHuiVisualStyle
import com.sukisu.hui.ui.component.material.SegmentedDropdownItem
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

/**
 * The skin currently in effect.
 *
 * Read from the composition local rather than from a screen-local copy: the theme root is the
 * single owner of the value, so a skin picked here is reflected by every consumer on the next
 * frame, without the screen having to re-read the repository.
 */
@Composable
fun currentVisualStyle(): HuiVisualStyle = LocalHuiVisualStyle.current

/** Labels in the same order as [HuiVisualStyle.entries], so ordinal is the selected index. */
@Composable
private fun visualStyleLabels(): List<String> = listOf(
    stringResource(R.string.visual_style_classic),
    stringResource(R.string.visual_style_aurora),
    stringResource(R.string.visual_style_paper),
)

/**
 * Miuix-shell row for the skin selector.
 *
 * The row is a dropdown, not a segmented control: the three names are long enough that three
 * segments would clip on a narrow screen.
 */
@Composable
fun VisualStyleSettingMiuix(onSelect: (String) -> Unit) {
    val style = currentVisualStyle()
    val title = stringResource(R.string.settings_visual_style)
    OverlayDropdownPreference(
        title = title,
        summary = stringResource(R.string.settings_visual_style_summary),
        items = visualStyleLabels(),
        startAction = {
            MiuixIcon(
                Icons.Rounded.Style,
                modifier = Modifier.padding(end = 6.dp),
                contentDescription = title,
                tint = colorScheme.onBackground,
            )
        },
        selectedIndex = style.ordinal,
        onSelectedIndexChange = { index ->
            HuiVisualStyle.entries.getOrNull(index)?.let { picked -> onSelect(picked.key) }
        },
    )
}

/** Material-shell counterpart of [VisualStyleSettingMiuix], same items and same order. */
@Composable
fun VisualStyleSettingMaterial(onSelect: (String) -> Unit) {
    val style = currentVisualStyle()
    SegmentedDropdownItem(
        icon = Icons.Rounded.Style,
        title = stringResource(R.string.settings_visual_style),
        summary = stringResource(R.string.settings_visual_style_summary),
        items = visualStyleLabels(),
        selectedIndex = style.ordinal,
        onItemSelected = { index ->
            HuiVisualStyle.entries.getOrNull(index)?.let { picked -> onSelect(picked.key) }
        },
    )
}
