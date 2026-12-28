package com.sukisu.hui.ui.screen.flash

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.sukisu.hui.R
import com.sukisu.hui.data.repository.isSoftRebootPreferred
import com.sukisu.hui.hotops.TaskCenterRegistry
import com.sukisu.hui.hotops.TaskKind
import com.sukisu.hui.hotops.TaskRisk
import com.sukisu.hui.ui.LocalUiMode
import com.sukisu.hui.ui.UiMode
import com.sukisu.hui.ui.navigation3.LocalNavigator
import com.sukisu.hui.ui.theme.MaterialExpressivePalette
import com.sukisu.hui.ui.util.reboot
import java.io.File
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun FlashScreen(flashIt: FlashIt, onBackEnabledChange: (Boolean) -> Unit) {
    if (flashIt is FlashIt.PatchLocalImage) {
        MaterialExpressivePalette { OfflineImagePatchScreen(flashIt, onBackEnabledChange) }
        return
    }

    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val taskCenter = remember(context) {
        TaskCenterRegistry.forFile(File(context.filesDir, "tasks/operations.json"))
    }
    var text by rememberSaveable { mutableStateOf("") }
    val logContent = remember { StringBuilder() }
    var showRebootAction by rememberSaveable { mutableStateOf(false) }
    var flashingStatus by rememberSaveable { mutableStateOf(FlashingStatus.FLASHING) }
    var actionInProgress by rememberSaveable { mutableStateOf(false) }
    val directInstall = flashIt as? FlashIt.FlashBoot
    var directConfirmed by remember(flashIt) { mutableStateOf(false) }
    // Soft reboot keeps the jailbreak and still applies modules
    val softReboot = flashIt is FlashIt.FlashModules && isSoftRebootPreferred()
    var flashingEnabled by rememberSaveable {
        mutableStateOf(directInstall == null && flashIt !is FlashIt.FlashModules)
    }
    val uiMode = LocalUiMode.current
    val snackbarHost = remember { SnackbarHostState() }
    val awaitingDirectConfirmation = directInstall != null && !directConfirmed &&
        flashingStatus == FlashingStatus.FLASHING && text.isEmpty()
    val backEnabled = awaitingDirectConfirmation || flashingStatus != FlashingStatus.FLASHING

    LaunchedEffect(directInstall) {
        if (directInstall != null && !directConfirmed && text.isNotEmpty() && flashingStatus == FlashingStatus.FLASHING) {
            text += "\n" + context.getString(R.string.install_direct_result_unknown)
            showRebootAction = false
            flashingStatus = FlashingStatus.FAILED
        }
    }

    SideEffect { onBackEnabledChange(backEnabled) }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = !backEnabled,
        onBackCompleted = {},
    )

    fun showMessage(message: String) {
        scope.launch {
            if (uiMode == UiMode.Material) {
                snackbarHost.showSnackbar(message)
            } else {
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(flashIt) {
        if (flashIt is FlashIt.FlashModules) {
            val result = preflightModules(context, flashIt.uris)
            result.fold(
                onSuccess = { notices ->
                    notices.forEach { logContent.append("Preflight: ").append(it).append('\n') }
                    flashingEnabled = true
                },
                onFailure = { error ->
                    text = "Module preflight failed.\n${error.message ?: error.javaClass.simpleName}\n"
                    flashingStatus = FlashingStatus.FAILED
                    runCatching {
                        val task = taskCenter.start(
                            kind = TaskKind.INSTALL_MODULE,
                            title = "模块刷入安全预检",
                            risk = TaskRisk.HIGH,
                        )
                        taskCenter.fail(task.id, "安全预检未通过：${error.message ?: error.javaClass.simpleName}")
                    }
                },
            )
        }
    }

    FlashEffect(
        flashIt = flashIt,
        taskCenter = taskCenter,
        text = text,
        logContent = logContent,
        onTextUpdate = { text = it },
        onShowRebootChange = { showRebootAction = it },
        onFlashingStatusChange = { flashingStatus = it },
        enabled = if (directInstall != null) directConfirmed else flashingEnabled,
    )

    LaunchedEffect(flashingStatus, flashIt) {
        if (flashingStatus == FlashingStatus.SUCCESS && flashIt is FlashIt.FlashModules) {
            val intent = activity?.intent
            val isFromExternalIntent = intent?.action?.let { action ->
                action == Intent.ACTION_VIEW ||
                        action == Intent.ACTION_SEND ||
                        action == Intent.ACTION_SEND_MULTIPLE
            } ?: false

            if (isFromExternalIntent) {
                delay(1000.milliseconds)
                activity.finish()
            }
        }
    }

    val state = FlashUiState(
        text = text,
        showRebootAction = showRebootAction,
        flashingStatus = flashingStatus,
        showJailbreakWarning = false,
        rebootLabelRes = if (softReboot) R.string.reboot_soft else R.string.reboot,
        actionInProgress = actionInProgress,
    )
    val actions = FlashScreenActions(
        onBack = dropUnlessResumed { if (backEnabled) navigator.pop() },
        onSaveLog = saveLog(logContent, scope) { showMessage(it) },
        onReboot = {
            actionInProgress = true
            scope.launch {
                withContext(Dispatchers.IO) {
                    reboot(if (softReboot) "soft_reboot" else "")
                }
            }
        },
        onClose = dropUnlessResumed { navigator.pop() },
        onConfirmJailbreakWarning = { flashingEnabled = true },
        onDismissJailbreakWarning = dropUnlessResumed { navigator.pop() },
    )

    when (LocalUiMode.current) {
        UiMode.Miuix -> FlashScreenMiuix(state, actions)
        UiMode.Material -> FlashScreenMaterial(state, actions, snackbarHost)
    }
    if (awaitingDirectConfirmation) {
        MaterialExpressivePalette {
            AlertDialog(
                onDismissRequest = { navigator.pop() },
                title = { Text(stringResource(R.string.install_direct_title)) },
                text = { Text(stringResource(R.string.install_direct_confirm, directInstall.partition.orEmpty())) },
                confirmButton = {
                    TextButton(onClick = { directConfirmed = true }) { Text(stringResource(R.string.install)) }
                },
                dismissButton = {
                    TextButton(onClick = { navigator.pop() }) { Text(stringResource(android.R.string.cancel)) }
                },
            )
        }
    }
}
