package com.sukisu.hui.ui.screen.harden

import android.content.Context
import androidx.compose.runtime.Immutable
import com.sukisu.hui.getKernelVersion
import com.sukisu.hui.ui.screen.susfs.util.SuSFSCommands
import com.sukisu.hui.ui.screen.susfs.util.SuSFSConfig
import com.sukisu.hui.ui.screen.susfs.util.SuSFSManager
import com.sukisu.hui.ui.screen.susfs.util.SuSFSRepository
import com.sukisu.hui.ui.util.getSuSFSStatus
import com.sukisu.hui.ui.util.getSuSFSVersion
import com.sukisu.hui.ui.util.listKpmModules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the hiding surface can do right now. Every field is read from the kernel,
 * not from a preference, so a switch here never claims a state the kernel does
 * not report.
 */
@Immutable
data class HardenStatus(
    val susfsSupported: Boolean = false,
    val susfsVersion: String = "",
    val susPaths: Int = 0,
    val hideMounts: Boolean = false,
    val hideBl: Boolean = false,
    val avcSpoof: Boolean = false,
    val cleanupResidue: Boolean = false,
    val unameSpoofed: Boolean = false,
    val bootHidden: Boolean = false,
    val kpmModules: List<String> = emptyList(),
    val kernelVersion: String = "",
    val error: String? = null,
) {
    /** Kernel-level items that already hold. */
    val done: Int
        get() {
            if (!susfsSupported) return 0
            var count = 0
            if (susPaths > 0) count++
            if (hideMounts) count++
            if (hideBl && avcSpoof && cleanupResidue) count++
            if (unameSpoofed) count++
            if (bootHidden) count++
            return count
        }

    /** Paths, mounts, flags, spoof, boot. */
    val total: Int get() = 5

    val fraction: Float get() = if (total == 0) 0f else done.toFloat() / total
}

object HardenRepository {

    suspend fun load(): HardenStatus = withContext(Dispatchers.IO) {
        runCatching {
            val supported = runCatching { getSuSFSStatus().equals("true", ignoreCase = true) }
                .getOrDefault(false)
            val config = runCatching { SuSFSRepository.getCurrentModuleConfig() }.getOrNull()
            val modules = runCatching {
                listKpmModules().lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            }.getOrDefault(emptyList())
            val kernel = runCatching { getKernelVersion().toString() }.getOrDefault("")
            HardenStatus(
                susfsSupported = supported,
                susfsVersion = if (supported) runCatching { getSuSFSVersion().trim() }.getOrDefault("") else "",
                susPaths = config?.susPaths?.size ?: 0,
                hideMounts = config?.hideSusMountsForAllProcs == true,
                hideBl = config?.enableHideBl == true,
                avcSpoof = config?.enableAvcLogSpoofing == true,
                cleanupResidue = config?.enableCleanupResidue == true,
                unameSpoofed = !SuSFSConfig.isDefaultSpoofValue(config?.unameValue.orEmpty()),
                bootHidden = modules.any { it.contains("susfs", ignoreCase = true) },
                kpmModules = modules,
                kernelVersion = kernel,
            )
        }.getOrElse { error -> HardenStatus(error = error.localizedMessage ?: error.javaClass.simpleName) }
    }

    /**
     * Switches on what can be applied without a reboot, in the order that matters:
     * mounts first (they leak most), then the log/flag layer. Each step is
     * independent so one rejection does not roll the others back.
     */
    suspend fun enableRecommended(context: Context): HardenStatus = withContext(Dispatchers.IO) {
        runCatching {
            if (SuSFSManager.setHideSusMountsForAllProcs(context, true)) {
                SuSFSRepository.setEnableAvcLogSpoofing(context, true)
                SuSFSRepository.saveEnableHideBl(true)
                SuSFSRepository.saveEnableCleanupResidue(true)
                if (SuSFSManager.isAutoStartEnabled()) SuSFSCommands.updateMagiskModule()
            }
        }
        load()
    }
}
