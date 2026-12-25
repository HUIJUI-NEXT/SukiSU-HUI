package com.hui.agent.ui.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hui.agent.AppContainer
import com.hui.agent.core.memory.HindsightEngine
import com.hui.agent.core.memory.MemoryItem
import com.hui.agent.core.memory.MemoryStats
import com.hui.agent.core.memory.MemoryType
import com.hui.agent.core.memory.RecallHit
import com.hui.agent.core.storage.ProjectMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class HindsightUiState(
    val loading: Boolean = true,
    val projectName: String = "",
    val stats: MemoryStats? = null,
    val items: List<MemoryItem> = emptyList(),
    val hits: List<RecallHit> = emptyList(),
    val query: String = "",
    val message: String? = null,
    val error: String? = null,
)

/**
 * Hindsight 记忆页：浏览记忆库、retain 一条记忆、recall 搜索。
 * 记忆库落在 <project>/.hui-agent/hindsight（与 AgentLoop 的 memoryHook 同一个目录）。
 */
class HindsightViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(HindsightUiState())
    val state: StateFlow<HindsightUiState> = _state.asStateFlow()

    private var engine: HindsightEngine? = null
    private var projectId: String? = null
    private var currentProject: ProjectMeta? = null

    fun attach(project: ProjectMeta?) {
        if (project == null) {
            projectId = null
            engine = null
            _state.value = HindsightUiState(loading = false, error = "尚未选择项目")
            return
        }
        currentProject = project
        if (projectId == project.id && engine != null) { refresh(); return }
        projectId = project.id
        engine = container.hindsightFor(project)
        _state.value = HindsightUiState(loading = true, projectName = project.name)
        refresh()
    }

    fun refresh() {
        val e = engine ?: return
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                runCatching { Triple(e.stats(), e.items().sortedByDescending { it.timestampMs }, e.bank()) }
            }
            snapshot.onSuccess { (stats, items, _) ->
                _state.update { it.copy(loading = false, stats = stats, items = items, error = null) }
            }.onFailure { err ->
                _state.update { it.copy(loading = false, error = err.message ?: "读取 Hindsight 记忆库失败") }
            }
        }
    }

    fun setQuery(q: String) { _state.update { it.copy(query = q) } }

    fun recall() {
        val e = engine ?: return
        val q = _state.value.query.trim()
        if (q.isEmpty()) { _state.update { it.copy(hits = emptyList(), message = "请输入要召回的查询") }; return }
        viewModelScope.launch {
            val hits = withContext(Dispatchers.IO) { runCatching { e.recall(q, 12) }.getOrDefault(emptyList()) }
            _state.update { it.copy(hits = hits, message = if (hits.isEmpty()) "没有匹配的记忆" else "召回 ${hits.size} 条") }
        }
    }

    fun clearRecall() = _state.update { it.copy(hits = emptyList(), query = "", message = null) }

    fun remember(content: String, type: MemoryType, onSuccess: () -> Unit = {}) {
        val e = engine ?: return
        val text = content.trim()
        if (text.isEmpty()) { _state.update { it.copy(message = "记忆内容不能为空") }; return }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { e.remember(text, type = type, tags = listOf("manual")) }.isSuccess }
            if (ok) {
                _state.update { it.copy(message = "已写入 Hindsight 记忆") }
                onSuccess()
                refresh()
            } else {
                _state.update { it.copy(message = "写入失败，请重试") }
            }
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    fun remoteUrl(): String = container.hindsightBaseUrl() ?: ""

    /** 设置可选 Hindsight 服务地址（留空 = 纯本地 JSONL 模式）。 */
    fun setRemoteUrl(url: String) {
        container.setHindsightBaseUrl(url)
        val p = currentProject
        if (p != null) {
            projectId = null
            engine = null
            attach(p)
        }
        _state.update { it.copy(message = if (url.isBlank()) "已切换为纯本地 Hindsight 模式" else "已设置 Hindsight 服务地址：$url") }
    }
}
