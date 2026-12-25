package com.hui.agent.core.storage

import com.hui.agent.core.audit.AuditSink
import com.hui.agent.core.model.protocol.SideEffect
import com.hui.agent.core.session.SessionLog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AuditEntry(
    val seq: Int,
    val ts: String,
    val type: String,
    val tool: String?,
    val sideEffect: String?,
    val ok: Boolean?,
    val durationMs: Long?,
    val traceId: String?,
    val detail: Map<String, String>,
)

data class AuditFilter(
    val type: String? = null,
    val tool: String? = null,
    val sideEffect: SideEffect? = null,
    val ok: Boolean? = null,
    val query: String? = null,
    val sinceEpochMs: Long? = null,
)

/**
 * AuditStore: separate from the session transcript and from debug logs. Append-only JSONL,
 * every value redacted on write and again on export.
 */
class AuditStore(
    private val dir: File,
    private val maxLines: Int = 5_000,
    private val onAudit: ((String, Map<String, Any?>) -> Unit)? = null,
) : AuditSink {
    private val lock = Any()
    private val tsFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US)

    private fun file(): File {
        dir.mkdirs()
        return File(dir, "audit.jsonl")
    }

    private fun seqFile() = File(dir, "audit.seq")

    private fun nextSeq(): Int = synchronized(lock) {
        val f = seqFile()
        val next = (if (f.exists()) f.readText().trim().toIntOrNull() ?: 0 else 0) + 1
        f.writeText(next.toString())
        next
    }

    override fun audit(type: String, fields: Map<String, Any?>) {
        synchronized(lock) {
            val f = file()
            val entry = toEntryObject(type, fields, nextSeq())
            f.appendText(entry.toString() + "\n")
            rotateIfNeeded(f)
        }
        val externalFields = fields.mapValues { (_, value) ->
            SessionLog.redact(value?.toString() ?: "null").take(600)
        }
        runCatching { onAudit?.invoke(type, externalFields) }
    }

    private fun toEntryObject(type: String, fields: Map<String, Any?>, seq: Int): JsonObject = buildJsonObject {
        put("seq", seq)
        put("ts", tsFormat.format(Date()))
        put("type", type)
        fields["tool"]?.let { put("tool", it.toString()) }
        fields["sideEffect"]?.let { put("sideEffect", it.toString()) }
        fields["durationMs"]?.let { v -> put("durationMs", v.toString().toLongOrNull() ?: 0L) }
        fields["ok"]?.let { v -> put("ok", v.toString().toBooleanStrictOrNull() ?: false) }
        fields["traceId"]?.let { put("traceId", it.toString()) }
        put("detail", buildJsonObject {
            for ((k, v) in fields) {
                if (k in RESERVED) continue
                put(k, SessionLog.redact(v?.toString() ?: "null").take(600))
            }
        })
    }

    private fun rotateIfNeeded(f: File) {
        if (!f.exists()) return
        val lines = f.readLines()
        if (lines.size > maxLines) {
            f.writeText(lines.takeLast(maxLines).joinToString("\n") + "\n")
        }
    }

    fun all(): List<AuditEntry> {
        dir.mkdirs()
        val files = dir.listFiles { x -> x.name.matches(Regex("audit\\d*\\.jsonl")) }?.sortedBy { it.name } ?: emptyList()
        val out = ArrayList<AuditEntry>()
        for (f in files) {
            f.forEachLine { line -> if (line.isNotBlank()) parse(line)?.let { out += it } }
        }
        return out.sortedByDescending { it.seq }
    }

    fun filter(f: AuditFilter): List<AuditEntry> = all().filter { e ->
        (f.type == null || e.type == f.type) &&
            (f.tool == null || e.tool == f.tool) &&
            (f.sideEffect == null || e.sideEffect == f.sideEffect.name) &&
            (f.ok == null || e.ok == f.ok) &&
            (f.query.isNullOrBlank() || e.detail.values.any { it.contains(f.query, ignoreCase = true) } ||
                e.type.contains(f.query, ignoreCase = true) || (e.tool?.contains(f.query, ignoreCase = true) ?: false))
    }

    /** Export newest-last JSONL, redacted again. */
    fun exportJsonl(): String = all().reversed().joinToString("\n") { e ->
        buildJsonObject {
            put("seq", e.seq); put("ts", e.ts); put("type", e.type)
            e.tool?.let { put("tool", it) }
            e.sideEffect?.let { put("sideEffect", it) }
            e.ok?.let { put("ok", it) }
            e.durationMs?.let { put("durationMs", it) }
            e.traceId?.let { put("traceId", it) }
            put("detail", buildJsonObject { for ((k, v) in e.detail) put(k, SessionLog.redact(v)) })
        }.toString()
    }

    fun exportTo(file: File) {
        file.parentFile?.mkdirs()
        file.writeText(exportJsonl())
    }

    private fun parse(line: String): AuditEntry? = try {
        val o = Json.parseToJsonElement(line).jsonObject
        AuditEntry(
            seq = o["seq"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
            ts = o["ts"]?.jsonPrimitive?.contentOrNull ?: "",
            type = o["type"]?.jsonPrimitive?.contentOrNull ?: "",
            tool = o["tool"]?.jsonPrimitive?.contentOrNull,
            sideEffect = o["sideEffect"]?.jsonPrimitive?.contentOrNull,
            ok = o["ok"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull(),
            durationMs = o["durationMs"]?.jsonPrimitive?.contentOrNull?.toLongOrNull(),
            traceId = o["traceId"]?.jsonPrimitive?.contentOrNull,
            detail = (o["detail"] as? JsonObject)?.mapValues { (it.value as? JsonPrimitive)?.contentOrNull ?: it.value.toString() } ?: emptyMap(),
        )
    } catch (e: Exception) { null }

    companion object {
        private val RESERVED = setOf("tool", "sideEffect", "durationMs", "ok", "traceId")
    }
}
