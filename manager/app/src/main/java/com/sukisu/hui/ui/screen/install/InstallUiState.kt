package com.sukisu.hui.ui.screen.install

import androidx.compose.runtime.Immutable
import androidx.annotation.StringRes
import com.sukisu.hui.R
import com.sukisu.hui.data.kernel.BundledKernels
import com.sukisu.hui.ui.kernelFlash.KpmPatchOption
import com.sukisu.hui.ui.util.LkmSelection

@Immutable
internal data class InstallUiState(
    val installMethod: InstallMethod?,
    val lkmSelection: LkmSelection,
    val bundledKernels: List<BundledKernels.Entry>,
    val recommendedBundledKernelPath: String?,
    val partitionSelectionIndex: Int,
    val displayPartitions: List<String>,
    val remotePartitionSelectionIndex: Int,
    val remoteDisplayPartitions: List<String>,
    val currentKmi: String,
    val isAb: Boolean,
    val isGki: Boolean,
    val slotSuffix: String,
    val installMethodOptions: List<InstallMethod>,
    val canSelectPartition: Boolean,
    val kpmPatchOption: KpmPatchOption,
    val kpmBootExpanded: Boolean,
    val kpmBootUri: android.net.Uri?,
    val canPatchKpm: Boolean,
    val deviceInstallReady: Boolean,
    val offlinePatchAvailable: Boolean,
) {
    val kpmEnabled: Boolean get() = kpmPatchOption.enabled
    val isLocalImagePatch: Boolean get() = installMethod is InstallMethod.SelectFile
    val isCurrentSlotInstall: Boolean get() = installMethod is InstallMethod.DirectInstall
    @get:StringRes
    val actionLabel: Int
        get() = when {
            isLocalImagePatch -> R.string.install_offline_title
            isCurrentSlotInstall -> R.string.install_direct_title
            else -> R.string.install_next
        }

    val canInstall: Boolean
        get() = when (val method = installMethod) {
            null -> canPatchKpm && kpmEnabled && kpmBootUri != null
            is InstallMethod.SelectFile -> offlinePatchAvailable && method.uri != null &&
                lkmSelection is LkmSelection.LkmUri
            is InstallMethod.DownloadFile -> !method.url.isNullOrBlank() && isSafeInstallPartition(method.partition)
            is InstallMethod.HorizonKernel -> method.uri != null
            InstallMethod.DirectInstall -> deviceInstallReady
            InstallMethod.DirectInstallToInactiveSlot -> false
        }
    val canSelectKpmBoot: Boolean
        get() = kpmEnabled && installMethod !is InstallMethod.HorizonKernel
}

@Immutable
internal data class InstallScreenActions(
    val onBack: () -> Unit,
    val onDownloadFile: () -> Unit,
    val onSelectMethod: (InstallMethod) -> Unit,
    val onSelectBootImage: (InstallMethod) -> Unit,
    val onUploadLkm: () -> Unit,
    val onUseBundledLkm: () -> Unit,
    val onSelectBundledLkm: (BundledKernels.Entry) -> Unit,
    val onClearLkm: () -> Unit,
    val onSelectPartition: (Int) -> Unit,
    val onNext: () -> Unit,
    val onPatchKpmFile: () -> Unit,
    val onKpmOptionChange: (KpmPatchOption) -> Unit,
    val onToggleKpmBoot: () -> Unit,
    val onClearKpmBoot: () -> Unit,
    val onHorizonKernelSelected: (InstallMethod.HorizonKernel) -> Unit = {},
    val onReopenSlotDialog: (InstallMethod.HorizonKernel) -> Unit = {},
)
