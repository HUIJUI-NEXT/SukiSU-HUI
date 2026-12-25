package com.hui.agent.core.storage

import com.hui.agent.core.model.protocol.ChatMessage
import com.hui.agent.core.model.protocol.ContentBlock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.util.UUID

/** 会话列表条目（由会话 JSONL 日志派生）。 */
data class ChatSessionMeta(
    val id: String,
    val title: String,
    val updatedAtMs: Long,
    val messageCount: Int,
    val turns: Int,
    val hasAttachments: Boolean = false,
)

/** 会话里记录的一条附件元数据（来自 Attachments 事件）。 */
data class StoredAttachment(
    val name: String,
    val mime: String,
    val bytes: Long,
    val path: String,
    val isImage: Boolean,
)

/** 旧对话里的一条消息（已按轮次合并 assistant 文本）。 */
data class HistoryMessage(
    val role: String,          // "user" | "assistant"
    val text: String,
    val turn: Int,
    val attachments: List<StoredAttachment> = emptyList(),
)

data class SessionHistory(
    val messages: List<HistoryMessage>,
    /** 日志里出现过的最大轮号；恢复后下一轮 = maxTurn + 1 */
    val maxTurn: Int,
)

/** A persisted session-to-workspace binding used by checkpoint branches. */
data class SessionWorkspaceBinding(
    val sessionId: String,
    val workspacePath: String,
    val fromSessionId: String? = null,
    val checkpointId: String? = null,
    val baseTurn: Int? = null,
)

/**
 * 会话管理（新开对话 / 旧对话列表 / 读取旧对话历史）。
 * 会话日志就是 SessionLog 写入的 `<sessionsDir>/s_xxxxxxxx.jsonl`（只读解析，不修改）。
 * 只接受主会话文件（s_ + 8 位十六进制），subagent_*.jsonl 等其它日志不列出。
 */
class ChatSessionStore(private val dir: File) {
    private val lock = Any()
    private val sessionName = Regex("^s_[0-9a-f]{8}\\.jsonl$")

    fun newSessionId(): String = "s_" + UUID.randomUUID().toString().replace("-", "").take(8)
    fun file(sessionId: String): File = File(dir, "$sessionId.jsonl")
    fun exists(sessionId: String): Boolean = isValidId(sessionId) && file(sessionId).isFile
    fun isValidId(sessionId: String): Boolean = sessionName.matches("$sessionId.jsonl")

    /** 全部会话（最新在前）。 */
    fun list(): List<ChatSessionMeta> = synchronized(lock) {
        val files: List<File> = dir.listFiles { f -> f.isFile && sessionName.matches(f.name) }?.toList() ?: emptyList()
        files.map { f -> metaOf(f) }.sortedByDescending { it.updatedAtMs }
    }

    fun meta(sessionId: String): ChatSessionMeta? = synchronized(lock) {
        if (!isValidId(sessionId)) return@synchronized null
        val f = file(sessionId)
        if (!f.isFile) null else metaOf(f)
    }

    fun delete(sessionId: String): Boolean = synchronized(lock) {
        if (!isValidId(sessionId)) return@synchronized false
        val f = file(sessionId)
        !f.exists() || f.delete()
    }

