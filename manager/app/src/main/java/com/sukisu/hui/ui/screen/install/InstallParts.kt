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
import com.sukisu.hui.ui.component.choosekmidialog.ChooseKmiDialog
import com.sukisu.hui.ui.component.dialog.DownloadDialog
import com.sukisu.hui.ui.component.dialog.rememberLoadingDialog
import com.sukisu.hui.ui.kernelFlash.AnyKernel3State
import com.sukisu.hui.ui.kernelFlash.KpmPatchOption
import com.sukisu.hui.ui.kernelFlash.component.SlotSelectionDialog
import com.sukisu.hui.ui.kernelFlash.rememberAnyKernel3State
import com.sukisu.hui.ui.navigation3.LocalNavigator
import com.sukisu.hui.ui.navigation3.Navigator
import com.sukisu.hui.ui.navigation3.Route
import com.sukisu.hui.ui.screen.flash.FlashIt
import com.sukisu.hui.ui.screen.susfs.util.SuSFSManager
import com.sukisu.hui.ui.util.BootConfig
import com.sukisu.hui.ui.util.LkmSelection
import com.sukisu.hui.ui.util.getAvailablePartitions
import com.sukisu.hui.ui.util.getBootConfig
import com.sukisu.hui.ui.util.getCurrentKmi
import com.sukisu.hui.ui.util.getDefaultPartition
import com.sukisu.hui.ui.util.getLoadedBlockableModules
import com.sukisu.hui.ui.util.getSlotSuffix
import com.sukisu.hui.ui.util.isAbDevice
import com.sukisu.hui.ui.util.isBlockModulesValid

import com.sukisu.hui.ui.util.probeRemoteBootPartitions
import com.sukisu.hui.ui.util.rootAvailable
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
    val showChooseKmiDialog: MutableState<Boolean>,
    val advancedOptionsShown: MutableState<Boolean>,
    val allowShell: MutableState<Boolean>,
    val enableAdb: MutableState<Boolean>,
    val forceBackup: MutableState<Boolean>,
    val kpmPatchOption: MutableState<KpmPatchOption>,
    val kpmBootExpanded: MutableState<Boolean>,
    val kpmBootUri: MutableState<Uri?>,
    val blockModulesEnabled: MutableState<Boolean>,
    val blockModules: MutableState<String>,
    val blockModulesPrefilled: MutableState<Boolean>,
) {
    /**
     * Blocking a module the device needs can bootloop it, so nothing is blocked unless the user
     * explicitly opts in.
     */
    val effectiveBlockModules: String
        get() = if (blockModulesEnabled.value) blockModules.value else ""
}

@Composable
private fun rememberInstallFormState(): InstallFormState {
    val form = InstallFormState(
        installMethodState = rememberSaveable { mutableStateOf<InstallMethod?>(null) },
        downloadDialogShown = rememberSaveable { mutableStateOf(false) },
        remotePartitions = rememberSaveable { mutableStateOf(emptyList<String>()) },
        remotePartitionSelectionIndex = rememberSaveable { mutableIntStateOf(0) },
        lkmSelection = rememberSaveable { mutableStateOf<LkmSelection>(LkmSelection.KmiNone) },
        partitionSelectionIndex = rememberSaveable { mutableIntStateOf(0) },
        hasCustomSelected = rememberSaveable { mutableStateOf(false) },
        showChooseKmiDialog = rememberSaveable { mutableStateOf(false) },
        advancedOptionsShown = rememberSaveable { mutableStateOf(false) },
        allowShell = rememberSaveable { mutableStateOf(false) },
        enableAdb = rememberSaveable { mutableStateOf(false) },
        forceBackup = rememberSaveable { mutableStateOf(false) },
        kpmPatchOption = rememberSaveable { mutableStateOf(KpmPatchOption.FOLLOW_KERNEL) },
        kpmBootExpanded = rememberSaveable { mutableStateOf(false) },
        kpmBootUri = rememberSaveable { mutableStateOf<Uri?>(null) },
        blockModulesEnabled = rememberSaveable { mutableStateOf(false) },
        blockModules = rememberSaveable { mutableStateOf("") },
        blockModulesPrefilled = rememberSaveable { mutableStateOf(false) },
    )

    // Pre-fill the block list with the known anti-root modules actually loaded on this device,
    // once. It only takes effect once the user opts in.
    LaunchedEffect(Unit) {
        if (!form.blockModulesPrefilled.value) {
            form.blockModulesPrefilled.value = true
            val detected = getLoadedBlockableModules()
            if (detected.isNotEmpty() && form.blockModules.value.isBlank()) {
                form.blockModules.value = detected.joinToString(",")
            }
        }
    }

    return form
}

