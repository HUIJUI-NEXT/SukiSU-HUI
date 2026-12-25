package com.hui.agent

import android.app.Application
import android.provider.Settings
import com.hui.agent.core.agent.AgentLoop
import com.hui.agent.core.agent.BudgetLimits
import com.hui.agent.core.agent.CheckpointManager
import com.hui.agent.core.agent.PrivacyGate
import com.hui.agent.core.agent.ToolBudget
import com.hui.agent.core.agent.ToolRouter
import com.hui.agent.core.media.MediaBudget
import com.hui.agent.core.media.MediaBudgetLimits
import com.hui.agent.core.media.MediaJobConfig
import com.hui.agent.core.media.MediaJobManager
import com.hui.agent.core.media.MediaPriceTable
import com.hui.agent.core.media.MediaProviderRegistry
import com.hui.agent.core.media.MediaRouter
import com.hui.agent.core.media.MediaRouterConfig
import com.hui.agent.core.media.MediaStore
import com.hui.agent.core.env.EnvForge
import com.hui.agent.core.env.EnvManifest
import com.hui.agent.core.env.EnvManifests
import com.hui.agent.core.env.EnvProfile
import com.hui.agent.core.env.EnvTools
import com.hui.agent.core.env.ManifestResolution
import com.hui.agent.core.media.MediaTools
import com.hui.agent.core.memory.HindsightEngine
import com.hui.agent.core.memory.HindsightTools
import com.hui.agent.core.model.router.ShadowRunner
import com.hui.agent.core.model.provider.ProviderRegistry
import com.hui.agent.core.model.router.ModelRouter
import com.hui.agent.core.model.protocol.SideEffect
import com.hui.agent.core.model.protocol.ToolResult
import com.hui.agent.core.permission.*
import com.hui.agent.core.safety.SafetyGuard
import com.hui.agent.core.session.SessionLog
import com.hui.agent.core.storage.*
import com.hui.agent.core.workspace.*
import com.hui.agent.permission.AndroidShizukuService
import com.hui.agent.env.EnvPlatform
import com.hui.agent.platform.AndroidNotifier
import com.hui.agent.platform.AndroidThumbnailer
import com.hui.agent.platform.HuiNotifier
import com.hui.agent.service.HuiAccessibilityGateway
import com.hui.agent.orchestration.OrchestrationConfig
import com.hui.agent.orchestration.SubagentRunner
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.UUID

/** Everything a started agent session needs for one project. */
data class SessionRuntime(
    val project: ProjectMeta,
    val guard: SafetyGuard,
    val fileService: FileService,
    val gitService: GitService,
    val terminalService: TerminalService,
    val previewService: PreviewService,
    val testRunner: TestRunner,
    val memory: MemoryStore,
    val toolRouter: ToolRouter,
    val sessionLog: SessionLog,
    val sessionId: String,
    val sessionStore: SessionStore,
    val hindsight: HindsightEngine? = null,
)

