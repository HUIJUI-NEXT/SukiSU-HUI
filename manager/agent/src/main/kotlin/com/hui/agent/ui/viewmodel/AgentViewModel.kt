package com.hui.agent.ui.viewmodel

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hui.agent.AppContainer
import com.hui.agent.HuiManagerConfirmation
import com.hui.agent.SessionRuntime
import com.hui.agent.core.agent.*
import com.hui.agent.core.armor.HuiSessionMode
import com.hui.agent.core.model.protocol.ChatMessage
import com.hui.agent.core.model.protocol.ContentBlock
import com.hui.agent.core.model.protocol.SideEffect
import com.hui.agent.core.model.protocol.ToolResult
import com.hui.agent.core.agent.AttachmentUi
import com.hui.agent.core.env.EnvTools
import com.hui.agent.core.media.MediaTools
import com.hui.agent.core.memory.HindsightTools
import com.hui.agent.core.storage.SessionHistory
import com.hui.agent.core.workspace.WorkspaceTools
import com.hui.agent.orchestration.SubagentRunner
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import com.hui.agent.core.orchestration.CommanderDirective
import com.hui.agent.core.session.SessionLog
import com.hui.agent.core.storage.ChatSessionMeta
import com.hui.agent.core.storage.ChatSessionStore
import com.hui.agent.core.storage.ProjectMeta
import com.hui.agent.core.storage.AttachmentStreamLimiter
import com.hui.agent.core.workspace.MemoryStore
import com.hui.agent.core.safety.SafetyGuard
import com.hui.agent.core.workspace.FileService
import com.hui.agent.core.workspace.GitService
import com.hui.agent.core.workspace.TerminalService
import com.hui.agent.core.workspace.PreviewService
import com.hui.agent.core.workspace.RegressionOutcome
import com.hui.agent.core.workspace.RegressionState
import com.hui.agent.ui.state.FileHeatBus
import com.hui.agent.ui.state.RegressionStatusBus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream

/**
 * Drives AgentChatScreen. Owns the runtime + AgentLoop for the active project,
 * exposes TurnState as StateFlow and answers the loop's ConfirmationHandler with UI decisions.
 *
 * 超越迭代新增：
 *  - F1：TurnEnded 后自动创建检查点；restoreCheckpoint / branchFromCheckpoint / listCheckpoints
 *  - F2：ToolBudget 快照（budgetSnapshot）供预算环与面板展示
 *  - F3：压缩报告随 TurnState.compactions 暴露
 *  - F4：ShadowRunner 由 AppContainer 注入 AgentLoop；影子方案随 TurnState.shadowPlans 暴露
 *  - F5：回归结果通过 RegressionStatusBus 广播给 DiffReview / Terminal 顶部徽章
 *  - F6：skipStep / insertIntervention / retryStep（Step 编辑模式动作）
 */
private data class RestorePayload(
    val messages: List<ChatMessage>,
    val maxTurn: Int,
    val uiTexts: Map<Int, String>,
    val uiAttachments: Map<Int, List<AttachmentUi>>,
)

/** 对话附件（图片或任意格式文件），最多 20 个。 */
@Immutable
data class ChatAttachment(
    val id: String,
    val name: String,
    val mime: String,
    val bytes: Long,
    val path: String,
    val isImage: Boolean,
    /** 图片：缩到 ≤1024px 的 JPEG data URL（发给模型）；非图片为 null */
    val dataUrl: String? = null,
    /** 文本类文件：前 12000 字预览；非文本为 null */
    val textPreview: String? = null,
) {
    fun toUi(): AttachmentUi = AttachmentUi(id, name, mime, bytes, path, isImage)
}

class AgentViewModel(private val container: AppContainer) : ViewModel(), ConfirmationHandler {

    private val _state = MutableStateFlow(TurnState())
    val state: StateFlow<TurnState> = _state.asStateFlow()

    private val _confirmation = MutableStateFlow<ConfirmationUi?>(null)
    val confirmation: StateFlow<ConfirmationUi?> = _confirmation.asStateFlow()

    private val _banner = MutableStateFlow<String?>(null)
    val banner: StateFlow<String?> = _banner.asStateFlow()

    /** F1 · 已恢复/已分支提示（显示在对话流顶部） */
    private val _restoreNotice = MutableStateFlow<String?>(null)
    val restoreNotice: StateFlow<String?> = _restoreNotice.asStateFlow()

    /** F1 · 当前会话的检查点列表（按时间升序） */
    private val _checkpoints = MutableStateFlow<List<Checkpoint>>(emptyList())
    val checkpoints: StateFlow<List<Checkpoint>> = _checkpoints.asStateFlow()

    /** F2 · 预算快照 */
    private val _budgetSnapshot = MutableStateFlow<BudgetSnapshot?>(null)
    val budgetSnapshot: StateFlow<BudgetSnapshot?> = _budgetSnapshot.asStateFlow()

    /** 会话模式：普通模式不注入破甲，无限制模式注入内置破甲。 */
    private val _sessionMode = MutableStateFlow(HuiSessionMode.NORMAL)
    val sessionMode: StateFlow<HuiSessionMode> = _sessionMode.asStateFlow()

    /** 对话列表（旧对话，最新在前） */
    private val _sessions = MutableStateFlow<List<ChatSessionMeta>>(emptyList())
    val sessions: StateFlow<List<ChatSessionMeta>> = _sessions.asStateFlow()

    /** 项目/会话切换期间为 true；UI 可据此避免把旧项目草稿写入新会话。 */
    private val _sessionLoading = MutableStateFlow(false)
    val sessionLoading: StateFlow<Boolean> = _sessionLoading.asStateFlow()

    /** 输入区待发送附件（≤20） */
    private val _attachments = MutableStateFlow<List<ChatAttachment>>(emptyList())
    val attachments: StateFlow<List<ChatAttachment>> = _attachments.asStateFlow()

    private val prefs = container.app.getSharedPreferences("hui_prefs", Context.MODE_PRIVATE)

    /** 触觉只在这几处：写操作确认（弹窗内触发）、工具失败、动作提取失败。 */
    private val _haptics = MutableSharedFlow<com.hui.agent.ui.theme.HuiHapticEvent>(extraBufferCapacity = 8)
    val haptics: SharedFlow<com.hui.agent.ui.theme.HuiHapticEvent> = _haptics.asSharedFlow()
    private val vibratedToolCalls = HashSet<String>()
    private val vibratedExtractSteps = HashSet<String>()

    private var pending: CompletableDeferred<ConfirmationDecision>? = null
    private var runtime: SessionRuntime? = null
    /** The project selected by the UI. A branch keeps this id while using an isolated root. */
    private var attachedProject: ProjectMeta? = null
    private var targetProjectId: String? = null
    private var sessionStore: ChatSessionStore? = null
    private var currentSessionId: String? = null
    private var loop: AgentLoop? = null
    private var budget: ToolBudget? = null
    private var stateJob: Job? = null
    private var eventJob: Job? = null
    private var lastPrompt: String = ""
    /** 重试快照（上一次已接受发送的文本 / 附件 / 模型文本 / 图片块 / UI 附件） */
    private var lastAttachments: List<ChatAttachment> = emptyList()
    private var lastModelText: String = ""
    private var lastBlocks: List<ContentBlock> = emptyList()
    private var lastAttachUi: List<AttachmentUi> = emptyList()
    /** 切换世代：异步 install 结果回来时如果世代已变（又切了会话/项目），直接丢弃 */
    @Volatile private var switchGen = 0
    /** 列表刷新序号：只允许最新一次 list 结果回写，避免旧项目/旧请求覆盖新项目 sessions。 */
    private var sessionsGen = 0
    /** 附件列表代次：clearAttachments 后丢弃仍在途的导入，避免清空后又被迟到结果填回。 */
    private var attachmentsGen = 0
    /** 最近一次恢复/分支工作区操作任务。 */
    private var restoreJob: Job? = null
    /** 工作区恢复/分支互斥：阻塞 IO 不能中途停止，必须靠串行保证不会并发改写同一工作区/会话。 */
    private val restoreMutex = Mutex()
    private val importMutex = Mutex()

    val planMode: Boolean get() = loop?.planMode ?: false
    val maxSteps: Int get() = loop?.maxSteps ?: 25
    val isRunning: Boolean get() = loop?.isRunning == true
    val attachedProjectId: String? get() = runtime?.project?.id
    val sessionId: String? get() = runtime?.sessionId
    val workspaceDir: File? get() = runtime?.project?.let { File(it.rootPath) }

