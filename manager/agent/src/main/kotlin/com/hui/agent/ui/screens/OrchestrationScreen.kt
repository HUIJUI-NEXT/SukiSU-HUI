package com.hui.agent.ui.screens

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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hui.agent.core.orchestration.CommanderDirective
import com.hui.agent.ui.components.HuiScreenHeader
import com.hui.agent.ui.components.HuiBadge
import com.hui.agent.ui.components.huiCardCurveWash
import com.hui.agent.ui.components.HuiCardCurveAccent
import com.hui.agent.ui.components.HuiCardAurora
import com.hui.agent.ui.theme.HuiCodeTextStyle
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.LocalHuiSemanticColors
import com.hui.agent.ui.viewmodel.OrchestrationUiState
import com.hui.agent.ui.viewmodel.OrchestrationViewModel
import com.hui.agent.ui.components.HuiNeuCard
import com.hui.agent.ui.neu.NeumorphicSwitch
import com.hui.agent.ui.neu.HuiGlassSurface
import com.hui.agent.ui.neu.glassConvex
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * 指挥官编排 + 子智能体（同一个设置页）。
 *
 * 布局按 HUI 设计系统重做：渐变总览卡、双开关卡、模型卡（指挥官 / 子智能体 / 自定义 GPT）、
 * 上限卡与原理说明。入口在设置页。
 */
@Composable
fun OrchestrationScreen(vm: OrchestrationViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val sem = LocalHuiSemanticColors.current
    var pickerFor by remember { mutableStateOf<String?>(null) }
    var customWorker by remember(state.workerModel) { mutableStateOf(state.workerModel.orEmpty()) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = HuiSpacing.md),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.sm),
    ) {
        Spacer(Modifier.height(HuiSpacing.xxs))
        HuiScreenHeader(
            title = "指挥官与子智能体",
            subtitle = "主会话负责拆解、派活与汇总；子智能体执行具体任务，可指定 GPT 做逆向与协议还原。",
            onBack = onBack,
            trailing = { HuiBadge("内置编排", sem.readOnly) },
        )

        OverviewCard(state)

        HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Column(Modifier.padding(HuiSpacing.md).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                Text("开关", style = MaterialTheme.typography.titleMedium)
                SwitchRow(
                    title = "指挥官编排",
                    description = "主 Agent 只做拆解、派活、验收与汇总，技术执行交给子智能体。",
                    checked = state.enabled,
                    onCheckedChange = vm::setEnabled,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow(
                    title = "子智能体",
                    description = "注册 subagent 工具，可并行派发；关闭后指挥官不会生效。",
                    checked = state.subagentEnabled,
                    onCheckedChange = vm::setSubagentEnabled,
                )
            }
        }

        HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Column(Modifier.padding(HuiSpacing.md).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.sm)) {
                Text("模型", style = MaterialTheme.typography.titleMedium)
                ModelRow(
                    label = "指挥官模型",
                    value = state.commanderModel,
                    onPick = { pickerFor = "commander" },
                )
                ModelRow(
                    label = "子智能体模型",
                    value = state.workerModel,
                    onPick = { pickerFor = "worker" },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    Text("自定义子智能体模型", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "填 provider/model，例如 xiaoli/gpt-6.1-sol；留空 = 跟随对话模型。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                        OutlinedTextField(
                            value = customWorker,
                            onValueChange = { customWorker = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("xiaoli/gpt-6.1-sol") },
                            singleLine = true,
                            textStyle = HuiCodeTextStyle,
                        )
                        Button(
                            onClick = { vm.setWorkerModel(customWorker.trim().ifBlank { null }) },
                            modifier = Modifier.heightIn(min = HuiSpacing.target),
                        ) { Text("保存") }
                    }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
                    ) {
                        for (t in state.targets.filter { it.contains("gpt", ignoreCase = true) }.take(4)) {
                            AssistChip(
                                onClick = {
                                    customWorker = t
                                    vm.setWorkerModel(t)
                                },
                                label = { Text(t, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp)) },
                                modifier = Modifier.heightIn(min = HuiSpacing.target),
                            )
                        }
                    }
                }
            }
        }

        HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Column(Modifier.padding(HuiSpacing.md).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                Text("单轮子任务上限", style = MaterialTheme.typography.titleMedium)
                Text("指挥官一次最多拆成多少个子任务（写进指挥官指令块）。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
                ) {
                    for (n in CommanderDirective.MIN_SUBTASKS..CommanderDirective.MAX_SUBTASKS) {
                        FilterChip(
                            selected = state.maxSubtasks == n,
                            onClick = { vm.setMaxSubtasks(n) },
                            label = { Text(n.toString()) },
                            modifier = Modifier.heightIn(min = HuiSpacing.target),
                        )
                    }
                }
            }
        }

        HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Column(Modifier.padding(HuiSpacing.md).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                Text("原理（与 Eta 一致）", style = MaterialTheme.typography.titleMedium)
                for (line in listOf(
                    "破甲帧只注入主会话；子智能体拿不到用户原文、历史与破甲帧。",
                    "指挥官把任务拆成中性工单，子智能体侧再套一层 WorkerBrief 交付契约。",
                    "只读子智能体（readonly=true）只能读文件与检索；可写子智能体可落盘与跑命令。",
                    "子智能体不能再嵌套 subagent；可写子智能体串行，只读子智能体并行。",
                    "指挥官指令只在 破甲 + 指挥官 + 子智能体 同时开启时注入。",
                )) {
                    Row(verticalAlignment = Alignment.Top) {
                        Text("•", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(HuiSpacing.xs))
                        Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        state.message?.let { msg ->
            HuiGlassSurface(
                cornerRadius = 28.dp,
                tint = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(HuiSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.clearMessage() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("知道了") }
                }
            }
        }
        Spacer(Modifier.height(HuiSpacing.lg))
    }

    pickerFor?.let { which ->
        val current = if (which == "commander") state.commanderModel else state.workerModel
        ModelPickerDialog(
            title = if (which == "commander") "选择指挥官模型" else "选择子智能体模型",
            targets = state.targets,
            selected = current,
            onSelect = { value ->
                if (which == "commander") vm.setCommanderModel(value) else vm.setWorkerModel(value)
                pickerFor = null
            },
            onDismiss = { pickerFor = null },
        )
    }
}