class AppContainer(
    val app: Application,
    private val onExternalAudit: ((String, Map<String, Any?>) -> Unit)? = null,
    val managerBridge: HuiManagerBridge? = null,
) {
    val baseDir: File = File(app.filesDir, "hui").apply { mkdirs() }
    val workspaceBase: File = File(baseDir, "workspaces").apply { mkdirs() }

    val sessionStore = SessionStore(File(baseDir, "sessions"))
    val auditStore = AuditStore(File(baseDir, "audit"), onAudit = onExternalAudit)
    /** 单次会话日志统一从这里创建，写失败时向独立审计库上报。 */
    fun sessionLog(file: File, sessionId: String): SessionLog = SessionLog(file) { eventType ->
        auditStore.audit("LogWriteFailed", mapOf("session" to sessionId, "event" to eventType))
    }
    val workspaceStore = WorkspaceStore(File(baseDir, "workspaces.json"))
    val androidSecretStore by lazy { AndroidSecretStore(app) }
    val secretStore: SecretStore by lazy { androidSecretStore }
    val modelConfigStore by lazy { ModelConfigStore(File(baseDir, "model-config.json"), secretStore, auditStore) }
    val orchestrationConfig by lazy { OrchestrationConfig(app) }
    val workspaceManager by lazy { WorkspaceManager(workspaceStore, workspaceBase) }
    val notifier: HuiNotifier by lazy { AndroidNotifier(app) }

    val shizukuService: ShizukuService by lazy { AndroidShizukuService(app) }
    val accessibilityAdapter by lazy { AccessibilityAdapter(HuiAccessibilityGateway) }
    val rootEnhancement by lazy {
        RootEnhancement(onAudit = { type, fields -> auditStore.audit(type, fields) })
    }
    val permissionCapability by lazy { PermissionCapability(shizukuService, accessibilityAdapter, rootEnhancement) }
    val permissionSetup by lazy {
        PermissionSetupController(
            shizuku = shizukuService,
            accessibility = accessibilityAdapter,
            capability = permissionCapability,
            audit = auditStore,
            secureStore = secretStore,
            devOptionsProbe = {
                runCatching {
                    Settings.Global.getInt(app.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) != 0
                }.getOrDefault(false)
            },
        )
    }

    val shell: ShellExecutor by lazy { shizukuService.executor }
    val rootfsManager by lazy { RootfsManager(File(baseDir, "linux"), shell) }
    val testRunner by lazy { TestRunner(shell) }

    val providerRegistry: ProviderRegistry by lazy {
        ProviderRegistry.defaultSet(
            keyResolver = { id -> modelConfigStore.apiKey(id) },
            modelResolver = { id -> modelConfigStore.load().targets.firstOrNull { it.providerId == id }?.model },
            xiaoliKeyForModel = { model -> xiaoliKeyForModel(model) },
        )
        .also { reg ->
            // custom providers from the plugin manifest list (no recompile)
            for (p in modelConfigStore.load().providers) {
                if (p.enabled && reg.get(p.id) == null) {
                    runCatching {
                        reg.registerFromManifest(kotlinx.serialization.json.buildJsonObject {
                            put("id", kotlinx.serialization.json.JsonPrimitive(p.id))
                            put("type", kotlinx.serialization.json.JsonPrimitive(p.type))
                            put("baseUrl", kotlinx.serialization.json.JsonPrimitive(p.baseUrl))
                            put("model", kotlinx.serialization.json.JsonPrimitive(p.model))
                            put("apiKeyRef", kotlinx.serialization.json.JsonPrimitive(p.id))
                        })
                    }
                }
            }
        }
    }

    val modelRouter by lazy { ModelRouter(providerRegistry, modelConfigStore.toRoutingConfig(), auditStore) }

    /** F1 · 会话时间旅行（检查点/分支） */
    val checkpointManager by lazy { CheckpointManager(sessionStore, File(baseDir, "checkpoints")) }

    /** F4 · 影子模型：影子 provider 列表来自模型配置（ModelRouterScreen 可开关） */
    val shadowRunner by lazy { ShadowRunner(providerRegistry, auditStore) { modelConfigStore.allowedShadows() } }

    /** F2 · 每次会话默认预算：20 万 token / 200 次工具调用 / 30 分钟墙钟 */
    fun newBudget(): ToolBudget = ToolBudget(
        BudgetLimits(maxTotalTokens = 200_000L, maxToolCalls = 200, maxWallTimeMs = 30L * 60 * 1000),
        auditStore,
    )

    /** F5 · 回归流水线：mutating 工具之后自动跑测试；修复器由调用方注入（App 默认不自动修复，只报告 newFailures） */
    fun newRegressionPipeline(log: SessionLog?): RegressionPipeline =
        RegressionPipeline(runner = { dir -> testRunner.run(dir) }, log = log, audit = auditStore)

    fun refreshRouting() {
        modelRouter.updateConfig(modelConfigStore.toRoutingConfig())
        syncMediaOffline()
    }

    // ---- MediaForge（媒体生成）----------------------------------------------------------------

    /** M4 · 媒体资产/作业/预设/引用索引（JSONL + 内存索引） */
    val mediaStore by lazy { MediaStore(File(baseDir, "media-store"), quotaBytes = 1L * 1024 * 1024 * 1024) }

    /** M4 · 单价表：`media-prices.json` 可由用户编辑；缺失时回退内置默认表 */
    val mediaPriceTable by lazy { MediaPriceTable.load(File(baseDir, "media-prices.json")) }

    /** M4 · 媒体预算：50 次 / $20 硬上限 / 单次或累计超 $0.50 需确认 */
    val mediaBudget by lazy {
        MediaBudget(MediaBudgetLimits(maxMediaGenerations = 50, maxMediaSpendCents = 2000L, confirmAboveCents = 50L), mediaPriceTable, auditStore)
    }

    /** M1/M2 · 媒体后端注册表：6 个内置 + `media-providers/<id>/manifest.json` 热注册 */
    val mediaRegistry by lazy {
        MediaProviderRegistry.defaultSet(
            keyResolver = { id -> mediaKey(id) },
            openaiBaseUrl = mediaConfigValue("openaiBaseUrl") ?: "https://api.openai.com/v1",
            comfyWorkflowJson = mediaConfigValue("comfyWorkflowJson") ?: MediaProviderRegistry.DEFAULT_COMFY_WORKFLOW,
            runningHubWorkflowId = mediaConfigValue("runningHubWorkflowId") ?: "",
            manifestsDir = File(baseDir, "media-providers"),
        )
    }

    /** M1 · 媒体路由：成本优先（本地免费后端优先），离线模式跟随“允许联网”开关 */
    private val mediaRouterLazy = lazy {
        MediaRouter(mediaRegistry, MediaRouterConfig(strategy = com.hui.agent.core.media.MediaRoutingStrategy.COST_FIRST, offlineOnly = !modelConfigStore.load().networkEnabled))
    }
    val mediaRouter: MediaRouter by mediaRouterLazy

    /** MediaForge 使用的密钥别名：优先 `media_key_<id>`，回退到模型层同名 provider 的 Key */
    fun mediaKey(id: String): String? {
        val k = secretStore.get("media_key_$id")
        return if (!k.isNullOrBlank()) k else modelConfigStore.apiKey(id)
    }

    fun setMediaKey(id: String, key: String?) {
        if (key.isNullOrBlank()) secretStore.remove("media_key_$id") else secretStore.put("media_key_$id", key)
        auditStore.audit("MediaKeyUpdated", mapOf("provider" to id, "present" to !key.isNullOrBlank()))
    }

    /** 媒体可选配置（media-config.json）：openaiBaseUrl / comfyWorkflowJson / runningHubWorkflowId 等 */
    private fun mediaConfigValue(key: String): String? {
        val f = File(baseDir, "media-config.json")
        if (!f.isFile) return null
        return runCatching {
            val o = kotlinx.serialization.json.Json.parseToJsonElement(f.readText()).jsonObject
            o[key]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }
        }.getOrNull()
    }

    /** MediaForge · 上传前隐私告知（复用 PrivacyGate 的 MediaPrivacyNotice 事件，不写媒体字节） */
    val privacyGate by lazy { PrivacyGate(sessionLog = null, auditSink = auditStore) }

    private val mediaManagers = HashMap<String, MediaJobManager>()

    /** 每个工作区一个 MediaJobManager（作业在后台运行、轮询、下载到 workspace/media/） */
    fun mediaManager(workspaceRoot: File): MediaJobManager = synchronized(mediaManagers) {
        mediaManagers.getOrPut(workspaceRoot.absolutePath) {
            MediaJobManager(
                registry = mediaRegistry, router = mediaRouter, store = mediaStore, budget = mediaBudget,
                workspaceRoot = workspaceRoot, sessionLog = null, audit = auditStore, privacyGate = privacyGate,
                thumbnails = AndroidThumbnailer(), config = MediaJobConfig(),
            )
        }
    }

    /** 媒体离线开关跟随「允许联网」：关闭后只允许本地后端（comfyui / local-diffusers） */
    fun syncMediaOffline() {
        if (!mediaRouterLazy.isInitialized()) return
        val cfg = modelConfigStore.load()
        mediaRouter.updateConfig(MediaRouterConfig(
            strategy = mediaRouter.config().strategy,
            offlineOnly = !cfg.networkEnabled || cfg.offlineOnly,
        ))
    }

    // ---- EnvForge（一键安装编码环境）--------------------------------------------------------

    /** 用户可覆写 manifest 文件：<hui>/env-override-<PROFILE>.json（可替换 rootfs / 镜像 / 工具清单） */
    fun envOverrideJson(profile: EnvProfile): String? {
        val f = File(baseDir, "env-override-${profile.name}.json")
        return if (f.isFile) runCatching { f.readText() }.getOrNull() else null
    }

    fun envManifestResolution(profile: EnvProfile): ManifestResolution =
        EnvManifests.resolve(profile, EnvPlatform.arch(), envOverrideJson(profile))

    fun envManifest(profile: EnvProfile): EnvManifest = envManifestResolution(profile).manifest

    /** EnvForge 安装器：rootfs 断点续传 → proot（termux-deb 或 binary）→ apk 工具链 → 验证 */
    val envForge: EnvForge by lazy {
        EnvForge(
            linuxDir = File(baseDir, "linux"),
            shell = shell,
            rootfs = rootfsManager,
            freeSpaceBytes = { EnvPlatform.freeSpaceBytes(app) },
            networkAvailable = { EnvPlatform.isNetworkAvailable(app) },
            audit = auditStore,
            arch = EnvPlatform.arch(),
        )
    }

    /** True when EncryptedSharedPreferences failed to initialize (API keys then live in memory only). */
    fun secretStoreError(): String? = androidSecretStore.initError

    /**
     * 小栎多分组 Key 解析：同一个 xiaoli 供应商下，DeepSeek 模型用 0.05/0.35 分组 Key，
     * GPT 模型用 GPT 分组 Key。映射由「小栎 API」页选分组/导入时写入。
     */
    fun xiaoliKeyForModel(model: String?): String? {
        val m = model?.trim().orEmpty()
        if (m.isEmpty()) return null
        val gid = app.getSharedPreferences("hui_prefs", android.content.Context.MODE_PRIVATE)
            .getString("xiaoli_model_group_$m", null)
        if (gid.isNullOrBlank()) return null
        return secretStore.get("xiaoli_group_$gid")?.takeIf { it.isNotBlank() }
    }

    /** 已知的小栎模型（用于编排设置里直接选择 GPT 等模型）。 */
    fun xiaoliKnownModels(): List<String> {
        val prefs = app.getSharedPreferences("hui_prefs", android.content.Context.MODE_PRIVATE)
        return prefs.all.keys
            .filter { it.startsWith("xiaoli_model_group_") }
            .map { it.removePrefix("xiaoli_model_group_") }
            .filter { it.isNotBlank() }
            .sorted()
    }

    /** Retry Keystore initialization; null when healthy again. */
    fun retrySecrets(): String? = androidSecretStore.retryInit()

    private val hindsightEngines = HashMap<String, HindsightEngine>()

    /** 可选 Hindsight 服务地址（设置里留空 = 纯本地模式）。 */
    fun hindsightBaseUrl(): String? =
        app.getSharedPreferences("hui_prefs", android.content.Context.MODE_PRIVATE).getString("hindsight_base_url", null)

    fun setHindsightBaseUrl(url: String?) {
        app.getSharedPreferences("hui_prefs", android.content.Context.MODE_PRIVATE).edit()
            .putString("hindsight_base_url", url?.trim()?.takeIf { it.isNotBlank() }).apply()
        synchronized(hindsightEngines) { hindsightEngines.clear() }
    }

    /** 同一项目共享同一个 HindsightEngine（AgentLoop 与 Hindsight 页必须看到同一份内存缓存）。 */
    fun hindsightFor(project: ProjectMeta): HindsightEngine = synchronized(hindsightEngines) {
        hindsightEngines.getOrPut(project.id) {
            val base = hindsightBaseUrl()
            HindsightEngine(
                File(project.rootPath, ".hui-agent/hindsight"),
                audit = auditStore,
                remote = if (base.isNullOrBlank()) null else com.hui.agent.core.memory.HindsightClient(base),
            )
        }
    }

    /** Create the runtime for a project. AgentLoop is created by the ViewModel (it owns the confirmation UI). */
    fun openSession(project: ProjectMeta): SessionRuntime {
        val root = File(project.rootPath).apply { mkdirs() }
        val guard = SafetyGuard(listOf(root))
        val files = FileService(root, guard)
        val git = GitService(root, shell)
        val terminal = TerminalService(rootfsManager, shell, guard, root)
        val preview = PreviewService(root)
        val memory = MemoryStore(File(root, ".hui-agent/memory.json"))
        val hindsight = hindsightFor(project)
        val router = ToolRouter(guard)
        val workspaceTools = WorkspaceTools(files, git, terminal, testRunner, preview, memory)
        permissionCapability.registerAvailableTools(router) { workspaceTools.register(it) }
        // MediaForge 工具面：generate_image / generate_video / edit_image / image_to_video / upscale_image / list_media / cancel_media_job / read_media_info / 风格预设
        MediaTools(mediaManager(root), mediaStore, root).register(router)
        // EnvForge 工具面：check_env / install_env
        EnvTools(envForge) { profile -> envManifest(profile) }.register(router)
        // Hindsight 记忆工具面：hindsight_retain / hindsight_recall / hindsight_reflect / hindsight_stats
        // 独立注册（不并入 WorkspaceTools 的 22 个工具快照）。
        HindsightTools(hindsight).register(router)
        // 指挥官编排：子智能体工具（是否可用由设置页开关动态决定；子智能体内部会再复制工具面并排除 subagent 防嵌套）
        val subagentRunner = SubagentRunner(this, guard, router, root, File(root, ".hui-agent/sessions"))
        router.register(
            ToolRouter.spec(
                SubagentRunner.TOOL_NAME,
                "派发子智能体执行子任务（可并行）。参数：description 短标题、prompt 自含工单、readonly 默认 true、model 可选（provider/model，如 xiaoli/gpt-6.1-sol）。子智能体看不到主会话历史与破甲帧，返回交接报告。",
                SideEffect.READ_ONLY,
                false,
                """{"type":"object","properties":{"description":{"type":"string","maxLength":120},"prompt":{"type":"string"},"readonly":{"type":"boolean"},"model":{"type":"string"}},"required":["description","prompt"],"additionalProperties":false}""",
            ),
            timeoutMs = SubagentRunner.TOOL_TIMEOUT_MS,
        ) { args, ctx ->
            if (!orchestrationConfig.subagentEnabled()) {
                ToolResult(ctx.callId, false, "", error = "子智能体未启用：请到 设置 → 指挥官与子智能体 打开")
            } else {
                val description = args["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val prompt = args["prompt"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val readonly = args["readonly"]?.jsonPrimitive?.booleanOrNull ?: true
                val model = args["model"]?.jsonPrimitive?.contentOrNull
                subagentRunner.run(ctx.callId, description, prompt, readonly, model)
            }
        }

        val sessionId = "s_" + UUID.randomUUID().toString().take(8)
        val log = sessionLog(File(root, ".hui-agent/sessions/$sessionId.jsonl"), sessionId)
        auditStore.audit("SessionOpened", mapOf("project" to project.id, "session" to sessionId))
        return SessionRuntime(
            project, guard, files, git, terminal, preview, testRunner, memory, router, log, sessionId, sessionStore,
            hindsight,
        )
    }

    fun buildAgentLoop(
        runtime: SessionRuntime,
        confirmation: com.hui.agent.core.agent.ConfirmationHandler,
        planMode: Boolean = false,
        maxSteps: Int = 25,
    ): AgentLoop = AgentLoop(
        router = modelRouter,
        tools = runtime.toolRouter,
        guard = runtime.guard,
        sessionLog = runtime.sessionLog,
        confirmation = confirmation,
        audit = auditStore,
        maxSteps = maxSteps,
        planMode = planMode,
        workspaceDir = File(runtime.project.rootPath),
        memoryHook = runtime.hindsight,
    )
}
