package com.sukisu.hui.ui.screen.themestore

import com.sukisu.hui.design.tokens.HuiSpacing
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sukisu.hui.R
import com.sukisu.hui.data.model.AccountThemeSummary
import com.sukisu.hui.ui.component.themeimport.ThemeImportDialog
import com.sukisu.hui.ui.navigation3.Navigator
import com.sukisu.hui.ui.navigation3.Route
import com.sukisu.hui.ui.viewmodel.SettingsViewModel
import androidx.compose.material3.Text as MaterialText
import androidx.compose.material3.TextButton as MaterialTextButton

/**
 * Route plumbing for the theme store: [ThemeStoreFlags] and the upload target derived from
 * them, the transitions that open the upload, submissions, messages and history branches,
 * [ThemeStoreRouteHost], the entry effects, the back handlers, and every section composable
 * that [ThemeStoreScreenContent] selects between.
 *
 * Every declaration is `internal`: the route entry point and the sibling theme-store screens
 * call into this file, and a `private` top-level declaration would only be visible here.
 */
/**
 * Every overlay/page flag the store route toggles. The backing state objects stay saveable, so a
 * rotation keeps the user on the same overlay.
 */
internal class ThemeStoreFlags(
    private val showUploadState: MutableState<Boolean>,
    private val showSubmissionsState: MutableState<Boolean>,
    private val showMessagesState: MutableState<Boolean>,
    private val showHistoryState: MutableState<Boolean>,
    private val showPreferencesState: MutableState<Boolean>,
    private val showConsentDialogState: MutableState<Boolean>,
    private val showAccountPickerState: MutableState<Boolean>,
    private val pendingAdaptiveThemeState: MutableState<Boolean>,
    private val pendingCurrentThemeState: MutableState<Boolean>,
    private val adaptiveUploadHandledState: MutableState<Boolean>,
    private val adaptiveAccountRedirectedState: MutableState<Boolean>,
    private val currentUploadHandledState: MutableState<Boolean>,
    private val currentAccountRedirectedState: MutableState<Boolean>,
    private val selectedUploadBaseUrlState: MutableState<String?>,
    private val editingThemeIdState: MutableState<String?>,
    private val editingThemeBaseUrlState: MutableState<String?>,
    private val returnToSubmissionsState: MutableState<Boolean>,
) {
    var showUpload: Boolean by showUploadState
    var showSubmissions: Boolean by showSubmissionsState
    var showMessages: Boolean by showMessagesState
    var showHistory: Boolean by showHistoryState
    var showPreferences: Boolean by showPreferencesState
    var showConsentDialog: Boolean by showConsentDialogState
    var showAccountPicker: Boolean by showAccountPickerState
    var pendingAdaptiveTheme: Boolean by pendingAdaptiveThemeState
    var pendingCurrentTheme: Boolean by pendingCurrentThemeState
    var adaptiveUploadHandled: Boolean by adaptiveUploadHandledState
    var adaptiveAccountRedirected: Boolean by adaptiveAccountRedirectedState
    var currentUploadHandled: Boolean by currentUploadHandledState
    var currentAccountRedirected: Boolean by currentAccountRedirectedState
    var selectedUploadBaseUrl: String? by selectedUploadBaseUrlState
    var editingThemeId: String? by editingThemeIdState
    var editingThemeBaseUrl: String? by editingThemeBaseUrlState
    var returnToSubmissions: Boolean by returnToSubmissionsState
}

