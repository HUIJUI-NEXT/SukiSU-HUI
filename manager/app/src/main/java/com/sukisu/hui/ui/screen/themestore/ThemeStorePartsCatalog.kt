package com.sukisu.hui.ui.screen.themestore

import com.sukisu.hui.design.tokens.HuiSpacing
import android.annotation.SuppressLint
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.material.TopBarBackButton
import com.sukisu.hui.ui.component.material.expressiveTopAppBarColors
import com.sukisu.hui.ui.navigation3.Route
import com.sukisu.hui.ui.util.CustomTextKey
import com.sukisu.hui.ui.util.ThemePackageStorage
import com.sukisu.hui.ui.util.customText
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.IconButton as MaterialIconButton
import androidx.compose.material3.Text as MaterialText

/**
 * Catalogue state, filters, sorting and the store grid for [ThemeStoreScreen].
 *
 * [ThemeStoreCatalog] owns the query/sort/tag state and everything derived from the loaded
 * items; the composables below lay that catalogue out: the top bar, the overflow menu, the
 * pull-to-refresh content switch, the lazy grid and its search/filter header slot. The store
 * screen effects that keep the catalogue loaded sit here too, next to the scaffold they
 * refresh.
 *
 * Every declaration is `internal`: the route entry point and the sibling theme-store screens
 * call into this file, and a `private` top-level declaration would only be visible here.
 */
/**
 * Search/sort/tag filters plus everything derived from the catalogue: the visible page, the
 * author page items and the hoisted landscape-preview map.
 */
internal class ThemeStoreCatalog(
    private val queryState: MutableState<String>,
    private val sortModeState: MutableState<ThemeStoreSort>,
    private val selectedTagsState: MutableState<Set<String>>,
    val tags: List<String>,
    val items: List<ThemeStoreItem>,
    val visibleItems: List<ThemeStoreItem>,
    val authorItems: List<ThemeStoreItem>,
    val landscapePreviewKeys: MutableMap<String, Boolean>,
    val gridState: LazyGridState,
    val onToggleLayout: () -> Unit,
) {
    var query: String by queryState
    var sortMode: ThemeStoreSort by sortModeState
    var selectedTags: Set<String> by selectedTagsState

    fun toggleTag(tag: String) {
        selectedTags = if (tag in selectedTags) selectedTags - tag else selectedTags + tag
    }

    fun clearTags() {
        selectedTags = emptySet()
    }
}

@Composable
internal fun rememberThemeStoreCatalog(
    state: ThemeStoreUiState,
    author: String?,
    onToggleLayout: () -> Unit,
): ThemeStoreCatalog {
    val queryState = rememberSaveable { mutableStateOf("") }
    val sortModeState = rememberSaveable { mutableStateOf(ThemeStoreSort.DEFAULT) }
    val selectedTagsState = rememberSaveable(
        stateSaver = listSaver(
            save = { it.toList() },
            restore = { it.toSet() },
        ),
    ) { mutableStateOf(emptySet<String>()) }
    var searchQuery by queryState
    var sortMode by sortModeState
    var selectedTags by selectedTagsState
    // Adult themes are hidden from search, tags and author pages until the user opts in.
    val catalogItems = remember(state.items, state.showR18) {
        if (state.showR18) state.items else state.items.filterNot { it.isR18Theme() }
    }
    val allTags = remember(catalogItems) { catalogItems.popularThemeTags(Int.MAX_VALUE) }
    // Hoisted above the store/author switch so orientation survives detail navigation instead
    // of re-measuring every preview when the grid comes back.
    val landscapePreviewKeys = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(allTags) {
        // Keep restored filters until the first catalog load actually provides a tag set.
        if (allTags.isEmpty()) return@LaunchedEffect
        if (selectedTags.isNotEmpty()) {
            val canonical = allTags.associateBy { canonicalThemeTag(it) }
            val pruned = selectedTags
                .mapNotNull { canonical[canonicalThemeTag(it)] }
                .toSet()
            if (pruned != selectedTags) selectedTags = pruned
        }
    }
    val adaptiveSearchLabel = stringResource(R.string.theme_adaptive_tag)
    val visibleItems = remember(
        catalogItems,
        searchQuery,
        sortMode,
        selectedTags,
        adaptiveSearchLabel,
        state.followedAuthorKeys,
    ) {
        catalogItems
            .filter { it.matchesSearch(searchQuery, adaptiveSearchLabel) }
            .filterByThemeTags(selectedTags)
            .sortedFor(sortMode)
            .followedFirst(state.followedAuthorKeys)
    }
    val authorItems = remember(catalogItems, author) {
        author?.let { current ->
            catalogItems
                .forThemeAuthor(current)
                .sortedWith(compareByDescending { it.entry.updatedAt })
        }.orEmpty()
    }
    return ThemeStoreCatalog(
        queryState = queryState,
        sortModeState = sortModeState,
        selectedTagsState = selectedTagsState,
        tags = allTags,
        items = catalogItems,
        visibleItems = visibleItems,
        authorItems = authorItems,
        landscapePreviewKeys = landscapePreviewKeys,
        gridState = rememberLazyGridState(),
        onToggleLayout = onToggleLayout,
    )
}

