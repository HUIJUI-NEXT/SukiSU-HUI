package com.sukisu.hui.ui.screen.modulerepo
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sukisu.hui.R
import com.sukisu.hui.data.model.RepoModuleDetail
import com.sukisu.hui.ui.component.markdown.GithubMarkdown
import com.sukisu.hui.ui.component.material.SegmentedColumn
import com.sukisu.hui.ui.component.material.SegmentedListItem
import com.sukisu.hui.ui.screen.scriptrun.lastRunText
import com.sukisu.hui.ui.util.rememberContentReady
import java.text.NumberFormat

/**
 * Readme and info tab bodies of the Material module-repository detail screen.
 *
 * Split out of ModuleRepoMaterial.kt so that file stays inside the line budget; the layout order
 * still lives in the entry file and in ModuleRepoMaterialReleases.kt. The declarations the
 * releases tab also renders are `internal` so the twin files can share them.
 */

@Composable
internal fun LazyItemScope.detailStatus(state: ModuleRepoDetailUiState, onRetry: () -> Unit): Boolean {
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        state.detail == null && state.loaded && state.loadFailed -> {
            Box(modifier = Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(R.string.module_repo_load_failed),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onRetry) { Text(stringResource(R.string.network_retry)) }
                }
            }
        }

        state.detail == null -> {
            Box(modifier = Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                LoadingIndicator()
            }
        }

        else -> return true
    }
    return false
}

