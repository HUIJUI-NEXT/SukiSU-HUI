package com.hui.agent.core.session

import com.hui.agent.core.audit.AuditSink
import kotlinx.serialization.json.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Append-only JSONL session log. One file per session in workspace/.hui-agent/sessions/.
 * Event envelope: {"ts":..., "turn":..., "step":..., "type":..., "data":{...}}
 */
class SessionLog(
    private val file: File,
    /** 写日志失败时通知独立的审计存储；不能用同一个失败日志上报自身。 */
    private val onWriteFailed: ((String) -> Unit)? = null,
) : AuditSink {

    private val lock = Any()
    private val tsFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US)
    private val lines = ArrayList<String>()

    init {
        file.parentFile?.mkdirs()
    }

    private fun write(type: String, fields: Map<String, Any?>) {
        synchronized(lock) {
            // 用 kotlinx.serialization 生成合法 JSON（换行/引号/制表符/控制字符全部转义），
            // 否则多行文本（带附件、Markdown 回复）会把一条记录拆成多行，重开会话时丢失。
            val obj = buildJsonObject {
                put("ts", tsFormat.format(Date()))
                put("type", type)
                for ((k, v) in fields) {
                    if (k == "ts" || k == "type") continue
                    put(k, encodeValue(v))
                }
            }
            val line = obj.toString()
            val written = runCatching { file.appendText(line + "\n") }.isSuccess
            if (written) {
                lines += line
            } else {
                runCatching { onWriteFailed?.invoke(type) }
            }
        }
    }

    private fun encodeValue(v: Any?): JsonElement = when (v) {
        null -> JsonNull
        is Boolean -> JsonPrimitive(v)
        is Number -> JsonPrimitive(v)
        is Map<*, *> -> buildJsonObject { for ((k, vv) in v) put(k.toString(), encodeValue(vv)) }
        is List<*> -> buildJsonArray { for (vv in v) add(encodeValue(vv)) }
        else -> JsonPrimitive(redact(v.toString()))
    }

    override fun audit(type: String, fields: Map<String, Any?>) = write(type, fields)

    // ---- typed helpers -----------------------------------------------------------------

    fun userMessage(turn: Int, text: String) = write("UserMessage", mapOf("turn" to turn, "text" to redact(text)))
    fun assistantMessage(turn: Int, text: String, model: String, provider: String) =
        write("AssistantMessage", mapOf("turn" to turn, "model" to model, "provider" to provider, "text" to redact(text)))
    fun toolCall(turn: Int, step: Int, callId: String, name: String, sideEffect: String, args: JsonObject) =
        write("ToolCall", mapOf("turn" to turn, "step" to step, "callId" to callId, "name" to name, "sideEffect" to sideEffect, "args" to args.toString().take(4000)))
    fun toolResult(turn: Int, step: Int, callId: String, ok: Boolean, summary: String, durationMs: Long) =
        write("ToolResult", mapOf("turn" to turn, "step" to step, "callId" to callId, "ok" to ok, "summary" to redact(summary).take(2000), "durationMs" to durationMs))
    fun turnEnd(turn: Int, steps: Int, finishReason: String, usage: Map<String, Int>, ms: Long) =
        write("TurnEnd", mapOf("turn" to turn, "steps" to steps, "finishReason" to finishReason, "usage" to usage, "durationMs" to ms))
    fun privacyRedaction(turn: Int, kinds: List<String>, before: Int, after: Int) =
        write("PrivacyRedaction", mapOf("turn" to turn, "kinds" to kinds, "beforeChars" to before, "afterChars" to after))
    fun confirmationRequest(turn: Int, step: Int, tool: String, sideEffect: String, prompt: String, approved: Boolean?) =
        write("ConfirmationRequest", mapOf("turn" to turn, "step" to step, "tool" to tool, "sideEffect" to sideEffect, "prompt" to prompt.take(500), "approved" to approved))
    fun modelRouteDecision(decision: Map<String, Any?>) = write("ModelRouteDecision", decision)
    /** 记录一条用户消息携带的附件元数据（JSON 数组字符串），供旧对话重开时渲染附件。 */
    fun attachments(turn: Int, itemsJson: String) = write("Attachments", mapOf("turn" to turn, "items" to itemsJson))

    fun readAll(): List<String> = synchronized(lock) { lines.toList() }
    fun path(): File = file

    /** Redact obvious secrets before anything is persisted or sent to a model. */
    companion object {
        private val patterns = listOf(
            Regex("""sk-[A-Za-z0-9_\-]{16,}""") to "[REDACTED_KEY]",
            Regex("""sk-ant-[A-Za-z0-9_\-]{16,}""") to "[REDACTED_KEY]",
            Regex("""(?i)(api[_-]?key|token|secret|password|passwd)\s*[:=]\s*["']?[^\s"',;]{6,}""") to "$1=[REDACTED]",
            Regex("""(?i)Bearer\s+[A-Za-z0-9._\-]{16,}""") to "Bearer [REDACTED]",
            Regex("""\b\d{16,19}\b""") to "[REDACTED_CARD]",
            Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""") to "[REDACTED_EMAIL]",
            Regex("""\b1[3-9]\d{9}\b""") to "[REDACTED_PHONE]",
            Regex("""\b(?:[0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}\b""") to "[REDACTED_MAC]",
        )
        fun redact(s: String): String {
            var out = s
            for ((p, r) in patterns) out = p.replace(out, r)
            return out
        }
    }

}