@Composable
internal fun rememberThemeStorePagedItems(
    listState: LazyGridState,
    visibleItems: List<ThemeStoreItem>,
): List<ThemeStoreItem> {
    // Render the catalogue in pages so a fast scroll does not fan out hundreds of
    // preview-image requests at once. Coil still loads only composed cards, but
    // bounding the list keeps its prefetch window small.
    var loadedThemeCount by remember(visibleItems) {
        mutableStateOf(STORE_PAGE_SIZE)
    }
    val pagedItems = remember(visibleItems, loadedThemeCount) {
        visibleItems.take(loadedThemeCount)
    }
    // Infinite scroll: reaching the last few cards appends the next page, so the
    // grid keeps loading while the user drags instead of asking for a button tap.
    // snapshotFlow emits once per real layout change, which avoids appending
    // several pages from a single bottom-edge trigger.
    LaunchedEffect(listState, visibleItems) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 6
        }.collect { nearEnd ->
            if (nearEnd && loadedThemeCount < visibleItems.size) {
                loadedThemeCount =
                    (loadedThemeCount + STORE_PAGE_SIZE).coerceAtMost(visibleItems.size)
            }
        }
    }
    return pagedItems
}

@Composable
internal fun rememberThemeStoreFabExpanded(listState: LazyGridState): Boolean {
    val fabThreshold = with(LocalDensity.current) { 100.dp.toPx() }
    val fabExpanded = remember {
        var lastIndex = 0
        var lastOffset = 0
        var scrollDelta = 0f
        var expanded = true
        derivedStateOf {
            val currentIndex = listState.firstVisibleItemIndex
            val currentOffset = listState.firstVisibleItemScrollOffset
            val delta = if (currentIndex == lastIndex) {
                (currentOffset - lastOffset).toFloat()
            } else if (currentIndex > lastIndex) {
                100f
            } else {
                -100f
            }
            scrollDelta = (scrollDelta + delta).coerceIn(-fabThreshold, fabThreshold)
            lastIndex = currentIndex
            lastOffset = currentOffset
            if (currentIndex == 0) {
                expanded = true
                scrollDelta = 0f
            } else if (expanded && scrollDelta >= fabThreshold) {
                expanded = false
                scrollDelta = 0f
            } else if (!expanded && scrollDelta <= -fabThreshold) {
                expanded = true
                scrollDelta = 0f
            }
            expanded
        }
    }
    return fabExpanded.value
}