@Composable
internal fun rememberThemeStoreFlags(
    startAdaptiveUpload: Boolean,
    startCurrentUpload: Boolean,
): ThemeStoreFlags {
    val showUpload = rememberSaveable { mutableStateOf(false) }
    val showSubmissions = rememberSaveable { mutableStateOf(false) }
    val showMessages = rememberSaveable { mutableStateOf(false) }
    val showHistory = rememberSaveable { mutableStateOf(false) }
    val showPreferences = rememberSaveable { mutableStateOf(false) }
    val showConsentDialog = rememberSaveable { mutableStateOf(false) }
    val showAccountPicker = rememberSaveable { mutableStateOf(false) }
    val pendingAdaptiveTheme = rememberSaveable { mutableStateOf(false) }
    val pendingCurrentTheme = rememberSaveable { mutableStateOf(false) }
    val adaptiveUploadHandled = rememberSaveable(startAdaptiveUpload) { mutableStateOf(false) }
    val adaptiveAccountRedirected = rememberSaveable(startAdaptiveUpload) { mutableStateOf(false) }
    val currentUploadHandled = rememberSaveable(startCurrentUpload) { mutableStateOf(false) }
    val currentAccountRedirected = rememberSaveable(startCurrentUpload) { mutableStateOf(false) }
    val selectedUploadBaseUrl = rememberSaveable { mutableStateOf<String?>(null) }
    val editingThemeId = rememberSaveable { mutableStateOf<String?>(null) }
    val editingThemeBaseUrl = rememberSaveable { mutableStateOf<String?>(null) }
    val returnToSubmissions = rememberSaveable { mutableStateOf(false) }
    return ThemeStoreFlags(
        showUploadState = showUpload,
        showSubmissionsState = showSubmissions,
        showMessagesState = showMessages,
        showHistoryState = showHistory,
        showPreferencesState = showPreferences,
        showConsentDialogState = showConsentDialog,
        showAccountPickerState = showAccountPicker,
        pendingAdaptiveThemeState = pendingAdaptiveTheme,
        pendingCurrentThemeState = pendingCurrentTheme,
        adaptiveUploadHandledState = adaptiveUploadHandled,
        adaptiveAccountRedirectedState = adaptiveAccountRedirected,
        currentUploadHandledState = currentUploadHandled,
        currentAccountRedirectedState = currentAccountRedirected,
        selectedUploadBaseUrlState = selectedUploadBaseUrl,
        editingThemeIdState = editingThemeId,
        editingThemeBaseUrlState = editingThemeBaseUrl,
        returnToSubmissionsState = returnToSubmissions,
    )
}

/**
 * The upload form reads four derived values; keeping them together keeps the branch call sites
 * short without re-deriving them in three places.
 */
internal class ThemeStoreUploadTarget(
    val account: ThemeStoreAccount?,
    val source: ThemeStoreSource?,
    val editingTheme: AccountThemeSummary?,
    val result: ThemeStoreUploadResult?,
)

internal fun themeStoreUploadTarget(state: ThemeStoreUiState, flags: ThemeStoreFlags): ThemeStoreUploadTarget {
    val uploadAccount = state.accounts.firstOrNull {
        it.source.baseUrl == flags.selectedUploadBaseUrl
    }
    val editingTheme = flags.editingThemeId?.let { id ->
        state.userThemes.firstOrNull {
            it.theme.id == id && it.account.source.baseUrl == flags.editingThemeBaseUrl
        }?.theme
    }
    return ThemeStoreUploadTarget(
        account = uploadAccount,
        source = uploadAccount?.source,
        editingTheme = editingTheme,
        result = state.uploadResult,
    )
}

internal fun openThemeUpload(flags: ThemeStoreFlags, viewModel: ThemeStoreViewModel, account: ThemeStoreAccount) {
    flags.showSubmissions = false
    flags.editingThemeId = null
    flags.editingThemeBaseUrl = null
    flags.selectedUploadBaseUrl = account.source.baseUrl
    flags.returnToSubmissions = false
    viewModel.clearUploadState()
    viewModel.clearEditPrefill()
    flags.showUpload = true
}

internal fun finishThemeUpload(flags: ThemeStoreFlags, viewModel: ThemeStoreViewModel, settingsViewModel: SettingsViewModel) {
    flags.showUpload = false
    flags.pendingAdaptiveTheme = false
    flags.pendingCurrentTheme = false
    settingsViewModel.clearPendingThemeUploadOptions()
    flags.editingThemeId = null
    flags.editingThemeBaseUrl = null
    flags.showSubmissions = flags.returnToSubmissions
    flags.returnToSubmissions = false
    viewModel.clearUploadState()
}

internal fun leaveThemeUploadForLogin(flags: ThemeStoreFlags, viewModel: ThemeStoreViewModel, navigator: Navigator) {
    flags.showUpload = false
    flags.editingThemeId = null
    flags.editingThemeBaseUrl = null
    flags.returnToSubmissions = false
    viewModel.clearUploadState()
    navigator.navigateTo(Route.ThemeAccount())
}

