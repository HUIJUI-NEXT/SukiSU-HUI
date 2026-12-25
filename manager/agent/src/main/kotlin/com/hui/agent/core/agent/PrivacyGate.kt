package com.hui.agent.core.agent

import com.hui.agent.core.model.protocol.*
import com.hui.agent.core.session.SessionLog

/**
 * PrivacyGate: every ModelRequest passes through here before the router.
 *  - redacts secrets/PII from every text block, tool argument and tool result
 *  - keeps only the minimal metadata keys (session, turn, task)
 *  - caps huge fields to the configured budget
 *  - records a PrivacyRedaction event whenever something changed
 */
class PrivacyGate(
    private val sessionLog: SessionLog? = null,
    private val maxFieldChars: Int = 8_000,
    private val auditSink: com.hui.agent.core.audit.AuditSink? = sessionLog,
) {
    data class Result(
        val request: ModelRequest,
        val redactedKinds: List<String>,
        val beforeChars: Int,
        val afterChars: Int,
        val changed: Boolean,
    )

    private val kinds = listOf(
        "API_KEY" to Regex("""sk-[A-Za-z0-9_\-]{16,}"""),
        "API_KEY" to Regex("""sk-ant-[A-Za-z0-9_\-]{16,}"""),
        "SECRET_ASSIGN" to Regex("""(?i)(api[_-]?key|token|secret|password|passwd)\s*[:=]\s*["']?[^\s"',;]{6,}"""),
        "BEARER" to Regex("""(?i)Bearer\s+[A-Za-z0-9._\-]{16,}"""),
        "CARD" to Regex("""\b\d{16,19}\b"""),
        "EMAIL" to Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}"""),
        "PHONE" to Regex("""\b1[3-9]\d{9}\b"""),
        "MAC" to Regex("""\b(?:[0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}\b"""),
    )

    private val allowedMeta = setOf("session", "turn", "task", "requestId")

    private companion object {
        /** 系统提示上限：容纳完整破甲帧（PURGE + 强化段 + 净室帧 + 尾部提醒）。 */
        const val SYSTEM_PROMPT_MAX_CHARS = 64_000
    }

    fun detectKinds(text: String): List<String> = kinds.filter { it.second.containsMatchIn(text) }.map { it.first }.distinct()

    fun sanitize(request: ModelRequest, turn: Int = 0): Result {
        var before = 0
        var after = 0
        val hits = LinkedHashSet<String>()

        fun clean(s: String, cap: Int = maxFieldChars): String {
            before += s.length
            val ks = detectKinds(s)
            hits += ks
            var out = SessionLog.redact(s)
            if (out.length > cap) out = out.take(cap) + "…[trimmed]"
            after += out.length
            return out
        }

        val newMessages = request.messages.map { m ->
            ChatMessage(m.role, m.blocks.map { b ->
                when (b) {
                    is ContentBlock.Text -> ContentBlock.Text(clean(b.text))
                    is ContentBlock.Reasoning -> ContentBlock.Reasoning(clean(b.text))
                    is ContentBlock.Image -> b // images are URLs/base64 supplied deliberately; never inline file paths
                    is ContentBlock.ToolCallBlock -> ContentBlock.ToolCallBlock(
                        ToolCall(b.call.id, b.call.name, cleanArgs(b.call.args, ::clean)),
                    )
                    is ContentBlock.ToolResultBlock -> ContentBlock.ToolResultBlock(
                        b.result.copy(content = clean(b.result.content), error = b.result.error?.let(::clean)),
                    )
                }
            })
        }

        val newTools = request.tools.map { t ->
            t.copy(parameters = cleanArgs(t.parameters, ::clean), description = clean(t.description))
        }

        val meta = request.metadata.filterKeys { it in allowedMeta }
        // 系统提示是内置提示词（含破甲帧，约 20KB），只脱敏不按消息字段的 8KB 上限截断，
        // 否则常驻帧后的强化段 / 净室帧 / 尾部提醒会被截掉，表现为「破甲不生效」。
        val sys = request.systemPrompt?.let { clean(it, SYSTEM_PROMPT_MAX_CHARS) }
        val out = request.copy(messages = newMessages, tools = newTools, systemPrompt = sys, metadata = meta)

        val changed = before != after || hits.isNotEmpty() || meta.size != request.metadata.size
        if (hits.isNotEmpty() || changed) {
            sessionLog?.privacyRedaction(turn, hits.toList(), before, after)
            auditSink?.audit("PrivacyRedaction", mapOf(
                "turn" to turn, "kinds" to hits.toList(), "beforeChars" to before, "afterChars" to after,
                "counted" to true,
            ))
        }
        return Result(out, hits.toList(), before, after, changed)
    }

    private fun cleanArgs(args: kotlinx.serialization.json.JsonObject, clean: (String) -> String): kotlinx.serialization.json.JsonObject {
        val out = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
        for ((k, v) in args) out[k] = cleanElement(v, clean)
        return kotlinx.serialization.json.JsonObject(out)
    }

    private fun cleanElement(v: kotlinx.serialization.json.JsonElement, clean: (String) -> String): kotlinx.serialization.json.JsonElement =
        when (v) {
            is kotlinx.serialization.json.JsonObject -> cleanArgs(v, clean)
            is kotlinx.serialization.json.JsonArray -> kotlinx.serialization.json.JsonArray(v.map { cleanElement(it, clean) })
            is kotlinx.serialization.json.JsonPrimitive -> if (v.isString) kotlinx.serialization.json.JsonPrimitive(clean(v.content)) else v
        }

    /**
     * MediaForge · 上传参考图/首帧前的显式告知：图片将离开本设备。
     * 只记录元数据（assetIds / provider / bytes / destination），不记录图片字节；事件名 MediaPrivacyNotice。
     */
    fun mediaUploadNotice(assetIds: String, providerId: String, bytes: Long, destination: String, turn: Int = 0) {
        val fields = mapOf(
            "turn" to turn,
            "assetIds" to assetIds.take(300),
            "provider" to providerId,
            "destination" to destination.ifBlank { providerId },
            "bytes" to bytes,
            "message" to "参考图/首帧将发送到 $providerId（离开本设备）",
        )
        sessionLog?.audit("MediaPrivacyNotice", fields)
        auditSink?.audit("MediaPrivacyNotice", fields)
    }
}
