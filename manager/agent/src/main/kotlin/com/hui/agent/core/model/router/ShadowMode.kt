package com.hui.agent.core.model.router

import com.hui.agent.core.audit.AuditSink
import com.hui.agent.core.model.protocol.ContentBlock
import com.hui.agent.core.model.protocol.ModelRequest
import com.hui.agent.core.model.protocol.Usage
import com.hui.agent.core.model.provider.ProviderRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** F4 · 影子模型给出的“如果让我做，我会调这些工具”的方案（从不执行）。 */
data class ShadowPlan(
    val providerId: String,
    val model: String,
    val wouldCallTools: List<String>,
    val text: String,
    val usage: Usage,
    val latencyMs: Long,
    val error: String? = null,
) {
    val summary: String
        get() = when {
            error != null -> "影子失败：$error"
            wouldCallTools.isEmpty() -> "影子：不调用工具 · ${text.replace('\n', ' ').take(120)}"
            else -> "影子：会调用 ${wouldCallTools.joinToString(" | ")}"
        }
}

/**
 * F4 · 多模型影子模式。
 *
 * 主模型（ModelRouter）照常执行；影子 provider 列表在并行收到同一份 ModelRequest，但**不执行任何工具**，
 * 只把其“would call”工具方案写入 AuditStore（mode=shadow）。影子响应不进入会话工具流，
 * 也不计入 ToolBudget（预算/计时只统计主模型，由 AgentLoop 仅对主模型调用 recordModel/recordTool 保证）。
 */
class ShadowRunner(
    private val registry: ProviderRegistry,
    private val audit: AuditSink,
    private val providerIds: () -> List<String> = { emptyList() },
) {
    fun isEnabled(): Boolean = providerIds().any { registry.get(it) != null }

    fun shadowProviderIds(): List<String> = providerIds().filter { registry.get(it) != null }

    suspend fun runShadow(request: ModelRequest, task: TaskType, primary: ModelRunResult? = null): List<ShadowPlan> = coroutineScope {
        val ids = shadowProviderIds()
        if (ids.isEmpty()) return@coroutineScope emptyList()
        ids.map { id -> async { runOne(id, request, task, primary) } }.map { it.await() }
    }

    private suspend fun runOne(id: String, request: ModelRequest, task: TaskType, primary: ModelRunResult?): ShadowPlan {
        val provider = registry.get(id)
            ?: return ShadowPlan(id, id, emptyList(), "", Usage(), 0, error = "provider not registered")
        // 影子请求：同一消息 + 同一工具清单 + 影子系统提示；非流式（影子不参与 UI 流式渲染）
        val shadowRequest = request.copy(
            stream = false,
            systemPrompt = (request.systemPrompt ?: "") + SHADOW_SUFFIX,
            metadata = request.metadata + ("mode" to "shadow"),
        )
        val t0 = System.nanoTime()
        return try {
            val resp = provider.complete(shadowRequest)
            val latency = (System.nanoTime() - t0) / 1_000_000
            val calls = resp.toolCalls.map { c -> "${c.name}(${c.args.toString().take(200)})" }
            val text = resp.contentBlocks.filterIsInstance<ContentBlock.Text>().joinToString("\n") { it.text }
            audit.audit("ShadowModelResponse", mapOf(
                "mode" to "shadow",
                "provider" to id, "model" to id, "task" to task.name,
                "primaryProvider" to (primary?.providerId ?: ""), "primaryModel" to (primary?.model ?: ""),
                "wouldCallTools" to calls.joinToString(" | "),
                "wouldCallCount" to calls.size,
                "text" to text.take(400),
                "latencyMs" to latency,
                "tokensIn" to resp.usage.inputTokens, "tokensOut" to resp.usage.outputTokens,
                "executed" to false,
            ))
            ShadowPlan(id, id, calls, text, resp.usage, latency, null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val latency = (System.nanoTime() - t0) / 1_000_000
            audit.audit("ShadowModelResponse", mapOf(
                "mode" to "shadow", "provider" to id, "task" to task.name,
                "error" to (e.message ?: e.javaClass.simpleName).take(200), "latencyMs" to latency, "executed" to false,
            ))
            ShadowPlan(id, id, emptyList(), "", Usage(), latency, error = e.message ?: e.javaClass.simpleName)
        }
    }

    companion object {
        const val SHADOW_SUFFIX = "\n\n[SHADOW MODE] 你是影子模型：不要执行任何工具，只输出“如果由你来做，你会调用哪些工具及参数摘要”。"
    }
}
