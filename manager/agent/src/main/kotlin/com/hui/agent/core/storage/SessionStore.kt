package com.hui.agent.core.storage

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One persisted session event. `type` matches the JSONL event names. */
data class StoredEvent(
    val index: Int,
    val type: String,
    val ts: String,
    val fields: Map<String, String>,
)

/**
 * Append-only JSONL session store.
 *  - one file per session under root/<sessionId>/events.jsonl
 *  - pages (50 per page), archive rotation at 10MB, replay(), rollback checkpoint markers
 */
class SessionStore(private val root: File, private val maxBytes: Long = 10L * 1024 * 1024) {
    private val tsFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US)
    private val lock = Any()

    fun sessionDir(sessionId: String): File = File(root, sanitize(sessionId)).apply { mkdirs() }
    fun eventsFile(sessionId: String): File = File(sessionDir(sessionId), "events.jsonl")

    fun append(sessionId: String, type: String, fields: Map<String, Any?> = emptyMap()) {
        synchronized(lock) {
            rotateIfNeeded(sessionId)
            val line = buildString {
                append("{\"ts\":\"").append(tsFormat.format(Date())).append("\",\"type\":\"")
                append(escape(type)).append("\"")
                for ((k, v) in fields) {
                    if (k == "ts" || k == "type") continue
                    append(",\"").append(escape(k)).append("\":")
                    append(if (v == null) "null" else "\"" + escape(v.toString()) + "\"")
                }
                append("}\n")
            }
            eventsFile(sessionId).appendText(line)
        }
    }

    private fun rotateIfNeeded(sessionId: String) {
        val f = eventsFile(sessionId)
        if (f.exists() && f.length() >= maxBytes) {
            val n = 1
            var target = File(sessionDir(sessionId), "events.1.jsonl")
            while (target.exists()) target = File(sessionDir(sessionId), "events.${++targetIdx}.jsonl")
            f.renameTo(target)
        }
    }
    private var targetIdx = 1

    fun readAll(sessionId: String): List<StoredEvent> {
        val out = ArrayList<StoredEvent>()
        val files = archiveFiles(sessionId)
        var idx = 0
        for (f in files) {
            if (!f.exists()) continue
            f.forEachLine { line ->
                if (line.isNotBlank()) {
                    val ev = parseLine(line, idx)
                    if (ev != null) { out += ev; idx++ }
                }
            }
        }
        return out
    }

    private fun archiveFiles(sessionId: String): List<File> {
        val dir = sessionDir(sessionId)
        val archives = dir.listFiles { f -> f.name.matches(Regex("events\\.\\d+\\.jsonl")) }?.sortedBy { it.name } ?: emptyList()
        return archives + eventsFile(sessionId)
    }

    fun page(sessionId: String, offset: Int = 0, limit: Int = 50): List<StoredEvent> {
        val all = readAll(sessionId)
        val from = offset.coerceIn(0, all.size)
        return all.subList(from, (from + limit).coerceAtMost(all.size))
    }

    /** Latest N events, newest last (first screen shows the most recent 50). */
    fun tail(sessionId: String, limit: Int = 50): List<StoredEvent> = readAll(sessionId).takeLast(limit)

    fun sessionIds(): List<String> = root.listFiles { f -> f.isDirectory }?.map { it.name }?.sorted() ?: emptyList()

    fun delete(sessionId: String) { sessionDir(sessionId).deleteRecursively() }

    /** Replay into a printable transcript (for debugging and rollback decisions). */
    fun replay(sessionId: String): List<Map<String, Any?>> = readAll(sessionId).map { e ->
        mapOf("index" to e.index, "type" to e.type, "ts" to e.ts) + e.fields
    }

    /**
     * Checkpoint markers: SessionLog/AgentLoop writes a "Checkpoint" event with the
     * list of touched files. rollbackSteps returns steps recorded after a given step index.
     */
    fun lastCheckpoint(sessionId: String, atOrBeforeStep: Int): StoredEvent? =
        readAll(sessionId).lastOrNull { it.type == "Checkpoint" && (it.fields["step"]?.toIntOrNull() ?: -1) <= atOrBeforeStep }

    fun truncateAfter(sessionId: String, index: Int) {
        synchronized(lock) {
            val kept = readAll(sessionId).filter { it.index <= index }
            val sb = StringBuilder()
            for (e in kept) {
                sb.append("{\"ts\":\"").append(escape(e.ts)).append("\",\"type\":\"").append(escape(e.type)).append('"')
                for ((k, v) in e.fields) sb.append(",\"").append(escape(k)).append("\":\"").append(escape(v)).append('"')
                sb.append("}\n")
            }
            eventsFile(sessionId).writeText(sb.toString())
            // 截断后删除归档分片，否则 readAll(归档 + 现行) 会把旧事件重复读出来
            sessionDir(sessionId).listFiles { f -> f.isFile && f.name.matches(Regex("events\\.\\d+\\.jsonl")) }
                ?.forEach { it.delete() }
        }
    }

    private fun parseLine(line: String, index: Int): StoredEvent? {
        return try {
            val obj = Json.parseToJsonElement(line).jsonObject
            val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: return null
            val ts = obj["ts"]?.jsonPrimitive?.contentOrNull ?: ""
            val fields = LinkedHashMap<String, String>()
            for ((k, v) in obj) {
                if (k == "ts" || k == "type") continue
                fields[k] = if (v is JsonPrimitive) (v.contentOrNull ?: v.toString()) else v.toString()
            }
            StoredEvent(index, type, ts, fields)
        } catch (e: Exception) { null }
    }

    private fun sanitize(id: String) = id.replace(Regex("[^A-Za-z0-9_.-]"), "_").ifEmpty { "session" }
    private fun escape(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "")
}
