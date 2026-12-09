package com.sukisu.hui.ui.screen.superuser

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CheckableDropdownMenuItem
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.IconButton as MaterialIconButton
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Text as MaterialText
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.ListPopupDefaults
import com.sukisu.hui.ui.component.SearchStatus
import com.sukisu.hui.ui.component.material.SegmentedColumn
import com.sukisu.hui.ui.component.material.SegmentedItem
import com.sukisu.hui.ui.component.miuix.SearchBarFake
import com.sukisu.hui.ui.component.miuix.SearchPager
import com.sukisu.hui.ui.viewmodel.AppSortType
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.HorizontalDivider as MiuixDivider
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.MoreCircle
import top.yukonga.miuix.kmp.icon.extended.Sort as MiuixSort
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

/**
 * Sort, filter and search chrome of the superuser screen, in both skins.
 *
 * The screen files keep the scaffold and the state; this file renders the sort and filter popups
 * and the whole search surface, including the recent/search result lists. The headers, groups and
 * app rows they draw live in SuperUserPartsList.kt.
 */

@Composable
internal fun SuperUserSortMenuMaterial(
    uiState: SuperUserUiState,
    actions: SuperUserActions,
) {
    val haptic = LocalHapticFeedback.current
    var showSortMenu by remember { mutableStateOf(false) }

    MaterialIconButton(onClick = { showSortMenu = true }) {
        MaterialIcon(
            imageVector = Icons.AutoMirrored.Filled.Sort,
            contentDescription = stringResource(R.string.menu_sort)
        )

        DropdownMenuPopup(
            expanded = showSortMenu,
            onDismissRequest = { showSortMenu = false }
        ) {
            val sortEntries = listOf(
                AppSortType.NAME to R.string.sort_by_name,
                AppSortType.PACKAGE_NAME to R.string.sort_by_package_name,
                AppSortType.INSTALL_TIME to R.string.sort_by_install_time,
                AppSortType.UPDATE_TIME to R.string.sort_by_update_time,
            )
            val sortConfig = uiState.sortConfig

            DropdownMenuGroup(shapes = MenuDefaults.groupShape(index = 0, count = 2)) {
                sortEntries.onEachIndexed { index, (type, resId) ->
                    SelectableDropdownMenuItem(
                        text = { MaterialText(stringResource(resId)) },
                        selected = sortConfig.sortType == type,
                        selectedLeadingIcon = {
                            MaterialIcon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(MenuDefaults.LeadingIconSize),
                            )
                        },
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                            actions.onUpdateSortConfig(sortConfig.withType(type))
                            showSortMenu = false
                        },
                        shapes = MenuDefaults.itemShape(
                            index = index,
                            count = sortEntries.size
                        ),
                    )
                }
            }

            Spacer(Modifier.height(MenuDefaults.GroupSpacing))

            DropdownMenuGroup(shapes = MenuDefaults.groupShape(index = 1, count = 2)) {
                CheckableDropdownMenuItem(
                    text = { MaterialText(stringResource(R.string.sort_reverse)) },
                    checked = sortConfig.reversed,
                    checkedLeadingIcon = {
                        MaterialIcon(
                            Icons.Filled.Check,
                            modifier = Modifier.size(MenuDefaults.LeadingIconSize),
                            contentDescription = null,
                        )
                    },
                    onCheckedChange = {
                        haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                        actions.onUpdateSortConfig(sortConfig.toggleReversed())
                        showSortMenu = false
                    },
                    shapes = MenuDefaults.itemShape(
                        index = 0,
                        count = 1
                    ),
                )
            }
        }
    }
}

