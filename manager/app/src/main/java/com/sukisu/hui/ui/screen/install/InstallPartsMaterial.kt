package com.sukisu.hui.ui.screen.install

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.dialog.rememberConfirmDialog
import com.sukisu.hui.ui.component.material.IconTile
import com.sukisu.hui.ui.component.material.SegmentedCheckboxItem
import com.sukisu.hui.ui.component.material.SegmentedColumn
import com.sukisu.hui.ui.component.material.SegmentedColumnScope
import com.sukisu.hui.ui.component.material.SegmentedDropdownItem
import com.sukisu.hui.ui.component.material.SegmentedListItem
import com.sukisu.hui.ui.component.material.SegmentedTextField
import com.sukisu.hui.ui.component.material.TopBarBackButton
import com.sukisu.hui.ui.component.material.expressiveTopAppBarColors
import com.sukisu.hui.ui.kernelFlash.KpmPatchOption
import com.sukisu.hui.ui.util.CustomTextKey
import com.sukisu.hui.ui.util.LkmSelection
import com.sukisu.hui.ui.util.customText

/**
 * Sections of the Material install screen.
 *
 * Cut for cut with `InstallPartsMiuix.kt`: method picker, partition, force backup, LKM, KPM,
 * advanced options, kernel spoof, AnyKernel3 slot row and the primary button each have their own
 * function. Material draws partition, force backup and LKM as the items of one segmented column,
 * so those three are built by [materialSetupItems] instead of by three separate cards.
 * Nothing here decides anything; every decision is already in the ui state.
 */

@Composable
internal fun InstallMaterialContent(
    state: InstallUiState,
    actions: InstallScreenActions,
    scrollBehavior: TopAppBarScrollBehavior,
    innerPadding: PaddingValues,
    isAb: Boolean,
    isGki: Boolean,
) {
    Column(
        modifier = Modifier
            .padding(innerPadding)
            .fillMaxHeight()
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap)
    ) {
        MaterialInstallMethodPicker(
            state = state,
            onSelected = actions.onSelectMethod,
            onDownloadFile = actions.onDownloadFile,
            onSelectBootImage = actions.onSelectBootImage,
        )

        SegmentedColumn(
            modifier = Modifier.padding(horizontal = 16.dp),
            content = materialSetupItems(state, actions, isGki),
        )
        MaterialKpmColumn(state, actions)
        MaterialAdvancedColumn(state, actions)
        MaterialSlotColumn(state, actions, isAb)
        MaterialInstallButton(state, actions)
    }
}

@Composable
internal fun MaterialTopBar(
    onBack: () -> Unit = {},
    scrollBehavior: TopAppBarScrollBehavior? = null
) {
    LargeFlexibleTopAppBar(
        title = { Text(customText(CustomTextKey.PAGE_INSTALL)) },
        navigationIcon = {
            TopBarBackButton(onClick = onBack)
        },
        colors = expressiveTopAppBarColors(),
        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        scrollBehavior = scrollBehavior
    )
}

private fun materialSetupItems(
    state: InstallUiState,
    actions: InstallScreenActions,
    isGki: Boolean,
): List<@Composable () -> Unit> = buildList<@Composable () -> Unit> {
    val isDownload = state.installMethod is InstallMethod.DownloadFile
    val partitionItems = if (isDownload) {
        state.remoteDisplayPartitions
    } else {
        state.displayPartitions
    }
    val partitionIndex = if (isDownload) {
        state.remotePartitionSelectionIndex
    } else {
        state.partitionSelectionIndex
    }
    if (isGki && partitionItems.isNotEmpty() && state.installMethod !is InstallMethod.HorizonKernel) add {
        SegmentedDropdownItem(
            enabled = state.canSelectPartition,
            items = partitionItems,
            selectedIndex = partitionIndex,
            title = if (isDownload) {
                stringResource(R.string.install_select_partition)
            } else {
                "${stringResource(R.string.install_select_partition)} (${state.slotSuffix})"
            },
            onItemSelected = actions.onSelectPartition,
            icon = Icons.Filled.Edit
        )
    }
    if (state.canForceBackup && state.installMethod !is InstallMethod.HorizonKernel) add {
        SegmentedCheckboxItem(
            title = stringResource(R.string.install_force_backup),
            summary = stringResource(R.string.install_force_backup_summary),
            onCheckedChange = actions.onSelectForceBackup,
            checked = state.forceBackup,
        )
    }
    if (isGki && state.installMethod !is InstallMethod.HorizonKernel) add {
        SegmentedListItem(
            leadingContent = {
                IconTile(Icons.AutoMirrored.Filled.DriveFileMove, null)
            },
            headlineContent = { Text(stringResource(R.string.install_upload_lkm_file)) },
            supportingContent = {
                (state.lkmSelection as? LkmSelection.LkmUri)?.let {
                    Text(
                        stringResource(
                            R.string.selected_lkm,
                            it.uri.lastPathSegment ?: "(file)"
                        )
                    )
                }
            },
            trailingContent = {
                if (state.lkmSelection is LkmSelection.LkmUri) {
                    IconButton(onClick = actions.onClearLkm) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(android.R.string.cancel)
                        )
                    }
                } else {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                }
            },
            onClick = actions.onUploadLkm
        )
    }
    // 内置模块：assets/kernel 里 8 个 KMI 全部列出，推荐项排第一并标注。
    // 之前只露一个“匹配本机”的，选错 KMI 时用户完全无从下手。
    if (isGki && state.installMethod !is InstallMethod.HorizonKernel && state.bundledKernels.isNotEmpty()) {
        state.bundledKernels.forEachIndexed { index, entry ->
            add {
                SegmentedListItem(
                    leadingContent = {
                        IconTile(
                            if (index == 0) Icons.Filled.SdStorage else Icons.Filled.Memory,
                            null,
                        )
                    },
                    headlineContent = { Text(entry.kmi) },
                    supportingContent = {
                        Text(
                            if (index == 0) stringResource(R.string.install_bundled_lkm_recommended)
                            else stringResource(R.string.install_bundled_lkm_all)
                        )
                    },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                    },
                    onClick = { actions.onSelectBundledLkm(entry) }
                )
            }
        }
    }
}

