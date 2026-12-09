package com.sukisu.hui.ui.screen.modulerepo
import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sukisu.hui.R
import com.sukisu.hui.data.model.RepoModuleDetail
import com.sukisu.hui.ui.component.markdown.GithubMarkdown
import com.sukisu.hui.ui.component.miuix.AppCard
import com.sukisu.hui.ui.screen.scriptrun.lastRunText
import com.sukisu.hui.ui.util.rememberContentReady
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Link
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.text.NumberFormat

/**
 * Readme and info tab bodies of the Miuix module-repository detail screen.
 *
 * Split out of ModuleRepoMiuix.kt so that file stays inside the line budget; the layout order
 * still lives in the entry file and in ModuleRepoMiuixReleases.kt. The declarations the releases
 * tab also renders are `internal` so the twin files can share them.
 */

@Composable
internal fun LazyItemScope.detailStatusMiuix(state: ModuleRepoDetailUiState, onRetry: () -> Unit): Boolean {
    when {
        state.notInIndex -> {
            Box(
                modifier = Modifier
                    .fillParentMaxSize()
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.module_repo_not_in_index),
                    color = colorScheme.onSurfaceVariantSummary,
                    textAlign = TextAlign.Center,
                )
            }
        }

        state.detail == null && state.loaded && state.loadFailed -> {
            Box(modifier = Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(R.string.module_repo_load_failed),
                        color = colorScheme.onSurfaceVariantSummary,
                        fontSize = 16.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    TextButton(
                        modifier = Modifier
                            .padding(horizontal = 24.dp)
                            .fillMaxWidth(),
                        text = stringResource(R.string.network_retry),
                        onClick = onRetry,
                    )
                }
            }
        }

        state.detail == null -> {
            Box(modifier = Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                InfiniteProgressIndicator()
            }
        }

        else -> return true
    }
    return false
}

@Composable
internal fun CachedDetailNoticeMiuix(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.module_repo_using_cache),
        fontSize = 12.sp,
        color = colorScheme.onSurfaceVariantSummary,
        modifier = modifier,
    )
}

@Composable
internal fun ReadmePage(
    state: ModuleRepoDetailUiState,
    onRetry: () -> Unit,
    innerPadding: PaddingValues, scrollBehavior: ScrollBehavior, backdrop: LayerBackdrop?
) {
    val layoutDirection = LocalLayoutDirection.current
    val isReady = rememberContentReady()
    val detail = state.detail
    Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
        LazyColumn(
            modifier = Modifier
                .fillMaxHeight()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding(),
                start = innerPadding.calculateStartPadding(layoutDirection),
                end = innerPadding.calculateEndPadding(layoutDirection),
                bottom = innerPadding.calculateBottomPadding(),
            ),
            overscrollEffect = null,
        ) {
            if (detail?.fromCache == true) {
                item(key = "__notice_cached", contentType = "notice") {
                    CachedDetailNoticeMiuix(
                        Modifier
                            .padding(horizontal = 24.dp)
                            .padding(top = 6.dp)
                    )
                }
            }
            item {
                if (!detailStatusMiuix(state, onRetry) || detail == null) return@item
                val readmeHtml = detail.readmeHtml
                if (readmeHtml != null) {
                    var loaded by remember(readmeHtml) { mutableStateOf(false) }
                    val alpha by animateFloatAsState(
                        targetValue = if (loaded) 1f else 0f,
                        animationSpec = tween(durationMillis = 300),
                        label = "MiuixReadmeAlpha",
                    )
                    val placeholderAlpha by animateFloatAsState(
                        targetValue = if (loaded) 0f else 1f,
                        animationSpec = tween(durationMillis = 150),
                        label = "MiuixReadmePlaceholderAlpha",
                    )
                    Box {
                        if (isReady) {
                            Box(modifier = Modifier.graphicsLayer { this.alpha = alpha }) {
                                GithubMarkdown(
                                    content = readmeHtml,
                                    onLoadingChange = { loaded = !it },
                                    restrictedBaseUrl = detail.readmeBaseUrl,
                                )
                            }
                        }
                        if (placeholderAlpha > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillParentMaxSize()
                                    .graphicsLayer { this.alpha = placeholderAlpha },
                                contentAlignment = Alignment.Center,
                            ) {
                                InfiniteProgressIndicator()
                            }
                        }
                    }
                    return@item
                }
                Box(
                    modifier = Modifier.fillParentMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    if (detail.readmeFailed) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = stringResource(R.string.module_repo_readme_failed),
                                color = colorScheme.onSurfaceVariantSummary,
                            )
                            Spacer(Modifier.height(12.dp))
                            TextButton(
                                text = stringResource(R.string.network_retry),
                                onClick = onRetry,
                            )
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.module_repo_no_readme),
                            color = colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
internal fun InfoRowMiuix(
    title: String,
    value: String?,
    url: String?,
    actionIconTint: Color,
    secondaryContainer: Color,
    uriHandler: UriHandler,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, fontSize = 14.sp, color = colorScheme.onSurface)
            if (!value.isNullOrEmpty()) {
                Text(
                    text = value,
                    fontSize = 12.sp,
                    color = colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
        if (!url.isNullOrEmpty()) {
            IconButton(
                backgroundColor = secondaryContainer,
                minHeight = 35.dp,
                minWidth = 35.dp,
                onClick = { uriHandler.openUri(url) },
            ) {
                Icon(
                    modifier = Modifier.size(20.dp),
                    imageVector = MiuixIcons.Link,
                    tint = actionIconTint,
                    contentDescription = null
                )
            }
        }
    }
}

