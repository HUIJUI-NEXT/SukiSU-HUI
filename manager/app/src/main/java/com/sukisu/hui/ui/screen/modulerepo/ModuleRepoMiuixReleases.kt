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
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sukisu.hui.R
import com.sukisu.hui.data.model.RepoRelease
import com.sukisu.hui.ui.component.dialog.ConfirmDialogHandle
import com.sukisu.hui.ui.component.dialog.rememberConfirmDialog
import com.sukisu.hui.ui.component.markdown.GithubMarkdown
import com.sukisu.hui.ui.component.miuix.AppCard
import com.sukisu.hui.ui.component.miuix.AppScaffold
import com.sukisu.hui.ui.component.miuix.deferredTopPadding
import com.sukisu.hui.ui.theme.LocalBackgroundImagePath
import com.sukisu.hui.ui.theme.LocalEnableBlur
import com.sukisu.hui.ui.theme.backgroundAwareColor
import com.sukisu.hui.ui.theme.isInDarkTheme
import com.sukisu.hui.ui.util.BlurredBar
import com.sukisu.hui.ui.util.isDownloadAvailable
import com.sukisu.hui.ui.util.rememberBlurBackdrop
import com.sukisu.hui.ui.util.rememberContentReady
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.FileDownloads
import top.yukonga.miuix.kmp.icon.extended.HorizontalSplit
import top.yukonga.miuix.kmp.icon.extended.Link
import top.yukonga.miuix.kmp.icon.extended.Play
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.PagerNavigationSpringSpec
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * Releases tab and the detail-screen shell of the Miuix module-repository twin.
 *
 * Split out of ModuleRepoMiuix.kt so that file stays inside the line budget; the readme and info
 * tabs it hosts live in ModuleRepoMiuixPages.kt.
 */
@Composable
internal fun ReleasesPage(
    state: ModuleRepoDetailUiState,
    onRetry: () -> Unit,
    innerPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop?,
    actionIconTint: Color,
    secondaryContainer: Color,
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
            if (detail == null) {
                item { detailStatusMiuix(state, onRetry) }
                return@LazyColumn
            }
            item {
                Spacer(Modifier.height(6.dp))
            }
            if (detail.fromCache) {
                item(key = "__notice_cached", contentType = "notice") {
                    CachedDetailNoticeMiuix(
                        Modifier
                            .padding(horizontal = 24.dp)
                            .padding(bottom = 8.dp)
                    )
                }
            }
            items(items = detail.releases, key = { "release_${it.tag}" }, contentType = { "release" }) { rel ->
                ReleaseCardMiuix(
                rel = rel,
                state = state,
                readmeBaseUrl = detail.readmeBaseUrl,
                actionIconTint = actionIconTint,
                secondaryContainer = secondaryContainer,
                confirmTitle = confirmTitle,
                confirmDialog = confirmDialog,
                scope = scope,
                onInstallModule = onInstallModule,
                context = context,
                setPendingDownload = setPendingDownload,
                uriHandler = uriHandler,
            )
            }
        }
    }
}

@Composable
private fun ReleaseCardMiuix(
    rel: RepoRelease,
    state: ModuleRepoDetailUiState,
    readmeBaseUrl: String,
    actionIconTint: Color,
    secondaryContainer: Color,
    confirmTitle: String,
    confirmDialog: ConfirmDialogHandle,
    scope: CoroutineScope,
    onInstallModule: (Uri) -> Unit,
    context: Context,
    setPendingDownload: ((() -> Unit)) -> Unit,
    uriHandler: UriHandler,
) {
    AppCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp)
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp)
                        .weight(1f)
                ) {
                    Text(
                        text = rel.name, fontSize = 17.sp, fontWeight = FontWeight(550), color = colorScheme.onSurface
                    )
                    Text(
                        text = if (rel.name == rel.tag) rel.version else "${rel.tag} · ${rel.version}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight(550),
                        color = colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                Text(
                    text = rel.publishedAt,
                    fontSize = 12.sp,
                    color = colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp)
                        .align(Alignment.Top)
                )
            }
            ReleaseChangelogMiuix(rel.changelogHtml, readmeBaseUrl)
            HorizontalDivider(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                thickness = 0.5.dp,
                color = colorScheme.outline.copy(alpha = 0.5f)
            )
            ReleaseZipRowMiuix(
                release = rel,
                canInstall = state.canInstall,
                isScript = state.isScript,
                actionIconTint = actionIconTint,
                secondaryContainer = secondaryContainer,
                confirmTitle = confirmTitle,
                confirmDialog = confirmDialog,
                scope = scope,
                onInstallModule = onInstallModule,
                context = context,
                setPendingDownload = setPendingDownload,
            )
            InfoRowMiuix(
                stringResource(R.string.module_repo_release_page), rel.tagCommit.take(12), rel.releaseUrl,
                actionIconTint, secondaryContainer, uriHandler,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            )
            rel.attestationUrl?.let { url ->
                InfoRowMiuix(
                    stringResource(R.string.module_repo_attestation), null, url,
                    actionIconTint, secondaryContainer, uriHandler,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                )
            }
        }
    }
}

