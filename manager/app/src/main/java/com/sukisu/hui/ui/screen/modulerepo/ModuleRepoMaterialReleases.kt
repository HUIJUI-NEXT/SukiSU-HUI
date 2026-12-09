package com.sukisu.hui.ui.screen.modulerepo

import com.sukisu.hui.design.tokens.HuiSpacing
import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ChromeReaderMode
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.InstallMobile
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.data.model.RepoRelease
import com.sukisu.hui.ui.component.dialog.ConfirmDialogHandle
import com.sukisu.hui.ui.component.dialog.rememberConfirmDialog
import com.sukisu.hui.ui.component.markdown.GithubMarkdown
import com.sukisu.hui.ui.component.material.ExpressiveScaffold
import com.sukisu.hui.ui.component.material.ExpressiveTabRow
import com.sukisu.hui.ui.component.material.SegmentedColumn
import com.sukisu.hui.ui.component.material.SegmentedItemContainer
import com.sukisu.hui.ui.component.material.SegmentedListItem
import com.sukisu.hui.ui.component.material.TopBarBackButton
import com.sukisu.hui.ui.component.material.expressiveTopAppBarColors
import com.sukisu.hui.ui.util.isDownloadAvailable
import com.sukisu.hui.ui.util.rememberContentReady
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.utils.PagerNavigationSpringSpec

/**
 * Releases tab and the detail-screen shell of the Material module-repository twin.
 *
 * Split out of ModuleRepoMaterial.kt so that file stays inside the line budget; the readme and
 * info tabs it hosts live in ModuleRepoMaterialPages.kt.
 */

@Composable
internal fun ReleasesPage(
    state: ModuleRepoDetailUiState,
    onRetry: () -> Unit,
    innerPadding: PaddingValues,
    scrollBehavior: TopAppBarScrollBehavior,
    confirmTitle: String,
    confirmDialog: ConfirmDialogHandle,
    scope: CoroutineScope,
    onInstallModule: (Uri) -> Unit,
    context: Context,
    setPendingDownload: ((() -> Unit)) -> Unit,
    uriHandler: UriHandler,
) {
    val layoutDirection = LocalLayoutDirection.current
    val detail = state.detail
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentPadding = PaddingValues(
            top = innerPadding.calculateTopPadding(),
            start = innerPadding.calculateStartPadding(layoutDirection) + 16.dp,
            end = innerPadding.calculateEndPadding(layoutDirection) + 16.dp,
            bottom = innerPadding.calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
    ) {
        if (detail == null) {
            item { detailStatus(state, onRetry) }
            return@LazyColumn
        }
        if (detail.fromCache) {
            item(key = "__notice_cached", contentType = "notice") {
                CachedDetailNotice(Modifier.padding(horizontal = 4.dp))
            }
        }
        items(
            items = detail.releases,
            key = { "release_${it.tag}" },
            contentType = { "release" }
        ) { rel ->
                ReleaseCardMaterial(
                rel = rel,
                state = state,
                readmeBaseUrl = detail.readmeBaseUrl,
                confirmTitle = confirmTitle,
                confirmDialog = confirmDialog,
                scope = scope,
                context = context,
                onInstallModule = onInstallModule,
                setPendingDownload = setPendingDownload,
                uriHandler = uriHandler,
            )
        }
    }
}