@Composable
internal fun SuperUserFilterMenuMaterial(
    uiState: SuperUserUiState,
    actions: SuperUserActions,
) {
    val haptic = LocalHapticFeedback.current
    var showDropdown by remember { mutableStateOf(false) }

    MaterialIconButton(onClick = { showDropdown = true }) {
        MaterialIcon(
            imageVector = Icons.Filled.MoreVert,
            contentDescription = stringResource(id = R.string.settings)
        )

        DropdownMenuPopup(
            expanded = showDropdown,
            onDismissRequest = { showDropdown = false }
        ) {
            val filterCount = if (uiState.userIds.size > 1) 2 else 1
            DropdownMenuGroup(shapes = MenuDefaults.groupShapes()) {
                CheckableDropdownMenuItem(
                    text = { MaterialText(stringResource(R.string.show_system_apps)) },
                    checked = uiState.showSystemApps,
                    checkedLeadingIcon = {
                        MaterialIcon(
                            Icons.Filled.Check,
                            modifier = Modifier.size(MenuDefaults.LeadingIconSize),
                            contentDescription = null,
                        )
                    },
                    onCheckedChange = {
                        haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                        actions.onToggleShowSystemApps()
                        showDropdown = false
                    },
                    shapes = MenuDefaults.itemShape(index = 0, count = filterCount),
                )
                if (uiState.userIds.size > 1) {
                    CheckableDropdownMenuItem(
                        text = { MaterialText(stringResource(R.string.show_only_primary_user_apps)) },
                        checked = uiState.showOnlyPrimaryUserApps,
                        checkedLeadingIcon = {
                            MaterialIcon(
                                Icons.Filled.Check,
                                modifier = Modifier.size(MenuDefaults.LeadingIconSize),
                                contentDescription = null,
                            )
                        },
                        onCheckedChange = {
                            haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                            actions.onToggleShowOnlyPrimaryUserApps()
                            showDropdown = false
                        },
                        shapes = MenuDefaults.itemShape(index = 1, count = filterCount),
                    )
                }
            }
        }
    }
}

@Composable
internal fun SuperUserSearchDefaultsMaterial(
    uiState: SuperUserUiState,
    searchListState: LazyListState,
    scrollBehavior: TopAppBarScrollBehavior,
    localSearchText: String,
    bottomPadding: Dp,
    closeSearch: () -> Unit,
    onOpenProfile: (GroupedApps) -> Unit,
) {
    LaunchedEffect(localSearchText) {
        searchListState.scrollToItem(0)
    }
    LazyColumn(
        state = searchListState,
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            bottom = 16.dp + bottomPadding
        ),
    ) {
        if (uiState.recentlyInstalledResults.isNotEmpty()) {
            item {
                SegmentedColumn(
                    title = stringResource(R.string.recently_installed),
                    content = uiState.recentlyInstalledResults.map { group ->
                        @Composable {
                            SuperUserGroupMaterial(
                                group = group,
                                selected = false,
                                expanded = true,
                                showMatched = true,
                                onToggleExpand = {},
                                onClickPrimary = {
                                    closeSearch()
                                    onOpenProfile(group)
                                },
                            )
                        }
                    }
                )
            }
        }
    }
}

@Composable
internal fun SuperUserSearchResultsMaterial(
    uiState: SuperUserUiState,
    searchListState: LazyListState,
    scrollBehavior: TopAppBarScrollBehavior,
    localSearchText: String,
    bottomPadding: Dp,
    closeSearch: () -> Unit,
    onOpenProfile: (GroupedApps) -> Unit,
) {
    LaunchedEffect(localSearchText) {
        searchListState.scrollToItem(0)
    }
    LazyColumn(
        state = searchListState,
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 0.dp,
            bottom = 16.dp + bottomPadding
        ),
    ) {
        itemsIndexed(uiState.searchResults, key = { _, item -> item.uid }) { index, group ->
            SegmentedItem(index = index, count = uiState.searchResults.size) {
                SuperUserGroupMaterial(
                    group = group,
                    selected = false,
                    expanded = true,
                    showMatched = true,
                    onToggleExpand = {},
                    onClickPrimary = {
                        closeSearch()
                        onOpenProfile(group)
                    },
                )
            }
        }
    }
}

