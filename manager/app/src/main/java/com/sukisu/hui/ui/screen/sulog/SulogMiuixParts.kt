package com.sukisu.hui.ui.screen.sulog

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.foundation.Image
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.ListPopupDefaults
import com.sukisu.hui.ui.component.ScrollToTopOnChange
import com.sukisu.hui.ui.component.SearchStatus
import com.sukisu.hui.ui.component.miuix.AppCard
import com.sukisu.hui.ui.component.miuix.SearchBarFake
import com.sukisu.hui.ui.component.miuix.SearchBox
import com.sukisu.hui.ui.component.miuix.SearchPager
import com.sukisu.hui.ui.component.miuix.WarningCard
import com.sukisu.hui.ui.component.statustag.StatusTag
import com.sukisu.hui.ui.util.BlurredBar
import com.sukisu.hui.ui.util.CustomTextKey
import com.sukisu.hui.ui.util.SulogEntry
import com.sukisu.hui.ui.util.SulogEventFilter
import com.sukisu.hui.ui.util.customText
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.ArrowRight
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Delete
import top.yukonga.miuix.kmp.icon.extended.Filter
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.isDynamicColor
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/** Blur-aware top bar: back chevron, clean action, filter menu and the collapsed search bar. */
@Composable
internal fun SulogTopBarMiuix(
    state: SulogScreenState,
    actions: SulogActions,
    searchStatus: SearchStatus,
    onSearchStatusChange: (SearchStatus) -> Unit,
    dynamicTopPadding: Dp,
    barColor: Color,
    backdrop: LayerBackdrop?,
    scrollBehavior: ScrollBehavior,
) {
    val density = LocalDensity.current
    BlurredBar(backdrop) {
        searchStatus.TopAppBarAnim(backgroundColor = barColor) {
            TopAppBar(
                color = barColor,
                title = customText(CustomTextKey.PAGE_SULOG),
                navigationIcon = {
                    IconButton(
                        onClick = actions.onBack,
                    ) {
                        val layoutDirection = LocalLayoutDirection.current
                        Icon(
                            modifier = Modifier.graphicsLayer {
                                if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                            },
                            imageVector = MiuixIcons.Back,
                            contentDescription = null,
                            tint = colorScheme.onSurface,
                        )
                    }
                },
                actions = {
                    IconButton(
                        modifier = Modifier.padding(end = 8.dp),
                        onClick = actions.onCleanFile,
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Delete,
                            tint = colorScheme.onSurface,
                            contentDescription = stringResource(R.string.sulog_clean_title),
                        )
                    }

                    SulogFilterMenuMiuix(state = state, actions = actions)
                },
                scrollBehavior = scrollBehavior,
                bottomContent = {
                    Box(
                        modifier = Modifier
                            .alpha(if (searchStatus.isCollapsed()) 1f else 0f)
                            .onGloballyPositioned { coordinates ->
                                with(density) {
                                    val newOffsetY = coordinates.positionInWindow().y.toDp()
                                    if (searchStatus.offsetY != newOffsetY) {
                                        onSearchStatusChange(searchStatus.copy(offsetY = newOffsetY))
                                    }
                                }
                            }
                            .then(
                                if (searchStatus.isCollapsed()) {
                                    Modifier.pointerInput(Unit) {
                                        detectTapGestures {
                                            onSearchStatusChange(searchStatus.copy(current = SearchStatus.Status.EXPANDING))
                                        }
                                    }
                                } else Modifier,
                            ),
                    ) {
                        SearchBarFake(searchStatus.label, dynamicTopPadding)
                    }
                }
            )
        }
    }
}

