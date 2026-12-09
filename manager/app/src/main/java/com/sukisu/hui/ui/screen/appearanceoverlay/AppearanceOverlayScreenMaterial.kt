package com.sukisu.hui.ui.screen.appearanceoverlay

import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import com.sukisu.hui.ui.component.material.ExpressiveScaffold
import com.sukisu.hui.ui.screen.settings.SettingsUiState
import com.sukisu.hui.ui.util.AppearanceOverlayData

/**
 * Appearance overlay screen, Material skin.
 *
 * Orchestrator only: the scaffold, the mode tab state and the slider effects live in
 * [OverlayBodyMaterial]; the top bar in [OverlayTopBarMaterial]. Both skins take the same cut.
 */
@Composable
fun AppearanceOverlayScreenMaterial(
    state: SettingsUiState,
    data: AppearanceOverlayData,
    actions: AppearanceOverlayActions,
) {
    val scrollBehavior =
        TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    ExpressiveScaffold(
        topBar = {
            OverlayTopBarMaterial(
                actions = actions,
                scrollBehavior = scrollBehavior,
            )
        },
    ) { paddingValues ->
        OverlayBodyMaterial(
            state = state,
            data = data,
            actions = actions,
            paddingValues = paddingValues,
            scrollBehavior = scrollBehavior,
        )
    }
}