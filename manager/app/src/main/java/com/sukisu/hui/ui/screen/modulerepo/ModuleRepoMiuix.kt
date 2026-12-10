package com.sukisu.hui.ui.screen.modulerepo

import com.sukisu.hui.design.tokens.HuiSpacing
import android.annotation.SuppressLint
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sukisu.hui.R
import com.sukisu.hui.data.model.RepoModule
import com.sukisu.hui.ui.component.ListPopupDefaults
import com.sukisu.hui.ui.component.ScrollToTopOnChange
import com.sukisu.hui.ui.component.SearchStatus
import com.sukisu.hui.ui.component.miuix.AppCard
import com.sukisu.hui.ui.component.miuix.AppScaffold
import com.sukisu.hui.ui.component.miuix.SearchBarFake
import com.sukisu.hui.ui.component.miuix.SearchBox
import com.sukisu.hui.ui.component.miuix.SearchPager
import com.sukisu.hui.ui.screen.module.ExpandableDescriptionText
import com.sukisu.hui.ui.theme.LocalBackgroundImagePath
import com.sukisu.hui.ui.theme.LocalEnableBlur
import com.sukisu.hui.ui.theme.LocalModuleDescriptionMaxLines
import com.sukisu.hui.ui.util.BlurredBar
import com.sukisu.hui.ui.util.CustomTextKey
import com.sukisu.hui.ui.util.customText
import com.sukisu.hui.ui.util.rememberBlurBackdrop
import com.sukisu.hui.ui.util.rememberContentReady
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.RefreshState
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Sort
import top.yukonga.miuix.kmp.icon.extended.TopDownloads
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * Entry composable of the module-repository list screen (Miuix).
 *
 * Layout order lives here; the detail tab bodies live in ModuleRepoMiuixPages.kt and
 * ModuleRepoMiuixReleases.kt so no single file has to carry the whole screen.
 */

@SuppressLint("LocalContextGetResourceValueCall")
@Composable
fun ModuleRepoScreenMiuix(
    state: ModuleRepoUiState,
    actions: ModuleRepoActions,
) {
    val searchStatus = state.searchStatus
    val density = LocalDensity.current
    val query = rememberRepoSearchQuery(searchStatus.searchText, actions.onSearchTextChange)
    val searchResults = remember(state.modules, query.value) {
        state.modules.filteredByQuery(query.value)
    }
    val onSearchStatusChange: (SearchStatus) -> Unit = { status ->
        query.value = status.searchText
        actions.onSearchStatusChange(status)
    }
    val onClearSearch: () -> Unit = {
        query.value = ""
        actions.onClearSearch()
    }

    val scrollBehavior = MiuixScrollBehavior()
    val dynamicTopPadding by remember {
        derivedStateOf { 12.dp * (1f - scrollBehavior.state.collapsedFraction) }
    }

    val enableBlur = LocalEnableBlur.current
    val backdrop = rememberBlurBackdrop(enableBlur)
    val blurActive = backdrop != null
    val hasCustomBackground = LocalBackgroundImagePath.current.isNotEmpty()
    val barColor = if (blurActive || hasCustomBackground) Color.Transparent else colorScheme.surface

    AppScaffold(
        topBar = {
            ModuleRepoTopBarMiuix(
                state = state,
                actions = actions,
                searchStatus = searchStatus,
                density = density,
                scrollBehavior = scrollBehavior,
                dynamicTopPadding = dynamicTopPadding,
                barColor = barColor,
                backdrop = backdrop,
            )
        },
        popupHost = {
            ModuleRepoSearchResultsMiuix(
                state = state,
                actions = actions,
                dynamicTopPadding = dynamicTopPadding,
                searchText = query.value,
                results = searchResults,
                onSearchStatusChange = onSearchStatusChange,
                onClearSearch = onClearSearch,
            )
        },
    ) { innerPadding ->
        ModuleRepoListContentMiuix(
            state = state,
            actions = actions,
            innerPadding = innerPadding,
            scrollBehavior = scrollBehavior,
            backdrop = backdrop,
        )
    }
}

