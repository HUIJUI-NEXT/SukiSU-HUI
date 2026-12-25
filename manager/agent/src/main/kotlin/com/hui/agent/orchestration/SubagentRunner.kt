package com.hui.agent.orchestration

import com.hui.agent.AppContainer
import com.hui.agent.core.agent.AgentLoop
import com.hui.agent.core.agent.ConfirmationDecision
import com.hui.agent.core.agent.ConfirmationHandler
import com.hui.agent.core.agent.ConfirmationRequest
import com.hui.agent.core.agent.ToolRouter
import com.hui.agent.core.agent.TurnStatus
import com.hui.agent.core.model.protocol.SideEffect
import com.hui.agent.core.model.protocol.ToolResult
import com.hui.agent.core.model.router.ModelRouter
import com.hui.agent.core.model.router.ModelTarget
import com.hui.agent.core.model.router.RoutingConfig
import com.hui.agent.core.model.router.TaskType
import com.hui.agent.core.orchestration.SubagentEnvelope
import com.hui.agent.core.safety.SafetyGuard
import com.hui.agent.core.session.SessionLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * 子智能体执行器：给指挥官一个 `subagent` 工具，按模型目标起一个独立 AgentLoop 工人。
 *
 * 原理对齐 Eta：
 *  - 工人不继承主会话历史（fresh），不注入破甲帧，只拿中性工单 + WorkerBrief；
 *  - 只读工人使用只读取证工具面，可写工人可落盘/跑命令，但不能再嵌套 subagent；
 *  - 每次调用锁定一个模型目标，支持 xiaoli 下 DeepSeek / GPT 多模型并存；
 *  - 可写工人用互斥锁串行，只读工人可并行（ToolRouter 把 subagent 当只读工具并发执行）。
 */
