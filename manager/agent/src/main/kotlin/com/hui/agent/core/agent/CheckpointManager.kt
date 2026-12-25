package com.hui.agent.core.agent

import com.hui.agent.core.model.protocol.ChatMessage
import com.hui.agent.core.storage.SessionStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/**
 * F1 · 会话时间旅行（Checkpoint + Branch）。
 *
 * 检查点记录：
 *  - 会话 Turn 边界（turn、消息数、被截断前的 SessionStore 事件数、是否有待确认提案）
 *  - 工作区快照（被追踪文件的字节内容复制到 checkpoints/<id>/files，同时记录内容哈希）
 *  - git HEAD（可选，注入）
 *  - 工具副作用摘要（sideEffect 列表）
 *
 * branchFrom 会为分支会话复制一份独立的工作区（branches/<newSessionId>/workspace），
 * 把源会话中 Turn <= checkpoint.turn 的事件复制进新会话并追加 BranchCreated 事件；
 * 原会话、原工作区完全不变，因此 A/B 两路可以并行推进互不污染。
 */
data class Checkpoint(
    val id: String,
    val sessionId: String,
    val turn: Int,
    val label: String,
    val createdAt: Long,
    val messageCount: Int,
    val workspaceHash: String,
    val gitHead: String?,
    val toolSummary: List<String>,
    val pendingProposal: Boolean,
    val workspaceDir: String,
    val files: List<String>,
    val eventCount: Int,
)

data class RestoreResult(
    val checkpoint: Checkpoint,
    val restoredFiles: List<String>,
    val removedFiles: List<String>,
    val truncatedEvents: Int,
)

data class BranchHandle(
    val sessionId: String,
    val fromSessionId: String,
    val fromCheckpointId: String,
    val baseTurn: Int,
    val workspaceDir: File,
)

class CheckpointManager(private val store: SessionStore, private val root: File) {

    private val skipDirs = setOf(".git", ".hui-agent", "node_modules", "build", ".gradle", ".idea", "__pycache__", "staging")

    private fun isSymlink(f: File): Boolean = try { java.nio.file.Files.isSymbolicLink(f.toPath()) } catch (e: Exception) { false }

    /** 校验快照里记录的相对路径：必须留在 base 目录内（拒绝绝对路径 / .. / 符号链接）。 */
    private fun safeChild(base: File, rel: String): File? {
        if (rel.isBlank() || rel.startsWith("/") || rel.contains("\u0000")) return null
        val parts = rel.split('/', '\\')
        if (parts.any { it == ".." || it.isEmpty() }) return null
        val f = File(base, rel)
        return try {
            val baseCanon = base.canonicalFile
            val canon = f.canonicalFile
            if (canon != baseCanon && canon.path.startsWith(baseCanon.path + File.separator)) canon else null
        } catch (e: Exception) { null }
    }

    /** 恢复前预检：所有快照源文件必须存在且不是符号链接；否则拒绝恢复（避免删了文件才发现快照缺失）。 */
    private fun preflight(cp: Checkpoint, ws: File, filesDir: File) {
        require(cp.workspaceDir.isNotBlank()) { "checkpoint has no workspace" }
        require(ws.isDirectory) { "workspace missing: ${ws.path}" }
        require(ws.canonicalFile.path == File(cp.workspaceDir).canonicalFile.path) { "checkpoint workspace mismatch" }
        val missing = ArrayList<String>()
        for (rel in cp.files) {
            val src = safeChild(filesDir, rel) ?: error("unsafe snapshot path: ${rel.take(120)}")
            if (!src.isFile || isSymlink(src)) missing += rel
        }
        if (missing.isNotEmpty()) error("snapshot incomplete: ${missing.size} files missing (e.g. ${missing.first().take(80)})")
    }
    private val MEDIA_BINARY_EXTS = setOf("png", "jpg", "jpeg", "webp", "gif", "mp4", "webm", "mov", "mkv")

    fun createCheckpoint(
        sessionId: String,
        workspaceDir: File,
        turn: Int,
        label: String = "Turn $turn",
        messages: List<ChatMessage> = emptyList(),
        toolSummary: List<String> = emptyList(),
        pendingProposal: Boolean = false,
        gitHead: String? = null,
    ): Checkpoint {
        val id = "cp_" + UUID.randomUUID().toString().take(8)
        val dir = File(root, id)
        val filesDir = File(dir, "files").apply { mkdirs() }
        val files = trackedFiles(workspaceDir)
        for (rel in files) {
            val src = File(workspaceDir, rel)
            val dst = File(filesDir, rel)
            dst.parentFile?.mkdirs()
            dst.writeBytes(src.readBytes())
        }
        val hash = hashFiles(workspaceDir)
        val events = store.readAll(sessionId)
        val cp = Checkpoint(
            id = id, sessionId = sessionId, turn = turn, label = label,
            createdAt = System.currentTimeMillis(), messageCount = messages.size,
            workspaceHash = hash, gitHead = gitHead, toolSummary = toolSummary,
            pendingProposal = pendingProposal, workspaceDir = workspaceDir.absolutePath,
            files = files, eventCount = events.size,
        )
        metaFile(id).writeText(encodeMeta(cp))
        store.append(sessionId, "Checkpoint", mapOf(
            "checkpointId" to id, "turn" to turn, "label" to label,
            "workspaceHash" to hash, "messageCount" to messages.size,
            "pendingProposal" to pendingProposal, "fileCount" to files.size,
        ))
        return cp
    }