@Composable
private fun ModuleRepoTopBarMiuix(
    state: ModuleRepoUiState,
    actions: ModuleRepoActions,
    searchStatus: SearchStatus,
    density: Density,
    scrollBehavior: ScrollBehavior,
    dynamicTopPadding: Dp,
    barColor: Color,
    backdrop: LayerBackdrop?,
) {
    BlurredBar(backdrop) {
        searchStatus.TopAppBarAnim(backgroundColor = barColor) {
            TopAppBar(
                color = barColor,
                title = customText(CustomTextKey.PAGE_MODULE_REPO),
                actions = {
                    ModuleRepoSortMenuMiuix(state, actions)
                },
                navigationIcon = {
                    IconButton(
                        onClick = actions.onBack
                    ) {
                        val layoutDirection = LocalLayoutDirection.current
                        Icon(
                            modifier = Modifier.graphicsLayer {
                                if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                            },
                            imageVector = MiuixIcons.Back,
                            contentDescription = null,
                            tint = colorScheme.onSurface
                        )
                    }
                },
                scrollBehavior = scrollBehavior, bottomContent = {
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
                                            actions.onSearchStatusChange(searchStatus.copy(current = SearchStatus.Status.EXPANDING))
                                        }
                                    }
                                } else Modifier,
                            ),
                    ) {
                        SearchBarFake(
                            searchStatus.label.ifEmpty { stringResource(R.string.module_repos_search_hint) },
                            dynamicTopPadding,
                        )
                    }
                }
            )
        }
    }
}

@Composable
private fun ModuleRepoSortMenuMiuix(state: ModuleRepoUiState, actions: ModuleRepoActions) {
    val showSortPopup = remember { mutableStateOf(false) }
    OverlayListPopup(
        show = showSortPopup.value,
        popupPositionProvider = ListPopupDefaults.MenuPositionProvider,
        alignment = PopupPositionProvider.Align.TopEnd,
        onDismissRequest = { showSortPopup.value = false },
        content = {
            ListPopupColumn {
                val sortOptions = listOf(
                    RepoSort.UPDATED to R.string.module_repos_sort_updated,
                    RepoSort.NAME to R.string.module_repos_sort_name,
                    RepoSort.STARS to R.string.module_repos_sort_stars,
                )
                sortOptions.forEachIndexed { index, (order, resId) ->
                    DropdownImpl(
                        text = stringResource(resId),
                        optionSize = sortOptions.size,
                        isSelected = state.sortOrder == order,
                        onSelectedIndexChange = {
                            actions.onSetSortOrder(order)
                            showSortPopup.value = false
                        },
                        index = index,
                    )
                }
            }
        })
    IconButton(
        onClick = { showSortPopup.value = true },
        holdDownState = showSortPopup.value
    ) {
        Icon(
            imageVector = MiuixIcons.Sort,
            tint = colorScheme.onSurface,
            contentDescription = stringResource(R.string.menu_sort),
        )
    }
}

