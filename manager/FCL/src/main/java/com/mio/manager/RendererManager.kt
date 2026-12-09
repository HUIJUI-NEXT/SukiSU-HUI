package com.mio.manager

import android.content.Context
import com.mio.data.Renderer
import com.mio.device.VulkanCheckManager
import com.mio.device.VulkanCheckRecord
import com.huijui.hcl.core.render.RenderBackendPolicy
import com.tungsten.fclcore.util.versioning.GameVersionNumber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import com.mio.plugin.DriverPlugin
import com.mio.plugin.RendererPlugin
import com.tungsten.fcl.FCLApp
import com.tungsten.fcl.R

object RendererManager {
    lateinit var RENDERER_GL4ES: Renderer
    lateinit var RENDERER_VGPU: Renderer
    lateinit var RENDERER_ZINK: Renderer
    lateinit var RENDERER_NGGL4ES: Renderer
    lateinit var RENDERER_MOBILEGLUES: Renderer
    private var isInit = false

    @JvmStatic
    val rendererList: MutableList<Renderer> = mutableListOf()
        get() {
            if (!isInit) {
                init(FCLApp.getAppContext())
            }
            return field
        }

    fun init(context: Context) {
        if (isInit) return
        isInit = true
        rendererList.clear()
        RENDERER_GL4ES = Renderer(
            "Holy-GL4ES",
            context.getString(R.string.settings_fcl_renderer_gl4es),
            "libgl4es_114.so",
            "libEGL.so",
            "",
            null,
            null,
            Renderer.ID_GL4ES,
            "",
            "1.21.4"
        )

        RENDERER_VGPU = Renderer(
            "VGPU",
            context.getString(R.string.settings_fcl_renderer_vgpu),
            "libvgpu.so",
            "libEGL.so",
            "",
            null,
            null,
            Renderer.ID_VGPU,
            "",
            "1.16.5"
        )

        RENDERER_ZINK = Renderer(
            "Zink",
            context.getString(R.string.settings_fcl_renderer_zink),
            "libglxshim.so",
            "libEGL_mesa.so",
            "",
            null,
            null,
            Renderer.ID_ZINK,
            "",
            "26.3-snapshot-3",
            displayMaxMCver = "26.2"
        )

        RENDERER_NGGL4ES = Renderer(
            "Krypton Wrapper",
            context.getString(R.string.settings_fcl_renderer_nggl4es),
            "libng_gl4es.so",
            "libEGL.so",
            "",
            null,
            null,
            Renderer.ID_NGGL4ES,
            "",
            "26.3-snapshot-3",
            displayMaxMCver = "26.2"
        )

        // SFPEW 兼容层对内置 MG 硬编码启用，组合后无 MC 版本下界（旧版固定管线由层补齐），
        // 故注册信息不再声明 minMCver（版本门控与列表展示均按无下界处理）
        RENDERER_MOBILEGLUES = Renderer(
            "MobileGlues",
            context.getString(R.string.settings_fcl_renderer_mobileglues),
            "libmobileglues.so",
            "libmobileglues.so",
            "",
            null,
            null,
            Renderer.ID_MOBILEGLUES,
            "",
            ""
        )

        RendererPlugin.init(context)
        addRenderer()
        DriverPlugin.init(context)
    }

    private fun addRenderer() {
        rendererList.add(RENDERER_NGGL4ES)
        rendererList.add(RENDERER_GL4ES)
        rendererList.add(RENDERER_VGPU)
        rendererList.add(RENDERER_ZINK)
        rendererList.add(RENDERER_MOBILEGLUES)
        rendererList.addAll(RendererPlugin.rendererList)
    }

    fun refresh(context: Context) {
        RendererPlugin.refresh(context)
        rendererList.clear()
        addRenderer()
    }

    /** 原位替换同 id 的插件渲染器实例（v2 环境变量配置变化后调用），已初始化时才生效 */
    fun replaceRenderer(renderer: Renderer) {
        if (!isInit) return
        rendererList.removeIf { it.id == renderer.id }
        rendererList.add(renderer)
    }

    /** 按 id 查找渲染器，不存在时返回 null（区别于 [getRenderer] 的 NGGL4ES 兜底） */
    @JvmStatic
    fun findRenderer(id: String): Renderer? = rendererList.find { it.id == id }

    @JvmStatic
    fun getRenderer(id: String): Renderer {
        return rendererList.find { it.id == id } ?: RENDERER_NGGL4ES
    }

    data class Selection(val renderer: Renderer?, val decision: RenderBackendPolicy.Decision, val details: String,
                         val systemDriverOverride: Boolean? = null, val needsVulkanShim: Boolean = false,
                         val driver: DriverPlugin.Driver? = null) {
        fun requireReady(): Selection {
            require(decision.ready() && renderer != null) { details }
            return this
        }
    }

