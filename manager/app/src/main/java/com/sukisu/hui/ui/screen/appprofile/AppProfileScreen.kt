package com.sukisu.hui.ui.screen.appprofile

import com.sukisu.hui.ui.component.profile.TemporaryRoot
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import com.sukisu.hui.Natives
import com.sukisu.hui.R
import com.sukisu.hui.rootx.blockMutation
import com.sukisu.hui.ui.LocalUiMode
import com.sukisu.hui.ui.UiMode
import com.sukisu.hui.ui.navigation3.LocalNavigator
import com.sukisu.hui.ui.viewmodel.SuperUserViewModel
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun AppProfileScreen(uid: Int) {
    val uiMode = LocalUiMode.current
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val viewModel: SuperUserViewModel = viewModel()
    val superUserState by viewModel.uiState.collectAsStateWithLifecycle()
    val appGroup = superUserState.groupedApps.find { it.uid == uid }
        ?: SuperUserViewModel.getGroupedApp(uid)
    val primaryAppInfo = appGroup?.primary
    var resolving by remember(uid) { mutableStateOf(appGroup == null) }

    // A deep link can arrive before the superuser list is preloaded. Load the
    // list instead of popping immediately, then fall back to a clear exit only
    // when the uid really cannot be resolved.
    LaunchedEffect(uid) {
        if (appGroup == null) awaitGroupedApp(viewModel, uid)
        resolving = false
    }

    if (primaryAppInfo == null) {
        AppProfileUnresolved(resolving = resolving, uid = uid)
        return
    }

    val packageName = primaryAppInfo.profileKey
    val sharedUserId = remember(uid) { resolveSharedUserId(appGroup) }

    val initialProfile = remember(uid, packageName, primaryAppInfo.special) {
        loadInitialProfile(packageName, uid, primaryAppInfo.special)
    }
    var profile by rememberSaveable(uid, packageName) {
        mutableStateOf(initialProfile)
    }

    val failToUpdateAppProfile = stringResource(R.string.failed_to_update_app_profile).format(primaryAppInfo.label)
    val failToUpdateSepolicy = stringResource(R.string.failed_to_update_sepolicy).format(primaryAppInfo.label)
    val suNotAllowed = stringResource(R.string.su_not_allowed).format(primaryAppInfo.label)

    fun showMessage(message: String) {
        showProfileMessage(scope, uiMode, snackbarHost, context, message)
    }

    var temporaryEnabled by rememberSaveable(uid) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(uid) {
        temporaryEnabled = TemporaryRoot.status(uid) in listOf("timed", "boot")
        while (true) {
            delay(1000.milliseconds)
            if (!saving && profile.allowSu) {
                val current = Natives.getAppProfile(packageName, uid)
                if (!current.allowSu) {
                    profile = current
                    temporaryEnabled = false
                    viewModel.loadAppList()
                }
            }
        }
    }

    val editSession = AppProfileEditSession(
        uid = uid,
        packageName = packageName,
        special = primaryAppInfo.special,
        failure = failToUpdateAppProfile,
        sepolicyFailure = failToUpdateSepolicy,
        suNotAllowed = suNotAllowed,
        showMessage = { message -> showMessage(message) },
        onProfileChanged = { updated -> profile = updated },
        onTemporaryRootChanged = { enabled -> temporaryEnabled = enabled },
        onReloadApps = { viewModel.loadAppList() },
        onSavingChanged = { value -> saving = value },
    )

    fun saveProfile(updatedProfile: Natives.Profile, seconds: Long? = null, updateLease: Boolean = false, selectTemporary: Boolean = false) {
        // Single funnel for every su write on this screen (grant, revoke, temporary lease). The
        // gate runs before the saving flag so a refused write leaves no half-applied state.
        if (blockMutation(context)) return
        if (saving) return
        scope.saveAppProfileEdit(editSession, profile, updatedProfile, seconds, updateLease, selectTemporary)
    }

    val state = buildAppProfileUiState(
        uid = uid,
        packageName = packageName,
        profile = profile,
        appGroup = appGroup,
        sharedUserId = sharedUserId,
        temporaryRoot = temporaryEnabled,
    )

    val actions = buildAppProfileActions(
        navigator = navigator,
        profile = profile,
        temporaryEnabled = temporaryEnabled,
        saveProfile = { target, seconds, updateLease, selectTemporary ->
            saveProfile(target, seconds, updateLease, selectTemporary)
        },
        onTemporaryRootChanged = { enabled -> temporaryEnabled = enabled },
    )

    when (uiMode) {
        UiMode.Miuix -> AppProfileScreenMiuix(
            state = state,
            actions = actions,
        )

        UiMode.Material -> AppProfileScreenMaterial(
            state = state,
            actions = actions,
            snackBarHost = snackbarHost,
        )
    }
}
