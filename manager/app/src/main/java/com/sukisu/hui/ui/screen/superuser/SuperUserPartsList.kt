package com.sukisu.hui.ui.screen.superuser

import com.sukisu.hui.design.tokens.HuiSpacing
import com.sukisu.hui.design.tokens.HuiRadius
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as MaterialText
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sukisu.hui.R
import com.sukisu.hui.data.model.AppInfo
import com.sukisu.hui.ui.component.AppIconImage
import com.sukisu.hui.ui.component.ScrollToTopOnChange
import com.sukisu.hui.ui.component.material.SegmentedItem
import com.sukisu.hui.ui.component.material.SegmentedListItem
import com.sukisu.hui.ui.component.miuix.AppCard
import com.sukisu.hui.ui.component.statustag.StatusTag
import com.sukisu.hui.ui.theme.backgroundAwareCardColors
import com.sukisu.hui.ui.theme.isInDarkTheme
import com.sukisu.hui.ui.util.ownerNameForUid
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState as rememberMiuixPullToRefreshState
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.ArrowRight
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * List rendering of the superuser screen, in both skins.
 *
 * One header with the filter chips, one grouped row per uid, and the app rows revealed underneath.
 * The sort/filter and search chrome lives in SuperUserPartsMenus.kt; both files render the same
 * uiState and share the icon shape below.
 */

private val AppIconShape = RoundedCornerShape(14.dp)

@Composable
private fun SuperUserHeaderMaterial(
    grantedCount: Int,
    totalCount: Int,
    filter: AppFilter,
    onFilterChange: (AppFilter) -> Unit,
    showSystemApps: Boolean,
    onToggleShowSystemApps: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current

    @Composable
    fun Chip(selected: Boolean, label: String, onClick: () -> Unit) {
        FilterChip(
            selected = selected,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                onClick()
            },
            label = { MaterialText(label) },
            shape = CircleShape,
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.inverseSurface,
                selectedLabelColor = MaterialTheme.colorScheme.inverseOnSurface,
            ),
        )
    }

    Column(
        modifier = Modifier.padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MaterialText(
            text = stringResource(R.string.superuser_granted_summary, grantedCount, totalCount),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        ) {
            Chip(filter == AppFilter.All, stringResource(R.string.superuser_filter_all)) {
                onFilterChange(AppFilter.All)
            }
            Chip(filter == AppFilter.Root, "ROOT") { onFilterChange(AppFilter.Root) }
            Chip(filter == AppFilter.Custom, stringResource(R.string.profile_custom)) {
                onFilterChange(AppFilter.Custom)
            }
            Chip(showSystemApps, stringResource(R.string.superuser_filter_system), onToggleShowSystemApps)
        }
    }
}

@Composable
internal fun SuperUserGroupMaterial(
    group: GroupedApps,
    selected: Boolean,
    expanded: Boolean,
    showMatched: Boolean,
    onToggleExpand: () -> Unit,
    onClickPrimary: () -> Unit,
) {
    Column {
        GroupItemMaterial(
            group = group,
            selected = selected,
            onToggleExpand = onToggleExpand,
            onClickPrimary = onClickPrimary,
        )
        AnimatedVisibility(
            visible = expanded && group.apps.size > 1,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column {
                group.apps.forEach { app ->
                    SuperUserSimpleAppItemMaterial(
                        app = app,
                        matched = showMatched &&
                            group.matchedIdentifiers.contains(app.displayIdentifier),
                        onNavigate = onClickPrimary,
                    )
                }
            }
        }
    }
}

