package com.hui.agent.core.memory

import com.hui.agent.core.model.provider.Http
import kotlinx.serialization.json.*
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 可选：真实 Hindsight 服务（github.com/hindsightai/hindsight）的 HTTP 客户端。
 * 端点与官方 OpenAPI 对齐：
 *   GET  /health
 *   POST /v1/default/banks/{bank_id}/memories            （retain）
 *   POST /v1/default/banks/{bank_id}/memories/recall     （recall）
 *   POST /v1/default/banks/{bank_id}/reflect             （reflect）
 * 本地 JSONL 引擎始终可用；这个客户端只在用户显式配置 baseUrl 后才被 HindsightEngine 使用。
 */
class HindsightClient(
    private val baseUrl: String = "http://127.0.0.1:8888",
    private val apiKey: () -> String? = { null },
    private val timeoutMs: Long = 4_000,
) {
    private val root = baseUrl.trimEnd('/')

    private fun call(path: String, body: String?, method: String = "POST"): String? {
        return runCatching {
            val builder = Request.Builder().url("$root$path")
            apiKey()?.takeIf { it.isNotBlank() }?.let { builder.header("Authorization", "Bearer $it") }
            builder.header("Accept", "application/json")
            if (method == "GET") builder.get()
            else builder.post(body.orEmpty().toRequestBody(Http.JSON))
            Http.client.newBuilder().callTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS).build()
                .newCall(builder.build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
        }.getOrNull()
    }

    fun health(): Boolean = call("/health", null, "GET")?.isNotBlank() == true

    fun retain(bankId: String, items: List<RetainItem>): Boolean {
        if (items.isEmpty()) return false
        val payload = buildJsonObject {
            putJsonArray("items") {
                for (i in items) addJsonObject {
                    put("content", i.content)
                    if (i.context.isNotBlank()) put("context", i.context)
                    i.documentId?.let { put("document_id", it) }
                    if (i.tags.isNotEmpty()) putJsonArray("tags") { i.tags.forEach { add(it) } }
                }
            }
            put("async", true)
        }
        return call("/v1/default/banks/$bankId/memories", payload.toString()) != null
    }

    /** 返回 null 表示远端不可用（调用方回退本地）。 */
    fun recall(bankId: String, query: String, topK: Int = 8): List<RecallHit>? {
        val payload = buildJsonObject {
            put("query", query)
            put("max_tokens", 1_200)
        }
        val text = call("/v1/default/banks/$bankId/memories/recall", payload.toString()) ?: return null
        return runCatching {
            val arr = Json.parseToJsonElement(text).jsonObject["results"] as? JsonArray ?: JsonArray(emptyList())
            arr.take(topK).mapNotNull { e ->
                val o = e.jsonObject
                val content = (o["text"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val id = (o["id"] as? JsonPrimitive)?.contentOrNull ?: "remote_${content.hashCode()}"
                RecallHit(
                    MemoryItem(
                        id = id, type = MemoryType.parse((o["type"] as? JsonPrimitive)?.contentOrNull),
                        content = content, contentHash = MemoryTokenizer.sha256Short(content),
                    ),
                    score = 0.5,
                )
            }
        }.getOrNull()
    }

    fun reflect(bankId: String, query: String): String? {
        val payload = buildJsonObject { put("query", query) }
        val text = call("/v1/default/banks/$bankId/reflect", payload.toString()) ?: return null
        return runCatching {
            (Json.parseToJsonElement(text).jsonObject["text"] as? JsonPrimitive)?.contentOrNull
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }
}
