package com.hui.agent.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hui.agent.AppContainer
import com.hui.agent.SessionRuntime
import com.hui.agent.core.storage.ProjectMeta
import com.hui.agent.core.workspace.FileNode
import com.hui.agent.core.workspace.SandboxViolation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.FileAlreadyExistsException

/** Scoped to a single editor navigation entry and project. No text goes into the saved-state Bundle. */
internal class EditorWorkspace(
    private val container: AppContainer,
    private val project: ProjectMeta,
) : ViewModel() {
    private lateinit var runtime: SessionRuntime
    private lateinit var files: EditorFiles
    val tabs = EditorTabs()
    var nodes by mutableStateOf<List<FileNode>>(emptyList())
        private set
    var ready by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    var notice by mutableStateOf<String?>(null)
    var previewUrl by mutableStateOf<String?>(null)
    var wrap by mutableStateOf(false)

    init { refresh(openRecent = true) }

    /** Serialize open/create/save so later operations cannot activate or mark the wrong tab. */
    private fun perform(action: String, block: suspend () -> Unit) {
        if (busy) return
        error = null
        busy = true
        viewModelScope.launch {
            try {
                block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                val reason = when (e) {
                    is FileAlreadyExistsException -> "同名文件已存在，请更换名称"
                    is SandboxViolation, is SecurityException -> "工作区不允许访问此路径"
                    is IllegalArgumentException -> e.message ?: "请检查文件内容"
                    else -> "请检查文件是否存在、访问权限和可用空间"
                }
                error = "$action 失败：$reason"
            } finally {
                busy = false
            }
        }
    }

    fun refresh(openRecent: Boolean = false) = perform("读取工作区") {
        nodes = withContext(Dispatchers.IO) {
            if (!::runtime.isInitialized) {
                runtime = container.openSession(project)
                files = EditorFiles(runtime.fileService)
            }
            files.list()
        }
        ready = true
        if (openRecent && tabs.active == null) {
            val recent = project.recentFiles.firstOrNull { p -> nodes.any { it.path == p } }
                ?: nodes.firstOrNull { it.size <= EDITOR_BYTE_LIMIT }?.path
            if (recent != null) load(recent)
        }
    }

    fun open(path: String) {
        if (busy) return
        error = null
        if (!tabs.select(path)) perform("打开 ${path.substringAfterLast('/')}") { load(path) }
    }

    private suspend fun load(path: String) {
        val text = withContext(Dispatchers.IO) { files.read(path) }
        tabs.open(path, text)
        rememberPath(path)
    }

    private suspend fun rememberPath(path: String) = withContext(Dispatchers.IO) {
        // Bookkeeping must never turn a successful open into a failed one.
        runCatching {
            if (container.workspaceManager.active.value?.id == project.id) container.workspaceManager.touchFile(path)
        }
    }

    fun create(name: String) = perform("新建 $name") {
        require(tabs.documents.none { it.path == name }) { "已有同名标签，请先检查该标签的草稿" }
        withContext(Dispatchers.IO) { files.create(name) }
        tabs.open(name, "")
        nodes = listOf(FileNode(name, name, false, 0L)) + nodes.filterNot { it.path == name }
        record("EditorCreate", name, 0, "已新建 $name")
        rememberPath(name)
    }

    fun save(snapshot: EditorSave) = perform("保存 ${snapshot.path.substringAfterLast('/')}") {
        val document = tabs.documents.firstOrNull { it.path == snapshot.path }
        require(document != null && document.snapshot() == snapshot) { "草稿已更新，请重新检查差异" }
        withContext(Dispatchers.IO) { files.save(snapshot) }
        document.markSaved(snapshot)
        val message = if (document.dirty) "已保存审核的版本，仍有新改动" else "已保存 ${snapshot.path}"
        record("EditorSave", snapshot.path, snapshot.text.length, message)
    }

    private suspend fun record(event: String, path: String, chars: Int, message: String) {
        val recorded = withContext(Dispatchers.IO) {
            runCatching { container.auditStore.audit(event, mapOf("path" to path, "chars" to chars)) }.isSuccess
        }
        if (recorded) notice = message else error = "$message，但未能写入审计记录"
    }

    fun preview(document: EditorDocument) = perform("本地预览") {
        require(!document.dirty) { "请先保存再预览" }
        previewUrl = withContext(Dispatchers.IO) {
            files.resolve(document.path)
            val result = runtime.previewService.previewFile(document.path)
            requireNotNull(result.url) { result.error ?: "无法打开此文件" }
        }
    }

    fun capture(bytes: ByteArray?) = perform("保存截图") {
        val saved = withContext(Dispatchers.IO) {
            runtime.previewService.saveScreenshot(bytes, "preview_${System.currentTimeMillis()}.png")
        }
        requireNotNull(saved) { "页面尚未渲染或存储空间不足，请重试" }
        notice = "截图已保存：${saved.substringAfterLast('/')}"
    }
}