@Composable
internal fun SuperUserAppListMaterial(
    uiState: SuperUserUiState,
    actions: SuperUserActions,
    scrollBehavior: TopAppBarScrollBehavior,
    innerPadding: PaddingValues,
    bottomInnerPadding: Dp,
) {
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val refreshTick = remember { mutableIntStateOf(0) }
    val pullToRefreshState = rememberPullToRefreshState()
    val expandedUids = remember { mutableStateOf(setOf<Int>()) }
    var filter by rememberSaveable { mutableStateOf(AppFilter.All) }
    val visibleApps = remember(uiState.groupedApps, filter) {
        when (filter) {
            AppFilter.All -> uiState.groupedApps
            AppFilter.Root -> uiState.groupedApps.filter { it.anyAllowSu }
            AppFilter.Custom -> uiState.groupedApps.filter { it.anyCustom }
        }
    }
    val latestGroupedApps = rememberUpdatedState(visibleApps)
    val latestRefreshing = rememberUpdatedState(uiState.isRefreshing)
    ScrollToTopOnChange(
        listState,
        uiState.sortConfig,
        uiState.showSystemApps,
        uiState.showOnlyPrimaryUserApps,
        filter,
        refreshTick.intValue,
        isBusy = { latestRefreshing.value },
    ) { latestGroupedApps.value }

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
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 0.dp,
                bottom = 16.dp + bottomInnerPadding
            ),
        ) {
            item(key = "header", contentType = "header") {
                SuperUserHeaderMaterial(
                    grantedCount = uiState.groupedApps.count { it.anyAllowSu },
                    totalCount = uiState.groupedApps.size,
                    filter = filter,
                    onFilterChange = { filter = it },
                    showSystemApps = uiState.showSystemApps,
                    onToggleShowSystemApps = actions.onToggleShowSystemApps,
                )
            }
            itemsIndexed(visibleApps, key = { _, item -> item.uid }) { index, group ->
                val expanded = expandedUids.value.contains(group.uid)
                val onToggleExpand = {
                    if (group.apps.size > 1) {
                        expandedUids.value = if (expandedUids.value.contains(group.uid)) {
                            expandedUids.value - group.uid
                        } else {
                            expandedUids.value + group.uid
                        }
                    }
                }
                SegmentedItem(
                    index = index,
                    count = visibleApps.size,
                    modifier = Modifier.animateItem(),
                ) {
                    SuperUserGroupMaterial(
                        group = group,
                        selected = expanded,
                        expanded = expanded,
                        showMatched = false,
                        onToggleExpand = onToggleExpand,
                        onClickPrimary = { actions.onOpenProfile(group) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SuperUserSimpleAppItemMaterial(
    app: AppInfo,
    matched: Boolean = false,
    onNavigate: () -> Unit,
) {
    ListItem(
        onClick = onNavigate,
        modifier = Modifier.padding(horizontal = 4.dp),
        colors = ListItemDefaults.colors(
            containerColor = if (matched) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp)
            }
        ),
        content = { MaterialText(app.label, overflow = TextOverflow.Ellipsis, maxLines = 1) },
        supportingContent = {
            MaterialText(
                app.displayIdentifier,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                overflow = TextOverflow.Ellipsis,
                maxLines = 1
            )
        },
        leadingContent = {
            AppIconImage(
                packageInfo = app.packageInfo,
                label = app.label,
                modifier = Modifier
                    .padding(start = 4.dp)
                    .size(36.dp)
                    .clip(AppIconShape)
            )
        },
        trailingContent = {
            MaterialIcon(
                Icons.Filled.Remove,
                contentDescription = null,
                modifier = Modifier.padding(end = 4.dp)
            )
        }
    )
}

@Composable
private fun GroupItemMaterial(
    group: GroupedApps,
    selected: Boolean,
    onToggleExpand: () -> Unit,
    onClickPrimary: () -> Unit,
) {
    val bg = MaterialTheme.colorScheme.primary
    val fg = MaterialTheme.colorScheme.onPrimary
    val umountBg = MaterialTheme.colorScheme.tertiaryContainer
    val umountFg = MaterialTheme.colorScheme.onTertiaryContainer
    val customBg = MaterialTheme.colorScheme.secondaryContainer
    val customFg = MaterialTheme.colorScheme.onSecondaryContainer
    val otherBg = MaterialTheme.colorScheme.tertiary
    val otherFg = MaterialTheme.colorScheme.onTertiary

    val userId = group.uid / 100000
    val tags = remember(group.anyAllowSu, group.shouldUmount, group.anyCustom, userId) {
        buildList {
            if (group.anyAllowSu) add(StatusMeta("ROOT", bg, fg))
            if (group.shouldUmount) add(StatusMeta("UMOUNT", umountBg, umountFg))
            if (group.anyCustom) add(StatusMeta("CUSTOM", customBg, customFg))
            if (userId != 0) add(StatusMeta("USER $userId", otherBg, otherFg))
        }
    }
    val summaryText = if (group.apps.size > 1) {
        stringResource(R.string.group_contains_apps, group.apps.size)
    } else {
        group.primary.displayIdentifier
    }
    SegmentedListItem(
        selected = selected,
        onClick = onClickPrimary,
        onLongClick = if (group.apps.size > 1) onToggleExpand else null,
        headlineContent = {
            MaterialText(
                text = if (group.apps.size > 1) ownerNameForUid(group.uid) else group.primary.label,
                overflow = TextOverflow.Ellipsis,
                maxLines = 1
            )
        },
        supportingContent = {
            MaterialText(
                text = summaryText,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = if (group.apps.size > 1) null else FontFamily.Monospace,
                overflow = TextOverflow.Ellipsis,
                maxLines = 1
            )
        },
        trailingContent = {
            if (tags.isNotEmpty()) {
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)
                ) {
                    tags.forEach { tag ->
                        StatusTag(
                            label = tag.label,
                            backgroundColor = tag.bg,
                            contentColor = tag.fg
                        )
                    }
                }
            }
        },
        leadingContent = {
            AppIconImage(
                packageInfo = group.primary.packageInfo,
                label = group.primary.label,
                modifier = Modifier
                    .size(48.dp)
                    .clip(AppIconShape)
            )
        },
    )
}

@Composable
private fun SuperUserHeaderMiuix(
    grantedCount: Int,
    totalCount: Int,
    filter: AppFilter,
    onFilterChange: (AppFilter) -> Unit,
    showSystemApps: Boolean,
    onToggleShowSystemApps: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current

    @Composable
    fun Chip(selected: Boolean, label: String, onClick: () -> Unit) {
        MiuixText(
            text = label,
            modifier = Modifier
                .clip(CircleShape)
                .background(if (selected) colorScheme.primary else colorScheme.surfaceContainer)
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    onClick()
                }
                .padding(horizontal = 14.dp, vertical = 7.dp),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = if (selected) colorScheme.onPrimary else colorScheme.onSurfaceVariantSummary,
        )
    }

    Column(
        modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.s),
    ) {
        MiuixText(
            text = stringResource(R.string.superuser_granted_summary, grantedCount, totalCount),
            modifier = Modifier.padding(horizontal = 4.dp),
            fontSize = 14.sp,
            color = colorScheme.onSurfaceVariantSummary,
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        ) {
            Chip(filter == AppFilter.All, stringResource(R.string.superuser_filter_all)) {
                onFilterChange(AppFilter.All)
            }
            Chip(filter == AppFilter.Root, "ROOT") { onFilterChange(AppFilter.Root) }
            Chip(filter == AppFilter.Custom, stringResource(R.string.profile_custom)) {
                onFilterChange(AppFilter.Custom)
            }
            Chip(showSystemApps, stringResource(R.string.superuser_filter_system), onToggleShowSystemApps)
        }
    }
}

