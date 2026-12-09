package com.sukisu.hui.ui.screen.appprofile

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material3.SnackbarHostState
import androidx.lifecycle.compose.dropUnlessResumed
import com.sukisu.hui.Natives
import com.sukisu.hui.ui.UiMode
import com.sukisu.hui.ui.component.profile.TemporaryRoot
import com.sukisu.hui.ui.navigation3.LocalNavigator
import com.sukisu.hui.ui.navigation3.Navigator
import com.sukisu.hui.ui.navigation3.Route
import com.sukisu.hui.ui.screen.superuser.GroupedApps
import com.sukisu.hui.ui.util.forceStopApp
import com.sukisu.hui.ui.util.getSepolicy
import com.sukisu.hui.ui.util.launchApp
import com.sukisu.hui.ui.util.restartApp
import com.sukisu.hui.ui.util.setSepolicy
import com.sukisu.hui.ui.viewmodel.SuperUserViewModel
import com.sukisu.hui.ui.viewmodel.getTemplateInfoById
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

/** Spinner while the uid is still being resolved, otherwise the exit for an unknown uid. */
@Composable
internal fun AppProfileUnresolved(resolving: Boolean, uid: Int) {
    val navigator = LocalNavigator.current
    if (resolving) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    } else {
        LaunchedEffect(uid) {
            if (navigator.current() is Route.AppProfile) navigator.pop()
        }
    }
}

/** Waits until [uid] shows up in the superuser list, or gives up after the same 40 polls. */
internal suspend fun awaitGroupedApp(viewModel: SuperUserViewModel, uid: Int) {
    viewModel.initializePreferences()
    viewModel.loadAppList()
    run loop@{
        repeat(40) {
            val loaded = viewModel.uiState.value.groupedApps.any { it.uid == uid } ||
                SuperUserViewModel.getGroupedApp(uid) != null
            if (loaded) return@loop
            delay(200.milliseconds)
        }
    }
}

/** Shared user id of the group, falling back to any child app that declares one. */
internal fun resolveSharedUserId(appGroup: GroupedApps): String =
    appGroup.primary.packageInfo.sharedUserId
        ?: appGroup.apps.firstOrNull { it.packageInfo.sharedUserId != null }?.packageInfo?.sharedUserId
        ?: ""

/** Profile the editor starts from: special apps never start with root, others load their rules. */
internal fun loadInitialProfile(packageName: String, uid: Int, special: Boolean): Natives.Profile =
    Natives.getAppProfile(packageName, uid).let {
        if (special) it.copy(allowSu = false) else it
    }.also {
        if (it.allowSu && !special) {
            it.rules = getSepolicy(packageName)
        }
    }