    /** 当前对话 id（与 UI 的 currentSession 同源；删除当前会话时为 null）。 */
    val currentSession get() = _currentSession.asStateFlow()
    private val _currentSession = MutableStateFlow<String?>(null)

    fun attach(project: ProjectMeta, initialSessionId: String? = null, planMode: Boolean = false, maxSteps: Int = 25) {
        // 同一项目已就绪：仅在需要切换会话时直接打开旧对话
        if (runtime != null && runtime?.project?.id == project.id &&
            canonicalPath(runtime?.project?.rootPath) == canonicalPath(project.rootPath) && loop != null) {
            if (!initialSessionId.isNullOrBlank()) openConversation(initialSessionId)
            return
        }
        targetProjectId = project.id
        detach()
        attachedProject = project
        _sessionLoading.value = true
        val gen = ++switchGen
        val initialMode = HuiSessionMode.fromStored(prefs.getString(modeKey(project.id), null))
        _sessionMode.value = initialMode
        viewModelScope.launch {
            val rt = withContext(Dispatchers.IO) { runCatching { container.openSession(project) }.getOrNull() }
            if (gen != switchGen) return@launch
            if (rt == null) { _sessionLoading.value = false; _banner.value = "无法打开项目工作区（路径不可用）"; return@launch }
            val store = ChatSessionStore(File(project.rootPath, ".hui-agent/sessions"))
            sessionStore = store
            val mode = HuiSessionMode.fromStored(prefs.getString(modeKey(project.id), null))
            _sessionMode.value = mode
            installLoop(rt, rt.sessionId, rt.sessionLog, restore = null, mode = mode, planMode = planMode, maxSteps = maxSteps)
            val checkpoints = withContext(Dispatchers.IO) {
                runCatching { container.checkpointManager.listCheckpoints(rt.sessionId) }.getOrDefault(emptyList())
            }
            if (gen != switchGen) return@launch
            _checkpoints.value = checkpoints
            refreshSessions()
            val wanted = initialSessionId?.takeIf { it.isNotBlank() }
                ?: prefs.getString(lastSessionKey(project.id), null)?.takeIf { it.isNotBlank() && store.exists(it) }
            when {
                wanted == null -> _sessionLoading.value = false
                !store.isValidId(wanted) -> { _sessionLoading.value = false; _banner.value = "会话不存在" }
                else -> openConversationInternal(wanted, force = false)
            }
        }
    }

    private fun canonicalPath(path: String?): String? =
        path?.takeIf { it.isNotBlank() }?.let { p -> runCatching { File(p).canonicalPath }.getOrNull() }

    private fun lastSessionKey(projectId: String) = "last_session_$projectId"

    private fun currentProjectId(): String? = runtime?.project?.id ?: targetProjectId ?: attachedProject?.id

    private fun sessionTitleKey(projectId: String, sessionId: String) = "session_title_${projectId}_$sessionId"

    /** 项目内自定义标题；旧版全局 key 首次读取时迁移到项目作用域，避免不同项目同名会话串标题。 */
    private fun sessionTitleFor(projectId: String, sessionId: String): String? {
        val scoped = prefs.getString(sessionTitleKey(projectId, sessionId), null)
        if (!scoped.isNullOrBlank()) return scoped
        val legacy = prefs.getString("session_title_$sessionId", null)
        if (!legacy.isNullOrBlank()) {
            prefs.edit().putString(sessionTitleKey(projectId, sessionId), legacy).remove("session_title_$sessionId").apply()
            return legacy
        }
        return null
    }

    /**
     * 安装/替换 AgentLoop：绑定 rt + sessionId + sessionLog；restore != null 时恢复旧对话历史。
     * 旧 loop 先 cancel，state/event 收集器重挂到新 loop。
     */
    private fun installLoop(
        rtIn: SessionRuntime,
        sessionId: String,
        log: SessionLog,
        restore: RestorePayload?,
        mode: HuiSessionMode,
        planMode: Boolean,
        maxSteps: Int,
    ) {
        val rt = rtIn.copy(sessionId = sessionId, sessionLog = log)
        runtime = rt
        currentSessionId = sessionId
        _currentSession.value = sessionId
        val b = container.newBudget()
        budget = b
        _budgetSnapshot.value = b.snapshot()
        val l = AgentLoop(
            router = container.modelRouter,
            tools = rt.toolRouter,
            guard = rt.guard,
            sessionLog = log,
            confirmation = this@AgentViewModel,
            audit = container.auditStore,
            maxSteps = maxSteps,
            planMode = planMode,
            workspaceDir = File(rt.project.rootPath),
            budget = b,
            shadow = container.shadowRunner,
            regression = container.newRegressionPipeline(log),
            commanderDirectiveProvider = {
                val cfg = container.orchestrationConfig
                if (cfg.enabled() && cfg.subagentEnabled()) {
                    val labels = (container.modelConfigStore.toRoutingConfig().targets.map { "${it.providerId}/${it.model}" } +
                        container.xiaoliKnownModels().map { "xiaoli/$it" }).distinct()
                    val gptHint = labels.firstOrNull { it.contains("gpt", ignoreCase = true) } ?: "xiaoli/gpt-6.1-sol"
                    CommanderDirective.build(cfg.maxSubtasks(), labels, gptHint)
                } else ""
            },
            commanderModeProvider = {
                val cfg = container.orchestrationConfig
                cfg.enabled() && cfg.subagentEnabled()
            },
            memoryHook = rt.hindsight,
        )
        l.attachScope(viewModelScope)
        l.setArmorEnabled(mode.armorEnabled)
        if (restore != null) l.restoreHistory(restore.messages, sessionId, restore.maxTurn, restore.uiAttachments, restore.uiTexts)
        else l.attachSessionId(sessionId)
        loop = l
        val gen = switchGen
        val rootPath = rt.project.rootPath
        fun alive() = gen == switchGen && runtime?.sessionId == sessionId && runtime?.project?.rootPath == rootPath
        stateJob?.cancel()
        stateJob = viewModelScope.launch { l.state.collect { if (alive()) _state.value = it } }
        eventJob?.cancel()
        eventJob = viewModelScope.launch {
            l.events.collect { ev ->
                if (!alive()) return@collect
                when (ev) {
                    is AgentEvent.TurnStarted -> refreshSessions()
                    is AgentEvent.ActionExtractionFailed -> {
                        if (vibratedExtractSteps.add("${ev.attempt}:${ev.reason}")) {
                            _haptics.tryEmit(com.hui.agent.ui.theme.HuiHapticEvent.ACTION_EXTRACT_FAILED)
                        }
                    }
                    is AgentEvent.ToolCallFinished -> {
                        refreshBudget()
                        if (!ev.result.ok && vibratedToolCalls.add(ev.call.id)) {
                            _haptics.tryEmit(com.hui.agent.ui.theme.HuiHapticEvent.TOOL_FAILED)
                        }
                        // A3 · 记录被修改的文件路径，供编辑器文件树脉冲
                        if (ev.result.ok) {
                            val touched = touchedFiles(ev.call)
                            if (touched.isNotEmpty()) FileHeatBus.publish(touched)
                        }
                    }
                    is AgentEvent.ToolCallStarted -> refreshBudget()
                    is AgentEvent.TurnBudgetExceeded -> refreshBudget()
                    is AgentEvent.RegressionStateChanged -> {
                        RegressionStatusBus.publish(ev.outcome)
                        refreshBudget()
                    }
                    is AgentEvent.TurnEnded -> {
                        refreshBudget()
                        createCheckpointForTurn(rt, l, ev.turn)
                        refreshSessions()
                    }
                    is AgentEvent.TurnFailed, is AgentEvent.TurnCancelled -> refreshBudget()
                    else -> Unit
                }
            }
        }
    }

    // ---- 对话管理：新开 / 列表 / 切换 / 删除 --------------------------------------------

