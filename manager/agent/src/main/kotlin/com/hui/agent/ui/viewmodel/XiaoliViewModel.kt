package com.hui.agent.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hui.agent.AppContainer
import com.hui.agent.core.model.provider.XiaoliApi
import com.hui.agent.core.model.router.RoutingConfig
import com.hui.agent.core.storage.TargetConfig
import com.hui.agent.xiaoli.XiaoliClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class XiaoliUiState(
    val email: String = "",
    val password: String = "",
    val loggedIn: Boolean = false,
    val account: XiaoliClient.Account? = null,
    val groups: List<XiaoliClient.Group> = emptyList(),
    val selectedGroupId: Long? = null,
    val keys: List<XiaoliClient.ApiKey> = emptyList(),
    val models: List<String> = emptyList(),
    val selectedModel: String = "",
    val busy: Boolean = false,
    val notice: String? = null,
    val noticeError: Boolean = false,
    val providerModel: String = XiaoliApi.DEFAULT_MODEL,
    val providerKeyPresent: Boolean = false,
    val imported: Boolean = false,
)

/**
 * 「小栎 API」页状态机：登录/余额 → 分组 → Key → 模型 → 一键导入到内置 xiaoli 供应商。
 * 参考 D:\DSH\eta 的 Eta 内置版功能，布局按 HUI 的设计系统重做。
 */