@Composable
private fun MaterialKpmColumn(state: InstallUiState, actions: InstallScreenActions) {
    if (state.canPatchKpm) {
        SegmentedColumn(
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            item {
                SegmentedDropdownItem(
                    title = stringResource(R.string.install_kpm_operation),
                    summary = stringResource(R.string.install_kpm_summary),
                    items = listOf(
                        stringResource(R.string.kpm_follow_kernel_file),
                        stringResource(R.string.enable_kpm_patch),
                        stringResource(R.string.enable_kpm_undo_patch)
                    ),
                    selectedIndex = KpmPatchOption.entries.indexOf(state.kpmPatchOption),
                    onItemSelected = { actions.onKpmOptionChange(KpmPatchOption.entries[it]) },
                )
            }
            item(visible = state.canSelectKpmBoot) {
                SegmentedListItem(
                    headlineContent = { Text(stringResource(R.string.install_kpm_manual)) },
                    supportingContent = {
                        Text(state.kpmBootUri?.lastPathSegment ?: stringResource(
                            if (state.installMethod == null) R.string.install_kpm_auto_current_boot
                            else R.string.install_kpm_auto
                        ))
                    },
                    trailingContent = {
                        Icon(
                            Icons.Filled.ExpandMore,
                            stringResource(R.string.expand),
                            Modifier.graphicsLayer { rotationZ = if (state.kpmBootExpanded) 180f else 0f },
                        )
                    },
                    onClick = actions.onToggleKpmBoot,
                )
            }
            item(visible = state.canSelectKpmBoot && state.kpmBootExpanded) {
                SegmentedListItem(
                    headlineContent = { Text(stringResource(R.string.select_file)) },
                    supportingContent = { state.kpmBootUri?.let { Text(it.lastPathSegment.orEmpty()) } },
                    onClick = actions.onPatchKpmFile,
                    trailingContent = {
                        if (state.kpmBootUri != null) {
                            IconButton(onClick = actions.onClearKpmBoot) {
                                Icon(Icons.Filled.Close, stringResource(R.string.install_kpm_clear))
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun MaterialAdvancedColumn(state: InstallUiState, actions: InstallScreenActions) {
    SegmentedColumn(
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        item {
            val rotationState by animateFloatAsState(
                targetValue = if (state.advancedOptionsShown) 180f else 0f,
                label = "RotationAnimation"
            )
            SegmentedListItem(
                headlineContent = { Text(stringResource(R.string.advanced_options)) },
                trailingContent = {
                    Icon(
                        imageVector = Icons.Filled.ExpandMore,
                        contentDescription = stringResource(R.string.expand),
                        modifier = Modifier.graphicsLayer { rotationZ = rotationState }
                    )
                },
                onClick = actions.onAdvancedOptionsClicked
            )
        }
        item(visible = state.advancedOptionsShown) {
            SegmentedCheckboxItem(
                title = stringResource(id = R.string.allow_shell),
                summary = stringResource(id = R.string.allow_shell_summary),
                checked = state.allowShell,
                onCheckedChange = actions.onSelectAllowShell,
            )
        }
        item(visible = state.advancedOptionsShown) {
            SegmentedCheckboxItem(
                title = stringResource(id = R.string.enable_adb),
                summary = stringResource(id = R.string.enable_adb_summary),
                checked = state.enableAdb,
                onCheckedChange = actions.onSelectEnableAdb,
            )
        }
        item(visible = state.advancedOptionsShown) {
            SegmentedCheckboxItem(
                title = stringResource(id = R.string.install_block_modules),
                summary = stringResource(id = R.string.install_block_modules_warning),
                checked = state.blockModulesEnabled,
                onCheckedChange = actions.onSelectBlockModules,
            )
        }
        item(visible = state.advancedOptionsShown && state.blockModulesEnabled) {
            OutlinedTextField(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                value = state.blockModules,
                onValueChange = actions.onBlockModulesChange,
                label = { Text(stringResource(id = R.string.install_block_modules_list)) },
                supportingText = {
                    Text(
                        stringResource(
                            if (state.blockModulesValid) {
                                R.string.install_block_modules_summary
                            } else {
                                R.string.install_block_modules_invalid
                            }
                        )
                    )
                },
                isError = !state.blockModulesValid,
                singleLine = true,
            )
        }
        materialSpoofItems(state, actions)
    }
}

private fun SegmentedColumnScope.materialSpoofItems(
    state: InstallUiState,
    actions: InstallScreenActions,
) {
    item(visible = state.advancedOptionsShown) {
        SegmentedCheckboxItem(
            title = stringResource(id = R.string.kernel_spoof),
            summary = stringResource(id = R.string.kernel_spoof_summary),
            checked = state.spoofEnabled,
            onCheckedChange = actions.onSpoofEnabledChange,
        )
    }
    item(visible = state.advancedOptionsShown && state.spoofEnabled) {
        SegmentedTextField(
            value = state.spoofRelease,
            onValueChange = actions.onSpoofReleaseChange,
            label = stringResource(R.string.kernel_spoof_release),
            singleLine = true
        )
    }
    item(visible = state.advancedOptionsShown && state.spoofEnabled) {
        SegmentedTextField(
            value = state.spoofVersion,
            onValueChange = actions.onSpoofVersionChange,
            label = stringResource(R.string.kernel_spoof_version),
            singleLine = true
        )
    }
}

/** AnyKernel3 刷写 */
@Composable
private fun MaterialSlotColumn(
    state: InstallUiState,
    actions: InstallScreenActions,
    isAb: Boolean,
) {
    (state.installMethod as? InstallMethod.HorizonKernel)?.let { method ->
        SegmentedColumn(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 13.dp),
        ) {
            if (isAb && method.slot != null) {
                item {
                    SegmentedListItem(
                        onClick = { actions.onReopenSlotDialog(method) },
                        leadingContent = {
                            IconTile(Icons.Filled.SdStorage, null)
                        },
                        headlineContent = {
                            Text(
                                stringResource(
                                    id = R.string.selected_slot,
                                    if (method.slot == "a") stringResource(id = R.string.slot_a)
                                    else stringResource(id = R.string.slot_b)
                                )
                            )
                        },
                        trailingContent = {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun MaterialInstallButton(state: InstallUiState, actions: InstallScreenActions) {
    Button(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        enabled = state.canInstall,
        onClick = actions.onNext
    ) { Text(stringResource(R.string.install_next)) }
}

@Composable
private fun MaterialInstallMethodPicker(
    state: InstallUiState,
    onSelected: (InstallMethod) -> Unit,
    onDownloadFile: () -> Unit,
    onSelectBootImage: (InstallMethod) -> Unit,
) {
    val confirmDialog = rememberConfirmDialog(
        onConfirm = {
            onSelected(InstallMethod.DirectInstallToInactiveSlot)
        },
        onDismiss = null
    )
    val dialogTitle = stringResource(android.R.string.dialog_alert_title)
    val dialogContent = stringResource(R.string.install_inactive_slot_warning)

    val onClick = { option: InstallMethod ->
        when (option) {
            is InstallMethod.SelectFile -> onSelectBootImage(option)
            is InstallMethod.HorizonKernel -> onSelectBootImage(option)
            is InstallMethod.DownloadFile -> onDownloadFile()
            is InstallMethod.DirectInstall -> onSelected(option)
            is InstallMethod.DirectInstallToInactiveSlot -> confirmDialog.showConfirm(dialogTitle, dialogContent)
        }
    }

    val haptic = LocalHapticFeedback.current
    key(state.installMethodOptions.size) {
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        ) {
            state.installMethodOptions.forEach { option ->
                MaterialInstallMethodCard(
                    title = stringResource(option.label),
                    summary = option.summary,
                    selected = state.installMethod?.let { option::class == it::class } ?: false,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                        onClick(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun MaterialInstallMethodCard(
    title: String,
    summary: String?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val borderColor by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        label = "install_method_border"
    )
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceBright,
        border = BorderStroke(2.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = null)
            Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                if (!summary.isNullOrBlank()) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