@Composable
internal fun CachedDetailNotice(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.module_repo_using_cache),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
internal fun ReadmePage(
    state: ModuleRepoDetailUiState,
    onRetry: () -> Unit,
    innerPadding: PaddingValues,
    scrollBehavior: TopAppBarScrollBehavior
) {
    val layoutDirection = LocalLayoutDirection.current
    val isReady = rememberContentReady()
    val detail = state.detail

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentPadding = PaddingValues(
            top = innerPadding.calculateTopPadding(),
            start = innerPadding.calculateStartPadding(layoutDirection),
            end = innerPadding.calculateEndPadding(layoutDirection),
            bottom = innerPadding.calculateBottomPadding(),
        ),
    ) {
        if (detail?.fromCache == true) {
            item(key = "__notice_cached", contentType = "notice") {
                CachedDetailNotice(Modifier.padding(horizontal = 20.dp))
            }
        }
        item {
            if (!detailStatus(state, onRetry) || detail == null) return@item
            val readmeHtml = detail.readmeHtml
            if (readmeHtml != null) {
                var loaded by remember(readmeHtml) { mutableStateOf(false) }
                val alpha by animateFloatAsState(
                    targetValue = if (loaded) 1f else 0f,
                    animationSpec = tween(durationMillis = 300),
                    label = "ReadmeAlpha",
                )
                Box {
                    if (isReady) {
                        Box(modifier = Modifier.graphicsLayer { this.alpha = alpha }) {
                            GithubMarkdown(
                                content = readmeHtml,
                                onLoadingChange = { loaded = !it },
                                containerColor = MaterialTheme.colorScheme.surface,
                                restrictedBaseUrl = detail.readmeBaseUrl,
                            )
                        }
                    }
                    AnimatedVisibility(
                        visible = !loaded,
                        enter = EnterTransition.None,
                        exit = fadeOut(animationSpec = tween(durationMillis = 150)),
                    ) {
                        Box(
                            modifier = Modifier.fillParentMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            LoadingIndicator()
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
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onRetry) { Text(stringResource(R.string.network_retry)) }
                    }
                } else {
                    Text(
                        text = stringResource(R.string.module_repo_no_readme),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
internal fun InfoLinkItem(
    headline: String,
    supporting: String?,
    url: String?,
    uriHandler: UriHandler,
) {
    SegmentedListItem(
        headlineContent = {
            Text(
                text = headline,
                fontSize = MaterialTheme.typography.bodyMedium.fontSize,
                lineHeight = MaterialTheme.typography.bodyMedium.lineHeight,
                fontFamily = MaterialTheme.typography.bodyMedium.fontFamily
            )
        },
        supportingContent = supporting?.let { { Text(text = it) } },
        trailingContent = url?.takeIf { it.isNotEmpty() }?.let { link ->
            {
                FilledTonalButton(
                    modifier = Modifier.defaultMinSize(52.dp, 32.dp),
                    onClick = { uriHandler.openUri(link) },
                    contentPadding = ButtonDefaults.TextButtonContentPadding
                ) {
                    Icon(
                        modifier = Modifier.size(20.dp),
                        imageVector = Icons.Outlined.Link,
                        contentDescription = null
                    )
                }
            }
        }
    )
}

@Composable
internal fun InfoPage(
    state: ModuleRepoDetailUiState,
    innerPadding: PaddingValues,
    scrollBehavior: TopAppBarScrollBehavior,
    uriHandler: UriHandler,
) {
    val layoutDirection = LocalLayoutDirection.current
    val detail = state.detail
    val authors = detail?.module?.authorList?.map { AuthorArg(it.name, it.link) } ?: state.module.authorsList
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentPadding = PaddingValues(
            top = innerPadding.calculateTopPadding(),
            start = innerPadding.calculateStartPadding(layoutDirection),
            end = innerPadding.calculateEndPadding(layoutDirection),
            bottom = innerPadding.calculateBottomPadding(),
        ),
    ) {
        item {
            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                if (state.notInIndex) {
                    Text(
                        text = stringResource(R.string.module_repo_not_in_index),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (state.isScript) {
                    Text(
                        text = lastRunText(LocalContext.current, state.lastRun),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (detail?.healthStale == true) {
                    Text(
                        text = stringResource(R.string.module_repo_health_stale),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (detail?.fromCache == true) {
                    Text(
                        text = stringResource(R.string.module_repo_using_cache),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (authors.isNotEmpty()) {
            item {
                SegmentedColumn(
                    title = stringResource(R.string.module_author),
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 8.dp),
                    content = authors.map { author ->
                        { InfoLinkItem(author.name, null, author.link, uriHandler) }
                    }
                )
            }
        }
        if (detail != null) {
            item {
                SegmentedColumn(
                    title = stringResource(R.string.module_repos_source_code),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    content = listOf {
                        InfoLinkItem(
                            headline = detail.sourceFullName,
                            supporting = stringResource(R.string.module_repo_source_commit, detail.sourceCommit.take(12)),
                            url = detail.sourceUrl,
                            uriHandler = uriHandler,
                        )
                    }
                )
            }
            item { InfoVersionCardMaterial(detail, uriHandler) }
        }
    }
}

@Composable
private fun InfoVersionCardMaterial(
    detail: RepoModuleDetail,
    uriHandler: UriHandler,
) {
    val versionText = "${detail.module.latestVersion} (${detail.module.latestVersionCode})"
    SegmentedColumn(
        title = stringResource(R.string.tab_info),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        content = buildList<@Composable () -> Unit> {
            add { InfoLinkItem(stringResource(R.string.module_version), versionText, null, uriHandler) }
            detail.module.tags.takeIf { it.isNotEmpty() }?.let { tags ->
                add { InfoLinkItem(stringResource(R.string.module_repo_tags), tags.joinToString(", "), null, uriHandler) }
            }
            detail.module.stars?.let { stars ->
                add {
                    InfoLinkItem(
                        stringResource(R.string.module_repo_stars),
                        listOfNotNull(
                            NumberFormat.getIntegerInstance().format(stars),
                            detail.module.starsRepository,
                        ).joinToString(" · "),
                        starsUrl(detail.module.starsRepository),
                        uriHandler
                    )
                }
            }
            detail.license?.let { license ->
                add { InfoLinkItem(stringResource(R.string.module_repo_license), license, null, uriHandler) }
            }
            detail.homepage?.let { url ->
                add { InfoLinkItem(stringResource(R.string.module_repo_homepage), url, url, uriHandler) }
            }
            detail.support?.let { url ->
                add { InfoLinkItem(stringResource(R.string.module_repo_support), url, url, uriHandler) }
            }
            add {
                InfoLinkItem(
                    stringResource(R.string.module_repo_integrity),
                    stringResource(R.string.module_repo_integrity_desc),
                    null,
                    uriHandler
                )
            }
        }
    )
}