@Composable
private fun ReleaseZipSegmentedItem(
    release: RepoRelease,
    canInstall: Boolean,
    isScript: Boolean,
    confirmTitle: String,
    confirmDialog: ConfirmDialogHandle,
    scope: CoroutineScope,
    context: Context,
    onInstallModule: (Uri) -> Unit,
    setPendingDownload: ((() -> Unit)) -> Unit,
) {
    val handle = rememberReleaseDownload(release)
    val onClickDownload = {
        val startText = context.getString(R.string.module_start_downloading, release.zipName)
        setPendingDownload { scope.startReleaseDownload(context, release, handle) }
        confirmDialog.showConfirm(title = confirmTitle, content = startText)
    }

    SegmentedListItem(
        headlineContent = { Text(text = release.zipName) },
        supportingContent = {
            Column {
                Text(text = formatFileSize(release.zipSize))
                Text(
                    text = "SHA-256: ${shortHash(release.sha256)}",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
                if (release.immutable) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Verified,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = stringResource(R.string.module_repo_immutable_release),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }
            }
        },
        trailingContent = if (!canInstall) null else {
            {
                val downloadedUri = handle.downloadedUri
                if (downloadedUri != null) {
                    FilledTonalButton(
                        onClick = {
                            scope.launch {
                                if (isDownloadAvailable(downloadedUri)) {
                                    onInstallModule(downloadedUri)
                                } else {
                                    handle.setDownloaded(null)
                                }
                            }
                        },
                        contentPadding = ButtonDefaults.TextButtonContentPadding
                    ) {
                        val label = stringResource(if (isScript) R.string.script_run else R.string.install)
                        Icon(
                            modifier = Modifier.size(20.dp),
                            imageVector = if (isScript) Icons.Outlined.PlayArrow else Icons.Outlined.InstallMobile,
                            contentDescription = label
                        )
                        Text(
                            modifier = Modifier.padding(start = 7.dp),
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                } else {
                    FilledTonalButton(
                        onClick = onClickDownload,
                        enabled = !handle.isDownloading,
                        contentPadding = ButtonDefaults.TextButtonContentPadding
                    ) {
                        if (handle.isDownloading) {
                            CircularWavyProgressIndicator(
                                progress = { handle.progress / 100f },
                                modifier = Modifier.size(20.dp),
                            )
                        } else {
                            Icon(
                                modifier = Modifier.size(20.dp),
                                imageVector = Icons.Outlined.Download,
                                contentDescription = stringResource(R.string.download)
                            )
                            Text(
                                modifier = Modifier.padding(start = 7.dp),
                                text = stringResource(R.string.download),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }
        },
    )
}

@SuppressLint("StringFormatInvalid", "DefaultLocale")
@Composable
fun ModuleRepoDetailScreenMaterial(
    state: ModuleRepoDetailUiState,
    actions: ModuleRepoDetailActions,
) {
    val module = state.module
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val confirmTitle = stringResource(if (state.isScript) R.string.script_run_title else R.string.module_install)
    var pendingDownload by remember { mutableStateOf<(() -> Unit)?>(null) }
    val confirmDialog = rememberConfirmDialog(onConfirm = { pendingDownload?.invoke() })

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    ExpressiveScaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(text = state.detail?.module?.moduleName ?: module.moduleName) },
                navigationIcon = {
                    TopBarBackButton(onClick = actions.onBack)
                },
                actions = {
                    if (state.webUrl.isNotEmpty()) {
                        IconButton(onClick = actions.onOpenWebUrl) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ChromeReaderMode,
                                contentDescription = null,
                            )
                        }
                    }
                },
                colors = expressiveTopAppBarColors(),
                scrollBehavior = scrollBehavior
            )
        },
        contentWindowInsets = WindowInsets.systemBars.add(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal),
    ) { innerPadding ->
        val tabs = listOf(
            stringResource(R.string.tab_readme),
            stringResource(R.string.tab_releases),
            stringResource(R.string.tab_info)
        )
        val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabs.size })
        val layoutDirection = LocalLayoutDirection.current
        Box(modifier = Modifier.fillMaxSize()) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                overscrollEffect = null,
            ) { page ->
                val paddedInnerPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + 56.dp + 8.dp,
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    end = innerPadding.calculateEndPadding(layoutDirection),
                    bottom = innerPadding.calculateBottomPadding()
                            + WindowInsets.systemBars.asPaddingValues().calculateBottomPadding() + 16.dp
                )
                when (page) {
                    0 -> ReadmePage(
                        state = state,
                        onRetry = actions.onRetry,
                        innerPadding = paddedInnerPadding,
                        scrollBehavior = scrollBehavior
                    )

                    1 -> ReleasesPage(
                        state = state,
                        onRetry = actions.onRetry,
                        innerPadding = paddedInnerPadding,
                        scrollBehavior = scrollBehavior,
                        confirmTitle = confirmTitle,
                        confirmDialog = confirmDialog,
                        scope = scope,
                        onInstallModule = actions.onInstallModule,
                        context = context,
                        setPendingDownload = { pendingDownload = it },
                        uriHandler = object : UriHandler {
                            override fun openUri(uri: String) = actions.onOpenUrl(uri)
                        },
                    )

                    2 -> InfoPage(
                        state = state,
                        innerPadding = paddedInnerPadding,
                        scrollBehavior = scrollBehavior,
                        uriHandler = object : UriHandler {
                            override fun openUri(uri: String) = actions.onOpenUrl(uri)
                        },
                    )
                }
            }
            ExpressiveTabRow(
                selectedTabIndex = pagerState.currentPage,
                tabs = tabs,
                onTabClick = {
                    scope.launch {
                        pagerState.animateScrollToPage(
                            page = it,
                            animationSpec = PagerNavigationSpringSpec,
                        )
                    }
                },
                modifier = Modifier.padding(top = innerPadding.calculateTopPadding()),
            )
        }
    }
}

