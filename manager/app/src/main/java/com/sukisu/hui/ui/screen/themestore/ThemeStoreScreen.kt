package com.sukisu.hui.ui.screen.themestore

import com.sukisu.hui.design.tokens.HuiSpacing
import android.annotation.SuppressLint
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil.compose.rememberAsyncImagePainter
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sukisu.hui.R
import com.sukisu.hui.data.repository.ThemeStoreRepository
import com.sukisu.hui.data.repository.ThemeStorePreviewLoader
import com.sukisu.hui.ui.component.material.ExpressiveScaffold
import com.sukisu.hui.ui.component.material.TopBarBackButton
import com.sukisu.hui.ui.component.material.expressiveTopAppBarColors
import com.sukisu.hui.ui.component.themeimport.ThemeImportDialog
import com.sukisu.hui.ui.navigation3.LocalNavigator
import com.sukisu.hui.ui.navigation3.Route
import com.sukisu.hui.ui.theme.LocalBackgroundImagePath
import com.sukisu.hui.ui.util.CustomTextKey
import com.sukisu.hui.ui.util.ThemePackageStorage
import com.sukisu.hui.ui.util.customText
import com.sukisu.hui.ui.viewmodel.SettingsViewModel
import java.util.Locale
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.IconButton as MaterialIconButton
import androidx.compose.material3.Text as MaterialText
import androidx.compose.material3.TextButton as MaterialTextButton

internal enum class ThemeStoreSort {
    DEFAULT,
    HOT,
    DOWNLOADS,
    NEWEST,
    NAME,
    SIZE,
}

internal fun List<ThemeStoreItem>.sortedFor(mode: ThemeStoreSort): List<ThemeStoreItem> = when (mode) {
    ThemeStoreSort.DEFAULT -> this
    ThemeStoreSort.HOT -> sortedWith(
        compareByDescending<ThemeStoreItem> { it.entry.heat }
            .thenByDescending { it.entry.downloads }
            .thenBy { it.entry.name.lowercase(Locale.ROOT) },
    )
    ThemeStoreSort.DOWNLOADS -> sortedWith(
        compareByDescending<ThemeStoreItem> { it.entry.downloads }
            .thenByDescending { it.entry.heat }
            .thenBy { it.entry.name.lowercase(Locale.ROOT) },
    )
    ThemeStoreSort.NEWEST -> sortedWith(
        compareByDescending<ThemeStoreItem> { it.entry.updatedAt }
            .thenBy { it.entry.name.lowercase(Locale.ROOT) },
    )
    ThemeStoreSort.NAME -> sortedWith(compareBy { it.entry.name.lowercase(Locale.ROOT) })
    ThemeStoreSort.SIZE -> sortedWith(compareByDescending { it.entry.size })
}


internal fun formatStoreCount(value: Long): String {
    val count = value.coerceAtLeast(0)
    return when {
        count >= 999_500 -> String.format(Locale.ROOT, "%.1fM", count / 1_000_000.0)
        count >= 10_000 -> String.format(Locale.ROOT, "%.0fk", count / 1_000.0)
        count >= 1_000 -> String.format(Locale.ROOT, "%.1fk", count / 1_000.0)
        else -> count.toString()
    }
}

@SuppressLint("LocalContextGetResourceValueCall")
@Composable
fun ThemeStoreScreen(
    viewModel: ThemeStoreViewModel = viewModel(),
    startAdaptiveUpload: Boolean = false,
    startCurrentUpload: Boolean = false,
    initialThemeId: String? = null,
    initialSourceBaseUrl: String? = null,
) {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val settingsViewModel = viewModel<SettingsViewModel>()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val selection = rememberThemeStoreSelection()
    val flags = rememberThemeStoreFlags(
        startAdaptiveUpload = startAdaptiveUpload,
        startCurrentUpload = startCurrentUpload,
    )
    // Hoisted here: the store branch, the author page and the search field all read the same
    // filters, and the grid state has to outlive the branch switch.
    val catalog = rememberThemeStoreCatalog(
        state = state,
        author = selection.author,
        onToggleLayout = { viewModel.setGridLayout(!state.gridLayout) },
    )
    val upload = themeStoreUploadTarget(state = state, flags = flags)
    val installPackagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri?.let { settingsViewModel.importTheme(context, it) }
    }
    val host = ThemeStoreRouteHost(
        context = context,
        viewModel = viewModel,
        navigator = navigator,
        settingsViewModel = settingsViewModel,
        state = state,
        flags = flags,
        catalog = catalog,
        selection = selection,
        upload = upload,
        installPackagePicker = installPackagePicker,
    )

    ThemeStoreDeepLinkEffect(
        host = host,
        initialThemeId = initialThemeId,
        initialSourceBaseUrl = initialSourceBaseUrl,
    )
    ThemeStoreUploadEntryEffects(
        host = host,
        startAdaptiveUpload = startAdaptiveUpload,
        startCurrentUpload = startCurrentUpload,
    )
    ThemeStoreScreenEffects(host)
    ThemeStoreBackHandlers(host)
    ThemeStoreScreenContent(host = host, startAdaptiveUpload = startAdaptiveUpload)
}

