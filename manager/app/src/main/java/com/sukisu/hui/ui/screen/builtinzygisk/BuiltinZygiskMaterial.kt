package com.sukisu.hui.ui.screen.builtinzygisk

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import com.sukisu.hui.ui.component.material.ExpressiveScaffold

/**
 * Built-in Zygisk dashboard, Material skin.
 *
 * Deliberately an orchestrator: the state, the section order and the scaffold. Everything that
 * renders lives in `BuiltinZygiskParts`, which is what keeps this composable under the size
 * budget instead of drifting back to 300 lines.
 */
@Composable
internal fun BuiltinZygiskMaterial(
    uiState: BuiltinZygiskUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSwitch: (String, String) -> Unit,
    onToggleInjected: (String) -> Unit,
    onSetOption: (String, String) -> Unit,
    onToggleGroup: () -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    ExpressiveScaffold(
        topBar = {
            BuiltinZygiskTopBarMaterial(
                onBack = onBack,
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .nestedScroll(scrollBehavior.nestedScrollConnection)
        ) {
            AnimatedVisibility(visible = uiState.isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(HuiSpacing.l),
                contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp)
            ) {
                item {
                    BuiltinZygiskStatusCardMaterial(
                        uiState = uiState,
                        onRefresh = onRefresh,
                        onToggleInjected = onToggleInjected,
                        onToggleGroup = onToggleGroup,
                    )
                }

                item {
                    BuiltinZygiskOptionsSectionMaterial(
                        config = uiState.config,
                        onSetOption = onSetOption,
                    )
                }

                item { BuiltinZygiskModulesHeadingMaterial() }

                if (uiState.zygiskModules.isEmpty()) {
                    item { BuiltinZygiskEmptyModulesMaterial() }
                } else {
                    item {
                        BuiltinZygiskModuleListMaterial(
                            uiState = uiState,
                            onSwitch = onSwitch,
                        )
                    }
                }
            }
        }
    }
}
