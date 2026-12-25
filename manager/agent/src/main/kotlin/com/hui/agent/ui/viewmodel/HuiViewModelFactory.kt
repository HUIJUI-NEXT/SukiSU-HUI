package com.hui.agent.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.hui.agent.AppContainer

class HuiViewModelFactory(private val container: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
        modelClass.isAssignableFrom(ProjectViewModel::class.java) -> ProjectViewModel(container) as T
        modelClass.isAssignableFrom(AgentViewModel::class.java) -> AgentViewModel(container) as T
        modelClass.isAssignableFrom(TerminalViewModel::class.java) -> TerminalViewModel(container) as T
        modelClass.isAssignableFrom(ModelRouterViewModel::class.java) -> ModelRouterViewModel(container) as T
        modelClass.isAssignableFrom(XiaoliViewModel::class.java) -> XiaoliViewModel(container) as T
        modelClass.isAssignableFrom(OrchestrationViewModel::class.java) -> OrchestrationViewModel(container) as T
        modelClass.isAssignableFrom(PermissionViewModel::class.java) -> PermissionViewModel(container) as T
        modelClass.isAssignableFrom(AuditViewModel::class.java) -> AuditViewModel(container) as T
        modelClass.isAssignableFrom(SettingsViewModel::class.java) -> SettingsViewModel(container) as T
        modelClass.isAssignableFrom(MediaViewModel::class.java) -> MediaViewModel(container) as T
        modelClass.isAssignableFrom(EnvSetupViewModel::class.java) -> EnvSetupViewModel(container) as T
        modelClass.isAssignableFrom(HindsightViewModel::class.java) -> HindsightViewModel(container) as T
        modelClass.isAssignableFrom(AppPermissionsViewModel::class.java) -> AppPermissionsViewModel(container) as T
        else -> throw IllegalArgumentException("Unknown ViewModel: ${modelClass.name}")
    }
}
