package com.sukisu.hui.ui.screen.install

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.dropUnlessResumed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.sukisu.hui.R
import com.sukisu.hui.data.kernel.BundledKernels
import com.sukisu.hui.getKernelVersion
import com.sukisu.hui.ui.LocalUiMode
import com.sukisu.hui.ui.UiMode
import com.sukisu.hui.ui.component.dialog.ConfirmDialogHandle
import com.sukisu.hui.ui.component.dialog.ConfirmResult
import com.sukisu.hui.ui.component.dialog.DownloadDialog
import com.sukisu.hui.ui.component.dialog.rememberConfirmDialog
import com.sukisu.hui.ui.component.dialog.rememberLoadingDialog
import com.sukisu.hui.ui.kernelFlash.AnyKernel3State
import com.sukisu.hui.ui.kernelFlash.KpmPatchOption
import com.sukisu.hui.ui.kernelFlash.component.SlotSelectionDialog
import com.sukisu.hui.ui.kernelFlash.rememberAnyKernel3State
import com.sukisu.hui.ui.navigation3.LocalNavigator
import com.sukisu.hui.ui.navigation3.Navigator
import com.sukisu.hui.ui.navigation3.Route
import com.sukisu.hui.ui.screen.flash.FlashIt
import com.sukisu.hui.ui.util.LkmSelection
import com.sukisu.hui.ui.util.getAvailablePartitions
import com.sukisu.hui.ui.util.getDefaultPartition
import com.sukisu.hui.ui.util.getSlotSuffix
import com.sukisu.hui.ui.util.huiInstallHelper
import com.sukisu.hui.ui.util.isAbDevice

import com.sukisu.hui.ui.util.probeRemoteBootPartitions
import com.topjohnwu.superuser.Shell
import top.yukonga.miuix.kmp.basic.SnackbarHostState as MiuixSnackbarHostState

/**
 * State plumbing of the install screen.
 *
 * [InstallScreen] used to hoist four hundred lines of state, effects and launchers inline. Every
 * piece below owns one cohesive slice of that wiring and hands its result back as plain data, so
 * the screen itself only decides which twin to render. Nothing here renders; the twins stay the
 * only place layout lives.
 */

/** Everything the install screen renders, produced once per composition. */
internal class InstallScreenBinding(
    val state: InstallUiState,
    val actions: InstallScreenActions,
    val snackbarHost: SnackbarHostState,
    val miuixSnackbarHost: MiuixSnackbarHostState,
)

/** Every field the user can edit, plus the one-shot auto-fill bookkeeping for the block list. */
private class InstallFormState(
    val installMethodState: MutableState<InstallMethod?>,
    val downloadDialogShown: MutableState<Boolean>,
    val remotePartitions: MutableState<List<String>>,
    val remotePartitionSelectionIndex: MutableState<Int>,
    val lkmSelection: MutableState<LkmSelection>,
    val partitionSelectionIndex: MutableState<Int>,
    val hasCustomSelected: MutableState<Boolean>,
    val kpmPatchOption: MutableState<KpmPatchOption>,
    val kpmBootExpanded: MutableState<Boolean>,
    val kpmBootUri: MutableState<Uri?>,
)

@Composable
private fun rememberInstallFormState(): InstallFormState {
    return InstallFormState(
        installMethodState = rememberSaveable { mutableStateOf<InstallMethod?>(null) },
        downloadDialogShown = rememberSaveable { mutableStateOf(false) },
        remotePartitions = rememberSaveable { mutableStateOf(emptyList<String>()) },
        remotePartitionSelectionIndex = rememberSaveable { mutableIntStateOf(0) },
        lkmSelection = rememberSaveable { mutableStateOf<LkmSelection>(LkmSelection.KmiNone) },
        partitionSelectionIndex = rememberSaveable { mutableIntStateOf(0) },
        hasCustomSelected = rememberSaveable { mutableStateOf(false) },
        kpmPatchOption = rememberSaveable { mutableStateOf(KpmPatchOption.FOLLOW_KERNEL) },
        kpmBootExpanded = rememberSaveable { mutableStateOf(false) },
        kpmBootUri = rememberSaveable { mutableStateOf<Uri?>(null) },
    )
}

/** Device facts the screen cannot change, plus the partition list they derive from. */
private class InstallProfile(
    val currentKmi: String,
    val partitions: List<String>,
    val defaultPartition: String,
    val rootAvailable: Boolean,
    val rootProbeFailed: Boolean,
    val isAb: Boolean,
    val isGki: Boolean,
    val slotSuffix: String,
    val defaultIndex: Int,
    val canPatchKpm: Boolean,
)

