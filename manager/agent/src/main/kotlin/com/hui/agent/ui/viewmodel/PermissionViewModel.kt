package com.hui.agent.ui.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hui.agent.AppContainer
import com.hui.agent.core.permission.CapabilityMatrix
import com.hui.agent.core.permission.SetupStep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@Immutable
data class PermissionUiState(
    val matrix: CapabilityMatrix? = null,
    val steps: List<SetupStep> = emptyList(),
    val rootAvailable: Boolean = false,
    val rootEnabled: Boolean = false,
    val shizukuVersion: String = "n/a",
    val loading: Boolean = true,
    val message: String? = null,
)

class PermissionViewModel(private val container: AppContainer) : ViewModel() {
    companion object { const val SHIZUKU_PROBE_TIMEOUT_MS = 1_500L }

    private val _state = MutableStateFlow(PermissionUiState())
    val state: StateFlow<PermissionUiState> = _state.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val data = withContext(Dispatchers.IO) {
                // 1.5s 超时视为 UNAVAILABLE，页面给出可重试提示而不是卡死
                val probed = withTimeoutOrNull(SHIZUKU_PROBE_TIMEOUT_MS) {
                    val m = container.permissionCapability.matrix()
                    val steps = container.permissionSetup.refresh()
                    Triple(m, steps, runCatching { container.shizukuService.version() }.getOrDefault("n/a"))
                }
                probed
            }
            if (data == null) {
                _state.update {
                    it.copy(
                        loading = false,
                        message = "Shizuku 探测超时（>${SHIZUKU_PROBE_TIMEOUT_MS}ms），请检查 Shizuku 是否已激活后点“检测”重试",
                    )
                }
            } else {
                _state.value = PermissionUiState(
                    matrix = data.first, steps = data.second,
                    rootAvailable = container.rootEnhancement.isAvailable(),
                    rootEnabled = container.rootEnhancement.isEnabled(),
                    shizukuVersion = data.third, loading = false,
                )
            }
        }
    }

    /** Called from the Activity (needs a real Activity for the Shizuku permission dialog). */
    fun requestFrom(activity: android.app.Activity, requestCode: Int = 1001) {
        container.shizukuService.requestPermission(requestCode)
        refresh()
    }

    fun openShizukuApp() {
        val ctx = container.app
        val intent = ctx.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
        if (intent == null) { _state.update { it.copy(message = "未安装 Shizuku（moe.shizuku.privileged.api）") }; return }
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(intent) }.onFailure { _state.update { s -> s.copy(message = "无法打开 Shizuku：${it.message}") } }
    }

    fun openAccessibilitySettings() {
        val ctx = container.app
        val intent = android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(intent) }.onFailure { _state.update { s -> s.copy(message = "无法打开无障碍设置：${it.message}") } }
    }

    fun openDeveloperOptions() {
        val ctx = container.app
        val intent = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(intent) }.onFailure { _state.update { s -> s.copy(message = "无法打开开发者选项：${it.message}") } }
    }

    fun setRootEnabled(enabled: Boolean) {
        if (enabled && !container.rootEnhancement.isAvailable()) {
            _state.update { it.copy(message = "未检测到 su，无法开启 Root 增强") }
            return
        }
        val ok = container.rootEnhancement.setEnabled(enabled)
        container.permissionSetup.recordRootToggle(ok && enabled)
        if (!ok) _state.update { it.copy(message = "Root 增强开启失败：未检测到可用的 su") }
        refresh()
    }

    fun automate(stepId: String, confirm: suspend (String, String) -> Boolean, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val ok = container.permissionSetup.runAutomation(stepId, confirm)
            _state.update { it.copy(message = if (ok) "自动化步骤 $stepId 已确认" else "已取消自动化步骤") }
            onResult(ok)
            refresh()
        }
    }

    fun clearMessage() { _state.update { it.copy(message = null) } }
}
