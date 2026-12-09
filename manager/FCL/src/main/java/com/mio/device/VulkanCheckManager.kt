package com.mio.device

import android.os.Build
import com.mio.datastore.VulkanCheckPreference
import com.mio.datastore.appSettingsDataStore
import com.mio.plugin.DriverPlugin
import com.tungsten.fcl.FCLApp
import com.tungsten.fclcore.util.versioning.GameVersionNumber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File

/**
 * 设备 Vulkan 能力检测结果缓存：
 * 驱动状态或检测规则不变时，各 MC 版本的支持结论可直接由 [supportedRanges] 判定
 */
@Serializable
data class VulkanCheckRecord(
    /** 默认 false 兼容旧数据：useTurnip 改名前的记录按系统驱动状态解码 */
    val useCustomDriver: Boolean = false,
    val driverPath: String = "",
    /** 检测所用驱动库文件名，用于区分同目录下换库的插件 */
    val driverLib: String = "",
    /** 检测所用驱动适配的 GPU 家族 */
    val driverGpu: String = "",
    /** 检测到的 Vulkan 版本字符串（如 "1.3.2"），检测失败时为空 */
    val apiVersion: String = "",
    /** 设备缺失 EXT divisor 但提供 KHR 扩展，可经 vkshim 合成 */
    val needsDivisorShim: Boolean = false,
    /** 设备核心能力位 fillModeNonSolid 缺失，可经 vkshim 降级模拟（线框渲染退化为实心） */
    val needsFillModeEmulation: Boolean = false,
    /** 设备可支持的 Minecraft 版本范围，[Range.until] 为排他上界，null 表示无上界 */
    val supportedRanges: List<Range> = emptyList(),
    val version: Int = 0,
    val platformFingerprint: String = "",
    val driverFingerprint: String = "",
    val driverLoaded: Boolean = false,
    val zinkBaselineReady: Boolean = false,
    val checkedAtMillis: Long = 0,
    val issues: List<String> = emptyList(),
) {
    @Serializable
    data class Range(
        val since: String,
        val until: String?
    )

    /** 判断指定 Minecraft 版本是否落在已支持的版本范围内 */
    fun isSupported(mcVersion: String): Boolean {
        return supportedRanges.any { range ->
            !mcVersion.isLowerVer(range.since) &&
                    (range.until == null || mcVersion.isLowerVer(range.until))
        }
    }

    private fun String.isLowerVer(other: String): Boolean =
        GameVersionNumber.compare(this, other) < 0
}

/** 启动前校验的结论 */
enum class VulkanEnsureResult {
    /** 设备满足该版本的 Vulkan 依赖 */
    SUPPORTED,
    /** 设备不满足该版本的 Vulkan 依赖 */
    UNSUPPORTED,
    /** 尚无有效检测结果，需要先执行检测 */
    NEED_CHECK,
}

object VulkanCheckManager {
    private val mutex = Mutex()

    private const val EXT_VERTEX_ATTRIBUTE_DIVISOR = "VK_EXT_vertex_attribute_divisor"
    private const val KHR_VERTEX_ATTRIBUTE_DIVISOR = "VK_KHR_vertex_attribute_divisor"
    private const val FEATURE_FILL_MODE_NON_SOLID = "fillModeNonSolid"

    /**
     * 当前驱动状态下是否应经 vkshim 包装加载（divisor 合成或 fillModeNonSolid 模拟任一成立）；
     * 由最近一次检测/缓存读取刷新，启动组装环境变量时读取。
     * shim 仅包装系统 Vulkan 加载器，自定义驱动路径不经过它
     */
    @Volatile
    var needsVulkanShim: Boolean = false
        private set

    /**
     * 版本是否带有 Vulkan 渲染后端（26.2 起，快照/pre/rc 归一化后判断）
     */
    fun hasVulkanBackend(gameVersion: String?): Boolean {
        val version = gameVersion?.let(::normalizeMcVersion) ?: return false
        // 未识别的版本号无法参与版本比较，按不带 Vulkan 后端处理，避免远古/自定义版本触发检测
        if (!GameVersionNumber.isKnown(version)) return false
        return GameVersionNumber.compare(version, VulkanRequirements.MIN_MC_VERSION) >= 0
    }

