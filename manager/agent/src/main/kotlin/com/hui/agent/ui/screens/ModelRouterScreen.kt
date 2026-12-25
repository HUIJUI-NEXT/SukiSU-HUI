package com.hui.agent.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hui.agent.core.model.provider.XiaoliApi
import com.hui.agent.core.model.router.RoutingStrategy
import com.hui.agent.ui.components.HuiBadge
import com.hui.agent.ui.components.HuiEmptyState
import com.hui.agent.ui.components.HuiIllustrationKind
import com.hui.agent.ui.components.HuiLoadingSkeleton
import com.hui.agent.ui.components.OrbitEyebrow
import com.hui.agent.ui.components.orbitSurface
import com.hui.agent.ui.components.OrbitSurface
import com.hui.agent.ui.components.HuiScreenHeader
import com.hui.agent.ui.theme.HuiMotion
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.LocalHuiSemanticColors
import com.hui.agent.ui.theme.LocalReduceMotion
import com.hui.agent.ui.theme.LocalOrbitPalette
import com.hui.agent.ui.viewmodel.ModelRouterUiState
import com.hui.agent.ui.viewmodel.ModelRouterViewModel
import com.hui.agent.ui.viewmodel.ProviderRow
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private enum class ModelTab(val label: String) {
    MODELS("模型"), CONNECTIONS("连接"), ROUTING("路由"), HISTORY("记录"),
}

private enum class ModelFilter(val label: String) {
    ALL("全部"), FREQUENT("常用"), LOCAL("本地"), UNCONFIGURED("缺少密钥"),
}

private fun ProviderRow.matches(query: String): Boolean =
    "${XiaoliApi.displayName(id)} $id $model".contains(query.trim(), ignoreCase = true)