@Composable
internal fun ThemeStoreSearchMaterial(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    val shape = MaterialTheme.shapes.extraLarge
    val hasBackground = LocalBackgroundImagePath.current.isNotEmpty()
    val searchContainer = themeStoreSearchColor()
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp),
        singleLine = true,
        shape = shape,
        textStyle = MaterialTheme.typography.bodyLarge,
        placeholder = {
            MaterialText(
                text = stringResource(R.string.theme_store_search),
                style = MaterialTheme.typography.bodyLarge,
            )
        },
        leadingIcon = {
            MaterialIcon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                MaterialIconButton(onClick = { onQueryChange("") }) {
                    MaterialIcon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.theme_store_clear_search),
                    )
                }
            }
        },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = searchContainer,
            unfocusedContainerColor = searchContainer,
            disabledContainerColor = if (hasBackground) searchContainer.copy(alpha = 0.38f) else searchContainer,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            cursorColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

/**
 * Compact single-row toolbar: tag and sort filters open anchored menus, while the view switch
 * stays directly reachable. This keeps the chip rows off the scrolling content.
 */
@Composable
internal fun ThemeStoreFilterRow(
    tags: List<String>,
    selectedTags: Set<String>,
    onToggleTag: (String) -> Unit,
    onClearTags: () -> Unit,
    sortMode: ThemeStoreSort,
    onSortChange: (ThemeStoreSort) -> Unit,
    gridLayout: Boolean,
    onToggleLayout: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        ) {
            if (tags.isNotEmpty() || selectedTags.isNotEmpty()) {
                ThemeTagMenuButton(
                    tags = tags,
                    selected = selectedTags,
                    onToggle = onToggleTag,
                    onClear = onClearTags,
                )
            }
            ThemeSortMenuButton(
                selected = sortMode,
                onSelect = onSortChange,
            )
        }
        FilledTonalIconButton(
            onClick = onToggleLayout,
            shapes = IconButtonDefaults.shapes(),
        ) {
            MaterialIcon(
                imageVector = if (gridLayout) Icons.Rounded.ViewCarousel else Icons.Rounded.Apps,
                contentDescription = stringResource(
                    if (gridLayout) {
                        R.string.theme_store_layout_switch_to_list
                    } else {
                        R.string.theme_store_layout_switch_to_grid
                    },
                ),
            )
        }
    }
}

@Composable
private fun ThemeTagMenuButton(
    tags: List<String>,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onClear: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val summary = when {
        selected.isEmpty() -> stringResource(R.string.theme_store_tags)
        selected.size == 1 -> themeTagLabel(selected.first())
        else -> themeTagLabel(selected.first()) + " +${selected.size - 1}"
    }
    Box {
        ThemeStoreMenuButton(
            text = summary,
            icon = Icons.Rounded.Tag,
            active = selected.isNotEmpty(),
            onClick = { expanded = true },
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            // Long catalogs would otherwise push the popup to the window edge and cover the
            // top bar; cap the menu height and let it scroll internally.
            modifier = Modifier.heightIn(max = 320.dp),
            shape = MaterialTheme.shapes.large,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 0.dp,
            shadowElevation = 3.dp,
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            ),
        ) {
            DropdownMenuItem(
                text = { MaterialText(stringResource(R.string.theme_store_tag_all)) },
                leadingIcon = if (selected.isEmpty()) {
                    { MaterialIcon(Icons.Rounded.Check, contentDescription = null) }
                } else {
                    null
                },
                onClick = {
                    onClear()
                    expanded = false
                },
            )
            tags.forEach { tag ->
                val isSelected = tag in selected
                DropdownMenuItem(
                    text = { MaterialText(themeTagLabel(tag)) },
                    leadingIcon = if (isSelected) {
                        { MaterialIcon(Icons.Rounded.Check, contentDescription = null) }
                    } else {
                        null
                    },
                    // Multi-select filters stay open until the user taps outside the menu.
                    onClick = { onToggle(tag) },
                )
            }
        }
    }
}

