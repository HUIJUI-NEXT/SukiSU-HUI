package com.hui.agent.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.hui.agent.core.agent.*
import com.hui.agent.core.model.protocol.SideEffect
import com.hui.agent.core.model.router.ShadowPlan
import com.hui.agent.core.workspace.DiffHunk
import com.hui.agent.core.workspace.DiffLine
import com.hui.agent.ui.theme.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private fun fmtDuration(ms: Long?): String = when {
    ms == null -> "已用时…"
    ms < 1000 -> "${ms}ms"
    else -> String.format("%.1fs", ms / 1000.0)
}

private fun toolStatusText(phase: StepPhase): String = when (phase) {
    StepPhase.DONE -> "成功"
    StepPhase.FAILED -> "失败"
    StepPhase.THINKING -> "等待"
    StepPhase.ACTING -> "执行中"
    StepPhase.VERIFYING -> "验证中"
}

/** Standard 160ms fade for phase swaps; <= 400ms single interaction budget. */
private fun phaseTransition(reduced: Boolean): androidx.compose.animation.ContentTransform =
    if (reduced) EnterTransition.None togetherWith ExitTransition.None
    else fadeIn(tween(HuiMotion.FadeMs, easing = HuiMotion.Standard)) togetherWith
        fadeOut(tween(HuiMotion.FadeMs, easing = HuiMotion.Standard))

// ============================================================================
// A1 · Step 生命体征
// ============================================================================

/** A1 · THINKING/ACTING/VERIFYING 才呼吸；160ms 上 / 880ms 停留 / 160ms 下，alpha 0.40→0.85。 */
@Composable
private fun rememberBreathAlpha(active: Boolean): Float {
    if (!active || LocalReduceMotion.current) return 0.85f
    val t = rememberInfiniteTransition(label = "breath")
    val alpha by t.animateFloat(
        initialValue = 0.40f, targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = HuiMotion.BreathSegmentMs * 2 + HuiMotion.BreathHoldMs
                0.40f at 0
                0.85f at HuiMotion.BreathSegmentMs
                0.85f at HuiMotion.BreathSegmentMs + HuiMotion.BreathHoldMs
            },
            repeatMode = RepeatMode.Restart,
        ),
        label = "breathAlpha",
    )
    return alpha
}

/** A1 · ACTING：工具图标 1.2s 一圈。 */
@Composable
private fun rememberSpinAngle(active: Boolean): Float {
    if (!active || LocalReduceMotion.current) return 0f
    val t = rememberInfiniteTransition(label = "spin")
    val angle by t.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(HuiMotion.ToolSpinMs, easing = LinearEasing), RepeatMode.Restart),
        label = "spinAngle",
    )
    return angle
}

/** A1 · FAILED：该步水平抖动一次（±2dp，总 120ms），随后归零。 */
@Composable
private fun rememberShakeDp(trigger: Boolean): Float {
    if (LocalReduceMotion.current) return 0f
    val offset = remember { Animatable(0f) }
    LaunchedEffect(trigger) {
        if (trigger) {
            val seg = HuiMotion.ShakeMs / 3
            offset.snapTo(0f)
            offset.animateTo(HuiMotion.ShakeOffsetDp.toFloat(), tween(seg, easing = HuiMotion.Standard))
            offset.animateTo(-HuiMotion.ShakeOffsetDp.toFloat(), tween(seg, easing = HuiMotion.Standard))
            offset.animateTo(0f, tween(seg, easing = HuiMotion.Standard))
        } else {
            offset.snapTo(0f)
        }
    }
    return offset.value
}

// ============================================================================
// A2 · 工具调用状态条
// ============================================================================

private fun toolBarColor(effect: SideEffect, sem: HuiSemanticColors): Color = when (effect) {
    SideEffect.READ_ONLY, SideEffect.PLANNING, SideEffect.BOOKKEEPING -> sem.readOnly.content
    SideEffect.WORLD_MUTATING -> sem.worldMutating.content
    SideEffect.IRREVERSIBLE -> sem.failed.content
}

