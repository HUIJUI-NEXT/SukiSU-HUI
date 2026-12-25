package com.hui.agent.ui.viewmodel

import android.content.ContentResolver
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hui.agent.AppContainer
import com.hui.agent.core.model.protocol.ProviderCapabilities
import com.hui.agent.core.model.router.ModelTarget
import com.hui.agent.core.model.router.RouteHistoryCsv
import com.hui.agent.core.model.router.RouteRecord
import com.hui.agent.core.model.router.RoutingStrategy
import com.hui.agent.core.model.router.TaskType
import com.hui.agent.core.storage.AuditFilter
import com.hui.agent.core.storage.ModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

@Immutable
data class ProviderRow(
    val id: String,
    val model: String,
    val hasKey: Boolean,
    val capabilities: ProviderCapabilities?,
    val isLocal: Boolean,
    /** A shadow sees the same request but does not execute tools. */
    val shadow: Boolean = false,
    val inRoutingTargets: Boolean = true,
)

@Immutable
data class ModelRouterUiState(
    val config: ModelConfig = ModelConfig(),
    val providers: List<ProviderRow> = emptyList(),
    val strategy: RoutingStrategy = RoutingStrategy.COST_FIRST,
    val message: String? = null,
    val loading: Boolean = true,
    val candidates: List<ModelTarget> = emptyList(),
    val storageDegraded: Boolean = false,
    val history: List<RouteRecord> = emptyList(),
    val loadingHistory: Boolean = false,
    val historyError: Boolean = false,
    val exporting: Boolean = false,
)

class ModelRouterViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(ModelRouterUiState())
    val state: StateFlow<ModelRouterUiState> = _state.asStateFlow()

    private val localIds = setOf("ollama", "llamacpp", "local", "lmstudio", "vllm")
    private val configLock = Mutex()
    private var pendingExport: List<RouteRecord>? = null

    init { refresh() }

    fun refresh() = updateConfig()

    /** Serialize read-modify-write and reload together so rapid taps cannot restore an older snapshot. */
    private fun updateConfig(action: (() -> String?)? = null) {
        viewModelScope.launch {
            configLock.withLock {
                try {
                    withContext(Dispatchers.IO) {
                        val message = action?.invoke()
                        val cfg = container.modelConfigStore.load()
                        val routing = container.modelRouter.config()
                        val rows = container.providerRegistry.all().map { provider ->
                            val target = routing.targets.firstOrNull { it.providerId == provider.id }
                            val configured = cfg.providers.firstOrNull { it.id == provider.id }?.model?.takeIf { it.isNotBlank() }
                            ProviderRow(
                                id = provider.id,
                                model = target?.model ?: configured ?: provider.defaultModelId ?: cfg.defaultModel,
                                hasKey = container.modelConfigStore.hasKey(provider.id),
                                capabilities = runCatching { provider.capabilities() }.getOrNull(),
                                isLocal = provider.id in localIds,
                                shadow = provider.id in cfg.shadowProviders,
                                inRoutingTargets = target != null,
                            )
                        }.sortedBy { if (it.isLocal) 1 else 0 }
                        // Ask the router itself. The registry alone also lists unconfigured/disabled targets.
                        val candidates = container.modelRouter.candidates(TaskType.CODE_GENERATION)
                        val degraded = container.secretStoreError() != null
                        _state.update { it.copy(
                            config = cfg, providers = rows, strategy = routing.strategy, loading = false,
                            candidates = candidates, storageDegraded = degraded, message = message ?: it.message,
                        ) }
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    _state.update { it.copy(loading = false, message = if (action == null) "无法加载模型，请刷新重试" else "无法更新配置，请刷新后检查") }
                }
            }
        }
    }

    private fun mutate(message: String, transform: (ModelConfig) -> ModelConfig) = updateConfig {
        container.modelConfigStore.update(transform)
        container.refreshRouting()
        message
    }

    fun setDefault(provider: String, model: String) = mutate("已更改默认模型") { it.copy(defaultProvider = provider, defaultModel = model) }

    fun lock(provider: String, model: String) = mutate("已锁定模型，失败时不会自动切换") { it.copy(lockedProvider = provider, lockedModel = model) }

    fun unlock() = mutate("已解除锁定，恢复自动路由") { it.copy(lockedProvider = null, lockedModel = null) }

    fun setStrategy(strategy: RoutingStrategy) = mutate("已更新路由策略") { it.copy(strategy = strategy.name) }

    fun setOfflineOnly(offline: Boolean) = mutate(if (offline) "仅使用离线模型" else "已关闭仅离线限制") { it.copy(offlineOnly = offline) }

    fun setNetworkEnabled(enabled: Boolean) = mutate(if (enabled) "已允许联网" else "已禁用联网") { it.copy(networkEnabled = enabled) }

    fun setApiKey(provider: String, key: String) = updateConfig {
        container.modelConfigStore.setApiKey(provider, key.trim().ifEmpty { null })
        when {
            key.isBlank() -> "已清除 API Key"
            container.secretStoreError() != null -> "加密存储不可用，密钥仅保留到应用进程结束"
            else -> "已保存 API Key"
        }
    }

    fun clearKey(provider: String) = setApiKey(provider, "")

    fun toggleShadow(providerId: String) = setShadow(providerId, providerId !in _state.value.config.shadowProviders)

    fun setShadow(providerId: String, enabled: Boolean) = updateConfig {
        // A repeated tap on “off” must never inadvertently turn request mirroring back on.
        val current = container.modelConfigStore.shadowProviders()
        if ((providerId in current) != enabled) container.modelConfigStore.toggleShadowProvider(providerId)
        if (enabled) "已启用影子模型" else "已停用影子模型"
    }

    /** Read only when the history tab is opened/refreshed, not on every provider change. */
    fun refreshHistory() {
        if (_state.value.loadingHistory || _state.value.exporting || pendingExport != null) return
        _state.update { it.copy(loadingHistory = true, historyError = false) }
        viewModelScope.launch {
            try {
                val history = withContext(Dispatchers.IO) {
                    container.auditStore.filter(AuditFilter(type = RouteHistoryCsv.EVENT)).mapNotNull(RouteHistoryCsv::record)
                }
                _state.update { it.copy(history = history, loadingHistory = false) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                _state.update { it.copy(loadingHistory = false, historyError = true) }
            }
        }
    }

    /** Freeze the visible snapshot before opening the picker, including across a configuration change. */
    fun prepareExport(): Boolean {
        val snapshot = _state.value
        if (pendingExport != null || snapshot.exporting || snapshot.history.isEmpty() || snapshot.loadingHistory || snapshot.historyError) return false
        pendingExport = snapshot.history
        return true
    }

    fun exportHistory(uri: Uri?) {
        val rows = pendingExport
        pendingExport = null
        if (uri == null) return
        if (rows == null) {
            note("记录快照已失效，请重新导出")
            return
        }
        _state.update { it.copy(exporting = true) }
        viewModelScope.launch {
            val message = try {
                withContext(Dispatchers.IO) {
                    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
                    val stream = container.app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
                    stream.bufferedWriter(Charsets.UTF_8).use { writer ->
                        writer.write("\uFEFF") // Let spreadsheet apps detect UTF-8 model names.
                        RouteHistoryCsv.write(rows, writer)
                    }
                }
                "已将 ${rows.size} 条路由记录保存为 CSV"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                "CSV 保存失败，请检查存储空间或选择其他位置重试"
            }
            _state.update { it.copy(exporting = false, message = message) }
        }
    }

    fun note(msg: String) { _state.update { it.copy(message = msg) } }
    fun clearMessage() { _state.update { it.copy(message = null) } }
}