@Composable
private fun ReleaseChangelogMiuix(changelog: String?, readmeBaseUrl: String) {
    if (changelog == null) return
    Column {
        HorizontalDivider(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
            thickness = 0.5.dp,
            color = colorScheme.outline.copy(alpha = 0.5f)
        )
        val descReady = rememberContentReady()
        var descLoaded by remember(changelog) { mutableStateOf(false) }
        val descAlpha by animateFloatAsState(
            targetValue = if (descLoaded) 1f else 0f,
            animationSpec = tween(durationMillis = 300),
            label = "MiuixReleaseDescAlpha",
        )
        val descPlaceholderAlpha by animateFloatAsState(
            targetValue = if (descLoaded) 0f else 1f,
            animationSpec = tween(durationMillis = 150),
            label = "MiuixDescPlaceholderAlpha",
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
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
                    InfiniteProgressIndicator()
                }
            }
        }
    }
}

@Composable
private fun ReleaseZipRowMiuix(
    release: RepoRelease,
    canInstall: Boolean,
    isScript: Boolean,
    actionIconTint: Color,
    secondaryContainer: Color,
    confirmTitle: String,
    confirmDialog: ConfirmDialogHandle,
    scope: CoroutineScope,
    onInstallModule: (Uri) -> Unit,
    context: Context,
    setPendingDownload: ((() -> Unit)) -> Unit,
) {
    val handle = rememberReleaseDownload(release)
    val onClickDownload = {
        val startText = context.getString(R.string.module_start_downloading, release.zipName)
        setPendingDownload { scope.startReleaseDownload(context, release, handle) }
        confirmDialog.showConfirm(title = confirmTitle, content = startText)
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s)
    ) {
        Column(
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                .weight(1f)
        ) {
            Text(text = release.zipName, fontSize = 14.sp, color = colorScheme.onSurface)
            Text(
                text = formatFileSize(release.zipSize),
                fontSize = 12.sp,
                color = colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 2.dp)
            )
            Text(
                text = "SHA-256: ${shortHash(release.sha256)}",
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = colorScheme.onSurfaceVariantSummary,
            )
            if (release.immutable) {
                Text(
                    text = stringResource(R.string.module_repo_immutable_release),
                    fontSize = 12.sp,
                    color = colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        if (!canInstall) return@Row
        val downloadedUri = handle.downloadedUri
        IconButton(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            backgroundColor = secondaryContainer,
            minHeight = 35.dp,
            minWidth = 35.dp,
            enabled = downloadedUri != null || !handle.isDownloading,
            onClick = {
                if (downloadedUri != null) {
                    scope.launch {
                        if (isDownloadAvailable(downloadedUri)) {
                            onInstallModule(downloadedUri)
                        } else {
                            handle.setDownloaded(null)
                        }
                    }
                } else {
                    onClickDownload()
                }
            },
        ) {
            if (downloadedUri == null && handle.isDownloading) {
                CircularProgressIndicator(
                    progress = handle.progress / 100f, size = 20.dp, strokeWidth = 2.dp
                )
            } else {
                val label = stringResource(
                    when {
                        downloadedUri == null -> R.string.download
                        isScript -> R.string.script_run
                        else -> R.string.install
                    }
                )
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        modifier = Modifier.size(20.dp),
                        imageVector = if (downloadedUri != null && isScript) MiuixIcons.Play else MiuixIcons.FileDownloads,
                        tint = actionIconTint,
                        contentDescription = label
                    )
                    Text(
                        modifier = Modifier.padding(start = 4.dp, end = 2.dp),
                        text = label,
                        color = actionIconTint,
                        fontWeight = FontWeight.Medium,
                        fontSize = 15.sp
                    )
                }
            }
        }
    }
}