internal fun editThemeUpload(flags: ThemeStoreFlags, viewModel: ThemeStoreViewModel, theme: UserTheme) {
    viewModel.clearUploadState()
    viewModel.loadEditPrefill(theme.theme, theme.account.source.baseUrl)
    flags.showSubmissions = false
    flags.selectedUploadBaseUrl = theme.account.source.baseUrl
    flags.editingThemeId = theme.theme.id
    flags.editingThemeBaseUrl = theme.account.source.baseUrl
    flags.returnToSubmissions = true
    flags.showUpload = true
}

internal fun startThemeUploadFlow(flags: ThemeStoreFlags, viewModel: ThemeStoreViewModel, navigator: Navigator) {
    val preferred = viewModel.preferredUploadAccount()
    val accounts = viewModel.uiState.value.accounts
    when {
        accounts.isEmpty() -> navigator.navigateTo(Route.ThemeAccount())
        preferred != null -> openThemeUpload(flags, viewModel, preferred)
        accounts.size == 1 -> {
            viewModel.setUploadSourcePreference(accounts.single().source.baseUrl)
            openThemeUpload(flags, viewModel, accounts.single())
        }

        else -> flags.showAccountPicker = true
    }
}

internal fun openThemeSubmissions(flags: ThemeStoreFlags, viewModel: ThemeStoreViewModel) {
    flags.showUpload = false
    flags.editingThemeId = null
    flags.editingThemeBaseUrl = null
    flags.returnToSubmissions = false
    viewModel.clearUploadState()
    flags.showMessages = false
    flags.showSubmissions = true
}

internal fun openThemeMessages(flags: ThemeStoreFlags, viewModel: ThemeStoreViewModel) {
    flags.showUpload = false
    flags.showSubmissions = false
    flags.editingThemeId = null
    flags.editingThemeBaseUrl = null
    flags.returnToSubmissions = false
    viewModel.clearUploadState()
    flags.showMessages = true
}

internal fun openThemeHistory(flags: ThemeStoreFlags, viewModel: ThemeStoreViewModel) {
    viewModel.refreshHistory()
    flags.showUpload = false
    flags.showSubmissions = false
    flags.showMessages = false
    flags.editingThemeId = null
    flags.editingThemeBaseUrl = null
    flags.returnToSubmissions = false
    viewModel.clearUploadState()
    flags.showHistory = true
}

/**
 * Everything a theme-store section needs from the route. Passing one holder keeps the branch call
 * sites in [ThemeStoreScreenContent] short enough to stay inside the per-function budget.
 */
internal class ThemeStoreRouteHost(
    val context: Context,
    val viewModel: ThemeStoreViewModel,
    val navigator: Navigator,
    val settingsViewModel: SettingsViewModel,
    val state: ThemeStoreUiState,
    val flags: ThemeStoreFlags,
    val catalog: ThemeStoreCatalog,
    val selection: ThemeStoreSelection,
    val upload: ThemeStoreUploadTarget,
    val installPackagePicker: ManagedActivityResultLauncher<Array<String>, Uri?>,
)

@Composable
internal fun ThemeStoreDeepLinkEffect(
    host: ThemeStoreRouteHost,
    initialThemeId: String?,
    initialSourceBaseUrl: String?,
) {
    var deepLinkHandled by rememberSaveable(initialThemeId, initialSourceBaseUrl) { mutableStateOf(false) }
    val catalogItems = host.catalog.items
    LaunchedEffect(initialThemeId, initialSourceBaseUrl, catalogItems, host.state.loaded, host.state.loading) {
        if (initialThemeId.isNullOrBlank() || deepLinkHandled || !host.state.loaded || host.state.loading) {
            return@LaunchedEffect
        }
        host.catalog.query = initialThemeId
        val item = catalogItems.firstOrNull { candidate ->
            candidate.entry.id == initialThemeId &&
                (
                    initialSourceBaseUrl == null ||
                        candidate.source.baseUrl.trimEnd('/') == initialSourceBaseUrl.trimEnd('/')
                    )
        }
        if (item != null) {
            host.viewModel.recordView(item)
            host.selection.itemKey = item.key
        }
        deepLinkHandled = true
    }
}