@Composable
private fun ThemeSortMenuButton(
    selected: ThemeStoreSort,
    onSelect: (ThemeStoreSort) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val options = listOf(
        ThemeStoreSort.DEFAULT to R.string.theme_store_sort_default,
        ThemeStoreSort.HOT to R.string.theme_store_sort_hot,
        ThemeStoreSort.DOWNLOADS to R.string.theme_store_sort_downloads,
        ThemeStoreSort.NEWEST to R.string.theme_store_sort_newest,
        ThemeStoreSort.NAME to R.string.theme_store_sort_name,
        ThemeStoreSort.SIZE to R.string.theme_store_sort_size,
    )
    val currentLabel = stringResource(
        options.firstOrNull { it.first == selected }?.second
            ?: R.string.theme_store_sort_default,
    )
    Box {
        ThemeStoreMenuButton(
            text = currentLabel,
            icon = Icons.AutoMirrored.Rounded.Sort,
            active = selected != ThemeStoreSort.DEFAULT,
            onClick = { expanded = true },
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 320.dp),
            shape = MaterialTheme.shapes.large,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 0.dp,
            shadowElevation = 3.dp,
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            ),
        ) {
            options.forEach { (mode, label) ->
                DropdownMenuItem(
                    text = { MaterialText(stringResource(label)) },
                    leadingIcon = if (selected == mode) {
                        { MaterialIcon(Icons.Rounded.Check, contentDescription = null) }
                    } else {
                        null
                    },
                    onClick = {
                        onSelect(mode)
                        expanded = false
                    },
                )
            }
        }
    }
}

/**
 * MD3E filled tonal menu trigger; the container switches to the selected colors while a filter
 * is active so the collapsed state is still visible.
 */
@Composable
private fun ThemeStoreMenuButton(
    text: String,
    icon: ImageVector,
    active: Boolean,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = if (active) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            contentColor = if (active) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
    ) {
        MaterialIcon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.size(6.dp))
        MaterialText(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.size(2.dp))
        MaterialIcon(
            imageVector = Icons.Rounded.ExpandMore,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
internal fun ThemeStoreSearchEmptyMaterial() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.s),
    ) {
        MaterialText(
            text = stringResource(R.string.theme_store_search_empty),
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ThemeStoreMaterial(
    state: ThemeStoreUiState,
    catalog: ThemeStoreCatalog,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenSubmissions: () -> Unit,
    onOpenMessages: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenUpload: () -> Unit,
    onInstallLocal: () -> Unit,
    onSelect: (ThemeStoreItem) -> Unit,
    onAuthorClick: (ThemeStoreItem) -> Unit,
    onDownload: (ThemeStoreItem) -> Unit,
    onRequestConsent: () -> Unit,
    onOpenPreferences: () -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val pagedItems = rememberThemeStorePagedItems(catalog.gridState, catalog.visibleItems)
    val fabExpanded = rememberThemeStoreFabExpanded(catalog.gridState)

    ExpressiveScaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            ThemeStoreTopBarMaterial(
                state = state,
                scrollBehavior = scrollBehavior,
                onBack = onBack,
                onOpenUpload = onOpenUpload,
                onOpenAccount = onOpenAccount,
                onOpenSubmissions = onOpenSubmissions,
                onOpenHistory = onOpenHistory,
                onOpenMessages = onOpenMessages,
                onOpenPreferences = onOpenPreferences,
                onRefresh = onRefresh,
                onOpenSettings = onOpenSettings,
            )
        },
        floatingActionButton = {
            SmallExtendedFloatingActionButton(
                onClick = onInstallLocal,
                expanded = fabExpanded,
                icon = {
                    MaterialIcon(
                        imageVector = Icons.Rounded.InstallMobile,
                        contentDescription = null,
                    )
                },
                text = {
                    MaterialText(stringResource(R.string.theme_store_install_local))
                },
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
        ),
    ) { paddingValues ->
        ThemeStoreContentMaterial(
            state = state,
            paddingValues = paddingValues,
            catalog = catalog,
            pagedItems = pagedItems,
            onSelect = onSelect,
            onAuthorClick = onAuthorClick,
            onDownload = onDownload,
            onRefresh = onRefresh,
            onOpenUpload = onOpenUpload,
            onOpenSettings = onOpenSettings,
            onRequestConsent = onRequestConsent,
            onOpenPreferences = onOpenPreferences,
        )
    }
}

@Composable
internal fun ThemeCardMaterial(
    item: ThemeStoreItem,
    state: ThemeStoreUiState,
    onSelect: (ThemeStoreItem) -> Unit,
    onDownload: (ThemeStoreItem) -> Unit,
    modifier: Modifier = Modifier,
    onAuthorClick: ((ThemeStoreItem) -> Unit)? = null,
    sourceLabel: String? = null,
) {
    val entry = item.entry
    val downloading = state.downloadingKey == item.key
    val date = entry.updatedAt.substringBefore('T').replace('-', '/')
    val primaryLabel = sourceLabel ?: entry.author
    val authorClick = onAuthorClick?.takeIf {
        sourceLabel == null && entry.author.isNotBlank()
    }
    val textShadow = Shadow(
        color = Color.Black.copy(alpha = 0.6f),
        blurRadius = 10f,
    )

    Card(
        onClick = { onSelect(item) },
        modifier = modifier
            .fillMaxWidth()
            .height(200.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = themeStoreCardColor(),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        elevation = CardDefaults.cardElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            focusedElevation = 0.dp,
            hoveredElevation = 0.dp,
            draggedElevation = 0.dp,
            disabledElevation = 0.dp,
        ),
        border = BorderStroke(
            1.dp,
            themeStoreCardBorderColor(),
        ),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            ThemeBannerImage(
                entry = entry,
                baseUrl = item.source.baseUrl,
                token = item.source.token,
                modifier = Modifier.fillMaxSize(),
            )
            ThemeStoreCardScrim(
                topStop = 0.38f,
                midStop = 0.7f,
            )
            ThemeStoreCardBadges(
                item = item,
                edgePadding = 10.dp,
                compactAdaptive = false,
                modifier = Modifier.align(Alignment.TopEnd),
            )
            ThemeStoreStatRow(
                heat = entry.heat,
                downloads = entry.downloads,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            )
            ThemeCardFooterMaterial(
                item = item,
                primaryLabel = primaryLabel,
                date = date,
                authorClick = authorClick,
                downloading = downloading,
                downloadEnabled = state.downloadingKey == null,
                textShadow = textShadow,
                onDownload = onDownload,
                modifier = Modifier.align(Alignment.BottomStart),
            )
        }
    }
}

