package com.sukisu.hui.ui.screen.module

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.result.ActivityResult
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import com.sukisu.hui.R
import com.sukisu.hui.data.model.Module
import com.sukisu.hui.data.script.ScriptRepository
import com.sukisu.hui.rootx.blockMutation
import com.sukisu.hui.ui.navigation3.Navigator
import com.sukisu.hui.ui.navigation3.Route
import com.sukisu.hui.ui.screen.flash.FlashIt
import com.sukisu.hui.ui.screen.modulerepo.downloadFailureMessage
import com.sukisu.hui.ui.screen.scriptrun.ScriptRunArg
import com.sukisu.hui.ui.util.download
import com.sukisu.hui.ui.util.module.Shortcut
import com.sukisu.hui.ui.viewmodel.ModuleViewModel
import com.sukisu.hui.ui.webui.WebUIActivity

/**
 * Extracted sections of the module pager.
 *
 * The action graph is built in one place so both pager twins receive the same callbacks and the
 * screen itself stays a thin state holder. Cut points follow `RootSections` / `HotOpSections`.
 *
 * Every write callback passes through [blockMutation] first. The gate is applied here, once, so a
 * new button cannot forget it: reads (open, search, sort, expand, refresh, info) stay untouched,
 * and the guard re-reads the source on each call instead of trusting the state this graph was
 * built from.
 */

/**
 * Every callback the module list and its dialogs can raise.
 *
 * Built as a plain function rather than a composable: the result is a new [ModuleActions] per
 * recomposition either way, and staying out of the composition keeps the capture set explicit.
 */
internal fun moduleActions(
    viewModel: ModuleViewModel,
    navigator: Navigator,
    context: Context,
    resource: Resources,
    lifecycleOwner: LifecycleOwner,
    scope: CoroutineScope,
    webUILauncher: ManagedActivityResultLauncher<Intent, ActivityResult>,
): ModuleActions = ModuleActions(
    onRefresh = {
        viewModel.fetchModuleList(checkUpdate = true)
    },
    onSearchStatusChange = {
        viewModel.updateSearchStatus(it)
    },
    onSearchTextChange = { text ->
        viewModel.updateSearchText(text)
    },
    onClearSearch = {
        viewModel.updateSearchText("")
    },
    onRequestUpdateConfirmation = { module, updateInfo ->
        if (!blockMutation(context)) viewModel.requestUpdateConfirmation(module, updateInfo)
    },
    onRequestUninstallConfirmation = { module ->
        if (!blockMutation(context)) viewModel.requestUninstallConfirmation(module)
    },
    onDismissConfirmRequest = {
        viewModel.dismissConfirmRequest()
    },
    onConfirmUpdate = { request ->
        if (!blockMutation(context)) {
            launchModuleUpdateDownload(scope, viewModel, navigator, context, resource, lifecycleOwner, request)
            viewModel.dismissConfirmRequest()
        }
    },
    onOpenRepo = { navigator.push(Route.ModuleRepo) },
    onToggleSortActionFirst = {
        viewModel.toggleSortActionFirst()
    },
    onToggleSortEnabledFirst = {
        viewModel.toggleSortEnabledFirst()
    },
    onToggleSortWebUiFirst = {
        viewModel.toggleSortWebUiFirst()
    },
    onToggleSortZygiskFirst = {
        viewModel.toggleSortZygiskFirst()
    },
    onToggleSortMetamoduleFirst = {
        viewModel.toggleSortMetamoduleFirst()
    },
    onSetSortNameOrder = {
        viewModel.setSortNameOrder(it)
    },
    onToggleSortManual = {
        viewModel.toggleSortManual()
    },
    onMoveModule = { from, to ->
        viewModel.moveModule(from, to)
    },
    onCommitManualOrder = {
        viewModel.commitManualOrder()
    },
    onOpenWebUi = { module ->
        launchModuleWebUi(webUILauncher, context, module)
    },
    onToggleModule = { module ->
        if (!blockMutation(context)) viewModel.toggleModule(module)
    },
    onUninstallModule = { module ->
        if (!blockMutation(context)) viewModel.uninstallModule(module)
    },
    onUndoUninstallModule = { module ->
        if (!blockMutation(context)) viewModel.undoUninstallModule(module)
    },
    onOpenFlash = { uris ->
        if (!blockMutation(context)) handleModuleFlashUris(uris, scope, viewModel, navigator)
    },
    onExecuteModuleAction = { module ->
        navigator.push(Route.ExecuteModuleAction(module.id))
        viewModel.markNeedRefresh()
    },
    onReloadModules = {
        // Banner edits rewrite module.prop on disk; re-read the list without a network check.
        viewModel.fetchModuleList(checkUpdate = false, resort = false)
    },
)

/**
 * Downloads an update, then hands it to the flash flow.
 *
 * The registry releases are size + SHA-256 checked, kept app-private and re-verified by the flash
 * step; other updateJson sources are unchanged.
 */
private fun launchModuleUpdateDownload(
    scope: CoroutineScope,
    viewModel: ModuleViewModel,
    navigator: Navigator,
    context: Context,
    resource: Resources,
    lifecycleOwner: LifecycleOwner,
    request: ModuleConfirmRequest.Update,
) {
    scope.launch {
        download(
            url = request.downloadUrl,
            fileName = request.fileName,
            expected = request.expected,
            onFailed = { failed ->
                viewModel.emitEffect(
                    ModuleEffect.Toast(downloadFailureMessage(context, failed, request.fileName))
                )
            },
            onDownloaded = { uri ->
                if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    navigator.push(Route.Flash(FlashIt.FlashModules(listOf(uri))))
                    viewModel.markNeedRefresh()
                }
            },
            onDownloading = {
                viewModel.emitEffect(
                    ModuleEffect.Toast(
                        resource.getString(R.string.module_downloading).format(request.module.name)
                    )
                )
            },
        )
    }
}

/**
 * Routes dropped ZIPs: a single one-shot script is offered to be run instead (or installed anyway),
 * anything else goes straight to the flash flow.
 */
private fun handleModuleFlashUris(
    uris: List<Uri>,
    scope: CoroutineScope,
    viewModel: ModuleViewModel,
    navigator: Navigator,
) {
    if (uris.size == 1) {
        scope.launch {
            val script = ScriptRepository.peekOneshot(uris.first())
            if (script != null) {
                navigator.push(
                    Route.ScriptRun(ScriptRunArg(uris.first(), offerInstall = true, displayName = script.name))
                )
            } else {
                navigator.push(Route.Flash(FlashIt.FlashModules(uris)))
            }
            viewModel.markNeedRefresh()
        }
    } else if (uris.isNotEmpty()) {
        navigator.push(Route.Flash(FlashIt.FlashModules(uris)))
        viewModel.markNeedRefresh()
    }
}

/** Opens the module's web UI in its own activity. */
private fun launchModuleWebUi(
    launcher: ManagedActivityResultLauncher<Intent, ActivityResult>,
    context: Context,
    module: Module,
) {
    launcher.launch(
        Intent(context, WebUIActivity::class.java)
            .setData(
                Shortcut.buildShortcutUri(module.id, ShortcutType.WebUI)
            )
    )
}