@Composable
private fun rememberInstallProfile(installMethod: InstallMethod?, helperAvailable: Boolean): InstallProfile {
    val deviceMode = (installMethod is InstallMethod.DirectInstall && helperAvailable) ||
        installMethod is InstallMethod.HorizonKernel
    val rootGranted by produceState<Boolean?>(initialValue = null, deviceMode) {
        value = if (deviceMode) hasFreshRoot() else null
    }
    val hasRoot = deviceMode && rootGranted == true
    val currentKmi = remember { BundledKernels.runningKmi() }
    val partitions by produceState(initialValue = emptyList<String>(), hasRoot) {
        value = if (hasRoot) getAvailablePartitions().filter(::isDirectInstallPartition) else emptyList()
    }
    val defaultPartition by produceState(initialValue = "", hasRoot) { value = if (hasRoot) getDefaultPartition() else "" }
    val isAb by produceState(initialValue = false, hasRoot) { value = hasRoot && isAbDevice() }
    val isGki by produceState(initialValue = false) { value = getKernelVersion().isGKI() }

    val slotSuffix by produceState(initialValue = "", hasRoot) {
        value = if (hasRoot) getSlotSuffix(false) else ""
    }
    val defaultIndex = remember(partitions, defaultPartition) {
        partitions.indexOf(defaultPartition).coerceAtLeast(0)
    }

    return InstallProfile(
        currentKmi = currentKmi,
        partitions = partitions,
        defaultPartition = defaultPartition,
        rootAvailable = hasRoot,
        rootProbeFailed = deviceMode && rootGranted == false,
        isAb = isAb,
        isGki = isGki,
        slotSuffix = slotSuffix,
        defaultIndex = defaultIndex,
        canPatchKpm = Build.SUPPORTED_ABIS.contains("arm64-v8a"),
    )
}

private suspend fun hasFreshRoot(): Boolean = withContext(Dispatchers.IO) {
    runCatching { Shell.Builder.create().build("su").use { it.isRoot } }.getOrDefault(false)
}

@Composable
private fun rememberPartitionLabels(
    partitions: List<String>,
    defaultPartition: String,
): List<String> = remember(partitions, defaultPartition) {
    partitions.map { name -> if (defaultPartition == name) "$name (default)" else name }
}

/** Keeps the partition selection on a valid index as the partition list arrives. */
@Composable
private fun SyncPartitionSelectionEffect(form: InstallFormState, profile: InstallProfile) {
    LaunchedEffect(profile.partitions, profile.defaultIndex, form.hasCustomSelected.value) {
        if (profile.partitions.isEmpty()) return@LaunchedEffect
        if (!form.hasCustomSelected.value) {
            form.partitionSelectionIndex.value =
                profile.defaultIndex.coerceIn(0, profile.partitions.lastIndex)
        } else if (form.partitionSelectionIndex.value > profile.partitions.lastIndex) {
            form.partitionSelectionIndex.value = profile.partitions.lastIndex
        }
    }
}

/** The three user-facing strings that also key the install-method list. */
private class InstallStrings(
    val selectFileTip: String,
    val downloadFileMsg: String,
    val horizonKernelSummary: String,
)

@Composable
private fun rememberInstallStrings(): InstallStrings = InstallStrings(
    selectFileTip = stringResource(R.string.install_offline_summary),
    downloadFileMsg = stringResource(id = R.string.download_dialog_msg),
    horizonKernelSummary = stringResource(R.string.horizon_kernel_summary),
)

@Composable
private fun rememberInstallMethodOptions(
    profile: InstallProfile,
    strings: InstallStrings,
): List<InstallMethod> = remember(
    profile.isGki,
    strings.selectFileTip,
    strings.downloadFileMsg,
    strings.horizonKernelSummary,
) {
    buildList<InstallMethod> {
        add(InstallMethod.SelectFile(summary = strings.selectFileTip))
        if (profile.isGki) {
            add(InstallMethod.DownloadFile(summary = strings.downloadFileMsg))
            add(InstallMethod.DirectInstall)
        }
        add(InstallMethod.HorizonKernel(summary = strings.horizonKernelSummary))
    }
}

/** The pickers the screen can open, created once per composition. */
private class InstallLaunchers(
    val lkm: ActivityResultLauncher<Intent>,
    val image: ActivityResultLauncher<Intent>,
    val kpmBoot: ActivityResultLauncher<Intent>,
)

