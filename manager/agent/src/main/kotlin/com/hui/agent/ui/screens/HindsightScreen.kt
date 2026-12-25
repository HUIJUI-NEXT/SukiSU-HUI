package com.hui.agent.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.hui.agent.core.memory.MemoryItem
import com.hui.agent.core.memory.MemoryType
import com.hui.agent.core.memory.RecallHit
import com.hui.agent.core.storage.ProjectMeta
import com.hui.agent.ui.components.HuiScreenHeader
import com.hui.agent.ui.components.HuiBadge
import com.hui.agent.ui.components.HuiCardCurveAccent
import com.hui.agent.ui.components.HuiCardMemoryConstellation
import com.hui.agent.ui.components.HuiCardWaveDivider
import com.hui.agent.ui.components.HuiErrorState
import com.hui.agent.ui.components.HuiLoadingSkeleton
import com.hui.agent.ui.components.huiCardCurveWash
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.LocalHuiSemanticColors
import com.hui.agent.ui.viewmodel.HindsightViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.hui.agent.ui.components.HuiNeuCard
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Hindsight 记忆页（github.com/hindsightai/hindsight 的 Agent Memory 落地）：
 *  - 记忆库 hero（记忆星座 Canvas 装饰）
 *  - retain 表单：写一条记忆（world / experience / observation）
 *  - recall 查询：BM25 + 时间衰减召回
 *  - 最近记忆列表
 */
@Composable
fun HindsightScreen(vm: HindsightViewModel, project: ProjectMeta?, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val sem = LocalHuiSemanticColors.current
    var draft by remember { mutableStateOf("") }
    var draftType by remember { mutableStateOf(MemoryType.EXPERIENCE) }
    var remoteUrl by remember { mutableStateOf(vm.remoteUrl()) }

    LaunchedEffect(project?.id) { vm.attach(project) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(HuiSpacing.md),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.sm),
    ) {
        HuiScreenHeader(
            title = "Hindsight 记忆",
            subtitle = "github.com/hindsightai/hindsight 的 Agent Memory：retain / recall / reflect。本地 JSONL 引擎，离线可用；AgentLoop 每轮自动召回 top-K 记忆并在结束后写回摘要。",
            onBack = onBack,
            trailing = { TextButton(onClick = { vm.refresh() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("刷新") } },
        )

        HuiNeuCard(
            Modifier.fillMaxWidth(), shape = HuiShapes.card,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        ) {
            Row(Modifier.padding(HuiSpacing.sm).huiCardCurveWash(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
                    Text("记忆库 · ${state.projectName.ifBlank { "当前项目" }}", style = MaterialTheme.typography.titleMedium)
                    Text("${state.stats?.items ?: 0} 条记忆 · ${state.stats?.bytes ?: 0} B", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                        HuiBadge("world ${state.stats?.byType?.get(MemoryType.WORLD) ?: 0}", sem.readOnly)
                        HuiBadge("experience ${state.stats?.byType?.get(MemoryType.EXPERIENCE) ?: 0}", sem.success)
                        HuiBadge("observation ${state.stats?.byType?.get(MemoryType.OBSERVATION) ?: 0}", sem.blocked)
                    }
                }
                HuiCardMemoryConstellation()
            }
        }
        HuiCardCurveAccent(Modifier.fillMaxWidth(), active = (state.stats?.items ?: 0) > 0)

        // ---- 可选 Hindsight 服务地址 --------------------------------------------------------
        OutlinedTextField(
            value = remoteUrl, onValueChange = { remoteUrl = it },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Hindsight 服务地址（可选，留空=纯本地）") },
        )
        OutlinedButton(
            onClick = { vm.setRemoteUrl(remoteUrl) },
            modifier = Modifier.heightIn(min = HuiSpacing.target),
        ) { Text("保存服务地址") }

        // ---- recall -----------------------------------------------------------------------
        OutlinedTextField(
            value = state.query, onValueChange = vm::setQuery,
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("召回查询（recall）") },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
            Button(onClick = { vm.recall() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("召回") }
            OutlinedButton(onClick = { vm.clearRecall() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("清空结果") }
        }
        if (state.hits.isNotEmpty()) {
            Text("召回结果 · ${state.hits.size}", style = MaterialTheme.typography.titleSmall)
            for (h in state.hits) RecallHitCard(h)
        }

        HuiCardWaveDivider()

        // ---- retain -----------------------------------------------------------------------
        HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card) {
            Column(
                Modifier.padding(HuiSpacing.sm).huiCardCurveWash(),
                verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
            ) {
                Text("记住一条（retain）", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = draft, onValueChange = { draft = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("记忆内容") },
                    minLines = 2,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    for (t in MemoryType.values()) {
                        FilterChip(
                            selected = draftType == t,
                            onClick = { draftType = t },
                            label = { Text(t.wire()) },
                            modifier = Modifier.heightIn(min = HuiSpacing.target),
                        )
                    }
                }
                Button(
                    onClick = { vm.remember(draft, draftType) { draft = "" } },
                    modifier = Modifier.heightIn(min = HuiSpacing.target),
                ) { Text("写入记忆") }
            }
        }

        // ---- recent items -----------------------------------------------------------------
        Text("最近记忆", style = MaterialTheme.typography.titleSmall)
        when {
            state.loading -> HuiLoadingSkeleton(4)
            state.error != null -> HuiErrorState(state.error ?: "读取失败", onRetry = { vm.refresh() })
            state.items.isEmpty() -> HindsightEmptyState()
            else -> state.items.take(40).forEach { MemoryItemCard(it) }
        }
        state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Spacer(Modifier.height(HuiSpacing.lg))
    }
}

@Composable
private fun HindsightEmptyState() {
    Column(
        Modifier.fillMaxWidth().padding(vertical = HuiSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.sm),
    ) {
        HuiCardMemoryConstellation()
        Text("还没有 Hindsight 记忆", style = MaterialTheme.typography.titleSmall)
        Text(
            "对话结束后会自动写入一条摘要；也可以在上面的「记住一条」里手动 retain。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RecallHitCard(h: RecallHit) {
    val sem = LocalHuiSemanticColors.current
    HuiNeuCard(
        Modifier.fillMaxWidth(), shape = HuiShapes.card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(HuiSpacing.sm).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HuiBadge(h.item.type.wire(), typePair(h.item.type, sem))
                Spacer(Modifier.weight(1f))
                Text("score %.3f".format(h.score), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(h.item.content, style = MaterialTheme.typography.bodyMedium)
            if (h.matched.isNotEmpty()) {
                Text("命中：${h.matched.take(8).joinToString(" · ")}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MemoryItemCard(item: MemoryItem) {
    val sem = LocalHuiSemanticColors.current
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }
    HuiNeuCard(
        Modifier.fillMaxWidth(), shape = HuiShapes.card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(HuiSpacing.sm).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HuiBadge(item.type.wire(), typePair(item.type, sem))
                Spacer(Modifier.width(HuiSpacing.xs))
                Text(fmt.format(Date(item.timestampMs)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text(item.id, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(item.content, style = MaterialTheme.typography.bodyMedium)
            if (item.tags.isNotEmpty()) {
                Text("tags: ${item.tags.joinToString(", ")}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun typePair(type: MemoryType, sem: com.hui.agent.ui.theme.HuiSemanticColors) = when (type) {
    MemoryType.WORLD -> sem.readOnly
    MemoryType.EXPERIENCE -> sem.success
    MemoryType.OBSERVATION -> sem.blocked
}
