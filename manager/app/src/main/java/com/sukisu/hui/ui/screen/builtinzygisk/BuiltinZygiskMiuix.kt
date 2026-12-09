package com.sukisu.hui.ui.screen.builtinzygisk

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import com.sukisu.hui.ui.component.miuix.AppScaffold
import com.sukisu.hui.ui.theme.LocalBackgroundImagePath
import com.sukisu.hui.ui.theme.LocalEnableBlur
import com.sukisu.hui.ui.util.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * Built-in Zygisk dashboard, Miuix skin.
 *
 * The twin of `BuiltinZygiskMaterial`: same sections, same order, same callbacks. Each section body
 * lives in `BuiltinZygiskParts`, so a change on one skin has an obvious counterpart in the other.
 */
@Composable
fun BuiltinZygiskMiuix(
    uiState: BuiltinZygiskUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSwitch: (String, String) -> Unit,
    onToggleInjected: (String) -> Unit,
    onSetOption: (String, String) -> Unit,
    onToggleGroup: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val enableBlur = LocalEnableBlur.current
    val backdrop = rememberBlurBackdrop(enableBlur)
    val hasCustomBackground = LocalBackgroundImagePath.current.isNotEmpty()
    val barColor = if (backdrop != null || hasCustomBackground) Color.Transparent else colorScheme.surface

    AppScaffold(
        topBar = {
            BuiltinZygiskTopBarMiuix(
                onBack = onBack,
                scrollBehavior = scrollBehavior,
                barColor = barColor,
                backdrop = backdrop,
            )
        },
        contentWindowInsets = WindowInsets.systemBars.add(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Horizontal),
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                .fillMaxHeight()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.l),
            contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp),
        ) {
            item {
                BuiltinZygiskStatusCardMiuix(
                    uiState = uiState,
                    onRefresh = onRefresh,
                    onToggleInjected = onToggleInjected,
                    onToggleGroup = onToggleGroup,
                )
            }

            item {
                BuiltinZygiskOptionsSectionMiuix(
                    config = uiState.config,
                    onSetOption = onSetOption,
                )
            }

            item { BuiltinZygiskModulesHeadingMiuix() }

            if (uiState.zygiskModules.isEmpty()) {
                item { BuiltinZygiskEmptyModulesMiuix() }
            } else {
                item {
                    BuiltinZygiskModuleListMiuix(
                        uiState = uiState,
                        onSwitch = onSwitch,
                    )
                }
            }
        }
    }
}
