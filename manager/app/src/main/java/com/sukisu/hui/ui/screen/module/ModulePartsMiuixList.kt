package com.sukisu.hui.ui.screen.module

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sukisu.hui.R
import com.sukisu.hui.data.model.Module
import com.sukisu.hui.ui.component.ScrollToTopOnChange
import com.sukisu.hui.ui.component.SearchStatus
import com.sukisu.hui.ui.component.miuix.SearchBox
import top.yukonga.miuix.kmp.basic.FloatingActionButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Delete
import top.yukonga.miuix.kmp.icon.extended.Undo
import top.yukonga.miuix.kmp.icon.extended.UploadCloud
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * Module list body for the Miuix skin.
 *
 * Pull-to-refresh container, empty state, and every row piece: header line, name/tag line, footer
 * with the action, webui, update and uninstall buttons. The top bar, sort menu, search surfaces,
 * fab and dialogs live in ModulePartsMiuixChrome.kt.
 */

@Composable
internal fun ModuleMagiskConflictMiuix() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            stringResource(R.string.module_magisk_conflict),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun ModuleScreenContentMiuix(
    uiState: ModuleUiState,
    searchStatus: SearchStatus,
    modules: List<Module>,
    actions: ModuleActions,
    bottomInnerPadding: Dp,
    innerPadding: PaddingValues,
    listState: LazyListState,
    refreshTick: MutableIntState,
    backdrop: LayerBackdrop?,
    scrollBehavior: ScrollBehavior,
    onModuleAddShortcut: (Module, ShortcutType) -> Unit,
    onShowInfo: (Module) -> Unit,
) {
    if (uiState.magiskInstalled) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                stringResource(R.string.module_magisk_conflict),
                textAlign = TextAlign.Center,
            )
        }
        return
    }
    val layoutDirection = LocalLayoutDirection.current
    searchStatus.SearchBox {
        val pullToRefreshState = rememberPullToRefreshState()
        val refreshTexts = listOf(
            stringResource(R.string.refresh_pulling),
            stringResource(R.string.refresh_release),
            stringResource(R.string.refresh_refresh),
            stringResource(R.string.refresh_complete),
        )
        val contentPadding = PaddingValues(
            top = innerPadding.calculateTopPadding() + 6.dp,
            start = innerPadding.calculateStartPadding(layoutDirection),
            end = innerPadding.calculateEndPadding(layoutDirection),
            bottom = bottomInnerPadding + FloatingActionButtonDefaults.MinHeight + 20.dp + 12.dp,
        )
        PullToRefresh(
            isRefreshing = uiState.isRefreshing,
            pullToRefreshState = pullToRefreshState,
            onRefresh = {
                actions.onRefresh()
                refreshTick.intValue++
            },
            refreshTexts = refreshTexts,
            contentPadding = contentPadding,
        ) {
            if (modules.isEmpty()) {
                ModuleEmptyStateMiuix(
                    uiState = uiState,
                    innerPadding = innerPadding,
                    bottomInnerPadding = bottomInnerPadding,
                    layoutDirection = layoutDirection,
                )
            } else {
                ModuleListBranchMiuix(
                    modules = modules,
                    uiState = uiState,
                    actions = actions,
                    contentPadding = contentPadding,
                    listState = listState,
                    refreshTick = refreshTick,
                    backdrop = backdrop,
                    scrollBehavior = scrollBehavior,
                    onModuleAddShortcut = onModuleAddShortcut,
                    onShowInfo = onShowInfo,
                )
            }
        }
    }
}

