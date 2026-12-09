package com.sukisu.hui.ui.screen.modulerepo

import com.sukisu.hui.design.tokens.HuiSpacing
import android.annotation.SuppressLint
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.data.model.RepoModule
import com.sukisu.hui.ui.component.ScrollToTopOnChange
import com.sukisu.hui.ui.component.material.ExpressiveScaffold
import com.sukisu.hui.ui.component.material.SearchAppBar
import com.sukisu.hui.ui.component.material.TonalCard
import com.sukisu.hui.ui.component.material.TopBarBackButton
import com.sukisu.hui.ui.component.statustag.StatusTag
import com.sukisu.hui.ui.screen.module.ExpandableDescriptionText
import com.sukisu.hui.ui.theme.LocalModuleDescriptionMaxLines
import com.sukisu.hui.ui.util.CustomTextKey
import com.sukisu.hui.ui.util.customText
import com.sukisu.hui.ui.util.rememberContentReady

/**
 * Entry composable of the module-repository list screen (Material).
 *
 * Layout order lives here; the detail tab bodies live in ModuleRepoMaterialPages.kt and
 * ModuleRepoMaterialReleases.kt so no single file has to carry the whole screen.
 */

@SuppressLint("LocalContextGetResourceValueCall")
@Composable
fun ModuleRepoScreenMaterial(
    state: ModuleRepoUiState,
    actions: ModuleRepoActions,
) {
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    val searchListState = rememberLazyListState()
    val refreshTick = remember { mutableIntStateOf(0) }
    val pullToRefreshState = rememberPullToRefreshState()
    val query = rememberRepoSearchQuery(state.searchStatus.searchText, actions.onSearchTextChange)
    val searchResults = remember(state.modules, query.value) {
        state.modules.filteredByQuery(query.value)
    }
    val onSearchTextChange: (String) -> Unit = { text ->
        query.value = text
        actions.onSearchTextChange(text)
    }
    val onClearSearch: () -> Unit = {
        query.value = ""
        actions.onClearSearch()
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val snackbarHostState = remember { SnackbarHostState() }

    ExpressiveScaffold(
        topBar = {
            ModuleRepoAppBarMaterial(
                state = state,
                actions = actions,
                haptic = haptic,
                scrollBehavior = scrollBehavior,
                snackbarHostState = snackbarHostState,
                searchListState = searchListState,
                searchText = query.value,
                searchResults = searchResults,
                onSearchTextChange = onSearchTextChange,
                onClearSearch = onClearSearch,
            )
        },
        contentWindowInsets = WindowInsets.systemBars.add(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal)
    ) { innerPadding ->
        ModuleRepoContentMaterial(
            state = state,
            actions = actions,
            innerPadding = innerPadding,
            haptic = haptic,
            listState = listState,
            refreshTick = refreshTick,
            pullToRefreshState = pullToRefreshState,
            scrollBehavior = scrollBehavior,
        )
    }
}

@Composable
private fun ModuleRepoAppBarMaterial(
    state: ModuleRepoUiState,
    actions: ModuleRepoActions,
    haptic: HapticFeedback,
    scrollBehavior: TopAppBarScrollBehavior,
    snackbarHostState: SnackbarHostState,
    searchListState: LazyListState,
    searchText: String,
    searchResults: List<RepoModule>,
    onSearchTextChange: (String) -> Unit,
    onClearSearch: () -> Unit,
) {
    SearchAppBar(
        snackbarHostState = snackbarHostState,
        title = { Text(text = customText(CustomTextKey.PAGE_MODULE_REPO)) },
        searchText = searchText,
        onSearchTextChange = onSearchTextChange,
        onClearClick = onClearSearch,
        scrollBehavior = scrollBehavior,
        navigationIcon = {
            TopBarBackButton(onClick = actions.onBack)
        },
        actions = {
            ModuleRepoSortMenuMaterial(state, actions, haptic)
        },
        defaultContent = { _, closeSearch ->
            RepoSearchBodyMaterial(
                searchResults = searchResults,
                installedVersions = state.installedVersions,
                listState = searchListState,
                searchText = searchText,
                onClearSearch = onClearSearch,
                onOpenDetail = { module ->
                    closeSearch()
                    actions.onOpenRepoDetail(module)
                },
            )
        },
        searchContent = { _, closeSearch ->
            RepoSearchBodyMaterial(
                searchResults = searchResults,
                installedVersions = state.installedVersions,
                listState = searchListState,
                searchText = searchText,
                onClearSearch = onClearSearch,
                onOpenDetail = { module ->
                    closeSearch()
                    actions.onOpenRepoDetail(module)
                },
            )
        },
    )
}

/**
 * Body shared by the empty-query and the filtering state: an empty query already means "no
 * filter", so [searchResults] is the full sorted list and the same body serves as the browse view.
 */
@Composable
private fun RepoSearchBodyMaterial(
    searchResults: List<RepoModule>,
    installedVersions: Map<String, Long>,
    listState: LazyListState,
    searchText: String,
    onClearSearch: () -> Unit,
    onOpenDetail: (RepoModule) -> Unit,
) {
    val latestSearchResults = rememberUpdatedState(searchResults)
    ScrollToTopOnChange(listState, searchText) { latestSearchResults.value }
    if (searchResults.isEmpty()) {
        RepoSearchEmptyMaterial(onClear = onClearSearch)
    } else {
        RepoModuleList(
            modules = searchResults,
            installedVersions = installedVersions,
            listState = listState,
            modifier = Modifier.fillMaxSize(),
            onModuleClick = onOpenDetail,
        )
    }
}

@Composable
private fun RepoSearchEmptyMaterial(onClear: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.module_repos_search_empty),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Button(onClick = onClear) {
            Text(stringResource(R.string.module_repos_search_clear))
        }
    }
}