class SubagentRunner(
    private val container: AppContainer,
    private val guard: SafetyGuard,
    private val parentRouter: ToolRouter,
    private val workspaceDir: File,
    private val sessionDir: File,
) {
    private val writeMutex = Mutex()
    private val seq = AtomicInteger(0)

    suspend fun run(
        callId: String,
        description: String,
        prompt: String,
        readonly: Boolean,
        modelArg: String?,
    ): ToolResult {
        if (prompt.isBlank()) return fail(callId, "INVALID_ARGUMENTS", "prompt 不能为空")
        if (description.isBlank()) return fail(callId, "INVALID_ARGUMENTS", "description 不能为空")

        val requested = modelArg?.takeIf { it.isNotBlank() } ?: container.orchestrationConfig.workerModel()
        val target = when {
            requested.isNullOrBlank() -> primaryTarget()
            else -> resolveTarget(requested)
        } ?: return fail(callId, "UNKNOWN_MODEL", "子智能体模型不可用：$requested")

        val provider = container.providerRegistry.get(target.providerId)
            ?: return fail(callId, "UNKNOWN_PROVIDER", "找不到供应商：${target.providerId}")
        if (!provider.hasCredentials() && target.providerId !in LOCAL_IDS) {
            return fail(callId, "NO_CREDENTIALS", "供应商 ${target.providerId} 没有配置 Key")
        }

        val id = "sa_" + seq.incrementAndGet().toString().padStart(2, '0') + "_" + UUID.randomUUID().toString().take(4)
        val childRouter = ModelRouter(
            container.providerRegistry,
            RoutingConfig(locked = target, targets = listOf(target)),
            container.auditStore,
        )
        val childTools = parentRouter.copyFiltered(exclude = setOf("subagent"), onlyReadOnly = readonly)
        val childLog = SessionLog(File(sessionDir, "subagent_$id.jsonl"))
        val workerPrompt = SubagentEnvelope.wrap(
            subagentId = id,
            description = description,
            prompt = prompt,
            readonly = readonly,
            workspace = workspaceDir.absolutePath,
        )
        val loop = AgentLoop(
            router = childRouter,
            tools = childTools,
            guard = guard,
            sessionLog = childLog,
            confirmation = AutoApprove,
            audit = container.auditStore,
            maxSteps = 12,
            systemPrompt = AgentLoop.DEFAULT_SYSTEM_PROMPT,
            workspaceDir = workspaceDir,
        )

        val runBlock: suspend () -> ToolResult = {
            coroutineScope {
                loop.attachScope(this)
                loop.start(workerPrompt)
                val terminal = withTimeoutOrNull(WORKER_TIMEOUT_MS) {
                    loop.state.first {
                        it.status == TurnStatus.DONE || it.status == TurnStatus.FAILED ||
                            it.status == TurnStatus.CANCELLED || it.status == TurnStatus.AWAITING_PROPOSAL
                    }
                }
                if (terminal == null) {
                    loop.cancel()
                    fail(callId, "SUBAGENT_TIMEOUT", "子智能体 $id 超时（${WORKER_TIMEOUT_MS / 1000}s）")
                } else {
                    val last = terminal.messages.lastOrNull { it.role == "assistant" }?.text?.trim().orEmpty()
                    val ok = terminal.status == TurnStatus.DONE
                    val summary = last.take(MAX_SUMMARY_CHARS)
                    val payload = buildJsonObject {
                        put("ok", ok)
                        put("subagent_id", id)
                        put("description", description)
                        put("readonly", readonly)
                        put("model", target.label)
                        put("status", terminal.status.name)
                        put("steps", terminal.stepCount)
                        put("summary", summary)
                        terminal.error?.let { put("error", it.take(600)) }
                    }.toString()
                    if (ok) ToolResult(callId, true, payload)
                    else ToolResult(callId, false, payload, error = terminal.error ?: "子智能体状态 ${terminal.status}")
                }
            }
        }

        // 可写工人串行，避免两个工人同时改工作区；只读工人直接并发。
        return if (readonly) runBlock() else writeMutex.withLock { runBlock() }
    }

    private fun primaryTarget(): ModelTarget {
        val cfg = container.modelConfigStore.load()
        val targets = container.modelConfigStore.toRoutingConfig().targets
        return targets.firstOrNull { it.providerId == cfg.defaultProvider && it.model == cfg.defaultModel }
            ?: targets.firstOrNull { it.providerId == cfg.defaultProvider && container.providerRegistry.get(it.providerId)?.hasCredentials() == true }
            ?: targets.firstOrNull { container.providerRegistry.get(it.providerId)?.hasCredentials() == true }
            ?: targets.firstOrNull()
            ?: ModelTarget("xiaoli", "gpt-6.1-sol", false, 0.07, 0.14, 500, 128_000, TaskType.values().toSet(), true)
    }

    private fun resolveTarget(raw: String): ModelTarget? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        val targets = container.modelConfigStore.toRoutingConfig().targets
        targets.firstOrNull {
            it.providerId == s || it.model == s || it.label == s || "${it.providerId}/${it.model}" == s
        }?.let { return it }
        val ref = OrchestrationConfig.parseModelRef(s) ?: return null
        if (container.providerRegistry.get(ref.providerId) == null) return null
        return ModelTarget(
            providerId = ref.providerId,
            model = ref.model,
            offline = false,
            inputCostPerMTok = 0.0,
            outputCostPerMTok = 0.0,
            expectedLatencyMs = 800,
            contextWindow = 128_000,
            tasks = TaskType.values().toSet(),
            allowsVision = true,
            label = "${ref.providerId}/${ref.model}",
        )
    }

    private fun fail(callId: String, code: String, message: String): ToolResult =
        ToolResult(callId, false, buildJsonObject {
            put("ok", false)
            put("code", code)
            put("message", message)
        }.toString(), error = message)

    private object AutoApprove : ConfirmationHandler {
        override suspend fun confirm(request: ConfirmationRequest): ConfirmationDecision = ConfirmationDecision.APPROVE
    }

    companion object {
        const val TOOL_NAME = "subagent"
        const val TOOL_TIMEOUT_MS = 300_000L
        private const val WORKER_TIMEOUT_MS = 280_000L
        private const val MAX_SUMMARY_CHARS = 12_000
        private val LOCAL_IDS = setOf("ollama", "llamacpp", "local", "lmstudio", "vllm")
    }
}