/**
 * Store tile that shows the complete preview image with [ContentScale.Fit], sized to the
 * preview's own aspect ratio so it fills the card instead of being cropped. Landscape previews
 * keep a wide ratio and are reported to the host, which lets them span both grid columns.
 */
@Composable
internal fun ThemeGridCardMaterial(
    item: ThemeStoreItem,
    state: ThemeStoreUiState,
    onSelect: (ThemeStoreItem) -> Unit,
    onDownload: (ThemeStoreItem) -> Unit,
    modifier: Modifier = Modifier,
    sourceLabel: String? = null,
    onLandscapePreviewChange: ((Boolean) -> Unit)? = null,
) {
    val entry = item.entry
    val context = LocalContext.current
    val previewImageLoader = remember(context) { ThemeStorePreviewLoader.get(context) }
    val downloading = state.downloadingKey == item.key
    val date = entry.updatedAt.substringBefore('T').replace('-', '/')
    val primaryLabel = sourceLabel ?: entry.author
    val meta = listOf(primaryLabel, date).filter { it.isNotBlank() }.joinToString(" · ")
    val textShadow = Shadow(
        color = Color.Black.copy(alpha = 0.6f),
        blurRadius = 10f,
    )
    val previewUrl = remember(entry.previewPath, entry.screenshotPaths, item.source.baseUrl) {
        val path = entry.previewPath.ifBlank { entry.screenshotPaths.firstOrNull().orEmpty() }
        ThemeStoreRepository.assetUrl(item.source.baseUrl, path)
    }
    val painter = previewUrl?.let { url ->
        rememberAsyncImagePainter(
            model = themeImageRequest(context, url, item.source.token),
            imageLoader = previewImageLoader,
            // Disambiguates the placeholder overload (Coil also exposes a
            // transform/onState overload with the same leading parameters).
            placeholder = null,
        )
    }
    val intrinsic = painter?.intrinsicSize
    val rawAspectRatio = if (intrinsic != null && intrinsic.width > 0f && intrinsic.height > 0f) {
        intrinsic.height / intrinsic.width
    } else {
        null
    }
    LaunchedEffect(rawAspectRatio) {
        if (rawAspectRatio != null) {
            onLandscapePreviewChange?.invoke(rawAspectRatio < 1f)
        }
    }
    val aspectRatio = themeGridPreviewAspectRatio(rawAspectRatio)
    // Only pay for the blurred backdrop when the fitted image cannot fill the tile itself.
    val showBackdrop = rawAspectRatio != null &&
        kotlin.math.abs(rawAspectRatio - aspectRatio) > 0.02f

    Card(
        onClick = { onSelect(item) },
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f / aspectRatio),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = themeStoreCardColor(),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        elevation = CardDefaults.cardElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            focusedElevation = 0.dp,
            hoveredElevation = 0.dp,
            draggedElevation = 0.dp,
            disabledElevation = 0.dp,
        ),
        border = BorderStroke(
            1.dp,
            themeStoreCardBorderColor(),
        ),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            ThemeGridCardPreviewMaterial(
                painter = painter,
                name = entry.name,
                showBackdrop = showBackdrop,
            )
            ThemeStoreCardScrim(
                topStop = 0.42f,
                midStop = 0.72f,
            )
            ThemeStoreCardBadges(
                item = item,
                edgePadding = 8.dp,
                compactAdaptive = true,
                modifier = Modifier.align(Alignment.TopEnd),
            )
            ThemeStoreStatColumn(
                heat = entry.heat,
                downloads = entry.downloads,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
            )
            ThemeGridCardFooterMaterial(
                item = item,
                meta = meta,
                downloading = downloading,
                downloadEnabled = state.downloadingKey == null,
                textShadow = textShadow,
                onDownload = onDownload,
                modifier = Modifier.align(Alignment.BottomStart),
            )
        }
    }
}