    private fun available(renderer: Renderer): Boolean {
        val base = renderer.path.ifEmpty { FCLApp.getAppContext().applicationInfo.nativeLibraryDir }
        fun present(name: String): Boolean {
            if (name == "libEGL.so") return true // Android system library.
            val file = if (name.startsWith("/") && File(name).isFile) File(name)
                else File(base, name.removePrefix("/"))
            return file.isFile && file.length() > 0
        }
        val wrapperReady = !RendererPlugin.isSfpewLayerEnabled(renderer) ||
            nativeLibraryPresent("libSimpleFPEWrapper.so")
        return present(renderer.glName) && present(renderer.eglName) && wrapperReady
    }

    private fun nativeLibraryPresent(name: String): Boolean =
        File(FCLApp.getAppContext().applicationInfo.nativeLibraryDir, name).let { it.isFile && it.length() > 0 }

    private fun candidate(renderer: Renderer?, version: String, allowUnknown: Boolean = false): RenderBackendPolicy.Candidate? {
        if (renderer == null) return null
        val known = version.isNotEmpty() && GameVersionNumber.isKnown(version)
        val inRange = if (!known) allowUnknown else
            (renderer.minMCver.isEmpty() || RendererPlugin.isSfpewLayerEnabled(renderer) || GameVersionNumber.compare(version, renderer.minMCver) >= 0) &&
            (renderer.maxMCver.isEmpty() || GameVersionNumber.compare(version, renderer.maxMCver) <= 0)
        return RenderBackendPolicy.Candidate(renderer.id, available(renderer), inRange)
    }

    @JvmStatic
    fun resolveSelection(gameVersion: String, preference: String, rendererId: String, record: VulkanCheckRecord?): Selection {
        val nativeBackend = VulkanCheckManager.hasVulkanBackend(gameVersion)
        val requested = findRenderer(rendererId)
        val zink = findRenderer(Renderer.ID_ZINK)
        val alternatives = listOf(Renderer.ID_MOBILEGLUES, Renderer.ID_NGGL4ES, Renderer.ID_GL4ES, Renderer.ID_VGPU)
            .mapNotNull(::findRenderer)
        val fallback = alternatives.firstOrNull { candidate(it, gameVersion, allowUnknown = true)?.usable() == true }
            ?: alternatives.firstOrNull { available(it) }
        val support = when {
            record == null -> RenderBackendPolicy.Support.UNKNOWN
            !record.driverLoaded || record.apiVersion.isEmpty() -> RenderBackendPolicy.Support.UNAVAILABLE
            nativeBackend && record.isSupported(com.mio.device.normalizeMcVersion(gameVersion)) &&
                (!record.needsDivisorShim || nativeLibraryPresent("libvkshim.so")) -> RenderBackendPolicy.Support.NATIVE_READY
            else -> RenderBackendPolicy.Support.VULKAN_ONLY
        }
        // Explicit OpenGL compatibility does not secretly select the Vulkan-based Zink route.
        val requestCandidate = candidate(requested, gameVersion, allowUnknown = requested?.id != Renderer.ID_ZINK)
        var decision = RenderBackendPolicy.resolve(preference, nativeBackend, support, requestCandidate,
            candidate(zink, gameVersion), candidate(fallback, gameVersion, allowUnknown = true), record?.zinkBaselineReady == true)
        if (decision.ready() && !GameVersionNumber.isKnown(gameVersion)) {
            decision = decision.withConfirmation("UNKNOWN_GAME_VERSION_USE_COMPATIBILITY_WITH_CONSENT")
        }
        val renderer = findRenderer(decision.rendererId)
        val details = decision.summary() + (record?.issues?.takeIf { it.isNotEmpty() }?.joinToString(prefix = "; ") ?: "")
        return Selection(renderer, decision, details, needsVulkanShim =
            decision.route == RenderBackendPolicy.Route.NATIVE_VULKAN &&
                record?.needsDivisorShim == true && !record.useCustomDriver)
    }

    @JvmStatic
    fun compatibilitySelection(gameVersion: String, rendererId: String): Selection =
        resolveSelection(gameVersion, "opengl", rendererId, null)

    /** The probe runs off the UI thread and applies to old Zink games as well as native Vulkan games. */
    suspend fun prepareSelection(gameVersion: String, preference: String, rendererId: String,
                                 systemDriver: Boolean, driverName: String): Selection = withContext(Dispatchers.IO) {
        val driver = if (systemDriver) null else DriverPlugin.driverList.find { it.driver == driverName }
        val record = if (preference == "opengl") null else VulkanCheckManager.prepareRecord(!systemDriver, driver)
        if (!systemDriver && RenderBackendPolicy.isAutomatic(preference) && record?.driverLoaded == false) {
            val systemRecord = VulkanCheckManager.prepareRecord(false, null)
            val system = resolveSelection(gameVersion, preference, rendererId, systemRecord)
            if (system.decision.ready() && system.decision.route != RenderBackendPolicy.Route.OPENGL_COMPATIBILITY) {
                val decision = system.decision.withConfirmation("CUSTOM_DRIVER_FAILED_USE_SYSTEM_WITH_CONSENT")
                return@withContext Selection(system.renderer, decision, decision.summary(), true,
                    system.needsVulkanShim)
            }
        }
        resolveSelection(gameVersion, preference, rendererId, record).copy(driver = driver)
    }

}
