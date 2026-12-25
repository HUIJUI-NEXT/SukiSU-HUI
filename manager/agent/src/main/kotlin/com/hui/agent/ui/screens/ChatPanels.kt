package com.hui.agent.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hui.agent.core.agent.BudgetSnapshot
import com.hui.agent.core.agent.Checkpoint
import com.hui.agent.core.agent.ProposalUi
import com.hui.agent.core.armor.HuiSessionMode
import com.hui.agent.ui.components.HuiBadge
import com.hui.agent.ui.components.HuiGlyph
import com.hui.agent.ui.components.HuiGlyphKey
import com.hui.agent.ui.theme.HuiCodeTextStyle
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.LocalHuiSemanticColors

@Composable
internal fun ChatAction(
    glyph: HuiGlyphKey,
    title: String,
    detail: String? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(36.dp).background(colors.primaryContainer, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            HuiGlyph(glyph, Modifier.size(20.dp), colors.onPrimaryContainer)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        HuiGlyph(HuiGlyphKey.Chevron, Modifier.size(18.dp), colors.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatActionsSheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onDismiss, modifier = Modifier.semantics { contentDescription = "关闭$title" }) { HuiGlyph(HuiGlyphKey.Close) }
            }
            content()
        }
    }
}

@Composable
internal fun ChatDetails(
    projectName: String,
    sessionTitle: String,
    ui: AgentHeaderUi,
    budget: BudgetSnapshot?,
    sessionMode: HuiSessionMode,
    stepCount: Int,
    onDismiss: () -> Unit,
    onMode: () -> Unit,
    onModels: () -> Unit,
    onBudget: () -> Unit,
    onSteps: () -> Unit,
    onEditor: () -> Unit,
    onTerminal: () -> Unit,
    onPermissions: () -> Unit,
    onProjects: () -> Unit,
) {
    ChatActionsSheet("对话与工具", onDismiss) {
        Text(sessionTitle, style = MaterialTheme.typography.titleSmall)
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            WorkIndicator(ui.status)
            Text("  ·  ${ui.turn} 轮  ·  ${ui.messageCount} 条消息", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val route = ui.route
        val model = if (route == null) "本次对话尚未调用模型" else buildString {
            append("${route.provider} / ${route.model}")
            if (route.degraded) append(" · 已降级")
            if (route.downgrades.isNotEmpty()) append("\n${route.downgrades.joinToString()}")
        }
        ChatAction(HuiGlyphKey.Models, "模型与路由", model, onModels)
        ChatAction(HuiGlyphKey.Settings, "会话模式", sessionMode.label, onMode)
        if (budget != null) {
            val usage = ui.lastUsage?.let { "上轮输入 ${it.inputTokens} · 输出 ${it.outputTokens} tokens\n" }.orEmpty()
            ChatAction(HuiGlyphKey.Clock, "用量与预算", usage + "${budget.tokens} tokens · ${budget.toolCalls} 次工具调用", onBudget)
        }
        ChatAction(HuiGlyphKey.Steps, "执行步骤", if (stepCount == 0) "还没有执行记录" else "本轮 $stepCount 步 · 查看工具参数与结果", onSteps)
        HorizontalDivider(Modifier.padding(vertical = 10.dp))
        ChatAction(HuiGlyphKey.Projects, "切换项目", projectName, onProjects)
        ChatAction(HuiGlyphKey.Code, "编辑器", onClick = onEditor)
        ChatAction(HuiGlyphKey.Terminal, "终端", onClick = onTerminal)
        ChatAction(HuiGlyphKey.Shield, "权限", onClick = onPermissions)
    }
}

@Composable
internal fun ChatModeDialog(current: HuiSessionMode, onChange: (HuiSessionMode) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, shape = HuiShapes.dialog, title = { Text("会话模式") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("按项目保存，下一次模型调用生效。更改模式不会代替工具审批。", style = MaterialTheme.typography.bodyMedium)
                for (mode in listOf(HuiSessionMode.NORMAL, HuiSessionMode.UNLIMITED)) {
                    val selected = mode == current
                    Row(
                        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = { onChange(mode) }).padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(mode.label, style = MaterialTheme.typography.titleSmall)
                            Text(if (mode == HuiSessionMode.NORMAL) "使用默认系统提示" else "使用项目内置的额外系统提示", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
internal fun ChatProposal(proposal: ProposalUi, onReject: () -> Unit, onReview: () -> Unit, modifier: Modifier = Modifier) {
    val sem = LocalHuiSemanticColors.current
    val colors = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth(), shape = HuiShapes.card, color = colors.surface) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("待确认提案", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                HuiBadge("未执行", sem.blocked)
            }
            Text("${proposal.toolName} · ${proposal.reason}", style = MaterialTheme.typography.bodyMedium)
            SelectionContainer {
                Text(proposal.argsJson, style = HuiCodeTextStyle,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 200.dp).background(colors.surfaceContainer, RoundedCornerShape(12.dp)).verticalScroll(rememberScrollState()).padding(12.dp))
            }
            Text("模型只返回了文本。转为工具调用后，仍需通过安全检查和相应的确认流程。", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Button(onClick = onReview, modifier = Modifier.fillMaxWidth()) { Text("转为工具调用") }
            OutlinedButton(onClick = onReject, modifier = Modifier.fillMaxWidth()) { Text("忽略并结束本轮") }
        }
    }
}

@Composable
internal fun ChatCheckpointDialog(cp: Checkpoint, canRestore: Boolean, onDismiss: () -> Unit, onRestore: () -> Unit, onBranch: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("第 ${cp.turn} 轮检查点") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(HuiSpacing.sm)) {
                Text("${cp.label} · ${cp.files.size} 个文件 · ${cp.messageCount} 条消息", style = MaterialTheme.typography.bodySmall)
                Text("恢复将还原工作区文件，并截断此后的对话事件。分支会创建独立工作区，原会话保持不变。")
                if (!canRestore) Text("请先结束当前任务再恢复。", color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = onBranch, modifier = Modifier.fillMaxWidth()) { Text("从此分支") }
                Button(onClick = onRestore, enabled = canRestore, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) { Text("确认恢复到此") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
internal fun ChatNotice(text: String, onDismiss: () -> Unit) {
    var expanded by remember(text) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).clickable { expanded = true }, maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        IconButton(onClick = onDismiss, modifier = Modifier.semantics { contentDescription = "关闭提示" }) { HuiGlyph(HuiGlyphKey.Close, Modifier.size(18.dp)) }
    }
    if (expanded) AlertDialog(
        onDismissRequest = { expanded = false },
        text = { SelectionContainer { Text(text, Modifier.verticalScroll(rememberScrollState())) } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("知道了") } },
    )
}