@Composable
internal fun ThemeStoreUploadEntryEffects(
    host: ThemeStoreRouteHost,
    startAdaptiveUpload: Boolean,
    startCurrentUpload: Boolean,
) {
    // Entered from the adaptive theme builder: pick an account and open the upload form with the
    // adaptive package generated on demand instead of asking for a file again.
    LaunchedEffect(startAdaptiveUpload, host.state.loaded, host.state.accounts) {
        if (!startAdaptiveUpload || host.flags.adaptiveUploadHandled) return@LaunchedEffect
        if (!host.state.loaded) return@LaunchedEffect
        if (host.state.needsConfig) return@LaunchedEffect
        if (!host.settingsViewModel.hasAdaptiveThemeForUpload()) return@LaunchedEffect
        val accounts = host.state.accounts
        if (accounts.isEmpty()) {
            if (!host.flags.adaptiveAccountRedirected) {
                host.flags.adaptiveAccountRedirected = true
                host.navigator.navigateTo(Route.ThemeAccount())
            }
            return@LaunchedEffect
        }
        host.flags.pendingAdaptiveTheme = true
        host.flags.adaptiveUploadHandled = true
        // Returning from the account page after login should land directly on the upload form.
        if (host.navigator.current() is Route.ThemeAccount) host.navigator.pop()
        if (accounts.size == 1) {
            openThemeUpload(host.flags, host.viewModel, accounts.single())
        } else {
            host.flags.showAccountPicker = true
        }
    }

    // Entered from the theme settings export dialog: open the upload form straight away and let
    // the form generate a package from the options the user just picked.
    LaunchedEffect(startCurrentUpload, host.state.loaded, host.state.accounts) {
        if (!startCurrentUpload || host.flags.currentUploadHandled) return@LaunchedEffect
        if (!host.state.loaded) return@LaunchedEffect
        if (host.state.needsConfig) return@LaunchedEffect
        val accounts = host.state.accounts
        if (accounts.isEmpty()) {
            if (!host.flags.currentAccountRedirected) {
                host.flags.currentAccountRedirected = true
                host.navigator.navigateTo(Route.ThemeAccount())
            }
            return@LaunchedEffect
        }
        host.flags.pendingCurrentTheme = true
        host.flags.currentUploadHandled = true
        if (host.navigator.current() is Route.ThemeAccount) host.navigator.pop()
        if (accounts.size == 1) {
            openThemeUpload(host.flags, host.viewModel, accounts.single())
        } else {
            host.flags.showAccountPicker = true
        }
    }
}

@Composable
internal fun ThemeStoreImportHost(settingsViewModel: SettingsViewModel) {
    val settingsUiState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    ThemeImportDialog(
        show = settingsUiState.showThemeImportDialog,
        theme = settingsUiState.pendingImportTheme,
        onDismissRequest = settingsViewModel::dismissImportThemeDialog,
        onConfirm = { options -> settingsViewModel.confirmImportTheme(context, options) },
        forceMaterial = true,
    )
}

@Composable
internal fun ThemeStoreBackHandlers(host: ThemeStoreRouteHost) {
    val detailItem = host.selection.itemKey?.let { key -> host.state.items.firstOrNull { it.key == key } }
    val currentAuthor = host.selection.author

    BackHandler(enabled = host.flags.showPreferences) {
        host.flags.showPreferences = false
    }

    BackHandler(enabled = detailItem != null) {
        closeThemeDetail(host.selection)
    }

    BackHandler(enabled = detailItem == null && currentAuthor != null) {
        closeThemeAuthor(host.selection)
    }

    BackHandler(enabled = host.flags.showUpload && detailItem == null && currentAuthor == null) {
        if (!host.state.submitting) {
            host.flags.showUpload = false
            host.flags.editingThemeId = null
            host.flags.showSubmissions = host.flags.returnToSubmissions
            host.flags.returnToSubmissions = false
            host.viewModel.clearUploadState()
        }
    }

    BackHandler(enabled = host.flags.showSubmissions && detailItem == null && currentAuthor == null) {
        host.flags.showSubmissions = false
    }

    BackHandler(enabled = host.flags.showMessages && detailItem == null && currentAuthor == null) {
        host.flags.showMessages = false
    }

    BackHandler(enabled = host.flags.showHistory && detailItem == null && currentAuthor == null) {
        host.flags.showHistory = false
    }
}

