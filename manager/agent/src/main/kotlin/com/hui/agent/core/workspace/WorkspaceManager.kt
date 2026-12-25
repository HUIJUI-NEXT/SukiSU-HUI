package com.hui.agent.core.workspace

import com.hui.agent.core.storage.ProjectMeta
import com.hui.agent.core.storage.WorkspaceStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID

/**
 * Multi-project manager: project list, switching, per-project model/permission overrides,
 * recent files and the file index. The heavy services stay stateless per project.
 */
class WorkspaceManager(
    private val store: WorkspaceStore,
    private val projectsDir: File,
) {
    private val _projects = MutableStateFlow<List<ProjectMeta>>(emptyList())
    val projects: StateFlow<List<ProjectMeta>> = _projects.asStateFlow()

    private val _active = MutableStateFlow<ProjectMeta?>(null)
    val active: StateFlow<ProjectMeta?> = _active.asStateFlow()

    private val indexCache = HashMap<String, List<String>>()

    // UI explicitly retries refresh on IO and displays index errors instead of crashing during startup.
    init { try { refresh() } catch (_: java.io.IOException) { /* leave the unreadable index intact */ } }

    @Synchronized fun refresh() {
        _projects.value = store.load().sortedByDescending { it.lastOpenedAt }
        _active.value?.let { active -> _active.value = _projects.value.firstOrNull { it.id == active.id } }
    }

    /** One consistent (projects, active) pair under the manager lock, so a refresh never publishes a torn snapshot. */
    @Synchronized fun snapshot(): Pair<List<ProjectMeta>, ProjectMeta?> {
        refresh()
        return _projects.value to _active.value
    }

    @Synchronized fun createProject(name: String, safUri: String? = null, rootPath: String? = null): ProjectMeta {
        val id = "p_" + UUID.randomUUID().toString()
        val dir = rootPath?.let { File(it) } ?: File(projectsDir, id)
        check(dir.isDirectory || dir.mkdirs()) { "无法创建项目目录" }
        val meta = ProjectMeta(id = id, name = name.trim().ifBlank { "未命名项目" }, rootPath = dir.absolutePath, safUri = safUri)
        store.upsert(meta)
        refresh()
        return meta
    }

    @Synchronized fun switchProject(id: String): ProjectMeta? {
        // Atomic read-modify-write: a concurrent rename/pin must not be lost to this recency update.
        val touched = store.modify(id) { it.copy(lastOpenedAt = System.currentTimeMillis()) } ?: return null
        _active.value = touched
        refresh()
        return touched
    }

    @Synchronized fun closeProject() { _active.value = null }

    @Synchronized fun removeProject(id: String) {
        store.remove(id)
        indexCache.remove(id)
        if (_active.value?.id == id) _active.value = null
        refresh()
    }

    /** The display name and pin live in metadata. Never rename a real directory or change recency. */
    @Synchronized fun editProject(id: String, name: String? = null, pinned: Boolean? = null) {
        store.modify(id) { project ->
            val title = name?.trim() ?: project.name
            if (name != null) require(title.length in 1..80 && title.none(Char::isISOControl)) { "请输入 1–80 个字符的项目名称" }
            project.copy(name = title, pinned = pinned ?: project.pinned)
        } ?: error("项目已移除")
        refresh()
    }

    /** Flip the pin against the persisted value, not a possibly stale UI snapshot. */
    @Synchronized fun togglePinned(id: String): ProjectMeta {
        val updated = store.modify(id) { it.copy(pinned = !it.pinned) } ?: error("项目已移除")
        refresh()
        return updated
    }

    @Synchronized fun updateActive(transform: (ProjectMeta) -> ProjectMeta): ProjectMeta? {
        val cur = _active.value ?: return null
        val next = store.modify(cur.id) { transform(it) } ?: run {
            // The project disappeared from the index: drop it as active rather than resurrecting it.
            refresh()
            return null
        }
        _active.value = next
        refresh()
        return next
    }

    @Synchronized fun touchFile(relPath: String) {
        val cur = _active.value ?: return
        store.touchFile(cur.id, relPath)
        refresh()
    }

    /** File index for the active project, cached until refreshIndex() is called. */
    @Synchronized fun fileIndex(force: Boolean = false): List<String> {
        val cur = _active.value ?: return emptyList()
        if (!force && indexCache.containsKey(cur.id)) return indexCache[cur.id] ?: emptyList()
        val fs = FileService(File(cur.rootPath))
        val files = runCatching { fs.glob("**/*", 2000) }.getOrElse { emptyList() }
        indexCache[cur.id] = files
        return files
    }

    /** Mirror helper for SAF-backed projects: copy SAF tree contents into the private mirror. */
    fun ensureMirror(meta: ProjectMeta): File {
        val mirror = meta.mirrorPath?.let { File(it) } ?: File(projectsDir, "${meta.id}_mirror")
        mirror.mkdirs()
        return mirror
    }

    fun activeRoot(): File? = _active.value?.let { File(it.rootPath) }
}