/** Event filter trigger and its popup, hosted in the top bar action slot. */
@Composable
internal fun SulogFilterMenuMiuix(
    state: SulogScreenState,
    actions: SulogActions,
) {
    Box {
        val showFilterPopup = remember { mutableStateOf(false) }
        OverlayListPopup(
            show = showFilterPopup.value,
            popupPositionProvider = ListPopupDefaults.MenuPositionProvider,
            alignment = PopupPositionProvider.Align.TopEnd,
            onDismissRequest = {
                showFilterPopup.value = false
            },
            content = {
                ListPopupColumn {
                    SulogEventFilter.entries.forEachIndexed { index, filter ->
                        DropdownImpl(
                            text = sulogFilterLabel(filter),
                            isSelected = filter in state.selectedFilters,
                            optionSize = SulogEventFilter.entries.size,
                            onSelectedIndexChange = {
                                actions.onToggleFilter(filter)
                            },
                            index = index,
                        )
                    }
                }
            },
        )
        IconButton(
            onClick = { showFilterPopup.value = true },
            holdDownState = showFilterPopup.value,
        ) {
            Icon(
                imageVector = MiuixIcons.Filter,
                tint = colorScheme.onSurface,
                contentDescription = stringResource(R.string.sulog_filter_title),
            )
        }
    }
}

/** Result list rendered in the search pager while the search box is expanded. */
@Composable
internal fun SulogSearchResultsMiuix(
    state: SulogScreenState,
    searchStatus: SearchStatus,
    onSearchStatusChange: (SearchStatus) -> Unit,
    searchBarTopPadding: Dp,
    onEntryClick: (SulogEntry) -> Unit,
) {
    searchStatus.SearchPager(
        onSearchStatusChange = { onSearchStatusChange(it) },
        defaultResult = {},
        searchBarTopPadding = searchBarTopPadding,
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
            sulogEntriesSection(
                entries = state.visibleEntries,
                errorMessage = state.errorMessage,
                onEntryClick = onEntryClick,
            )
            item {
                Spacer(Modifier.height(imeBottomPadding))
            }
        }
    }
}

