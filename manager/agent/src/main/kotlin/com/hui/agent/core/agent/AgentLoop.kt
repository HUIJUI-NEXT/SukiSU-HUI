package com.hui.agent.core.agent

import com.hui.agent.core.armor.Armor
import com.hui.agent.core.audit.AuditSink
import com.hui.agent.core.model.protocol.*
import com.hui.agent.core.model.router.ModelRouter
import com.hui.agent.core.model.router.ModelRunResult
import com.hui.agent.core.model.router.ShadowRunner
import com.hui.agent.core.model.router.TaskType
import com.hui.agent.core.safety.SafetyGuard
import com.hui.agent.core.session.SessionLog
import com.hui.agent.core.workspace.RegressionOutcome
import com.hui.agent.core.workspace.RegressionPipeline
import com.hui.agent.core.workspace.RegressionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/** Who answers a world_mutating / irreversible confirmation request. UI implements this with a bottom sheet. */
interface ConfirmationHandler {
    suspend fun confirm(request: ConfirmationRequest): ConfirmationDecision
}

data class ConfirmationRequest(
    val id: String,
    val toolName: String,
    val sideEffect: SideEffect,
    val args: JsonObject,
    val reason: String,
    val reversible: Boolean,
)

enum class ConfirmationDecision { APPROVE, REJECT, DRY_RUN }

/** Default non-interactive handler: rejects mutating actions so nothing runs unapproved. */
object RejectAllConfirmationHandler : ConfirmationHandler {
    override suspend fun confirm(request: ConfirmationRequest) = ConfirmationDecision.REJECT
}

/**
 * Turn/Step agent loop.
 *
 *  - consumes ModelRouter's unified result; never touches Providers
 *  - executes tools through ToolRouter (schema + timeout + side-effect policy)
 *  - parallel read-only, serialized mutating
 *  - plan mode: plan is generated first, executed step by step, can pause between steps
 *  - cancel(): job + current tool are cancelled; state becomes CANCELLED with canResume=true and the
 *    conversation history is repaired (dangling tool_calls removed) so a later start() resumes cleanly.
 *    Nothing is fed back to the model after cancellation because the coroutine is already cancelled.
 *  - repair retries exhausted -> ProposalCreated + TurnAwaitingProposal (never TurnEnded / DONE)
 */
