package com.sukisu.hui.ui.screen.install

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.dialog.rememberConfirmDialog
import com.sukisu.hui.ui.component.miuix.AppCard
import com.sukisu.hui.ui.kernelFlash.KpmPatchOption
import com.sukisu.hui.ui.theme.backgroundAwareColor
import com.sukisu.hui.ui.util.BlurredBar
import com.sukisu.hui.ui.util.CustomTextKey
import com.sukisu.hui.ui.util.LkmSelection
import com.sukisu.hui.ui.util.customText
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.ArrowRight
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.ConvertFile
import top.yukonga.miuix.kmp.icon.extended.ExpandLess
import top.yukonga.miuix.kmp.icon.extended.ExpandMore
import top.yukonga.miuix.kmp.icon.extended.MoveFile
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * Sections of the Miuix install screen.
 *
 * Each section is a pure function of [InstallUiState] plus the callbacks it fires: it renders,
 * it never decides. That is what keeps [InstallScreenMiuix] from growing back into one 380-line
 * composable.
 */

@Composable
internal fun InstallMiuixContent(
    state: InstallUiState,
    actions: InstallScreenActions,
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop?,
    innerPadding: PaddingValues,
    isAb: Boolean,
    isGki: Boolean,
) {
    Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
        LazyColumn(
            modifier = Modifier
                .fillMaxHeight()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .padding(top = 12.dp)
                .padding(horizontal = 16.dp),
            contentPadding = innerPadding,
            overscrollEffect = null,
        ) {
            item {
                AppCard(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    MiuixInstallMethodPicker(
                        state = state,
                        onSelected = actions.onSelectMethod,
                        onDownloadFile = actions.onDownloadFile,
                        onSelectBootImage = actions.onSelectBootImage,
                    )
                }
                MiuixPartitionSection(state, actions, isGki)
                MiuixForceBackupSection(state, actions)
                MiuixLkmSection(state, actions, isGki)
                MiuixKpmSection(state, actions)
                MiuixAdvancedSection(state, actions)
                MiuixSlotSection(state, actions, isAb)
                MiuixInstallButton(state, actions)
                Spacer(
                    Modifier.height(
                        WindowInsets.navigationBars.asPaddingValues()
                            .calculateBottomPadding() +
                            WindowInsets.captionBar.asPaddingValues()
                                .calculateBottomPadding()
                    )
                )
            }
        }
    }
}

@Composable
internal fun MiuixTopBar(
    onBack: () -> Unit = {},
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop?,
    barColor: Color,
) {
    BlurredBar(backdrop) {
        TopAppBar(
            color = barColor,
            title = customText(CustomTextKey.PAGE_INSTALL),
            navigationIcon = {
                IconButton(
                    onClick = onBack
                ) {
                    val layoutDirection = LocalLayoutDirection.current
                    Icon(
                        modifier = Modifier.graphicsLayer {
                            if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                        },
                        imageVector = MiuixIcons.Back,
                        tint = colorScheme.onSurface,
                        contentDescription = null,
                    )
                }
            },
            scrollBehavior = scrollBehavior
        )
    }
}

@Composable
private fun MiuixPartitionSection(
    state: InstallUiState,
    actions: InstallScreenActions,
    isGki: Boolean,
) {
    AnimatedVisibility(
        visible = isGki && state.canSelectPartition,
        enter = expandVertically(),
        exit = shrinkVertically()
    ) {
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
        AppCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
        ) {
            OverlayDropdownPreference(
                items = partitionItems,
                selectedIndex = partitionIndex,
                title = if (isDownload) {
                    stringResource(R.string.install_select_partition)
                } else {
                    "${stringResource(R.string.install_select_partition)} (${state.slotSuffix})"
                },
                onSelectedIndexChange = actions.onSelectPartition,
                startAction = {
                    Icon(
                        MiuixIcons.ConvertFile,
                        tint = colorScheme.onSurface,
                        modifier = Modifier.padding(end = 12.dp),
                        contentDescription = null
                    )
                }
            )
        }
    }
}