    /**
     * 执行完整检测并保存结果缓存
     */
    suspend fun check(useCustomDriver: Boolean, driver: DriverPlugin.Driver?): VulkanCapabilities? {
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                val cacheDir = File(FCLApp.getAppContext().cacheDir, "vulkan_check")
                val capabilities = VulkanChecker.checkCapabilities(useCustomDriver, driver, cacheDir)
                // shim 仅包装系统 Vulkan 加载器：请求自定义驱动但加载失败回落系统加载器时，
                // 检测与游戏运行时实际使用的都是系统驱动，shim 同样适用
                val needsDivisorShim = capabilities != null && !capabilities.usedCustomDriver &&
                        EXT_VERTEX_ATTRIBUTE_DIVISOR !in capabilities.extensions &&
                        KHR_VERTEX_ATTRIBUTE_DIVISOR in capabilities.extensions
                // Never invent a hardware feature by silently rendering wireframes as solid geometry.
                val needsFillModeEmulation = false
                needsVulkanShim = needsDivisorShim
                val effective = capabilities?.let {
                    it.copy(extensions = if (needsDivisorShim) it.extensions + EXT_VERTEX_ATTRIBUTE_DIVISOR else it.extensions)
                }
                val driverLoaded = capabilities != null && (!useCustomDriver || capabilities.usedCustomDriver)
                val zinkFeatures = listOf("logicOp", "fillModeNonSolid", "alphaToOne", "shaderClipDistance",
                    "independentBlend", "geometryShader", "shaderTessellationAndGeometryPointSize", "dualSrcBlend")
                val issues = mutableListOf<String>()
                if (capabilities == null) issues += "Vulkan loader/device probe failed"
                if (capabilities != null && !driverLoaded) issues += "Requested custom driver did not load; system driver was probed instead"
                if (capabilities != null) {
                    val missingZink = zinkFeatures.filter { capabilities.features[it] != true }
                    if (missingZink.isNotEmpty()) issues += "Zink baseline missing: ${missingZink.joinToString()}"
                    for (version in listOf("26.2", "26.3")) {
                        val missing = effective?.supportFor(version)?.missingRequired.orEmpty()
                        if (missing.isNotEmpty()) issues += "Native $version missing: ${missing.joinToString { it.dependency.name }}"
                    }
                }
                val zinkBaseline = capabilities?.let {
                    driverLoaded && it.isVersionSupported &&
                        "VK_KHR_swapchain" in it.extensions &&
                        zinkFeatures.all { feature -> it.features[feature] == true }
                } == true
                saveRecord(
                    VulkanCheckRecord(
                        useCustomDriver = useCustomDriver,
                        driverPath = if (useCustomDriver) driver?.path.orEmpty() else "",
                        driverLib = if (useCustomDriver) driver?.lib.orEmpty() else "",
                        driverGpu = if (useCustomDriver) driver?.gpu.orEmpty() else "",
                        apiVersion = effective?.versionString.orEmpty(),
                        needsDivisorShim = needsDivisorShim,
                        needsFillModeEmulation = needsFillModeEmulation,
                        platformFingerprint = Build.FINGERPRINT,
                        driverFingerprint = driverFingerprint(useCustomDriver, driver),
                        driverLoaded = driverLoaded,
                        zinkBaselineReady = zinkBaseline,
                        checkedAtMillis = System.currentTimeMillis(),
                        issues = issues,
                        supportedRanges = effective?.takeIf { driverLoaded }?.profileSupport()
                            ?.filter { it.supported }
                            ?.map { VulkanCheckRecord.Range(since = it.since, until = it.until) }
                            ?: emptyList(),
                        version = VulkanRequirements.VULKAN_REQUIREMENTS_VERSION
                    )
                )
                effective
            }
        }
    }

    /**
     * 按缓存评估指定版本的 Vulkan 支持，缓存缺失或与当前驱动状态不一致时返回 [VulkanEnsureResult.NEED_CHECK]
     */
    suspend fun ensureSupported(gameVersion: String, useCustomDriver: Boolean, driver: DriverPlugin.Driver?): VulkanEnsureResult {
        val record = currentRecord(useCustomDriver, driver) ?: return VulkanEnsureResult.NEED_CHECK
        return if (record.driverLoaded && record.isSupported(normalizeMcVersion(gameVersion)))
            VulkanEnsureResult.SUPPORTED else VulkanEnsureResult.UNSUPPORTED
    }

    private fun driverFingerprint(custom: Boolean, driver: DriverPlugin.Driver?): String {
        if (!custom) return "system:${Build.VERSION.SDK_INT}:${Build.HARDWARE}"
        if (driver == null) return "missing"
        val library = File(driver.path, driver.lib)
        return "${library.absolutePath}:${library.length()}:${library.lastModified()}:${driver.gpu}"
    }

    suspend fun currentRecord(useCustomDriver: Boolean, driver: DriverPlugin.Driver?): VulkanCheckRecord? {
        val record = loadRecord()?.takeIf {
            val age = System.currentTimeMillis() - it.checkedAtMillis
            it.version == VulkanRequirements.VULKAN_REQUIREMENTS_VERSION &&
                it.platformFingerprint == Build.FINGERPRINT && it.useCustomDriver == useCustomDriver &&
                it.driverFingerprint == driverFingerprint(useCustomDriver, driver) &&
                age >= 0 && age < (if (it.apiVersion.isEmpty() || !it.driverLoaded) 120_000L else 86_400_000L)
        }
        needsVulkanShim = record?.needsDivisorShim == true
        return record
    }

    /** All entry points, including direct multiplayer launches, use this before choosing a backend. */
    suspend fun prepareRecord(useCustomDriver: Boolean, driver: DriverPlugin.Driver?): VulkanCheckRecord? {
        currentRecord(useCustomDriver, driver)?.let { return it }
        check(useCustomDriver, driver)
        return currentRecord(useCustomDriver, driver)
    }

    suspend fun loadRecord(): VulkanCheckRecord? {
        return runCatching {
            FCLApp.getAppContext().appSettingsDataStore.data.first().vulkanCheck.record
        }.onFailure { if (it is CancellationException) throw it }.getOrNull()
    }

    private suspend fun saveRecord(record: VulkanCheckRecord) {
        runCatching {
            FCLApp.getAppContext().appSettingsDataStore.updateData {
                it.copy(vulkanCheck = VulkanCheckPreference(record = record))
            }
        }.onFailure { if (it is CancellationException) throw it }
    }
}
