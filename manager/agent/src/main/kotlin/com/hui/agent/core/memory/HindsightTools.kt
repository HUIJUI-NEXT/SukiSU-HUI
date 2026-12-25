package com.hui.agent.core.memory

import com.hui.agent.core.agent.ToolRouter
import com.hui.agent.core.model.protocol.SideEffect
import com.hui.agent.core.model.protocol.ToolResult
import kotlinx.serialization.json.*

/**
 * Hindsight 记忆工具面（独立于 WorkspaceTools 注册，不改变其 22 个工具的快照）。
 *   hindsight_retain   BOOKKEEPING   写一条长期记忆（本地 JSONL；可选镜像远端）
 *   hindsight_recall   READ_ONLY     召回（BM25 + 时间衰减）
 *   hindsight_reflect  READ_ONLY     回顾：对相关记忆做抽取式总结
 *   hindsight_stats    READ_ONLY     记忆库统计
 */
class HindsightTools(private val engine: HindsightEngine) {

    fun register(router: ToolRouter) {
        router.register(
            ToolRouter.spec(
                name = RETAIN,
                description = "把一条长期记忆写入 Hindsight 记忆库（本机 JSONL，可镜像到 Hindsight 服务）。适合记下用户偏好、项目约定、已确认的事实。",
                sideEffect = SideEffect.BOOKKEEPING,
                requiresConfirmation = false,
                schema = """{"type":"object","properties":{"content":{"type":"string","minLength":1,"maxLength":2000},"type":{"type":"string","enum":["world","experience","observation"]},"context":{"type":"string","maxLength":500},"tags":{"type":"array","items":{"type":"string"}},"importance":{"type":"integer","minimum":1,"maximum":5}},"required":["content"],"additionalProperties":false}""",
            ),
            timeoutMs = 8_000,
        ) { a, ctx ->
            try {
                val content = a.str("content")?.trim().orEmpty()
                if (content.isEmpty()) return@register ToolResult(ctx.callId, false, "", error = "content is required")
                val r = engine.remember(
                    content = content,
                    type = MemoryType.parse(a.str("type")),
                    context = a.str("context") ?: "",
                    tags = a.strList("tags"),
                    importance = a.int("importance") ?: 3,
                )
                ToolResult(ctx.callId, true, "Hindsight 记忆已写入：${r.ids.firstOrNull() ?: "-"}（新增 ${r.accepted}，去重 ${r.deduped}）")
            } catch (e: Exception) {
                ToolResult(ctx.callId, false, "", error = "hindsight_retain failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }

        router.register(
            ToolRouter.spec(
                name = RECALL,
                description = "从 Hindsight 记忆库召回与查询相关的既往记忆（BM25 + 时间衰减 + 标签加分）。",
                sideEffect = SideEffect.READ_ONLY,
                requiresConfirmation = false,
                schema = """{"type":"object","properties":{"query":{"type":"string","minLength":1},"topK":{"type":"integer","minimum":1,"maximum":20},"types":{"type":"array","items":{"type":"string","enum":["world","experience","observation"]}}},"required":["query"],"additionalProperties":false}""",
            ),
            timeoutMs = 8_000,
        ) { a, ctx ->
            try {
                val q = a.str("query")?.trim().orEmpty()
                if (q.isEmpty()) return@register ToolResult(ctx.callId, false, "", error = "query is required")
                val hits = engine.recall(q, a.int("topK") ?: 5, MemoryType.parseSet(a.strList("types")))
                if (hits.isEmpty()) return@register ToolResult(ctx.callId, true, "无匹配的 Hindsight 记忆")
                val text = hits.joinToString("\n") { h ->
                    "[${h.item.type.wire()}] ${h.item.id} score=${"%.3f".format(h.score)} · ${h.item.content.replace('\n', ' ').take(300)}"
                }
                ToolResult(ctx.callId, true, text, artifacts = hits.map { it.item.id })
            } catch (e: Exception) {
                ToolResult(ctx.callId, false, "", error = "hindsight_recall failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }

        router.register(
            ToolRouter.spec(
                name = REFLECT,
                description = "Hindsight 回顾：围绕一个问题汇总记忆库中最相关的记忆（离线为抽取式摘要，远端为 Hindsight reflect）。",
                sideEffect = SideEffect.READ_ONLY,
                requiresConfirmation = false,
                schema = """{"type":"object","properties":{"query":{"type":"string","minLength":1},"topK":{"type":"integer","minimum":1,"maximum":20}},"required":["query"],"additionalProperties":false}""",
            ),
            timeoutMs = 15_000,
        ) { a, ctx ->
            try {
                val q = a.str("query")?.trim().orEmpty()
                if (q.isEmpty()) return@register ToolResult(ctx.callId, false, "", error = "query is required")
                val r = engine.reflect(q, a.int("topK") ?: 8)
                ToolResult(ctx.callId, true, r.text, artifacts = r.basedOn.take(20))
            } catch (e: Exception) {
                ToolResult(ctx.callId, false, "", error = "hindsight_reflect failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }

        router.register(
            ToolRouter.spec(
                name = STATS,
                description = "Hindsight 记忆库统计：条数、按类型分布、字节数、最近时间。",
                sideEffect = SideEffect.READ_ONLY,
                requiresConfirmation = false,
                schema = """{"type":"object","properties":{},"additionalProperties":false}""",
            ),
            timeoutMs = 5_000,
        ) { _, ctx ->
            try {
                val s = engine.stats()
                val by = s.byType.entries.joinToString(", ") { "${it.key.wire()}=${it.value}" }
                ToolResult(ctx.callId, true, "bank=${s.bankId} items=${s.items} bytes=${s.bytes} lastAt=${s.lastAt ?: 0} types: $by")
            } catch (e: Exception) {
                ToolResult(ctx.callId, false, "", error = "hindsight_stats failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    companion object {
        const val RETAIN = "hindsight_retain"
        const val RECALL = "hindsight_recall"
        const val REFLECT = "hindsight_reflect"
        const val STATS = "hindsight_stats"
        val ALL = setOf(RETAIN, RECALL, REFLECT, STATS)
    }

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.strList(k: String): List<String> =
        (this[k] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
}
