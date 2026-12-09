package com.sukisu.hui.ai.host

import android.net.Uri
import com.sukisu.hui.ksuApp
import com.sukisu.hui.ui.screen.susfs.util.SuSFSManager
import com.sukisu.hui.ui.util.getSuSFSStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Full SuSFS configuration surface, matching the SuSFS tabs and the backup /
 * restore flow of the SuSFS screen. Every write is mirrored in the saved
 * module config and, when auto-start is enabled, the boot module is refreshed.
 */
object AiSusfsController {

    suspend fun read(): String = withContext(Dispatchers.IO) {
        ensureAvailable()
        val config = SuSFSManager.getCurrentModuleConfig()
        val enabledFeatures = runCatching { SuSFSManager.getEnabledFeatures(ksuApp) }.getOrElse { emptyList() }
        val slots = runCatching { SuSFSManager.getCurrentSlotInfo() }.getOrElse { emptyList() }
        buildJsonObject {
            put("uname", config.unameValue)
            put("build_time", config.buildTimeValue)
            put("execute_in_post_fs_data", config.executeInPostFsData)
            put("auto_start", config.autoStartEnabled)
            put("sus_paths", buildJsonArray { config.susPaths.sorted().forEach { add(it) } })
            put("sus_loop_paths", buildJsonArray { config.susLoopPaths.sorted().forEach { add(it) } })
            put("sus_maps", buildJsonArray { config.susMaps.sorted().forEach { add(it) } })
            put("priority_uid_filter", config.priorityUidFilter.sorted().joinToString(","))
            put("sus_path_uid_filter", config.susPathUidFilter.sorted().joinToString(","))
            put("kstat_configs", buildJsonArray { config.kstatConfigs.sorted().forEach { add(it) } })
            put("add_kstat_paths", buildJsonArray { config.addKstatPaths.sorted().forEach { add(it) } })
            put("hide_sus_mounts_for_all", config.hideSusMountsForAllProcs)
            put("enable_hide_bl", config.enableHideBl)
            put("enable_cleanup_residue", config.enableCleanupResidue)
            put("enable_avc_log_spoofing", config.enableAvcLogSpoofing)
            put("enable_log", config.enableLog)
            put("cmdline_or_bootconfig_path", config.cmdlineOrBootconfigPath)
            put("runtime", buildJsonObject {
                put("version", runCatching { com.sukisu.hui.ui.util.getSuSFSVersion() }.getOrDefault(""))
                put("variant", runCatching { com.sukisu.hui.ui.util.getSuSFSVariant() }.getOrDefault(""))
                put(
                    "implementation",
                    runCatching { com.sukisu.hui.ui.util.getSuSFSImplementation() }.getOrDefault(""),
                )
                put("active_slot", runCatching { SuSFSManager.getCurrentActiveSlot() }.getOrDefault(""))
            })
            put("enabled_features", buildJsonArray {
                enabledFeatures.forEach { feature ->
                    add(buildJsonObject {
                        put("name", feature.name)
                        put("enabled", feature.isEnabled)
                    })
                }
            })
            put("slots", buildJsonArray {
                slots.forEach { slot ->
                    add(buildJsonObject {
                        put("name", slot.slotName)
                        put("uname", slot.uname)
                        put("build_time", slot.buildTime)
                    })
                }
            })
        }.toString()
    }

    suspend fun set(
        action: String,
        enabled: Boolean? = null,
        uname: String? = null,
        buildTime: String? = null,
        path: String? = null,
        newPath: String? = null,
        packageName: String? = null,
        oldConfig: String? = null,
        configFields: String? = null,
        packages: List<String> = emptyList(),
        fileUri: Uri? = null,
    ): String = withContext(Dispatchers.IO) {
        ensureAvailable()
        dispatchSusfsAction(
            action = action,
            enabled = enabled,
            uname = uname,
            buildTime = buildTime,
            path = path,
            newPath = newPath,
            packageName = packageName,
            oldConfig = oldConfig,
            configFields = configFields,
            packages = packages,
            fileUri = fileUri,
        )
    }

    private fun ensureAvailable() {
        check(getSuSFSStatus().equals("true", ignoreCase = true)) {
            "SuSFS is not supported by this kernel."
        }
    }
}