/** A2 · 执行中 0.6↔1.0、800ms 脉冲；失败时闪红 3 次；其余实色。 */
@Composable
private fun rememberToolBarAlpha(phase: StepPhase): Float {
    if (LocalReduceMotion.current) return 1f
    return when (phase) {
        StepPhase.ACTING -> {
            val t = rememberInfiniteTransition(label = "toolBar")
            val a by t.animateFloat(
                initialValue = 0.6f, targetValue = 1.0f,
                animationSpec = infiniteRepeatable(tween(HuiMotion.ToolBarPulseMs, easing = HuiMotion.Standard), RepeatMode.Reverse),
                label = "toolBarAlpha",
            )
            a
        }
        StepPhase.FAILED -> {
            val a = remember { Animatable(1f) }
            LaunchedEffect(Unit) {
                repeat(HuiMotion.FailureFlashes) {
                    a.animateTo(0.25f, tween(HuiMotion.BadgePlaceMs, easing = HuiMotion.Standard))
                    a.animateTo(1f, tween(HuiMotion.BadgePlaceMs, easing = HuiMotion.Standard))
                }
            }
            a.value
        }
        else -> 1f
    }
}

/**
 * 内嵌工具卡。
 * @param shadowPlans F4 影子模型给出的“会调用的工具”，仅展示、不执行
 * @param onRerun F6 长按菜单“重新运行”（默认回落到 onRetry）
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
fun HuiToolCard(
    card: ToolCardUi,
    onToggle: () -> Unit = {},
    onRetry: () -> Unit = {},
    shadowPlans: List<ShadowPlan> = emptyList(),
    onRerun: (() -> Unit)? = null,
) {
    val sem = LocalHuiSemanticColors.current
    val statusColor = when (card.phase) {
        StepPhase.DONE -> sem.success.content
        StepPhase.FAILED -> sem.failed.content
        else -> MaterialTheme.colorScheme.primary
    }
    val statusText = toolStatusText(card.phase)
    val cd = "工具 ${card.name}，${statusText}，副作用${sideEffectLabel(card.sideEffect)}，耗时${fmtDuration(card.durationMs)}"
    val barColor = toolBarColor(card.sideEffect, sem)
    val barAlpha = rememberToolBarAlpha(card.phase)
    val spin = rememberSpinAngle(card.phase == StepPhase.ACTING)
    val reduced = LocalReduceMotion.current

    var menuOpen by remember { mutableStateOf(false) }
    var shadowOpen by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val rerun = onRerun ?: onRetry
    val orbit = LocalOrbitPalette.current

    Column(
        modifier = Modifier.fillMaxWidth().orbitSurface(OrbitSurface.Soft, 18.dp, glow = card.phase == StepPhase.ACTING)
            .semantics { contentDescription = cd }
            .pointerInput(card.callId) {
                detectTapGestures(onLongPress = { menuOpen = true })
            },
    ) {
        Box(Modifier.padding(start = 12.dp, top = 9.dp, end = 12.dp).width(42.dp).height(3.dp)
            .clip(CircleShape).background(barColor.copy(alpha = barAlpha)))
        Column(Modifier.fillMaxWidth().padding(horizontal = HuiSpacing.sm), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AnimatedContent(targetState = card.phase, transitionSpec = { phaseTransition(reduced) }, label = "toolPhaseIcon") { phase ->
                        Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(
                            when (phase) {
                                StepPhase.DONE -> sem.success.container
                                StepPhase.FAILED -> sem.failed.container
                                else -> orbit.indigoSoft
                            }
                        ), contentAlignment = Alignment.Center) {
                            Text(when (phase) {
                                StepPhase.DONE -> "✓"; StepPhase.FAILED -> "✕"; StepPhase.THINKING -> "◌"; else -> "◐"
                            }, color = statusColor, style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.graphicsLayer { rotationZ = if (phase == StepPhase.ACTING) spin else 0f })
                        }
                    }
                    Spacer(Modifier.width(HuiSpacing.xs))
                    Text(card.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 2)
                    Box {
                        IconButton(onClick = { menuOpen = true }, modifier = Modifier.semantics { contentDescription = "工具操作" }) {
                            HuiGlyph(HuiGlyphKey.More)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text("查看参数和结果摘要") }, onClick = {
                                menuOpen = false
                                if (!card.expanded) onToggle()
                            })
                            DropdownMenuItem(text = { Text("复制工具调用摘要") }, onClick = {
                                menuOpen = false
                                clipboard.setText(AnnotatedString("${card.name}(${card.argsSummary})"))
                            })
                            if (card.sideEffect != SideEffect.IRREVERSIBLE) {
                                DropdownMenuItem(text = { Text("重试上次任务") }, onClick = { menuOpen = false; rerun() })
                            }
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    HuiSideEffectBadge(card.sideEffect)
                    AnimatedContent(targetState = card.phase, transitionSpec = { phaseTransition(reduced) }, label = "toolPhaseBadge") { phase ->
                        HuiBadge(
                            toolStatusText(phase),
                            if (phase == StepPhase.FAILED) sem.failed else if (phase == StepPhase.DONE) sem.success else sem.readOnly,
                        )
                    }
                    Text(fmtDuration(card.durationMs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!card.expanded) Text(card.argsSummary, style = HuiCodeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (card.phase == StepPhase.FAILED) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(card.resultSummary ?: "执行失败", style = MaterialTheme.typography.bodySmall, color = sem.failed.content, modifier = Modifier.weight(1f).padding(vertical = HuiSpacing.xs))
                        if (card.canRetry) TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("重试") }
                    }
                }
                FlowRow {
                    TextButton(onClick = onToggle, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text(if (card.expanded) "收起详情" else "参数与结果") }
                    if (shadowPlans.isNotEmpty()) {
                        TextButton(onClick = { shadowOpen = !shadowOpen }, modifier = Modifier.heightIn(min = HuiSpacing.target)) {
                            Text(if (shadowOpen) "收起影子" else "影子方案")
                        }
                    }
                }
                AnimatedVisibility(
                    visible = card.expanded,
                    enter = if (reduced) EnterTransition.None else fadeIn(tween(HuiMotion.FadeMs, easing = HuiMotion.Standard)),
                    exit = if (reduced) ExitTransition.None else fadeOut(tween(HuiMotion.FadeMs, easing = HuiMotion.Standard)),
                ) {
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
                            Text("参数摘要：${card.argsSummary}", style = HuiCodeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (!card.resultSummary.isNullOrBlank()) {
                                Text("结果摘要：${card.resultSummary}", style = HuiCodeTextStyle, color = if (card.ok == false) sem.failed.content else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
                // F4 · 影子模型方案（只展示，绝不作为工具执行）
                AnimatedVisibility(
                    visible = shadowOpen && shadowPlans.isNotEmpty(),
                    enter = if (reduced) EnterTransition.None else fadeIn(tween(HuiMotion.FadeMs, easing = HuiMotion.Standard)),
                    exit = if (reduced) ExitTransition.None else fadeOut(tween(HuiMotion.FadeMs, easing = HuiMotion.Standard)),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
                        for (p in shadowPlans) {
                            Text("· ${p.summary}", style = HuiCodeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("影子方案不会被执行，也不计入预算。", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
    }
}

private fun sideEffectLabel(e: SideEffect) = when (e) {
    SideEffect.READ_ONLY -> "只读"
    SideEffect.PLANNING -> "规划"
    SideEffect.BOOKKEEPING -> "记录"
    SideEffect.WORLD_MUTATING -> "写操作"
    SideEffect.IRREVERSIBLE -> "不可逆"
}

/**
 * Step 时间线。
 * @param dense F6 双指缩放后的紧凑模式：每步一行（false 时每步一张卡）
 * @param shadowPlans F4 影子方案，传给每张工具卡
 * @param onStepLongPress F6 长按 Step 节点 → 父级弹出编辑模式（重试/跳过/复制参数/插入干预）
 */
