package com.hui.agent.core.agent

import androidx.compose.runtime.Immutable
import com.hui.agent.core.model.protocol.*
import com.hui.agent.core.model.router.ShadowPlan
import com.hui.agent.core.workspace.RegressionOutcome
import kotlinx.serialization.json.JsonObject

/** UI-facing step phase; maps 1:1 to the icons/colors in UI_ART_DIRECTION.md §4. */
enum class StepPhase { THINKING, ACTING, VERIFYING, DONE, FAILED }

enum class TurnStatus { IDLE, THINKING, ACTING, AWAITING_CONFIRMATION, AWAITING_PROPOSAL, PAUSED, DONE, FAILED, CANCELLED }

@Immutable
data class ToolCardUi(
    val callId: String,
    val name: String,
    val argsSummary: String,
    val sideEffect: SideEffect,
    val phase: StepPhase,
    val durationMs: Long? = null,
    val resultSummary: String? = null,
    val ok: Boolean? = null,
    val retryable: Boolean = false,
    val canRetry: Boolean = false,
    val expanded: Boolean = false,
)

@Immutable
data class StepUi(
    val index: Int,
    val phase: StepPhase,
    val label: String,
    val tools: List<ToolCardUi> = emptyList(),
    val expanded: Boolean = false,
)

@Immutable
data class ConfirmationUi(
    val requestId: String,
    val toolName: String,
    val sideEffect: SideEffect,
    val argsJson: String,
    val scope: String,
    val reversible: Boolean,
    val reason: String,
)

@Immutable
data class ProposalUi(
    val proposalId: String,
    val toolName: String,
    val argsJson: String,
    val sourceText: String,
    val reason: String,
)

/** 用户消息附带的附件（图片 / 任意格式文件），UI 用于缩略图与查看器。 */
@Immutable
data class AttachmentUi(
    val id: String,
    val name: String,
    val mime: String,
    val bytes: Long,
    val path: String,
    val isImage: Boolean,
)

@Immutable
data class ChatMessageUi(
    val id: String,
    val role: String,          // "user" | "assistant" | "system"
    val text: String,
    val streaming: Boolean = false,
    val model: String? = null,
    val attachments: List<AttachmentUi> = emptyList(),
)

@Immutable
data class RouteInfo(
    val provider: String,
    val model: String,
    val degraded: Boolean,
    val downgrades: List<String>,
    val latencyMs: Long = 0,
)

sealed class AgentEvent {
    /** userText is only non-empty for a fresh user turn (empty for proposal-accepted continuations). */
    data class TurnStarted(
        val turn: Int,
        val userText: String = "",
        val attachments: List<AttachmentUi> = emptyList(),
    ) : AgentEvent()
    data class StepStarted(val step: Int, val phase: StepPhase) : AgentEvent()
    data class StepPhaseChanged(val step: Int, val phase: StepPhase) : AgentEvent()
    data class AssistantDelta(val step: Int, val text: String) : AgentEvent()
    data class AssistantReasoningDelta(val step: Int, val text: String) : AgentEvent()
    data class AssistantMessage(val step: Int, val text: String, val model: String, val provider: String) : AgentEvent()
    data class RouteDecided(val route: RouteInfo) : AgentEvent()
    data class ToolCallStarted(val step: Int, val call: ToolCall, val sideEffect: SideEffect) : AgentEvent()
    data class ToolCallFinished(val step: Int, val call: ToolCall, val result: ToolResult, val durationMs: Long, val sideEffect: SideEffect) : AgentEvent()
    data class ConfirmationRequested(val request: ConfirmationUi) : AgentEvent()
    data class ConfirmationResolved(val requestId: String, val decision: String) : AgentEvent()
    data class ActionExtractionFailed(val attempt: Int, val maxAttempts: Int, val reason: String) : AgentEvent()
    data class ProposalCreated(val proposal: ProposalUi) : AgentEvent()
    /** Repair retries exhausted: the turn waits for the user to accept/reject the proposal. NOT a completion. */
    data class TurnAwaitingProposal(val turn: Int, val step: Int, val usage: Usage) : AgentEvent()
    data class PlanReady(val plan: List<String>) : AgentEvent()
    data class PlanStepCompleted(val planIndex: Int, val phase: StepPhase) : AgentEvent()
    data class Paused(val step: Int) : AgentEvent()
    data class Resumed(val step: Int) : AgentEvent()
    data class TurnEnded(val turn: Int, val finishReason: FinishReason, val steps: Int, val usage: Usage) : AgentEvent()
    data class TurnFailed(val turn: Int, val error: String) : AgentEvent()
    data class TurnCancelled(val turn: Int) : AgentEvent()

    /** F2 · 预算耗尽：本轮以 OUT_OF_BUDGET 结束（不是静默继续，也不是 DONE）。 */
    data class TurnBudgetExceeded(val turn: Int, val reason: String, val used: Long, val limit: Long) : AgentEvent()

    /** F3 · 上下文压缩发生（结构化报告，UI 可展开被丢弃消息并查看全文）。 */
    data class ContextCompacted(val report: CompactionReport) : AgentEvent()

