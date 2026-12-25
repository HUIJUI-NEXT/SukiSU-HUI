package com.hui.agent.core.model.router

import com.hui.agent.core.audit.AuditSink
import com.hui.agent.core.model.protocol.*
import com.hui.agent.core.model.provider.PromptToolProtocol
import com.hui.agent.core.model.provider.Provider
import com.hui.agent.core.model.provider.ProviderRegistry
import com.hui.agent.core.model.provider.XiaoliApi
import kotlinx.coroutines.flow.collect
import kotlinx.serialization.json.JsonObject

enum class TaskType { PLANNING, CODE_GENERATION, DIFF_REVIEW, TERMINAL_DEBUG, SUMMARIZE }
enum class RoutingStrategy { OFFLINE_FIRST, PRIVACY_FIRST, COST_FIRST, LATENCY_FIRST }

data class ModelTarget(
    val providerId: String,
    val model: String,
    val offline: Boolean = false,
    val inputCostPerMTok: Double = 0.0,
    val outputCostPerMTok: Double = 0.0,
    val expectedLatencyMs: Int = 800,
    val contextWindow: Int = 128_000,
    val tasks: Set<TaskType> = TaskType.values().toSet(),
    val allowsVision: Boolean = true,
    val label: String = "$providerId/$model",
)

data class RoutingConfig(
    val strategy: RoutingStrategy = RoutingStrategy.COST_FIRST,
    val offlineOnly: Boolean = false,
    val locked: ModelTarget? = null,
    val targets: List<ModelTarget> = DEFAULT_TARGETS,
    val preferred: ModelTarget? = null,
) {
    companion object {
        val DEFAULT_TARGETS = listOf(
            // 内置小栎 API：成本最低；没填 Key 时 ModelRouter 会自动跳过，回退到下面的供应商。
            ModelTarget(XiaoliApi.ID, XiaoliApi.DEFAULT_MODEL, false, 0.07, 0.14, 500, XiaoliApi.CONTEXT_WINDOW,
                TaskType.values().toSet(), true),
            ModelTarget("deepseek", "deepseek-v4.1-flash-1214", false, 0.14, 0.28, 700, 128_000,
                TaskType.values().toSet(), true),
            ModelTarget("openai", "gpt-4.1-mini", false, 0.40, 1.60, 900, 128_000, TaskType.values().toSet(), true),
            ModelTarget("anthropic", "claude-sonnet-4-5", false, 3.0, 15.0, 1100, 200_000, TaskType.values().toSet(), true),
            ModelTarget("gemini", "gemini-2.5-pro", false, 1.25, 10.0, 1000, 1_048_576, TaskType.values().toSet(), true),
            ModelTarget("ollama", "qwen2.5-coder:7b", true, 0.0, 0.0, 1200, 32_000, TaskType.values().toSet(), false),
            ModelTarget("llamacpp", "local", true, 0.0, 0.0, 1500, 32_000, TaskType.values().toSet(), false),
        )
    }
}

data class RouteDecision(
    val task: TaskType,
    val target: ModelTarget,
    val reason: String,
    val degraded: Boolean = false,
    val downgrades: List<String> = emptyList(),
)

data class ModelRunResult(
    val decision: RouteDecision,
    val text: String,
    val reasoning: String,
    val toolCalls: List<ToolCall>,
    val finishReason: FinishReason,
    val usage: Usage,
    val latencyMs: Long,
    val attempts: Int,
    val fallbackUsed: Boolean,
    val model: String,
    val providerId: String,
)

class NoAvailableModelException(message: String) : Exception(message)

/**
 * Picks a provider+model per task, walks the fallback chain on failure, applies
 * capability degradation (prompt-based JSON tool protocol, non-streaming), and
 * records every decision to the audit log. A user lock is never silently overridden.
 */
