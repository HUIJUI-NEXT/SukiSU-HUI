package com.hui.agent.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hui.agent.core.model.provider.XiaoliApi
import com.hui.agent.ui.components.HuiScreenHeader
import com.hui.agent.ui.components.HuiBadge
import com.hui.agent.ui.components.huiCardCurveWash
import com.hui.agent.ui.components.HuiCardCurveAccent
import com.hui.agent.ui.components.HuiCardAurora
import com.hui.agent.ui.theme.HuiCodeTextStyle
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.LocalHuiSemanticColors
import com.hui.agent.ui.viewmodel.XiaoliUiState
import com.hui.agent.ui.viewmodel.XiaoliViewModel
import com.hui.agent.xiaoli.XiaoliClient
import java.util.Locale
import com.hui.agent.ui.components.HuiNeuCard
import com.hui.agent.ui.neu.HuiGlassSurface
import com.hui.agent.ui.neu.glassConvex
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * 小栎 API 页：账号 / 余额 / 分组 / Key / 模型 / 一键导入。
 *
 * 功能对齐 D:\DSH\eta 的 Eta 内置版；布局按 HUI 的设计系统重做：
 * 顶部返回与标题、渐变余额卡、登录卡、导入卡、内置供应商状态卡。
 */
@Composable
fun XiaoliScreen(vm: XiaoliViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val sem = LocalHuiSemanticColors.current
    val context = LocalContext.current
    var showModels by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = HuiSpacing.md),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.sm),
    ) {
        Spacer(Modifier.height(HuiSpacing.xxs))
        HuiScreenHeader(
            title = "小栎 API",
            subtitle = "登录账号，查看余额，一键把 Key 与模型导入内置供应商。",
            onBack = onBack,
            trailing = { HuiBadge("内置供应商", sem.readOnly) },
        )

        AccountHero(state, onRefresh = { vm.refresh() }, onLogout = { vm.logout() }, onRecharge = {
            openUrl(context, XiaoliClient.HOST + XiaoliClient.PATH_RECHARGE)
        })

        if (!state.loggedIn) {
            LoginCard(state, vm = vm, onRegister = { openUrl(context, XiaoliClient.HOST + XiaoliClient.PATH_REGISTER) })
        } else {
            ImportCard(
                state = state,
                onSelectGroup = { vm.selectGroup(it) },
                onPickModel = { showModels = true },
                onImport = { vm.importToProvider() },
            )
        }

        ProviderStatusCard(state)

        state.notice?.let { msg ->
            HuiGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 28.dp,
                tint = if (state.noticeError) sem.failed.container else sem.success.container,
            ) {
                Row(Modifier.padding(HuiSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.noticeError) sem.failed.content else sem.success.content,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { vm.clearNotice() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("知道了") }
                }
            }
        }

        Text(
            "站点：www.xiaoyue.homes · 登录令牌保存在本机加密存储，密码不落盘。",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = HuiSpacing.xxs),
        )
        Spacer(Modifier.height(HuiSpacing.lg))
    }

    if (showModels) {
        ModelPickerDialog(
            models = state.models,
            selected = state.selectedModel,
            onSelect = { vm.selectModel(it); showModels = false },
            onDismiss = { showModels = false },
        )
    }
}