    /** F4 · 影子模型给出的“会调用的工具”方案（从不执行，不进入工具流）。 */
    data class ShadowPlanned(val step: Int, val plans: List<ShadowPlan>) : AgentEvent()

    /** F5 · 回归测试流水线状态（通过 / 新失败 / 修复中 / 修复成功 / 修复失败）。 */
    data class RegressionStateChanged(val step: Int, val outcome: RegressionOutcome) : AgentEvent()
}

/**
 * Immutable UI state. `reduce()` is a pure function so the ViewModel can rebuild the
 * exact same state from a replayed event log (SessionStore.replay()).
 */
@Immutable
data class TurnState(
    val sessionId: String = "session",
    val turn: Int = 0,
    val status: TurnStatus = TurnStatus.IDLE,
    val steps: List<StepUi> = emptyList(),
    val messages: List<ChatMessageUi> = emptyList(),
    val pendingConfirmation: ConfirmationUi? = null,
    val pendingProposal: ProposalUi? = null,
    val plan: List<String> = emptyList(),
    val planIndex: Int = -1,
    val route: RouteInfo? = null,
    val error: String? = null,
    val canResume: Boolean = false,
    val stepCount: Int = 0,
    val lastUsage: Usage? = null,
    val compactions: List<CompactionReport> = emptyList(),
    val shadowPlans: List<ShadowPlan> = emptyList(),
    val regression: RegressionOutcome? = null,
    val budgetExceeded: String? = null,
)

fun TurnState.reduce(e: AgentEvent): TurnState = when (e) {
    is AgentEvent.TurnStarted -> {
        val withUser = if (e.userText.isBlank() && e.attachments.isEmpty()) messages
            else messages + ChatMessageUi("u-${e.turn}", "user", e.userText, attachments = e.attachments)
        copy(
            turn = e.turn, status = TurnStatus.THINKING, steps = emptyList(), pendingConfirmation = null,
            pendingProposal = null, error = null, canResume = false, stepCount = 0, planIndex = -1, plan = emptyList(),
            messages = withUser, shadowPlans = emptyList(), regression = null, budgetExceeded = null,
        )
    }
    is AgentEvent.StepStarted -> {
        val s = StepUi(e.step, e.phase, labelFor(e.phase))
        copy(steps = steps.filterNot { it.index == e.step } + s, stepCount = maxOf(stepCount, e.step), status = statusOf(e.phase))
    }
    is AgentEvent.StepPhaseChanged -> copy(
        steps = steps.map { if (it.index == e.step) it.copy(phase = e.phase, label = labelFor(e.phase)) else it },
        status = statusOf(e.phase),
    )
    is AgentEvent.AssistantDelta -> {
        val list = messages.toMutableList()
        val last = list.lastOrNull()
        if (last != null && last.role == "assistant" && last.streaming) {
            list[list.lastIndex] = last.copy(text = last.text + e.text)
        } else {
            list += ChatMessageUi("a-${e.step}-${System.nanoTime()}", "assistant", e.text, streaming = true)
        }
        copy(messages = list, status = TurnStatus.THINKING)
    }
    is AgentEvent.AssistantReasoningDelta -> copy(status = TurnStatus.THINKING)
    is AgentEvent.AssistantMessage -> {
        val list = messages.toMutableList()
        val last = list.lastOrNull()
        if (last != null && last.role == "assistant" && last.streaming) {
            list[list.lastIndex] = last.copy(text = e.text, streaming = false, model = e.model)
        } else if (e.text.isNotBlank()) {
            list += ChatMessageUi("a-${e.step}-${System.nanoTime()}", "assistant", e.text, model = e.model)
        }
        copy(messages = list)
    }
    is AgentEvent.RouteDecided -> copy(route = e.route)
    is AgentEvent.ToolCallStarted -> {
        val card = ToolCardUi(e.call.id, e.call.name, summarizeArgs(e.call.args), e.sideEffect, StepPhase.ACTING)
        copy(
            steps = steps.map { if (it.index == e.step) it.copy(phase = StepPhase.ACTING, tools = it.tools.filterNot { t -> t.callId == e.call.id } + card, expanded = true) else it },
            status = TurnStatus.ACTING,
        )
    }
    is AgentEvent.ToolCallFinished -> copy(
        steps = steps.map { s ->
            if (s.index != e.step) s else s.copy(
                phase = if (e.result.ok) StepPhase.VERIFYING else StepPhase.FAILED,
                tools = s.tools.map { t ->
                    if (t.callId != e.call.id) t else t.copy(
                        phase = if (e.result.ok) StepPhase.DONE else StepPhase.FAILED,
                        durationMs = e.durationMs,
                        resultSummary = (e.result.content.ifBlank { e.result.error ?: "" }).take(400),
                        ok = e.result.ok,
                        retryable = !e.result.ok,
                        canRetry = !e.result.ok && e.sideEffect != SideEffect.IRREVERSIBLE,
                    )
                },
            )
        },
    )
    is AgentEvent.ConfirmationRequested -> copy(pendingConfirmation = e.request, status = TurnStatus.AWAITING_CONFIRMATION)
    is AgentEvent.ConfirmationResolved -> {
        val wasPending = pendingConfirmation?.requestId == e.requestId
        copy(
            pendingConfirmation = if (wasPending) null else pendingConfirmation,
            status = if (wasPending && status == TurnStatus.AWAITING_CONFIRMATION) TurnStatus.ACTING else status,
        )
    }
    is AgentEvent.ActionExtractionFailed -> copy(error = e.reason, status = TurnStatus.THINKING)
    is AgentEvent.ProposalCreated -> copy(pendingProposal = e.proposal, status = TurnStatus.AWAITING_PROPOSAL)
    is AgentEvent.TurnAwaitingProposal -> copy(
        status = TurnStatus.AWAITING_PROPOSAL,
        lastUsage = e.usage,
        canResume = false,
        stepCount = maxOf(stepCount, e.step),
        messages = messages.map { if (it.streaming) it.copy(streaming = false) else it },
    )
    is AgentEvent.PlanReady -> copy(plan = e.plan, planIndex = 0)
    is AgentEvent.PlanStepCompleted -> copy(
        planIndex = e.planIndex,
        plan = plan.mapIndexed { i, s -> if (i == e.planIndex) when (e.phase) { StepPhase.DONE -> "✓ $s"; StepPhase.FAILED -> "✗ $s"; else -> s } else s },
    )
    is AgentEvent.Paused -> copy(status = TurnStatus.PAUSED, canResume = true)
    is AgentEvent.Resumed -> copy(status = TurnStatus.THINKING, canResume = false)
    is AgentEvent.TurnEnded -> copy(
        status = if (pendingProposal != null) TurnStatus.AWAITING_PROPOSAL else TurnStatus.DONE,
        lastUsage = e.usage, canResume = false, error = null,
        pendingConfirmation = null,
        steps = steps.map { s ->
            val ended = if (s.phase == StepPhase.FAILED || s.tools.any { it.ok == false }) StepPhase.FAILED else StepPhase.DONE
            s.copy(phase = ended, label = labelFor(ended), expanded = false)
        },
        messages = messages.map { if (it.streaming) it.copy(streaming = false) else it },
        stepCount = maxOf(stepCount, e.steps),
    )
    is AgentEvent.TurnFailed -> copy(
        status = TurnStatus.FAILED, error = e.error, canResume = true, pendingConfirmation = null,
        steps = endedSteps("失败"),
        messages = messages.map { if (it.streaming) it.copy(streaming = false) else it },
    )
    is AgentEvent.TurnCancelled -> copy(
        status = TurnStatus.CANCELLED, canResume = true, pendingConfirmation = null,
        steps = endedSteps("已取消"),
        messages = messages.map { if (it.streaming) it.copy(streaming = false) else it },
    )
    is AgentEvent.TurnBudgetExceeded -> copy(
        status = TurnStatus.FAILED, canResume = false, pendingConfirmation = null,
        budgetExceeded = e.reason,
        steps = endedSteps("预算已用尽"),
        error = "OUT_OF_BUDGET: ${e.reason} (${e.used}/${e.limit})",
        messages = messages.map { if (it.streaming) it.copy(streaming = false) else it },
    )
    is AgentEvent.ContextCompacted -> copy(compactions = (compactions + e.report).takeLast(8))
    is AgentEvent.ShadowPlanned -> copy(shadowPlans = (shadowPlans + e.plans).takeLast(50))
    is AgentEvent.RegressionStateChanged -> copy(regression = e.outcome)
}

