package com.hui.agent.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.hui.agent.core.agent.BudgetSnapshot
import com.hui.agent.core.agent.CompactionReport
import com.hui.agent.core.agent.DroppedMessage
import com.hui.agent.core.agent.RouteInfo
import com.hui.agent.core.agent.StepUi
import com.hui.agent.core.agent.summarizeArgs
import com.hui.agent.core.workspace.RegressionOutcome
import com.hui.agent.core.workspace.RegressionState
import com.hui.agent.ui.theme.*
import kotlinx.coroutines.delay
import com.hui.agent.ui.components.HuiNeuCard
import com.hui.agent.ui.neu.HuiGlassSurface

// ============================================================================
// F2 · 预算环（token 用满 70% 橙、90% 红）+ 展开面板
// ============================================================================

@Composable
fun HuiBudgetRing(snapshot: BudgetSnapshot?, modifier: Modifier = Modifier) {
    if (snapshot == null) return
    val sem = LocalHuiSemanticColors.current
    val ratio = snapshot.ratio.coerceIn(0f, 1f)
    val color = when {
        snapshot.ratio >= 0.9f -> sem.failed.content
        snapshot.ratio >= 0.7f -> sem.worldMutating.content
        else -> MaterialTheme.colorScheme.primary
    }
    val animated by animateFloatAsState(ratio, tween(HuiMotion.FadeMs, easing = HuiMotion.Standard), label = "budgetRatio")
    val pct = (ratio * 100).toInt()
    Box(
        modifier.size(40.dp).semantics { contentDescription = "预算已用 $pct%，token ${snapshot.tokens}/${snapshot.limits.maxTotalTokens}" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 3.dp.toPx()
            val tl = Offset(stroke / 2, stroke / 2)
            val sz = Size(size.width - stroke, size.height - stroke)
            drawArc(color = color.copy(alpha = 0.22f), startAngle = 0f, sweepAngle = 360f, useCenter = false, topLeft = tl, size = sz, style = Stroke(stroke, cap = StrokeCap.Round))
            drawArc(color = color, startAngle = -90f, sweepAngle = 360f * animated, useCenter = false, topLeft = tl, size = sz, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Text("$pct", style = MaterialTheme.typography.labelSmall, color = color)
    }
}

/** F2 · 展开面板：token/工具调用/墙钟用量 + 每个工具调用次数、失败次数、耗时 Top3。 */
@Composable
fun HuiBudgetPanel(snapshot: BudgetSnapshot?, onClose: () -> Unit) {
    val s = snapshot ?: return
    val sem = LocalHuiSemanticColors.current
    AlertDialog(
        onDismissRequest = onClose,
        shape = HuiShapes.dialog,
        title = { Text("工具预算") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    HuiBadge("Token ${s.tokens}/${fmtLimit(s.limits.maxTotalTokens.toLong())}", if (s.tokenRatio >= 0.9f) sem.failed else if (s.tokenRatio >= 0.7f) sem.worldMutating else sem.readOnly)
                    HuiBadge("工具调用 ${s.toolCalls}/${fmtLimit(s.limits.maxToolCalls.toLong())}", if (s.toolCalls > s.limits.maxToolCalls) sem.failed else sem.readOnly)
                    HuiBadge("耗时 ${s.wallTimeMs}ms", if (s.wallTimeMs > s.limits.maxWallTimeMs) sem.failed else sem.readOnly)
                }
                Text("失败 ${s.totalFailures} · 被拦截 ${s.totalBlocked}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("耗时 Top3", style = MaterialTheme.typography.titleSmall)
                if (s.perTool.isEmpty()) {
                    Text("还没有工具调用。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                for (t in s.topTools(3)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(t.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Text("${t.calls} 次 · 失败 ${t.failures} · ${t.totalDurationMs}ms", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (s.breach != com.hui.agent.core.agent.BudgetBreach.NONE) {
                    Text("已超预算：${s.breach.name}", style = MaterialTheme.typography.bodySmall, color = sem.failed.content)
                }
            }
        },
        confirmButton = { Button(onClick = onClose, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("关闭") } },
    )
}

private fun fmtLimit(v: Long): String = if (v >= Long.MAX_VALUE / 2) "∞" else v.toString()

// ============================================================================
// F3 / A7 · 上下文压缩条（可折叠 + 点开看被丢弃消息全文）
// ============================================================================

@Composable
fun HuiCompactionBar(reports: List<CompactionReport>, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<DroppedMessage?>(null) }
    val totalDroppedTokens = reports.sumOf { it.droppedTokens }
    val totalDropped = reports.sumOf { it.droppedMessages.size }
    val dropped = reports.flatMap { it.droppedMessages }
    val keptToolGroups = reports.sumOf { it.atomicGroupsKept.size }
    val sem = LocalHuiSemanticColors.current

    // A7 · 出现时展开，被清空时收缩到 0 高度（300ms）
    AnimatedVisibility(
        visible = reports.isNotEmpty(),
        enter = expandVertically(tween(HuiMotion.ExpandMs, easing = HuiMotion.Standard)) + fadeIn(tween(HuiMotion.FadeMs, easing = HuiMotion.Standard)),
        exit = shrinkVertically(tween(HuiMotion.CompactionCollapseMs, easing = HuiMotion.Standard)) + fadeOut(tween(HuiMotion.FadeMs, easing = HuiMotion.Standard)),
    ) {
        HuiNeuCard(
            modifier.fillMaxWidth().padding(horizontal = HuiSpacing.md, vertical = HuiSpacing.xxs),
            shape = HuiShapes.card,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(Modifier.fillMaxWidth().huiCardCurveWash().animateContentSizeCompat()) {
                Row(
                    Modifier.fillMaxWidth().clickable { expanded = !expanded }
                        .padding(horizontal = HuiSpacing.sm, vertical = HuiSpacing.xs)
                        .semantics { contentDescription = "已压缩 $totalDroppedTokens tokens，丢弃 $totalDropped 条，点击${if (expanded) "收起" else "展开"}" },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("已压缩 $totalDroppedTokens tokens · 丢弃 $totalDropped 条 · 保留工具原子组 $keptToolGroups", style = MaterialTheme.typography.labelMedium, color = sem.readOnly.content, modifier = Modifier.weight(1f))
                    Text(if (expanded) "收起" else "展开", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (expanded) {
                    Column(Modifier.padding(horizontal = HuiSpacing.sm).padding(bottom = HuiSpacing.xs), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
                        for (r in reports) {
                            Text(
                                "第 ${r.beforeTokens} → ${r.afterTokens} tokens（丢弃 ${r.droppedMessages.size} 条，原子组保留 ${r.atomicGroupsKept.size} / 丢弃 ${r.atomicGroupsDropped.size}）",
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        for (d in dropped.take(30)) {
                            Row(
                                Modifier.fillMaxWidth().clickable { selected = d }
                                    .padding(vertical = HuiSpacing.xxs)
                                    .semantics { contentDescription = "被丢弃消息 ${d.index}，角色 ${d.role}，点击查看完整内容" },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                HuiBadge(d.role, sem.readOnly)
                                Spacer(Modifier.width(HuiSpacing.xs))
                                Text("#${d.index} ${d.preview}", style = HuiCodeTextStyle, maxLines = 1, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                                Text("${d.chars}字", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (dropped.size > 30) {
                            Text("…还有 ${dropped.size - 30} 条被丢弃消息（完整内容仅本地保留）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    selected?.let { d ->
        AlertDialog(
            onDismissRequest = { selected = null },
            shape = HuiShapes.dialog,
            title = { Text("被丢弃消息 #${d.index}（${d.role}）") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    Text("原因：${d.reason} · ${d.chars} 字符（本地保留原文）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SelectionContainer { Text(d.fullText.take(6000), style = HuiCodeTextStyle) }
                }
            },
            confirmButton = { Button(onClick = { selected = null }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("关闭") } },
        )
    }
}

@Composable
private fun Modifier.animateContentSizeCompat(): Modifier =
    this.animateContentSize(tween(HuiMotion.ExpandMs, easing = HuiMotion.Standard))

// ============================================================================
// A6 · 模型路由切换提示条（2.5s 滑入后自动淡出）
// ============================================================================

@Composable
fun HuiRouteSwitchToast(route: RouteInfo?, modifier: Modifier = Modifier) {
    var prev by remember { mutableStateOf<RouteInfo?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(route) {
        val cur = route ?: return@LaunchedEffect
        val old = prev
        if (old != null && (old.provider != cur.provider || old.model != cur.model)) {
            val reason = cur.downgrades.joinToString(",").ifEmpty { "fallback" }
            toast = "模型切换：${old.model} → ${cur.provider}/${cur.model}（原因：$reason）"
        }
        prev = cur
    }
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(HuiMotion.RouteToastMs.toLong())
            toast = null
        }
    }
    val text = toast
    AnimatedVisibility(
        visible = text != null,
        enter = slideInVertically(tween(HuiMotion.FadeMs, easing = HuiMotion.Standard)) { -it } +
            fadeIn(tween(HuiMotion.FadeMs, easing = HuiMotion.Standard)),
        exit = fadeOut(tween(HuiMotion.FadeMs, easing = HuiMotion.Standard)),
    ) {
        HuiGlassSurface(
            tint = MaterialTheme.colorScheme.inverseSurface,
            cornerRadius = 28.dp,
            modifier = modifier.fillMaxWidth().padding(horizontal = HuiSpacing.md, vertical = HuiSpacing.xxs),
        ) {
            Text(text ?: "", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.inverseOnSurface, modifier = Modifier.padding(HuiSpacing.sm))
        }
    }
}

// ============================================================================
// A8 · 回归测试徽章（心跳 + 闪色）
// ============================================================================

@Composable
fun HuiRegressionBadge(outcome: RegressionOutcome?, modifier: Modifier = Modifier) {
    val state = outcome?.state ?: RegressionState.IDLE
    if (state == RegressionState.IDLE) return
    val sem = LocalHuiSemanticColors.current
    val (label, pair) = when (state) {
        RegressionState.RUNNING -> "回归运行中" to sem.readOnly
        RegressionState.PASSED -> "回归通过" to sem.success
        RegressionState.NEW_FAILURES -> "新失败 ${outcome?.run?.newFailures ?: 0}" to sem.failed
        RegressionState.FIXING -> "修复中" to sem.blocked
        RegressionState.FIX_SUCCEEDED -> "修复成功" to sem.success
        RegressionState.FIX_FAILED -> "修复失败" to sem.failed
        RegressionState.NOT_APPLICABLE -> "回归不适用" to sem.readOnly
        RegressionState.IDLE -> "回归" to sem.readOnly
    }
    val reduced = LocalReduceMotion.current
    val heartbeat = !reduced && (state == RegressionState.RUNNING || state == RegressionState.FIXING)
    // A8 · 运行/修复中：心电图式脉冲 scaleY 1.0→1.1→1.0，每 900ms
    val pulse = if (heartbeat) rememberInfiniteTransition(label = "regressionHeartbeat").animateFloat(
        initialValue = 1.0f, targetValue = 1.1f,
        animationSpec = infiniteRepeatable(
            tween(HuiMotion.RegressionHeartbeatMs, easing = HuiMotion.Standard),
            RepeatMode.Reverse,
        ),
        label = "heartbeatScale",
    ) else null
    // 状态切换时闪一次（通过/修复成功闪绿，新失败/修复失败闪红）
    val flash = remember { Animatable(1f) }
    LaunchedEffect(state, reduced) {
        flash.snapTo(1f)
        if (reduced) return@LaunchedEffect
        when (state) {
            RegressionState.PASSED, RegressionState.FIX_SUCCEEDED, RegressionState.NEW_FAILURES, RegressionState.FIX_FAILED -> {
                flash.snapTo(0.35f)
                flash.animateTo(1f, tween(HuiMotion.ExpandMs, easing = HuiMotion.Standard))
            }
            else -> Unit
        }
    }
    Box(
        modifier.graphicsLayer {
            scaleY = pulse?.value ?: 1f
            alpha = flash.value
        }.semantics { contentDescription = "回归状态：$label" },
    ) {
        HuiBadge(label, pair)
    }
}

// ============================================================================
// F6 · Step 编辑模式 BottomSheet（长按 Step 节点触发）
// ============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HuiStepEditSheet(
    step: StepUi,
    onDismiss: () -> Unit,
    onRetryStep: () -> Unit,
    onSkipStep: () -> Unit,
    onCopyParams: () -> Unit,
    onInsertIntervention: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    var intervention by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, shape = HuiShapes.dialog) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(HuiSpacing.lg), verticalArrangement = Arrangement.spacedBy(HuiSpacing.sm)) {
            Text("Step ${step.index} · 编辑模式", style = MaterialTheme.typography.titleLarge)
            Text(step.label + " · 工具 " + (step.tools.joinToString(", ") { it.name }.ifEmpty { "无" }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                OutlinedButton(onClick = { onDismiss(); onRetryStep() }, modifier = Modifier.weight(1f).heightIn(min = HuiSpacing.target)) { Text("重试该步") }
                OutlinedButton(onClick = { onDismiss(); onSkipStep() }, modifier = Modifier.weight(1f).heightIn(min = HuiSpacing.target)) { Text("跳过该步") }
            }
            OutlinedButton(
                onClick = {
                    val text = step.tools.joinToString("\n") { "${it.name}(${it.argsSummary})" }.ifEmpty { step.label }
                    clipboard.setText(AnnotatedString(text))
                    onCopyParams()
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = HuiSpacing.target),
            ) { Text("复制该步参数") }
            OutlinedTextField(
                value = intervention, onValueChange = { intervention = it },
                label = { Text("人工干预：插入一条指令作为下一步输入") },
                modifier = Modifier.fillMaxWidth(), maxLines = 3,
            )
            Button(
                onClick = { if (intervention.isNotBlank()) { onInsertIntervention(intervention.trim()); onDismiss() } },
                enabled = intervention.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = HuiSpacing.target),
            ) { Text("插入人工干预") }
            Spacer(Modifier.height(HuiSpacing.sm))
        }
    }
}

// ============================================================================
// F6 · 步骤抽屉（屏幕左侧边缘右滑打开）
// ============================================================================

@Composable
fun HuiStepDrawer(
    visible: Boolean,
    steps: List<StepUi>,
    onDismiss: () -> Unit,
    onJump: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontallyCompat(),
        exit = fadeOut(tween(HuiMotion.FadeMs, easing = HuiMotion.Standard)),
        modifier = modifier,
    ) {
        HuiGlassSurface(
            cornerRadius = 28.dp,
            modifier = Modifier.width(260.dp).fillMaxHeight().padding(vertical = HuiSpacing.lg).semantics { contentDescription = "步骤抽屉" },
        ) {
            Column(Modifier.padding(HuiSpacing.sm), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("步骤抽屉", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("关闭") }
                }
                if (steps.isEmpty()) {
                    Text("还没有步骤。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
                        items(steps, key = { it.index }, contentType = { "drawer-step" }) { s ->
                            Row(
                                Modifier.fillMaxWidth().clickable { onJump(s.index) }
                                    .padding(vertical = HuiSpacing.xs)
                                    .semantics { contentDescription = "跳转到步骤 ${s.index}，${s.label}" },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("${s.index}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(HuiSpacing.xs))
                                Text(s.label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                Text("${s.tools.size} 工具", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun slideInHorizontallyCompat(): androidx.compose.animation.EnterTransition =
    androidx.compose.animation.slideInHorizontally(tween(HuiMotion.ExpandMs, easing = HuiMotion.Standard)) { -it }

/** F6 · 通用“确认要分支对话”小弹窗。 */
@Composable
fun HuiBranchDialog(title: String, detail: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = HuiShapes.dialog,
        title = { Text(title) },
        text = { Text(detail, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { Button(onClick = onConfirm, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("从此分支") } },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("取消") } },
    )
}