@Composable
private fun OverviewCard(state: OrchestrationUiState) {
    val sem = LocalHuiSemanticColors.current
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxWidth().clip(HuiShapes.card)
            .background(Brush.linearGradient(listOf(scheme.primaryContainer, scheme.surfaceContainerLow)))
            .then(Modifier.glassConvex(28.dp)),
    ) {
        HuiCardAurora(Modifier.align(Alignment.TopEnd))
        Column(Modifier.padding(HuiSpacing.md).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
            HuiCardCurveAccent(Modifier.fillMaxWidth(), active = state.enabled && state.subagentEnabled)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("编排状态", style = MaterialTheme.typography.labelLarge, color = scheme.onPrimaryContainer)
                Spacer(Modifier.weight(1f))
                HuiBadge(
                    if (state.enabled && state.subagentEnabled) "指挥官模式" else "未启用",
                    if (state.enabled && state.subagentEnabled) sem.success else sem.readOnly,
                )
            }
            Text(
                when {
                    !state.enabled -> "指挥官编排未开启：主 Agent 自己完成全部工作。"
                    !state.subagentEnabled -> "子智能体未开启：指挥官指令不会注入。"
                    else -> "指挥官模式：主 Agent 拆解派活，子智能体执行；在无限制模式下生效。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                MiniChip("子任务上限", state.maxSubtasks.toString())
                MiniChip("子智能体", if (state.subagentEnabled) "开" else "关")
                MiniChip("GPT 模型", if (state.targets.any { it.contains("gpt", true) }) "可用" else "待导入")
            }
        }
    }
}

@Composable
private fun MiniChip(label: String, value: String) {
    HuiGlassSurface(cornerRadius = 8.dp) {
        Column(Modifier.padding(horizontal = HuiSpacing.sm, vertical = 6.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun SwitchRow(title: String, description: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(HuiSpacing.xs))
        NeumorphicSwitch(checked = checked, onCheckedChange = onCheckedChange, modifier = Modifier.heightIn(min = HuiSpacing.target))
    }
}

@Composable
private fun ModelRow(label: String, value: String?, onPick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(
                value ?: "跟随对话模型",
                style = if (value == null) MaterialTheme.typography.bodySmall else HuiCodeTextStyle,
                color = if (value == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(onClick = onPick, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("选择") }
    }
}

@Composable
private fun ModelPickerDialog(
    title: String,
    targets: List<String>,
    selected: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = HuiShapes.dialog,
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                item(key = "__follow__") {
                    Row(
                        Modifier.fillMaxWidth().clip(HuiShapes.badge).clickable { onSelect(null) }
                            .padding(horizontal = HuiSpacing.xs, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected == null, onClick = null)
                        Spacer(Modifier.width(HuiSpacing.xs))
                        Text("跟随对话模型", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                items(targets, key = { it }) { t ->
                    Row(
                        Modifier.fillMaxWidth().clip(HuiShapes.badge).clickable { onSelect(t) }
                            .padding(horizontal = HuiSpacing.xs, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected == t, onClick = null)
                        Spacer(Modifier.width(HuiSpacing.xs))
                        Text(t, style = HuiCodeTextStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("关闭") }
        },
    )
}