/** Scrolling body of the screen: status banner, log file selector and entries. */
@Composable
internal fun SulogListPaneMiuix(
    state: SulogScreenState,
    actions: SulogActions,
    searchStatus: SearchStatus,
    innerPadding: PaddingValues,
    backdrop: LayerBackdrop?,
    scrollBehavior: ScrollBehavior,
    onEntryClick: (SulogEntry) -> Unit,
) {
    val pullToRefreshState = rememberPullToRefreshState()
    val listState = rememberLazyListState()
    val fileSelector = buildSulogFileSelector(state.files, state.selectedFilePath)
    val refreshTexts = listOf(
        stringResource(R.string.refresh_pulling),
        stringResource(R.string.refresh_release),
        stringResource(R.string.refresh_refresh),
        stringResource(R.string.refresh_complete),
    )
    val layoutDirection = LocalLayoutDirection.current
    searchStatus.SearchBox {
        PullToRefresh(
            isRefreshing = state.isLoading || state.isRefreshing,
            pullToRefreshState = pullToRefreshState,
            onRefresh = actions.onRefresh,
            refreshTexts = refreshTexts,
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 6.dp,
                start = innerPadding.calculateStartPadding(layoutDirection),
                end = innerPadding.calculateEndPadding(layoutDirection),
            ),
        ) {
            val latestVisibleEntries = rememberUpdatedState(state.visibleEntries)
            ScrollToTopOnChange(
                listState,
                state.searchText,
                state.selectedFilters,
                state.selectedFilePath,
            ) { latestVisibleEntries.value }
            Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxHeight()
                        .scrollEndHaptic()
                        .overScrollVertical()
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(
                        top = innerPadding.calculateTopPadding() + 6.dp,
                        start = innerPadding.calculateStartPadding(layoutDirection),
                        end = innerPadding.calculateEndPadding(layoutDirection),
                    ),
                    overscrollEffect = null,
                ) {
                    item {
                        SulogStatusSection(state, actions)
                    }

                    item {
                        AppCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .padding(bottom = 12.dp),
                        ) {
                            OverlayDropdownPreference(
                                title = stringResource(R.string.sulog_log_files),
                                items = fileSelector.items,
                                enabled = fileSelector.items.isNotEmpty(),
                                selectedIndex = fileSelector.selectedIndex,
                                onSelectedIndexChange = { index ->
                                    state.files.getOrNull(index)?.let { file ->
                                        actions.onSelectFile(file.path)
                                    }
                                },
                            )
                        }
                    }

                    sulogEntriesSection(
                        entries = state.visibleEntries,
                        errorMessage = state.errorMessage,
                        onEntryClick = onEntryClick,
                    )

                    item {
                        Spacer(
                            Modifier.height(
                                WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
                                        WindowInsets.captionBar.asPaddingValues().calculateBottomPadding()
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SulogStatusSection(
    state: SulogScreenState,
    actions: SulogActions,
) {
    // Skip entirely when no banner is shown; an empty Row would still take up
    // its bottom padding above the file selector.
    val showBanner = when (state.sulogStatus) {
        "unsupported", "managed", "forced" -> true
        "supported" -> !state.isSulogEnabled
        else -> false
    }
    if (!showBanner) return

    Row(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
    ) {
        when (state.sulogStatus) {
            "unsupported" -> {
                WarningCard(
                    message = stringResource(R.string.sulog_unsupported_title),
                )
            }

            "managed" -> {
                WarningCard(
                    message = stringResource(R.string.feature_status_managed_summary),
                )
            }

            "forced" -> {
                WarningCard(
                    message = stringResource(R.string.feature_status_forced_summary),
                )
            }

            "supported" if true -> {
                WarningCard(
                    message = stringResource(R.string.sulog_disabled_title),
                    action = {
                        TextButton(
                            text = stringResource(R.string.sulog_enable_action),
                            onClick = actions.onEnableSulog,
                            minHeight = 28.dp,
                            cornerRadius = 50.dp,
                            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            colors = ButtonDefaults.textButtonColors(
                                color = if (isDynamicColor) colorScheme.onErrorContainer else colorScheme.error,
                                textColor = colorScheme.onError,
                            ),
                        )
                    },
                )
            }

            else -> Unit
        }
    }
}

private fun LazyListScope.sulogEntriesSection(
    entries: List<SulogEntry>,
    errorMessage: String?,
    onEntryClick: (SulogEntry) -> Unit,
) {
    when {
        errorMessage != null -> item {
            SulogMessageCard(
                modifier = Modifier.fillParentMaxSize(),
                title = stringResource(R.string.sulog_failed_to_load),
                summary = errorMessage,
            )
        }

        else -> itemsIndexed(entries, key = { index, entry -> "$index-${entry.key}" }) { _, entry ->
            SulogEntryCard(
                entry = entry,
                onClick = { onEntryClick(entry) },
            )
        }
    }
}

@Composable
private fun SulogEntryCard(
    entry: SulogEntry,
    onClick: () -> Unit,
) {
    AppCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
        onClick = onClick,
        showIndication = true,
        insideMargin = PaddingValues(16.dp),
    ) {
        val layoutDirection = LocalLayoutDirection.current
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs),
            ) {
                Text(
                    text = sulogEntryTitle(entry),
                    modifier = Modifier.basicMarquee(),
                    fontWeight = FontWeight(550),
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                )
                sulogEntryDescription(entry)?.let {
                    Text(
                        text = it,
                        fontSize = 12.sp,
                        color = colorScheme.onSurfaceVariantSummary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                entry.timestampText?.let {
                    Text(
                        text = it,
                        modifier = Modifier.basicMarquee(),
                        fontSize = 12.sp,
                        fontWeight = FontWeight(550),
                        color = colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    val colors = listOf(
                        colorScheme.primary to colorScheme.onPrimary,
                        colorScheme.secondaryContainer to colorScheme.onSecondaryContainer,
                        colorScheme.tertiaryContainer to colorScheme.onTertiaryContainer,
                    )
                    sulogEntrySummaryTags(entry).forEachIndexed { index, tag ->
                        val (bg, fg) = colors.getOrElse(index) { colors.last() }
                        StatusTag(label = tag, backgroundColor = bg, contentColor = fg)
                    }
                }
            }
            sulogEntryStatus(entry)?.let {
                Text(
                    text = it,
                    color = colorScheme.onSurfaceVariantActions,
                    fontSize = 12.sp,
                    fontWeight = FontWeight(550),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(start = 16.dp)
                )
            }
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

@Composable
private fun SulogMessageCard(
    modifier: Modifier,
    title: String,
    summary: String?,
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                fontSize = 17.sp,
                fontWeight = FontWeight(550),
                color = colorScheme.onSurfaceVariantSummary,
            )
            if (summary != null) {
                Text(
                    text = summary,
                    fontSize = 14.sp,
                    color = colorScheme.onSurfaceVariantSummary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
