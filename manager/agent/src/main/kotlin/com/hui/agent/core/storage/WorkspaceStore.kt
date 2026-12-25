package com.hui.agent.core.storage

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Project metadata, recent files, branch and file index (all JSON on disk, no DB dependency). */
data class ProjectMeta(
    val id: String,
    val name: String,
    val rootPath: String,
    val mirrorPath: String? = null,
    val safUri: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val lastOpenedAt: Long = System.currentTimeMillis(),
    val recentFiles: List<String> = emptyList(),
    val branch: String = "main",
    val modelOverride: String? = null,
    val offlineOnly: Boolean? = null,
    val allowRoot: Boolean? = null,
    val pinned: Boolean = false,
)

class WorkspaceStore(private val file: File) {
    private val lock = Any()

    fun load(): List<ProjectMeta> = synchronized(lock) {
        if (!file.exists()) return emptyList()
        return try {
            val arr = Json.parseToJsonElement(file.readText()).jsonArray
            val entries = arr.map { metaFrom(it.jsonObject) }
            require(entries.distinctBy { it.id }.size == entries.size) { "Duplicate project id" }
            require(entries.all { it.id.isNotBlank() }) { "Blank project id" }
            entries
        } catch (e: Exception) {
            // Never silently replace a damaged index with an empty workspace on the next update.
            throw IOException("项目索引读取失败，原文件已保留", e)
        }
    }

    fun save(projects: List<ProjectMeta>) = synchronized(lock) {
        val duplicate = projects.groupingBy { it.id }.eachCount().entries.firstOrNull { it.value > 1 }
        require(duplicate == null) { "Duplicate project id" }
        file.parentFile?.mkdirs()
        val arr = buildJsonArray {
            for (p in projects) add(buildJsonObject {
                put("id", p.id); put("name", p.name); put("rootPath", p.rootPath)
                p.mirrorPath?.let { put("mirrorPath", it) }; p.safUri?.let { put("safUri", it) }
                put("createdAt", p.createdAt); put("lastOpenedAt", p.lastOpenedAt)
                put("branch", p.branch); p.modelOverride?.let { put("modelOverride", it) }
                put("pinned", p.pinned)
                p.offlineOnly?.let { put("offlineOnly", it) }; p.allowRoot?.let { put("allowRoot", it) }
                put("recentFiles", buildJsonArray { p.recentFiles.forEach { add(JsonPrimitive(it)) } })
            })
        }
        val temp = File.createTempFile("workspace-", ".tmp", file.absoluteFile.parentFile)
        try {
            temp.outputStream().use { output ->
                output.write(arr.toString().toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            try {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temp.delete()
        }
        Unit
    }

    fun upsert(project: ProjectMeta) = synchronized(lock) {
        val all = load().filter { it.id != project.id } + project
        save(all)
    }

    fun remove(id: String) = synchronized(lock) { save(load().filter { it.id != id }) }

    fun touchFile(projectId: String, relPath: String, limit: Int = 20) = synchronized(lock) {
        val all = load().map { p ->
            if (p.id != projectId) p else p.copy(
                lastOpenedAt = System.currentTimeMillis(),
                recentFiles = (listOf(relPath) + p.recentFiles.filter { it != relPath }).take(limit),
            )
        }
        save(all)
    }

    fun updateBranch(projectId: String, branch: String) = synchronized(lock) {
        save(load().map { if (it.id == projectId) it.copy(branch = branch) else it })
    }

    /**
     * Atomic read-modify-write: [transform] runs under the same lock as the write, so concurrent
     * pin/rename/touch updates never resurrect a stale copy of the entry they did not touch.
     */
    fun modify(id: String, transform: (ProjectMeta) -> ProjectMeta): ProjectMeta? = synchronized(lock) {
        val all = load()
        val cur = all.firstOrNull { it.id == id } ?: return null
        val next = transform(cur)
        save(all.map { if (it.id == id) next else it })
        next
    }

    private fun metaFrom(o: JsonObject) = ProjectMeta(
        id = o["id"]?.jsonPrimitive?.contentOrNull ?: error("project missing id"),
        name = o["name"]?.jsonPrimitive?.contentOrNull ?: "project",
        rootPath = o["rootPath"]?.jsonPrimitive?.contentOrNull ?: error("project missing rootPath"),
        mirrorPath = o["mirrorPath"]?.jsonPrimitive?.contentOrNull,
        safUri = o["safUri"]?.jsonPrimitive?.contentOrNull,
        createdAt = (o["createdAt"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L,
        lastOpenedAt = (o["lastOpenedAt"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L,
        recentFiles = (o["recentFiles"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList(),
        branch = o["branch"]?.jsonPrimitive?.contentOrNull ?: "main",
        modelOverride = o["modelOverride"]?.jsonPrimitive?.contentOrNull,
        offlineOnly = (o["offlineOnly"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull(),
        allowRoot = (o["allowRoot"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull(),
        pinned = (o["pinned"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() ?: false,
    )
}
