package com.sukisu.hui.ui.screen.install

import androidx.compose.runtime.Immutable
import com.sukisu.hui.data.kernel.BundledKernels
import com.sukisu.hui.ui.kernelFlash.KpmPatchOption
import com.sukisu.hui.ui.util.LkmSelection

@Immutable
internal data class InstallUiState(
    val installMethod: InstallMethod?,
    val lkmSelection: LkmSelection,
    /** APK 里内置的全部 ko（android12-5.10 … android17-6.18），推荐项排在最前。 */
    val bundledKernels: List<BundledKernels.Entry>,
    val partitionSelectionIndex: Int,
    val displayPartitions: List<String>,
    val remotePartitionSelectionIndex: Int,
    val remoteDisplayPartitions: List<String>,
    val currentKmi: String,
    val slotSuffix: String,
    val installMethodOptions: List<InstallMethod>,
    val canSelectPartition: Boolean,
    val advancedOptionsShown: Boolean,
    val allowShell: Boolean,
    val enableAdb: Boolean,
    val forceBackup: Boolean,
    val canForceBackup: Boolean,
    val kpmPatchOption: KpmPatchOption,
    val kpmBootExpanded: Boolean,
    val kpmBootUri: android.net.Uri?,
    val canPatchKpm: Boolean,
    val blockModulesEnabled: Boolean,
    val blockModules: String,
    val blockModulesValid: Boolean,
    val spoofEnabled: Boolean = false,
    val spoofRelease: String,
    val spoofVersion: String,
) {
    val kpmEnabled: Boolean get() = kpmPatchOption.enabled

    /** 已经选好了一个具体的内核模块（本地文件或内置 ko）。 */
    val hasLkm: Boolean get() = lkmSelection != LkmSelection.KmiNone

    val canInstall: Boolean
        get() = when {
            // 没选安装方式时，有两条独立的路能走：单独打 KPM 补丁，
            // 或者直接装一个已经选好的 .ko（内置/本地都算）。
            // 以前这里只认 KPM，选了内置 ko 按钮还是灰的，用户完全点不动。
            installMethod == null -> (canPatchKpm && kpmEnabled) || hasLkm
            else -> blockModulesValid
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
    val onAdvancedOptionsClicked: () -> Unit,
    val onPatchKpmFile: () -> Unit,
    val onKpmOptionChange: (KpmPatchOption) -> Unit,
    val onToggleKpmBoot: () -> Unit,
    val onClearKpmBoot: () -> Unit,
    val onSelectAllowShell: (Boolean) -> Unit,
    val onSelectEnableAdb: (Boolean) -> Unit,
    val onSelectForceBackup: (Boolean) -> Unit,
    val onHorizonKernelSelected: (InstallMethod.HorizonKernel) -> Unit = {},
    val onReopenSlotDialog: (InstallMethod.HorizonKernel) -> Unit = {},
    val onSelectBlockModules: (Boolean) -> Unit,
    val onBlockModulesChange: (String) -> Unit,
    val onSpoofEnabledChange: (Boolean) -> Unit,
    val onSpoofReleaseChange: (String) -> Unit,
    val onSpoofVersionChange: (String) -> Unit,
)