@Composable
internal fun ThemeStoreEmptyMaterial(onRefresh: () -> Unit, onUpload: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.s),
    ) {
        MaterialIcon(
            imageVector = Icons.Rounded.Palette,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(40.dp),
        )
        MaterialText(
            text = stringResource(R.string.theme_store_empty_title),
            style = MaterialTheme.typography.titleMedium,
        )
        MaterialText(
            text = stringResource(R.string.theme_store_empty_summary),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = onUpload,
            shapes = ButtonDefaults.shapes(),
        ) {
            MaterialText(stringResource(R.string.theme_store_upload))
        }
        MaterialTextButton(
            onClick = onRefresh,
            shapes = ButtonDefaults.shapes(),
        ) {
            MaterialText(stringResource(R.string.theme_store_refresh))
        }
    }
}

@Composable
internal fun ThemeStoreConfigRequiredMaterial(
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        MaterialIcon(
            imageVector = Icons.Rounded.Settings,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.height(8.dp))
        MaterialText(
            text = stringResource(R.string.theme_store_config_required),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(4.dp))
        MaterialText(
            text = stringResource(R.string.theme_store_config_required_summary),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        MaterialTextButton(
            onClick = onOpenSettings,
            shapes = ButtonDefaults.shapes(),
        ) {
            MaterialText(stringResource(R.string.theme_store_settings))
        }
    }
}

@Composable
internal fun ThemeStoreMaintenanceMaterial(
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        MaterialIcon(
            imageVector = Icons.Rounded.Warning,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.height(12.dp))
        MaterialText(
            text = stringResource(R.string.theme_store_maintenance_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(6.dp))
        MaterialText(
            text = stringResource(R.string.theme_store_maintenance_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onRetry,
            shapes = ButtonDefaults.shapes(),
        ) {
            MaterialText(stringResource(R.string.theme_store_retry))
        }
        MaterialTextButton(
            onClick = onOpenSettings,
            shapes = ButtonDefaults.shapes(),
        ) {
            MaterialText(stringResource(R.string.theme_store_settings))
        }
    }
}

@Composable
internal fun ThemeStoreErrorMaterial(
    unauthorized: Boolean,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        MaterialText(
            text = stringResource(
                if (unauthorized) R.string.theme_store_unauthorized
                else R.string.theme_store_load_failed,
            ),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(8.dp))
        MaterialTextButton(
            onClick = onOpenSettings,
            shapes = ButtonDefaults.shapes(),
        ) {
            MaterialText(stringResource(R.string.theme_store_settings))
        }
        MaterialTextButton(
            onClick = onRetry,
            shapes = ButtonDefaults.shapes(),
        ) {
            MaterialText(stringResource(R.string.theme_store_retry))
        }
    }
}