    /**
     * Returns the isolated workspace recorded by a branch/session binding event.
     * This is deliberately read from the session log rather than an in-memory map so
     * a branch remains reopenable after process death.
     */
    fun workspaceBinding(sessionId: String): SessionWorkspaceBinding? = synchronized(lock) {
        if (!isValidId(sessionId)) return@synchronized null
        val f = file(sessionId)
        if (!f.isFile) return@synchronized null
        var found: SessionWorkspaceBinding? = null
        runCatching {
            f.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    if (found != null || line.isBlank()) return@forEach
                    val o = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return@forEach
                    val type = (o["type"] as? JsonPrimitive)?.contentOrNull
                    if (type != "BranchCreated" && type != "SessionWorkspace") return@forEach
                    val path = (o["workspaceDir"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: return@forEach
                    found = SessionWorkspaceBinding(
                        sessionId = sessionId,
                        workspacePath = path,
                        fromSessionId = (o["fromSession"] as? JsonPrimitive)?.contentOrNull,
                        checkpointId = (o["fromCheckpoint"] as? JsonPrimitive)?.contentOrNull,
                        baseTurn = (o["baseTurn"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull(),
                    )
                }
            }
        }
        found
    }

    /**
     * Copy the source JSONL prefix to another session file, retaining events whose turn
     * is at or before [maxTurn].  Lines without a numeric turn are retained because they
     * may be audit/branch metadata required to replay a session.  The destination is
     * written atomically and the source is never modified.
     *
     * @return number of copied lines, or -1 when the source/destination could not be
     *         prepared.  A valid empty source returns 0.
     */
    fun copyPrefixTo(sessionId: String, destination: File, maxTurn: Int): Int = synchronized(lock) {
        if (!isValidId(sessionId)) return@synchronized -1
        val source = file(sessionId)
        if (!source.isFile) return@synchronized -1
        val sourceCanon = runCatching { source.canonicalFile }.getOrNull() ?: return@synchronized -1
        val destCanon = runCatching { destination.canonicalFile }.getOrNull() ?: return@synchronized -1
        if (sourceCanon == destCanon) return@synchronized -1
        destination.parentFile?.mkdirs()
        val tmp = File(destination.parentFile, destination.name + ".tmp")
        var copied = 0
        val ok = runCatching {
            tmp.bufferedWriter().use { writer ->
                source.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        if (line.isBlank()) return@forEach
                        val o = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull()
                        val turn = (o?.get("turn") as? JsonPrimitive)?.intOrNull
                        if (turn == null || turn <= maxTurn) {
                            writer.append(line).append('\n')
                            copied++
                        }
                    }
                }
            }
            if (!tmp.renameTo(destination)) {
                if (!(destination.delete() && tmp.renameTo(destination))) error("unable to replace destination")
            }
            true
        }.getOrDefault(false)
        if (!ok) runCatching { tmp.delete() }
        if (ok) copied else -1
    }