@Composable
private fun rememberInstallLaunchers(
    form: InstallFormState,
    anyKernel3: AnyKernel3State,
    strings: InstallStrings,
    context: Context,
    resources: Resources,
    showMessage: (String) -> Unit,
): InstallLaunchers {
    val lkm = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { uri ->
                if (isKoFile(context, uri)) {
                    form.lkmSelection.value = LkmSelection.LkmUri(uri)
                } else {
                    form.lkmSelection.value = LkmSelection.KmiNone
                    showMessage(resources.getString(R.string.install_only_support_ko_file))
                }
            }
        }
    }

    val image = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = result.data?.data
        if (result.resultCode != Activity.RESULT_OK || uri == null) {
            form.installMethodState.value = null
            return@rememberLauncherForActivityResult
        }
        val option = when (form.installMethodState.value) {
            is InstallMethod.SelectFile -> InstallMethod.SelectFile(uri, summary = strings.selectFileTip)
            is InstallMethod.HorizonKernel -> InstallMethod.HorizonKernel(uri, summary = strings.horizonKernelSummary)
            else -> null
        }
        option?.let { opt ->
            form.installMethodState.value = opt
            // 对于 HorizonKernel，需要触发 AnyKernel3 流程（槽位选择和 KPM 修补）
            if (opt is InstallMethod.HorizonKernel) {
                anyKernel3.onHorizonKernelSelected(opt)
            }
        }
    }

    val kpmBoot = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { uri ->
                form.kpmBootUri.value = uri
            }
        }
    }

    return InstallLaunchers(lkm = lkm, image = image, kpmBoot = kpmBoot)
}

private fun imagePickerIntent(): Intent = Intent(Intent.ACTION_GET_CONTENT).apply {
    type = "application/*"
    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/octet-stream", "application/zip"))
}

private fun lkmPickerIntent(): Intent = Intent(Intent.ACTION_GET_CONTENT).apply {
    type = "application/octet-stream"
}

private fun kpmBootPickerIntent(): Intent = Intent(Intent.ACTION_GET_CONTENT).apply {
    type = "*/*"
    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/octet-stream", "application/x-boot-img"))
}

