package com.hui.agent.ui.viewmodel

import androidx.lifecycle.ViewModel
import com.hui.agent.AppContainer
import com.hui.agent.core.orchestration.CommanderDirective
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class OrchestrationUiState(
    val enabled: Boolean = false,
    val subagentEnabled: Boolean = true,
    val commanderModel: String? = null,
    val workerModel: String? = null,
    val maxSubtasks: Int = CommanderDirective.DEFAULT_MAX_SUBTASKS,
    val targets: List<String> = emptyList(),
    val message: String? = null,
)

/** 指挥官编排 + 子智能体：同一个设置页的状态机。 */
class OrchestrationViewModel(private val container: AppContainer) : ViewModel() {
    private val cfg = container.orchestrationConfig

    private val _state = MutableStateFlow(OrchestrationUiState())
    val state: StateFlow<OrchestrationUiState> = _state.asStateFlow()

    init { refresh() }

    fun refresh() {
        val labels = (container.modelConfigStore.toRoutingConfig().targets.map { "${it.providerId}/${it.model}" } +
            container.xiaoliKnownModels().map { "xiaoli/$it" })
            .distinct()
        _state.update {
            it.copy(
                enabled = cfg.enabled(),
                subagentEnabled = cfg.subagentEnabled(),
                commanderModel = cfg.commanderModel(),
                workerModel = cfg.workerModel(),
                maxSubtasks = cfg.maxSubtasks(),
                targets = labels,
            )
        }
    }

    fun setEnabled(value: Boolean) {
        cfg.setEnabled(value)
        _state.update { it.copy(enabled = value, message = if (value) "指挥官编排已开启" else "指挥官编排已关闭") }
        audit("enabled", value.toString())
    }

    fun setSubagentEnabled(value: Boolean) {
        cfg.setSubagentEnabled(value)
        _state.update { it.copy(subagentEnabled = value, message = if (value) "子智能体已开启" else "子智能体已关闭") }
        audit("subagent", value.toString())
    }

    fun setCommanderModel(value: String?) {
        cfg.setCommanderModel(value)
        _state.update { it.copy(commanderModel = value?.takeIf { v -> v.isNotBlank() }, message = "指挥官模型已保存") }
        audit("commander_model", value ?: "follow_primary")
    }

    fun setWorkerModel(value: String?) {
        cfg.setWorkerModel(value)
        _state.update { it.copy(workerModel = value?.takeIf { v -> v.isNotBlank() }, message = "子智能体模型已保存") }
        audit("worker_model", value ?: "follow_primary")
    }

    fun setMaxSubtasks(value: Int) {
        cfg.setMaxSubtasks(value)
        _state.update { it.copy(maxSubtasks = cfg.maxSubtasks()) }
        audit("max_subtasks", value.toString())
    }

    fun clearMessage() { _state.update { it.copy(message = null) } }

    private fun audit(key: String, value: String) {
        container.auditStore.audit("OrchestrationConfigChanged", mapOf("key" to key, "value" to value))
    }
}