@Composable
private fun ReleaseCardMaterial(
    rel: RepoRelease,
    state: ModuleRepoDetailUiState,
    readmeBaseUrl: String,
    confirmTitle: String,
    confirmDialog: ConfirmDialogHandle,
    scope: CoroutineScope,
    context: Context,
    onInstallModule: (Uri) -> Unit,
    setPendingDownload: ((() -> Unit)) -> Unit,
    uriHandler: UriHandler,
) {
SegmentedColumn(
    modifier = Modifier.fillMaxWidth(),
    content = buildList<@Composable () -> Unit> {
        add {
            SegmentedListItem(
                headlineContent = { Text(text = rel.name) },
                supportingContent = {
                    Text(text = if (rel.name == rel.tag) rel.version else "${rel.tag} · ${rel.version}")
                },
                trailingContent = rel.publishedAt
                    .takeIf { it.isNotBlank() }
                    ?.let { date ->
                        { Text(text = date, style = MaterialTheme.typography.bodyMedium) }
                    },
            )
        }
        rel.changelogHtml?.let { changelog ->
            add {
                SegmentedItemContainer {
                    val descReady = rememberContentReady()
                    var descLoaded by remember(changelog) { mutableStateOf(false) }
                    val descAlpha by animateFloatAsState(
                        targetValue = if (descLoaded) 1f else 0f,
                        animationSpec = tween(durationMillis = 300),
                        label = "ReleaseDescAlpha",
                    )
                    val descPlaceholderAlpha by animateFloatAsState(
                        targetValue = if (descLoaded) 0f else 1f,
                        animationSpec = tween(durationMillis = 150),
                        label = "ReleaseDescPlaceholderAlpha",
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .animateContentSize(animationSpec = tween(durationMillis = 300)),
                    ) {
                        if (descReady) {
                            Box(modifier = Modifier.graphicsLayer { this.alpha = descAlpha }) {
                                GithubMarkdown(
                                    content = changelog,
                                    onLoadingChange = { descLoaded = !it },
                                    restrictedBaseUrl = readmeBaseUrl,
                                )
                            }
                        }
                        if (descPlaceholderAlpha > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(72.dp)
                                    .graphicsLayer { this.alpha = descPlaceholderAlpha },
                                contentAlignment = Alignment.Center,
                            ) {
                                LoadingIndicator()
                            }
                        }
                    }
                }
            }
        }
        add {
            ReleaseZipSegmentedItem(
                release = rel,
                canInstall = state.canInstall,
                isScript = state.isScript,
                confirmTitle = confirmTitle,
                confirmDialog = confirmDialog,
                scope = scope,
                context = context,
                onInstallModule = onInstallModule,
                setPendingDownload = setPendingDownload,
            )
        }
        add {
            InfoLinkItem(
                headline = stringResource(R.string.module_repo_release_page),
                supporting = rel.tagCommit.take(12),
                url = rel.releaseUrl,
                uriHandler = uriHandler,
            )
        }
        rel.attestationUrl?.let { url ->
            add { InfoLinkItem(stringResource(R.string.module_repo_attestation), null, url, uriHandler) }
        }
    }
)
}