@Composable
internal fun ThemeStoreTopBarMaterial(
    state: ThemeStoreUiState,
    scrollBehavior: TopAppBarScrollBehavior,
    onBack: () -> Unit,
    onOpenUpload: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenSubmissions: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenMessages: () -> Unit,
    onOpenPreferences: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    LargeFlexibleTopAppBar(
        navigationIcon = { TopBarBackButton(onClick = onBack) },
        title = { MaterialText(customText(CustomTextKey.PAGE_THEME_STORE)) },
        actions = {
            MaterialIconButton(
                onClick = onOpenUpload,
                enabled = !state.needsConfig && !state.maintenance &&
                    state.sources.isNotEmpty() && !state.submitting,
                colors = themeStoreTopBarIconColors(),
            ) {
                MaterialIcon(
                    imageVector = Icons.Rounded.FileUpload,
                    contentDescription = stringResource(R.string.theme_store_upload),
                )
            }
            Box {
                MaterialIconButton(
                    onClick = { menuExpanded = true },
                    colors = themeStoreTopBarIconColors(),
                ) {
                    MaterialIcon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.theme_store_more),
                    )
                }
                ThemeStoreOverflowMenu(
                    expanded = menuExpanded,
                    onDismiss = { menuExpanded = false },
                    state = state,
                    onOpenAccount = onOpenAccount,
                    onOpenSubmissions = onOpenSubmissions,
                    onOpenHistory = onOpenHistory,
                    onOpenMessages = onOpenMessages,
                    onOpenPreferences = onOpenPreferences,
                    onRefresh = onRefresh,
                    onOpenSettings = onOpenSettings,
                )
            }
        },
        colors = expressiveTopAppBarColors(),
        windowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
        ),
        scrollBehavior = scrollBehavior,
    )
}

@Composable
internal fun ThemeStoreOverflowMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    state: ThemeStoreUiState,
    onOpenAccount: () -> Unit,
    onOpenSubmissions: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenMessages: () -> Unit,
    onOpenPreferences: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 0.dp,
        shadowElevation = 3.dp,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        ),
    ) {
        ThemeStoreMenuItem(
            textRes = R.string.theme_store_account,
            icon = Icons.Rounded.AccountCircle,
            enabled = !state.maintenance,
        ) {
            onDismiss()
            onOpenAccount()
        }
        ThemeStoreMenuItem(
            textRes = R.string.theme_store_my_content_title,
            icon = Icons.Rounded.Palette,
            enabled = !state.maintenance,
        ) {
            onDismiss()
            onOpenSubmissions()
        }
        ThemeStoreMenuItem(
            textRes = R.string.theme_store_history_title,
            icon = Icons.Rounded.History,
            enabled = !state.maintenance,
        ) {
            onDismiss()
            onOpenHistory()
        }
        ThemeStoreMenuItem(
            textRes = R.string.theme_store_messages_title,
            icon = Icons.AutoMirrored.Rounded.Chat,
            enabled = !state.maintenance,
        ) {
            onDismiss()
            onOpenMessages()
        }
        ThemeStoreMenuItem(
            textRes = R.string.theme_store_preferences,
            icon = Icons.Rounded.Tune,
        ) {
            onDismiss()
            onOpenPreferences()
        }
        HorizontalDivider(
            modifier = Modifier.padding(vertical = 4.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        )
        ThemeStoreMenuItem(
            textRes = R.string.theme_store_refresh,
            icon = Icons.Rounded.Refresh,
            enabled = !state.needsConfig && !state.refreshing && !state.loading,
        ) {
            onDismiss()
            onRefresh()
        }
        ThemeStoreMenuItem(
            textRes = R.string.theme_store_sources,
            icon = Icons.Rounded.Settings,
        ) {
            onDismiss()
            onOpenSettings()
        }
    }
}