@Composable
private fun InfoCardMiuix(title: String, rows: List<@Composable () -> Unit>) {
    if (rows.isEmpty()) return
    SmallTitle(text = title, modifier = Modifier.padding(top = 6.dp))
    AppCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 6.dp),
        insideMargin = PaddingValues(16.dp)
    ) {
        Column {
            rows.forEachIndexed { index, row ->
                row()
                if (index != rows.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        thickness = 0.5.dp,
                        color = colorScheme.outline.copy(alpha = 0.5f)
                    )
                }
            }
        }
    }
}

@Composable
internal fun InfoPage(
    state: ModuleRepoDetailUiState,
    innerPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop?,
    actionIconTint: Color,
    secondaryContainer: Color,
    uriHandler: UriHandler,
) {
    val layoutDirection = LocalLayoutDirection.current
    val detail = state.detail
    val authors = detail?.module?.authorList?.map { AuthorArg(it.name, it.link) } ?: state.module.authorsList
    Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
        LazyColumn(
            modifier = Modifier
                .fillMaxHeight()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding(),
                start = innerPadding.calculateStartPadding(layoutDirection),
                end = innerPadding.calculateEndPadding(layoutDirection),
                bottom = innerPadding.calculateBottomPadding(),
            ),
            overscrollEffect = null,
        ) {
            item {
                Column(modifier = Modifier.padding(horizontal = 18.dp)) {
                    if (state.notInIndex) {
                        Text(
                            text = stringResource(R.string.module_repo_not_in_index),
                            fontSize = 14.sp,
                            color = colorScheme.error,
                        )
                    }
                    if (state.isScript) {
                        Text(
                            text = lastRunText(LocalContext.current, state.lastRun),
                            fontSize = 14.sp,
                            color = colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    if (detail?.healthStale == true) {
                        Text(
                            text = stringResource(R.string.module_repo_health_stale),
                            fontSize = 14.sp,
                            color = colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    if (detail?.fromCache == true) {
                        Text(
                            text = stringResource(R.string.module_repo_using_cache),
                            fontSize = 14.sp,
                            color = colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
            if (authors.isNotEmpty()) {
                item {
                    InfoCardMiuix(
                        title = stringResource(R.string.module_author),
                        rows = authors.map { author ->
                            { InfoRowMiuix(author.name, null, author.link, actionIconTint, secondaryContainer, uriHandler) }
                        }
                    )
                }
            }
            if (detail != null) {
                item {
                    InfoCardMiuix(
                        title = stringResource(R.string.module_repos_source_code),
                        rows = listOf {
                            InfoRowMiuix(
                                detail.sourceFullName,
                                stringResource(R.string.module_repo_source_commit, detail.sourceCommit.take(12)),
                                detail.sourceUrl,
                                actionIconTint,
                                secondaryContainer,
                                uriHandler
                            )
                        }
                    )
                }
                item { InfoVersionCardMiuix(detail, actionIconTint, secondaryContainer, uriHandler) }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun InfoVersionCardMiuix(
    detail: RepoModuleDetail,
    actionIconTint: Color,
    secondaryContainer: Color,
    uriHandler: UriHandler,
) {
    val versionText = "${detail.module.latestVersion} (${detail.module.latestVersionCode})"
    InfoCardMiuix(
        title = stringResource(R.string.tab_info),
        rows = buildList<@Composable () -> Unit> {
            add {
                InfoRowMiuix(
                    stringResource(R.string.module_version), versionText, null,
                    actionIconTint, secondaryContainer, uriHandler
                )
            }
            detail.module.tags.takeIf { it.isNotEmpty() }?.let { tags ->
                add {
                    InfoRowMiuix(
                        stringResource(R.string.module_repo_tags), tags.joinToString(", "), null,
                        actionIconTint, secondaryContainer, uriHandler
                    )
                }
            }
            detail.module.stars?.let { stars ->
                add {
                    InfoRowMiuix(
                        stringResource(R.string.module_repo_stars),
                        listOfNotNull(
                            NumberFormat.getIntegerInstance().format(stars),
                            detail.module.starsRepository,
                        ).joinToString(" · "),
                        starsUrl(detail.module.starsRepository),
                        actionIconTint, secondaryContainer, uriHandler
                    )
                }
            }
            detail.license?.let { license ->
                add {
                    InfoRowMiuix(
                        stringResource(R.string.module_repo_license), license, null,
                        actionIconTint, secondaryContainer, uriHandler
                    )
                }
            }
            detail.homepage?.let { url ->
                add {
                    InfoRowMiuix(
                        stringResource(R.string.module_repo_homepage), url, url,
                        actionIconTint, secondaryContainer, uriHandler
                    )
                }
            }
            detail.support?.let { url ->
                add {
                    InfoRowMiuix(
                        stringResource(R.string.module_repo_support), url, url,
                        actionIconTint, secondaryContainer, uriHandler
                    )
                }
            }
            add {
                InfoRowMiuix(
                    stringResource(R.string.module_repo_integrity),
                    stringResource(R.string.module_repo_integrity_desc),
                    null, actionIconTint, secondaryContainer, uriHandler
                )
            }
        }
    )
}