@Composable
internal fun ThemeStoreScreenContent(host: ThemeStoreRouteHost, startAdaptiveUpload: Boolean) {
    val detailItem = host.selection.itemKey?.let { key -> host.state.items.firstOrNull { it.key == key } }
    val currentAuthor = host.selection.author

    ThemeStoreImportHost(host.settingsViewModel)
    if (host.flags.showAccountPicker) {
        ThemeStoreAccountPickerSection(host = host, startAdaptiveUpload = startAdaptiveUpload)
    }

    when {
        host.flags.showPreferences -> ThemeStorePreferencesSection(host)

        detailItem != null -> ThemeStoreDetailSection(host = host, item = detailItem)

        currentAuthor != null -> ThemeStoreAuthorSection(host = host, author = currentAuthor)

        host.flags.showUpload && host.upload.result != null -> ThemeStoreUploadResultSection(host)

        host.flags.showUpload && host.upload.source != null && host.upload.account != null ->
            ThemeStoreUploadSection(host)

        host.flags.showHistory -> ThemeStoreHistorySection(host)

        host.flags.showMessages -> ThemeStoreMessagesSection(host)

        host.flags.showSubmissions -> ThemeStoreSubmissionsSection(host)

        else -> ThemeStoreCatalogSection(host)
    }

    if (host.flags.showConsentDialog) {
        ThemeStoreConsentSection(host)
    }
}

@Composable
internal fun ThemeStorePreferencesSection(host: ThemeStoreRouteHost) {
    ThemeStorePreferencesScreen(
        consentAccepted = !host.state.needsConsent,
        showR18 = host.state.showR18,
        onToggleShowR18 = host.viewModel::setShowR18,
        onRequestConsent = { host.flags.showConsentDialog = true },
        onRevokeConsent = host.viewModel::revokeConsent,
        onBack = { host.flags.showPreferences = false },
    )
}

@Composable
internal fun ThemeStoreDetailSection(host: ThemeStoreRouteHost, item: ThemeStoreItem) {
    ThemeStoreDetailScreen(
        item = item,
        state = host.state,
        onBack = { closeThemeDetail(host.selection) },
        onDownload = host.viewModel::download,
        onTrial = { trialItem -> host.viewModel.download(trialItem, trial = true) },
        onRefresh = { host.viewModel.load() },
        onAuthorClick = { authorItem -> openThemeAuthor(host.selection, authorItem) },
        onOpenSettings = {
            host.navigator.navigateForResult(Route.ThemeStoreSources, THEME_SOURCES_RESULT_KEY)
        },
        onLoadComments = { host.viewModel.loadComments(item) },
        onCommentsLogin = { host.navigator.navigateTo(Route.ThemeAccount()) },
        onCommentsRefresh = { host.viewModel.loadComments(item, force = true) },
        onSendComment = { content -> host.viewModel.sendComment(item, content) },
        onDeleteComment = { comment -> host.viewModel.deleteComment(item, comment) },
        onCommentReplyTargetChange = host.viewModel::setCommentReplyTarget,
        onCommentVisibilityChange = host.viewModel::setCommentVisibility,
        onSearchMentions = { query -> host.viewModel.searchMentionUsers(item.source, query) },
        onClearMentionSearch = host.viewModel::clearMentionSearch,
        followVisible = item.entry.authorHash.isNotBlank(),
        following = item.followKey() in host.state.followedAuthorKeys,
        onToggleFollow = {
            if (host.viewModel.hasAccountFor(item.source.baseUrl)) {
                host.viewModel.toggleFollow(item)
            } else {
                host.navigator.navigateTo(Route.ThemeAccount())
            }
        },
    )
}