@Composable
private fun ModuleRepoSearchResultsMiuix(
    state: ModuleRepoUiState,
    actions: ModuleRepoActions,
    dynamicTopPadding: Dp,
    searchText: String,
    results: List<RepoModule>,
    onSearchStatusChange: (SearchStatus) -> Unit,
    onClearSearch: () -> Unit,
) {
    repoSearchDisplayStatus(state.searchStatus, searchText).SearchPager(
        onSearchStatusChange = onSearchStatusChange,
        defaultResult = {},
        searchBarTopPadding = dynamicTopPadding,
    ) {
        if (results.isEmpty()) {
            RepoSearchEmptyMiuix(onClear = onClearSearch)
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .overScrollVertical(),
            ) {
                item {
                    Spacer(Modifier.height(6.dp))
                }
                items(results, key = { it.moduleId }, contentType = { "module" }) { module ->
                    AppCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .padding(bottom = 12.dp),
                        insideMargin = PaddingValues(16.dp),
                        showIndication = true,
                        pressFeedbackType = PressFeedbackType.Sink,
                        onClick = {
                            actions.onOpenRepoDetail(module)
                        }
                    ) {
                        Column {
                            if (module.moduleName.isNotEmpty()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RepoModuleIcon(module.iconUrl, Modifier.padding(end = 8.dp))
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = module.moduleName,
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight(550),
                                            color = colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        RepoBadgesMiuix(
                                            metamodule = module.metamodule,
                                            isScript = module.isScript,
                                            installState = repoInstallStateOf(module, state.installedVersions),
                                        )
                                    }
                                    RepoStarsMiuix(module.stars, Modifier.padding(start = 8.dp))
                                }
                            }
                            if (module.moduleId.isNotEmpty()) {
                                Text(
                                    text = "ID: ${module.moduleId}",
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 2.dp),
                                    fontWeight = FontWeight(550),
                                    color = colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            Text(
                                text = "${stringResource(id = R.string.module_author)}: ${module.authors}",
                                fontSize = 12.sp,
                                modifier = Modifier.padding(bottom = 1.dp),
                                fontWeight = FontWeight(550),
                                color = colorScheme.onSurfaceVariantSummary,
                            )
                            if (module.summary.isNotEmpty()) {
                                RepoSummaryText(module) { actions.onOpenRepoDetail(module) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RepoSearchEmptyMiuix(onClear: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.module_repos_search_empty),
            color = colorScheme.onSurfaceVariantSummary,
            fontSize = 16.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        TextButton(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .fillMaxWidth(),
            text = stringResource(R.string.module_repos_search_clear),
            onClick = onClear,
        )
    }
}

@Composable
private fun ModuleRepoListContentMiuix(
    state: ModuleRepoUiState,
    actions: ModuleRepoActions,
    innerPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop?,
) {
    val layoutDirection = LocalLayoutDirection.current
    val isLoading = state.modules.isEmpty()
    val hadDataOnEntry = remember { state.modules.isNotEmpty() }
    val contentReady = hadDataOnEntry || rememberContentReady()
    val emptyMessage = state.emptyStateMessage

    state.searchStatus.SearchBox {
        val pullToRefreshState = rememberPullToRefreshState()
        val lazyListState = rememberLazyListState()
        val refreshTick = remember { mutableIntStateOf(0) }
        val latestModules = rememberUpdatedState(state.modules)
        val latestRefreshing = rememberUpdatedState(state.isRefreshing)
        ScrollToTopOnChange(
            lazyListState,
            state.sortOrder,
            refreshTick.intValue,
            isBusy = { latestRefreshing.value },
        ) { latestModules.value }
        val refreshTexts = listOf(
            stringResource(R.string.refresh_pulling),
            stringResource(R.string.refresh_release),
            stringResource(R.string.refresh_refresh),
            stringResource(R.string.refresh_complete),
        )
        PullToRefresh(
            isRefreshing = state.isRefreshing,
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
            if (!contentReady || isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            top = innerPadding.calculateTopPadding(),
                            start = innerPadding.calculateStartPadding(layoutDirection),
                            end = innerPadding.calculateEndPadding(layoutDirection),
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (emptyMessage != null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = stringResource(emptyMessage),
                                color = colorScheme.onSurfaceVariantSummary,
                                fontSize = 16.sp
                            )
                            Spacer(Modifier.height(12.dp))
                            TextButton(
                                modifier = Modifier
                                    .padding(horizontal = 24.dp)
                                    .fillMaxWidth(),
                                text = stringResource(R.string.network_retry),
                                onClick = actions.onRefresh,
                            )
                        }
                    } else if (pullToRefreshState.refreshState == RefreshState.Idle) {
                        InfiniteProgressIndicator()
                    }
                }
            } else {
                ModuleRepoListMiuix(
                    state = state,
                    actions = actions,
                    innerPadding = innerPadding,
                    scrollBehavior = scrollBehavior,
                    backdrop = backdrop,
                    lazyListState = lazyListState,
                )
            }
        }
    }
}

@Composable
private fun ModuleRepoListMiuix(
    state: ModuleRepoUiState,
    actions: ModuleRepoActions,
    innerPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop?,
    lazyListState: LazyListState,
) {
    val layoutDirection = LocalLayoutDirection.current
    // 圈子热门：按星标取前 8，横向滑。只在默认排序时出现，免得和用户自己选的排序打架。
    val featured = remember(state.modules) { RepoFeaturedBuilder.build(state.modules) }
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
            if (state.stale) {
                item(key = "__notice_stale", contentType = "notice") {
                    Text(
                        text = stringResource(R.string.module_repo_using_cache),
                        fontSize = 12.sp,
                        color = colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier
                            .padding(horizontal = 24.dp)
                            .padding(bottom = 8.dp),
                    )
                }
            }
            if (featured.modules.isNotEmpty() && state.sortOrder == RepoSort.UPDATED) {
                item(key = "__featured", contentType = "featured") {
                    RepoFeaturedRowMiuix(
                        modules = featured.modules,
                        installedVersions = state.installedVersions,
                        onClick = { actions.onOpenRepoDetail(it) },
                    )
                }
            }
            items(items = state.modules, key = { it.moduleId }, contentType = { "module" }) { module ->
                ModuleRepoCardMiuix(
                    module = module,
                    installedVersions = state.installedVersions,
                    onClick = { actions.onOpenRepoDetail(module) },
                )
            }
            item {
                Spacer(Modifier.height(WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()))
            }
        }
    }
}