@Composable
internal fun ThemeStoreMenuItem(
    textRes: Int,
    icon: ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { MaterialText(stringResource(textRes)) },
        leadingIcon = {
            MaterialIcon(imageVector = icon, contentDescription = null)
        },
        enabled = enabled,
        onClick = onClick,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ThemeStoreContentMaterial(
    state: ThemeStoreUiState,
    paddingValues: PaddingValues,
    catalog: ThemeStoreCatalog,
    pagedItems: List<ThemeStoreItem>,
    onSelect: (ThemeStoreItem) -> Unit,
    onAuthorClick: (ThemeStoreItem) -> Unit,
    onDownload: (ThemeStoreItem) -> Unit,
    onRefresh: () -> Unit,
    onOpenUpload: () -> Unit,
    onOpenSettings: () -> Unit,
    onRequestConsent: () -> Unit,
    onOpenPreferences: () -> Unit,
) {
    val pullToRefreshState = rememberPullToRefreshState()
    val refreshing = state.refreshing || (state.loading && state.loaded)
    when {
        state.needsConsent -> ThemeStoreConsentRequiredMaterial(
            onRequestConsent = onRequestConsent,
            onOpenPreferences = onOpenPreferences,
            modifier = Modifier.padding(paddingValues),
        )

        state.needsConfig -> ThemeStoreConfigRequiredMaterial(
            onOpenSettings = onOpenSettings,
            modifier = Modifier.padding(paddingValues),
        )

        state.maintenance -> ThemeStoreMaintenanceMaterial(
            onRetry = onRefresh,
            onOpenSettings = onOpenSettings,
            modifier = Modifier.padding(paddingValues),
        )

        !state.loaded && !state.needsConfig && !state.error -> Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentAlignment = Alignment.Center,
        ) {
            ContainedLoadingIndicator()
        }

        state.items.isEmpty() && state.error -> ThemeStoreErrorMaterial(
            unauthorized = state.unauthorized,
            onRetry = onRefresh,
            onOpenSettings = onOpenSettings,
            modifier = Modifier.padding(paddingValues),
        )

        else -> PullToRefreshBox(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            isRefreshing = refreshing,
            onRefresh = onRefresh,
            state = pullToRefreshState,
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pullToRefreshState,
                    isRefreshing = refreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            },
        ) {
            ThemeStoreGridMaterial(
                state = state,
                catalog = catalog,
                pagedItems = pagedItems,
                onSelect = onSelect,
                onAuthorClick = onAuthorClick,
                onDownload = onDownload,
                onRefresh = onRefresh,
                onOpenUpload = onOpenUpload,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ThemeStoreGridMaterial(
    state: ThemeStoreUiState,
    catalog: ThemeStoreCatalog,
    pagedItems: List<ThemeStoreItem>,
    onSelect: (ThemeStoreItem) -> Unit,
    onAuthorClick: (ThemeStoreItem) -> Unit,
    onDownload: (ThemeStoreItem) -> Unit,
    onRefresh: () -> Unit,
    onOpenUpload: () -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(if (state.gridLayout) 2 else 1),
        modifier = Modifier.fillMaxSize(),
        state = catalog.gridState,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
    ) {
        themeStoreHeaderItems(
            state = state,
            catalog = catalog,
            onRefresh = onRefresh,
            onOpenUpload = onOpenUpload,
        )
        themeStoreCardItems(
            state = state,
            catalog = catalog,
            pagedItems = pagedItems,
            onSelect = onSelect,
            onAuthorClick = onAuthorClick,
            onDownload = onDownload,
        )
        themeStoreFooterItems(
            loadedCount = pagedItems.size,
            totalCount = catalog.visibleItems.size,
        )
    }
}

internal fun LazyGridScope.themeStoreHeaderItems(
    state: ThemeStoreUiState,
    catalog: ThemeStoreCatalog,
    onRefresh: () -> Unit,
    onOpenUpload: () -> Unit,
) {
    item(key = "search", span = { GridItemSpan(maxLineSpan) }) {
        ThemeStoreSearchMaterial(
            query = catalog.query,
            onQueryChange = { query -> catalog.query = query },
        )
    }
    item(key = "filters", span = { GridItemSpan(maxLineSpan) }) {
        ThemeStoreFilterRow(
            tags = catalog.tags,
            selectedTags = catalog.selectedTags,
            onToggleTag = { tag -> catalog.toggleTag(tag) },
            onClearTags = { catalog.clearTags() },
            sortMode = catalog.sortMode,
            onSortChange = { mode -> catalog.sortMode = mode },
            gridLayout = state.gridLayout,
            onToggleLayout = catalog.onToggleLayout,
        )
    }
    if (state.fromCache) {
        item(key = "offline", span = { GridItemSpan(maxLineSpan) }) {
            ThemeStoreInlineNotice(
                text = stringResource(R.string.theme_store_offline),
            )
        }
    }
    if (state.failedSources > 0 && state.items.isNotEmpty()) {
        item(key = "partial-failure", span = { GridItemSpan(maxLineSpan) }) {
            ThemeStoreInlineNotice(
                text = stringResource(R.string.theme_store_partial_failure),
                isError = true,
                icon = Icons.Rounded.Warning,
            )
        }
    }
    if (catalog.visibleItems.isEmpty()) {
        item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
            if (catalog.query.isBlank() && catalog.selectedTags.isEmpty()) {
                ThemeStoreEmptyMaterial(onRefresh = onRefresh, onUpload = onOpenUpload)
            } else {
                ThemeStoreSearchEmptyMaterial()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ThemeStoreCatalogSection(host: ThemeStoreRouteHost) {
    ThemeStoreMaterial(
        state = host.state,
        catalog = host.catalog,
        onBack = { host.navigator.pop() },
        onRefresh = { host.viewModel.load() },
        onOpenSettings = {
            host.navigator.navigateForResult(Route.ThemeStoreSources, THEME_SOURCES_RESULT_KEY)
        },
        onOpenAccount = { host.navigator.navigateTo(Route.ThemeAccount()) },
        onOpenSubmissions = { openThemeSubmissions(host.flags, host.viewModel) },
        onOpenMessages = { openThemeMessages(host.flags, host.viewModel) },
        onOpenHistory = { openThemeHistory(host.flags, host.viewModel) },
        onOpenUpload = { startThemeUploadFlow(host.flags, host.viewModel, host.navigator) },
        onInstallLocal = {
            host.installPackagePicker.launch(
                arrayOf(
                    ThemePackageStorage.THEME_MIME_TYPE,
                    "application/octet-stream",
                    "application/zip",
                    "application/x-zip-compressed",
                    "*/*",
                ),
            )
        },
        onSelect = { item -> selectThemeFromCatalog(host.selection, host.viewModel, item) },
        onAuthorClick = { item -> openThemeAuthor(host.selection, item) },
        onDownload = host.viewModel::download,
        onRequestConsent = { host.flags.showConsentDialog = true },
        onOpenPreferences = { host.flags.showPreferences = true },
    )
}

@SuppressLint("LocalContextGetResourceValueCall")
@Composable
internal fun ThemeStoreScreenEffects(host: ThemeStoreRouteHost) {
    LaunchedEffect(host.flags.showUpload, host.flags.selectedUploadBaseUrl) {
        val baseUrl = host.flags.selectedUploadBaseUrl
        if (host.flags.showUpload && baseUrl != null) host.viewModel.loadUploadOptions(baseUrl)
    }

    LaunchedEffect(host.flags.showUpload) {
        if (!host.flags.showUpload) host.viewModel.clearEditPrefill()
    }

    // The account page can log in, log out or switch the active author while the store entry
    // stays alive in the back stack, so re-read its sessions whenever the store is resumed.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        host.viewModel.refreshAccounts()
    }

    LaunchedEffect(host.flags.showSubmissions) {
        if (host.flags.showSubmissions) host.viewModel.loadUserContent()
    }

    LaunchedEffect(host.flags.showHistory) {
        if (host.flags.showHistory) host.viewModel.refreshHistory()
    }

    LaunchedEffect(host.state.uploadSubmitted) {
        if (host.state.uploadSubmitted) {
            val message = host.state.uploadedThemeId?.let {
                host.context.getString(R.string.theme_store_upload_submitted_id, it)
            } ?: if (host.state.uploadAutoApproved) {
                host.context.getString(R.string.theme_store_upload_auto_approved)
            } else {
                host.context.getString(R.string.theme_store_upload_success)
            }
            Toast.makeText(host.context, message, Toast.LENGTH_SHORT).show()
            host.viewModel.consumeUploadSubmitted()
        }
    }

    LaunchedEffect(Unit) {
        host.navigator.observeResult<Boolean>(THEME_SOURCES_RESULT_KEY).collect {
            host.viewModel.load()
        }
    }

    LaunchedEffect(host.state.followError) {
        host.state.followError?.let { message ->
            Toast.makeText(host.context, message, Toast.LENGTH_SHORT).show()
            host.viewModel.clearFollowError()
        }
    }

    LaunchedEffect(host.state.downloaded) {
        host.state.downloaded?.let { downloaded ->
            // Consume first: the trial now runs in the settings view model, so a rotation
            // must not replay this effect with an already-deleted package file.
            host.viewModel.consumeDownloaded()
            if (downloaded.trial) {
                host.settingsViewModel.startThemeTrial(host.context, downloaded.file)
            } else {
                host.settingsViewModel.importThemeFile(host.context, downloaded.file)
            }
        }
    }

    LaunchedEffect(host.state.downloadFailed) {
        if (host.state.downloadFailed) {
            Toast.makeText(host.context, R.string.theme_store_download_failed, Toast.LENGTH_SHORT).show()
            host.viewModel.clearDownloadError()
        }
    }
}