@Composable
internal fun ThemeStoreAuthorSection(host: ThemeStoreRouteHost, author: String) {
    ThemeStoreAuthorScreen(
        author = author,
        items = host.catalog.authorItems,
        state = host.state,
        gridLayout = host.state.gridLayout,
        onToggleLayout = { host.viewModel.setGridLayout(!host.state.gridLayout) },
        landscapePreviewKeys = host.catalog.landscapePreviewKeys,
        onBack = { closeThemeAuthor(host.selection) },
        onSelect = { item -> selectThemeFromAuthor(host.selection, host.viewModel, author, item) },
        onDownload = host.viewModel::download,
        onRefresh = { host.viewModel.load() },
        onOpenSettings = {
            host.navigator.navigateForResult(Route.ThemeStoreSources, THEME_SOURCES_RESULT_KEY)
        },
        followedAuthorKeys = host.state.followedAuthorKeys,
        onToggleFollow = { item ->
            if (host.viewModel.hasAccountFor(item.source.baseUrl)) {
                host.viewModel.toggleFollow(item)
            } else {
                host.navigator.navigateTo(Route.ThemeAccount())
            }
        },
    )
}

@Composable
internal fun ThemeStoreUploadResultSection(host: ThemeStoreRouteHost) {
    val result = host.upload.result ?: return
    ThemeStoreUploadResultScreen(
        result = result,
        onDone = { finishThemeUpload(host.flags, host.viewModel, host.settingsViewModel) },
    )
}

@Composable
internal fun ThemeStoreUploadSection(host: ThemeStoreRouteHost) {
    val source = host.upload.source ?: return
    val account = host.upload.account ?: return
    val state = host.state
    ThemeStoreUploadScreen(
        source = source,
        accountSession = account.session,
        autoThemeId = state.uploadThemeId,
        editingTheme = host.upload.editingTheme,
        editPrefill = state.editPrefill,
        initialAdaptiveTheme = host.flags.pendingAdaptiveTheme,
        initialCurrentTheme = host.flags.pendingCurrentTheme,
        optionsLoading = state.uploadOptionsLoading,
        optionsError = state.uploadOptionsError,
        uploadPhase = state.uploadPhase,
        uploadProgress = state.uploadProgress,
        uploadTransferredBytes = state.uploadTransferredBytes,
        uploadTotalBytes = state.uploadTotalBytes,
        uploadSpeedBytesPerSecond = state.uploadSpeedBytesPerSecond,
        uploadEtaSeconds = state.uploadEtaSeconds,
        submitting = state.submitting,
        errorText = state.uploadError,
        onBack = {
            if (!state.submitting) {
                finishThemeUpload(host.flags, host.viewModel, host.settingsViewModel)
            }
        },
        onLogin = { leaveThemeUploadForLogin(host.flags, host.viewModel, host.navigator) },
        onSubmit = { input -> host.viewModel.submit(input, source) },
        onExportCurrentPreset = { host.settingsViewModel.createCurrentThemePackage(host.context).getOrNull() },
        onLoadAdaptiveTheme = { host.settingsViewModel.createAdaptiveThemePackage(host.context).getOrNull() },
    )
}

