package com.hui.agent.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hui.agent.AppContainer
import com.hui.agent.core.env.EnvProfile
import com.hui.agent.core.env.EnvProgress
import com.hui.agent.core.env.EnvStage
import com.hui.agent.core.env.EnvToolState
import com.hui.agent.ui.components.HuiScreenHeader
import com.hui.agent.ui.components.HuiBadge
import com.hui.agent.ui.components.huiCardCurveWash
import com.hui.agent.ui.components.HuiCardPulse
import com.hui.agent.ui.components.HuiCardCurveAccent
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.LocalHuiSemanticColors
import com.hui.agent.ui.viewmodel.EnvSetupViewModel
import com.hui.agent.ui.viewmodel.EnvUiState
import com.hui.agent.ui.viewmodel.HuiViewModelFactory
import com.hui.agent.ui.components.HuiNeuCard
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** EnvForge · 一键安装编码环境（rootfs + proot + 工具链）。 */
@Composable
fun EnvSetupScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onGoPermissions: () -> Unit,
    onOpenTerminal: () -> Unit,
) {
    val factory = remember { HuiViewModelFactory(container) }
    val vm: EnvSetupViewModel = viewModel(factory = factory)
    val state by vm.state.collectAsStateWithLifecycle()
    val sem = LocalHuiSemanticColors.current
    var showLog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.refresh() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = HuiSpacing.md)) {
        HuiScreenHeader(
            title = "编码环境",
            subtitle = "rootfs · proot · 工具链，一键安装",
            onBack = onBack,
            trailing = {
                TextButton(onClick = { vm.refresh() }, enabled = !state.running, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("检测") }
            },
        )

        // ---- 档位选择 ----------------------------------------------------------------------
        Text("选择档位（只需一次；已装步骤不会重复下载）", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(HuiSpacing.xs))
        for (p in listOf(EnvProfile.MINIMAL, EnvProfile.STANDARD, EnvProfile.FULL)) {
            val selected = state.profile == p
            HuiNeuCard(
                modifier = Modifier.fillMaxWidth().padding(vertical = HuiSpacing.xxs)
                    .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, HuiShapes.card) else Modifier)
                    .clickable(enabled = !state.running) { vm.selectProfile(p) }
                    .semantics { contentDescription = "档位 ${p.label}，约 ${p.approxMb}MB，${if (selected) "已选中" else "未选中"}" },
                shape = HuiShapes.card,
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column(Modifier.padding(HuiSpacing.sm).huiCardCurveWash()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        if (p == EnvProfile.STANDARD) HuiBadge("推荐", sem.success)
                        Spacer(Modifier.width(HuiSpacing.xs))
                        HuiBadge("约 ${p.approxMb}MB", sem.readOnly)
                    }
                    Text(p.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Text(state.manifestLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = HuiSpacing.xxs))
        state.manifestWarning?.let { w ->
            Text("⚠ $w", style = MaterialTheme.typography.labelMedium, color = sem.blocked.content)
        }

        // ---- 当前状态 ----------------------------------------------------------------------
        Spacer(Modifier.height(HuiSpacing.sm))
        val check = state.check
        HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Column(Modifier.padding(HuiSpacing.sm).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                Text("环境状态${if (state.checking) " · 检测中…" else ""}", style = MaterialTheme.typography.titleSmall)
                if (check == null) {
                    Text(if (state.checking) "正在检测 rootfs / proot / 工具…" else "尚未检测（点右上角「检测」）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                        HuiBadge(if (check.rootfsReady) "rootfs 就绪" else "rootfs 未安装", if (check.rootfsReady) sem.success else sem.blocked)
                        HuiBadge(check.prootVersion?.let { "proot ${it.take(28)}" } ?: if (check.prootReady) "proot 就绪" else "proot 未安装", if (check.prootReady) sem.success else sem.blocked)
                        HuiBadge("可用空间 ${check.freeBytes / (1024 * 1024)}MB", if (check.freeBytes > 64 * 1024 * 1024) sem.readOnly else sem.blocked)
                        HuiBadge(if (check.allRequiredOk) "环境完整" else "缺 ${check.missingRequired.size} 项", if (check.allRequiredOk) sem.success else sem.blocked)
                    }
                    // 工具徽章 2 列
                    for (row in check.tools.chunked(2)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                            for (t in row) ToolRow(t, Modifier.weight(1f))
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // ---- 安装进度 ----------------------------------------------------------------------
        Spacer(Modifier.height(HuiSpacing.sm))
        InstallCard(state, sem, onInstall = { vm.install() }, onRetry = { vm.retry() }, onCancel = { vm.cancel() },
            onLog = { showLog = !showLog }, showLog = showLog)

        // ---- 下一步 ------------------------------------------------------------------------
        if (state.installed && !state.running) {
            Row(Modifier.fillMaxWidth().padding(top = HuiSpacing.sm), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                Button(onClick = onOpenTerminal, modifier = Modifier.weight(1f).heightIn(min = HuiSpacing.target)) { Text("去终端验证") }
                OutlinedButton(onClick = onGoPermissions, modifier = Modifier.weight(1f).heightIn(min = HuiSpacing.target)) { Text("权限页") }
            }
            Text(
                "环境落盘：应用私有目录 hui/linux/（rootfs、proot、downloads）；终端 / 编码 Agent / TestRunner 现在即可使用。",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = HuiSpacing.xs),
            )
        }

        Text(
            "安装需要 Shizuku 已授权（无 Root 主路径）；下载支持断点续传，失败/取消后可点「重试」从断点继续。",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = HuiSpacing.md),
        )
        Spacer(Modifier.height(HuiSpacing.xl))
    }

    if (showLog) {
        val lines = state.progress.log
        AlertDialog(
            onDismissRequest = { showLog = false },
            shape = HuiShapes.dialog,
            title = { Text("安装日志（${lines.size}）") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    if (lines.isEmpty()) Text("暂无日志", style = MaterialTheme.typography.bodySmall)
                    for (l in lines.takeLast(120)) {
                        Text(l, style = com.hui.agent.ui.theme.HuiCodeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = { Button(onClick = { showLog = false }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("关闭") } },
        )
    }
}

@Composable
private fun ToolRow(t: EnvToolState, modifier: Modifier = Modifier) {
    val pair = if (t.installed) LocalHuiSemanticColors.current.success else if (t.error != null) LocalHuiSemanticColors.current.blocked else LocalHuiSemanticColors.current.readOnly
    Row(
        modifier.semantics { contentDescription = "工具 ${t.id}，${if (t.installed) "已安装 ${t.version ?: ""}" else "未安装 ${t.error ?: ""}"}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HuiBadge(if (t.installed) "${t.id} ✓" else "${t.id} ✗", pair)
        Spacer(Modifier.width(HuiSpacing.xxs))
        Text((t.version ?: t.error ?: "").take(28), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun InstallCard(
    state: EnvUiState,
    sem: com.hui.agent.ui.theme.HuiSemanticColors,
    onInstall: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onLog: () -> Unit,
    showLog: Boolean,
) {
    val p = state.progress
    HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(HuiSpacing.sm).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("安装", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (p.running) {
                    HuiCardPulse(active = true)
                    Spacer(Modifier.width(HuiSpacing.xs))
                }
                HuiBadge(stageLabel(p), stageColor(p, sem))
                Spacer(Modifier.width(HuiSpacing.xs))
                TextButton(onClick = onLog, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text(if (showLog) "收起日志" else "日志 ${p.log.size}") }
            }

            HuiCardCurveAccent(Modifier.fillMaxWidth(), active = p.running)

            if (p.running) {
                val frac = if (p.stage == EnvStage.DOWNLOADING_ROOTFS) p.fraction else if (p.stepCount > 0) p.stepIndex.toFloat() / p.stepCount else 0f
                LinearProgressIndicator(progress = { frac.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                Text("步骤 ${(p.stepIndex + 1).coerceAtMost(p.stepCount.coerceAtLeast(1))}/${p.stepCount.coerceAtLeast(1)} · ${p.stepLabel}", style = MaterialTheme.typography.labelMedium)
                if (p.totalBytes > 0) {
                    Text("${p.bytes / (1024 * 1024)}MB / ${p.totalBytes / (1024 * 1024)}MB", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            p.message?.let { m ->
                Text(m, style = MaterialTheme.typography.bodySmall, color = if (p.stage == EnvStage.DONE) sem.success.content else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            p.error?.let { e ->
                Text(e, style = MaterialTheme.typography.bodySmall, color = sem.failed.content)
            }
            if (p.canRetry && (p.error != null || p.stage == EnvStage.CANCELLED)) {
                // 需要重试时的引导
                when (p.stage) {
                    EnvStage.NEED_SPACE -> Text("提示：可在系统设置清理存储空间，或删掉不需要的文件后点「重试」。", style = MaterialTheme.typography.labelMedium, color = sem.blocked.content)
                    EnvStage.OFFLINE_DEGRADED -> Text("提示：连接网络后点「重试」，已下载部分会继续（不重下）。", style = MaterialTheme.typography.labelMedium, color = sem.blocked.content)
                    EnvStage.NO_SHELL -> Text("提示：先到「权限」页完成 Shizuku 激活与授权。", style = MaterialTheme.typography.labelMedium, color = sem.blocked.content)
                    else -> Unit
                }
            }
            if (p.freeBytes > 0 || p.requiredBytes > 0) {
                Text(
                    "可用 ${p.freeBytes / (1024 * 1024)}MB" + (if (p.requiredBytes > 0) " · 本次需要约 ${p.requiredBytes / (1024 * 1024)}MB" else ""),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs), verticalAlignment = Alignment.CenterVertically) {
                when {
                    p.running -> {
                        OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f).heightIn(min = HuiSpacing.target)) { Text("取消") }
                    }
                    p.stage == EnvStage.DONE || state.installed -> {
                        Button(onClick = onInstall, enabled = !state.running, modifier = Modifier.weight(1f).heightIn(min = HuiSpacing.target)) { Text("重新检测并补装") }
                    }
                    p.canRetry || p.stage == EnvStage.FAILED || p.stage == EnvStage.CANCELLED ||
                        p.stage == EnvStage.NEED_SPACE || p.stage == EnvStage.OFFLINE_DEGRADED || p.stage == EnvStage.NO_SHELL -> {
                        Button(onClick = onRetry, modifier = Modifier.weight(1f).heightIn(min = HuiSpacing.target)) { Text("重试") }
                    }
                    else -> {
                        Button(onClick = onInstall, enabled = !state.running, modifier = Modifier.weight(1f).heightIn(min = HuiSpacing.target)) {
                            Text("一键安装 ${state.profile.label}（约 ${state.profile.approxMb}MB）")
                        }
                    }
                }
            }
        }
    }
}

private fun stageLabel(p: EnvProgress): String = when (p.stage) {
    EnvStage.IDLE -> "未开始"
    EnvStage.CHECKING -> "检测中"
    EnvStage.NEED_SPACE -> "空间不足"
    EnvStage.DOWNLOADING_ROOTFS -> "下载 rootfs"
    EnvStage.VERIFYING_ROOTFS -> "校验 SHA256"
    EnvStage.EXTRACTING_ROOTFS -> "解压 rootfs"
    EnvStage.INSTALLING_PROOT -> "安装 proot"
    EnvStage.INSTALLING_TOOLS -> "安装工具"
    EnvStage.VERIFYING -> "验证环境"
    EnvStage.DONE -> "已完成"
    EnvStage.FAILED -> "失败"
    EnvStage.CANCELLED -> "已取消"
    EnvStage.OFFLINE_DEGRADED -> "离线降级"
    EnvStage.NO_SHELL -> "缺少 Shizuku"
}

private fun stageColor(p: EnvProgress, sem: com.hui.agent.ui.theme.HuiSemanticColors): com.hui.agent.ui.theme.SemanticColorPair = when (p.stage) {
    EnvStage.DONE -> sem.success
    EnvStage.FAILED -> sem.failed
    EnvStage.NEED_SPACE, EnvStage.OFFLINE_DEGRADED, EnvStage.NO_SHELL, EnvStage.CANCELLED -> sem.blocked
    EnvStage.IDLE -> sem.readOnly
    else -> sem.worldMutating
}