@Composable
private fun ModuleRepoCardMiuix(
    module: RepoModule,
    installedVersions: Map<String, Long>,
    onClick: () -> Unit,
) {
    val moduleAuthor = stringResource(id = R.string.module_author)

    AppCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
        insideMargin = PaddingValues(16.dp),
        showIndication = true,
        onClick = onClick) {
        Column {
            if (module.moduleName.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RepoModuleIcon(module.iconUrl, Modifier.padding(end = 8.dp))
                    Text(
                        text = module.moduleName,
                        fontSize = 17.sp,
                        fontWeight = FontWeight(550),
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    RepoBadgesMiuix(
                        metamodule = module.metamodule,
                        isScript = module.isScript,
                        installState = repoInstallStateOf(module, installedVersions),
                    )
                }
            }
            if (module.moduleId.isNotEmpty()) {
                Text(
                    text = "ID: ${module.moduleId}",
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 2.dp),
                    fontWeight = FontWeight(550),
                    color = colorScheme.onSurfaceVariantSummary,
                )
            }
            if (module.authors.isNotEmpty()) Text(
                text = "$moduleAuthor: ${module.authors}",
                fontSize = 12.sp,
                modifier = Modifier.padding(bottom = 1.dp),
                fontWeight = FontWeight(550),
                color = colorScheme.onSurfaceVariantSummary,
            )
            if (module.summary.isNotEmpty()) {
                RepoSummaryText(module, onClick)
            }
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                thickness = 0.5.dp,
                color = colorScheme.outline.copy(alpha = 0.5f)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s)
            ) {
                Row {
                    Text(
                        text = module.latestVersion,
                        fontSize = 12.sp,
                        color = colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    RepoStarsMiuix(module.stars, Modifier.padding(start = 12.dp))
                    Spacer(Modifier.weight(1f))
                    if (module.latestReleaseTime.isNotEmpty()) {
                        Text(
                            text = module.latestReleaseTime,
                            fontSize = 12.sp,
                            color = colorScheme.onSurfaceVariantSummary,
                            textAlign = TextAlign.End
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RepoSummaryText(module: RepoModule, onModuleClick: () -> Unit) {
    val maxLinesLimit = LocalModuleDescriptionMaxLines.current
    var expanded by rememberSaveable(module.moduleId) { mutableStateOf(false) }
    var canExpand by rememberSaveable(module.moduleId) { mutableStateOf(true) }
    ExpandableDescriptionText(
        text = module.summary,
        expanded = expanded,
        maxLinesLimit = maxLinesLimit,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                if (canExpand) {
                    expanded = !expanded
                } else {
                    onModuleClick()
                }
            },
        fontSize = 14.sp,
        color = colorScheme.onSurfaceVariantSummary,
        onCanExpandChange = { canExpand = it },
    )
}


@Composable
private fun RepoStarsMiuix(stars: Int?, modifier: Modifier = Modifier) {
    if (stars == null || stars <= 0) return
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Icon(
            imageVector = MiuixIcons.TopDownloads,
            contentDescription = stringResource(R.string.module_repos_sort_stars),
            tint = colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = formatStarCount(stars),
            fontSize = 12.sp,
            color = colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(start = 4.dp)
        )
    }
}

@Composable
private fun MiuixTag(text: String, background: Color, tint: Color) {
    Text(
        text = text,
        fontSize = 12.sp,
        color = tint,
        modifier = Modifier
            .padding(start = 6.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(background)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        fontWeight = FontWeight(750),
        maxLines = 1
    )
}

@Composable
private fun RepoBadgesMiuix(
    metamodule: Boolean,
    isScript: Boolean,
    installState: RepoInstallState,
) {
    if (metamodule) {
        MiuixTag(
            text = "META",
            background = colorScheme.tertiaryContainer.copy(alpha = 0.6f),
            tint = colorScheme.onTertiaryContainer.copy(alpha = 0.8f),
        )
    }
    if (isScript) {
        MiuixTag(
            text = stringResource(R.string.module_repo_script_badge),
            background = colorScheme.tertiaryContainer.copy(alpha = 0.6f),
            tint = colorScheme.onTertiaryContainer.copy(alpha = 0.8f),
        )
    }
    when (installState) {
        RepoInstallState.UPDATABLE -> MiuixTag(
            text = stringResource(R.string.module_repo_update_available),
            background = colorScheme.primary.copy(alpha = 0.15f),
            tint = colorScheme.primary,
        )

        RepoInstallState.INSTALLED -> MiuixTag(
            text = stringResource(R.string.module_repo_installed),
            background = colorScheme.secondaryContainer.copy(alpha = 0.8f),
            tint = colorScheme.onSecondaryContainer,
        )

        RepoInstallState.NONE -> {}
    }
}


/**
 * 模块仓库顶部的「圈子热门」。
 *
 * 横向滚动的卡片，标题一行 + 星标，点击直接进模块详情。
 * 数据来自 RepoFeaturedBuilder，只取星标前 8，离线也能看。
 */
@Composable
private fun RepoFeaturedRowMiuix(
    modules: List<RepoModule>,
    installedVersions: Map<String, Long>,
    onClick: (RepoModule) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.module_repo_popular),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.module_repo_sorted_by_stars),
                fontSize = 11.sp,
                color = colorScheme.onSurfaceVariantSummary,
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(items = modules, key = { it.moduleId }) { module ->
                val installed = installedVersions.containsKey(module.moduleId)
                AppCard(
                    modifier = Modifier
                        .width(150.dp)
                        .clickable { onClick(module) },
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = module.moduleName,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = module.summary,
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = colorScheme.onSurfaceVariantSummary,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "★ " + (module.stars ?: 0),
                                fontSize = 11.sp,
                                color = colorScheme.onSurfaceVariantSummary,
                            )
                            if (installed) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.module_repo_installed),
                                    fontSize = 11.sp,
                                    color = colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