@Composable
private fun MiuixForceBackupSection(state: InstallUiState, actions: InstallScreenActions) {
    AnimatedVisibility(
        visible = state.canForceBackup,
        enter = expandVertically(),
        exit = shrinkVertically()
    ) {
        AppCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
        ) {
            CheckboxPreference(
                title = stringResource(id = R.string.install_force_backup),
                checked = state.forceBackup,
                summary = stringResource(id = R.string.install_force_backup_summary),
                onCheckedChange = actions.onSelectForceBackup
            )
        }
    }
}

/** LKM 上传（仅 GKI） */
@Composable
private fun MiuixLkmSection(
    state: InstallUiState,
    actions: InstallScreenActions,
    isGki: Boolean,
) {
    if (isGki && state.installMethod !is InstallMethod.HorizonKernel) {
        AppCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
        ) {
            BasicComponent(
                title = stringResource(id = R.string.install_upload_lkm_file),
                summary = (state.lkmSelection as? LkmSelection.LkmUri)?.let {
                    stringResource(
                        id = R.string.selected_lkm,
                        it.uri.lastPathSegment ?: "(file)"
                    )
                },
                onClick = actions.onUploadLkm,
                startAction = {
                    Icon(
                        MiuixIcons.MoveFile,
                        tint = colorScheme.onSurface,
                        modifier = Modifier.padding(end = 12.dp),
                        contentDescription = null
                    )
                },
                endActions = {
                    if (state.lkmSelection is LkmSelection.LkmUri) {
                        IconButton(onClick = actions.onClearLkm) {
                            Icon(
                                MiuixIcons.Close,
                                modifier = Modifier.size(16.dp),
                                contentDescription = stringResource(android.R.string.cancel),
                                tint = colorScheme.onSurfaceVariantActions
                            )
                        }
                    } else {
                        val layoutDirection = LocalLayoutDirection.current
                        Icon(
                            modifier = Modifier
                                .size(width = 10.dp, height = 16.dp)
                                .graphicsLayer {
                                    scaleX =
                                        if (layoutDirection == LayoutDirection.Rtl) -1f else 1f
                                }
                                .align(Alignment.CenterVertically),
                            imageVector = MiuixIcons.Basic.ArrowRight,
                            contentDescription = null,
                            tint = colorScheme.onSurfaceVariantActions,
                        )
                    }
                }
            )
            // 内置模块：assets/kernel 里 8 个 KMI 全部列出，推荐项排第一并标注。
            state.bundledKernels.forEachIndexed { index, entry ->
                BasicComponent(
                    title = entry.kmi,
                    summary = stringResource(
                        if (index == 0) R.string.install_bundled_lkm_recommended
                        else R.string.install_bundled_lkm_all
                    ),
                    onClick = { actions.onSelectBundledLkm(entry) },
                    startAction = {
                        Icon(
                            MiuixIcons.MoveFile,
                            tint = colorScheme.onSurface,
                            modifier = Modifier.padding(end = 12.dp),
                            contentDescription = null
                        )
                    },
                    endActions = {
                        Icon(
                            imageVector = MiuixIcons.Basic.ArrowRight,
                            contentDescription = null,
                            tint = colorScheme.onSurfaceVariantActions,
                            modifier = Modifier.size(width = 10.dp, height = 16.dp),
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun MiuixKpmSection(state: InstallUiState, actions: InstallScreenActions) {
    if (state.canPatchKpm) {
        AppCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
        ) {
            OverlayDropdownPreference(
                title = stringResource(R.string.install_kpm_operation),
                summary = stringResource(R.string.install_kpm_summary),
                items = listOf(
                    stringResource(R.string.kpm_follow_kernel_file),
                    stringResource(R.string.enable_kpm_patch),
                    stringResource(R.string.enable_kpm_undo_patch)
                ),
                selectedIndex = KpmPatchOption.entries.indexOf(state.kpmPatchOption),
                onSelectedIndexChange = { actions.onKpmOptionChange(KpmPatchOption.entries[it]) },
            )
            AnimatedVisibility(visible = state.canSelectKpmBoot) {
                Column {
                    BasicComponent(
                        title = stringResource(R.string.install_kpm_manual),
                        summary = state.kpmBootUri?.lastPathSegment
                            ?: stringResource(
                                if (state.installMethod == null) R.string.install_kpm_auto_current_boot
                                else R.string.install_kpm_auto
                            ),
                        onClick = actions.onToggleKpmBoot,
                        endActions = {
                            Icon(
                                if (state.kpmBootExpanded) MiuixIcons.ExpandLess else MiuixIcons.ExpandMore,
                                contentDescription = stringResource(R.string.expand),
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                    AnimatedVisibility(visible = state.kpmBootExpanded) {
                        Column {
                            BasicComponent(
                                title = stringResource(R.string.select_file),
                                summary = state.kpmBootUri?.lastPathSegment,
                                onClick = actions.onPatchKpmFile,
                            )
                            if (state.kpmBootUri != null) {
                                BasicComponent(
                                    title = stringResource(R.string.install_kpm_clear),
                                    onClick = actions.onClearKpmBoot,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiuixAdvancedSection(state: InstallUiState, actions: InstallScreenActions) {
    AppCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
    ) {
        BasicComponent(
            title = stringResource(id = R.string.advanced_options),
            onClick = actions.onAdvancedOptionsClicked,
            endActions = {
                Icon(
                    if (state.advancedOptionsShown) MiuixIcons.ExpandLess else MiuixIcons.ExpandMore,
                    modifier = Modifier.size(16.dp),
                    tint = colorScheme.onSurfaceVariantActions,
                    contentDescription = stringResource(R.string.expand),
                )
            }
        )
        AnimatedVisibility(
            visible = state.advancedOptionsShown,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column {
                CheckboxPreference(
                    title = stringResource(id = R.string.allow_shell),
                    checked = state.allowShell,
                    summary = stringResource(id = R.string.allow_shell_summary),
                    onCheckedChange = actions.onSelectAllowShell
                )
                CheckboxPreference(
                    title = stringResource(id = R.string.enable_adb),
                    checked = state.enableAdb,
                    summary = stringResource(id = R.string.enable_adb_summary),
                    onCheckedChange = actions.onSelectEnableAdb
                )
                CheckboxPreference(
                    title = stringResource(id = R.string.install_block_modules),
                    checked = state.blockModulesEnabled,
                    summary = stringResource(id = R.string.install_block_modules_warning),
                    onCheckedChange = actions.onSelectBlockModules
                )
                if (state.blockModulesEnabled) {
                    TextField(
                        value = state.blockModules,
                        onValueChange = actions.onBlockModulesChange,
                        label = stringResource(id = R.string.install_block_modules_list),
                        useLabelAsPlaceholder = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        singleLine = true
                    )
                    Text(
                        text = stringResource(
                            if (state.blockModulesValid) {
                                R.string.install_block_modules_summary
                            } else {
                                R.string.install_block_modules_invalid
                            }
                        ),
                        fontSize = 12.sp,
                        color = if (state.blockModulesValid) {
                            colorScheme.onSurfaceVariantSummary
                        } else {
                            colorScheme.error
                        },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
                MiuixSpoofFields(state, actions)
            }
        }
    }
}

@Composable
private fun MiuixSpoofFields(state: InstallUiState, actions: InstallScreenActions) {
    CheckboxPreference(
        title = stringResource(id = R.string.kernel_spoof),
        checked = state.spoofEnabled,
        summary = stringResource(id = R.string.kernel_spoof_summary),
        onCheckedChange = actions.onSpoofEnabledChange
    )
    AnimatedVisibility(
        visible = state.spoofEnabled,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut()
    ) {
        Column {
            TextField(
                value = state.spoofRelease,
                onValueChange = actions.onSpoofReleaseChange,
                label = stringResource(R.string.kernel_spoof_release),
                useLabelAsPlaceholder = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                singleLine = true
            )
            TextField(
                value = state.spoofVersion,
                onValueChange = actions.onSpoofVersionChange,
                label = stringResource(R.string.kernel_spoof_version),
                useLabelAsPlaceholder = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                singleLine = true
            )
        }
    }
}

/** AnyKernel3 刷写 */
@Composable
private fun MiuixSlotSection(
    state: InstallUiState,
    actions: InstallScreenActions,
    isAb: Boolean,
) {
    (state.installMethod as? InstallMethod.HorizonKernel)?.let { method ->
        if (isAb && method.slot != null) {
            AppCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
            ) {
                ArrowPreference(
                    title = stringResource(
                        id = R.string.selected_slot,
                        if (method.slot == "a") stringResource(id = R.string.slot_a)
                        else stringResource(id = R.string.slot_b)
                    ),
                    onClick = {
                        actions.onReopenSlotDialog(method)
                    },
                    startAction = {
                        Icon(
                            Icons.Filled.SdStorage,
                            tint = colorScheme.primary,
                            modifier = Modifier.padding(end = 16.dp),
                            contentDescription = null
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun MiuixInstallButton(state: InstallUiState, actions: InstallScreenActions) {
    TextButton(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        text = stringResource(id = R.string.install_next),
        enabled = state.canInstall,
        colors = ButtonDefaults.textButtonColorsPrimary(),
        onClick = actions.onNext
    )
}

@Composable
private fun MiuixInstallMethodPicker(
    state: InstallUiState,
    onSelected: (InstallMethod) -> Unit,
    onDownloadFile: () -> Unit,
    onSelectBootImage: (InstallMethod) -> Unit,
) {
    val confirmDialog = rememberConfirmDialog(
        onConfirm = {
            onSelected(InstallMethod.DirectInstallToInactiveSlot)
        }
    )
    val dialogTitle = stringResource(id = android.R.string.dialog_alert_title)
    val dialogContent = stringResource(id = R.string.install_inactive_slot_warning)

    val onClick = { option: InstallMethod ->
        when (option) {
            is InstallMethod.SelectFile -> onSelectBootImage(option)
            is InstallMethod.HorizonKernel -> onSelectBootImage(option)
            is InstallMethod.DownloadFile -> onDownloadFile()
            is InstallMethod.DirectInstall -> onSelected(option)
            is InstallMethod.DirectInstallToInactiveSlot -> confirmDialog.showConfirm(dialogTitle, dialogContent)
        }
    }

    Column(
        modifier = Modifier.selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
    ) {
        state.installMethodOptions.forEach { option ->
            val selected = state.installMethod?.let { option::class == it::class } ?: false
            AppCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { role = Role.RadioButton; this.selected = selected },
                colors = CardDefaults.defaultColors(
                    color = if (selected) colorScheme.secondaryContainer else backgroundAwareColor(colorScheme.surfaceContainer)
                ),
                insideMargin = PaddingValues(0.dp),
                onClick = { onClick(option) },
                pressFeedbackType = PressFeedbackType.Sink,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            width = 2.dp,
                            color = if (selected) colorScheme.primary else Color.Transparent,
                            shape = RoundedCornerShape(CardDefaults.CornerRadius),
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
                        Text(
                            text = stringResource(id = option.label),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onSurface,
                        )
                        if (!option.summary.isNullOrBlank()) {
                            Text(
                                text = option.summary.orEmpty(),
                                fontSize = 13.sp,
                                color = colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircleOutline,
                            contentDescription = null,
                            tint = colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}