@SuppressLint("StringFormatInvalid", "DefaultLocale")
@Composable
fun ModuleRepoDetailScreenMiuix(
    state: ModuleRepoDetailUiState,
    actions: ModuleRepoDetailActions,
) {
    val context = LocalContext.current
    val enableBlur = LocalEnableBlur.current
    val actionIconTint = colorScheme.onSurface.copy(alpha = if (isInDarkTheme()) 0.7f else 0.9f)
    val secondaryContainer = colorScheme.secondaryContainer.copy(alpha = 0.8f)
    val module = state.module
    val scope = rememberCoroutineScope()
    val confirmTitle = stringResource(if (state.isScript) R.string.script_run_title else R.string.module_install)
    var pendingDownload by remember { mutableStateOf<(() -> Unit)?>(null) }
    val confirmDialog = rememberConfirmDialog(onConfirm = { pendingDownload?.invoke() })

    val scrollBehavior = MiuixScrollBehavior()

    val backdrop = rememberBlurBackdrop(enableBlur)
    val blurActive = backdrop != null
    val hasCustomBackground = LocalBackgroundImagePath.current.isNotEmpty()
    val detailBarColor = if (blurActive || hasCustomBackground) Color.Transparent else colorScheme.surface

    val tabs = listOf(
        stringResource(R.string.tab_readme), stringResource(R.string.tab_releases), stringResource(R.string.tab_info)
    )
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabs.size })
    val tabRowHeight = 40.dp
    val dynamicTopPadding = remember(scrollBehavior) {
        { 12.dp * (1f - scrollBehavior.state.collapsedFraction) }
    }
    val coroutineScope = rememberCoroutineScope()

    AppScaffold(
        topBar = {
            BlurredBar(backdrop) {
                TopAppBar(
                    color = detailBarColor,
                    title = state.detail?.module?.moduleName ?: module.moduleName,
                    scrollBehavior = scrollBehavior,
                    navigationIcon = {
                        IconButton(
                            onClick = actions.onBack
                        ) {
                            val layoutDirection = LocalLayoutDirection.current
                            Icon(
                                modifier = Modifier.graphicsLayer {
                                    if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                                }, imageVector = MiuixIcons.Back, contentDescription = null, tint = colorScheme.onSurface
                            )
                        }
                    }, actions = {
                        if (state.webUrl.isNotEmpty()) {
                            IconButton(
                                onClick = actions.onOpenWebUrl
                            ) {
                                Icon(
                                    imageVector = MiuixIcons.HorizontalSplit, contentDescription = null, tint = colorScheme.onBackground
                                )
                            }
                        }
                    }, bottomContent = {
                        Column(
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .padding(bottom = 6.dp)
                                .deferredTopPadding(dynamicTopPadding)
                        ) {
                            TabRow(
                                tabs = tabs,
                                selectedTabIndex = pagerState.currentPage,
                                onTabSelected = { index ->
                                    coroutineScope.launch {
                                        pagerState.animateScrollToPage(
                                            page = index,
                                            animationSpec = PagerNavigationSpringSpec,
                                        )
                                    }
                                },
                                colors = TabRowDefaults.tabRowColors(
                                    backgroundColor = if (blurActive || hasCustomBackground) Color.Transparent else colorScheme.surface,
                                    selectedBackgroundColor = backgroundAwareColor(colorScheme.surfaceContainer),
                                ),
                                height = tabRowHeight,
                            )
                        }
                    })
            }
        },
        contentWindowInsets = WindowInsets.systemBars.add(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal),
    ) { innerPadding ->
        ModuleRepoDetailPagerMiuix(
            state = state,
            actions = actions,
            outerPadding = innerPadding,
            pagerState = pagerState,
            scrollBehavior = scrollBehavior,
            backdrop = backdrop,
            actionIconTint = actionIconTint,
            secondaryContainer = secondaryContainer,
            confirmTitle = confirmTitle,
            confirmDialog = confirmDialog,
            scope = scope,
            context = context,
            onPendingDownload = { pendingDownload = it },
        )
    }
}

@Composable
private fun ModuleRepoDetailPagerMiuix(
    state: ModuleRepoDetailUiState,
    actions: ModuleRepoDetailActions,
    outerPadding: PaddingValues,
    pagerState: PagerState,
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop?,
    actionIconTint: Color,
    secondaryContainer: Color,
    confirmTitle: String,
    confirmDialog: ConfirmDialogHandle,
    scope: CoroutineScope,
    context: Context,
    onPendingDownload: ((() -> Unit)) -> Unit,
) {
    val layoutDirection = LocalLayoutDirection.current
    HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize(),
        overscrollEffect = null,
    ) { page ->
        val innerPadding = PaddingValues(
            top = outerPadding.calculateTopPadding(),
            start = outerPadding.calculateStartPadding(layoutDirection),
            end = outerPadding.calculateEndPadding(layoutDirection),
            bottom = outerPadding.calculateBottomPadding() + WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()
        )

        when (page) {
            0 -> ReadmePage(
                state = state,
                onRetry = actions.onRetry,
                innerPadding = innerPadding,
                scrollBehavior = scrollBehavior,
                backdrop = backdrop
            )

            1 -> ReleasesPage(
                state = state,
                onRetry = actions.onRetry,
                innerPadding = innerPadding,
                scrollBehavior = scrollBehavior,
                backdrop = backdrop,
                actionIconTint = actionIconTint,
                secondaryContainer = secondaryContainer,
                confirmTitle = confirmTitle,
                confirmDialog = confirmDialog,
                scope = scope,
                onInstallModule = actions.onInstallModule,
                context = context,
                setPendingDownload = onPendingDownload,
                uriHandler = remember(actions) {
                    object : UriHandler {
                        override fun openUri(uri: String) = actions.onOpenUrl(uri)
                    }
                },
            )

            2 -> {
                val uriHandler = remember(actions) {
                    object : UriHandler {
                        override fun openUri(uri: String) = actions.onOpenUrl(uri)
                    }
                }
                InfoPage(
                    state = state,
                    innerPadding = innerPadding,
                    scrollBehavior = scrollBehavior,
                    backdrop = backdrop,
                    actionIconTint = actionIconTint,
                    secondaryContainer = secondaryContainer,
                    uriHandler = uriHandler,
                )
            }
        }
    }
}