    fun listCheckpoints(sessionId: String? = null): List<Checkpoint> {
        val dirs = root.listFiles { f -> f.isDirectory && f.name.startsWith("cp_") } ?: return emptyList()
        return dirs.mapNotNull { d -> runCatching { parseMeta(File(d, "meta.json").readText()) }.getOrNull() }
            .filter { sessionId == null || it.sessionId == sessionId }
            .sortedBy { it.createdAt }
    }

    fun checkpoint(id: String): Checkpoint? = runCatching { parseMeta(metaFile(id).readText()) }.getOrNull()

    /** 把工作区恢复到检查点时刻：还原快照文件、删除检查点之后新增的追踪文件、截断会话日志。 */
    fun restoreTo(checkpointId: String): RestoreResult {
        val cp = checkpoint(checkpointId) ?: error("checkpoint not found: $checkpointId")
        val ws = File(cp.workspaceDir)
        val filesDir = File(root, "${cp.id}/files")
        preflight(cp, ws, filesDir)
        val snapshotSet = cp.files.toSet()
        val restored = ArrayList<String>()
        val removed = ArrayList<String>()

        // remove files added after the checkpoint (tracked files only; ignored dirs untouched)
        for (rel in trackedFiles(ws)) {
            if (rel !in snapshotSet) {
                val f = File(ws, rel)
                if (f.isFile && f.delete()) removed += rel
            }
        }
        // restore snapshot bytes
        for (rel in cp.files) {
            val src = safeChild(filesDir, rel) ?: continue
            if (!src.isFile) continue
            val dst = safeChild(ws, rel) ?: continue
            dst.parentFile?.mkdirs()
            val srcBytes = src.readBytes()
            if (!dst.isFile || !dst.readBytes().contentEquals(srcBytes)) {
                dst.writeBytes(srcBytes)
                restored += rel
            }
        }
        pruneEmptyDirs(ws)
        val eventsBefore = store.readAll(cp.sessionId).size
        var truncated = 0
        if (eventsBefore > cp.eventCount) {
            val keep = cp.eventCount - 1
            if (keep >= 0) store.truncateAfter(cp.sessionId, keep) else store.truncateAfter(cp.sessionId, -1)
            truncated = eventsBefore - store.readAll(cp.sessionId).size
        }
        return RestoreResult(cp, restored, removed, truncated)
    }

    /** 从检查点创建新会话：复制事件前缀 + 复制独立工作区；原会话与原工作区不变。 */
    fun branchFrom(checkpointId: String, newSessionId: String = "s_" + UUID.randomUUID().toString().replace("-", "").take(8)): BranchHandle {
        val cp = checkpoint(checkpointId) ?: error("checkpoint not found: $checkpointId")
        require(Regex("^(?:s_[0-9a-f]{8}|br_[a-z0-9_]{1,24})$").matches(newSessionId)) { "invalid branch session id" }
        require(newSessionId != cp.sessionId) { "branch session must differ from source" }
        val branchWs = File(root, "branches/$newSessionId/workspace").apply { mkdirs() }
        val filesDir = File(root, "${cp.id}/files")
        preflight(cp, File(cp.workspaceDir), filesDir)
        for (rel in cp.files) {
            val src = safeChild(filesDir, rel) ?: continue
            if (!src.isFile) continue
            val dst = safeChild(branchWs, rel) ?: continue
            dst.parentFile?.mkdirs()
            dst.writeBytes(src.readBytes())
        }
        // copy events with turn <= cp.turn into the new session (source session untouched)
        val prefix = store.readAll(cp.sessionId).filter { ev ->
            val t = ev.fields["turn"]?.toIntOrNull()
            t != null && t <= cp.turn
        }
        for (ev in prefix) store.append(newSessionId, ev.type, ev.fields)
        store.append(newSessionId, "BranchCreated", mapOf(
            "fromSession" to cp.sessionId, "fromCheckpoint" to cp.id, "baseTurn" to cp.turn,
            "workspaceDir" to branchWs.absolutePath,
        ))
        // MediaForge：分支不复制 media/ 二进制文件，写入共享引用文件指向原工作区（App 级 MediaStore 保存绝对路径）
        val srcMedia = File(cp.workspaceDir, "media")
        if (srcMedia.isDirectory) {
            val branchMedia = File(branchWs, "media").apply { mkdirs() }
            runCatching {
                File(branchMedia, "shared-from.json").writeText(
                    buildJsonObject {
                        put("workspace", cp.workspaceDir)
                        put("note", "media files are shared by reference from the source workspace")
                    }.toString()
                )
            }
            // 元数据索引随快照复制（media/index.json 在 cp.files 内，已被上面文件循环复制）
        }
        return BranchHandle(newSessionId, cp.sessionId, cp.id, cp.turn, branchWs)
    }

