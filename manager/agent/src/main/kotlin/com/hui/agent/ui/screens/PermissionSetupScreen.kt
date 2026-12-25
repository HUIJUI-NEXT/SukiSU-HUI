package com.hui.agent.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.hui.agent.AppContainer
import com.hui.agent.ui.components.HuiScreenHeader
import com.hui.agent.ui.components.HuiBadge
import com.hui.agent.ui.components.huiCardCurveWash
import com.hui.agent.ui.components.HuiLoadingSkeleton
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.LocalHuiSemanticColors
import com.hui.agent.ui.viewmodel.HuiViewModelFactory
import com.hui.agent.ui.viewmodel.PermissionViewModel
import com.hui.agent.ui.viewmodel.ProjectViewModel
import com.hui.agent.ui.components.HuiNeuCard
import com.hui.agent.ui.neu.NeumorphicSwitch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect

@Composable
fun PermissionSetupScreen(vm: PermissionViewModel, activity: android.app.Activity, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val sem = LocalHuiSemanticColors.current
    var rootConfirm by remember { mutableStateOf(false) }

    LifecycleResumeEffect(vm) { vm.refresh(); onPauseOrDispose { } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(HuiSpacing.md), verticalArrangement = Arrangement.spacedBy(HuiSpacing.sm)) {
        HuiScreenHeader(
            title = "权限与初始化",
            subtitle = "Shizuku 主执行 · 无障碍薄适配 · Root 可选增强",
            onBack = onBack,
            trailing = {
                TextButton(onClick = { vm.refresh() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("检测") }
            },
        )

        if (state.loading && state.matrix == null) {
            HuiLoadingSkeleton(6)
            return@Column
        }
        val matrix = state.matrix
        if (matrix != null) {
            HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card) {
                Column(Modifier.padding(HuiSpacing.sm).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    Text("能力矩阵", style = MaterialTheme.typography.titleSmall)
                    Row(Modifier.fillMaxWidth().horizontalScrollIfNeededP(), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                        HuiBadge("Shizuku: ${matrix.shizukuStatus}", if (matrix.shizukuStatus == "AUTHORIZED") sem.success else sem.blocked)
                        HuiBadge(if (matrix.accessibilityConnected) "无障碍已连接" else "无障碍未开启", if (matrix.accessibilityConnected) sem.success else sem.readOnly)
                        HuiBadge(if (matrix.rootAvailable) "检测到 su（可选）" else "无 Root（主路径）", sem.readOnly)
                    }
                    for (c in matrix.available) HuiBadge(c.name, sem.success)
                    for (d in matrix.degradations) Text("• $d", style = MaterialTheme.typography.bodySmall, color = sem.blocked.content)
                    Text("Shizuku 版本：${state.shizukuVersion}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        state.message?.let { msg ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(msg, style = MaterialTheme.typography.bodySmall, color = sem.blocked.content, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.clearMessage() }) { Text("知道了") }
            }
        }

        for (step in state.steps) {
            HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.padding(HuiSpacing.sm).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(step.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        val (label, pair) = when {
                            step.done -> "已完成" to sem.success
                            step.blocked -> "已阻塞" to sem.failed
                            else -> "待完成" to sem.blocked
                        }
                        HuiBadge(label, pair)
                    }
                    Text(step.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    step.blockReason?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = sem.failed.content) }
                    Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                        Button(
                            onClick = {
                                when (step.id) {
                                    "dev_options" -> vm.openDeveloperOptions()
                                    "wireless_debug" -> vm.openDeveloperOptions()
                                    "shizuku_install" -> vm.openShizukuApp()
                                    "shizuku_auth" -> vm.requestFrom(activity, 1001)
                                    "accessibility" -> vm.openAccessibilitySettings()
                                    else -> vm.refresh()
                                }
                            },
                            enabled = !step.done && !step.blocked,
                            modifier = Modifier.heightIn(min = HuiSpacing.target),
                        ) { Text(step.actionLabel) }
                    }
                }
            }
        }

        HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card) {
            Column(Modifier.padding(HuiSpacing.sm).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                Text("Root 增强（可选，默认关闭）", style = MaterialTheme.typography.titleSmall)
                Text("开启后额外注册 root_shell 工具（irreversible，需二次滑动确认）。Root 不是启动前提，关闭状态下所有编码任务照常由 Shizuku 主路径完成。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (state.rootAvailable) "检测到 su" else "未检测到 su", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    NeumorphicSwitch(checked = state.rootEnabled, onCheckedChange = { if (it) rootConfirm = true else vm.setRootEnabled(false) }, modifier = Modifier.heightIn(min = HuiSpacing.target))
                }
            }
        }
        Spacer(Modifier.height(HuiSpacing.lg))
    }

    if (rootConfirm) {
        AlertDialog(
            onDismissRequest = { rootConfirm = false },
            shape = HuiShapes.dialog,
            title = { Text("开启 Root 增强？") },
            text = { Text("这会注册一个不可逆的 root_shell 工具。每次调用都需要二次滑动确认并记录审计日志。") },
            confirmButton = { Button(onClick = { vm.setRootEnabled(true); rootConfirm = false }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("确认开启") } },
            dismissButton = { TextButton(onClick = { rootConfirm = false }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("取消") } },
        )
    }
}

@Composable
private fun Modifier.horizontalScrollIfNeededP(): Modifier = this.horizontalScroll(rememberScrollState())
