package com.hui.agent.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import com.hui.agent.AppContainer
import com.hui.agent.permission.AppPermState
import com.hui.agent.permission.AppPermissionCenter
import com.hui.agent.permission.AppPermissionItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@Immutable
data class AppPermissionsUiState(
    val items: List<AppPermissionItem> = emptyList(),
    val granted: Int = 0,
    val missing: Int = 0,
    val shizukuStatus: String = "",
    val message: String? = null,
)

/** 权限管理页 ViewModel：临时权限（可申请）+ 特殊权限（跳系统设置）+ Shizuku 状态。 */
class AppPermissionsViewModel(private val container: AppContainer) : ViewModel() {
    private val app: Context get() = container.app

    private val _state = MutableStateFlow(AppPermissionsUiState())
    val state: StateFlow<AppPermissionsUiState> = _state.asStateFlow()

    init { refresh() }

    fun refresh() {
        val items = runCatching { AppPermissionCenter.list(app) }.getOrDefault(emptyList())
        val granted = items.count { it.state == AppPermState.GRANTED }
        val sz = runCatching { container.shizukuService.refresh().name }.getOrDefault("UNAVAILABLE")
        _state.value = AppPermissionsUiState(
            items = items,
            granted = granted,
            missing = items.size - granted,
            shizukuStatus = sz,
        )
    }

    /** 需要运行时申请的权限（交给 Activity 的权限弹窗 launcher）。 */
    fun runtimePermissionsToRequest(): Array<String> =
        runCatching { AppPermissionCenter.runtimeRequests(app) }.getOrDefault(emptyList()).toTypedArray()

    /** 跳系统设置页（特殊权限）。 */
    fun openSettings(action: String?, data: String?) {
        if (action.isNullOrBlank()) return
        val intent = Intent(action).apply {
            if (!data.isNullOrBlank()) setData(Uri.parse(data))
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { app.startActivity(intent) }.onFailure {
            // 部分 ROM 不认包专用设置页 → 退回不带 data 的通用设置页
            val generic = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { app.startActivity(generic) }.onFailure { e ->
                _state.update { s -> s.copy(message = "无法打开系统设置：${e.message}") }
            }
        }
        refresh()
    }

    fun noteRequestFinished() {
        refresh()
        _state.update { it.copy(message = "已返回，权限状态已刷新") }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }
}
