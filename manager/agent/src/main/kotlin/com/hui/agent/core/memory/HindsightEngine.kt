package com.hui.agent.core.memory

import com.hui.agent.core.agent.MemoryHook
import com.hui.agent.core.audit.AuditSink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Hindsight 记忆引擎（HUI Agent 侧的门面）：
 *  - 本地 JSONL 引擎永远是真相源（写穿）
 *  - 可选 Hindsight HTTP 服务做镜像/增强（best-effort，失败静默回退本地）
 *  - 实现 MemoryHook：AgentLoop 每轮 step 1 注入 top-K 摘要；STOP 后自动 retain 一条摘要
 */
class HindsightEngine(
    dir: File,
    private val audit: AuditSink? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val remote: HindsightClient? = null,
    private val bankId: String = "hui-local",
    private val topK: Int = 4,
    private val maxDigestChars: Int = 1_200,
) : MemoryHook {
    private val local = LocalMemoryEngine(dir, clock)
    private var autoTurnCount = 0

    fun bank(): String = bankId

    fun items(): List<MemoryItem> = local.items(bankId)

    fun remember(
        content: String,
        type: MemoryType = MemoryType.EXPERIENCE,
        context: String = "",
        tags: List<String> = emptyList(),
        importance: Int = 3,
        documentId: String? = null,
    ): RetainResult {
        val r = local.retain(bankId, listOf(RetainItem(content, context, documentId, tags, type, importance)))
        audit?.audit("HindsightRetain", mapOf("bank" to bankId, "accepted" to r.accepted, "deduped" to r.deduped))
        val rmt = remote
        if (rmt != null && r.accepted > 0) {
            runCatching { rmt.retain(bankId, listOf(RetainItem(content, context, documentId, tags, type, importance))) }
        }
        return r
    }

    fun recall(query: String, limit: Int = 8, types: Set<MemoryType> = emptySet()): List<RecallHit> {
        val localHits = local.recall(RecallQuery(query, bankId, types, limit))
        if (localHits.isNotEmpty()) return localHits
        val remoteHits = runCatching { remote?.recall(bankId, query, limit) }.getOrNull()
        return remoteHits ?: emptyList()
    }

    fun reflect(query: String, limit: Int = 8): ReflectResult {
        val remoteText = runCatching { remote?.reflect(bankId, query) }.getOrNull()
        if (!remoteText.isNullOrBlank()) return ReflectResult(remoteText, emptyList(), emptyList())
        return local.reflect(bankId, query, limit)
    }

    fun stats(): MemoryStats = local.stats(bankId)

    fun delete(ids: Collection<String>): Int = local.delete(bankId, ids)

    /** 供 UI / 调试用：把召回结果拼成可读文本。 */
    fun digest(query: String, limit: Int = topK): String =
        HindsightPrompt.render(recall(query, limit), maxDigestChars)

    // ---- MemoryHook -------------------------------------------------------------------

    override suspend fun recallBlock(turn: Int, query: String): String = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext ""
        runCatching { digest(query, topK) }.getOrDefault("")
    }

    override suspend fun onTurnEnd(turn: Int, userText: String, finalText: String, tools: List<String>) =
        withContext(Dispatchers.IO) {
            if (userText.isBlank() || finalText.length < 40) return@withContext
            if (autoTurnCount >= MAX_AUTO_PER_SESSION) return@withContext
            val content = "用户请求：${userText.replace('\n', ' ').take(200)}；结论：${finalText.replace('\n', ' ').take(500)}"
            val ok = runCatching {
                remember(
                    content = content,
                    type = MemoryType.EXPERIENCE,
                    context = if (tools.isEmpty()) "对话结论" else "使用工具: ${tools.distinct().take(8).joinToString(",")}",
                    tags = listOf("auto", "turn"),
                    importance = 2,
                    documentId = "auto-turn-$turn",
                )
            }.isSuccess
            if (ok) autoTurnCount++
            audit?.audit("HindsightAutoRetain", mapOf("turn" to turn, "chars" to content.length, "ok" to ok))
        }

    private companion object {
        const val MAX_AUTO_PER_SESSION = 20
    }
}