@Composable
internal fun ModuleEmptyStateMiuix(
    uiState: ModuleUiState,
    innerPadding: PaddingValues,
    bottomInnerPadding: Dp,
    layoutDirection: LayoutDirection,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                top = innerPadding.calculateTopPadding(),
                start = innerPadding.calculateStartPadding(layoutDirection),
                end = innerPadding.calculateEndPadding(layoutDirection),
                bottom = bottomInnerPadding
            ),
        contentAlignment = Alignment.Center
    ) {
        // The refresh indicator doubles as the first-load hint;
        // only announce emptiness once loading has finished.
        if (uiState.hasLoaded) {
            Text(
                stringResource(R.string.module_empty),
                textAlign = TextAlign.Center,
                color = colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
internal fun ModuleListBranchMiuix(
    modules: List<Module>,
    uiState: ModuleUiState,
    actions: ModuleActions,
    contentPadding: PaddingValues,
    listState: LazyListState,
    refreshTick: MutableIntState,
    backdrop: LayerBackdrop?,
    scrollBehavior: ScrollBehavior,
    onModuleAddShortcut: (Module, ShortcutType) -> Unit,
    onShowInfo: (Module) -> Unit,
) {
    val latestModules = rememberUpdatedState(modules)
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
    ) { latestModules.value }
    Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
        ModuleList(
            modifier = Modifier
                .fillMaxHeight()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            modules = modules,
            updateInfoMap = uiState.updateInfo,
            actions = actions,
            onModuleAddShortcut = { module, type ->
                onModuleAddShortcut(module, type)
            },
            onShowInfo = onShowInfo,
            contentPadding = contentPadding,
            listState = listState,
            reorderEnabled = uiState.sortManual,
            summary = if (uiState.moduleList.isEmpty()) null else stringResource(
                R.string.module_summary,
                uiState.moduleList.count { it.enabled },
                uiState.updateInfo.count { it.value.downloadUrl.isNotBlank() },
            ),
        )
    }
}

@Composable
internal fun ModuleItemHeaderMiuix(
    module: Module,
    textDecoration: TextDecoration?,
    updateBg: Color,
    updateTint: Color,
    onCheckChanged: (Boolean) -> Unit,
    dragHandleModifier: Modifier?,
    dragHandleInteractionSource: MutableInteractionSource,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 4.dp)
        ) {
            ModuleNameLineMiuix(
                module = module,
                textDecoration = textDecoration,
                updateBg = updateBg,
                updateTint = updateTint,
            )
            Text(
                text = "${module.version}, ${module.author}",
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp, bottom = 1.dp),
                fontFamily = FontFamily.Monospace,
                color = colorScheme.onSurfaceVariantSummary,
                textDecoration = textDecoration
            )
            module.preinitWarning()?.let {
                Text(
                    text = stringResource(it),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 1.dp),
                    fontWeight = FontWeight(550),
                    color = colorScheme.error
                )
            }
        }
        Switch(
            enabled = !module.update,
            checked = module.enabled,
            onCheckedChange = {
                if (it != module.enabled) onCheckChanged(it)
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
                    tint = colorScheme.onSurfaceVariantSummary,
                    contentDescription = stringResource(R.string.module_sort_manual_drag),
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

@Composable
internal fun ModuleNameLineMiuix(
    module: Module,
    textDecoration: TextDecoration?,
    updateBg: Color,
    updateTint: Color,
) {
    SubcomposeLayout { constraints ->
        val spacingPx = 6.dp.roundToPx()
        var nameTextLayout: TextLayoutResult? = null
        val tagsPlaceable = if (module.metamodule || module.zygisk || module.suppressedByBuiltin) {
            subcompose("tags") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (module.metamodule) {
                        Text(
                            text = "META",
                            fontSize = 12.sp,
                            color = updateTint,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(updateBg)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            fontWeight = FontWeight(750),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (module.zygisk) {
                        Text(
                            text = "ZYGISK",
                            fontSize = 12.sp,
                            color = updateTint,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(updateBg)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            fontWeight = FontWeight(750),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (module.suppressedByBuiltin) {
                        Text(
                            text = stringResource(R.string.module_suppressed_by_builtin),
                            fontSize = 12.sp,
                            color = updateTint,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(updateBg)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            fontWeight = FontWeight(750),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }.first().measure(Constraints(0, constraints.maxWidth, 0, constraints.maxHeight))
        } else null

        val reserved = (tagsPlaceable?.width ?: 0) + if (tagsPlaceable != null) spacingPx else 0
        val nameMax = (constraints.maxWidth - reserved).coerceAtLeast(0)
        val namePlaceable = subcompose("name") {
            Text(
                text = module.name,
                fontSize = 17.sp,
                fontWeight = FontWeight(550),
                color = colorScheme.onSurface,
                textDecoration = textDecoration,
                onTextLayout = { nameTextLayout = it }
            )
        }.first().measure(Constraints(constraints.minWidth, nameMax, constraints.minHeight, constraints.maxHeight))

        val width = (namePlaceable.width + reserved).coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = maxOf(namePlaceable.height, tagsPlaceable?.height ?: 0)

        layout(width, height) {
            namePlaceable.placeRelative(0, 0)
            val endX = nameTextLayout?.let { layoutRes ->
                val last = (layoutRes.lineCount - 1).coerceAtLeast(0)
                layoutRes.getLineRight(last).toInt()
            } ?: namePlaceable.width
            tagsPlaceable?.placeRelative(endX + spacingPx, (height - (tagsPlaceable.height)) / 2)
        }
    }
}

@Composable
internal fun ModuleItemFooterMiuix(
    module: Module,
    hasUpdate: Boolean,
    updateBg: Color,
    updateTint: Color,
    secondaryContainer: Color,
    tint: Color,
    onExecuteAction: () -> Unit,
    onAddActionShortcut: (ShortcutType) -> Unit,
    onOpenWebUi: () -> Unit,
    onUpdate: () -> Unit,
    onUndoUninstall: () -> Unit,
    onUninstall: () -> Unit,
) {
    Row {
        AnimatedVisibility(
            visible = module.enabled && !module.remove && !module.update,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s)) {
                if (module.hasActionScript) {
                    ModuleItemActionButtonMiuix(
                        module = module,
                        hasUpdate = hasUpdate,
                        secondaryContainer = secondaryContainer,
                        tint = tint,
                        onExecuteAction = onExecuteAction,
                        onAddActionShortcut = onAddActionShortcut,
                    )
                }
                if (module.hasWebUi) {
                    ModuleItemWebUiButtonMiuix(
                        module = module,
                        hasUpdate = hasUpdate,
                        secondaryContainer = secondaryContainer,
                        tint = tint,
                        onOpenWebUi = onOpenWebUi,
                        onAddActionShortcut = onAddActionShortcut,
                    )
                }
            }
        }

        Spacer(Modifier.weight(1f))

        AnimatedVisibility(
            visible = hasUpdate,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            ModuleItemUpdateButtonMiuix(
                module = module,
                updateBg = updateBg,
                updateTint = updateTint,
                onUpdate = onUpdate,
            )
        }
        ModuleItemUninstallButtonMiuix(
            module = module,
            hasUpdate = hasUpdate,
            secondaryContainer = secondaryContainer,
            tint = tint,
            onUndoUninstall = onUndoUninstall,
            onUninstall = onUninstall,
        )
    }
}

@Composable
internal fun ModuleItemActionButtonMiuix(
    module: Module,
    hasUpdate: Boolean,
    secondaryContainer: Color,
    tint: Color,
    onExecuteAction: () -> Unit,
    onAddActionShortcut: (ShortcutType) -> Unit,
) {
    Row(
        modifier = Modifier
            .heightIn(min = 35.dp)
            .widthIn(min = 35.dp)
            .clip(CircleShape)
            .background(secondaryContainer)
            .combinedClickable(
                onClick = onExecuteAction,
                onLongClick = { onAddActionShortcut(ShortcutType.Action) }
            )
            .padding(
                start = if (!module.hasWebUi && !hasUpdate) 6.dp else 0.dp,
                end = if (!module.hasWebUi && !hasUpdate) 8.dp else 0.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            modifier = Modifier.size(24.dp),
            imageVector = Icons.Rounded.PlayArrow,
            tint = tint,
            contentDescription = stringResource(R.string.action)
        )
        if (!module.hasWebUi && !hasUpdate) {
            Text(
                modifier = Modifier.padding(start = 3.dp, end = 4.dp),
                text = stringResource(R.string.action),
                color = tint,
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp,
            )
        }
    }
}

@Composable
internal fun ModuleItemWebUiButtonMiuix(
    module: Module,
    hasUpdate: Boolean,
    secondaryContainer: Color,
    tint: Color,
    onOpenWebUi: () -> Unit,
    onAddActionShortcut: (ShortcutType) -> Unit,
) {
    Row(
        modifier = Modifier
            .heightIn(min = 35.dp)
            .widthIn(min = 35.dp)
            .clip(CircleShape)
            .background(secondaryContainer)
            .combinedClickable(
                onClick = onOpenWebUi,
                onLongClick = { onAddActionShortcut(ShortcutType.WebUI) }
            )
            .padding(horizontal = if (!module.hasActionScript && !hasUpdate) 10.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            modifier = Modifier.size(22.dp),
            imageVector = Icons.Rounded.Code,
            tint = tint,
            contentDescription = stringResource(R.string.open)
        )
        if (!module.hasActionScript && !hasUpdate) {
            Text(
                modifier = Modifier.padding(start = 4.dp, end = 2.dp),
                text = stringResource(R.string.open),
                color = tint,
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp,
            )
        }
    }
}

@Composable
internal fun ModuleItemUpdateButtonMiuix(
    module: Module,
    updateBg: Color,
    updateTint: Color,
    onUpdate: () -> Unit,
) {
    IconButton(
        modifier = Modifier.padding(end = 8.dp),
        backgroundColor = updateBg,
        enabled = !module.remove,
        minHeight = 35.dp,
        minWidth = 35.dp,
        onClick = onUpdate,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xxs),
        ) {
            Icon(
                modifier = Modifier.size(20.dp),
                imageVector = MiuixIcons.UploadCloud,
                tint = updateTint,
                contentDescription = stringResource(R.string.module_update),
            )
            Text(
                modifier = Modifier.padding(start = 4.dp, end = 3.dp),
                text = stringResource(R.string.module_update),
                color = updateTint,
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp
            )
        }
    }
}

@Composable
internal fun ModuleItemUninstallButtonMiuix(
    module: Module,
    hasUpdate: Boolean,
    secondaryContainer: Color,
    tint: Color,
    onUndoUninstall: () -> Unit,
    onUninstall: () -> Unit,
) {
    IconButton(
        minHeight = 35.dp,
        minWidth = 35.dp,
        onClick = if (module.remove) onUndoUninstall else onUninstall,
        backgroundColor = if (module.remove) {
            secondaryContainer.copy(alpha = 0.8f)
        } else {
            secondaryContainer
        },
    ) {
        val animatedPadding by animateDpAsState(
            targetValue = if (!hasUpdate) 10.dp else 0.dp,
            animationSpec = tween(durationMillis = 300)
        )
        Row(
            modifier = Modifier.padding(horizontal = animatedPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                modifier = Modifier.size(20.dp),
                imageVector = if (module.remove) {
                    MiuixIcons.Undo
                } else {
                    MiuixIcons.Delete
                },
                tint = tint,
                contentDescription = null
            )
            AnimatedVisibility(
                visible = !hasUpdate,
                enter = expandHorizontally(),
                exit = shrinkHorizontally()
            ) {
                Text(
                    modifier = Modifier.padding(start = 4.dp, end = 3.dp),
                    text = stringResource(
                        if (module.remove) R.string.undo else R.string.uninstall
                    ),
                    color = tint,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp
                )
            }
        }
    }
}
