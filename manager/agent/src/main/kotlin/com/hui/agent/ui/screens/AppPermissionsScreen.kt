package com.hui.agent.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hui.agent.permission.AppPermState
import com.hui.agent.permission.AppPermissionItem
import com.hui.agent.ui.components.HuiBadge
import com.hui.agent.ui.components.HuiGlyph
import com.hui.agent.ui.components.HuiGlyphKey
import com.hui.agent.ui.components.HuiNeuCard
import com.hui.agent.ui.components.HuiScreenHeader
import com.hui.agent.ui.components.huiCardCurveWash
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.LocalHuiSemanticColors
import com.hui.agent.ui.viewmodel.AppPermissionsViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * 权限管理：逐项列出「哪些还没开」，可申请的运行时权限直接弹系统授权框；
 * 特殊权限（所有文件 / 使用情况 / 电池优化 / 无障碍）跳到系统设置页。
 */
@Composable
fun AppPermissionsScreen(vm: AppPermissionsViewModel, onBack: () -> Unit, onGoPermissionSetup: () -> Unit = {}) {
    val state by vm.state.collectAsStateWithLifecycle()
    val sem = LocalHuiSemanticColors.current
    val colors = MaterialTheme.colorScheme

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.noteRequestFinished()
    }
    LaunchedEffect(Unit) { vm.refresh() }
    // 从系统设置页返回时自动刷新（特殊权限开关后状态立即更新）
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME) vm.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = HuiSpacing.md),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.sm),
    ) {
        Spacer(Modifier.height(HuiSpacing.xs))
        HuiScreenHeader(
            title = "权限管理",
            subtitle = "查看哪些权限还没开 · 运行时权限可一键申请",
            onBack = onBack,
            trailing = {
                TextButton(onClick = { vm.refresh() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("刷新") }
            },
        )

        // 概览
        HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card) {
            Column(Modifier.padding(HuiSpacing.sm).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("已开启 ${state.granted} / ${state.items.size} 项", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (state.missing == 0) "全部权限均已开启" else "还有 ${state.missing} 项未开启",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.missing == 0) sem.success.content else sem.blocked.content,
                        )
                    }
                    HuiBadge(
                        if (state.missing == 0) "全部就绪" else "缺 ${state.missing} 项",
                        if (state.missing == 0) sem.success else sem.blocked,
                    )
                }
                if (state.shizukuStatus.isNotBlank()) {
                    Text(
                        "Shizuku：${shizukuLabel(state.shizukuStatus)}（主执行通道 · 在「权限与初始化」里完成授权）",
                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                    )
                }
            }
        }

        // 运行时权限
        val runtime = state.items.filter { it.runtime.isNotEmpty() }
        val special = state.items.filter { it.runtime.isEmpty() }
        if (runtime.isNotEmpty()) {
            Text("运行时权限（可直接申请）", style = MaterialTheme.typography.titleSmall)
            for (item in runtime) PermRow(item, sem)
            val toRequest = vm.runtimePermissionsToRequest()
            val allGranted = runtime.all { it.state == AppPermState.GRANTED }
            if (!allGranted || toRequest.isNotEmpty()) {
                OutlinedButton(
                    onClick = { if (toRequest.isNotEmpty()) launcher.launch(toRequest) else vm.refresh() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = HuiSpacing.target),
                ) { Text(if (toRequest.isNotEmpty()) "一键申请未开启的权限（${toRequest.size} 项）" else "刷新状态") }
            }
        }

        // 特殊权限
        if (special.isNotEmpty()) {
            Text("特殊权限（需在系统设置里手动开启）", style = MaterialTheme.typography.titleSmall)
            for (item in special) PermRow(item, sem) {
                vm.openSettings(item.settingsAction, item.settingsData)
            }
        }

        state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = sem.blocked.content) }

        OutlinedButton(
            onClick = onGoPermissionSetup,
            modifier = Modifier.fillMaxWidth().heightIn(min = HuiSpacing.target),
        ) { Text("打开「权限与初始化」（Shizuku / 无障碍 / Root）") }
        Spacer(Modifier.height(HuiSpacing.lg))
    }
}

@Composable
private fun PermRow(
    item: AppPermissionItem,
    sem: com.hui.agent.ui.theme.HuiSemanticColors,
    onOpenSettings: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val ok = item.state == AppPermState.GRANTED
    HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card) {
        Column(Modifier.padding(HuiSpacing.sm).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HuiGlyph(
                    if (ok) HuiGlyphKey.Check else HuiGlyphKey.Shield,
                    Modifier.size(18.dp),
                    tint = if (ok) sem.success.content else sem.blocked.content,
                )
                Spacer(Modifier.width(HuiSpacing.xs))
                Text(item.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                HuiBadge(item.statusText, if (ok) sem.success else sem.blocked)
            }
            Text(item.description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            if (onOpenSettings != null) {
                TextButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.heightIn(min = HuiSpacing.target),
                ) { Text(if (ok) "去系统设置查看" else "去开启") }
            }
        }
    }
}

private fun shizukuLabel(s: String): String = when (s) {
    "AUTHORIZED" -> "已授权"
    "NOT_RUNNING" -> "服务未启动"
    "NOT_AUTHORIZED" -> "未授权"
    "NOT_INSTALLED" -> "未安装"
    else -> "不可用"
}