    fun refreshSessions() {
        val store = sessionStore ?: return
        val projectId = currentProjectId() ?: ""
        val gen = ++sessionsGen
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { runCatching { store.list() }.getOrDefault(emptyList()) }
            if (gen != sessionsGen || sessionStore !== store) return@launch
            _sessions.value = list.map { m ->
                val ov = sessionTitleFor(projectId, m.id)
                if (!ov.isNullOrBlank()) m.copy(title = ov) else m
            }
        }
    }

    /** 重命名对话（用户自定义标题存在 prefs，覆盖自动提取的标题）。 */
    fun renameConversation(sessionId: String, title: String) {
        val store = sessionStore ?: return
        val projectId = currentProjectId() ?: return
        if (!store.isValidId(sessionId)) return
        val t = title.trim().take(60)
        val scoped = sessionTitleKey(projectId, sessionId)
        if (t.isBlank()) prefs.edit().remove(scoped).remove("session_title_$sessionId").apply()
        else prefs.edit().putString(scoped, t).remove("session_title_$sessionId").apply()
        refreshSessions()
    }

    /** 导出对话为 Markdown 到 <项目>/.hui-agent/exports/<sid>.md。 */
    fun exportConversation(sessionId: String) {
        val store = sessionStore ?: return
        val rt = runtime ?: return
        val rootPath = rt.project.rootPath
        if (!store.isValidId(sessionId)) {
            _banner.value = "导出失败（会话不存在或目录不可写）"
            return
        }
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) {
                runCatching {
                    require(store.exists(sessionId)) { "会话不存在" }
                    val h = store.history(sessionId)
                    val sb = StringBuilder("# HUI Agent 对话导出\n\n会话：$sessionId\n\n")
                    for (m in h.messages) {
                        sb.append("## ").append(if (m.role == "user") "用户" else "HUI Agent").append("\n\n")
                        sb.append(m.text.ifBlank { "（附件）" }).append("\n\n")
                        for (a in m.attachments) sb.append("- 附件：").append(a.name).append(" (").append(a.mime).append(", ").append(a.bytes).append("B)\n")
                        if (m.attachments.isNotEmpty()) sb.append("\n")
                    }
                    val dir = File(rootPath, ".hui-agent/exports").apply { mkdirs() }
                    val f = File(dir, "$sessionId.md")
                    f.writeText(sb.toString())
                    f.absolutePath
                }.getOrNull()
            }
            if (sessionStore === store && runtime?.project?.rootPath == rootPath) {
                _banner.value = if (path == null) "导出失败（会话不存在或目录不可写）" else "已导出 Markdown：$path"
            }
        }
    }

    /** 新开对话：取消当前 loop，新建 sessionId + 空历史。 */
    fun newConversation() {
        val rt = runtime ?: return
        val store = sessionStore ?: return
        val pm = planMode
        val ms = loop?.maxSteps ?: 25
        ++switchGen
        ++attachmentsGen
        restoreJob?.cancel()
        restoreJob = null
        loop?.cancel()
        stateJob?.cancel()
        eventJob?.cancel()
        loop = null
        val sid = store.newSessionId()
        val log = container.sessionLog(File(rt.project.rootPath, ".hui-agent/sessions/$sid.jsonl"), sid)
        _attachments.value = emptyList()
        clearRetrySnapshot()
        installLoop(rt, sid, log, restore = null, mode = _sessionMode.value, planMode = pm, maxSteps = ms)
        _sessionLoading.value = false
        rt.project.id.let { prefs.edit().remove(lastSessionKey(it)).apply() }
        _banner.value = "已新开对话"
        val gen = switchGen
        viewModelScope.launch {
            val cps = withContext(Dispatchers.IO) {
                runCatching { container.checkpointManager.listCheckpoints(sid) }.getOrDefault(emptyList())
            }
            if (gen == switchGen && sessionStore === store && runtime?.sessionId == sid) {
                _checkpoints.value = cps
                refreshSessions()
            }
        }
    }

    /** 选择旧对话：读取会话日志 → 恢复历史（含附件）→ 接着聊。force = 强制重载（检查点回滚后）。 */
    fun openConversation(sessionId: String, force: Boolean = false) {
        openConversationInternal(sessionId, force)
    }

    private fun openConversationInternal(
        sessionId: String,
        force: Boolean,
        planModeOverride: Boolean? = null,
        maxStepsOverride: Int? = null,
        quietSuccess: Boolean = false,
    ) {
        val rt = runtime ?: return
        val store = sessionStore ?: return
        if (!store.isValidId(sessionId)) { _banner.value = "会话不存在"; return }
        if (sessionId == currentSessionId && loop != null && !force) return
        val pm = planModeOverride ?: planMode
        val ms = maxStepsOverride ?: loop?.maxSteps ?: 25
        val projectId = rt.project.id
        val rootPath = rt.project.rootPath
        val previous = currentSessionId
        val mode = _sessionMode.value
        val gen = ++switchGen
        ++attachmentsGen
        _sessionLoading.value = true
        loop?.cancel()
        stateJob?.cancel()
        eventJob?.cancel()
        loop = null
        viewModelScope.launch {
            val exists = withContext(Dispatchers.IO) { store.exists(sessionId) }
            if (!isCurrentOpen(gen, store, rootPath)) return@launch
            if (!exists) {
                failOpen(gen, store, rootPath, previous, sessionId, "会话不存在或已被删除")
                return@launch
            }
            val hist = withContext(Dispatchers.IO) { runCatching { store.history(sessionId) }.getOrNull() }
            if (!isCurrentOpen(gen, store, rootPath)) return@launch
            // exists 与 history 之间文件可能被并发删除：history 对缺失文件返回空历史，必须复查。
            val stillExists = if (hist == null) false else withContext(Dispatchers.IO) { store.exists(sessionId) }
            if (!isCurrentOpen(gen, store, rootPath)) return@launch
            if (hist == null || !stillExists) {
                failOpen(gen, store, rootPath, previous, sessionId, if (hist == null) "读取会话失败" else "会话不存在或已被删除")
                return@launch
            }
            val payload = toRestorePayload(hist)
            val log = container.sessionLog(File(rootPath, ".hui-agent/sessions/$sessionId.jsonl"), sessionId)
            _attachments.value = emptyList()
            clearRetrySnapshot()
            installLoop(rt, sessionId, log, restore = payload, mode = mode, planMode = pm, maxSteps = ms)
            _sessionLoading.value = false
            prefs.edit().putString(lastSessionKey(projectId), sessionId).apply()
            val cps = withContext(Dispatchers.IO) {
                runCatching { container.checkpointManager.listCheckpoints(sessionId) }.getOrDefault(emptyList())
            }
            if (!isCurrentOpen(gen, store, rootPath) || runtime?.sessionId != sessionId) return@launch
            _checkpoints.value = cps
            refreshSessions()
            if (!quietSuccess) {
                _banner.value = if (hist.messages.isEmpty()) "已打开对话（暂无历史）" else "已载入旧对话（${hist.messages.size} 条消息）"
            }
        }
    }

    private fun isCurrentOpen(gen: Int, store: ChatSessionStore, rootPath: String): Boolean =
        gen == switchGen && sessionStore === store && runtime?.project?.rootPath == rootPath

    /** 打开失败：结束 loading；若仍是同一世代/项目，尝试回到打开前的会话，避免 loop 悬空。 */
    private fun failOpen(gen: Int, store: ChatSessionStore, rootPath: String, previous: String?, failedSessionId: String, message: String) {
            if (!isCurrentOpen(gen, store, rootPath)) return
            _banner.value = message
            if (previous != null && previous != failedSessionId && loop == null && store.isValidId(previous) &&
                runCatching { store.exists(previous) }.getOrDefault(false)) {
                openConversationInternal(previous, force = true, quietSuccess = true)
                // openConversationInternal 会在成功时覆盖 banner；失败原因必须保留给用户。
                _banner.value = message
            } else {
                // 没有可回退的旧会话：不能让 runtime 悬空（loop = null 会让 UI 一直停在加载/不可发送）。
                if (loop == null && runtime != null && sessionStore != null) newConversation()
                _sessionLoading.value = false
                _banner.value = message
            }
    }

    fun deleteConversation(sessionId: String) {
        val store = sessionStore ?: return
        val rt = runtime ?: return
        val projectId = rt.project.id
        val rootPath = rt.project.rootPath
        val isCurrent = sessionId == currentSessionId
        val previous = currentSessionId
        val gen = if (isCurrent) ++switchGen else switchGen
        if (isCurrent) {
            ++attachmentsGen
            loop?.cancel()
            stateJob?.cancel()
            eventJob?.cancel()
            loop = null
            currentSessionId = null
            _currentSession.value = null
            _sessionLoading.value = true
        }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { store.delete(sessionId) }.getOrDefault(false) }
            val sameProject = sessionStore === store && runtime?.project?.rootPath == rootPath
            if (!ok) {
                if ((!isCurrent || gen == switchGen) && sameProject) {
                    _banner.value = "删除失败（文件被占用或已删除）"
                    if (isCurrent) {
                        if (previous != null && loop == null && store.isValidId(previous) && runCatching { store.exists(previous) }.getOrDefault(false)) {
                            openConversationInternal(previous, force = true, quietSuccess = true)
                            _banner.value = "删除失败（文件被占用或已删除）"
                        } else {
                            _sessionLoading.value = false
                        }
                    }
                    refreshSessions()
                }
                return@launch
            }
            if (prefs.getString(lastSessionKey(projectId), null) == sessionId) prefs.edit().remove(lastSessionKey(projectId)).apply()
            prefs.edit().remove(sessionTitleKey(projectId, sessionId)).remove("session_title_$sessionId").apply()
            if ((isCurrent && gen != switchGen) || !sameProject) {
                // 删除 IO 期间已切到别的项目/会话：只清理被删会话的元数据，绝不碰当前项目。
                return@launch
            }
            // 非当前会话的删除期间，用户可能刚好打开了它：此时按“删除当前会话”处理。
            val deletingCurrent = isCurrent || currentSessionId == sessionId
            if (deletingCurrent) {
                if (!isCurrent) {
                    ++attachmentsGen
                    loop?.cancel()
                    stateJob?.cancel()
                    eventJob?.cancel()
                    loop = null
                    currentSessionId = null
                    _currentSession.value = null
                }
                newConversation()
            }
            refreshSessions()
            _banner.value = "已删除对话"
        }
    }

    // ---- 附件（任意格式，最多 20 个） ---------------------------------------------------

    /**
     * 把相册/文件选择器返回的 URI 复制到工作区 `.hui-agent/attachments/<sid>/`；最多 20 个。
     * 串行导入（Mutex），并在结果回写前校验 世代 + 会话 + 项目，切走后丢弃迟到结果并清理副本。
     */
    fun addAttachments(uris: List<Uri>) {
        if (_sessionLoading.value) return
        val rt = runtime ?: return
        val sid = currentSessionId ?: return
        val gen = switchGen
        val attGen = attachmentsGen
        val rootPath = rt.project.rootPath
        if (uris.isEmpty()) return
        viewModelScope.launch {
            importMutex.withLock {
                if (!isCurrentAttachments(gen, attGen, sid, rootPath)) return@withLock
                val room = MAX_ATTACHMENTS - _attachments.value.size
                if (room <= 0) { _banner.value = "附件已达上限 20 个"; return@withLock }
                val take = uris.take(room)
                val overflow = uris.size - take.size
                val alreadyBytes = _attachments.value.sumOf { it.bytes }
                val copied = ArrayList<ChatAttachment>()
                val limitNotice: String? = try {
                    withContext(Dispatchers.IO) {
                        copyAttachments(take, rootPath, sid, alreadyBytes, copied, isCurrent = { isCurrentAttachments(gen, attGen, sid, rootPath) })
                    }
                } catch (cancel: CancellationException) {
                    // ViewModel 已清理 / 协程被取消：不会再有调用方接手这些副本，必须立即清理。
                    withContext(NonCancellable + Dispatchers.IO) { copied.forEach { runCatching { File(it.path).delete() } } }
                    throw cancel
                }
                val added = copied
                if (!isCurrentAttachments(gen, attGen, sid, rootPath)) {
                    // 已切换项目/会话：丢弃迟到结果并清理副本
                    withContext(NonCancellable + Dispatchers.IO) { added.forEach { runCatching { File(it.path).delete() } } }
                    return@withLock
                }
                if (added.isEmpty()) {
                    _banner.value = limitNotice ?: "附件读取失败（未能复制文件）"
                    return@withLock
                }
                _attachments.value = (_attachments.value + added).take(MAX_ATTACHMENTS)
                _banner.value = when {
                    overflow > 0 -> "最多 20 个附件，已忽略多余的 $overflow 个"
                    limitNotice != null -> limitNotice
                    else -> null
                }
            }
        }
    }

    private fun isCurrentAttachments(gen: Int, attGen: Int, sid: String, rootPath: String): Boolean =
        gen == switchGen && attGen == attachmentsGen && currentSessionId == sid && runtime?.project?.rootPath == rootPath

    /** 复制 + 预处理的 IO 部分（在 Dispatchers.IO 线程调用）。 */
    private fun copyAttachments(
        uris: List<Uri>,
        rootPath: String,
        sid: String,
        existingBytes: Long,
        out: MutableList<ChatAttachment>,
        isCurrent: () -> Boolean,
    ): String? {
        val resolver = container.app.contentResolver
        val dir = File(rootPath, ".hui-agent/attachments/$sid").apply { mkdirs() }
        var totalBytes = existingBytes.coerceAtLeast(0L)
        var notice: String? = null
        for ((idx, uri) in uris.withIndex()) {
            if (!isCurrent()) break
            var dest: File? = null
            try {
                var name = "file_${System.currentTimeMillis()}_$idx"
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        c.getString(0)?.takeIf { it.isNotBlank() }?.let { name = it }
                    }
                }
                val mime = resolver.getType(uri) ?: guessMime(name)
                val safeName = name.replace(Regex("[\\/:*?\"<>|\\u0000]"), "_").take(80)
                val target = File(dir, "${java.util.UUID.randomUUID()}_$safeName").also { dest = it }
                val copied = resolver.openInputStream(uri)?.use { ins ->
                    val guarded = object : FilterInputStream(ins) {
                        override fun read(): Int {
                            if (!isCurrent()) throw StaleImportException()
                            return super.read()
                        }
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            if (!isCurrent()) throw StaleImportException()
                            return super.read(b, off, len)
                        }
                    }
                    target.outputStream().use { output ->
                        AttachmentStreamLimiter.copy(guarded, output, totalBytes, MAX_ATTACHMENT_SINGLE_BYTES, MAX_ATTACHMENT_TOTAL_BYTES)
                    }
                } ?: error("无法读取所选文件")
                if (copied <= 0L) { target.delete(); notice = "已跳过空文件：${safeName.take(32)}"; continue }
                totalBytes += copied
                val isImage = mime.startsWith("image/") && !mime.contains("svg")
                val dataUrl = if (isImage) toImageDataUrl(target) else null
                val preview = if (!isImage) textPreview(target, safeName) else null
                ChatAttachment(
                    id = "att_" + System.nanoTime() + "_$idx",
                    name = name,
                    mime = mime,
                    bytes = copied,
                    path = target.absolutePath,
                    isImage = isImage && dataUrl != null,
                    dataUrl = dataUrl,
                    textPreview = preview,
                ).let { out += it }
            } catch (limit: AttachmentStreamLimiter.LimitExceededException) {
                dest?.delete()
                notice = "附件超出大小限制，已跳过：单个文件最多 50 MB，全部附件最多 200 MB"
            } catch (_: Exception) {
                dest?.delete()
                if (notice == null) notice = "有附件读取失败，已跳过"
            }
        }
        return notice
    }

    fun removeAttachment(id: String) {
        _attachments.value = _attachments.value.filterNot { it.id == id }
    }

    fun clearAttachments() {
        // 已发送的附件由会话消息引用，不能删除文件；但仍在导入中的结果属于旧输入，应丢弃并清理。
        ++attachmentsGen
        _attachments.value = emptyList()
    }

    /** 图片 → 采样解码到最长边 ≤1024，JPEG data URL（base64）；>700KB 降质量重压。 */
    private fun toImageDataUrl(file: File): String? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val maxSide = 1024
        var sample = 1
        val longSide = maxOf(bounds.outWidth, bounds.outHeight)
        if (longSide > 0) while (longSide / (sample * 2) >= maxSide) sample *= 2
        val raw = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return@runCatching null
        val scale = minOf(1f, maxSide.toFloat() / maxOf(raw.width, raw.height).coerceAtLeast(1))
        val w = (raw.width * scale).toInt().coerceAtLeast(1)
        val h = (raw.height * scale).toInt().coerceAtLeast(1)
        val scaled = if (scale < 1f) android.graphics.Bitmap.createScaledBitmap(raw, w, h, true) else raw
        val baos = ByteArrayOutputStream()
        scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, baos)
        if (baos.size() > 700_000) {
            baos.reset()
            scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 60, baos)
        }
        "data:image/jpeg;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }.getOrNull()

    /** 文本类文件的前 12000 字预览（UTF-8）。 */
    private fun textPreview(file: File, name: String): String? {
        val ext = name.substringAfterLast('.', "").lowercase()
        val textExt = setOf(
            "txt", "md", "markdown", "json", "jsonl", "xml", "yaml", "yml", "csv", "tsv", "log", "ini", "conf", "cfg",
            "properties", "gradle", "kts", "kt", "java", "py", "js", "ts", "jsx", "tsx", "html", "htm", "css", "scss",
            "sh", "bash", "zsh", "bat", "ps1", "c", "h", "cpp", "hpp", "cc", "cs", "go", "rs", "rb", "php", "swift",
            "sql", "toml", "env", "gitignore", "dockerfile", "makefile", "proto", "graphql", "vue", "svelte",
        )
        if (ext !in textExt && !name.lowercase().let { it == "dockerfile" || it == "makefile" }) return null
        return runCatching {
            val bytes = file.inputStream().use { ins -> ins.readNBytes(48_000) }
            val text = String(bytes, Charsets.UTF_8)
            if (text.count { it == '\u0000' } > 4) return@runCatching null
            text.take(12_000)
        }.getOrNull()
    }

    private fun guessMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "webp" -> "image/webp"; "gif" -> "image/gif"
        "bmp" -> "image/bmp"; "heic" -> "image/heic"
        "mp4" -> "video/mp4"; "mov" -> "video/quicktime"; "mkv" -> "video/x-matroska"; "webm" -> "video/webm"
        "mp3" -> "audio/mpeg"; "wav" -> "audio/wav"; "flac" -> "audio/flac"; "ogg" -> "audio/ogg"
        "pdf" -> "application/pdf"; "zip" -> "application/zip"; "gz" -> "application/gzip"; "tar" -> "application/x-tar"
        "apk" -> "application/vnd.android.package-archive"; "dex" -> "application/octet-stream"; "so" -> "application/octet-stream"
        "json" -> "application/json"; "xml" -> "text/xml"; "html", "htm" -> "text/html"; "css" -> "text/css"
        "js" -> "text/javascript"; "md" -> "text/markdown"; "csv" -> "text/csv"
        "kt", "java", "py", "c", "h", "cpp", "go", "rs", "ts", "sh", "sql", "yml", "yaml", "toml", "ini", "log", "txt" -> "text/plain"
        else -> "application/octet-stream"
    }

    private class StaleImportException : Exception()

    // ---- 会话恢复 / 模型文本拼装辅助 -----------------------------------------------------

    private fun clearRetrySnapshot() {
        lastPrompt = ""
        lastAttachments = emptyList()
        lastModelText = ""
        lastBlocks = emptyList()
        lastAttachUi = emptyList()
    }

    private fun relPath(path: String): String {
        val root = runtime?.project?.rootPath?.trimEnd('/').orEmpty()
        return if (root.isNotEmpty() && path.startsWith("$root/")) path.removePrefix("$root/") else path
    }

    /** 发送时的模型文本：用户输入 + 附件清单（含文本预览）。 */
    private fun attachmentNote(atts: List<ChatAttachment>): String {
        val sb = StringBuilder("已上传附件（${atts.size} 个，位于工作区内，可用 read_file 读取）：")
        atts.forEachIndexed { i, a ->
            val rel = relPath(a.path)
            if (a.isImage) {
                sb.append("\n[图片 ${i + 1}] ${a.name}（${a.mime.ifBlank { "image/jpeg" }}，${humanBytes(a.bytes)}）→ $rel")
            } else {
                sb.append("\n[文件 ${i + 1}] ${a.name}（${a.mime.ifBlank { "application/octet-stream" }}，${humanBytes(a.bytes)}）→ $rel")
                a.textPreview?.let { sb.append("\n--- 内容预览（前 ${it.length} 字）---\n").append(it).append("\n--- 预览结束 ---") }
            }
        }
        return sb.toString()
    }

    /** 旧对话恢复时的模型文本：用户输入 + 附件清单（无预览，模型可 read_file）。 */
    private fun attachmentNoteStored(atts: List<com.hui.agent.core.storage.StoredAttachment>): String {
        val sb = StringBuilder("已上传附件（${atts.size} 个，位于工作区内，可用 read_file 读取）：")
        atts.forEachIndexed { i, a ->
            val rel = relPath(a.path)
            val kind = if (a.isImage) "图片" else "文件"
            sb.append("\n[$kind ${i + 1}] ${a.name}（${a.mime.ifBlank { "application/octet-stream" }}，${humanBytes(a.bytes)}）→ $rel")
        }
        return sb.toString()
    }

    private fun toRestorePayload(hist: SessionHistory): RestorePayload {
        val msgs = ArrayList<ChatMessage>()
        val uiTexts = HashMap<Int, String>()
        val uiAtts = HashMap<Int, List<AttachmentUi>>()
        var userIdx = 0
        for (m in hist.messages) {
            if (m.role == "user") {
                val modelText = if (m.attachments.isEmpty()) m.text
                else (if (m.text.isBlank()) "" else m.text + "\n\n") + attachmentNoteStored(m.attachments)
                msgs += ChatMessage(ChatMessage.Role.USER, listOf(ContentBlock.Text(modelText)))
                uiTexts[userIdx] = m.text
                if (m.attachments.isNotEmpty()) {
                    uiAtts[userIdx] = m.attachments.mapIndexed { i, a ->
                        AttachmentUi("hist_${userIdx}_$i", a.name, a.mime, a.bytes, a.path, a.isImage)
                    }
                }
                userIdx++
            } else {
                msgs += ChatMessage(ChatMessage.Role.ASSISTANT, listOf(ContentBlock.Text(m.text)))
            }
        }
        return RestorePayload(msgs, hist.maxTurn, uiTexts, uiAtts)
    }

    private fun attachmentsJson(items: List<AttachmentUi>): String = buildJsonArray {
        for (a in items) add(buildJsonObject {
            put("name", a.name); put("mime", a.mime); put("bytes", a.bytes); put("path", a.path); put("isImage", a.isImage)
        })
    }.toString()

    /** A3 · 从成功的写操作参数中提取被修改的相对路径（write_file.path / apply_patch 的 +++ b/xxx）。 */
    private fun touchedFiles(call: com.hui.agent.core.model.protocol.ToolCall): List<String> {
        return when (call.name) {
            "write_file" -> listOfNotNull((call.args["path"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull)
            "apply_patch" -> {
                val patch = (call.args["patch"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull ?: ""
                Regex("""^\+\+\+ b/(.+)$""", RegexOption.MULTILINE).findAll(patch)
                    .map { it.groupValues[1].trim() }
                    .filter { it.isNotBlank() && it != "/dev/null" }
                    .toList()
            }
            else -> emptyList()
        }
    }

    private fun refreshBudget() {
        _budgetSnapshot.value = budget?.snapshot()
    }

    /** F1 · 每个 TurnEnd 之后自动落一个检查点（工作区快照 + 会话事件位置 + 工具副作用摘要）。 */
    private fun createCheckpointForTurn(rt: SessionRuntime, l: AgentLoop, turn: Int) {
        val gen = switchGen
        val rootPath = rt.project.rootPath
        viewModelScope.launch {
            val cp = withContext(Dispatchers.IO) {
                runCatching {
                    val tools = _state.value.steps.flatMap { it.tools }.map { "${it.name}(${it.sideEffect.name})" }
                    container.checkpointManager.createCheckpoint(
                        sessionId = rt.sessionId,
                        workspaceDir = File(rt.project.rootPath),
                        turn = turn,
                        label = "Turn $turn",
                        messages = l.historySnapshot(),
                        toolSummary = tools,
                        pendingProposal = _state.value.pendingProposal != null,
                    )
                }.getOrNull()
            }
            if (cp != null && gen == switchGen && runtime?.sessionId == rt.sessionId && runtime?.project?.rootPath == rootPath) {
                _checkpoints.value = container.checkpointManager.listCheckpoints(rt.sessionId)
            }
        }
    }

    /** F1 · 恢复会话到检查点：还原工作区文件 + 截断对话日志到该 Turn + 重载 loop（UI 与模型一致）。 */
    fun restoreCheckpoint(checkpointId: String) {
        val rt = runtime ?: return
        val store = sessionStore ?: return
        val cpMeta = runCatching { container.checkpointManager.checkpoint(checkpointId) }.getOrNull()
        if (cpMeta == null || cpMeta.sessionId != rt.sessionId) {
            _banner.value = "恢复失败：检查点不存在或不属于当前对话"
            return
        }
        // 固定目标 + 停掉旧轮：恢复期间不允许旧 loop 再写日志/改工作区
        val gen = ++switchGen
        ++attachmentsGen
        val sid = rt.sessionId
        val rootPath = rt.project.rootPath
        loop?.cancel()
        stateJob?.cancel()
        eventJob?.cancel()
        loop = null
        _sessionLoading.value = true
        restoreJob?.cancel()
        restoreJob = viewModelScope.launch {
            restoreMutex.withLock {
                if (!isCurrentOpen(gen, store, rootPath) || runtime?.sessionId != sid) return@withLock
                val res = withContext(Dispatchers.IO) { runCatching { container.checkpointManager.restoreTo(checkpointId) }.getOrNull() }
                if (!isCurrentOpen(gen, store, rootPath) || runtime?.sessionId != sid) return@withLock
                if (res == null) {
                    val message = "恢复失败：检查点不存在或工作区不可写"
                    openConversationInternal(sid, force = true, quietSuccess = true)
                    _banner.value = message
                    return@withLock
                }
                // 对话日志回滚到该 Turn（此前只截断了全局 SessionStore，聊天历史没回滚）。
                // 只用捕获的 store，避免切换项目后截断另一个项目的会话日志。
                val cut = withContext(Dispatchers.IO) {
                    runCatching { store.truncateAfterTurn(sid, res.checkpoint.turn) }.getOrDefault(0)
                }
                if (!isCurrentOpen(gen, store, rootPath) || runtime?.sessionId != sid) return@withLock
                val cps = withContext(Dispatchers.IO) {
                    runCatching { container.checkpointManager.listCheckpoints(sid) }.getOrDefault(emptyList())
                }
                if (!isCurrentOpen(gen, store, rootPath) || runtime?.sessionId != sid) return@withLock
                _restoreNotice.value = "已恢复到 Turn ${res.checkpoint.turn}（还原 ${res.restoredFiles.size} 个文件 · 删除 ${res.removedFiles.size} 个 · 回滚 ${cut} 条对话事件）"
                _checkpoints.value = cps
                container.auditStore.audit("CheckpointRestored", mapOf(
                    "session" to sid, "checkpointId" to checkpointId, "turn" to res.checkpoint.turn,
                    "restored" to res.restoredFiles.size, "removed" to res.removedFiles.size,
                    "truncatedEvents" to res.truncatedEvents, "chatEventsCut" to cut,
                ))
                // 重新载入 loop 历史 → UI 与下一轮模型输入都只剩回滚后的对话。
                // quietSuccess：保留恢复提示，不被“已载入旧对话”覆盖。
                openConversationInternal(sid, force = true, quietSuccess = true)
            }
        }
    }

    /** F1 · 从检查点分支：创建新会话 + 独立工作区，原会话不变。 */
    fun branchFromCheckpoint(checkpointId: String) {
        val rt = runtime ?: return
        val store = sessionStore ?: return
        val cp = runCatching { container.checkpointManager.checkpoint(checkpointId) }.getOrNull()
        if (cp == null || cp.sessionId != rt.sessionId) {
            _banner.value = "分支失败：检查点不存在或不属于当前对话"
            return
        }
        if (!isRunning && loop == null) { _banner.value = "当前会话尚未就绪，请稍后再试"; return }
        val oldProject = rt.project
        val oldMode = _sessionMode.value
        val oldMs = loop?.maxSteps ?: 25
        val oldSid = rt.sessionId
        val oldRoot = oldProject.rootPath
        val gen = ++switchGen
        ++attachmentsGen
        restoreJob?.cancel()
        loop?.cancel()
        stateJob?.cancel()
        eventJob?.cancel()
        loop = null
        _sessionLoading.value = true
        restoreJob = viewModelScope.launch {
            restoreMutex.withLock {
                if (!isCurrentOpen(gen, store, oldRoot) || runtime?.sessionId != oldSid) return@withLock
                var branchDir: File? = null
                var createdProjectId: String? = null
                var committed = false
                try {
                    var preparedHolder: PreparedBranch? = null
                    val prepared = withContext(Dispatchers.IO) {
                        runCatching { prepareBranch(checkpointId, oldSid, oldProject, cp.turn) }
                            .also { r -> r.getOrNull()?.let { preparedHolder = it; branchDir = it.workspaceDir } }
                    }
                    if (!isCurrentOpen(gen, store, oldRoot) || runtime?.sessionId != oldSid) {
                        (prepared.getOrNull() ?: preparedHolder)?.let { cleanupBranchDir(it.workspaceDir) }
                        return@withLock
                    }
                    prepared.fold(
                        onFailure = {
                            _sessionLoading.value = false
                            _banner.value = BRANCH_FAILED
                        },
                        onSuccess = { branch ->
                            branchDir = branch.workspaceDir
                            var createdHolder: BranchRegistration? = null
                            val created = withContext(Dispatchers.IO) {
                                runCatching { registerBranchProject(branch, oldProject) }
                                    .also { r -> r.getOrNull()?.let { createdHolder = it; createdProjectId = it.runtime.project.id } }
                            }
                            created.getOrNull()?.let { createdProjectId = it.runtime.project.id }
                            createdHolder?.let { createdProjectId = it.runtime.project.id }
                            if (!isCurrentOpen(gen, store, oldRoot) || runtime?.sessionId != oldSid) {
                                withContext(NonCancellable + Dispatchers.IO) {
                                    createdProjectId?.let { id -> runCatching { container.workspaceManager.removeProject(id) } }
                                    cleanupBranchDir(branch.workspaceDir)
                                }
                                return@withLock
                            }
                            created.fold(
                                onFailure = {
                                    cleanupBranchDir(branch.workspaceDir)
                                    withContext(NonCancellable + Dispatchers.IO) {
                                        createdProjectId?.let { id -> runCatching { container.workspaceManager.removeProject(id) } }
                                    }
                                    recoverAfterBranchFailure(oldSid, store, oldRoot, BRANCH_FAILED)
                                },
                                onSuccess = { outcome ->
                                    val branchProject = outcome.runtime.project
                                    val branchStore = ChatSessionStore(File(branchProject.rootPath, ".hui-agent/sessions"))
                                    val handleId = outcome.runtime.sessionId
                                    val hist = withContext(Dispatchers.IO) {
                                        runCatching { branchStore.history(handleId) }.getOrNull()
                                    }
                                    if (!isCurrentOpen(gen, store, oldRoot) || runtime?.sessionId != oldSid || hist == null) {
                                        withContext(NonCancellable + Dispatchers.IO) {
                                            createdProjectId?.let { id -> runCatching { container.workspaceManager.removeProject(id) } }
                                            cleanupBranchDir(branch.workspaceDir)
                                        }
                                        if (isCurrentOpen(gen, store, oldRoot) && runtime?.sessionId == oldSid) {
                                            recoverAfterBranchFailure(oldSid, store, oldRoot, BRANCH_FAILED)
                                        }
                                        return@withLock
                                    }
                                    committed = true
                                    // 从分支日志恢复历史后再一次性切换 runtime/store，避免“已切项目但无历史”的中间态。
                                    targetProjectId = branchProject.id
                                    attachedProject = branchProject
                                    sessionStore = branchStore
                                    _attachments.value = emptyList()
                                    clearRetrySnapshot()
                                    installLoop(
                                        outcome.runtime, handleId, outcome.runtime.sessionLog,
                                        restore = toRestorePayload(hist), mode = oldMode, planMode = false, maxSteps = oldMs,
                                    )
                                    _sessionLoading.value = false
                                    prefs.edit().putString(lastSessionKey(branchProject.id), handleId).apply()
                                    container.auditStore.audit("CheckpointBranched", mapOf(
                                        "fromSession" to oldSid, "newSession" to handleId, "project" to branchProject.id,
                                        "fromCheckpoint" to checkpointId, "baseTurn" to cp.turn,
                                        "workspace" to branchProject.rootPath,
                                    ))
                                    _restoreNotice.value = "已从 Turn ${cp.turn} 分支：独立项目「${branchProject.name}」，新会话 $handleId；原会话和文件保持不变"
                                    // runtime 就绪后再切换 active 项目：UI 触发的 attach(branch) 会走同一项目 fast-path。
                                    withContext(Dispatchers.IO) {
                                        runCatching { container.workspaceManager.switchProject(branchProject.id) }
                                    }
                                    val cps = withContext(Dispatchers.IO) {
                                        runCatching { container.checkpointManager.listCheckpoints(handleId) }.getOrDefault(emptyList())
                                    }
                                    if (gen == switchGen && sessionStore === branchStore && runtime?.sessionId == handleId) {
                                        _checkpoints.value = cps
                                        refreshSessions()
                                    }
                                },
                            )
                        },
                    )
                } catch (cancel: CancellationException) {
                    if (!committed) {
                        withContext(NonCancellable + Dispatchers.IO) {
                            createdProjectId?.let { id -> runCatching { container.workspaceManager.removeProject(id) } }
                            branchDir?.let { cleanupBranchDir(it) }
                        }
                    }
                    throw cancel
                }
            }
        }
    }

    /** 分支失败：回到原会话（重新从日志恢复 loop，避免 loop 悬空），并保留失败提示。 */
    private suspend fun recoverAfterBranchFailure(oldSid: String, store: ChatSessionStore, oldRoot: String, message: String) {
        if (sessionStore !== store || runtime?.project?.rootPath != oldRoot) {
            _sessionLoading.value = false
            _banner.value = message
            return
        }
        openConversationInternal(oldSid, force = true, quietSuccess = true)
        _banner.value = message
    }

    private data class PreparedBranch(
        val sessionId: String,
        val workspaceDir: File,
        val log: SessionLog,
    )

    private data class BranchRegistration(val runtime: SessionRuntime)

    /** 只做 IO：基于 CheckpointManager 复制出来的独立工作区准备分支会话日志与元数据。 */
    private fun prepareBranch(checkpointId: String, sourceSessionId: String, oldProject: ProjectMeta, baseTurn: Int): PreparedBranch {
        val handle = container.checkpointManager.branchFrom(
            checkpointId,
            newSessionId = ChatSessionStore(File(container.baseDir, "sessions")).newSessionId(),
        )
        val root = handle.workspaceDir.absoluteFile
        try {
            val srcDir = File(oldProject.rootPath, ".hui-agent/sessions")
            val dstDir = File(root, ".hui-agent/sessions").apply { mkdirs() }
            val logFile = File(dstDir, "${handle.sessionId}.jsonl")
            val lines = ChatSessionStore(srcDir).copyPrefixTo(sourceSessionId, logFile, baseTurn)
            require(lines >= 0) { "无法读取源会话日志" }
            stripBranchMetadata(logFile)
            val log = container.sessionLog(logFile, handle.sessionId)
            // 记录分支来源与独立工作区，便于进程重启后恢复绑定（不写额外会话日志）。
            log.audit("BranchCreated", mapOf(
                "fromSession" to sourceSessionId,
                "fromCheckpoint" to checkpointId,
                "baseTurn" to baseTurn,
                "workspaceDir" to root.absolutePath,
            ))
            return PreparedBranch(handle.sessionId, root, log)
        } catch (t: Throwable) {
            cleanupBranchDir(root)
            throw t
        }
    }

    /** 去掉前缀里继承的旧分支元数据，确保嵌套分支的 workspaceBinding 指向本次新工作区。 */
    private fun stripBranchMetadata(logFile: File) {
        val kept = ArrayList<String>()
        logFile.bufferedReader().useLines { lines ->
            lines.forEach { line ->
                if (line.isBlank()) return@forEach
                val type = runCatching {
                    (Json.parseToJsonElement(line) as? kotlinx.serialization.json.JsonObject)
                        ?.get("type")?.let { (it as? JsonPrimitive)?.contentOrNull }
                }.getOrNull()
                if (type != "BranchCreated" && type != "SessionWorkspace") kept += line
            }
        }
        logFile.writeText(if (kept.isEmpty()) "" else kept.joinToString("\n") + "\n")
    }

    private fun registerBranchProject(branch: PreparedBranch, oldProject: ProjectMeta): BranchRegistration {
        var projectId: String? = null
        try {
            // 分支是独立项目；原项目的文件、历史和绑定保持不变。
            val created = container.workspaceManager.createProject("${oldProject.name} · 分支", rootPath = branch.workspaceDir.absolutePath)
            projectId = created.id
            val branchProject = created.copy(
                branch = "branch/${branch.sessionId}",
                modelOverride = oldProject.modelOverride,
                offlineOnly = oldProject.offlineOnly,
            )
            container.workspaceStore.upsert(branchProject)
            // 不在这里 switchProject：等分支 runtime/历史就绪后再切 active，避免 UI 提前 attach 触发 detach。
            val runtime = buildBranchRuntime(branchProject, branch.workspaceDir, branch.sessionId, branch.log)
            return BranchRegistration(runtime)
        } catch (t: Throwable) {
            projectId?.let { id -> runCatching { container.workspaceManager.removeProject(id) } }
            throw t
        }
    }

    /** 只清理 CheckpointManager 自己创建的分支目录 `checkpoints/branches/<branchSessionId>`（含其单会话日志）。 */
    private fun cleanupBranchDir(dir: File) {
        val base = runCatching { File(container.baseDir, "checkpoints/branches").canonicalFile }.getOrNull() ?: return
        val target = runCatching { dir.canonicalFile }.getOrNull() ?: return
        // dir 是 CheckpointManager 的 `<branches>/<sessionId>/workspace`；只允许清理其父分支目录。
        val branchDir = target.parentFile ?: return
        val parent = runCatching { branchDir.parentFile?.canonicalFile }.getOrNull() ?: return
        if (parent == base && branchDir.isDirectory) runCatching { branchDir.deleteRecursively() }
    }

    /**
     * 独立构建分支项目的 SessionRuntime：不调用 AppContainer.openSession（不会生成随机会话日志），
     * 也不触发权限能力探测；工具注册与 openSession 保持同一套安全边界（只允许分支工作区根）。
     */
    private fun buildBranchRuntime(project: ProjectMeta, root: File, sessionId: String, log: SessionLog): SessionRuntime {
        val guard = SafetyGuard(listOf(root))
        val files = FileService(root, guard)
        val git = GitService(root, container.shell)
        val terminal = TerminalService(container.rootfsManager, container.shell, guard, root)
        val preview = PreviewService(root)
        val memory = MemoryStore(File(root, ".hui-agent/memory.json"))
        val hindsight = container.hindsightFor(project)
        val router = ToolRouter(guard)
        val workspaceTools = WorkspaceTools(files, git, terminal, container.testRunner, preview, memory)
        workspaceTools.register(router)
        if (container.accessibilityAdapter.isConnected()) container.accessibilityAdapter.register(router)
        if (container.rootEnhancement.isEnabled()) container.rootEnhancement.registerTools(router, container.shizukuService.executor)
        MediaTools(container.mediaManager(root), container.mediaStore, root).register(router)
        EnvTools(container.envForge) { profile -> container.envManifest(profile) }.register(router)
        HindsightTools(hindsight).register(router)
        val subagentRunner = SubagentRunner(container, guard, router, root, File(root, ".hui-agent/sessions"))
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
            val description = args["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val prompt = args["prompt"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val readonly = args["readonly"]?.jsonPrimitive?.booleanOrNull ?: true
            val model = args["model"]?.jsonPrimitive?.contentOrNull
            if (!container.orchestrationConfig.subagentEnabled()) {
                ToolResult(ctx.callId, false, "", error = "子智能体未启用：请到 设置 → 指挥官与子智能体 打开")
            } else {
                subagentRunner.run(ctx.callId, description, prompt, readonly, model)
            }
        }
        return SessionRuntime(
            project = project, guard = guard, fileService = files, gitService = git,
            terminalService = terminal, previewService = preview, testRunner = container.testRunner,
            memory = memory, toolRouter = router, sessionLog = log, sessionId = sessionId,
            sessionStore = container.sessionStore, hindsight = hindsight,
        )
    }

    fun clearRestoreNotice() { _restoreNotice.value = null }

    private fun detach() {
        ++switchGen
        ++attachmentsGen
        restoreJob?.cancel()
        restoreJob = null
        loop?.cancel()
        stateJob?.cancel()
        eventJob?.cancel()
        loop = null
        runtime = null
        budget = null
        sessionStore = null
        currentSessionId = null
        _currentSession.value = null
        _sessions.value = emptyList()
        _checkpoints.value = emptyList()
        _attachments.value = emptyList()
        _sessionLoading.value = false
        clearRetrySnapshot()
    }

    /**
     * 发送一轮：文本 + 当前附件（图片 → ContentBlock.Image("image/jpeg")；其它文件 → 工作区路径 + 文本预览）。
     * @return true 表示已接受并启动本轮（调用方才清空输入框/附件）。
     */
    fun send(text: String): Boolean {
        val l = loop
        if (l == null) { _banner.value = "请先选择项目"; return false }
        if (l.isRunning) { _banner.value = "当前任务运行中，可暂停或取消"; return false }
        val atts = _attachments.value
        val display = text.trim()
        if (display.isEmpty() && atts.isEmpty()) return false
        val blocks = ArrayList<ContentBlock>()
        atts.forEach { a ->
            if (a.isImage && a.dataUrl != null) blocks += ContentBlock.Image("image/jpeg", a.dataUrl)
        }
        val modelText = if (atts.isEmpty()) display
        else (if (display.isEmpty()) "" else display + "\n\n") + attachmentNote(atts)
        val attachUi = atts.map { it.toUi() }
        // 不可变快照：重试发送同一份（不再读当前草稿）
        lastPrompt = display
        lastAttachments = atts
        lastModelText = modelText
        lastBlocks = blocks
        lastAttachUi = attachUi
        val rt = runtime
        if (rt != null && attachUi.isNotEmpty()) {
            runCatching { rt.sessionLog.attachments(_state.value.turn + 1, attachmentsJson(attachUi)) }
        }
        runtime?.project?.id?.let { prefs.edit().putString(lastSessionKey(it), currentSessionId ?: "").apply() }
        l.start(display, blocks, attachUi, modelText)
        return true
    }

    /** 重试上一次已接受的任务（使用快照，不读当前草稿）。 */
    fun retryLast() {
        val l = loop ?: run { _banner.value = "请先选择项目"; return }
        if (l.isRunning) { _banner.value = "当前任务运行中，可暂停或取消"; return }
        if (lastPrompt.isBlank() && lastAttachments.isEmpty()) return
        val rt = runtime
        if (rt != null && lastAttachUi.isNotEmpty()) {
            runCatching { rt.sessionLog.attachments(_state.value.turn + 1, attachmentsJson(lastAttachUi)) }
        }
        l.start(lastPrompt, lastBlocks, lastAttachUi, lastModelText)
    }

    companion object {
        const val MAX_ATTACHMENTS = 20
        /** 单个附件上限 50MB，全部附件合计上限 200MB（超出时拒绝并删除副本）。 */
        const val MAX_ATTACHMENT_SINGLE_BYTES = 50L * 1024 * 1024
        const val MAX_ATTACHMENT_TOTAL_BYTES = 200L * 1024 * 1024
        private const val BRANCH_FAILED = "分支失败：无法创建独立工作区或复制会话，请检查存储空间"

        fun humanBytes(n: Long): String = when {
            n >= 1L shl 30 -> "%.1fGB".format(n / 1073741824.0)
            n >= 1L shl 20 -> "%.1fMB".format(n / 1048576.0)
            n >= 1024 -> "%.1fKB".format(n / 1024.0)
            else -> "${n}B"
        }
    }

    fun pause() = loop?.pause()
    fun resume() = loop?.resume()
    fun cancel() = loop?.cancel()
    fun acceptProposal() = loop?.acceptProposal()
    fun rejectProposal() = loop?.rejectProposal()

    fun clearBanner() { _banner.value = null }

    // ---- 会话模式（内置破甲） ----------------------------------------------------------

    /**
     * 切换会话模式并立即作用到当前 AgentLoop：
     *  - 普通模式：armorEnabled=false，系统提示不注入任何破甲帧
     *  - 无限制模式：armorEnabled=true，注入内置破甲（常驻帧 + 强化段 + 净室帧 + 尾部提醒）
     * 模式按项目保存，下次打开同一项目自动恢复。
     */
    fun setSessionMode(mode: HuiSessionMode) {
        val projectId = targetProjectId ?: runtime?.project?.id
        if (projectId != null) {
            prefs.edit().putString(modeKey(projectId), mode.name).apply()
        }
        _sessionMode.value = mode
        loop?.setArmorEnabled(mode.armorEnabled)
        _banner.value = if (mode == HuiSessionMode.UNLIMITED) {
            "已切换到无限制模式：内置破甲生效"
        } else {
            "已切换到普通模式：内置破甲不生效"
        }
        container.auditStore.audit("SessionModeChanged", mapOf(
            "project" to projectId, "mode" to mode.name, "armor" to mode.armorEnabled,
        ))
    }

    private fun modeKey(projectId: String) = "session_mode_$projectId"

    // ---- F6 · Step 编辑模式动作 --------------------------------------------------------

    /** 重试该步：重新发送最近一次任务（历史已由 AgentLoop 修复）。 */
    fun retryStep(step: Int) {
        container.auditStore.audit("StepRetryRequested", mapOf("step" to step))
        if (lastPrompt.isNotBlank()) send(lastPrompt) else _banner.value = "没有可重试的任务"
    }

    /** 跳过该步：中止当前运行（历史修复后可继续），并在日志中标注。 */
    fun skipStep(step: Int) {
        container.auditStore.audit("StepSkipped", mapOf("step" to step))
        loop?.cancel()
        _banner.value = "已跳过 Step $step：本轮已中止在该步，可继续发送新的指令"
    }

    /** 插入人工干预：中止当前运行并立即以干预文本开启新 Turn。 */
    fun insertIntervention(step: Int, text: String) {
        container.auditStore.audit("StepInterventionInserted", mapOf("step" to step, "text" to text.take(200)))
        loop?.cancel()
        lastPrompt = text
        viewModelScope.launch {
            kotlinx.coroutines.delay(80)
            if (!isRunning) send(text) else _banner.value = "当前任务仍在收尾，请稍后重试"
        }
    }

    // ---- ConfirmationHandler ----
    override suspend fun confirm(request: ConfirmationRequest): ConfirmationDecision {
        container.managerBridge?.let { bridge ->
            val parameterValues = request.args.entries
                .take(6)
                .mapNotNull { (rawKey, value) ->
                    val key = rawKey.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(24)
                    if (key.isBlank()) return@mapNotNull null
                    val safeValue = SessionLog.redact(value.toString().take(512))
                        .filterNot(Char::isISOControl)
                        .take(88)
                    "$key=$safeValue".take(120)
                }
            val omittedCount = (request.args.size - parameterValues.size).coerceAtLeast(0)
            val parameterSummary = buildString {
                append("脱敏参数摘要：")
                append(parameterValues.joinToString("；").ifBlank { "无" })
                if (omittedCount > 0) append("，另有 $omittedCount 项")
            }.take(420)
            return bridge.requestConfirmation(
                HuiManagerConfirmation(
                    requestId = request.id.take(96),
                    toolName = request.toolName.filterNot(Char::isISOControl).take(80).ifBlank { "未知工具" },
                    sideEffect = request.sideEffect,
                    reason = SessionLog.redact(request.reason).filterNot(Char::isISOControl).take(180),
                    reversible = request.reversible,
                    parameterSummary = parameterSummary,
                ),
            )
        }
        val deferred = CompletableDeferred<ConfirmationDecision>()
        pending = deferred
        _confirmation.value = ConfirmationUi(
            requestId = request.id, toolName = request.toolName, sideEffect = request.sideEffect,
            argsJson = request.args.toString(), scope = summarizeScope(request),
            reversible = request.reversible, reason = request.reason,
        )
        return try {
            deferred.await()
        } finally {
            pending = null
            _confirmation.value = null
        }
    }

    private fun summarizeScope(req: ConfirmationRequest): String {
        val path = (req.args["path"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
        val cmd = (req.args["command"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
        return path ?: cmd?.take(80) ?: req.toolName
    }

    fun approveConfirmation() { pending?.complete(ConfirmationDecision.APPROVE) }
    fun rejectConfirmation() { pending?.complete(ConfirmationDecision.REJECT) }
    fun dryRunConfirmation() { pending?.complete(ConfirmationDecision.DRY_RUN) }
    fun dismissConfirmation() { pending?.complete(ConfirmationDecision.REJECT) }

    fun toggleStep(step: Int) { _state.update { s -> s.copy(steps = s.steps.map { if (it.index == step) it.toggle() else it }) } }
    fun toggleTool(callId: String) {
        _state.update { s -> s.copy(steps = s.steps.map { st -> st.copy(tools = st.tools.map { if (it.callId == callId) it.toggle() else it }) }) }
    }

    override fun onCleared() {
        detach()
        super.onCleared()
    }
}
