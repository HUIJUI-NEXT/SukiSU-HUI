package com.sukisu.hui.ui.screen.themestore

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.IconButton as MaterialIconButton
import androidx.compose.material3.Text as MaterialText

/**
 * Card surfaces for the theme store: the scrim, badges and download button that sit on a
 * preview, the list-card footer, the grid tile preview and footer, and the heat/download stat
 * badges. [ThemeStoreSelection] and its transitions live here as well, because every one of
 * them is driven by a tap on a card or on the author label inside its footer.
 *
 * Every declaration is `internal`: the route entry point and the sibling theme-store screens
 * call into this file, and a `private` top-level declaration would only be visible here.
 */
/**
 * Item/author selection owned by the route, shared by the back handlers and the detail branch.
 */
internal class ThemeStoreSelection(
    private val itemKeyState: MutableState<String?>,
    private val authorState: MutableState<String?>,
    private val authorReturnItemKeyState: MutableState<String?>,
    private val detailReturnAuthorState: MutableState<String?>,
) {
    var itemKey: String? by itemKeyState
    var author: String? by authorState
    var authorReturnItemKey: String? by authorReturnItemKeyState
    var detailReturnAuthor: String? by detailReturnAuthorState
}

@Composable
internal fun rememberThemeStoreSelection(): ThemeStoreSelection {
    return ThemeStoreSelection(
        itemKeyState = rememberSaveable { mutableStateOf<String?>(null) },
        authorState = rememberSaveable { mutableStateOf<String?>(null) },
        authorReturnItemKeyState = rememberSaveable { mutableStateOf<String?>(null) },
        detailReturnAuthorState = rememberSaveable { mutableStateOf<String?>(null) },
    )
}

internal fun selectThemeFromCatalog(
    selection: ThemeStoreSelection,
    viewModel: ThemeStoreViewModel,
    item: ThemeStoreItem,
) {
    selection.author = null
    selection.detailReturnAuthor = null
    selection.authorReturnItemKey = null
    viewModel.recordView(item)
    selection.itemKey = item.key
}

internal fun selectThemeFromAuthor(
    selection: ThemeStoreSelection,
    viewModel: ThemeStoreViewModel,
    author: String,
    item: ThemeStoreItem,
) {
    selection.detailReturnAuthor = author
    viewModel.recordView(item)
    selection.itemKey = item.key
}

internal fun openThemeAuthor(selection: ThemeStoreSelection, item: ThemeStoreItem) {
    val author = item.entry.author.trim()
    if (author.isEmpty()) return
    selection.authorReturnItemKey = selection.itemKey
    selection.detailReturnAuthor = null
    selection.author = author
    selection.itemKey = null
}

internal fun closeThemeAuthor(selection: ThemeStoreSelection) {
    val returnKey = selection.authorReturnItemKey
    selection.authorReturnItemKey = null
    selection.author = null
    if (returnKey != null) {
        selection.detailReturnAuthor = null
        selection.itemKey = returnKey
    }
}