    /** 相对检查点快照，workspaceDir 中发生变化的文件（新增/修改/删除）。 */
    fun changedSinceCheckpoint(checkpointId: String, workspaceDir: File): List<String> {
        val cp = checkpoint(checkpointId) ?: return emptyList()
        val snapshot = cp.files.associateWith { rel ->
            val f = File(root, "${cp.id}/files/$rel")
            if (f.isFile) sha256(f.readBytes()) else null
        }
        val current = trackedFiles(workspaceDir).associateWith { rel -> sha256(File(workspaceDir, rel).readBytes()) }
        val out = LinkedHashSet<String>()
        for ((rel, h) in current) if (snapshot[rel] != h) out += rel
        for (rel in snapshot.keys) if (!current.containsKey(rel)) out += rel
        return out.toList().sorted()
    }

    fun deleteCheckpoint(id: String): Boolean = File(root, id).deleteRecursively()

    // ---- internals ----------------------------------------------------------------------

    /**
     * 参与快照的文件：普通文本/配置/索引。
     * MediaForge：`media/` 下的二进制媒体（图片/视频）不入快照，只保留 `media/index.json` 等元数据索引，
     * 避免检查点膨胀；媒体资产按引用共享（见 branchFrom 写出的 media/shared-from.json）。
     */
    private fun trackedFiles(ws: File): List<String> {
        if (!ws.isDirectory) return emptyList()
        val out = ArrayList<String>()
        ws.walkTopDown().onEnter { it.name !in skipDirs && !it.name.startsWith(".hui-agent") && it.name != ".tmp" }
            .filter { it.isFile && it.length() <= 512_000 && !it.name.endsWith(".png") && !it.name.endsWith(".jpg") }
            .filter { f -> !isBinaryMedia(ws, f) }
            .forEach { out += it.relativeTo(ws).path.replace(File.separatorChar, '/') }
        return out.sorted()
    }

    /** media/ 目录下的图片/视频原文件：不复制、不哈希（只按引用共享）。 */
    private fun isBinaryMedia(ws: File, f: File): Boolean {
        val rel = runCatching { f.relativeTo(ws).path.replace(File.separatorChar, '/') }.getOrNull() ?: return false
        if (!rel.startsWith("media/")) return false
        val ext = f.extension.lowercase()
        return ext in MEDIA_BINARY_EXTS
    }

    private fun pruneEmptyDirs(ws: File) {
        ws.walkBottomUp().onEnter { false }.filter { it.isDirectory && it != ws && it.name !in skipDirs }
            .forEach { d -> if (d.list()?.isEmpty() == true) d.delete() }
    }

    private fun hashFiles(ws: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        for (rel in trackedFiles(ws)) {
            md.update(rel.toByteArray())
            md.update(File(ws, rel).readBytes())
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun metaFile(id: String) = File(root, "$id/meta.json")

    private fun encodeMeta(cp: Checkpoint): String = buildJsonObject {
        put("id", cp.id); put("sessionId", cp.sessionId); put("turn", cp.turn); put("label", cp.label)
        put("createdAt", cp.createdAt); put("messageCount", cp.messageCount)
        put("workspaceHash", cp.workspaceHash); cp.gitHead?.let { put("gitHead", it) }
        put("toolSummary", buildJsonArray { cp.toolSummary.forEach { add(JsonPrimitive(it)) } })
        put("pendingProposal", cp.pendingProposal); put("workspaceDir", cp.workspaceDir)
        put("files", buildJsonArray { cp.files.forEach { add(JsonPrimitive(it)) } })
        put("eventCount", cp.eventCount)
    }.toString()

    private fun parseMeta(text: String): Checkpoint {
        val o: JsonObject = Json.parseToJsonElement(text).jsonObject
        val id = o["id"]?.jsonPrimitive?.contentOrNull ?: error("checkpoint meta: missing id")
        val sid = o["sessionId"]?.jsonPrimitive?.contentOrNull ?: error("checkpoint meta: missing sessionId")
        val turnNo = o["turn"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: error("checkpoint meta: bad turn")
        return Checkpoint(
            id = id,
            sessionId = sid,
            turn = turnNo,
            label = o["label"]?.jsonPrimitive?.contentOrNull ?: "",
            createdAt = o["createdAt"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
            messageCount = o["messageCount"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
            workspaceHash = o["workspaceHash"]?.jsonPrimitive?.contentOrNull ?: "",
            gitHead = o["gitHead"]?.jsonPrimitive?.contentOrNull,
            toolSummary = o["toolSummary"]?.jsonArray?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList(),
            pendingProposal = o["pendingProposal"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false,
            workspaceDir = o["workspaceDir"]?.jsonPrimitive?.contentOrNull ?: "",
            files = o["files"]?.jsonArray?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList(),
            eventCount = o["eventCount"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
        )
    }
}