@Composable
private fun ModuleRepoSortMenuMaterial(
    state: ModuleRepoUiState,
    actions: ModuleRepoActions,
    haptic: HapticFeedback,
) {
    var showSortMenu by remember { mutableStateOf(false) }

    IconButton(
        onClick = { showSortMenu = true }
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.Sort,
            contentDescription = stringResource(R.string.menu_sort)
        )

        DropdownMenuPopup(expanded = showSortMenu, onDismissRequest = {
            showSortMenu = false
        }) {
            val sortOptions = listOf(
                RepoSort.UPDATED to R.string.module_repos_sort_updated,
                RepoSort.NAME to R.string.module_repos_sort_name,
                RepoSort.STARS to R.string.module_repos_sort_stars,
            )
            DropdownMenuGroup(shapes = MenuDefaults.groupShapes()) {
                sortOptions.forEachIndexed { index, (order, resId) ->
                    SelectableDropdownMenuItem(
                        text = { Text(stringResource(resId)) },
                        selected = state.sortOrder == order,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                            actions.onSetSortOrder(order)
                            showSortMenu = false
                        },
                        shapes = MenuDefaults.itemShape(
                            index = index,
                            count = sortOptions.size
                        ),
                        selectedLeadingIcon = {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(MenuDefaults.LeadingIconSize),
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ModuleRepoContentMaterial(
    state: ModuleRepoUiState,
    actions: ModuleRepoActions,
    innerPadding: PaddingValues,
    haptic: HapticFeedback,
    listState: LazyListState,
    refreshTick: MutableIntState,
    pullToRefreshState: PullToRefreshState,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    val isLoading = state.modules.isEmpty()
    val hadDataOnEntry = remember { state.modules.isNotEmpty() }
    val contentReady = hadDataOnEntry || rememberContentReady()

    if (!contentReady || isLoading) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.Center
        ) {
            val emptyMessage = state.emptyStateMessage
            if (emptyMessage != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(text = stringResource(emptyMessage), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = actions.onRefresh,
                    ) {
                        Text(stringResource(R.string.network_retry))
                    }
                }
            } else {
                LoadingIndicator()
            }
        }
    }
    if (!isLoading && contentReady) {
        val latestModules = rememberUpdatedState(state.modules)
        val latestRefreshing = rememberUpdatedState(state.isRefreshing)
        ScrollToTopOnChange(
            listState,
            state.sortOrder,
            refreshTick.intValue,
            isBusy = { latestRefreshing.value },
        ) { latestModules.value }
        PullToRefreshBox(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            isRefreshing = state.isRefreshing,
            onRefresh = {
                haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                actions.onRefresh()
                refreshTick.intValue++
            },
            state = pullToRefreshState,
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    modifier = Modifier.align(Alignment.TopCenter),
                    isRefreshing = state.isRefreshing,
                    state = pullToRefreshState,
                )
            },
        ) {
            RepoModuleList(
                modules = state.modules,
                installedVersions = state.installedVersions,
                stale = state.stale,
                listState = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                onModuleClick = actions.onOpenRepoDetail
            )
        }
    }
}