@Composable
private fun InstallDownloadDialog(
    form: InstallFormState,
    profile: InstallProfile,
    strings: InstallStrings,
    scope: CoroutineScope,
    resources: Resources,
    showMessage: (String) -> Unit,
) {
    val loadingDialog = rememberLoadingDialog()
    var probeJob by remember { mutableStateOf<Job?>(null) }

    DownloadDialog(
        show = form.downloadDialogShown.value,
        onConfirm = { url ->
            form.downloadDialogShown.value = false
            probeJob?.cancel()
            probeJob = scope.launch {
                try {
                    loadingDialog.showLoading()
                    val result = probeRemoteBootPartitions(url)
                    if (result.partitions.isEmpty()) {
                        showMessage(resources.getString(R.string.download_no_boot_partition))
                    } else {
                        val defaultIdx = result.partitions.indexOf(profile.defaultPartition).coerceAtLeast(0)
                        form.remotePartitions.value = result.partitions
                        form.remotePartitionSelectionIndex.value = defaultIdx
                        form.installMethodState.value = InstallMethod.DownloadFile(
                            url = url,
                            partition = result.partitions[defaultIdx],
                            summary = strings.downloadFileMsg,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    showMessage(
                        resources.getString(R.string.download_probe_failed, e.message ?: "")
                    )
                } finally {
                    loadingDialog.hide()
                }
            }
        },
        onDismiss = { form.downloadDialogShown.value = false }
    )
}

@Composable
private fun InstallSlotDialog(anyKernel3: AnyKernel3State, isAb: Boolean) {
    if (anyKernel3.showSlotSelectionDialog && isAb) {
        SlotSelectionDialog(
            show = true,
            onDismiss = { anyKernel3.onDismissSlotDialog() },
            onSlotSelected = { slot ->
                anyKernel3.onSlotSelected(slot)
            }
        )
    }
}

private fun installMessageSender(
    uiMode: UiMode,
    scope: CoroutineScope,
    snackbarHost: SnackbarHostState,
    miuixSnackbarHost: MiuixSnackbarHostState,
): (String) -> Unit = { message ->
    scope.launch {
        if (uiMode == UiMode.Material) {
            snackbarHost.showSnackbar(message)
        } else {
            miuixSnackbarHost.showSnackbar(message)
        }
    }
}

private suspend fun performInstall(
    form: InstallFormState,
    profile: InstallProfile,
    context: Context,
    resources: Resources,
    showMessage: (String) -> Unit,
    navigator: Navigator,
    confirmDialog: ConfirmDialogHandle,
) {
    val method = form.installMethodState.value
    val kpmPatchOption = form.kpmPatchOption.value
    val kpmBootUri = form.kpmBootUri.value

    when (method) {
        null -> {
            val image = kpmBootUri ?: return
            if (!profile.canPatchKpm || !kpmPatchOption.enabled) return
            if (!withContext(Dispatchers.IO) { isReadableBootImage(context, image) }) {
                showMessage(resources.getString(R.string.kpm_image_file_not_found))
                return
            }
            if (!hasFreshRoot()) {
                showMessage(resources.getString(R.string.root_required))
                return
            }
            navigator.push(Route.Flash(FlashIt.PatchKpmBoot(boot = image, undo = kpmPatchOption.undo)))
        }
        is InstallMethod.SelectFile -> {
            val image = method.uri ?: return
            if (huiInstallHelper(context) == null) {
                showMessage(resources.getString(R.string.install_offline_helper_unavailable))
                return
            }
            val module = form.lkmSelection.value as? LkmSelection.LkmUri
            if (module == null || !withContext(Dispatchers.IO) {
                    BundledKernels.isTrustedExtractedModule(context, module.uri)
                }
            ) {
                showMessage(resources.getString(R.string.install_trusted_module_required))
                return
            }
            if (!withContext(Dispatchers.IO) { isReadableBootImage(context, image) }) {
                showMessage(resources.getString(R.string.install_image_unreadable))
                return
            }
            if (form.installMethodState.value == method) {
                navigator.push(Route.Flash(FlashIt.PatchLocalImage(boot = image, lkm = module)))
            }
        }
        InstallMethod.DirectInstallToInactiveSlot -> return
        InstallMethod.DirectInstall -> {
            if (huiInstallHelper(context) == null) {
                showMessage(resources.getString(R.string.install_offline_helper_unavailable))
                return
            }
            if (!profile.rootAvailable) {
                showMessage(resources.getString(R.string.root_required))
                return
            }
            val partition = profile.partitions.getOrNull(form.partitionSelectionIndex.value)
                ?.takeIf(::isDirectInstallPartition) ?: return
            val module = withContext(Dispatchers.IO) {
                val entry = BundledKernels.matchExact(context, profile.currentKmi)
                entry?.let { BundledKernels.extract(context, it) }?.let(Uri::fromFile)
                    ?.takeIf { BundledKernels.isCompatibleExtractedModule(context, it, profile.currentKmi) }
            }
            if (module == null) {
                showMessage(resources.getString(R.string.install_trusted_module_required))
                return
            }
            if (form.installMethodState.value != method) return
            navigator.push(
                Route.Flash(
                    FlashIt.FlashBoot(
                        boot = null,
                        kpmEnabled = false,
                        kpmUndo = false,
                        kpmBoot = null,
                        lkm = LkmSelection.LkmUri(module),
                        ota = false,
                        partition = partition,
                        allowShell = false,
                        enableAdb = false,
                        backup = true,
                        blockModules = "",
                        spoofRelease = "",
                        spoofVersion = "",
                    )
                )
            )
        }
        is InstallMethod.HorizonKernel -> {
            val uri = method.uri ?: return
            val result = confirmDialog.awaitConfirm(
                title = resources.getString(method.label),
                content = resources.getString(R.string.horizon_kernel_summary),
            )
            if (result != ConfirmResult.Confirmed || form.installMethodState.value != method) return
            if (!hasFreshRoot()) {
                showMessage(resources.getString(R.string.root_required))
                return
            }
            navigator.push(
                Route.KernelFlash(
                    kernelUri = uri,
                    selectedSlot = method.slot,
                    kpmPatchEnabled = false,
                    kpmUndoPatch = false,
                )
            )
        }

        is InstallMethod.DownloadFile -> {
            val url = method.url ?: return
            val partition = method.partition?.takeIf(::isSafeInstallPartition) ?: return
            if (url.isBlank() || !hasFreshRoot()) {
                showMessage(resources.getString(R.string.root_required))
                return
            }
            navigator.push(
                Route.Flash(
                    FlashIt.DownloadBoot(
                        url = url,
                        partition = partition,
                        kpmEnabled = false,
                        kpmUndo = false,
                        kpmBoot = null,
                        lkm = form.lkmSelection.value,
                        allowShell = false,
                        enableAdb = false,
                        backup = false,
                        blockModules = "",
                        spoofRelease = "",
                        spoofVersion = "",
                    )
                )
            )
        }
    }
}

/**
 * Builds every callback the twins fire. Kept as a single list so an action cannot be wired into
 * one twin and forgotten in the other.
 */
private fun installActions(
    form: InstallFormState,
    launchers: InstallLaunchers,
    anyKernel3: AnyKernel3State,
    onBack: () -> Unit,
    onUseBundledLkm: () -> Unit,
    onSelectBundledLkm: (BundledKernels.Entry) -> Unit,
    onPatchHelperUnavailable: () -> Unit,
    offlinePatchAvailable: Boolean,
    install: () -> Unit,
): InstallScreenActions = InstallScreenActions(
    onBack = onBack,
    onDownloadFile = { form.downloadDialogShown.value = true },
    onSelectMethod = { method ->
        when {
            method is InstallMethod.DirectInstall && !offlinePatchAvailable -> onPatchHelperUnavailable()
            method is InstallMethod.DirectInstallToInactiveSlot -> Unit
            method is InstallMethod.HorizonKernel && method.uri != null -> anyKernel3.onHorizonKernelSelected(method)
            else -> form.installMethodState.value = method
        }
    },
    onSelectBootImage = { method ->
        if (method is InstallMethod.SelectFile && !offlinePatchAvailable) {
            onPatchHelperUnavailable()
        } else {
            form.installMethodState.value = method
            launchers.image.launch(imagePickerIntent())
        }
    },
    onUploadLkm = { launchers.lkm.launch(lkmPickerIntent()) },
    onUseBundledLkm = onUseBundledLkm,
    onSelectBundledLkm = onSelectBundledLkm,
    onClearLkm = { form.lkmSelection.value = LkmSelection.KmiNone },
    onSelectPartition = { index ->
        form.hasCustomSelected.value = true
        val method = form.installMethodState.value
        if (method is InstallMethod.DownloadFile) {
            form.remotePartitionSelectionIndex.value = index
            form.installMethodState.value =
                method.copy(partition = form.remotePartitions.value.getOrNull(index))
        } else {
            form.partitionSelectionIndex.value = index
        }
    },
    onNext = install,
    onPatchKpmFile = { launchers.kpmBoot.launch(kpmBootPickerIntent()) },
    onKpmOptionChange = { form.kpmPatchOption.value = it },
    onToggleKpmBoot = { form.kpmBootExpanded.value = !form.kpmBootExpanded.value },
    onClearKpmBoot = { form.kpmBootUri.value = null },
    onHorizonKernelSelected = { method -> anyKernel3.onHorizonKernelSelected(method) },
    onReopenSlotDialog = { method -> anyKernel3.onReopenSlotDialog(method) },
)

private fun installUiState(
    form: InstallFormState,
    profile: InstallProfile,
    displayPartitions: List<String>,
    remoteDisplayPartitions: List<String>,
    installMethodOptions: List<InstallMethod>,
    bundledKernels: List<BundledKernels.Entry>,
    recommendedBundledKernelPath: String?,
    offlinePatchAvailable: Boolean,
): InstallUiState = InstallUiState(
    installMethod = form.installMethodState.value,
    lkmSelection = form.lkmSelection.value,
    bundledKernels = bundledKernels,
    recommendedBundledKernelPath = recommendedBundledKernelPath,
    partitionSelectionIndex = form.partitionSelectionIndex.value,
    displayPartitions = displayPartitions,
    remotePartitionSelectionIndex = form.remotePartitionSelectionIndex.value,
    remoteDisplayPartitions = remoteDisplayPartitions,
    currentKmi = profile.currentKmi,
    isAb = profile.isAb,
    isGki = profile.isGki,
    slotSuffix = profile.slotSuffix,
    installMethodOptions = installMethodOptions,
    canSelectPartition = form.installMethodState.value is InstallMethod.DirectInstall ||
        form.installMethodState.value is InstallMethod.DownloadFile,
    kpmPatchOption = form.kpmPatchOption.value,
    kpmBootExpanded = form.kpmBootExpanded.value,
    kpmBootUri = form.kpmBootUri.value,
    canPatchKpm = profile.canPatchKpm && form.installMethodState.value == null,
    deviceInstallReady = offlinePatchAvailable && profile.rootAvailable && profile.currentKmi.isNotBlank() &&
        isDirectInstallPartition(profile.partitions.getOrNull(form.partitionSelectionIndex.value)),
    offlinePatchAvailable = offlinePatchAvailable,
)

@Composable
internal fun rememberInstallScreenBinding(preselectedKernelUri: Uri?): InstallScreenBinding {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val confirmDialog = rememberConfirmDialog()
    val snackbarHost = remember { SnackbarHostState() }
    val miuixSnackbarHost = remember { MiuixSnackbarHostState() }
    val showMessage = installMessageSender(LocalUiMode.current, scope, snackbarHost, miuixSnackbarHost)

    val form = rememberInstallFormState()
    val offlinePatchAvailable = remember(context) { huiInstallHelper(context) != null }
    val profile = rememberInstallProfile(form.installMethodState.value, offlinePatchAvailable)
    LaunchedEffect(profile.rootProbeFailed) {
        if (profile.rootProbeFailed) showMessage(resources.getString(R.string.root_required))
    }
    val strings = rememberInstallStrings()
    val displayPartitions = rememberPartitionLabels(profile.partitions, profile.defaultPartition)
    val remoteDisplayPartitions =
        rememberPartitionLabels(form.remotePartitions.value, profile.defaultPartition)
    SyncPartitionSelectionEffect(form, profile)
    val methodOptions = rememberInstallMethodOptions(profile, strings)

    val anyKernel3 = rememberAnyKernel3State(
        installMethodState = form.installMethodState,
        preselectedKernelUri = preselectedKernelUri?.toString(),
        horizonKernelSummary = strings.horizonKernelSummary,
        isAbDevice = profile.isAb,
    )
    val launchers = rememberInstallLaunchers(
        form = form,
        anyKernel3 = anyKernel3,
        strings = strings,
        context = context,
        resources = resources,
        showMessage = showMessage,
    )
    InstallSlotDialog(anyKernel3, profile.isAb)
    InstallDownloadDialog(form, profile, strings, scope, resources, showMessage)

    val trustedKernels by produceState(emptyList<BundledKernels.Entry>(), context, offlinePatchAvailable) {
        value = if (offlinePatchAvailable) withContext(Dispatchers.IO) {
            BundledKernels.list(context).filter { BundledKernels.matchExact(context, it.kmi) == it }
        } else emptyList()
    }
    val recommended = trustedKernels.firstOrNull { it.kmi == profile.currentKmi }
    val bundledKernels = trustedKernels.sortedByDescending { it.assetPath == recommended?.assetPath }
    val selectBundledLkm: (BundledKernels.Entry) -> Unit = { entry ->
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                BundledKernels.extract(context, entry)?.takeIf {
                    BundledKernels.isTrustedExtractedModule(context, Uri.fromFile(it))
                }
            }
            if (file == null) {
                showMessage(resources.getString(R.string.install_bundled_lkm_failed))
            } else {
                form.lkmSelection.value = LkmSelection.LkmUri(Uri.fromFile(file))
                showMessage(resources.getString(R.string.install_bundled_lkm_ready, entry.kmi))
            }
        }
    }
    val useBundledLkm: () -> Unit = {
        val entry = recommended
        if (entry == null) {
            showMessage(resources.getString(R.string.install_bundled_lkm_missing))
        } else {
            selectBundledLkm(entry)
        }
    }

    var installJob by remember { mutableStateOf<Job?>(null) }
    val install: () -> Unit = {
        if (installJob?.isActive != true) {
            installJob = scope.launch {
                performInstall(form, profile, context, resources, showMessage, navigator, confirmDialog)
            }
        }
    }

    val state = installUiState(
        form = form,
        profile = profile,
        displayPartitions = displayPartitions,
        remoteDisplayPartitions = remoteDisplayPartitions,
        installMethodOptions = methodOptions,
        bundledKernels = bundledKernels,
        recommendedBundledKernelPath = recommended?.assetPath,
        offlinePatchAvailable = offlinePatchAvailable,
    )
    val actions = installActions(
        form = form,
        launchers = launchers,
        anyKernel3 = anyKernel3,
        onBack = dropUnlessResumed { navigator.pop() },
        onUseBundledLkm = useBundledLkm,
        onSelectBundledLkm = selectBundledLkm,
        onPatchHelperUnavailable = { showMessage(resources.getString(R.string.install_offline_helper_unavailable)) },
        offlinePatchAvailable = offlinePatchAvailable,
        install = install,
    )

    return InstallScreenBinding(
        state = state,
        actions = actions,
        snackbarHost = snackbarHost,
        miuixSnackbarHost = miuixSnackbarHost,
    )
}