@Composable
fun ModelRouterScreen(vm: ModelRouterViewModel, onOpenXiaoli: () -> Unit = {}) {
    val state by vm.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(ModelTab.MODELS) }
    var editKey by remember { mutableStateOf<ProviderRow?>(null) }
    var confirmShadow by remember { mutableStateOf<ProviderRow?>(null) }
    val createCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv"), vm::exportHistory)
    // Refresh after returning from account import. The ViewModel already loads on first creation.
    LaunchedEffect(vm) { if (!vm.state.value.loading) vm.refresh() }
    LaunchedEffect(tab) { if (tab == ModelTab.HISTORY) vm.refreshHistory() }

    PreferencePage(state.message, vm::clearMessage) {
        HuiScreenHeader(
            title = "模型中心", modifier = Modifier.padding(top = HuiSpacing.xs),
            trailing = {
                IconButton(
                    enabled = if (tab == ModelTab.HISTORY) !state.loadingHistory && !state.exporting else !state.loading,
                    onClick = { if (tab == ModelTab.HISTORY) vm.refreshHistory() else vm.refresh() },
                ) { Icon(Icons.Outlined.Refresh, contentDescription = if (tab == ModelTab.HISTORY) "刷新路由记录" else "刷新模型配置") }
            },
        )
        ModelTabs(tab) { tab = it }
        when {
            tab == ModelTab.HISTORY -> RouteHistoryPanel(state, onRefresh = vm::refreshHistory) {
                val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
                if (vm.prepareExport()) {
                    runCatching { createCsv.launch("hui-routes-$stamp.csv") }.onFailure {
                        vm.exportHistory(null)
                        vm.note("无法打开系统文件选择器，请检查设备的文件应用")
                    }
                }
            }
            state.loading -> HuiLoadingSkeleton(6)
            state.providers.isEmpty() -> HuiEmptyState(
                title = "暂无可选模型", description = "请检查模型配置后刷新。", kind = HuiIllustrationKind.MODEL,
                actionLabel = "刷新模型列表", onAction = vm::refresh,
            )
            tab == ModelTab.CONNECTIONS -> ConnectionsPanel(state, onOpenXiaoli, onKey = { editKey = it })
            tab == ModelTab.ROUTING -> RoutingPanel(state, vm) { tab = ModelTab.CONNECTIONS }
            else -> ModelCatalog(
                state, vm, onKey = { editKey = it }, onShadow = { confirmShadow = it },
                onRouting = { tab = ModelTab.ROUTING },
            )
        }
    }

    editKey?.let { provider ->
        ApiKeyDialog(
            provider, state.storageDegraded, onDismiss = { editKey = null },
            onSave = { vm.setApiKey(provider.id, it); editKey = null },
            onClear = { vm.clearKey(provider.id); editKey = null },
        )
    }
    confirmShadow?.let { provider ->
        AlertDialog(
            onDismissRequest = { confirmShadow = null },
            title = { Text("启用影子模型？") },
            text = { Text("${XiaoliApi.displayName(provider.id)} 将并行收到相同请求。影子模型只记录拟调用的工具，不执行工具，但服务商可能收取费用。") },
            confirmButton = {
                Button(onClick = {
                    vm.setShadow(provider.id, enabled = true)
                    confirmShadow = null
                }) { Text("启用") }
            },
            dismissButton = { TextButton(onClick = { confirmShadow = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun ModelTabs(selected: ModelTab, onChoose: (ModelTab) -> Unit) {
    val reduceMotion = LocalReduceMotion.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = HuiSpacing.xs).selectableGroup()
            .background(MaterialTheme.colorScheme.surface, HuiShapes.card).padding(HuiSpacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModelTab.entries.forEach { tab ->
            val active = tab == selected
            val color by animateColorAsState(
                targetValue = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                animationSpec = if (reduceMotion) snap() else tween(HuiMotion.FadeMs), label = "model-tab",
            )
            Box(
                Modifier.weight(1f).heightIn(min = HuiSpacing.target).clip(MaterialTheme.shapes.medium)
                    .background(color).selectable(selected = active, role = Role.Tab, onClick = { onChoose(tab) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(tab.label, style = MaterialTheme.typography.labelLarge, color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelCatalog(
    state: ModelRouterUiState, vm: ModelRouterViewModel,
    onKey: (ProviderRow) -> Unit, onShadow: (ProviderRow) -> Unit, onRouting: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(ModelFilter.ALL) }
    var expandedId by rememberSaveable { mutableStateOf<String?>(null) }
    val config = state.config
    fun frequent(p: ProviderRow) = p.hasKey || p.id == config.defaultProvider || p.id == config.lockedProvider || p.shadow
    val visible = state.providers.filter { p ->
        p.matches(query) && when (filter) {
            ModelFilter.ALL -> true
            ModelFilter.FREQUENT -> frequent(p)
            ModelFilter.LOCAL -> p.isLocal
            ModelFilter.UNCONFIGURED -> !p.isLocal && !p.hasKey
        }
    }
    val groups = visible.groupBy { p ->
        when {
            frequent(p) -> "常用模型"
            p.isLocal -> "本地服务"
            else -> "其他服务"
        }
    }
    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(top = HuiSpacing.xs, bottom = HuiSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.sm),
    ) {
        item(key = "summary") {
            Box(Modifier.fillMaxWidth().orbitSurface(OrbitSurface.Accent, 23.dp)) {
                Column(Modifier.fillMaxWidth().padding(HuiSpacing.md), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    val locked = config.lockedProvider
                    OrbitEyebrow(if (locked != null) "LOCKED  /  已锁定" else "DEFAULT  /  默认模型", color = LocalOrbitPalette.current.indigoOnSoft)
                    Text(config.lockedModel ?: config.defaultModel, style = MaterialTheme.typography.titleLarge, color = LocalOrbitPalette.current.indigoOnSoft)
                    Text(if (locked != null) "路由已锁定 · ${XiaoliApi.displayName(locked)}" else "默认选择 · ${XiaoliApi.displayName(config.defaultProvider)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (locked != null) {
                        Text("默认：${XiaoliApi.displayName(config.defaultProvider)} / ${config.defaultModel}", style = MaterialTheme.typography.bodySmall)
                        Text("锁定失败时不会改用其他模型。", style = MaterialTheme.typography.bodySmall)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                        if (locked != null) FilledTonalButton(onClick = vm::unlock) { Text("解除锁定") }
                        TextButton(onClick = onRouting) {
                            val mode = if (!config.networkEnabled || config.offlineOnly) "仅离线" else state.strategy.label()
                            Text("$mode · 查看路由")
                        }
                    }
                }
            }
        }
        item(key = "search") {
            PreferenceSearch(query, "搜索模型或服务商") { query = it }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                ModelFilter.entries.forEach { option ->
                    FilterChip(selected = option == filter, onClick = { filter = option }, label = { Text(option.label) })
                }
            }
        }
        if (groups.isEmpty()) item(key = "none") {
            PreferenceHint("没有符合条件的模型。")
            TextButton(onClick = { query = ""; filter = ModelFilter.ALL }) { Text("显示全部模型") }
        }
        listOf("常用模型", "本地服务", "其他服务").forEach { label ->
            val providers = groups[label] ?: return@forEach
            item(key = label) {
                PreferenceLabel("$label · ${providers.size}")
                PreferenceGroup {
                    providers.forEachIndexed { index, provider ->
                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = HuiSpacing.md), color = MaterialTheme.colorScheme.outlineVariant)
                        key(provider.id) {
                            val expanded = expandedId == provider.id
                            ModelRow(
                                provider, vm, expanded, isDefault = provider.id == config.defaultProvider,
                                locked = provider.id == config.lockedProvider,
                                onExpand = { expandedId = if (expanded) null else provider.id },
                                onKey = { onKey(provider) }, onShadow = { onShadow(provider) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelRow(
    provider: ProviderRow, vm: ModelRouterViewModel, expanded: Boolean, isDefault: Boolean, locked: Boolean,
    onExpand: () -> Unit, onKey: () -> Unit, onShadow: () -> Unit,
) {
    val sem = LocalHuiSemanticColors.current
    val status = when {
        provider.isLocal -> "本地"
        provider.hasKey -> "密钥已配置"
        else -> "未配置密钥"
    }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onExpand)
            .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
            .padding(horizontal = HuiSpacing.md, vertical = HuiSpacing.sm),
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.sm), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            when {
                locked -> Icons.Outlined.Lock
                isDefault -> Icons.Outlined.CheckCircle
                provider.isLocal -> Icons.Outlined.Memory
                else -> Icons.Outlined.Cloud
            },
            contentDescription = null, tint = if (isDefault || locked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
                Text(XiaoliApi.displayName(provider.id), style = MaterialTheme.typography.titleMedium)
                if (isDefault) HuiBadge("默认", sem.readOnly)
                if (locked) HuiBadge("锁定", sem.blocked)
                if (provider.shadow) HuiBadge("影子", sem.readOnly)
            }
            PreferenceHint(if (provider.inRoutingTargets || locked || isDefault) "${provider.model} · $status" else "$status · 未加入自动路由")
        }
        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
    }
    PreferenceDetails(expanded) {
        Column {
            Column(Modifier.padding(horizontal = HuiSpacing.md), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                if (!provider.inRoutingTargets) PreferenceHint("配置参考：${provider.model}。该服务不在自动路由列表中。")
                if (provider.id == XiaoliApi.ID) PreferenceHint("内置服务 · ${XiaoliApi.BASE_URL}")
                val caps = provider.capabilities
                if (caps == null) PreferenceHint("暂时无法读取模型能力") else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                        HuiBadge(if (caps.toolCalling) "原生工具" else "JSON 工具", if (caps.toolCalling) sem.success else sem.blocked)
                        HuiBadge(if (caps.streaming) "流式" else "非流式", if (caps.streaming) sem.success else sem.readOnly)
                        HuiBadge(if (caps.parallelToolCalls) "并行工具" else "串行工具", sem.readOnly)
                        HuiBadge(if (caps.vision) "视觉输入" else "无视觉", if (caps.vision) sem.success else sem.readOnly)
                        HuiBadge("上下文 ${caps.contextWindow / 1000}k", sem.readOnly)
                    }
                    if (!caps.vision) PreferenceHint("不支持图片输入时，路由会用文字占位，不会读取图片内容。")
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    if (!provider.isLocal) FilledTonalButton(onClick = onKey) { Text(if (provider.hasKey) "管理密钥" else "设置密钥") }
                    TextButton(onClick = { if (locked) vm.unlock() else vm.lock(provider.id, provider.model) }) {
                        Text(if (locked) "解除锁定" else "锁定模型")
                    }
                    if (isDefault) Text("当前对话优先使用", style = MaterialTheme.typography.labelMedium, color = LocalOrbitPalette.current.aquaDeep)
                }
            }
            PreferenceSwitch("影子模型", "同时接收请求，只记录拟调用的工具，不执行。", provider.shadow) { enabled ->
                if (enabled) onShadow() else vm.setShadow(provider.id, enabled = false)
            }
        }
    }
}

@Composable
private fun ConnectionsPanel(state: ModelRouterUiState, onOpenXiaoli: () -> Unit, onKey: (ProviderRow) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val visible = state.providers.filter { (!it.isLocal || it.hasKey) && it.matches(query) }
    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(top = HuiSpacing.xs, bottom = HuiSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.md),
    ) {
        item {
            PreferenceGroup { PreferenceLink(Icons.Outlined.AccountCircle, "小栎 API", "登录、查看余额或导入模型与密钥", onOpenXiaoli) }
        }
        item {
            PreferenceSearch(query, "搜索服务商或模型") { query = it }
            PreferenceHint(
                if (state.storageDegraded) "加密存储不可用，密钥仅保留到应用进程结束。请到设置重试。"
                else "只检查本机是否保存密钥，不会向服务商发起测试请求。",
                Modifier.padding(top = HuiSpacing.xs),
            )
        }
        if (visible.isEmpty()) item { PreferenceHint("没有匹配的服务商。") }
        for (configured in listOf(true, false)) {
            val rows = visible.filter { it.hasKey == configured }
            if (rows.isEmpty()) continue
            item(key = if (configured) "connected" else "new") {
                PreferenceLabel((if (configured) "已配置" else "待配置") + " · ${rows.size}")
                PreferenceGroup {
                    rows.forEachIndexed { index, provider ->
                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = HuiSpacing.md), color = MaterialTheme.colorScheme.outlineVariant)
                        PreferenceLink(
                            if (configured) Icons.Outlined.CheckCircle else Icons.Outlined.Key,
                            XiaoliApi.displayName(provider.id),
                            if (configured) "更换或清除 API Key" else "设置 API Key",
                        ) { onKey(provider) }
                    }
                }
            }
        }
    }
}

internal fun RoutingStrategy.label() = when (this) {
    RoutingStrategy.OFFLINE_FIRST -> "离线优先"
    RoutingStrategy.PRIVACY_FIRST -> "隐私优先"
    RoutingStrategy.COST_FIRST -> "成本优先"
    RoutingStrategy.LATENCY_FIRST -> "延迟优先"
}

@Composable
private fun RoutingPanel(state: ModelRouterUiState, vm: ModelRouterViewModel, onConnections: () -> Unit) {
    val config = state.config
    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(top = HuiSpacing.xs, bottom = HuiSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.md),
    ) {
        item {
            PreferenceLabel("路由策略")
            PreferenceGroup {
                Column(Modifier.selectableGroup()) {
                    RoutingStrategy.entries.forEach { strategy ->
                        val selected = state.strategy == strategy
                        Row(
                            Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = { vm.setStrategy(strategy) })
                                .padding(horizontal = HuiSpacing.md, vertical = HuiSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HuiSpacing.sm),
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Column(Modifier.weight(1f)) {
                                Text(strategy.label(), style = MaterialTheme.typography.titleSmall)
                                PreferenceHint(when (strategy) {
                                    RoutingStrategy.OFFLINE_FIRST -> "先尝试本地模型，再按配置顺序尝试其他模型。"
                                    RoutingStrategy.PRIVACY_FIRST -> "优先本地模型，再比较调用成本。"
                                    RoutingStrategy.COST_FIRST -> "按输入和输出的估算单价排序。"
                                    RoutingStrategy.LATENCY_FIRST -> "优先选择预计响应更快的模型。"
                                })
                            }
                        }
                    }
                }
            }
        }
        item {
            PreferenceLabel("网络限制")
            PreferenceGroup { NetworkPreferences(config.networkEnabled, config.offlineOnly, vm::setNetworkEnabled, vm::setOfflineOnly) }
        }
        item {
            PreferenceLabel("回退顺序 · 代码生成")
            if (config.lockedProvider != null) {
                PreferenceHint("模型已锁定，失败时不会自动切换。网络限制仍然生效。")
                TextButton(onClick = vm::unlock) { Text("解除锁定") }
            } else {
                PreferenceHint("根据当前凭据与策略预览。实际顺序还会随任务类型和上下文长度调整。")
            }
        }
        if (state.candidates.isEmpty()) item {
            PreferenceHint("当前没有候选模型，请检查离线限制、模型锁定或密钥配置。")
            TextButton(onClick = onConnections) { Text("查看连接") }
        }
        itemsIndexed(state.candidates) { index, target ->
            Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.sm)) {
                Text("${index + 1}.", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(XiaoliApi.displayName(target.providerId), style = MaterialTheme.typography.titleSmall)
                    PreferenceHint(target.model)
                }
            }
        }
        item {
            PreferenceLabel("影子模型")
            PreferenceHint(config.shadowProviders.joinToString("、") { XiaoliApi.displayName(it) }.ifEmpty { "未开启" })
            PreferenceHint("在「模型」中展开服务商即可调整。影子模型并行收到同一请求，不执行工具，不计入应用预算。")
        }
    }
}

@Composable
private fun ApiKeyDialog(
    provider: ProviderRow, degraded: Boolean, onDismiss: () -> Unit, onSave: (String) -> Unit, onClear: () -> Unit,
) {
    // Never prefill, save in instance state, or retain the typed secret after the dialog leaves composition.
    var input by remember(provider.id) { mutableStateOf("") }
    var clearing by remember { mutableStateOf(false) }
    val name = XiaoliApi.displayName(provider.id)
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = onDismiss, shape = HuiShapes.dialog,
        title = { Text(if (clearing) "清除 $name 的密钥？" else "$name · API Key") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                if (clearing) PreferenceHint("此操作会移除本机保存的 API Key，不会撤销服务商的密钥。")
                else {
                    PreferenceHint(if (degraded) "加密存储不可用，密钥仅保留到应用进程结束。" else "密钥由 Android Keystore 加密保护，不显示原值。")
                    if (!provider.isLocal) OutlinedTextField(
                        value = input, onValueChange = { input = it }, label = { Text(if (provider.hasKey) "新的 API Key" else "API Key") },
                        visualTransformation = PasswordVisualTransformation(), singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
                    )
                    if (provider.hasKey) TextButton(onClick = { input = ""; clearing = true }) {
                        Text("清除密钥", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            if (clearing) Button(onClick = onClear, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("确认清除") }
            else if (!provider.isLocal) Button(enabled = input.isNotBlank(), onClick = { onSave(input) }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