class XiaoliViewModel(private val container: AppContainer) : ViewModel() {
    private val prefs = container.app.getSharedPreferences("hui_prefs", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(XiaoliUiState())
    val state: StateFlow<XiaoliUiState> = _state.asStateFlow()

    init {
        val token = container.secretStore.get(TOKEN_ALIAS)
        val email = prefs.getString(KEY_EMAIL, "") ?: ""
        _state.value = XiaoliUiState(
            email = email,
            loggedIn = !token.isNullOrBlank(),
            providerModel = currentProviderModel(),
            providerKeyPresent = container.modelConfigStore.hasKey(XiaoliApi.ID),
        )
        if (!token.isNullOrBlank()) refresh()
    }

    fun setEmail(value: String) { _state.update { it.copy(email = value) } }
    fun setPassword(value: String) { _state.update { it.copy(password = value) } }
    fun clearNotice() { _state.update { it.copy(notice = null) } }

    fun login() {
        val s = _state.value
        val email = s.email.trim()
        if (email.isBlank() || s.password.isBlank()) {
            notice("邮箱和密码都要填", isError = true)
            return
        }
        runBusy {
            val reply = XiaoliClient.login(XiaoliClient.HOST, email, s.password)
            if (!reply.ok) {
                notice("登录失败：${reply.message()}", isError = true)
                return@runBusy
            }
            val session = XiaoliClient.sessionFrom(reply)
            if (session == null) {
                notice("登录响应里没有 access_token", isError = true)
                return@runBusy
            }
            container.secretStore.put(TOKEN_ALIAS, session.accessToken)
            prefs.edit().putString(KEY_EMAIL, email).apply()
            _state.update {
                it.copy(loggedIn = true, password = "", account = session.account ?: it.account, notice = "登录成功", noticeError = false)
            }
            val me = XiaoliClient.me(XiaoliClient.HOST, session.accessToken)
            if (me.ok) _state.update { it.copy(account = XiaoliClient.accountOf(me) ?: it.account) }
            loadGroupsAndKeys(session.accessToken)
        }
    }

    fun refresh() {
        val token = container.secretStore.get(TOKEN_ALIAS)
        if (token.isNullOrBlank()) {
            _state.update { it.copy(loggedIn = false) }
            return
        }
        runBusy {
            val me = XiaoliClient.me(XiaoliClient.HOST, token)
            if (me.status == 401) {
                clearSession("登录已过期，请重新登录")
                return@runBusy
            }
            if (me.ok) _state.update { it.copy(account = XiaoliClient.accountOf(me) ?: it.account, loggedIn = true) }
            loadGroupsAndKeys(token)
            _state.update { it.copy(providerModel = currentProviderModel(), providerKeyPresent = container.modelConfigStore.hasKey(XiaoliApi.ID)) }
        }
    }

    fun logout() = clearSession("已退出登录")

    fun selectGroup(groupId: Long) {
        if (_state.value.selectedGroupId == groupId) return
        _state.update { it.copy(selectedGroupId = groupId, models = emptyList(), selectedModel = "") }
        viewModelScope.launch(Dispatchers.IO) { loadModelsForGroup(groupId) }
    }

    fun selectModel(modelId: String) {
        _state.update { it.copy(selectedModel = modelId) }
    }

    /** 一键导入：复用/新建分组 Key → 拉模型 → 写内置 xiaoli 供应商 Key + 目标模型。 */
    fun importToProvider() {
        val s = _state.value
        val groupId = s.selectedGroupId
        if (groupId == null) {
            notice("先选择一个分组", isError = true)
            return
        }
        val token = container.secretStore.get(TOKEN_ALIAS)
        if (token.isNullOrBlank()) {
            notice("请先登录小栎账号", isError = true)
            return
        }
        runBusy {
            val group = s.groups.firstOrNull { it.id == groupId }
            if (group == null) {
                notice("分组不存在，请刷新", isError = true)
                return@runBusy
            }
            var key = s.keys.firstOrNull { it.groupId == groupId || it.groupName == group.name }?.key
            if (key.isNullOrBlank()) {
                val name = "HUI-" + SimpleDateFormat("MMdd-HHmm", Locale.US).format(Date()) + "-" + group.id
                val created = XiaoliClient.createKey(XiaoliClient.HOST, token, name, group.id)
                if (!created.ok) {
                    notice("「${group.name}」建 Key 失败：${created.message()}", isError = true)
                    return@runBusy
                }
                key = XiaoliClient.createdKeyOf(created)
                if (key.isNullOrBlank()) {
                    notice("建 Key 成功但响应里没有明文", isError = true)
                    return@runBusy
                }
                val newKey = XiaoliClient.ApiKey(key, name, group.name, group.id)
                _state.update { it.copy(keys = it.keys + newKey) }
            }

            var models = s.models
            if (models.isEmpty()) {
                val r = XiaoliClient.models(XiaoliClient.BASE_URL, key)
                if (!r.ok) {
                    notice("拉取模型失败：${r.message()}", isError = true)
                    return@runBusy
                }
                models = XiaoliClient.modelIdsOf(r)
            }
            val model = s.selectedModel.takeIf { it.isNotBlank() && (models.isEmpty() || it in models) }
                ?: models.firstOrNull()
                ?: XiaoliApi.DEFAULT_MODEL

            container.modelConfigStore.setApiKey(XiaoliApi.ID, key)
            container.secretStore.put("xiaoli_group_$groupId", key)
            prefs.edit().putString("xiaoli_model_group_$model", groupId.toString()).apply()
            container.modelConfigStore.update { cfg ->
                val base = if (cfg.targets.isEmpty()) {
                    RoutingConfig.DEFAULT_TARGETS.map {
                        TargetConfig(
                            providerId = it.providerId, model = it.model, offline = it.offline,
                            inputCost = it.inputCostPerMTok, outputCost = it.outputCostPerMTok,
                            latencyMs = it.expectedLatencyMs, contextWindow = it.contextWindow,
                            allowsVision = it.allowsVision,
                        )
                    }
                } else cfg.targets
                val exists = base.any { it.providerId == XiaoliApi.ID }
                val targets = if (exists) {
                    base.map { if (it.providerId == XiaoliApi.ID) it.copy(model = model) else it }
                } else {
                    base + TargetConfig(
                        providerId = XiaoliApi.ID, model = model, offline = false,
                        inputCost = 0.07, outputCost = 0.14, latencyMs = 500,
                        contextWindow = XiaoliApi.CONTEXT_WINDOW, allowsVision = true,
                    )
                }
                cfg.copy(defaultProvider = XiaoliApi.ID, defaultModel = model, targets = targets)
            }
            container.refreshRouting()
            _state.update {
                it.copy(
                    models = models, selectedModel = model, providerModel = model,
                    providerKeyPresent = true, imported = true,
                    notice = "已导入「${group.name}」：Key 已保存，模型 $model 生效（API 协议：OpenAI Chat Completions）",
                    noticeError = false,
                )
            }
        }
    }

    private fun clearSession(message: String) {
        container.secretStore.remove(TOKEN_ALIAS)
        prefs.edit().remove(KEY_EMAIL).apply()
        _state.value = XiaoliUiState(
            providerModel = currentProviderModel(),
            providerKeyPresent = container.modelConfigStore.hasKey(XiaoliApi.ID),
            notice = message,
        )
    }

    private suspend fun loadGroupsAndKeys(token: String) {
        val gReply = XiaoliClient.groups(XiaoliClient.HOST, token)
        val groups = if (gReply.ok) XiaoliClient.groupsOf(gReply) else emptyList()
        val kReply = XiaoliClient.keys(XiaoliClient.HOST, token)
        val keys = if (kReply.ok) XiaoliClient.apiKeysOf(kReply) else emptyList()
        // 顺手缓存每个分组的 Key，供同一 xiaoli 供应商下按模型切换分组 Key。
        keys.forEach { k -> if (k.groupId >= 0) container.secretStore.put("xiaoli_group_${k.groupId}", k.key) }
        val selected = _state.value.selectedGroupId?.takeIf { id -> groups.any { it.id == id } } ?: groups.firstOrNull()?.id
        _state.update { it.copy(groups = groups, keys = keys, selectedGroupId = selected) }
        if (selected != null) loadModelsForGroup(selected)
    }

    private suspend fun loadModelsForGroup(groupId: Long) {
        val s = _state.value
        val group = s.groups.firstOrNull { it.id == groupId } ?: return
        val key = s.keys.firstOrNull { it.groupId == groupId || it.groupName == group.name }?.key
        if (key.isNullOrBlank()) {
            _state.update { it.copy(models = emptyList(), selectedModel = "") }
            return
        }
        container.secretStore.put("xiaoli_group_$groupId", key)
        val reply = XiaoliClient.models(XiaoliClient.BASE_URL, key)
        val models = if (reply.ok) XiaoliClient.modelIdsOf(reply) else emptyList()
        if (models.isNotEmpty()) {
            prefs.edit().apply {
                models.forEach { putString("xiaoli_model_group_$it", groupId.toString()) }
            }.apply()
        }
        val selected = s.selectedModel.takeIf { it in models } ?: models.firstOrNull().orEmpty()
        _state.update { it.copy(models = models, selectedModel = selected) }
    }

    private fun currentProviderModel(): String =
        container.modelConfigStore.load().targets.firstOrNull { it.providerId == XiaoliApi.ID }?.model
            ?: XiaoliApi.DEFAULT_MODEL

    private fun notice(message: String, isError: Boolean = false) {
        _state.update { it.copy(notice = message, noticeError = isError) }
    }

    private fun runBusy(block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                block()
            } finally {
                withContext(Dispatchers.Main) { _state.update { it.copy(busy = false) } }
            }
        }
    }

    private companion object {
        const val TOKEN_ALIAS = "xiaoli_access_token"
        const val KEY_EMAIL = "xiaoli_email"
    }
}