internal fun closeThemeDetail(selection: ThemeStoreSelection) {
    val returnToAuthor = selection.detailReturnAuthor != null && selection.author != null
    selection.itemKey = null
    selection.detailReturnAuthor = null
    if (!returnToAuthor) selection.author = null
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun LazyGridScope.themeStoreCardItems(
    state: ThemeStoreUiState,
    catalog: ThemeStoreCatalog,
    pagedItems: List<ThemeStoreItem>,
    onSelect: (ThemeStoreItem) -> Unit,
    onAuthorClick: (ThemeStoreItem) -> Unit,
    onDownload: (ThemeStoreItem) -> Unit,
) {
    if (catalog.visibleItems.isEmpty()) return
    items(
        items = pagedItems,
        key = { it.key },
        span = { item ->
            if (state.gridLayout && catalog.landscapePreviewKeys[item.key] == true) {
                GridItemSpan(maxLineSpan)
            } else {
                GridItemSpan(1)
            }
        },
    ) { item ->
        val cardModifier = Modifier.animateItem(
            fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
            placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
            fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        )
        if (state.gridLayout) {
            ThemeGridCardMaterial(
                item = item,
                state = state,
                onSelect = onSelect,
                onDownload = onDownload,
                modifier = cardModifier,
                onLandscapePreviewChange = { isLandscape ->
                    if (catalog.landscapePreviewKeys[item.key] != isLandscape) {
                        catalog.landscapePreviewKeys[item.key] = isLandscape
                    }
                },
            )
        } else {
            ThemeCardMaterial(
                item = item,
                state = state,
                onSelect = onSelect,
                onAuthorClick = onAuthorClick,
                onDownload = onDownload,
                modifier = cardModifier,
            )
        }
    }
}

internal fun LazyGridScope.themeStoreFooterItems(loadedCount: Int, totalCount: Int) {
    if (loadedCount < totalCount) {
        item(key = "load-more", span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularWavyProgressIndicator(
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.size(10.dp))
                MaterialText(
                    stringResource(R.string.theme_store_loading_more),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    item(key = "bottom-inset", span = { GridItemSpan(maxLineSpan) }) {
        Spacer(
            Modifier.height(
                WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 88.dp,
            ),
        )
    }
}

@Composable
internal fun ThemeStoreCardScrim(
    topStop: Float,
    midStop: Float,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    topStop to Color.Transparent,
                    midStop to Color.Black.copy(alpha = 0.34f),
                    1f to Color.Black.copy(alpha = 0.82f),
                ),
            ),
    )
}

@Composable
internal fun ThemeStoreCardBadges(
    item: ThemeStoreItem,
    edgePadding: Dp,
    compactAdaptive: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!item.isR18Theme() && !item.isAdaptiveTheme()) return
    Column(
        modifier = modifier.padding(edgePadding),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
    ) {
        if (item.isR18Theme()) {
            ThemeR18Badge()
        }
        if (item.isAdaptiveTheme()) {
            AdaptiveThemeBadge(compact = compactAdaptive)
        }
    }
}

@Composable
internal fun ThemeStoreCardDownloadButton(
    downloading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.White.copy(alpha = 0.22f),
            contentColor = Color.White,
            disabledContainerColor = Color.White.copy(alpha = 0.12f),
            disabledContentColor = Color.White.copy(alpha = 0.5f),
        ),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.32f)),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
        modifier = Modifier.height(40.dp),
    ) {
        if (downloading) {
            CircularWavyProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = Color.White,
                trackColor = Color.Transparent,
                stroke = Stroke(width = 2f),
            )
            Spacer(Modifier.size(6.dp))
            MaterialText(stringResource(R.string.theme_store_downloading_short))
        } else {
            MaterialIcon(
                imageVector = Icons.Rounded.FileDownload,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.size(6.dp))
            MaterialText(stringResource(R.string.theme_store_download))
        }
    }
}