@Composable
private fun AccountHero(state: XiaoliUiState, onRefresh: () -> Unit, onLogout: () -> Unit, onRecharge: () -> Unit) {
    val sem = LocalHuiSemanticColors.current
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxWidth().clip(HuiShapes.card)
            .background(Brush.linearGradient(listOf(scheme.primaryContainer, scheme.surfaceContainerLow)))
            .then(Modifier.glassConvex(28.dp)),
    ) {
        HuiCardAurora(Modifier.align(Alignment.TopEnd))
        Column(Modifier.padding(HuiSpacing.md).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
            HuiCardCurveAccent(Modifier.fillMaxWidth(), active = state.loggedIn)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("账户余额", style = MaterialTheme.typography.labelLarge, color = scheme.onPrimaryContainer)
                Spacer(Modifier.weight(1f))
                HuiBadge(if (state.loggedIn) "已登录" else "未登录", if (state.loggedIn) sem.success else sem.readOnly)
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text("\$", style = MaterialTheme.typography.titleLarge, color = scheme.onPrimaryContainer, modifier = Modifier.padding(bottom = 6.dp))
                Spacer(Modifier.width(2.dp))
                Text(
                    money(state.account?.balance),
                    style = MaterialTheme.typography.displaySmall,
                    color = scheme.onPrimaryContainer,
                )
            }
            Text(
                state.account?.email?.takeIf { it.isNotBlank() } ?: state.email.ifBlank { "登录后查看账户与余额" },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                MiniStat("冻结", money(state.account?.frozenBalance))
                MiniStat("累计充值", money(state.account?.totalRecharged))
            }
            Spacer(Modifier.height(HuiSpacing.xxs))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                Button(
                    onClick = onRecharge,
                    modifier = Modifier.weight(1f).heightIn(min = HuiSpacing.target),
                ) { Text("充值") }
                OutlinedButton(
                    onClick = onRefresh,
                    enabled = state.loggedIn && !state.busy,
                    modifier = Modifier.weight(1f).heightIn(min = HuiSpacing.target),
                ) { Text(if (state.busy) "刷新中…" else "刷新") }
                if (state.loggedIn) {
                    TextButton(onClick = onLogout, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("退出") }
                }
            }
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String) {
    HuiGlassSurface(cornerRadius = 8.dp) {
        Column(Modifier.padding(horizontal = HuiSpacing.sm, vertical = 6.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun LoginCard(state: XiaoliUiState, vm: XiaoliViewModel, onRegister: () -> Unit) {
    HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(HuiSpacing.md).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.sm)) {
            Column {
                Text("登录小栎账号", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                Text("没有账号可以先注册；登录后会自动读取分组、Key 与模型。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedTextField(
                value = state.email,
                onValueChange = vm::setEmail,
                label = { Text("邮箱") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.password,
                onValueChange = vm::setPassword,
                label = { Text("密码") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                Button(
                    onClick = { vm.login() },
                    enabled = state.email.isNotBlank() && state.password.isNotBlank() && !state.busy,
                    modifier = Modifier.weight(1f).heightIn(min = HuiSpacing.target),
                ) { Text(if (state.busy) "登录中…" else "登录") }
                OutlinedButton(onClick = onRegister, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("注册账号") }
            }
        }
    }
}

@Composable
private fun ImportCard(
    state: XiaoliUiState,
    onSelectGroup: (Long) -> Unit,
    onPickModel: () -> Unit,
    onImport: () -> Unit,
) {
    val sem = LocalHuiSemanticColors.current
    val group = state.groups.firstOrNull { it.id == state.selectedGroupId }
    val groupKey = group?.let { g -> state.keys.firstOrNull { it.groupId == g.id || it.groupName == g.name } }

    HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(HuiSpacing.md).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.sm)) {
            Column {
                Text("导入到 HUI", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                Text("选分组与模型，一键写入内置供应商。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            InfoLine("站点", "www.xiaoyue.homes")
            InfoLine("API 协议", "OpenAI Chat Completions（默认）")

            Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("分组", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (state.groups.isEmpty()) "暂无分组" else "已选 1 / ${state.groups.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.groups.isEmpty()) {
                    Text("登录后自动读取账号可用分组。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
                    ) {
                        for (g in state.groups) {
                            FilterChip(
                                selected = g.id == state.selectedGroupId,
                                onClick = { onSelectGroup(g.id) },
                                label = {
                                    Text(g.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 190.dp))
                                },
                                modifier = Modifier.heightIn(min = HuiSpacing.target),
                            )
                        }
                    }
                }
            }

            HuiGlassSurface(
                cornerRadius = 14.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(HuiSpacing.sm).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("模型", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        TextButton(
                            onClick = onPickModel,
                            enabled = state.models.isNotEmpty(),
                            modifier = Modifier.heightIn(min = HuiSpacing.target),
                        ) { Text(if (state.models.isEmpty()) "暂无模型" else "更换模型") }
                    }
                    Text(
                        state.selectedModel.ifBlank {
                            when {
                                groupKey == null -> "当前分组还没有 Key，导入时会自动创建并拉取模型"
                                state.models.isEmpty() -> "该分组已有 Key，点刷新或直接导入拉取模型"
                                else -> "从模型列表中选择一个模型"
                            }
                        },
                        style = HuiCodeTextStyle,
                        color = if (state.selectedModel.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        HuiBadge(
                            if (groupKey != null) "该分组已有 Key" else "导入时自动创建 Key",
                            if (groupKey != null) sem.success else sem.blocked,
                        )
                    }
                }
            }

            Button(
                onClick = onImport,
                enabled = state.selectedGroupId != null && !state.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = HuiSpacing.target),
            ) {
                Text(if (state.imported) "重新导入到内置小栎 API" else "一键导入到内置小栎 API")
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(72.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ProviderStatusCard(state: XiaoliUiState) {
    val sem = LocalHuiSemanticColors.current
    HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(HuiSpacing.md).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("内置供应商状态", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                HuiBadge(if (state.providerKeyPresent) "Key 已配置" else "Key 未配置", if (state.providerKeyPresent) sem.success else sem.blocked)
            }
            InfoLine("供应商", "小栎 API（xiaoli）")
            InfoLine("Base URL", XiaoliApi.BASE_URL)
            InfoLine("当前模型", state.providerModel)
            InfoLine("API 协议", "OpenAI Chat Completions")
        }
    }
}

@Composable
private fun ModelPickerDialog(models: List<String>, selected: String, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = HuiShapes.dialog,
        title = { Text("选择模型") },
        text = {
            if (models.isEmpty()) {
                Text("当前分组没有可用模型", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(models, key = { it }) { m ->
                        Row(
                            Modifier.fillMaxWidth().clip(HuiShapes.badge).clickable { onSelect(m) }
                                .padding(horizontal = HuiSpacing.xs, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = m == selected, onClick = null)
                            Spacer(Modifier.width(HuiSpacing.xs))
                            Text(m, style = HuiCodeTextStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("关闭") }
        },
    )
}

private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** 余额/充值金额统一显示两位小数，避免 11.95104178 这类长尾撑爆余额卡。 */
private fun money(raw: String?): String {
    if (raw.isNullOrBlank()) return "--"
    val d = raw.toDoubleOrNull() ?: return raw
    return String.format(Locale.US, "%.2f", d)
}
