package com.hui.agent.core.model.router

import com.hui.agent.core.session.SessionLog
import com.hui.agent.core.storage.AuditEntry

/** Only this projection leaves the audit store. In particular, provider errors can contain request data. */
@ConsistentCopyVisibility
data class RouteRecord internal constructor(
    val timestamp: String,
    val task: TaskType?,
    val provider: String,
    val model: String,
    val status: String,
    val strategy: RoutingStrategy?,
    val attempt: Int?,
    val inputTokens: Long?,
    val outputTokens: Long?,
    val latencyMs: Long?,
    val locked: Boolean?,
    val degraded: Boolean?,
    val downgrades: List<String>,
)

object RouteHistoryCsv {
    const val EVENT = "ModelRouteDecision"
    private val timestamp = Regex("""\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})""")
    private val sensitive = Regex("""(?i)://|\b(?:bearer\s+|sk-|AIza[\w-]{15}|(?:api[_-]?key|authorization|password|secret|token)\s*[:=])""")
    private val knownDowngrades = setOf(
        "no_tool_calling:prompt_json", "no_streaming:non_stream", "no_parallel_tools:serial", "no_vision:image_placeholder",
    )

    fun record(entry: AuditEntry): RouteRecord? {
        if (entry.type != EVENT) return null
        val fields = entry.detail
        fun metric(name: String) = fields[name]?.toLongOrNull()?.takeIf { it >= 0 }
        val status = when (val raw = fields["status"]) {
            // ModelRouter writes individual failures and terminal failures separately. Success has no status.
            null -> if (fields["model"] != null && fields["provider"] != null) "success" else "unknown"
            "success", "failed", "no_candidate", "all_failed", "locked_failed" -> raw
            else -> "unknown"
        }
        return RouteRecord(
            timestamp = entry.ts.takeIf { timestamp.matches(it) }.orEmpty(),
            task = TaskType.entries.firstOrNull { it.name == fields["task"] },
            provider = cleanIdentifier(fields["provider"]), model = cleanIdentifier(fields["model"]),
            status = status, strategy = RoutingStrategy.entries.firstOrNull { it.name == fields["strategy"] },
            attempt = fields["attempt"]?.toIntOrNull()?.takeIf { it > 0 },
            inputTokens = metric("inputTokens"), outputTokens = metric("outputTokens"), latencyMs = metric("latencyMs"),
            locked = fields["locked"]?.toBooleanStrictOrNull(), degraded = fields["degraded"]?.toBooleanStrictOrNull(),
            downgrades = fields["downgrades"].orEmpty().removeSurrounding("[", "]").split(',')
                .map { it.trim() }.filter { it in knownDowngrades }.distinct(),
        )
    }

    private fun cleanIdentifier(value: String?): String {
        if (value == null) return ""
        if (sensitive.containsMatchIn(value)) return "[REDACTED]"
        return SessionLog.redact(value).take(256)
    }

    /** UTF-8 is chosen by the caller. Stream rows in the same order as the visible snapshot. */
    fun write(rows: List<RouteRecord>, out: Appendable) {
        out.append("timestamp,task,provider,model,status,strategy,attempt,inputTokens,outputTokens,latencyMs,locked,degraded,downgrades\r\n")
        for (row in rows) {
            val cells = listOf(
                row.timestamp, row.task?.name, cleanIdentifier(row.provider), cleanIdentifier(row.model),
                row.status, row.strategy?.name, row.attempt, row.inputTokens, row.outputTokens, row.latencyMs,
                row.locked, row.degraded, row.downgrades.joinToString(";"),
            )
            cells.joinTo(out, separator = ",", postfix = "\r\n") { field(it?.toString().orEmpty()) }
        }
    }

    private fun field(value: String): String {
        // Quoting alone does not prevent spreadsheet formulas, even after leading spaces or a BOM.
        val first = value.firstOrNull { !it.isWhitespace() && !it.isISOControl() && it != '\uFEFF' }
        val text = if (first != null && first in "=+-@＝＋－＠") "'$value" else value
        return if (text.any { it in ",\"\r\n\t" }) "\"${text.replace("\"", "\"\"")}\"" else text
    }
}