class AgentLoop(
    private val router: ModelRouter,
    private val tools: ToolRouter,
    private val guard: SafetyGuard,
    private val sessionLog: SessionLog,
    private val confirmation: ConfirmationHandler = RejectAllConfirmationHandler,
    private val contextManager: ContextManager = ContextManager(),
    private val privacyGate: PrivacyGate = PrivacyGate(sessionLog),
    private val audit: AuditSink = sessionLog,
    val maxSteps: Int = 25,
    private val maxRepairAttempts: Int = 2,
    val planMode: Boolean = false,
    private val taskType: TaskType = TaskType.CODE_GENERATION,
    private val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    private val toolTimeoutMs: Long = 60_000,
    private val workspaceDir: File? = null,
    /** F2 · 全局预算（token / 工具调用数 / 墙钟时间）；超限时本轮以 OUT_OF_BUDGET 结束。 */
    private val budget: ToolBudget? = null,
    /** F4 · 影子模型：同一请求并行发给影子 provider，只记录“会调用什么工具”，从不执行。 */
    private val shadow: ShadowRunner? = null,
    /** F5 · 回归流水线：mutating 工具成功执行后自动跑测试，newFailures 时触发一次修复。 */
    private val regression: RegressionPipeline? = null,
    private val regressionFixer: (suspend (RegressionOutcome) -> Boolean)? = null,
    /** 指挥官指令块提供者：仅无限制模式（破甲开）时由 loop 调用；普通模式不注入。 */
    private val commanderDirectiveProvider: () -> String = { "" },
    /** 指挥官模式：主 loop 只保留 subagent 工具，防止主 Agent 亲自做技术活。 */
    private val commanderModeProvider: () -> Boolean = { false },
    /** Hindsight 记忆钩子：step 1 注入 top-K 记忆摘要；STOP 后自动 retain 一条本轮摘要。null = 不启用。 */
    private val memoryHook: MemoryHook? = null,
) {
    private val _state = MutableStateFlow(TurnState())
    val state: StateFlow<TurnState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<AgentEvent>(extraBufferCapacity = 1024)
    val events: SharedFlow<AgentEvent> = _events.asSharedFlow()

    private val history = ArrayList<ChatMessage>()
    private var turnCounter = 0
    private var scope: CoroutineScope? = null
    private var job: Job? = null
    @Volatile private var paused = false
    @Volatile private var currentStep = 0
    /** 无限制模式：内置破甲随每次模型调用注入；普通模式保持 false。 */
    @Volatile private var armorEnabled = false
    private var pauseGate: CompletableDeferred<Unit>? = null
    /** 本轮 step 1 召回的 Hindsight 记忆摘要（空串 = 本轮不注入）。 */
    private var turnMemoryBlock: String = ""
    /** 本轮是否已经做过一次 Hindsight 召回（preamble 轮 step 从 2 开始，不能用 step==1 判断）。 */
    private var memoryRecalledThisTurn = false
    /** 回归失败提示：先挂起，等 TOOL 结果消息 append 完再写入 history（保持 assistant→tool 顺序） */
    private var pendingRegressionNotice: String? = null

    val isRunning: Boolean get() = job?.isActive == true

    fun attachScope(scope: CoroutineScope) { this.scope = scope }

    /** 会话模式切换：立即影响下一次模型调用（普通模式 false / 无限制模式 true）。 */
    fun setArmorEnabled(enabled: Boolean) { armorEnabled = enabled }

    fun isArmorEnabled(): Boolean = armorEnabled

    /** Test/replay hook: current conversation length and a copy of the internal history. */
    fun historySnapshot(): List<ChatMessage> = synchronized(history) { history.toList() }

    /**
     * 普通文本发送。
     * @param userText  显示文本（也会写进会话日志的 UserMessage）
     * @param modelText 发给模型的文本（可包含附件清单/文本预览，默认 = userText）
     * @param extras    额外 ContentBlock（图片）
     * @param attachUi  附件 UI 元数据（随 TurnStarted 带进 ChatMessageUi，用于气泡里的缩略图/查看器）
     */
    fun start(
        userText: String,
        extras: List<ContentBlock> = emptyList(),
        attachUi: List<AttachmentUi> = emptyList(),
        modelText: String = userText,
    ): Job {
        val s = scope ?: error("AgentLoop.attachScope() must be called before start()")
        val prev = job
        prev?.cancel()
        paused = false
        pauseGate?.complete(Unit)
        pauseGate = null
        val j = s.launch {
            // 等上一轮彻底收尾（它的 finally 会清理确认状态/修正 history），再开始新一轮
            prev?.join()
            runTurnInternal(userText, preambleCall = null, extras = extras, attachUi = attachUi, modelText = modelText)
        }
        job = j
        return j
    }

    /**
     * 恢复旧对话历史（会话切换 / 重新打开）：清空内部 history 并灌入给定消息，
     * 同时把 UI 状态重置为 IDLE + 恢复的消息列表，后续 start() 接着这段历史继续。
     * @param maxTurn     日志里最大轮号（下一轮 = maxTurn + 1）
     * @param uiAttachments 用户消息序号(0..) → 附件列表（UI 展示用）
     * @param uiTexts     用户消息序号(0..) → 显示文本（缺省 = message 文本）
     */
    fun restoreHistory(
        messages: List<ChatMessage>,
        sessionId: String = _state.value.sessionId,
        maxTurn: Int = 0,
        uiAttachments: Map<Int, List<AttachmentUi>> = emptyMap(),
        uiTexts: Map<Int, String> = emptyMap(),
    ) {
        synchronized(history) {
            history.clear()
            history.addAll(messages)
            turnCounter = maxOf(maxTurn, messages.count { it.role == ChatMessage.Role.USER })
        }
        val ui = ArrayList<ChatMessageUi>()
        var i = 0
        var userIndex = 0
        for (m in messages) {
            val text = m.blocks.filterIsInstance<ContentBlock.Text>().joinToString("\n") { it.text }
            if (text.isBlank()) continue
            val role = when (m.role) {
                ChatMessage.Role.USER -> "user"
                ChatMessage.Role.ASSISTANT -> "assistant"
                else -> "system"
            }
            if (role == "user") {
                ui += ChatMessageUi(
                    "r-$i", role, uiTexts[userIndex] ?: text,
                    attachments = uiAttachments[userIndex].orEmpty(),
                )
                userIndex++
            } else {
                ui += ChatMessageUi("r-$i", role, text)
            }
            i++
        }
        _state.value = TurnState(
            sessionId = sessionId, turn = maxTurn, messages = ui, status = TurnStatus.IDLE,
        )
    }

    /** 当前会话 id（该 AgentLoop 实例绑定的会话，由 restoreHistory / 初始 TurnState 决定）。 */
    fun attachSessionId(sessionId: String) { _state.value = _state.value.copy(sessionId = sessionId) }

    /** Pause takes effect at the next safe point (before the next step). The current tool keeps running. */
    fun pause() {
        if (paused) return
        paused = true
        if (pauseGate == null) pauseGate = CompletableDeferred()
        if (isRunning) emit(AgentEvent.Paused(currentStep))
        audit.audit("TurnPaused", mapOf("turn" to _state.value.turn, "step" to currentStep))
    }

    fun resume() {
        if (!paused) return
        paused = false
        pauseGate?.complete(Unit)
        pauseGate = null
        emit(AgentEvent.Resumed(currentStep))
        audit.audit("TurnResumed", mapOf("turn" to _state.value.turn, "step" to currentStep))
    }

    fun cancel() {
        val j = job
        paused = false
        pauseGate?.complete(Unit)
        pauseGate = null
        if (j != null && j.isActive) {
            audit.audit("TurnCancelRequested", mapOf("turn" to _state.value.turn, "step" to currentStep))
            j.cancel()
        }
    }

    /** Accept the pending proposal: re-run it through SafetyGuard / confirmation gate as a normal tool call. */
    fun acceptProposal() {
        val p = _state.value.pendingProposal ?: return
        val s = scope ?: return
        val args: JsonObject = try {
            Json.parseToJsonElement(p.argsJson).jsonObject
        } catch (e: Exception) {
            audit.audit("ActionExtractionProposalInvalid", mapOf("proposalId" to p.proposalId, "error" to (e.message ?: "bad json").take(200)))
            _state.update { it.copy(pendingProposal = null, status = TurnStatus.FAILED, error = "提案参数不是合法 JSON，无法转为工具调用", canResume = true) }
            return
        }
        audit.audit("ActionExtractionProposalAccepted", mapOf("proposalId" to p.proposalId, "tool" to p.toolName))
        _state.update { it.copy(pendingProposal = null) }
        val call = ToolCall("call_${p.proposalId}", p.toolName, args)
        job = s.launch { runTurnInternal(USER_CONTINUE, preambleCall = call) }
    }

    fun rejectProposal() {
        val p = _state.value.pendingProposal ?: return
        audit.audit("ActionExtractionProposalRejected", mapOf("proposalId" to p.proposalId, "tool" to p.toolName))
        _state.update { it.copy(pendingProposal = null) }
        val st = _state.value
        emit(AgentEvent.TurnEnded(st.turn, FinishReason.STOP, st.stepCount, st.lastUsage ?: Usage()))
        sessionLog.turnEnd(st.turn, st.stepCount, "PROPOSAL_REJECTED", mapOf("in" to (st.lastUsage?.inputTokens ?: 0), "out" to (st.lastUsage?.outputTokens ?: 0)), 0)
    }

    private fun emit(e: AgentEvent) {
        _state.update { it.reduce(e) }
        _events.tryEmit(e)
    }

    /** Blocks before the next step only. The gate is completed by resume() or cancel(). */
    private suspend fun awaitPauseIfNeeded() {
        if (!paused) return
        emit(AgentEvent.Paused(currentStep))
        val gate = pauseGate ?: CompletableDeferred<Unit>().also { pauseGate = it }
        gate.await()
    }

    /**
     * Remove dangling tool_call assistants (no following TOOL message) and orphan TOOL messages.
     * Called before a (re)start; guarantees a provider-valid message sequence after cancel().
     */
    private fun sanitizeHistory() {
        val out = ArrayList<ChatMessage>()
        var i = 0
        while (i < history.size) {
            val m = history[i]
            if (m.role == ChatMessage.Role.ASSISTANT && m.blocks.any { it is ContentBlock.ToolCallBlock }) {
                val followedByTool = i + 1 < history.size && history[i + 1].role == ChatMessage.Role.TOOL
                if (followedByTool) out += m
                i++
                continue
            }
            if (m.role == ChatMessage.Role.TOOL) {
                val prev = out.lastOrNull()
                val okPrev = prev != null && prev.role == ChatMessage.Role.ASSISTANT && prev.blocks.any { it is ContentBlock.ToolCallBlock }
                if (okPrev) out += m
                i++
                continue
            }
            out += m
            i++
        }
        history.clear()
        history.addAll(out)
    }

    private suspend fun runTurnInternal(
        userText: String,
        preambleCall: ToolCall?,
        extras: List<ContentBlock> = emptyList(),
        attachUi: List<AttachmentUi> = emptyList(),
        modelText: String = userText,
    ) {
        val turn = ++turnCounter
        runCatching {
            synchronized(history) {
                sanitizeHistory()
                history += if (extras.isEmpty() && modelText == userText) ChatMessage.user(userText)
                else ChatMessage(ChatMessage.Role.USER, listOf(ContentBlock.Text(modelText)) + extras)
            }
        }
        runCatching { sessionLog.userMessage(turn, userText) }
        currentStep = 0
        emit(AgentEvent.TurnStarted(turn, if (preambleCall == null) userText else "", if (preambleCall == null) attachUi else emptyList()))
        val turnStartNs = System.nanoTime()

        var totalUsage = Usage()
        var step = 0
        val usedToolNames = LinkedHashSet<String>()
        turnMemoryBlock = ""
        memoryRecalledThisTurn = false
        try {
            if (preambleCall != null) {
                step++
                currentStep = step
                emit(AgentEvent.StepStarted(step, StepPhase.ACTING))
                val results = executeCalls(turn, step, listOf(preambleCall))
                results.forEach { usedToolNames.add(it.first.name) }
                appendToolResults(results)
                emit(AgentEvent.StepPhaseChanged(step, StepPhase.VERIFYING))
            }

            if (planMode && preambleCall == null) {
                val plan = generatePlan(turn)
                if (plan.isNotEmpty()) emit(AgentEvent.PlanReady(plan))
            }

            while (true) {
                if (step >= maxSteps) {
                    emit(AgentEvent.TurnFailed(turn, "step limit reached ($maxSteps)"))
                    sessionLog.turnEnd(turn, step, "STEP_LIMIT", usageMap(totalUsage), elapsedMs(turnStartNs))
                    return
                }
                step++
                currentStep = step
                awaitPauseIfNeeded()
                emit(AgentEvent.StepStarted(step, StepPhase.THINKING))
                if (budgetBreach(turn, step, totalUsage, turnStartNs)) return
                if (planMode && _state.value.plan.isNotEmpty() && _state.value.planIndex >= 0) {
                    audit.audit("PlanStepBegin", mapOf("turn" to turn, "step" to step, "planIndex" to _state.value.planIndex))
                }

                var result = callModel(turn, step, taskType)
                totalUsage = addUsage(totalUsage, result.usage)
                if (budgetBreach(turn, step, totalUsage, turnStartNs)) return

                // No tool calls, but text looks like an action -> repair, never finish silently.
                if (result.toolCalls.isEmpty()) {
                    val detected = ActionExtractionFallback.detect(result.text, activeSpecs())
                    if (detected != null) {
                        var repaired: ModelRunResult? = null
                        var reason = "detected ${detected.kind} without tool_calls"
                        for (attempt in 1..maxRepairAttempts) {
                            emit(AgentEvent.ActionExtractionFailed(attempt, maxRepairAttempts, reason))
                            audit.audit("ActionExtractionFallback", mapOf(
                                "turn" to turn, "step" to step, "attempt" to attempt, "kind" to detected.kind,
                                "tool" to detected.toolName, "action" to "repair_retry",
                            ))
                            synchronized(history) {
                                history += ChatMessage.assistant(ContentBlock.Text(result.text))
                                history += ChatMessage.user(ActionExtractionFallback.repairPrompt(reason, activeSpecs()))
                            }
                            val retry = callModel(turn, step, taskType)
                            totalUsage = addUsage(totalUsage, retry.usage)
                            if (budgetBreach(turn, step, totalUsage, turnStartNs)) return
                            if (retry.toolCalls.isNotEmpty()) { repaired = retry; break }
                            result = retry
                            reason = "repair attempt $attempt produced no tool_calls"
                        }
                        if (repaired == null) {
                            val proposal = ActionExtractionFallback.toProposal(detected)
                            audit.audit("ActionExtractionFallback", mapOf(
                                "turn" to turn, "step" to step, "action" to "proposal",
                                "tool" to proposal.toolName, "proposalId" to proposal.proposalId,
                            ))
                            sessionLog.turnEnd(turn, step, "AWAITING_PROPOSAL", usageMap(totalUsage), elapsedMs(turnStartNs))
                            emit(AgentEvent.ProposalCreated(ProposalUi(
                                proposal.proposalId, proposal.toolName, proposal.args.toString(), proposal.sourceText, proposal.reason,
                            )))
                            emit(AgentEvent.TurnAwaitingProposal(turn, step, totalUsage))
                            return
                        }
                        result = repaired
                    }
                }

                if (result.toolCalls.isEmpty()) {
                    // Final answer
                    synchronized(history) { history += ChatMessage.assistant(ContentBlock.Text(result.text)) }
                    emit(AgentEvent.AssistantMessage(step, result.text, result.model, result.providerId))
                    sessionLog.assistantMessage(turn, result.text, result.model, result.providerId)
                    emit(AgentEvent.StepPhaseChanged(step, StepPhase.DONE))
                    if (planMode && _state.value.planIndex >= 0) emit(AgentEvent.PlanStepCompleted(_state.value.planIndex, StepPhase.DONE))
                    val finish = if (result.finishReason == FinishReason.LENGTH) FinishReason.LENGTH else FinishReason.STOP
                    if (finish == FinishReason.STOP && memoryHook != null) {
                        try {
                            withTimeoutOrNull(1_500) { memoryHook.onTurnEnd(turn, lastUserText(), result.text, usedToolNames.toList()) }
                        } catch (e: CancellationException) { throw e } catch (_: Exception) { }
                    }
                    sessionLog.turnEnd(turn, step, finish.name, usageMap(totalUsage), elapsedMs(turnStartNs))
                    emit(AgentEvent.TurnEnded(turn, finish, step, totalUsage))
                    return
                }

                // Record the assistant tool-call message
                if (result.text.isNotBlank()) {
                    emit(AgentEvent.AssistantMessage(step, result.text, result.model, result.providerId))
                    sessionLog.assistantMessage(turn, result.text, result.model, result.providerId)
                }
                val blocks = ArrayList<ContentBlock>()
                if (result.text.isNotBlank()) blocks += ContentBlock.Text(result.text)
                result.toolCalls.forEach { blocks += ContentBlock.ToolCallBlock(it) }
                synchronized(history) { history += ChatMessage(ChatMessage.Role.ASSISTANT, blocks) }

                val results = executeCalls(turn, step, result.toolCalls)
                results.forEach { usedToolNames.add(it.first.name) }
                appendToolResults(results)
                emit(AgentEvent.StepPhaseChanged(step, StepPhase.VERIFYING))
                // loop continues: next iteration re-enters thinking for the next step.
            }
        } catch (e: CancellationException) {
            synchronized(history) { sanitizeHistory() }
            sessionLog.turnEnd(turn, step, "CANCELLED", usageMap(totalUsage), elapsedMs(turnStartNs))
            audit.audit("TurnCancelled", mapOf("turn" to turn, "step" to step))
            emit(AgentEvent.TurnCancelled(turn))
            throw e
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            audit.audit("TurnFailed", mapOf("turn" to turn, "step" to step, "error" to msg.take(300)))
            sessionLog.turnEnd(turn, step, "ERROR", usageMap(totalUsage), elapsedMs(turnStartNs))
            emit(AgentEvent.TurnFailed(turn, msg))
        } finally {
            _state.value.pendingConfirmation?.let {
                emit(AgentEvent.ConfirmationResolved(it.requestId, "ended"))
            }
        }
    }

    /** 当前模式实际暴露给模型的工具面：指挥官模式下只留 subagent（防主 Agent 亲自干活）。 */
    private fun activeSpecs(): List<ToolSpec> =
        if (armorEnabled && commanderModeProvider()) tools.specs().filter { it.name == "subagent" }
        else tools.specs()

    private suspend fun callModel(turn: Int, step: Int, task: TaskType): ModelRunResult {
        val specs = activeSpecs()
        // F3 · 结构化压缩报告（原子组不拆散）；发生压缩时写 ContextCompacted 并推给 UI
        val report = ContextCompactor(contextManager).compact(historySnapshot(), specs, fileMap = null)
        if (report.compacted) {
            ContextCompactor.logCompacted(sessionLog, turn, report)
            emit(AgentEvent.ContextCompacted(report))
        }
        val compacted = CompactionResult(report.messages, report.compacted, report.droppedMessages.size, null, report.afterTokens)
        val planSection = if (planMode && _state.value.plan.isNotEmpty() && _state.value.planIndex in _state.value.plan.indices) {
            "\n\nCurrent plan:\n" + _state.value.plan.joinToString("\n") { "  $it" }
        } else ""
        val baseSystemPrompt = systemPrompt + planSection
        // Hindsight：只在每轮 step 1 召回一次（结果缓存在 turnMemoryBlock），失败/超时静默跳过。
        if (!memoryRecalledThisTurn && memoryHook != null) {
            memoryRecalledThisTurn = true
            turnMemoryBlock = try {
                withTimeoutOrNull(800) { memoryHook.recallBlock(turn, lastUserText()) } ?: ""
            } catch (e: CancellationException) { throw e } catch (_: Exception) { "" }
        }
        val memorySection = if (turnMemoryBlock.isBlank()) "" else "\n\n" + turnMemoryBlock
        // 指挥官指令只在破甲（无限制模式）下注入；普通模式完全看不到指挥官块。
        val commander = if (armorEnabled) commanderDirectiveProvider().trim() else ""
        val composed = if (commander.isBlank()) baseSystemPrompt + memorySection else baseSystemPrompt + memorySection + "\n\n" + commander
        // 无限制模式：内置破甲生效；普通模式：系统提示原样发送，不注入任何破甲帧。
        val effectiveSystemPrompt = if (armorEnabled) Armor.wrap(composed) else composed
        val base = ModelRequest(
            messages = compacted.messages,
            tools = specs,
            systemPrompt = effectiveSystemPrompt,
            temperature = 0.2,
            maxTokens = 4096,
            stream = true,
            metadata = mapOf(
                "session" to _state.value.sessionId,
                "turn" to turn.toString(),
                "task" to task.name,
                "armor" to if (armorEnabled) "on" else "off",
            ),
        )
        val pr = privacyGate.sanitize(base, turn)
        val res = router.run(
            pr.request, task,
            onText = { emit(AgentEvent.AssistantDelta(step, it)) },
            onReasoning = { emit(AgentEvent.AssistantReasoningDelta(step, it)) },
        )
        emit(AgentEvent.RouteDecided(RouteInfo(
            res.providerId, res.model, res.decision.degraded, res.decision.downgrades, res.latencyMs,
        )))
        audit.audit("ModelCall", mapOf(
            "turn" to turn, "step" to step, "provider" to res.providerId, "model" to res.model,
            "latencyMs" to res.latencyMs, "inputTokens" to res.usage.inputTokens, "outputTokens" to res.usage.outputTokens,
            "degraded" to res.decision.degraded, "fallback" to res.fallbackUsed,
        ))
        // F2 · 只有主模型计入预算
        budget?.recordModel(res.usage)
        // F4 · 影子模型并行收到同一请求，只记录“会调用什么”，不执行
        val sh = shadow
        if (sh != null && sh.isEnabled()) {
            val plans = sh.runShadow(pr.request, task, res)
            if (plans.isNotEmpty()) emit(AgentEvent.ShadowPlanned(step, plans))
        }
        return res
    }

    /** F2 · 超预算时：写审计、以 OUT_OF_BUDGET 结束本轮并返回 true（调用方立即 return）。 */
    private fun budgetBreach(turn: Int, step: Int, usage: Usage, turnStartNs: Long): Boolean {
        val b = budget ?: return false
        val breach = b.checkAndReport(turn, step)
        if (breach == BudgetBreach.NONE) return false
        val (used, limit) = b.usedAndLimit(breach)
        audit.audit("TurnEnded", mapOf(
            "turn" to turn, "step" to step, "reason" to "OUT_OF_BUDGET", "breach" to breach.name,
            "used" to used, "limit" to limit,
            "tokens" to b.snapshot().tokens, "toolCalls" to b.snapshot().toolCalls,
        ))
        sessionLog.turnEnd(turn, step, "OUT_OF_BUDGET", usageMap(usage), elapsedMs(turnStartNs))
        emit(AgentEvent.TurnBudgetExceeded(turn, breach.name, used, limit))
        return true
    }

    private suspend fun generatePlan(turn: Int): List<String> {
        val req = ModelRequest(
            messages = listOf(ChatMessage.user("Create a concise numbered execution plan (3-8 steps) for the task in this conversation. Output only the numbered list, no prose, no code.")),
            tools = emptyList(),
            systemPrompt = "You are a planning assistant. Output only a numbered plan.",
            temperature = 0.1,
            maxTokens = 1024,
            stream = false,
            metadata = mapOf("session" to _state.value.sessionId, "task" to "PLANNING"),
        )
        val res = try { router.run(privacyGate.sanitize(req, turn).request, TaskType.PLANNING) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { null } ?: return emptyList()
        return res.text.lines()
            .map { it.trim().replace(Regex("^\\d+[.)\\s]+"), "").trim() }
            .filter { it.isNotEmpty() }
            .take(12)
    }

    private suspend fun executeCalls(turn: Int, step: Int, calls: List<ToolCall>): List<Pair<ToolCall, ToolResult>> {
        val ctx = ToolRouter.ToolContext(workspaceDir = workspaceRoot(), step = step, callId = "", dryRun = guard.dryRun())
        val resolved = ArrayList<Pair<ToolCall, ToolResult>>()
        val toRun = ArrayList<ToolCall>()
        val resultsByCall = HashMap<String, ToolResult>()

        for (c in calls) {
            val spec = tools.spec(c.name)
            if (spec == null) {
                audit.audit("ToolRejected", mapOf("turn" to turn, "step" to step, "tool" to c.name, "reason" to "unknown"))
                resultsByCall[c.id] = ToolResult(c.id, false, "", error = "unknown tool: ${c.name}")
                emitToolCard(step, c, spec?.sideEffect ?: SideEffect.READ_ONLY, resultsByCall[c.id]!!, 0)
                continue
            }
            if (armorEnabled && commanderModeProvider() && c.name != "subagent") {
                audit.audit("CommanderToolBlocked", mapOf("turn" to turn, "step" to step, "tool" to c.name))
                resultsByCall[c.id] = ToolResult(
                    c.id, false, "",
                    error = "指挥官模式：主 Agent 不直接调用 ${c.name}，请用 subagent 派发子智能体执行。",
                )
                emitToolCard(step, c, spec.sideEffect, resultsByCall[c.id]!!, 0)
                continue
            }
            sessionLog.toolCall(turn, step, c.id, c.name, spec.sideEffect.name, c.args)

            // Hard blacklist: reject before asking the user.
            if (c.name == "run_command") {
                val cmd = (c.args["command"]?.jsonPrimitive?.contentOrNull ?: "")
                val check = guard.checkCommand(cmd)
                if (check is SafetyGuard.GuardResult.Deny) {
                    audit.audit("CommandBlocked", mapOf("turn" to turn, "step" to step, "tool" to c.name, "reason" to check.reason))
                    resultsByCall[c.id] = ToolResult(c.id, false, "", error = "blocked: ${check.reason}", artifacts = listOf("blocked"))
                    emitToolCard(step, c, spec.sideEffect, resultsByCall[c.id]!!, 0)
                    sessionLog.toolResult(turn, step, c.id, false, "blocked: ${check.reason}", 0)
                    continue
                }
            }

            val policy = guard.policyFor(spec.sideEffect)
            val cmdNeedsConfirm = c.name == "run_command" &&
                guard.checkCommand(c.args["command"]?.jsonPrimitive?.contentOrNull ?: "") is SafetyGuard.GuardResult.NeedsConfirm
            val needsConfirm = policy is SafetyGuard.GuardResult.NeedsConfirm || spec.requiresConfirmation || cmdNeedsConfirm
            if (!needsConfirm) {
                toRun += c
                continue
            }

            val reqId = "cf_${c.id}_${System.nanoTime()}"
            val reversible = spec.sideEffect != SideEffect.IRREVERSIBLE
            val reason = (policy as? SafetyGuard.GuardResult.NeedsConfirm)?.reason
                ?: if (cmdNeedsConfirm) "command not in allowlist" else "tool requires confirmation"
            val ui = ConfirmationUi(reqId, c.name, spec.sideEffect, c.args.toString(), summarizeArgs(c.args), reversible, reason)
            emit(AgentEvent.ConfirmationRequested(ui))
            val decision = try {
                confirmation.confirm(ConfirmationRequest(reqId, c.name, spec.sideEffect, c.args, reason, reversible))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                audit.audit("ConfirmationError", mapOf("turn" to turn, "step" to step, "tool" to c.name, "error" to (e.message ?: "handler error").take(200)))
                ConfirmationDecision.REJECT
            }
            emit(AgentEvent.ConfirmationResolved(reqId, decision.name))
            sessionLog.confirmationRequest(turn, step, c.name, spec.sideEffect.name, reason, decision != ConfirmationDecision.REJECT)
            audit.audit("Confirmation", mapOf(
                "turn" to turn, "step" to step, "callId" to c.id, "tool" to c.name, "sideEffect" to spec.sideEffect.name,
                "decision" to decision.name, "reversible" to reversible, "ok" to (decision == ConfirmationDecision.APPROVE),
            ))

            when (decision) {
                ConfirmationDecision.REJECT -> {
                    resultsByCall[c.id] = ToolResult(c.id, false, "", error = "rejected by user")
                    emitToolCard(step, c, spec.sideEffect, resultsByCall[c.id]!!, 0)
                    sessionLog.toolResult(turn, step, c.id, false, "rejected by user", 0)
                }
                ConfirmationDecision.DRY_RUN -> {
                    val dryText = "[dry-run] would execute ${c.name} ${c.args.toString().take(600)}"
                    resultsByCall[c.id] = ToolResult(c.id, true, dryText, artifacts = listOf("dry-run"))
                    emitToolCard(step, c, spec.sideEffect, resultsByCall[c.id]!!, 0)
                    sessionLog.toolResult(turn, step, c.id, true, dryText, 0)
                }
                ConfirmationDecision.APPROVE -> toRun += c
            }
        }

        if (toRun.isNotEmpty()) {
            val batch = tools.executeBatch(
                toRun, ctx,
                onStart = { call, effect -> emit(AgentEvent.ToolCallStarted(step, call, effect)) },
                onFinish = { call, result, dur, effect ->
                    emit(AgentEvent.ToolCallFinished(step, call, result, dur, effect))
                    sessionLog.toolResult(turn, step, call.id, result.ok, (result.content.ifBlank { result.error ?: "" }), dur)
                    audit.audit("ToolExecutionResult", mapOf(
                        "turn" to turn,
                        "step" to step,
                        "callId" to call.id,
                        "tool" to call.name,
                        "sideEffect" to effect.name,
                        "ok" to result.ok,
                        "durationMs" to dur,
                        "summary" to (result.content.ifBlank { result.error.orEmpty() }).take(240),
                    ))
                    budget?.recordTool(call.name, dur, result.ok, blocked = result.artifacts.contains("blocked"))
                },
            )
            for ((c, r) in batch) resultsByCall[c.id] = r
            // F5 · mutating 工具成功执行后自动跑回归测试（仅一次修复尝试，不重跑整个 Turn）
            val mutatingApplied = batch.any { (c, r) ->
                r.ok && (tools.spec(c.name)?.let { it.sideEffect == SideEffect.WORLD_MUTATING || it.sideEffect == SideEffect.IRREVERSIBLE } ?: false)
            }
            val pipe = regression
            if (mutatingApplied && pipe != null) {
                val outcome = pipe.afterMutation(workspaceRoot(), turn, step, regressionFixer)
                emit(AgentEvent.RegressionStateChanged(step, outcome))
                if (outcome.state == RegressionState.NEW_FAILURES || outcome.state == RegressionState.FIX_FAILED) {
                    val names = outcome.newFailureNames.joinToString(", ").ifEmpty { "${outcome.run.failed} failed" }
                    pendingRegressionNotice = "回归失败：$names（newFailures=${outcome.run.newFailures}）"
                    audit.audit("RegressionFailed", mapOf(
                        "turn" to turn, "step" to step, "state" to outcome.state.name,
                        "newFailures" to outcome.run.newFailures, "names" to names,
                    ))
                }
            }
        }

        for (c in calls) {
            resolved += c to (resultsByCall[c.id] ?: ToolResult(c.id, false, "", error = "no result produced"))
        }
        return resolved
    }

    /** Emit a start+finish pair for calls that never reached the ToolRouter (rejected/dry-run/unknown). */
    private fun emitToolCard(step: Int, call: ToolCall, effect: SideEffect, result: ToolResult, durationMs: Long) {
        budget?.recordTool(call.name, durationMs, result.ok, blocked = result.artifacts.contains("blocked"))
        emit(AgentEvent.ToolCallStarted(step, call, effect))
        emit(AgentEvent.ToolCallFinished(step, call, result, durationMs, effect))
    }

    private suspend fun appendToolResults(results: List<Pair<ToolCall, ToolResult>>) {
        val blocks = results.map { (_, r) -> ContentBlock.ToolResultBlock(r) }
        synchronized(history) { history += ChatMessage(ChatMessage.Role.TOOL, blocks) }
        // 回归失败提示必须在 TOOL 消息之后追加（否则会把 tool_call 与 tool_result 拆开）
        pendingRegressionNotice?.let { note ->
            pendingRegressionNotice = null
            synchronized(history) { history += ChatMessage.system(note) }
        }
    }

    private fun workspaceRoot(): File =
        workspaceDir ?: File(System.getProperty("java.io.tmpdir") ?: "/tmp")

    /** 当前对话里最后一条用户消息的文本（Hindsight 召回的 query）。 */
    private fun lastUserText(): String = synchronized(history) {
        for (i in history.indices.reversed()) {
            val m = history[i]
            if (m.role == ChatMessage.Role.USER) {
                return@synchronized m.blocks.filterIsInstance<ContentBlock.Text>().joinToString("\n") { it.text }
            }
        }
        ""
    }

    private fun usageMap(u: Usage) = mapOf("in" to u.inputTokens, "out" to u.outputTokens)
    private fun addUsage(a: Usage, b: Usage) = Usage(a.inputTokens + b.inputTokens, a.outputTokens + b.outputTokens)
    private fun elapsedMs(startNs: Long) = (System.nanoTime() - startNs) / 1_000_000

    companion object {
        const val USER_CONTINUE = "Continue with the accepted tool call and report the result."
        val DEFAULT_SYSTEM_PROMPT = """
You are HUI Agent, an on-device coding agent running inside Android. You edit files only through tools.
Prefer minimal, focused changes. Use apply_patch for file modification. Read before you write.
Use run_command for builds and tests. When the task is complete, answer concisely with what changed.
Do not fabricate tool results. If a tool fails, inspect the error and retry or explain.
""".trim()
    }
}