class ModelRouter(
    private val registry: ProviderRegistry,
    @Volatile private var config: RoutingConfig = RoutingConfig(),
    private val audit: AuditSink,
) {
    fun updateConfig(c: RoutingConfig) { config = c }
    fun config(): RoutingConfig = config

    private fun isLocal(id: String) = id in setOf("ollama", "llamacpp", "local", "lmstudio", "vllm") || registry.get(id)?.isLocalRuntime == true

    fun candidates(task: TaskType, estimatedTokens: Int = 0): List<ModelTarget> {
        config.locked?.let { locked ->
            // 锁定模型也要服从「仅离线 / 仅本地」：锁的是远程模型而离线优先时，宁可无候选也不外发
            if (config.offlineOnly && !(locked.offline || isLocal(locked.providerId))) return emptyList()
            return listOf(locked)
        }
        var pool = config.targets.filter { task in it.tasks }
        if (pool.isEmpty()) pool = config.targets
        if (config.offlineOnly) pool = pool.filter { it.offline || isLocal(it.providerId) }
        if (pool.isEmpty()) return emptyList()
        val sorted = when (config.strategy) {
            RoutingStrategy.COST_FIRST -> pool.sortedBy { it.inputCostPerMTok + it.outputCostPerMTok }
            RoutingStrategy.LATENCY_FIRST -> pool.sortedBy { it.expectedLatencyMs }
            RoutingStrategy.OFFLINE_FIRST -> pool.sortedBy { if (it.offline || isLocal(it.providerId)) 0 else 1 }
            RoutingStrategy.PRIVACY_FIRST -> pool.sortedBy {
                val localRank = if (it.offline || isLocal(it.providerId)) 0 else 1
                localRank * 1_000_000 + (it.inputCostPerMTok + it.outputCostPerMTok).toInt()
            }
        }
        // Providers without an API key cannot be used (except local).
        val usable = sorted.filter { target ->
            val provider = registry.get(target.providerId) ?: return@filter false
            isLocal(target.providerId) || provider.hasCredentials()
        }
        // An explicit preference changes order, not eligibility. Privacy/local-first remain hard tiers.
        val preferred = config.preferred
        val localFirst = config.strategy == RoutingStrategy.PRIVACY_FIRST || config.strategy == RoutingStrategy.OFFLINE_FIRST
        val ranked = if (preferred == null) usable else usable.sortedWith(
            compareBy<ModelTarget> { if (localFirst && !it.offline && !isLocal(it.providerId)) 1 else 0 }
                .thenBy { if (it.providerId == preferred.providerId && it.model == preferred.model) 0 else 1 }
        )
        // Tokens larger than the model context window are pushed to the back.
        return if (estimatedTokens > 0) ranked.sortedBy { if (estimatedTokens > it.contextWindow) 1 else 0 }
        else ranked
    }

    suspend fun run(
        request: ModelRequest,
        task: TaskType,
        onText: (String) -> Unit = {},
        onReasoning: (String) -> Unit = {},
    ): ModelRunResult {
        val candidates = candidates(task, estimate(request))
        if (candidates.isEmpty()) {
            audit.audit("ModelRouteDecision", mapOf("task" to task.name, "status" to "no_candidate", "offlineOnly" to config.offlineOnly))
            throw NoAvailableModelException("no model available for $task (offlineOnly=${config.offlineOnly})")
        }
        val locked = config.locked != null
        var attempt = 0
        var lastError: Exception? = null

        for (target in candidates) {
            if (config.offlineOnly && !target.offline && !isLocal(target.providerId)) continue
            attempt++
            val provider = registry.get(target.providerId) ?: continue
            val caps = provider.capabilities()
            val degradations = ArrayList<String>()
            val effective: ModelRequest

            // Capability degradation: prompt-based JSON action protocol when no native tool calling.
            if (request.tools.isNotEmpty() && !caps.toolCalling) {
                degradations += "no_tool_calling:prompt_json"
                val suffix = PromptToolProtocol.buildSystemSuffix(request.tools)
                effective = request.copy(
                    systemPrompt = (request.systemPrompt ?: "") + suffix,
                    modelOverride = target.model,
                )
            } else effective = request.copy(modelOverride = target.model)

            if (!provider.capabilities().streaming) degradations += "no_streaming:non_stream"
            if (request.tools.size > 1 && !caps.parallelToolCalls) degradations += "no_parallel_tools:serial"
            // 无视觉能力：把图片块替换成文本占位（不丢整条消息，也不假装做过 OCR）
            val outbound: ModelRequest
            val visionOk = caps.vision && target.allowsVision
            if (effective.messages.any { m -> m.blocks.any { it is ContentBlock.Image } } && !visionOk) {
                degradations += "no_vision:image_placeholder"
                outbound = effective.copy(messages = effective.messages.map { m ->
                    if (m.blocks.none { it is ContentBlock.Image }) m
                    else ChatMessage(m.role, m.blocks.map { b ->
                        if (b is ContentBlock.Image) ContentBlock.Text("[图片已省略：模型 ${target.model} 不支持视觉输入（${b.mediaType}）]") else b
                    })
                })
            } else outbound = effective

            val t0 = System.nanoTime()
            val text = StringBuilder(); val reasoning = StringBuilder()
            val calls = ArrayList<ToolCall>()
            var usage = Usage()
            var finish = FinishReason.STOP
            var failure: String? = null

            try {
                if (provider.capabilities().streaming && request.stream) {
                    provider.stream(outbound).collect { ev ->
                        when (ev) {
                            is StreamEvent.TextDelta -> { text.append(ev.text); onText(ev.text) }
                            is StreamEvent.ReasoningDelta -> { reasoning.append(ev.text); onReasoning(ev.text) }
                            is StreamEvent.ToolCallComplete -> calls += ev.call
                            is StreamEvent.ToolCallDelta -> { /* handled by ToolCallComplete */ }
                            is StreamEvent.UsageReport -> usage = ev.usage
                            is StreamEvent.Done -> finish = ev.finishReason
                            is StreamEvent.Failure -> failure = ev.message
                        }
                    }
                } else {
                    val r = provider.complete(outbound)
                    for (b in r.contentBlocks) when (b) {
                        is ContentBlock.Text -> { text.append(b.text); onText(b.text) }
                        is ContentBlock.Reasoning -> { reasoning.append(b.text); onReasoning(b.text) }
                        else -> Unit
                    }
                    calls += r.toolCalls
                    usage = r.usage
                    finish = r.finishReason
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // cancellation must propagate: never fall back to another provider after cancel
                throw e
            } catch (e: Exception) { failure = e.message ?: e.javaClass.simpleName }

            val latency = (System.nanoTime() - t0) / 1_000_000

            // A transport that silently ends (e.g. a malformed SSE response) is not a completed turn.
            if (failure == null && (finish == FinishReason.ERROR || finish == FinishReason.CANCELLED ||
                text.isBlank() && calls.isEmpty())) failure = "模型没有返回可用内容，请检查模型名称或服务连接"

            if (failure != null) {
                lastError = ProviderException(failure)
                audit.audit("ModelRouteDecision", mapOf(
                    "task" to task.name, "provider" to target.providerId, "model" to target.model,
                    "status" to "failed", "error" to failure.take(200), "latencyMs" to latency, "attempt" to attempt,
                ))
                if (locked) break // lock: no silent switch
                continue
            }

            // Prompt-protocol parse for providers that lacked native tool calling.
            if (request.tools.isNotEmpty() && !caps.toolCalling && calls.isEmpty()) {
                PromptToolProtocol.parse(text.toString())?.let { parsed ->
                    val known = request.tools.any { it.name == parsed.tool }
                    if (known) {
                        calls += ToolCall("prompt_${System.nanoTime()}", parsed.tool, parsed.args)
                        finish = FinishReason.TOOL_CALLS
                    }
                }
            }
            if (calls.isNotEmpty()) finish = FinishReason.TOOL_CALLS

            val decision = RouteDecision(task, target, reason = strategyReason(), degraded = degradations.isNotEmpty(), downgrades = degradations)
            audit.audit("ModelRouteDecision", mapOf(
                "task" to task.name, "provider" to target.providerId, "model" to target.model,
                "strategy" to config.strategy.name, "locked" to locked, "degraded" to degradations.isNotEmpty(),
                "downgrades" to degradations, "latencyMs" to latency, "inputTokens" to usage.inputTokens,
                "outputTokens" to usage.outputTokens, "attempt" to attempt,
            ))
            return ModelRunResult(
                decision, text.toString(), reasoning.toString(), calls, finish, usage, latency,
                attempt, attempt > 1, target.model, target.providerId,
            )
        }
        if (locked) {
            audit.audit("ModelRouteDecision", mapOf("task" to task.name, "status" to "locked_failed",
                "error" to (lastError?.message ?: "unknown").take(200)))
            throw lastError ?: ProviderException("locked model failed")
        }
        audit.audit("ModelRouteDecision", mapOf("task" to task.name, "status" to "all_failed",
            "error" to (lastError?.message ?: "unknown").take(200)))
        throw lastError ?: NoAvailableModelException("all candidates failed")
    }

    private fun strategyReason(): String = when (config.strategy) {
        RoutingStrategy.COST_FIRST -> "lowest cost per token"
        RoutingStrategy.LATENCY_FIRST -> "lowest expected latency"
        RoutingStrategy.OFFLINE_FIRST -> "prefer offline/local providers"
        RoutingStrategy.PRIVACY_FIRST -> "prefer local/private providers, then cost"
    }

    private fun estimate(request: ModelRequest): Int =
        request.messages.sumOf { m -> m.blocks.sumOf { b ->
            when (b) {
                is ContentBlock.Text -> b.text.length / 4
                is ContentBlock.Reasoning -> b.text.length / 4
                is ContentBlock.Image -> 256
                is ContentBlock.ToolCallBlock -> (b.call.name.length + b.call.args.toString().length) / 4
                is ContentBlock.ToolResultBlock -> b.result.content.length / 4
            }
        } } + request.tools.sumOf { (it.name.length + it.description.length + it.parameters.toString().length) / 4 }
}
