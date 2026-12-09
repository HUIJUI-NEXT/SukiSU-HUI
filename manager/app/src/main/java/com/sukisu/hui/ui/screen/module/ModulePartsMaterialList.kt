package com.sukisu.hui.ui.screen.module

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.data.model.Module
import com.sukisu.hui.ui.component.ScrollToTopOnChange
import com.sukisu.hui.ui.component.material.ExpressiveSwitch
import com.sukisu.hui.ui.component.statustag.StatusTag

/**
 * The module list: the pull-to-refresh container that hosts it, and the row every entry renders.
 *
 * Header, title, description, tags and action footer change together whenever the row layout
 * changes, so they stay in one file. The surrounding screen chrome lives in
 * ModulePartsMaterialChrome, mirroring the Miuix twin.
 */

@Composable
internal fun ModuleScreenContentMaterial(
    uiState: ModuleUiState,
    haptic: HapticFeedback,
    pullToRefreshState: PullToRefreshState,
    listState: LazyListState,
    refreshTick: MutableIntState,
    scrollBehavior: TopAppBarScrollBehavior,
    actions: ModuleActions,
    innerPadding: PaddingValues,
    bottomInnerPadding: Dp,
    onModuleAddShortcut: (Module, ShortcutType) -> Unit,
    onShowInfo: (Module) -> Unit,
) {
    PullToRefreshBox(
        modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding),
        isRefreshing = uiState.isRefreshing,
        onRefresh = {
            haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
            actions.onRefresh()
            refreshTick.intValue++
        },
        state = pullToRefreshState,
        indicator = {
            PullToRefreshDefaults.LoadingIndicator(
                modifier = Modifier.align(Alignment.TopCenter),
                isRefreshing = uiState.isRefreshing,
                state = pullToRefreshState,
            )
        },
    ) {
        if (uiState.magiskInstalled) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stringResource(R.string.module_magisk_conflict),
                    textAlign = TextAlign.Center,
                )
            }
            return@PullToRefreshBox
        }
        val latestModuleList = rememberUpdatedState(uiState.moduleList)
        val latestRefreshing = rememberUpdatedState(uiState.isRefreshing)
        ScrollToTopOnChange(
            listState,
            uiState.sortEnabledFirst,
            uiState.sortActionFirst,
            uiState.sortWebUiFirst,
            uiState.sortZygiskFirst,
            uiState.sortMetamoduleFirst,
            uiState.sortNameOrder,
            uiState.sortManual,
            refreshTick.intValue,
            isBusy = { latestRefreshing.value },
        ) { latestModuleList.value }
        ModuleList(
            bottomInnerPadding = bottomInnerPadding,
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            listState = listState,
            displayModules = uiState.moduleList,
            updateInfoMap = uiState.updateInfo,
            actions = actions,
            onModuleAddShortcut = { module, type -> onModuleAddShortcut(module, type) },
            onShowInfo = onShowInfo,
            reorderEnabled = uiState.sortManual,
            header = if (uiState.moduleList.isEmpty()) null else {
                {
                    Text(
                        text = stringResource(
                            R.string.module_summary,
                            uiState.moduleList.count { it.enabled },
                            uiState.updateInfo.count { it.value.downloadUrl.isNotBlank() },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            },
        )
    }
}

@Composable
internal fun ModuleItemHeaderMaterial(
    module: Module,
    updateUrl: String,
    textDecoration: TextDecoration?,
    haptic: HapticFeedback,
    onCheckChanged: (Boolean) -> Unit,
    dragHandleModifier: Modifier?,
    dragHandleInteractionSource: MutableInteractionSource,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
        ) {
            ModuleItemTitleRowMaterial(
                module = module,
                updateUrl = updateUrl,
                textDecoration = textDecoration,
            )

            Text(
                text = "${module.version}, ${module.author}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                textDecoration = textDecoration
            )
        }

        ExpressiveSwitch(
            enabled = !module.update,
            checked = module.enabled,
            onCheckedChange = {
                haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                onCheckChanged(it)
            }
        )

        if (dragHandleModifier != null) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .then(dragHandleModifier)
                    .clickable(
                        interactionSource = dragHandleInteractionSource,
                        indication = null,
                        onClick = {},
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.DragHandle,
                    contentDescription = stringResource(R.string.module_sort_manual_drag),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

@Composable
internal fun ModuleItemTitleRowMaterial(
    module: Module,
    updateUrl: String,
    textDecoration: TextDecoration?,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = module.name,
            modifier = Modifier.weight(1f, fill = false),
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleMedium,
            textDecoration = textDecoration,
        )
        if (updateUrl.isNotEmpty()) {
            StatusTag(
                label = stringResource(R.string.module_update),
                contentColor = MaterialTheme.colorScheme.onPrimary,
                backgroundColor = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
internal fun ModuleItemDescriptionMaterial(
    module: Module,
    expanded: Boolean,
    maxLinesLimit: Int,
    canOpenWebUi: Boolean,
    descriptionCanExpand: Boolean,
    descriptionInteractionSource: MutableInteractionSource,
    textDecoration: TextDecoration?,
    onToggleExpanded: () -> Unit,
    onOpenWebUi: () -> Unit,
    closeSearch: () -> Unit,
    onShowInfo: () -> Unit,
    onCanExpandChange: (Boolean) -> Unit,
) {
    if (module.description.isNotBlank()) {
        Spacer(modifier = Modifier.height(8.dp))

        ExpandableDescriptionText(
            text = module.description,
            expanded = expanded,
            maxLinesLimit = maxLinesLimit,
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (canOpenWebUi) {
                        Modifier.combinedClickable(
                            interactionSource = descriptionInteractionSource,
                            indication = null,
                            onClick = {
                                if (descriptionCanExpand) {
                                    onToggleExpanded()
                                } else {
                                    onOpenWebUi()
                                    closeSearch()
                                }
                            },
                            onLongClick = onShowInfo,
                        )
                    } else {
                        Modifier
                    }
                ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            textDecoration = textDecoration,
            onCanExpandChange = onCanExpandChange
        )
    }
}

@Composable
internal fun ModuleItemTagsMaterial(module: Module) {
    if (module.metamodule || module.zygisk || module.suppressedByBuiltin) {
        Row(
            modifier = Modifier.padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (module.metamodule) {
                StatusTag(
                    "META",
                    modifier = Modifier.padding(bottom = 4.dp),
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    backgroundColor = MaterialTheme.colorScheme.primary
                )
            }
            if (module.zygisk) {
                StatusTag(
                    "ZYGISK",
                    modifier = Modifier.padding(bottom = 4.dp),
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    backgroundColor = MaterialTheme.colorScheme.tertiaryContainer
                )
            }
            if (module.suppressedByBuiltin) {
                StatusTag(
                    stringResource(R.string.module_suppressed_by_builtin),
                    modifier = Modifier.padding(bottom = 4.dp),
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    backgroundColor = MaterialTheme.colorScheme.errorContainer
                )
            }
        }
        module.preinitWarning()?.let {
            StatusTag(
                stringResource(it),
                modifier = Modifier.padding(bottom = 4.dp),
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                backgroundColor = MaterialTheme.colorScheme.errorContainer
            )
        }
    }
}

@Composable
internal fun ModuleItemFooterMaterial(
    module: Module,
    updateUrl: String,
    onExecuteAction: () -> Unit,
    onAddShortcut: (ShortcutType) -> Unit,
    onOpenWebUi: () -> Unit,
    closeSearch: () -> Unit,
    onUpdate: () -> Unit,
    onUninstallClicked: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val hasUpdate = updateUrl.isNotEmpty()
        val actionButtonsEnabled = !module.remove && module.enabled

        AnimatedVisibility(
            visible = actionButtonsEnabled,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap)) {
                if (module.hasActionScript) {
                    ModuleItemActionButtonMaterial(
                        module = module,
                        hasUpdate = hasUpdate,
                        onExecuteAction = onExecuteAction,
                        onAddShortcut = onAddShortcut,
                        closeSearch = closeSearch,
                    )
                }

                if (module.hasWebUi) {
                    ModuleItemWebUiButtonMaterial(
                        module = module,
                        hasUpdate = hasUpdate,
                        onOpenWebUi = onOpenWebUi,
                        onAddShortcut = onAddShortcut,
                        closeSearch = closeSearch,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f, true))

        AnimatedVisibility(
            visible = hasUpdate,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Row {
                ModuleItemUpdateButtonMaterial(
                    module = module,
                    onUpdate = onUpdate,
                )

                Spacer(Modifier.width(12.dp))
            }
        }

        ModuleItemUninstallButtonMaterial(
            module = module,
            hasUpdate = hasUpdate,
            onUninstallClicked = onUninstallClicked,
        )
    }
}

@Composable
internal fun ModuleItemActionButtonMaterial(
    module: Module,
    hasUpdate: Boolean,
    onExecuteAction: () -> Unit,
    onAddShortcut: (ShortcutType) -> Unit,
    closeSearch: () -> Unit,
) {
    CombinedClickableButton(
        onClick = {
            onExecuteAction()
            closeSearch()
        },
        onLongClick = { onAddShortcut(ShortcutType.Action) },
        modifier = Modifier.defaultMinSize(52.dp, 32.dp),
        shape = ButtonDefaults.filledTonalShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        ),
        contentPadding = ButtonDefaults.TextButtonContentPadding
    ) {
        Icon(
            modifier = Modifier.size(20.dp),
            imageVector = Icons.Outlined.PlayArrow,
            contentDescription = null
        )
        if (!module.hasWebUi && !hasUpdate) {
            Text(
                modifier = Modifier.padding(start = 7.dp),
                text = stringResource(R.string.action),
                fontFamily = MaterialTheme.typography.labelMedium.fontFamily,
                fontSize = MaterialTheme.typography.labelMedium.fontSize
            )
        }
    }
}

@Composable
internal fun ModuleItemWebUiButtonMaterial(
    module: Module,
    hasUpdate: Boolean,
    onOpenWebUi: () -> Unit,
    onAddShortcut: (ShortcutType) -> Unit,
    closeSearch: () -> Unit,
) {
    CombinedClickableButton(
        onClick = {
            onOpenWebUi()
            closeSearch()
        },
        onLongClick = { onAddShortcut(ShortcutType.WebUI) },
        modifier = Modifier.defaultMinSize(52.dp, 32.dp),
        shape = ButtonDefaults.filledTonalShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        ),
        contentPadding = ButtonDefaults.TextButtonContentPadding
    ) {
        Icon(
            modifier = Modifier.size(20.dp),
            imageVector = Icons.Outlined.Code,
            contentDescription = null
        )
        if (!module.hasActionScript && !hasUpdate) {
            Text(
                modifier = Modifier.padding(start = 7.dp),
                fontFamily = MaterialTheme.typography.labelMedium.fontFamily,
                fontSize = MaterialTheme.typography.labelMedium.fontSize,
                text = stringResource(R.string.open)
            )
        }
    }
}

@Composable
internal fun ModuleItemUpdateButtonMaterial(
    module: Module,
    onUpdate: () -> Unit,
) {
        Button(
            modifier = Modifier.defaultMinSize(52.dp, 32.dp),
            enabled = !module.remove,
            onClick = onUpdate,
            shape = ButtonDefaults.textShape,
            contentPadding = ButtonDefaults.TextButtonContentPadding
        ) {
            Icon(
                modifier = Modifier.size(20.dp),
                imageVector = Icons.Outlined.Download,
                contentDescription = null
            )
            if (!module.hasActionScript || !module.hasWebUi) {
                Text(
                    modifier = Modifier.padding(start = 7.dp),
                    fontFamily = MaterialTheme.typography.labelMedium.fontFamily,
                    fontSize = MaterialTheme.typography.labelMedium.fontSize,
                    text = stringResource(R.string.module_update)
                )
            }
        }
}

@Composable
internal fun ModuleItemUninstallButtonMaterial(
    module: Module,
    hasUpdate: Boolean,
    onUninstallClicked: () -> Unit,
) {
    FilledTonalButton(
        modifier = Modifier.defaultMinSize(52.dp, 32.dp),
        onClick = onUninstallClicked,
        contentPadding = ButtonDefaults.TextButtonContentPadding
    ) {
        if (!module.remove) {
            Icon(
                modifier = Modifier.size(20.dp),
                imageVector = Icons.Outlined.Delete,
                contentDescription = null,
            )
        } else {
            Icon(
                modifier = Modifier
                    .size(20.dp)
                    .rotate(180f),
                imageVector = Icons.Outlined.Refresh,
                contentDescription = null,
            )
        }
        if (!module.hasActionScript && !module.hasWebUi || !hasUpdate) {
            Text(
                modifier = Modifier.padding(start = 7.dp),
                fontFamily = MaterialTheme.typography.labelMedium.fontFamily,
                fontSize = MaterialTheme.typography.labelMedium.fontSize,
                text = stringResource(if (module.remove) R.string.undo else R.string.uninstall)
            )
        }
    }
}
