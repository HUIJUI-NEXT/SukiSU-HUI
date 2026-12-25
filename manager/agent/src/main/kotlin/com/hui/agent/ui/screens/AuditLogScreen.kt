package com.hui.agent.ui.screens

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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.hui.agent.core.model.protocol.SideEffect
import com.hui.agent.core.storage.AuditEntry
import com.hui.agent.ui.components.HuiScreenHeader
import com.hui.agent.ui.components.HuiBadge
import com.hui.agent.ui.components.huiCardCurveWash
import com.hui.agent.ui.components.HuiEmptyState
import com.hui.agent.ui.components.HuiErrorState
import com.hui.agent.ui.components.HuiIllustrationKind
import com.hui.agent.ui.components.HuiLoadingSkeleton
import com.hui.agent.ui.theme.HuiCodeTextStyle
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.LocalHuiSemanticColors
import com.hui.agent.ui.viewmodel.AuditViewModel
import com.hui.agent.ui.components.HuiNeuCard
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** 审计日志页：时间倒序、过滤、导出（脱敏）。Card 不使用实验性 onClick 重载，整行用 clickable。 */
@Composable
fun AuditLogScreen(vm: AuditViewModel, onBack: () -> Unit, onGoPermissions: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val sem = LocalHuiSemanticColors.current
    val clipboard = LocalClipboardManager.current
    var showExport by remember { mutableStateOf(false) }
    var exportText by remember { mutableStateOf<String?>(null) }
    var expandedSeq by remember { mutableStateOf<Int?>(null) }
    var queryInput by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { vm.refresh() }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = HuiSpacing.sm)) {
            HuiScreenHeader(
                title = "审计日志",
                subtitle = "模型路由 · 工具调用 · 确认 · 文件变更（已脱敏）",
                onBack = onBack,
                trailing = {
                    TextButton(onClick = { vm.refresh() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("刷新") }
                    TextButton(
                        onClick = {
                            exportText = vm.export()
                            showExport = true
                        },
                        modifier = Modifier.heightIn(min = HuiSpacing.target),
                    ) { Text("导出") }
                },
            )
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = HuiSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = queryInput,
                onValueChange = { queryInput = it; vm.setQuery(it) },
                modifier = Modifier.weight(1f),
                label = { Text("搜索动作/工具") },
                singleLine = true,
            )
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(horizontal = HuiSpacing.sm, vertical = HuiSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
        ) {
            FilterChip(selected = state.sideEffectFilter == null, onClick = { vm.setSideEffectFilter(null) }, label = { Text("全部") }, modifier = Modifier.heightIn(min = HuiSpacing.target))
            for (e in listOf(SideEffect.READ_ONLY, SideEffect.WORLD_MUTATING, SideEffect.IRREVERSIBLE)) {
                FilterChip(selected = state.sideEffectFilter == e, onClick = { vm.setSideEffectFilter(e) }, label = { Text(e.name) }, modifier = Modifier.heightIn(min = HuiSpacing.target))
            }
            FilterChip(
                selected = state.okFilter == false,
                onClick = { vm.setOkFilter(if (state.okFilter == false) null else false) },
                label = { Text("仅失败") },
                modifier = Modifier.heightIn(min = HuiSpacing.target),
            )
        }

        when {
            state.loading && state.entries.isEmpty() -> HuiLoadingSkeleton(8)
            state.error != null && state.entries.isEmpty() -> HuiErrorState(state.error ?: "", { vm.refresh() })
            state.entries.isEmpty() -> HuiEmptyState(
                title = "暂无审计记录",
                description = "模型路由、工具调用、确认、文件变更、命令执行都会记录在这里（已脱敏）。",
                kind = HuiIllustrationKind.AUDIT,
                actionLabel = "刷新记录",
                onAction = { vm.refresh() },
            )
            else -> LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = HuiSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
                contentPadding = PaddingValues(bottom = HuiSpacing.lg),
            ) {
                items(
                    items = state.entries,
                    key = { it.seq },
                    contentType = { "audit-row" },
                ) { e ->
                    AuditRow(e, expandedSeq == e.seq) { expandedSeq = if (expandedSeq == e.seq) null else e.seq }
                }
            }
        }
    }

    if (showExport) {
        val text = exportText ?: ""
        AlertDialog(
            onDismissRequest = { showExport = false; exportText = null; vm.clearExport() },
            shape = HuiShapes.dialog,
            title = { Text("导出审计日志（已脱敏）") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    if (text.isBlank()) {
                        Text("没有可导出日志：当前没有任何审计记录。", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Text("共 ${text.lines().size} 条记录，以下为末尾 4000 字符预览；复制得到完整 JSONL。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(HuiSpacing.xs))
                        Text(text.takeLast(4000), style = HuiCodeTextStyle)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (text.isNotBlank()) clipboard.setText(AnnotatedString(text))
                        showExport = false
                        exportText = null
                        vm.clearExport()
                    },
                    enabled = text.isNotBlank(),
                    modifier = Modifier.heightIn(min = HuiSpacing.target),
                ) { Text(if (text.isBlank()) "无可复制内容" else "复制 JSONL") }
            },
            dismissButton = {
                TextButton(onClick = { showExport = false; exportText = null; vm.clearExport() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("关闭") }
            },
        )
    }
}

@Composable
private fun AuditRow(e: AuditEntry, expanded: Boolean, onToggle: () -> Unit) {
    val sem = LocalHuiSemanticColors.current
    val sidePair = when (e.sideEffect) {
        "READ_ONLY", "PLANNING", "BOOKKEEPING" -> sem.readOnly
        "WORLD_MUTATING" -> sem.worldMutating
        "IRREVERSIBLE" -> sem.blocked
        else -> sem.readOnly
    }
    HuiNeuCard(
        modifier = Modifier.fillMaxWidth(),
        shape = HuiShapes.card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            Modifier.fillMaxWidth().clickable { onToggle() }.padding(HuiSpacing.sm).huiCardCurveWash(),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(e.ts.substringAfter('T').take(8), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(HuiSpacing.xs))
                Text(e.type, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                e.ok?.let { HuiBadge(if (it) "成功" else "失败", if (it) sem.success else sem.failed) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs), verticalAlignment = Alignment.CenterVertically) {
                e.tool?.let { HuiBadge(it, sem.readOnly) }
                e.sideEffect?.let { HuiBadge(it, sidePair) }
                e.durationMs?.let { Text("${it}ms", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (expanded) {
                for ((k, v) in e.detail) {
                    Text("$k: ${v.take(400)}", style = HuiCodeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
