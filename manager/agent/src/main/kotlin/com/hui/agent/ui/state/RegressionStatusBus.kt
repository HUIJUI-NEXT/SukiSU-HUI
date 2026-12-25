package com.hui.agent.ui.state

import com.hui.agent.core.workspace.RegressionOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * F5 / A8 · 回归状态总线：AgentLoop 产生的 RegressionOutcome 由 AgentViewModel 发布，
 * DiffReviewScreen / TerminalScreen 顶部徽章订阅。与 UI 生命周期解耦，进程内唯一。
 */
object RegressionStatusBus {
    private val _state = MutableStateFlow<RegressionOutcome?>(null)
    val state: StateFlow<RegressionOutcome?> = _state.asStateFlow()

    fun publish(outcome: RegressionOutcome?) { _state.value = outcome }
    fun clear() { _state.value = null }
}
