package com.sukisu.hui.ui.screen.kernelmodules

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.material.IconTile
import com.sukisu.hui.ui.component.material.SegmentedColumn
import com.sukisu.hui.ui.component.material.SegmentedListItem
import com.sukisu.hui.ui.component.material.TonalCard

/**
 * The scrolled half of the Material kernel-modules page. The scaffold, its top bar and the
 * empty/loading/error states stay in KernelModulesMaterial.kt; everything that lives inside the
 * LazyColumn is here so the entry point reads as scaffold wiring only.
 */
@Composable
internal fun KernelModulesMaterialContent(
    snapshot: KernelModulesSnapshot,
    state: KernelModulesUiState,
    actions: KernelModulesActions,
    padding: PaddingValues,
    nestedScrollConnection: NestedScrollConnection,
) {
    val sourceNotice = kernelModulesSourceNotice(snapshot)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(nestedScrollConnection)
            .padding(horizontal = 16.dp),
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
    ) {
        item(key = "summary") {
            SummaryCardMaterial(snapshot)
        }

        if (sourceNotice != null) {
            item(key = "source-notice") {
                KernelModulesNoticeMaterial(text = sourceNotice)
            }
        }

        if (!snapshot.dependencyDataAvailable) {
            item(key = "dependency-notice") {
                KernelModulesNoticeMaterial(
                    text = stringResource(R.string.kernel_modules_dependency_unavailable),
                )
            }
        }

        if (snapshot.hiddenDeviceBlocklistCount > 0) {
            item(key = "hidden-device-blocklist") {
                KernelModulesNoticeMaterial(
                    text = pluralStringResource(
                        R.plurals.kernel_modules_device_blocklist_hidden,
                        snapshot.hiddenDeviceBlocklistCount,
                        snapshot.hiddenDeviceBlocklistCount,
                    ),
                )
            }
        }

        if (state.failed) {
            item(key = "error-banner") {
                KernelModulesNoticeMaterial(
                    text = stringResource(R.string.kernel_modules_load_failed),
                    isError = true,
                )
            }
        }

        if (snapshot.entries.isNotEmpty()) {
            item(key = "blocked") {
                SegmentedColumn(
                    title = stringResource(R.string.kernel_modules_section_blocked),
                ) {
                    snapshot.entries.forEach { entry ->
                        item(key = entry.name) {
                            ModuleItemMaterial(
                                entry = entry,
                                expanded = entry.name in state.expanded,
                                activeAvailable = snapshot.activeAvailable,
                                dependencyDataAvailable = snapshot.dependencyDataAvailable,
                                onToggle = {
                                    actions.onToggleExpanded(entry.name)
                                },
                            )
                        }
                    }
                }
            }
        }

        if (snapshot.suggestedNames.isNotEmpty()) {
            item(key = "suggested") {
                SegmentedColumn(
                    title = stringResource(R.string.kernel_modules_section_suggested),
                ) {
                    item(key = "suggested-card") {
                        KernelModulesSuggestedMaterial(snapshot.suggestedNames)
                    }
                }
            }
        }

        item(key = "params") {
            ParamsSectionMaterial(snapshot, actions.onCopy)
        }

        item(key = "bottom-inset") {
            Spacer(
                Modifier.height(
                    WindowInsets.navigationBars
                        .asPaddingValues()
                        .calculateBottomPadding(),
                ),
            )
        }
    }
}

/**
 * A one-paragraph notice card. Every banner in this screen is the same shape; only the text and
 * the error/notice colour pair differ.
 */
@Composable
internal fun KernelModulesNoticeMaterial(
    text: String,
    isError: Boolean = false,
) {
    TonalCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.tertiaryContainer
        },
        contentColor = if (isError) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onTertiaryContainer
        },
        shape = MaterialTheme.shapes.large,
    ) {
        Text(
            text = text,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** The kernel names the device suggests blocking before anything is configured. */
@Composable
internal fun KernelModulesSuggestedMaterial(names: List<String>) {
    SegmentedListItem(
        leadingContent = {
            IconTile(
                icon = Icons.Rounded.Memory,
                contentDescription = null,
            )
        },
        supportingContent = {
            Text(
                text = stringResource(
                    R.string.kernel_modules_suggested_summary,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        headlineContent = {
            Text(
                text = names.joinToString(", "),
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
            )
        },
    )
}