@SuppressLint("LocalContextGetResourceValueCall")
@Composable
internal fun ThemeStoreHistorySection(host: ThemeStoreRouteHost) {
    val state = host.state
    ThemeStoreHistoryScreen(
        viewedHistory = if (state.showR18) {
            state.viewedHistory
        } else {
            state.viewedHistory.filterNot { it.r18 }
        },
        downloadedHistory = if (state.showR18) {
            state.downloadedHistory
        } else {
            state.downloadedHistory.filterNot { it.r18 }
        },
        sources = state.sources,
        loading = state.historyLoading,
        error = state.historyError,
        loginRequired = state.historyLoginRequired,
        onBack = { host.flags.showHistory = false },
        onOpen = { entry ->
            val item = state.items.firstOrNull { it.key == entry.key }
                ?: state.items.firstOrNull {
                    it.entry.id == entry.themeId && it.source.baseUrl == entry.baseUrl
                }
            if (item != null) {
                selectThemeFromCatalog(host.selection, host.viewModel, item)
            } else {
                Toast.makeText(
                    host.context,
                    host.context.getString(R.string.theme_store_history_missing),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        },
        onClear = host.viewModel::clearHistory,
        onDelete = host.viewModel::removeHistory,
        onLogin = {
            host.flags.showHistory = false
            host.navigator.navigateTo(Route.ThemeAccount())
        },
        onRefresh = host.viewModel::refreshHistory,
    )
}

@Composable
internal fun ThemeStoreMessagesSection(host: ThemeStoreRouteHost) {
    val state = host.state
    ThemeStoreMessagesScreen(
        state = state,
        onBack = { host.flags.showMessages = false },
        onRefresh = { host.viewModel.loadMessages(force = true) },
        onLogin = {
            host.flags.showMessages = false
            host.navigator.navigateTo(Route.ThemeAccount())
        },
        onReply = { conversation, content, parentId ->
            host.viewModel.sendMessageReply(conversation, content, parentId)
        },
        onDelete = host.viewModel::deleteMessage,
        mentionUsers = state.mentionUsers,
        mentionLoading = state.mentionLoading,
        mentionError = state.mentionError,
        onSearchMentions = { conversation, query ->
            host.viewModel.searchMentionUsers(conversation.account.source, query)
        },
        onClearMentionSearch = host.viewModel::clearMentionSearch,
    )
}

@Composable
internal fun ThemeStoreSubmissionsSection(host: ThemeStoreRouteHost) {
    val state = host.state
    ThemeStoreSubmissionsScreen(
        accounts = state.accounts,
        themes = state.userThemes,
        submissions = state.submissions,
        submissionsLoading = state.submissionsLoading,
        submissionsError = state.submissionsError,
        withdrawnThemes = state.withdrawnThemes,
        withdrawingThemeKey = state.withdrawingThemeKey,
        withdrawError = state.withdrawError,
        restoringThemeKey = state.restoringThemeKey,
        restoreError = state.restoreError,
        onRefresh = { host.viewModel.loadUserContent(force = true) },
        onEditTheme = { theme -> editThemeUpload(host.flags, host.viewModel, theme) },
        onWithdrawTheme = host.viewModel::withdrawTheme,
        onRestoreTheme = host.viewModel::restoreTheme,
        onBack = { host.flags.showSubmissions = false },
        onLogin = {
            host.flags.showSubmissions = false
            host.navigator.navigateTo(Route.ThemeAccount())
        },
        onOpenWeb = { account ->
            host.viewModel.accountUrl(account.source.baseUrl)?.let { url ->
                runCatching { host.context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
            }
        },
    )
}

@Composable
internal fun ThemeStoreAccountPickerSection(host: ThemeStoreRouteHost, startAdaptiveUpload: Boolean) {
    AlertDialog(
        onDismissRequest = { host.flags.showAccountPicker = false },
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            MaterialText(stringResource(R.string.theme_store_upload_select_account))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                MaterialText(
                    stringResource(R.string.theme_store_upload_select_account_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                host.state.accounts.forEach { account ->
                    MaterialTextButton(
                        onClick = {
                            host.flags.showAccountPicker = false
                            host.viewModel.setUploadSourcePreference(account.source.baseUrl)
                            openThemeUpload(host.flags, host.viewModel, account)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.Start,
                        ) {
                            MaterialText(
                                account.source.displayName(),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            MaterialText(
                                "@${account.session.user.username}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            MaterialTextButton(
                onClick = {
                    host.flags.showAccountPicker = false
                    if (startAdaptiveUpload) host.flags.adaptiveUploadHandled = false
                    host.navigator.navigateTo(Route.ThemeAccount())
                },
                shapes = ButtonDefaults.shapes(),
            ) {
                MaterialText(stringResource(R.string.theme_store_upload_manage_accounts))
            }
        },
        dismissButton = {
            MaterialTextButton(
                onClick = { host.flags.showAccountPicker = false },
                shapes = ButtonDefaults.shapes(),
            ) {
                MaterialText(stringResource(R.string.theme_store_upload_cancel))
            }
        },
    )
}

@Composable
internal fun ThemeStoreConsentSection(host: ThemeStoreRouteHost) {
    ThemeStoreConsentDialog(
        alreadyAccepted = !host.state.needsConsent,
        onAccept = {
            host.flags.showConsentDialog = false
            if (host.state.needsConsent) host.viewModel.acceptConsent()
        },
        onDismiss = {
            host.flags.showConsentDialog = false
            if (host.state.needsConsent) host.navigator.pop()
        },
    )
}