@Composable
fun HuiStepTimeline(
    steps: List<StepUi>,
    onToggleStep: (Int) -> Unit = {},
    onToggleTool: (String) -> Unit = {},
    onRetryTool: (String) -> Unit = {},
    dense: Boolean = false,
    shadowPlans: List<ShadowPlan> = emptyList(),
    onStepLongPress: (Int) -> Unit = {},
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
        for (step in steps) {
            StepRow(
                step = step,
                dense = dense,
                shadowPlans = shadowPlans,
                onToggleStep = onToggleStep,
                onToggleTool = onToggleTool,
                onRetryTool = onRetryTool,
                onStepLongPress = onStepLongPress,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StepRow(
    step: StepUi,
    dense: Boolean,
    shadowPlans: List<ShadowPlan>,
    onToggleStep: (Int) -> Unit,
    onToggleTool: (String) -> Unit,
    onRetryTool: (String) -> Unit,
    onStepLongPress: (Int) -> Unit,
) {
    val sem = LocalHuiSemanticColors.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val reduced = LocalReduceMotion.current
    val active = step.phase == StepPhase.THINKING || step.phase == StepPhase.ACTING || step.phase == StepPhase.VERIFYING
    val breath = rememberBreathAlpha(active)
    val spin = rememberSpinAngle(step.phase == StepPhase.ACTING)
    val shakeDp = rememberShakeDp(step.phase == StepPhase.FAILED)
    var pressed by remember { mutableStateOf(false) }
    val density = LocalDensity.current

    Row(
        Modifier.fillMaxWidth()
            .offset { IntOffset(with(density) { shakeDp.dp.roundToPx() }, 0) }
            .semantics { contentDescription = "步骤 ${step.index}，${step.label}" },
    ) {
        Column(Modifier.width(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // F6 · 长按节点进入编辑模式；按下时节点放大 1.05x 作为视觉反馈
            Box(
                Modifier.size(28.dp).graphicsLayer {
                    val s = if (pressed && !reduced) 1.05f else 1f
                    scaleX = s; scaleY = s
                }.pointerInput(step.index) {
                    detectTapGestures(
                        onPress = {
                            pressed = true
                            tryAwaitRelease()
                            pressed = false
                        },
                        onLongPress = { onStepLongPress(step.index) },
                    )
                },
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(targetState = step.phase, transitionSpec = { phaseTransition(reduced) }, label = "stepPhaseDot") { phase ->
                    when (phase) {
                        StepPhase.ACTING -> {
                            // A1 · ACTING：旋转弧（1.2s 一圈）
                            Canvas(Modifier.size(16.dp)) {
                                val sw = 2.dp.toPx()
                                rotate(spin) {
                                    drawArc(
                                        color = primaryColor,
                                        startAngle = 0f, sweepAngle = 270f, useCenter = false,
                                        topLeft = Offset(sw / 2, sw / 2),
                                        size = Size(size.width - sw, size.height - sw),
                                        style = Stroke(width = sw, cap = StrokeCap.Round),
                                    )
                                }
                            }
                        }
                            StepPhase.VERIFYING -> {
                                Canvas(Modifier.size(16.dp)) {
                                    val s = 11.dp.toPx()
                                    rotate(45f) {
                                        drawRect(primaryColor, topLeft = Offset((size.width - s) / 2, (size.height - s) / 2), size = Size(s, s), style = Stroke(1.7.dp.toPx()))
                                    }
                                }
                        }
                        else -> {
                            Box(
                                Modifier.size(16.dp).border(
                                    2.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = if (active) breath else 0f),
                                    HuiShapes.full,
                                ),
                                contentAlignment = Alignment.Center,
                            ) {
                                val dotColor = when (phase) {
                                    StepPhase.DONE -> sem.success.content
                                    StepPhase.FAILED -> sem.failed.content
                                    else -> MaterialTheme.colorScheme.primary
                                }
                                val size by androidx.compose.animation.core.animateDpAsState(if (phase == StepPhase.ACTING) 9.dp else 6.dp, label = "atomicStep")
                                if (phase == StepPhase.DONE || phase == StepPhase.FAILED) {
                                    Text(if (phase == StepPhase.DONE) "✓" else "✕", color = dotColor, style = MaterialTheme.typography.labelMedium)
                                } else Box(Modifier.size(size).clip(HuiShapes.full).background(dotColor.copy(alpha = if (phase == StepPhase.THINKING) .45f else 1f)))
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(HuiSpacing.xs))
        Column(Modifier.weight(1f)) {
            Row(
                Modifier.fillMaxWidth().combinedClickable(
                    onLongClickLabel = "步骤操作", onLongClick = { onStepLongPress(step.index) },
                    onClick = { if (step.tools.isEmpty()) onStepLongPress(step.index) else onToggleStep(step.index) },
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("步骤 ${step.index} · ${step.label}", style = MaterialTheme.typography.titleSmall,
                        color = if (step.phase == StepPhase.FAILED) sem.failed.content else MaterialTheme.colorScheme.onSurface)
                    if (!dense && step.tools.isNotEmpty()) {
                        Text(step.tools.joinToString(" · ") { it.name }, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (step.tools.isNotEmpty()) {
                    Text("${step.tools.size} 工具", style = MaterialTheme.typography.labelMedium, color = primaryColor)
                    HuiGlyph(if (step.expanded) HuiGlyphKey.Down else HuiGlyphKey.Chevron, Modifier.size(18.dp), primaryColor)
                }
                IconButton(onClick = { onStepLongPress(step.index) }, modifier = Modifier.semantics { contentDescription = "步骤 ${step.index} 操作" }) { HuiGlyph(HuiGlyphKey.More) }
            }
            if (step.expanded && step.tools.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    for (tool in step.tools) {
                        HuiToolCard(
                            card = tool,
                            onToggle = { onToggleTool(tool.callId) },
                            onRetry = { onRetryTool(tool.callId) },
                            shadowPlans = shadowPlans,
                        )
                    }
                }
            }
        }
    }
}

/** Bottom sheet confirming a side-effecting tool. Irreversible requires a slide gesture (A4). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HuiConfirmationSheet(
    request: ConfirmationUi,
    onApprove: () -> Unit,
    onReject: () -> Unit,
    onDryRun: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sem = LocalHuiSemanticColors.current
    val haptics = rememberHuiHaptics()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, shape = HuiShapes.dialog) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(HuiSpacing.md), verticalArrangement = Arrangement.spacedBy(HuiSpacing.sm)) {
            Text("需要确认", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs), verticalAlignment = Alignment.CenterVertically) {
                Text(request.toolName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                HuiSideEffectBadge(request.sideEffect)
            }
            Text(request.reason, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("影响范围：${request.scope}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                if (request.reversible) "可逆：执行前会自动快照，可回滚该 Step" else "不可逆：此操作无法通过快照回滚",
                style = MaterialTheme.typography.bodySmall,
                color = if (request.reversible) sem.readOnly.content else sem.blocked.content,
            )
            var expanded by remember(request.requestId) { mutableStateOf(false) }
            SelectionContainer {
                Text(if (expanded) request.argsJson else request.argsJson.take(1200), style = HuiCodeTextStyle, modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, HuiShapes.card).padding(HuiSpacing.sm))
            }
            if (request.argsJson.length > 1200) {
                TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起参数" else "显示完整参数（${request.argsJson.length} 字符）") }
            }
            if (request.sideEffect == SideEffect.IRREVERSIBLE) {
                SlideToConfirm(
                    label = "滑动确认不可逆操作",
                    onBounce = { haptics(HuiHapticEvent.SLIDE_BOUNCE) },
                    onConfirmed = {
                        haptics(HuiHapticEvent.IRREVERSIBLE_CONFIRM)
                        onApprove()
                    },
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                OutlinedButton(onClick = onReject, modifier = Modifier.weight(1f).heightIn(min = HuiSpacing.target)) { Text("拒绝") }
                OutlinedButton(onClick = onDryRun, modifier = Modifier.weight(1f).heightIn(min = HuiSpacing.target)) { Text("干跑") }
                if (request.sideEffect != SideEffect.IRREVERSIBLE) {
                    Button(onClick = { haptics(HuiHapticEvent.WRITE_CONFIRM); onApprove() }, modifier = Modifier.weight(1f).heightIn(min = HuiSpacing.target)) { Text("确认") }
                }
            }
            Spacer(Modifier.height(HuiSpacing.sm))
        }
    }
}

/**
 * A4 · 滑动确认：右滑超过 75% 才通过；不到 75% 弹回并触发一次轻震（onBounce）；通过时由调用方触发强震。
 */
@Composable
fun SlideToConfirm(
    label: String,
    onBounce: () -> Unit = {},
    onConfirmed: () -> Unit,
) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val knobColor = MaterialTheme.colorScheme.primary
    var progress by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    var widthPx by remember { mutableStateOf(1f) }
    val reduced = LocalReduceMotion.current
    val confirm by rememberUpdatedState(onConfirmed)
    val bounce by rememberUpdatedState(onBounce)
    var returning by remember { mutableStateOf<Job?>(null) }
    fun reset() {
        bounce()
        if (reduced) progress = 0f
        else returning = scope.launch { animate(progress, 0f, animationSpec = tween(HuiMotion.ExpandMs, easing = HuiMotion.Standard)) { value, _ -> progress = value } }
    }
    Box(
        Modifier.fillMaxWidth().height(56.dp).clip(HuiShapes.card).background(trackColor)
            .onSizeChanged { widthPx = it.width.toFloat() }
            .semantics { contentDescription = "$label，向右滑动到底确认" }
            .pointerInput(reduced) {
                detectHorizontalDragGestures(
                    onDragStart = { returning?.cancel(); progress = 0f },
                    onDragEnd = {
                        if (progress > 0.75f) {
                            progress = 1f
                            confirm()
                        } else reset()
                    },
                    onDragCancel = { reset() },
                ) { change, drag ->
                    change.consume()
                    // 使用本次手势的实测宽度，不能在首次布局前缓存 1px 的轨道。
                    val travel = size.width - 48.dp.toPx()
                    if (travel > 0f) progress = (progress + drag / travel).coerceIn(0f, 1f)
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.Center).padding(start = 56.dp, end = 12.dp))
        Box(
            Modifier.offset { IntOffset(((widthPx - 48.dp.toPx()) * progress).toInt(), 0) }
                .size(48.dp).padding(4.dp).clip(HuiShapes.full).background(knobColor),
            contentAlignment = Alignment.Center,
        ) { Text("→", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold) }
    }
}

/** A3 · Diff 块卡片 200ms 揭示（fadeIn + slideInVertically 8dp）。 */
@Composable
fun DiffChunkCard(
    filePath: String,
    hunk: DiffHunk,
    hunkIndex: Int,
    hunkCount: Int,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ext = LocalHuiColors.current
    var expanded by remember { mutableStateOf(false) }
    val lines = remember(hunk, expanded) { if (expanded) hunk.lines else collapseContext(hunk.lines, 3) }
    val added = hunk.lines.count { it.kind == '+' }
    val removed = hunk.lines.count { it.kind == '-' }
    val reveal = remember { MutableTransitionState(false).apply { targetState = true } }
    val revealPx = with(LocalDensity.current) { HuiMotion.HunkRevealOffsetDp.dp.roundToPx() }
    AnimatedVisibility(
        visibleState = reveal,
        enter = fadeIn(tween(HuiMotion.HunkRevealMs, easing = HuiMotion.Standard)) +
            slideInVertically(tween(HuiMotion.HunkRevealMs, easing = HuiMotion.Standard)) { revealPx },
    ) {
        HuiNeuCard(modifier.fillMaxWidth(), shape = HuiShapes.card, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Column(Modifier.padding(HuiSpacing.sm).huiCardCurveWash().animateContentSize()) {
                Text("$filePath · 块 ${hunkIndex + 1}/$hunkCount", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(HuiSpacing.xxs))
                Text("新增 $added 行 / 删除 $removed 行", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(HuiSpacing.xs))
                val scroll = rememberScrollState()
                Column(Modifier.fillMaxWidth().horizontalScroll(scroll)) {
                    for (l in lines) DiffLineRow(l, ext)
                }
                if (hunk.lines.size > lines.size || expanded) {
                    TextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = HuiSpacing.target)) {
                        Text(if (expanded) "收起上下文" else "展开上下文")
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    OutlinedButton(onClick = onReject, modifier = Modifier.weight(1f).heightIn(min = HuiSpacing.target)) { Text("拒绝此块") }
                    Button(onClick = onAccept, modifier = Modifier.weight(1f).heightIn(min = HuiSpacing.target)) { Text("接受此块") }
                }
            }
        }
    }
}

@Composable
private fun DiffLineRow(line: DiffLine, ext: HuiExtendedColors) {
    val bg = when (line.kind) {
        '+' -> ext.diffAddedContainer
        '-' -> ext.diffRemovedContainer
        else -> Color.Transparent
    }
    val fg = when (line.kind) {
        '+' -> ext.diffAddedContent
        '-' -> ext.diffRemovedContent
        else -> MaterialTheme.colorScheme.onSurface
    }
    val marker = when (line.kind) { '+' -> "+"; '-' -> "−"; else -> " " }
    Row(Modifier.fillMaxWidth().background(bg).padding(horizontal = HuiSpacing.xxs, vertical = 1.dp).semantics {
        contentDescription = if (line.kind == '+') "新增：${line.text}" else if (line.kind == '-') "删除：${line.text}" else "上下文：${line.text}"
    }) {
        Text(marker, style = HuiCodeTextStyle.copy(fontWeight = FontWeight.Bold), color = fg)
        Spacer(Modifier.width(HuiSpacing.xxs))
        Text(line.text, style = HuiCodeTextStyle, color = fg)
    }
}

private fun collapseContext(lines: List<DiffLine>, keep: Int): List<DiffLine> {
    if (lines.size <= keep * 2 + 1) return lines
    val changed = lines.indices.filter { lines[it].kind != ' ' }
    if (changed.isEmpty()) return lines.take(keep * 2)
    val from = (changed.first() - keep).coerceAtLeast(0)
    val to = (changed.last() + keep).coerceAtMost(lines.lastIndex)
    return lines.subList(from, to + 1)
}