private fun TurnState.endedSteps(reason: String): List<StepUi> = steps.map { step ->
    if (step.phase == StepPhase.DONE || step.phase == StepPhase.FAILED) step else step.copy(
        phase = StepPhase.FAILED, label = reason, tools = step.tools.map { tool ->
            if (tool.ok != null) tool else tool.copy(phase = StepPhase.FAILED, ok = false, resultSummary = reason, canRetry = false)
        },
    )
}

fun statusOf(p: StepPhase): TurnStatus = when (p) {
    StepPhase.THINKING -> TurnStatus.THINKING
    StepPhase.ACTING -> TurnStatus.ACTING
    StepPhase.VERIFYING -> TurnStatus.ACTING
    StepPhase.DONE -> TurnStatus.ACTING
    StepPhase.FAILED -> TurnStatus.FAILED
}

fun labelFor(p: StepPhase): String = when (p) {
    StepPhase.THINKING -> "思考中"
    StepPhase.ACTING -> "执行中"
    StepPhase.VERIFYING -> "验证中"
    StepPhase.DONE -> "已完成"
    StepPhase.FAILED -> "失败"
}

fun summarizeArgs(args: JsonObject): String {
    val sb = StringBuilder()
    for ((k, v) in args) {
        if (sb.isNotEmpty()) sb.append(" • ")
        val s = v.toString().trim('"')
        sb.append(k).append('=').append(if (s.length > 60) s.take(60) + "…" else s)
        if (sb.length > 160) break
    }
    return sb.toString().ifEmpty { "{}" }
}

fun ToolCardUi.toggle(): ToolCardUi = copy(expanded = !expanded)
fun StepUi.toggle(): StepUi = copy(expanded = !expanded)