@Composable
internal fun SuperUserAppListMiuix(
    uiState: SuperUserUiState,
    actions: SuperUserActions,
    scrollBehavior: ScrollBehavior,
    innerPadding: PaddingValues,
    bottomInnerPadding: Dp,
    backdrop: LayerBackdrop?,
) {
    val layoutDirection = LocalLayoutDirection.current
    val lazyListState = rememberLazyListState()
    val refreshTick = remember { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableStateOf(AppFilter.All) }
    val visibleApps = remember(uiState.groupedApps, filter) {
        when (filter) {
            AppFilter.All -> uiState.groupedApps
            AppFilter.Root -> uiState.groupedApps.filter { it.anyAllowSu }
            AppFilter.Custom -> uiState.groupedApps.filter { it.anyCustom }
        }
    }
    val latestGroupedApps = rememberUpdatedState(visibleApps)
    val latestRefreshing = rememberUpdatedState(uiState.isRefreshing)
    ScrollToTopOnChange(
        lazyListState,
        uiState.sortConfig,
        uiState.showSystemApps,
        uiState.showOnlyPrimaryUserApps,
        filter,
        refreshTick.intValue,
        isBusy = { latestRefreshing.value },
    ) { latestGroupedApps.value }
    val pullToRefreshState = rememberMiuixPullToRefreshState()
    val refreshTexts = listOf(
        stringResource(R.string.refresh_pulling),
        stringResource(R.string.refresh_release),
        stringResource(R.string.refresh_refresh),
        stringResource(R.string.refresh_complete),
    )
    val expandedUids = remember { mutableStateOf(setOf<Int>()) }

    PullToRefresh(
        isRefreshing = uiState.isRefreshing,
        pullToRefreshState = pullToRefreshState,
        onRefresh = {
            actions.onRefresh()
            refreshTick.intValue++
        },
        refreshTexts = refreshTexts,
        contentPadding = PaddingValues(
            top = innerPadding.calculateTopPadding() + 6.dp,
            start = innerPadding.calculateStartPadding(layoutDirection),
            end = innerPadding.calculateEndPadding(layoutDirection)
        ),
    ) {
        Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
            LazyColumn(
                state = lazyListState,
                modifier = Modifier
                    .fillMaxHeight()
                    .scrollEndHaptic()
                    .overScrollVertical()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + 6.dp,
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    end = innerPadding.calculateEndPadding(layoutDirection)
                ),
                overscrollEffect = null,
            ) {
                item(key = "header", contentType = "header") {
                    SuperUserHeaderMiuix(
                        grantedCount = uiState.groupedApps.count { it.anyAllowSu },
                        totalCount = uiState.groupedApps.size,
                        filter = filter,
                        onFilterChange = { filter = it },
                        showSystemApps = uiState.showSystemApps,
                        onToggleShowSystemApps = actions.onToggleShowSystemApps,
                    )
                }
                items(visibleApps, key = { it.uid }, contentType = { "group" }) { group ->
                    val expanded = expandedUids.value.contains(group.uid)
                    SuperUserGroupMiuix(
                        group = group,
                        expanded = expanded,
                        showMatched = false,
                        onToggleExpand = {
                            if (group.apps.size > 1) {
                                expandedUids.value =
                                    if (expanded) {
                                        expandedUids.value - group.uid
                                    } else {
                                        expandedUids.value + group.uid
                                    }
                            }
                        },
                        onClick = { actions.onOpenProfile(group) },
                        modifier = Modifier.animateItem(),
                    )
                }
                item {
                    Spacer(Modifier.height(bottomInnerPadding))
                }
            }
        }
    }
}