@Composable
internal fun ThemeCardFooterMaterial(
    item: ThemeStoreItem,
    primaryLabel: String,
    date: String,
    authorClick: ((ThemeStoreItem) -> Unit)?,
    downloading: Boolean,
    downloadEnabled: Boolean,
    textShadow: Shadow,
    onDownload: (ThemeStoreItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 10.dp, end = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
    ) {
        MaterialText(
            text = item.entry.name,
            style = MaterialTheme.typography.titleMedium.copy(shadow = textShadow),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (primaryLabel.isNotBlank() || date.isNotBlank()) {
            Row(
                modifier = Modifier.widthIn(max = 140.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (primaryLabel.isNotBlank()) {
                    MaterialText(
                        text = primaryLabel,
                        style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                        color = Color.White.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textDecoration = if (authorClick != null) {
                            TextDecoration.Underline
                        } else {
                            TextDecoration.None
                        },
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .then(
                                if (authorClick != null) {
                                    Modifier
                                        .minimumInteractiveComponentSize()
                                        .clickable { authorClick(item) }
                                } else {
                                    Modifier
                                },
                            ),
                    )
                }
                if (date.isNotBlank()) {
                    MaterialText(
                        text = if (primaryLabel.isNotBlank()) " · $date" else date,
                        style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                        color = Color.White.copy(alpha = 0.9f),
                        maxLines = 1,
                    )
                }
            }
        }
        ThemeStoreCardDownloadButton(
            downloading = downloading,
            enabled = downloadEnabled,
            onClick = { onDownload(item) },
        )
    }
}

@Composable
internal fun ThemeGridCardPreviewMaterial(
    painter: Painter?,
    name: String,
    showBackdrop: Boolean,
) {
    if (painter == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            MaterialIcon(
                imageVector = Icons.Rounded.Palette,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(32.dp),
            )
        }
        return
    }
    // Square or landscape previews cannot fill a portrait tile on their own, so the
    // same image is repeated as a dimmed, blurred backdrop underneath the full image.
    if (showBackdrop) {
        Image(
            painter = painter,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .blur(18.dp),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.38f)),
        )
    }
    Image(
        painter = painter,
        contentDescription = name,
        contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
internal fun ThemeGridCardFooterMaterial(
    item: ThemeStoreItem,
    meta: String,
    downloading: Boolean,
    downloadEnabled: Boolean,
    textShadow: Shadow,
    onDownload: (ThemeStoreItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 10.dp, top = 8.dp, end = 8.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
    ) {
        MaterialText(
            text = item.entry.name,
            style = MaterialTheme.typography.titleSmall.copy(shadow = textShadow),
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        ) {
            MaterialText(
                text = meta,
                style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                color = Color.White.copy(alpha = 0.9f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            MaterialIconButton(
                onClick = { onDownload(item) },
                enabled = downloadEnabled,
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = Color.White.copy(alpha = 0.22f),
                    contentColor = Color.White,
                    disabledContainerColor = Color.White.copy(alpha = 0.12f),
                    disabledContentColor = Color.White.copy(alpha = 0.5f),
                ),
            ) {
                if (downloading) {
                    CircularWavyProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = Color.White,
                        trackColor = Color.Transparent,
                        stroke = Stroke(width = 2f),
                    )
                } else {
                    MaterialIcon(
                        imageVector = Icons.Rounded.FileDownload,
                        contentDescription = stringResource(R.string.theme_store_download),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/**
 * Landscape previews span both columns, so they keep their own wide ratio instead of being
 * squeezed into a portrait tile; everything else is clamped to a comfortable tile shape.
 */
internal fun themeGridPreviewAspectRatio(raw: Float?): Float = when {
    raw == null -> 1.5f
    raw < 1f -> raw.coerceIn(0.5f, 0.95f)
    else -> raw.coerceIn(1.15f, 2.1f)
}

@Composable
internal fun ThemeStoreStatBadge(
    icon: ImageVector,
    value: Long,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .background(
                color = Color.Black.copy(alpha = 0.46f),
                shape = MaterialTheme.shapes.small,
            )
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        MaterialIcon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White.copy(alpha = 0.86f),
            modifier = Modifier.size(13.dp),
        )
        MaterialText(
            text = formatStoreCount(value),
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
        )
    }
}

/**
 * Heat + download pair used by the list card: a single row under the top-start corner.
 */
@Composable
internal fun ThemeStoreStatRow(heat: Long, downloads: Long, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ThemeStoreStatBadge(
            icon = Icons.Rounded.FlashOn,
            value = heat,
            contentDescription = stringResource(R.string.theme_store_heat),
        )
        ThemeStoreStatBadge(
            icon = Icons.Rounded.FileDownload,
            value = downloads,
            contentDescription = stringResource(R.string.theme_store_downloads),
        )
    }
}

/**
 * Heat + download pair used by the grid tile: stacked so the two columns stay narrow.
 */
@Composable
internal fun ThemeStoreStatColumn(heat: Long, downloads: Long, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
    ) {
        ThemeStoreStatBadge(
            icon = Icons.Rounded.FlashOn,
            value = heat,
            contentDescription = stringResource(R.string.theme_store_heat),
        )
        ThemeStoreStatBadge(
            icon = Icons.Rounded.FileDownload,
            value = downloads,
            contentDescription = stringResource(R.string.theme_store_downloads),
        )
    }
}
