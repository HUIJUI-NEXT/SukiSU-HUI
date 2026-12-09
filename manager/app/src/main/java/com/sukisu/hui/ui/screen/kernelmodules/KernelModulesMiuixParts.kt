package com.sukisu.hui.ui.screen.kernelmodules

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.WarningLevel
import com.sukisu.hui.ui.component.miuix.WarningCard
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * The scrolled half of the Miuix kernel-modules page. The scaffold, its top bar and the
 * empty/loading/error states stay in KernelModulesMiuix.kt; everything that lives inside the
 * LazyColumn is here so the entry point reads as scaffold wiring only.
 */
@Composable
internal fun KernelModulesMiuixContent(
    snapshot: KernelModulesSnapshot,
    state: KernelModulesUiState,
    actions: KernelModulesActions,
    padding: PaddingValues,
    backdropModifier: Modifier,
    nestedScrollConnection: NestedScrollConnection,
) {
    val sourceNotice = kernelModulesSourceNotice(snapshot)

    LazyColumn(
        modifier = backdropModifier
            .fillMaxHeight()
            .scrollEndHaptic()
            .overScrollVertical()
            .nestedScroll(nestedScrollConnection)
            .padding(horizontal = 12.dp),
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
        overscrollEffect = null,
    ) {
        item(key = "summary") { SummaryCardMiuix(snapshot) }

        if (sourceNotice != null) {
            item(key = "source-notice") {
                KernelModulesNoticeMiuix(text = sourceNotice, level = WarningLevel.Notice)
            }
        }

        if (!snapshot.dependencyDataAvailable) {
            item(key = "dependency-notice") {
                KernelModulesNoticeMiuix(
                    text = stringResource(R.string.kernel_modules_dependency_unavailable),
                    level = WarningLevel.Notice,
                )
            }
        }

        if (snapshot.hiddenDeviceBlocklistCount > 0) {
            item(key = "hidden-device-blocklist") {
                KernelModulesNoticeMiuix(
                    text = pluralStringResource(
                        R.plurals.kernel_modules_device_blocklist_hidden,
                        snapshot.hiddenDeviceBlocklistCount,
                        snapshot.hiddenDeviceBlocklistCount,
                    ),
                    level = WarningLevel.Notice,
                )
            }
        }

        if (state.failed) {
            item(key = "error-banner") {
                KernelModulesNoticeMiuix(
                    text = stringResource(R.string.kernel_modules_load_failed),
                    level = WarningLevel.Error,
                )
            }
        }

        if (snapshot.entries.isNotEmpty()) {
            item(key = "blocked-title") {
                SmallTitle(
                    text = stringResource(R.string.kernel_modules_section_blocked),
                    modifier = Modifier.padding(top = 4.dp),
                    insideMargin = PaddingValues(start = 16.dp, bottom = 8.dp),
                )
            }
            items(snapshot.entries, key = { it.name }) { entry ->
                ModuleCardMiuix(
                    entry = entry,
                    expanded = entry.name in state.expanded,
                    activeAvailable = snapshot.activeAvailable,
                    dependencyDataAvailable = snapshot.dependencyDataAvailable,
                    onToggle = { actions.onToggleExpanded(entry.name) },
                )
            }
        }

        if (snapshot.suggestedNames.isNotEmpty()) {
            item(key = "suggested-title") {
                SmallTitle(
                    text = stringResource(R.string.kernel_modules_section_suggested),
                    modifier = Modifier.padding(top = 4.dp),
                    insideMargin = PaddingValues(start = 16.dp, bottom = 8.dp),
                )
            }
            item(key = "suggested") {
                SuggestedCardMiuix(snapshot.suggestedNames)
            }
        }

        item(key = "params-title") {
            SmallTitle(
                text = stringResource(R.string.kernel_modules_section_params),
                modifier = Modifier.padding(top = 4.dp),
                insideMargin = PaddingValues(start = 16.dp, bottom = 8.dp),
            )
        }
        item(key = "params") {
            ParamsCardMiuix(snapshot, actions.onCopy)
        }

        item(key = "bottom-inset") {
            Spacer(
                Modifier.height(
                    WindowInsets.navigationBars
                        .asPaddingValues()
                        .calculateBottomPadding() + 4.dp,
                ),
            )
        }
    }
}

/**
 * A one-paragraph notice card. Every banner in this screen is the same shape; only the text and
 * the warning level differ.
 */
@Composable
internal fun KernelModulesNoticeMiuix(
    text: String,
    level: WarningLevel,
) {
    WarningCard(
        message = text,
        modifier = Modifier.fillMaxWidth(),
        level = level,
    )
}
