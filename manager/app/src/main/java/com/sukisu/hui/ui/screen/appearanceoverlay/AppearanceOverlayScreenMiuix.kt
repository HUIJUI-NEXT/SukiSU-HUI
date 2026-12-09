package com.sukisu.hui.ui.screen.appearanceoverlay

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.sukisu.hui.R
import com.sukisu.hui.ui.screen.settings.SettingsUiState
import com.sukisu.hui.ui.theme.LocalBackgroundImagePath
import com.sukisu.hui.ui.theme.LocalEnableBlur
import com.sukisu.hui.ui.util.AppearanceOverlayData
import com.sukisu.hui.ui.util.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

/**
 * Appearance overlay screen, Miuix skin.
 *
 * The twin of `AppearanceOverlayScreenMaterial`: same sections, same order. The blur-aware scaffold
 * lives in [OverlayScaffoldMiuix] and the sections in [OverlayBodyMiuix].
 */
@Composable
fun AppearanceOverlayScreenMiuix(
    state: SettingsUiState,
    data: AppearanceOverlayData,
    actions: AppearanceOverlayActions,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val enableBlur = LocalEnableBlur.current
    val backdrop = rememberBlurBackdrop(enableBlur)
    val barBlurActive = backdrop != null
    val hasCustomBackground = LocalBackgroundImagePath.current.isNotEmpty()
    val barColor = if (barBlurActive || hasCustomBackground) Color.Transparent else colorScheme.surface

    OverlayScaffoldMiuix(
        title = stringResource(R.string.appearance_page_title),
        onBack = actions.onBack,
        onResetAll = actions.onResetAll,
        scrollBehavior = scrollBehavior,
        backdrop = backdrop,
        barColor = barColor,
    ) { innerPadding ->
        OverlayBodyMiuix(
            state = state,
            data = data,
            actions = actions,
            innerPadding = innerPadding,
            scrollBehavior = scrollBehavior,
            backdrop = backdrop,
        )
    }
}