@Composable
internal fun SuperUserGroupMiuix(
    group: GroupedApps,
    expanded: Boolean,
    showMatched: Boolean,
    onToggleExpand: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        GroupItemMiuix(
            group = group,
            onToggleExpand = onToggleExpand,
            onClickPrimary = onClick,
        )
        AnimatedVisibility(
            visible = expanded && group.apps.size > 1,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column {
                group.apps.forEach { app ->
                    SuperUserSimpleAppItemMiuix(
                        app = app,
                        matched = showMatched &&
                            group.matchedIdentifiers.contains(app.displayIdentifier),
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun SuperUserSimpleAppItemMiuix(
    app: AppInfo,
    matched: Boolean = false,
) {
    Row {
        Box(
            modifier = Modifier
                .padding(start = 12.dp)
                .width(6.dp)
                .height(24.dp)
                .align(Alignment.CenterVertically)
                .clip(RoundedCornerShape(HuiRadius.inner))
                .background(if (matched) colorScheme.primary else colorScheme.primaryContainer)
        )
        AppCard(
            modifier = Modifier
                .padding(start = 6.dp, end = 12.dp, bottom = 6.dp),
            colors = backgroundAwareCardColors(),
        ) {
            BasicComponent(
                title = app.label,
                summary = app.displayIdentifier,
                startAction = {
                    AppIconImage(
                        packageInfo = app.packageInfo,
                        label = app.label,
                        modifier = Modifier
                            .padding(end = 2.dp)
                            .size(40.dp)
                            .clip(AppIconShape)
                    )
                },
                insideMargin = PaddingValues(horizontal = 9.dp)
            )
        }
    }
}

@Composable
private fun GroupItemMiuix(
    group: GroupedApps,
    onToggleExpand: () -> Unit,
    onClickPrimary: () -> Unit,
) {
    val isInDarkTheme = isInDarkTheme()
    val bg = colorScheme.secondaryContainer.copy(alpha = 0.8f)
    val rootBg = colorScheme.tertiaryContainer.copy(alpha = 0.6f)
    val unmountBg = if (isInDarkTheme) Color.White.copy(alpha = 0.4f) else Color.Black.copy(alpha = 0.3f)
    val fg = colorScheme.onSecondaryContainer
    val rootFg = colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
    val unmountFg = if (isInDarkTheme) Color.Black.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.8f)

    val userId = group.uid / 100000
    val tags = remember(group.anyAllowSu, group.shouldUmount, group.anyCustom, userId) {
        buildList {
            if (group.anyAllowSu) add(StatusMeta("ROOT", rootBg, rootFg))
            if (group.shouldUmount) add(StatusMeta("UMOUNT", unmountBg, unmountFg))
            if (group.anyCustom) add(StatusMeta("CUSTOM", bg, fg))
            if (userId != 0) add(StatusMeta("USER $userId", bg, fg))
        }
    }
    AppCard(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
        colors = backgroundAwareCardColors(),
        onClick = onClickPrimary,
        onLongPress = if (group.apps.size > 1) onToggleExpand else null,
        showIndication = true,
        insideMargin = PaddingValues(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppIconImage(
                packageInfo = group.primary.packageInfo,
                label = group.primary.label,
                modifier = Modifier
                    .padding(end = 10.dp)
                    .size(48.dp)
                    .clip(AppIconShape)
            )
            Column(
                modifier = Modifier
                    .weight(1f),
            ) {
                MiuixText(
                    text = if (group.apps.size > 1) ownerNameForUid(group.uid) else group.primary.label,
                    modifier = Modifier.basicMarquee(),
                    fontWeight = FontWeight(550),
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
                MiuixText(
                    text = if (group.apps.size > 1) {
                        stringResource(R.string.group_contains_apps, group.apps.size)
                    } else {
                        group.primary.displayIdentifier
                    },
                    modifier = Modifier
                        .basicMarquee(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight(550),
                    fontFamily = if (group.apps.size > 1) null else FontFamily.Monospace,
                    color = colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    softWrap = false
                )
            }
            if (tags.isNotEmpty()) {
                Column(
                    modifier = Modifier.padding(start = 16.dp),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)
                ) {
                    tags.forEach { tag ->
                        StatusTag(
                            label = tag.label,
                            backgroundColor = tag.bg,
                            contentColor = tag.fg
                        )
                    }
                }
            }
            val layoutDirection = LocalLayoutDirection.current
            Image(
                modifier = Modifier
                    .graphicsLayer {
                        if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                    }
                    .padding(start = 8.dp)
                    .size(width = 10.dp, height = 16.dp),
                imageVector = MiuixIcons.Basic.ArrowRight,
                contentDescription = null,
                colorFilter = ColorFilter.tint(colorScheme.onSurfaceVariantActions),
            )
        }
    }
}