/** Device facts the screen cannot change, plus the partition list they derive from. */
private class InstallProfile(
    val currentKmi: String,
    val partitions: List<String>,
    val defaultPartition: String,
    val rootAvailable: Boolean,
    val isAb: Boolean,
    val isGki: Boolean,
    val slotSuffix: String,
    val isOta: Boolean,
    val defaultIndex: Int,
    val canPatchKpm: Boolean,
)

@Composable
private fun rememberInstallProfile(installMethod: InstallMethod?): InstallProfile {
    val currentKmi by produceState(initialValue = "") { value = getCurrentKmi() }
    val partitions by produceState(initialValue = emptyList<String>()) { value = getAvailablePartitions() }
    val defaultPartition by produceState(initialValue = "") { value = getDefaultPartition() }
    val hasRoot by produceState(initialValue = false) { value = rootAvailable() }
    val isAb by produceState(initialValue = false) { value = isAbDevice() }
    val isGki by produceState(initialValue = false) { value = getKernelVersion().isGKI() }

    val isOta = installMethod is InstallMethod.DirectInstallToInactiveSlot
    val slotSuffix by produceState(initialValue = "", isOta) { value = getSlotSuffix(isOta) }
    val defaultIndex = remember(partitions, defaultPartition) {
        partitions.indexOf(defaultPartition).coerceAtLeast(0)
    }

    return InstallProfile(
        currentKmi = currentKmi,
        partitions = partitions,
        defaultPartition = defaultPartition,
        rootAvailable = hasRoot,
        isAb = isAb,
        isGki = isGki,
        slotSuffix = slotSuffix,
        isOta = isOta,
        defaultIndex = defaultIndex,
        canPatchKpm = Build.SUPPORTED_ABIS.contains("arm64-v8a"),
    )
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

/** Kernel spoof fields; the kernel config stored in the boot image seeds them once. */
private class SpoofConfig(
    val enabled: Boolean,
    val release: String,
    val version: String,
    val onEnabledChange: (Boolean) -> Unit,
    val onReleaseChange: (String) -> Unit,
    val onVersionChange: (String) -> Unit,
) {
    val effectiveRelease: String get() = if (enabled) release else ""
    val effectiveVersion: String get() = if (enabled) version else ""
}

@Composable
private fun rememberSpoofConfig(rootAvailable: Boolean, scope: CoroutineScope): SpoofConfig {
    // Read the configuration from the boot image ksu_config
    val bootConfig by produceState(initialValue = BootConfig()) { value = getBootConfig() }
    var spoofEnabled by rememberSaveable { mutableStateOf(false) }
    var spoofRelease by rememberSaveable { mutableStateOf("") }
    var spoofVersion by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(bootConfig) {
        // Reading ksu_config is a shell round-trip. Do it here instead of in the
        // state initialiser so the first frame is not blocked on ksud.
        if (spoofRelease.isBlank()) spoofRelease = SuSFSManager.getKernelSpoofRelease()
        if (spoofVersion.isBlank()) spoofVersion = SuSFSManager.getKernelSpoofVersion()
        // boot 镜像里已有伪装配置时，默认打开开关，避免静默覆盖
        if (bootConfig.spoofRelease.isNotEmpty() || bootConfig.spoofVersion.isNotEmpty()) {
            spoofEnabled = true
        }
        spoofRelease = bootConfig.spoofRelease.ifEmpty { spoofRelease }
        spoofVersion = bootConfig.spoofVersion.ifEmpty { spoofVersion }
    }

    return SpoofConfig(
        enabled = spoofEnabled,
        release = spoofRelease,
        version = spoofVersion,
        onEnabledChange = { enabled ->
            spoofEnabled = enabled
            if (!enabled) {
                // 关闭开关时清空已填写的值
                spoofRelease = ""
                spoofVersion = ""
                if (rootAvailable) {
                    scope.launch {
                        runCatching {
                            SuSFSManager.saveUnameValue("default")
                            SuSFSManager.saveBuildTimeValue("default")
                        }
                    }
                }
            }
        },
        onReleaseChange = { release ->
            spoofRelease = release
            if (rootAvailable) {
                scope.launch {
                    runCatching {
                        SuSFSManager.saveUnameValue(release.trim().ifBlank { "default" })
                    }
                }
            }
        },
        onVersionChange = { version ->
            spoofVersion = version
            if (rootAvailable) {
                scope.launch {
                    runCatching {
                        SuSFSManager.saveBuildTimeValue(version.trim().ifBlank { "default" })
                    }
                }
            }
        },
    )
}

/** The three user-facing strings that also key the install-method list. */
private class InstallStrings(
    val selectFileTip: String,
    val downloadFileMsg: String,
    val horizonKernelSummary: String,
    val blockModulesInvalid: String,
)

@Composable
private fun rememberInstallStrings(defaultPartition: String): InstallStrings = InstallStrings(
    selectFileTip = stringResource(id = R.string.select_file_tip, defaultPartition),
    downloadFileMsg = stringResource(id = R.string.download_dialog_msg),
    horizonKernelSummary = stringResource(R.string.horizon_kernel_summary),
    blockModulesInvalid = stringResource(R.string.install_block_modules_invalid),
)

@Composable
private fun rememberInstallMethodOptions(
    profile: InstallProfile,
    strings: InstallStrings,
): List<InstallMethod> = remember(
    profile.rootAvailable,
    profile.isAb,
    profile.isGki,
    strings.selectFileTip,
    strings.downloadFileMsg,
    strings.horizonKernelSummary,
) {
    buildList<InstallMethod> {
        // LKM boot-image patching needs a GKI 5.10+ kernel. Pre-5.10 kernels cannot load the
        // bundled module, so only AnyKernel3 (kernel image replacement) is offered there.
        if (profile.isGki) {
            add(InstallMethod.SelectFile(summary = strings.selectFileTip))
            add(InstallMethod.DownloadFile(summary = strings.downloadFileMsg))
            if (profile.rootAvailable) {
                add(InstallMethod.DirectInstall)
                if (profile.isAb) add(InstallMethod.DirectInstallToInactiveSlot)
            }
        }
        if (profile.rootAvailable) {
            add(InstallMethod.HorizonKernel(summary = strings.horizonKernelSummary))
        }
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
private fun InstallChooseKmiDialog(form: InstallFormState, onInstall: () -> Unit) {
    ChooseKmiDialog(
        show = form.showChooseKmiDialog.value,
        onDismissRequest = { form.showChooseKmiDialog.value = false },
        onSelected = { kmi ->
            kmi?.let {
                form.lkmSelection.value = LkmSelection.KmiString(it)
                onInstall()
            }
        }
    )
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

/**
 * Runs the install decision: standalone KPM patch, block-list validation, then the matching
 * flash route. Kept out of the composable because every branch ends in navigation.
 */
private fun performInstall(
    form: InstallFormState,
    profile: InstallProfile,
    spoof: SpoofConfig,
    strings: InstallStrings,
    resources: Resources,
    showMessage: (String) -> Unit,
    navigator: Navigator,
) {
    val installMethod = form.installMethodState.value
    val kpmPatchOption = form.kpmPatchOption.value
    val kpmEnabled = kpmPatchOption.enabled
    val kpmUndo = kpmPatchOption.undo
    val kpmBootUri = form.kpmBootUri.value
    val isStandaloneKpm = installMethod == null && profile.canPatchKpm && kpmEnabled

    if (isStandaloneKpm) {
        navigator.push(Route.Flash(FlashIt.PatchKpmBoot(boot = kpmBootUri, undo = kpmUndo)))
        return
    }
    if (!isBlockModulesValid(form.effectiveBlockModules)) {
        showMessage(strings.blockModulesInvalid)
        return
    }

    // 只选了一个 .ko、没选安装方式：直接把它装进当前系统（LKM 直装）。
    // 之前这条分支根本不存在，选完内置模块按“下一步”什么都没发生。
    val method = installMethod
    if (method == null) {
        if (form.lkmSelection.value == LkmSelection.KmiNone) {
            showMessage(resources.getString(R.string.install_select_lkm_first))
            return
        }
        navigator.push(
            Route.Flash(
                FlashIt.FlashBoot(
                    boot = null,
                    kpmEnabled = false,
                    kpmUndo = false,
                    kpmBoot = null,
                    lkm = form.lkmSelection.value,
                    ota = false,
                    partition = profile.partitions.getOrNull(form.partitionSelectionIndex.value),
                    allowShell = form.allowShell.value,
                    enableAdb = form.enableAdb.value,
                    backup = false,
                    blockModules = form.effectiveBlockModules,
                    spoofRelease = spoof.effectiveRelease.trim(),
                    spoofVersion = spoof.effectiveVersion.trim(),
                )
            )
        )
        return
    }
    if (kpmEnabled && method is InstallMethod.DirectInstallToInactiveSlot) {
        showMessage(resources.getString(R.string.install_kpm_inactive_unsupported))
        return
    }

    when (method) {
        is InstallMethod.HorizonKernel -> method.uri?.let { uri ->
            navigator.push(
                Route.KernelFlash(
                    kernelUri = uri,
                    selectedSlot = method.slot,
                    kpmPatchEnabled = kpmPatchOption == KpmPatchOption.PATCH_KPM,
                    kpmUndoPatch = kpmPatchOption == KpmPatchOption.UNDO_PATCH_KPM,
                )
            )
        }

        is InstallMethod.DownloadFile -> {
            val url = method.url ?: return
            val partition = method.partition ?: return
            navigator.push(
                Route.Flash(
                    FlashIt.DownloadBoot(
                        url = url,
                        partition = partition,
                        kpmEnabled = kpmEnabled,
                        kpmUndo = kpmUndo,
                        kpmBoot = kpmBootUri,
                        lkm = form.lkmSelection.value,
                        allowShell = form.allowShell.value,
                        enableAdb = form.enableAdb.value,
                        backup = form.forceBackup.value,
                        blockModules = form.effectiveBlockModules,
                        spoofRelease = spoof.effectiveRelease.trim(),
                        spoofVersion = spoof.effectiveVersion.trim(),
                    )
                )
            )
        }

        else -> navigator.push(
            Route.Flash(
                FlashIt.FlashBoot(
                    boot = if (method is InstallMethod.SelectFile) method.uri else null,
                    kpmEnabled = kpmEnabled,
                    kpmUndo = kpmUndo,
                    kpmBoot = kpmBootUri,
                    lkm = form.lkmSelection.value,
                    ota = method is InstallMethod.DirectInstallToInactiveSlot,
                    partition = profile.partitions.getOrNull(form.partitionSelectionIndex.value),
                    allowShell = form.allowShell.value,
                    enableAdb = form.enableAdb.value,
                    backup = method is InstallMethod.SelectFile && form.forceBackup.value,
                    blockModules = form.effectiveBlockModules,
                    spoofRelease = spoof.effectiveRelease.trim(),
                    spoofVersion = spoof.effectiveVersion.trim(),
                )
            )
        )
    }
}

/**
 * Builds every callback the twins fire. Kept as a single list so an action cannot be wired into
 * one twin and forgotten in the other.
 */
private fun installActions(
    form: InstallFormState,
    profile: InstallProfile,
    spoof: SpoofConfig,
    launchers: InstallLaunchers,
    anyKernel3: AnyKernel3State,
    onBack: () -> Unit,
    onUseBundledLkm: () -> Unit,
    onSelectBundledLkm: (BundledKernels.Entry) -> Unit,
    install: () -> Unit,
): InstallScreenActions = InstallScreenActions(
    onBack = onBack,
    onDownloadFile = { form.downloadDialogShown.value = true },
    onSelectMethod = { method ->
        if (method is InstallMethod.HorizonKernel && method.uri != null) {
            anyKernel3.onHorizonKernelSelected(method)
        } else {
            form.installMethodState.value = method
        }
    },
    onSelectBootImage = { method ->
        // 在打开文件选择器之前，先设置 installMethod
        form.installMethodState.value = method
        launchers.image.launch(imagePickerIntent())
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
    onNext = {
        val isLkmSelected = form.lkmSelection.value != LkmSelection.KmiNone
        val isKmiUnknown = profile.currentKmi.isBlank()
        val isKmiUnresolved = when (form.installMethodState.value) {
            // The download flow extracts the KMI itself; no manual selection needed.
            is InstallMethod.DownloadFile -> false
            is InstallMethod.SelectFile -> true
            else -> isKmiUnknown
        }
        val isStandaloneKpm = form.installMethodState.value == null &&
            profile.canPatchKpm && form.kpmPatchOption.value.enabled
        if (!isStandaloneKpm && profile.isGki && !isLkmSelected && isKmiUnresolved &&
            form.installMethodState.value !is InstallMethod.HorizonKernel
        ) {
            form.showChooseKmiDialog.value = true
        } else {
            install()
        }
    },
    onAdvancedOptionsClicked = {
        form.advancedOptionsShown.value = !form.advancedOptionsShown.value
    },
    onPatchKpmFile = { launchers.kpmBoot.launch(kpmBootPickerIntent()) },
    onKpmOptionChange = { form.kpmPatchOption.value = it },
    onToggleKpmBoot = { form.kpmBootExpanded.value = !form.kpmBootExpanded.value },
    onClearKpmBoot = { form.kpmBootUri.value = null },
    onSelectAllowShell = { form.allowShell.value = it },
    onSelectEnableAdb = { form.enableAdb.value = it },
    onSelectForceBackup = { form.forceBackup.value = it },
    onHorizonKernelSelected = { method -> anyKernel3.onHorizonKernelSelected(method) },
    onReopenSlotDialog = { method -> anyKernel3.onReopenSlotDialog(method) },
    onSelectBlockModules = { form.blockModulesEnabled.value = it },
    onBlockModulesChange = { form.blockModules.value = it },
    onSpoofEnabledChange = spoof.onEnabledChange,
    onSpoofReleaseChange = spoof.onReleaseChange,
    onSpoofVersionChange = spoof.onVersionChange,
)

private fun installUiState(
    form: InstallFormState,
    profile: InstallProfile,
    spoof: SpoofConfig,
    displayPartitions: List<String>,
    remoteDisplayPartitions: List<String>,
    installMethodOptions: List<InstallMethod>,
    bundledKernels: List<BundledKernels.Entry>,
): InstallUiState = InstallUiState(
    installMethod = form.installMethodState.value,
    lkmSelection = form.lkmSelection.value,
    bundledKernels = bundledKernels,
    partitionSelectionIndex = form.partitionSelectionIndex.value,
    displayPartitions = displayPartitions,
    remotePartitionSelectionIndex = form.remotePartitionSelectionIndex.value,
    remoteDisplayPartitions = remoteDisplayPartitions,
    currentKmi = profile.currentKmi,
    slotSuffix = profile.slotSuffix,
    installMethodOptions = installMethodOptions,
    canSelectPartition = form.installMethodState.value is InstallMethod.DirectInstall ||
        form.installMethodState.value is InstallMethod.DirectInstallToInactiveSlot ||
        form.installMethodState.value is InstallMethod.DownloadFile,
    advancedOptionsShown = form.advancedOptionsShown.value,
    allowShell = form.allowShell.value,
    enableAdb = form.enableAdb.value,
    forceBackup = form.forceBackup.value,
    canForceBackup = form.installMethodState.value is InstallMethod.SelectFile,
    kpmPatchOption = form.kpmPatchOption.value,
    kpmBootExpanded = form.kpmBootExpanded.value,
    kpmBootUri = form.kpmBootUri.value,
    canPatchKpm = profile.canPatchKpm,
    blockModulesEnabled = form.blockModulesEnabled.value,
    blockModules = form.blockModules.value,
    blockModulesValid = isBlockModulesValid(form.effectiveBlockModules),
    spoofEnabled = spoof.enabled,
    spoofRelease = spoof.release,
    spoofVersion = spoof.version,
)

@Composable
internal fun rememberInstallScreenBinding(preselectedKernelUri: Uri?): InstallScreenBinding {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbarHost = remember { SnackbarHostState() }
    val miuixSnackbarHost = remember { MiuixSnackbarHostState() }
    val showMessage = installMessageSender(LocalUiMode.current, scope, snackbarHost, miuixSnackbarHost)

    val form = rememberInstallFormState()
    val profile = rememberInstallProfile(form.installMethodState.value)
    val spoof = rememberSpoofConfig(profile.rootAvailable, scope)
    val strings = rememberInstallStrings(profile.defaultPartition)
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

    // 内置内核模块：APK 的 assets/kernel 下按 8 个 KMI 编好的 kernelsu.ko。
    // 全部列出来，推荐项（与本机匹配的那份）排最前 —— 用户不必自己去找 .ko。
    // 选错 KMI 只是装不上，不致命；只给一个反而让人以为“没得选”。
    val bundledKernels = remember(context) {
        val recommended = BundledKernels.match(context)
        val all = BundledKernels.list(context)
        listOfNotNull(recommended) + all.filter { it.assetPath != recommended?.assetPath }
    }
    val selectBundledLkm: (BundledKernels.Entry) -> Unit = { entry ->
        scope.launch {
            val file = withContext(Dispatchers.IO) { BundledKernels.extract(context, entry) }
            if (file == null) {
                showMessage(resources.getString(R.string.install_bundled_lkm_failed))
            } else {
                form.lkmSelection.value = LkmSelection.LkmUri(Uri.fromFile(file))
                showMessage(resources.getString(R.string.install_bundled_lkm_ready, entry.kmi))
            }
        }
    }
    // 首页/默认入口：直接取推荐的那份。
    val useBundledLkm: () -> Unit = {
        val entry = bundledKernels.firstOrNull()
        if (entry == null) {
            showMessage(resources.getString(R.string.install_bundled_lkm_missing))
        } else {
            selectBundledLkm(entry)
        }
    }

    val install = { performInstall(form, profile, spoof, strings, resources, showMessage, navigator) }
    InstallChooseKmiDialog(form, install)

    val state = installUiState(
        form = form,
        profile = profile,
        spoof = spoof,
        displayPartitions = displayPartitions,
        remoteDisplayPartitions = remoteDisplayPartitions,
        installMethodOptions = methodOptions,
        bundledKernels = bundledKernels,
    )
    val actions = installActions(
        form = form,
        profile = profile,
        spoof = spoof,
        launchers = launchers,
        anyKernel3 = anyKernel3,
        onBack = dropUnlessResumed { navigator.pop() },
        onUseBundledLkm = useBundledLkm,
        onSelectBundledLkm = selectBundledLkm,
        install = install,
    )

    return InstallScreenBinding(
        state = state,
        actions = actions,
        snackbarHost = snackbarHost,
        miuixSnackbarHost = miuixSnackbarHost,
    )
}