/** Material shows a snackbar, Miuix a toast; both must come from the screen's own scope. */
internal fun showProfileMessage(
    scope: CoroutineScope,
    uiMode: UiMode,
    snackbarHost: SnackbarHostState,
    context: Context,
    message: String,
) {
    scope.launch {
        if (uiMode == UiMode.Material) {
            snackbarHost.showSnackbar(message)
        } else {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
}

/** Everything the save path needs from the composition, captured once per recomposition. */
internal class AppProfileEditSession(
    val uid: Int,
    val packageName: String,
    val special: Boolean,
    val failure: String,
    val sepolicyFailure: String,
    val suNotAllowed: String,
    val showMessage: (String) -> Unit,
    val onProfileChanged: (Natives.Profile) -> Unit,
    val onTemporaryRootChanged: (Boolean) -> Unit,
    val onReloadApps: () -> Unit,
    val onSavingChanged: (Boolean) -> Unit,
)

/** Same order of checks, the same messages and the same lease bookkeeping as the inline version. */
internal fun CoroutineScope.saveAppProfileEdit(
    session: AppProfileEditSession,
    current: Natives.Profile,
    updated: Natives.Profile,
    seconds: Long?,
    updateLease: Boolean,
    selectTemporary: Boolean,
) {
    session.onSavingChanged(true)
    launch {
        try {
            val profileToSave = if (session.special) updated.copy(allowSu = false) else updated
            if (profileToSave.allowSu && current.allowSu &&
                !Natives.getAppProfile(session.packageName, session.uid).allowSu
            ) {
                // Never regrant from a stale editor after ksud has revoked a lease.
                session.onProfileChanged(Natives.getAppProfile(session.packageName, session.uid))
                session.showMessage(session.failure)
                return@launch
            }
            if (profileToSave.allowSu) {
                if (session.uid < 2000 && session.uid != 1000) {
                    session.showMessage(session.suNotAllowed)
                    return@launch
                }
                if (!profileToSave.rootUseDefault && profileToSave.rules.isNotEmpty() &&
                    !session.special && !setSepolicy(profileToSave.name, profileToSave.rules)
                ) {
                    session.showMessage(session.sepolicyFailure)
                    return@launch
                }
            }
            if (!TemporaryRoot.saveProfile(profileToSave, current.allowSu, updateLease, seconds)) {
                // The watcher may have revoked while the editor was open.
                session.onProfileChanged(Natives.getAppProfile(session.packageName, session.uid))
                session.onTemporaryRootChanged(TemporaryRoot.status(session.uid) in listOf("timed", "boot"))
                session.showMessage(session.failure)
            } else {
                session.onProfileChanged(profileToSave)
                if (!profileToSave.allowSu) {
                    session.onTemporaryRootChanged(selectTemporary)
                } else if (updateLease) {
                    session.onTemporaryRootChanged(seconds != null)
                }
                session.onReloadApps()
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            session.showMessage(session.failure)
        } finally {
            session.onSavingChanged(false)
        }
    }
}

/** Screen state assembled from the editor values; kept next to the actions it drives. */
internal fun buildAppProfileUiState(
    uid: Int,
    packageName: String,
    profile: Natives.Profile,
    appGroup: GroupedApps,
    sharedUserId: String,
    temporaryRoot: Boolean,
): AppProfileUiState = AppProfileUiState(
    uid = uid,
    packageName = packageName,
    profile = profile,
    appGroup = appGroup,
    sharedUserId = sharedUserId,
    temporaryRoot = temporaryRoot,
)

/** Screen actions; every root-related one funnels through [saveProfile]. */
@Composable
internal fun buildAppProfileActions(
    navigator: Navigator,
    profile: Natives.Profile,
    temporaryEnabled: Boolean,
    saveProfile: (Natives.Profile, Long?, Boolean, Boolean) -> Unit,
    onTemporaryRootChanged: (Boolean) -> Unit,
): AppProfileActions = AppProfileActions(
    onBack = dropUnlessResumed { navigator.pop() },
    onLaunchApp = ::launchApp,
    onForceStopApp = ::forceStopApp,
    onRestartApp = ::restartApp,
    onViewTemplate = { templateId ->
        getTemplateInfoById(templateId)?.let { info ->
            navigator.push(Route.TemplateEditor(info, true))
        }
    },
    onManageTemplate = {
        navigator.push(Route.AppProfileTemplate)
    },
    onTemporaryRootChange = { enabled ->
        if (enabled) {
            // Selecting temporary mode must not leave a permanent grant active.
            if (profile.allowSu) saveProfile(profile.copy(allowSu = false), null, false, true)
            else onTemporaryRootChanged(true)
        } else if (profile.allowSu && temporaryEnabled) {
            saveProfile(profile.copy(allowSu = false), null, true, false)
        } else {
            onTemporaryRootChanged(false)
        }
    },
    onTemporaryRootGrant = { seconds ->
        if (seconds != null) saveProfile(profile.copy(allowSu = true), seconds, true, false)
    },
    onPermanentRootChange = { enabled ->
        saveProfile(profile.copy(allowSu = enabled), null, true, false)
    },
    onProfileChange = { updatedProfile -> saveProfile(updatedProfile, null, false, false) },
)