@Composable
internal fun SuperUserSortPopupMiuix(
    uiState: SuperUserUiState,
    actions: SuperUserActions,
) {
    Box {
        val showSortPopup = remember { mutableStateOf(false) }
        OverlayListPopup(
            show = showSortPopup.value,
            popupPositionProvider = ListPopupDefaults.MenuPositionProvider,
            alignment = PopupPositionProvider.Align.TopEnd,
            onDismissRequest = { showSortPopup.value = false },
            content = {
                ListPopupColumn {
                    val sortEntries = listOf(
                        AppSortType.NAME to R.string.sort_by_name,
                        AppSortType.PACKAGE_NAME to R.string.sort_by_package_name,
                        AppSortType.INSTALL_TIME to R.string.sort_by_install_time,
                        AppSortType.UPDATE_TIME to R.string.sort_by_update_time,
                    )
                    val sortConfig = uiState.sortConfig
                    val sortGroupSize = sortEntries.size + 1

                    sortEntries.forEachIndexed { index, (type, resId) ->
                        DropdownImpl(
                            text = stringResource(resId),
                            optionSize = sortGroupSize,
                            isSelected = sortConfig.sortType == type,
                            index = index,
                            onSelectedIndexChange = {
                                actions.onUpdateSortConfig(sortConfig.withType(type))
                                showSortPopup.value = false
                            }
                        )
                    }

                    MiuixDivider(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        thickness = 1.5.dp,
                    )

                    DropdownImpl(
                        text = stringResource(R.string.sort_reverse),
                        optionSize = sortGroupSize,
                        isSelected = sortConfig.reversed,
                        index = sortEntries.size,
                        onSelectedIndexChange = {
                            actions.onUpdateSortConfig(sortConfig.toggleReversed())
                            showSortPopup.value = false
                        }
                    )
                }
            }
        )

        MiuixIconButton(
            onClick = { showSortPopup.value = true },
            holdDownState = showSortPopup.value,
        ) {
            MiuixIcon(
                imageVector = MiuixIcons.MiuixSort,
                tint = colorScheme.onSurface,
                contentDescription = stringResource(R.string.menu_sort)
            )
        }
    }
}

@Composable
internal fun SuperUserVisibilityPopupMiuix(
    uiState: SuperUserUiState,
    actions: SuperUserActions,
) {
    Box {
        val showTopPopup = remember { mutableStateOf(false) }
        OverlayListPopup(
            show = showTopPopup.value,
            popupPositionProvider = ListPopupDefaults.MenuPositionProvider,
            alignment = PopupPositionProvider.Align.TopEnd,
            onDismissRequest = {
                showTopPopup.value = false
            },
            content = {
                val isMultiUser = uiState.userIds.size > 1
                val size = if (isMultiUser) 2 else 1
                ListPopupColumn {
                    DropdownImpl(
                        text = stringResource(R.string.show_system_apps),
                        isSelected = uiState.showSystemApps,
                        optionSize = size,
                        onSelectedIndexChange = {
                            actions.onToggleShowSystemApps()
                            showTopPopup.value = false
                        },
                        index = 0
                    )
                    if (isMultiUser) {
                        DropdownImpl(
                            text = stringResource(R.string.show_only_primary_user_apps),
                            isSelected = uiState.showOnlyPrimaryUserApps,
                            optionSize = size,
                            onSelectedIndexChange = {
                                actions.onToggleShowOnlyPrimaryUserApps()
                                showTopPopup.value = false
                            },
                            index = 1
                        )
                    }
                }
            }
        )
        MiuixIconButton(
            onClick = {
                showTopPopup.value = true
            },
            holdDownState = showTopPopup.value
        ) {
            MiuixIcon(
                imageVector = MiuixIcons.MoreCircle,
                tint = colorScheme.onSurface,
                contentDescription = null
            )
        }
    }
}

