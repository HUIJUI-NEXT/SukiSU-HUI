package com.hui.agent.ui.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hui.agent.AppContainer
import com.hui.agent.core.model.protocol.SideEffect
import com.hui.agent.core.storage.AuditEntry
import com.hui.agent.core.storage.AuditFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class AuditUiState(
    val entries: List<AuditEntry> = emptyList(),
    val toolFilter: String? = null,
    val sideEffectFilter: SideEffect? = null,
    val okFilter: Boolean? = null,
    val query: String = "",
    val loading: Boolean = true,
    val error: String? = null,
    val exportText: String? = null,
)

class AuditViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(AuditUiState())
    val state: StateFlow<AuditUiState> = _state.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            val s = _state.value
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    container.auditStore.filter(AuditFilter(
                        tool = s.toolFilter, sideEffect = s.sideEffectFilter, ok = s.okFilter,
                        query = s.query.ifBlank { null },
                    )).take(300)
                }
            }
            result.onSuccess { list -> _state.value = s.copy(entries = list, loading = false, error = null) }
                .onFailure { e -> _state.value = s.copy(loading = false, error = e.message ?: "读取审计日志失败") }
        }
    }

    fun setToolFilter(tool: String?) { _state.value = _state.value.copy(toolFilter = tool, loading = true); refresh() }
    fun setSideEffectFilter(effect: SideEffect?) { _state.value = _state.value.copy(sideEffectFilter = effect, loading = true); refresh() }
    fun setOkFilter(ok: Boolean?) { _state.value = _state.value.copy(okFilter = ok, loading = true); refresh() }
    fun setQuery(q: String) { _state.value = _state.value.copy(query = q, loading = true); refresh() }

    fun export(): String {
        val text = container.auditStore.exportJsonl()
        _state.value = _state.value.copy(exportText = text)
        return text
    }

    fun clearExport() { _state.value = _state.value.copy(exportText = null) }
}