    /** 解析会话日志：按轮次合并 assistant 文本；附件元数据挂到同轮用户消息。 */
    fun history(sessionId: String): SessionHistory = synchronized(lock) {
        if (!isValidId(sessionId)) return@synchronized SessionHistory(emptyList(), 0)
        val f = file(sessionId)
        if (!f.isFile) return@synchronized SessionHistory(emptyList(), 0)

        val out = ArrayList<HistoryMessage>()
        val attachmentsByTurn = HashMap<Int, MutableList<StoredAttachment>>()
        var pendingAssistant = StringBuilder()
        var pendingAssistantTurn = -1
        var maxTurn = 0

        fun flush() {
            if (pendingAssistant.isNotBlank()) {
                out += HistoryMessage("assistant", pendingAssistant.toString().trim(), pendingAssistantTurn)
            }
            pendingAssistant = StringBuilder()
            pendingAssistantTurn = -1
        }

        runCatching {
            f.bufferedReader().useLines { lines -> lines.forEach { line ->
                if (line.isNotBlank()) {
                    val o = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull()
                    if (o != null) {
                        val turn = (o["turn"] as? JsonPrimitive)?.intOrNull ?: 0
                        if (turn > maxTurn) maxTurn = turn
                        val type = (o["type"] as? JsonPrimitive)?.contentOrNull
                        when (type) {
                    "UserMessage" -> {
                        val text = (o["text"] as? JsonPrimitive)?.contentOrNull ?: ""
                        flush()
                        // 纯附件消息的文本可能为空：先保留占位，附件解析后再过滤掉真正空的消息
                        out += HistoryMessage("user", text, turn)
                    }
                    "AssistantMessage" -> {
                        val text = (o["text"] as? JsonPrimitive)?.contentOrNull
                        if (!text.isNullOrBlank()) {
                            if (pendingAssistant.isNotEmpty() && pendingAssistantTurn != turn) flush()
                            if (pendingAssistant.isNotEmpty()) pendingAssistant.append("\n\n")
                            pendingAssistantTurn = turn
                            pendingAssistant.append(text)
                        }
                    }
                    "Attachments" -> {
                        val json = (o["items"] as? JsonPrimitive)?.contentOrNull
                        val arr = runCatching { Json.parseToJsonElement(json ?: "[]") as? JsonArray }.getOrNull()
                        arr?.forEach { el ->
                            val a = el as? JsonObject
                            if (a != null) {
                                attachmentsByTurn.getOrPut(turn) { ArrayList() } += StoredAttachment(
                                    name = (a["name"] as? JsonPrimitive)?.contentOrNull ?: "file",
                                    mime = (a["mime"] as? JsonPrimitive)?.contentOrNull ?: "application/octet-stream",
                                    bytes = (a["bytes"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L,
                                    path = (a["path"] as? JsonPrimitive)?.contentOrNull ?: "",
                                    isImage = (a["isImage"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() ?: false,
                                )
                            }
                        }
                    }
                }
                        }
                    }
            } }
        }
        flush()
        // 把附件挂到同轮 user 消息上（同一轮有多条 user 消息时挂最后一条）
        val attached = if (attachmentsByTurn.isEmpty()) out else out.map { m ->
            if (m.role == "user" && attachmentsByTurn.containsKey(m.turn) && out.lastOrNull { it.role == "user" && it.turn == m.turn } === m)
                m.copy(attachments = attachmentsByTurn[m.turn].orEmpty())
            else m
        }
        // 去掉真正的空用户消息（无文本也无附件）
        val cleaned = attached.filterNot { it.role == "user" && it.text.isBlank() && it.attachments.isEmpty() }
        SessionHistory(cleaned, maxTurn)
    }

    /**
     * 读取会话历史并重建为 ChatMessage 列表（只要文本：USER 与 ASSISTANT，连续 ASSISTANT 合并）。
     * 工具调用 / 工具结果不入历史（旧对话恢复后的续聊只需要对话正文）。
     */
    fun transcript(sessionId: String): List<ChatMessage> =
        history(sessionId).messages.mapNotNull { m ->
            when (m.role) {
                "user" -> ChatMessage(ChatMessage.Role.USER, listOf(ContentBlock.Text(m.text)))
                "assistant" -> ChatMessage(ChatMessage.Role.ASSISTANT, listOf(ContentBlock.Text(m.text)))
                else -> null
            }
        }

    /**
     * 把会话日志截断到某个轮次（保留 turn <= maxTurn 的事件行），返回删除的行数。
     * 用于检查点恢复后的对话回滚（消息与文件一致）。
     */
    fun truncateAfterTurn(sessionId: String, maxTurn: Int): Int = synchronized(lock) {
        if (!isValidId(sessionId)) return@synchronized 0
        val f = file(sessionId)
        if (!f.isFile) return@synchronized 0
        var removed = 0
        val tmp = File(f.parentFile, f.name + ".tmp")
        val scanned = runCatching {
            tmp.bufferedWriter().use { writer ->
                f.bufferedReader().useLines { lines -> lines.forEach { line ->
                    if (line.isBlank()) return@forEach
                    val o = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull()
                    val turn = (o?.get("turn") as? JsonPrimitive)?.intOrNull
                    if (turn == null || turn <= maxTurn) writer.append(line).append('\n') else removed++
                } }
            }
        }.isSuccess
        if (!scanned) {
            runCatching { tmp.delete() }
            return@synchronized 0
        }
        if (removed > 0) {
            // 先原子替换（同目录 rename 可覆盖）；只有失败时才删旧再改名
            if (!tmp.renameTo(f)) {
                if (!(f.delete() && tmp.renameTo(f))) {
                    runCatching { tmp.delete() }
                    return@synchronized 0
                }
            }
        } else {
            runCatching { tmp.delete() }
        }
        removed
    }

    private fun metaOf(f: File): ChatSessionMeta {
        val id = f.name.removeSuffix(".jsonl")
        var title = ""
        var messages = 0
        var attachments = 0
        val turns = HashSet<Int>()
        runCatching {
            f.forEachLine { line ->
                if (line.isBlank()) return@forEachLine
                val o = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return@forEachLine
                val turn = (o["turn"] as? JsonPrimitive)?.intOrNull
                if (turn != null) turns += turn
                val type = (o["type"] as? JsonPrimitive)?.contentOrNull
                val text = (o["text"] as? JsonPrimitive)?.contentOrNull
                if (type == "UserMessage" && !text.isNullOrBlank()) {
                    if (title.isEmpty()) title = text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().take(60)
                    messages++
                    if (text.contains("已上传附件")) attachments++
                } else if (type == "AssistantMessage" && !text.isNullOrBlank()) {
                    messages++
                } else if (type == "Attachments") {
                    attachments++
                }
            }
        }
        return ChatSessionMeta(
            id = id,
            title = title.ifBlank { if (attachments > 0) "附件对话" else "（空白会话）" },
            updatedAtMs = if (f.isFile) f.lastModified() else 0L,
            messageCount = messages,
            turns = turns.size,
            hasAttachments = attachments > 0,
        )
    }
}