@Composable
internal fun SuperUserSearchBarMiuix(
    searchStatus: SearchStatus,
    actions: SuperUserActions,
    dynamicTopPadding: Dp,
) {
    val density = LocalDensity.current
    Box(
        modifier = Modifier
            .alpha(if (searchStatus.isCollapsed()) 1f else 0f)
            .onGloballyPositioned { coordinates ->
                with(density) {
                    val newOffsetY = coordinates.positionInWindow().y.toDp()
                    if (searchStatus.offsetY != newOffsetY) {
                        actions.onSearchStatusChange(searchStatus.copy(offsetY = newOffsetY))
                    }
                }
            }
            .then(
                if (searchStatus.isCollapsed()) {
                    Modifier.pointerInput(Unit) {
                        detectTapGestures {
                            actions.onSearchStatusChange(
                                searchStatus.copy(current = SearchStatus.Status.EXPANDING)
                            )
                        }
                    }
                } else Modifier,
            ),
    ) {
        SearchBarFake(searchStatus.label, dynamicTopPadding)
    }
}

@Composable
internal fun SuperUserSearchHostMiuix(
    uiState: SuperUserUiState,
    actions: SuperUserActions,
    searchStatus: SearchStatus,
    dynamicTopPadding: Dp,
    bottomInnerPadding: Dp,
) {
    val expandedSearchUids = remember { mutableStateOf(setOf<Int>()) }
    LaunchedEffect(uiState.searchResults) {
        expandedSearchUids.value = uiState.searchResults
            .filter { it.apps.size > 1 }
            .map { it.uid }
            .toSet()
    }
    searchStatus.SearchPager(
        onSearchStatusChange = actions.onSearchStatusChange,
        defaultResult = {
            SuperUserRecentResultsMiuix(
                uiState = uiState,
                actions = actions,
                bottomInnerPadding = bottomInnerPadding,
            )
        },
        searchBarTopPadding = dynamicTopPadding,
    ) {
        SuperUserSearchResultsMiuix(
            uiState = uiState,
            actions = actions,
            expandedUids = expandedSearchUids.value,
            onToggleUid = { uid, isExpanded ->
                expandedSearchUids.value = if (isExpanded) {
                    expandedSearchUids.value - uid
                } else {
                    expandedSearchUids.value + uid
                }
            },
            bottomInnerPadding = bottomInnerPadding,
        )
    }
}

@Composable
private fun SuperUserRecentResultsMiuix(
    uiState: SuperUserUiState,
    actions: SuperUserActions,
    bottomInnerPadding: Dp,
) {
    val imeBottomPadding = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    if (uiState.recentlyInstalledResults.isNotEmpty()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .overScrollVertical(),
        ) {
            item {
                Spacer(Modifier.height(6.dp))
                MiuixText(
                    text = stringResource(R.string.recently_installed),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                )
            }
            items(
                uiState.recentlyInstalledResults,
                key = { it.uid },
                contentType = { "recent-group" }
            ) { group ->
                SuperUserGroupMiuix(
                    group = group,
                    expanded = true,
                    showMatched = false,
                    onToggleExpand = {},
                    onClick = { actions.onOpenProfile(group) },
                )
            }
            item {
                Spacer(Modifier.height(maxOf(bottomInnerPadding, imeBottomPadding)))
            }
        }
    }
}

@Composable
private fun SuperUserSearchResultsMiuix(
    uiState: SuperUserUiState,
    actions: SuperUserActions,
    expandedUids: Set<Int>,
    onToggleUid: (Int, Boolean) -> Unit,
    bottomInnerPadding: Dp,
) {
    val imeBottomPadding = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .overScrollVertical(),
    ) {
        item {
            Spacer(Modifier.height(6.dp))
        }
        items(uiState.searchResults, key = { it.uid }, contentType = { "group" }) { group ->
            val expanded = expandedUids.contains(group.uid)
            AnimatedVisibility(
                visible = uiState.searchResults.isNotEmpty(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column {
                    SuperUserGroupMiuix(
                        group = group,
                        expanded = expanded,
                        showMatched = true,
                        onToggleExpand = {
                            if (group.apps.size > 1) {
                                onToggleUid(group.uid, expanded)
                            }
                        },
                        onClick = { actions.onOpenProfile(group) },
                    )
                }
            }
        }
        item {
            Spacer(Modifier.height(maxOf(bottomInnerPadding, imeBottomPadding)))
        }
    }
}