@Composable
private fun RepoModuleList(
    modules: List<RepoModule>,
    installedVersions: Map<String, Long>,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    stale: Boolean = false,
    bottomPadding: Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
    onModuleClick: (RepoModule) -> Unit,
) {
    LazyColumn(
        modifier = modifier,
        state = listState,
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            bottom = 16.dp + bottomPadding
        ),
    ) {
        if (stale) {
            item(key = "__notice_stale", contentType = "notice") {
                Text(
                    text = stringResource(R.string.module_repo_using_cache),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
        items(modules, key = { it.moduleId }, contentType = { "module" }) { module ->
            RepoModuleCard(
                module = module,
                installedVersions = installedVersions,
                onModuleClick = onModuleClick,
            )
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun RepoModuleCard(
    module: RepoModule,
    installedVersions: Map<String, Long>,
    onModuleClick: (RepoModule) -> Unit,
) {
    val installState = repoInstallState(installedVersions[module.moduleId], module.latestVersionCode)
    val maxLinesLimit = LocalModuleDescriptionMaxLines.current
    var summaryExpanded by rememberSaveable(module.moduleId) { mutableStateOf(false) }
    var summaryCanExpand by rememberSaveable(module.moduleId) { mutableStateOf(true) }

    TonalCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = { onModuleClick(module) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp, 16.dp, 16.dp, 12.dp)
        ) {
            if (module.moduleName.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RepoModuleIcon(module.iconUrl, Modifier.padding(end = 8.dp))
                    Text(
                        text = module.moduleName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Text(
                text = if (module.authors.isNotEmpty()) "${module.moduleId}, ${module.authors}" else module.moduleId,
                modifier = Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (module.summary.isNotEmpty()) {
                ExpandableDescriptionText(
                    text = module.summary,
                    expanded = summaryExpanded,
                    maxLinesLimit = maxLinesLimit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            if (summaryCanExpand) {
                                summaryExpanded = !summaryExpanded
                            } else {
                                onModuleClick(module)
                            }
                        },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    onCanExpandChange = { summaryCanExpand = it },
                )
            }

            RepoBadges(module.metamodule, module.isScript, installState)
            HorizontalDivider(thickness = Dp.Hairline)
            Spacer(modifier = Modifier.height(4.dp))

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = module.latestVersion,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                module.stars?.takeIf { it > 0 }?.let { stars ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = stringResource(R.string.module_repos_sort_stars),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = formatStarCount(stars),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (module.latestReleaseTime.isNotEmpty()) {
                    Text(
                        text = module.latestReleaseTime,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun RepoBadges(
    metamodule: Boolean,
    isScript: Boolean,
    installState: RepoInstallState,
) {
    Row(
        modifier = Modifier.padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (metamodule) {
            StatusTag(
                "META",
                modifier = Modifier.padding(bottom = 4.dp),
                contentColor = MaterialTheme.colorScheme.onPrimary,
                backgroundColor = MaterialTheme.colorScheme.primary
            )
        }
        if (isScript) {
            StatusTag(
                stringResource(R.string.module_repo_script_badge),
                modifier = Modifier.padding(bottom = 4.dp),
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                backgroundColor = MaterialTheme.colorScheme.tertiaryContainer
            )
        }
        when (installState) {
            RepoInstallState.UPDATABLE -> StatusTag(
                stringResource(R.string.module_repo_update_available),
                modifier = Modifier.padding(bottom = 4.dp),
                contentColor = MaterialTheme.colorScheme.onTertiary,
                backgroundColor = MaterialTheme.colorScheme.tertiary
            )

            RepoInstallState.INSTALLED -> StatusTag(
                stringResource(R.string.module_repo_installed),
                modifier = Modifier.padding(bottom = 4.dp),
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                backgroundColor = MaterialTheme.colorScheme.secondaryContainer
            )

            RepoInstallState.NONE -> {}
        }
    }
}
