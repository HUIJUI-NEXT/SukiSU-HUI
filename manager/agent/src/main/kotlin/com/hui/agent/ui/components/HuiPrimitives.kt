package com.hui.agent.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.hui.agent.core.model.protocol.SideEffect
import com.hui.agent.ui.theme.*
import com.hui.agent.ui.neu.HuiGlassSurface

/** Side-effect/result badges always use opaque semantic container pairs (contrast >= 4.5:1). */
@Composable
fun HuiBadge(text: String, pair: SemanticColorPair, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(pair.container, HuiShapes.badge)
            .padding(horizontal = HuiSpacing.xs, vertical = HuiSpacing.xxs),
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = pair.content)
    }
}

@Composable
fun HuiSideEffectBadge(effect: SideEffect, modifier: Modifier = Modifier) {
    val sem = LocalHuiSemanticColors.current
    val (label, pair) = when (effect) {
        SideEffect.READ_ONLY -> "只读" to sem.readOnly
        SideEffect.PLANNING -> "规划" to sem.readOnly
        SideEffect.BOOKKEEPING -> "记录" to sem.readOnly
        SideEffect.WORLD_MUTATING -> "写操作" to sem.worldMutating
        SideEffect.IRREVERSIBLE -> "不可逆" to sem.blocked
    }
    HuiBadge(label, pair, modifier.semantics { contentDescription = "副作用：$label" })
}

enum class HuiIllustrationKind { PROJECTS, CHAT, EDITOR, TERMINAL, DIFF, MODEL, PERMISSION, AUDIT, SETTINGS }

/** 112x96dp pure-Canvas empty-state illustrations, one per page (UI_ART_DIRECTION.md §6). No bitmaps. */
@Composable
fun HuiEmptyIllustration(kind: HuiIllustrationKind, modifier: Modifier = Modifier) {
    val outline = MaterialTheme.colorScheme.outline
    val primary = MaterialTheme.colorScheme.primary
    val success = LocalHuiSemanticColors.current.success.content
    val removed = LocalHuiColors.current.diffRemovedContent
    val added = LocalHuiColors.current.diffAddedContent
    val container = MaterialTheme.colorScheme.primaryContainer

    Canvas(modifier.size(112.dp, 96.dp)) {
        val u = size.width / 112f
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        val stroke = Stroke(width = 1.5f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val accent = Stroke(width = 2f * u, cap = StrokeCap.Round)
        when (kind) {
            HuiIllustrationKind.PROJECTS -> {
                val path = Path().apply {
                    moveTo(22 * u, 29 * u); lineTo(45 * u, 29 * u); lineTo(50 * u, 35 * u)
                    lineTo(87 * u, 35 * u); lineTo(87 * u, 69 * u); lineTo(22 * u, 69 * u); close()
                }
                drawPath(path, outline, style = stroke)
                drawLine(primary, p(76f, 38f), p(88f, 38f), 2f * u, StrokeCap.Round)
                drawLine(primary, p(82f, 32f), p(82f, 44f), 2f * u, StrokeCap.Round)
                drawLine(outline, p(32f, 50f), p(58f, 50f), 1.5f * u, StrokeCap.Round)
                drawLine(outline, p(32f, 58f), p(50f, 58f), 1.5f * u, StrokeCap.Round)
            }
            HuiIllustrationKind.CHAT -> {
                drawRoundRect(outline, p(16f, 23f), Size(61 * u, 35 * u), CornerRadius(8 * u), style = stroke)
                drawRoundRect(container, p(53f, 46f), Size(42 * u, 27 * u), CornerRadius(8 * u), style = stroke)
                drawLine(outline, p(28f, 35f), p(62f, 35f), 1.5f * u, StrokeCap.Round)
                drawLine(outline, p(28f, 44f), p(52f, 44f), 1.5f * u, StrokeCap.Round)
                drawLine(primary, p(64f, 59f), p(84f, 59f), 1.5f * u, StrokeCap.Round)
            }
            HuiIllustrationKind.EDITOR -> {
                drawRoundRect(outline, p(33f, 14f), Size(46 * u, 66 * u), CornerRadius(4 * u), style = stroke)
                drawLine(outline, p(67f, 14f), p(79f, 26f), 1.5f * u, StrokeCap.Round)
                drawLine(outline, p(67f, 14f), p(67f, 26f), 1.5f * u, StrokeCap.Round)
                drawLine(outline, p(67f, 26f), p(79f, 26f), 1.5f * u, StrokeCap.Round)
                drawLine(primary, p(45f, 43f), p(52f, 50f), 2f * u, StrokeCap.Round)
                drawLine(primary, p(52f, 50f), p(45f, 57f), 2f * u, StrokeCap.Round)
                drawLine(primary, p(66f, 57f), p(59f, 50f), 2f * u, StrokeCap.Round)
                drawLine(primary, p(59f, 50f), p(66f, 43f), 2f * u, StrokeCap.Round)
            }
            HuiIllustrationKind.TERMINAL -> {
                drawRoundRect(outline, p(15f, 22f), Size(82 * u, 52 * u), CornerRadius(6 * u), style = stroke)
                drawLine(outline, p(15f, 35f), p(97f, 35f), 1.5f * u, StrokeCap.Round)
                drawLine(primary, p(30f, 44f), p(36f, 50f), accent.width, StrokeCap.Round)
                drawLine(primary, p(36f, 50f), p(30f, 56f), accent.width, StrokeCap.Round)
                drawLine(primary, p(42f, 58f), p(58f, 58f), accent.width, StrokeCap.Round)
                drawLine(outline, p(42f, 58f), p(58f, 58f), 1f * u, StrokeCap.Round)
            }
            HuiIllustrationKind.DIFF -> {
                drawRoundRect(outline, p(19f, 22f), Size(37 * u, 48 * u), CornerRadius(4 * u), style = stroke)
                drawRoundRect(outline, p(52f, 28f), Size(37 * u, 48 * u), CornerRadius(4 * u), style = stroke)
                drawLine(removed, p(28f, 46f), p(42f, 46f), accent.width, StrokeCap.Round)
                drawLine(added, p(66f, 52f), p(80f, 52f), accent.width, StrokeCap.Round)
                drawLine(added, p(73f, 45f), p(73f, 59f), accent.width, StrokeCap.Round)
            }
            HuiIllustrationKind.MODEL -> {
                drawCircle(primary, 6 * u, p(56f, 24f))
                val b = Path().apply { moveTo(56 * u, 24 * u); lineTo(27 * u, 60 * u); moveTo(56 * u, 24 * u); lineTo(56 * u, 58 * u); moveTo(56 * u, 24 * u); lineTo(85 * u, 60 * u) }
                drawPath(b, outline, style = stroke)
                drawRoundRect(outline, p(21f, 59f), Size(12 * u, 12 * u), CornerRadius(3 * u), style = stroke)
                drawRoundRect(outline, p(50f, 59f), Size(12 * u, 12 * u), CornerRadius(3 * u), style = stroke)
                drawRoundRect(outline, p(79f, 59f), Size(12 * u, 12 * u), CornerRadius(3 * u), style = stroke)
            }
            HuiIllustrationKind.PERMISSION -> {
                val shield = Path().apply {
                    moveTo(56 * u, 16 * u); lineTo(80 * u, 28 * u); lineTo(80 * u, 48 * u)
                    quadraticTo(80 * u, 68 * u, 56 * u, 78 * u)
                    quadraticTo(32 * u, 68 * u, 32 * u, 48 * u)
                    lineTo(32 * u, 28 * u); close()
                }
                drawPath(shield, outline, style = stroke)
                drawLine(success, p(48f, 48f), p(54f, 55f), 2.2f * u, StrokeCap.Round)
                drawLine(success, p(54f, 55f), p(66f, 40f), 2.2f * u, StrokeCap.Round)
            }
            HuiIllustrationKind.AUDIT -> {
                drawRoundRect(outline, p(27f, 21f), Size(57 * u, 55 * u), CornerRadius(4 * u), style = stroke)
                for (y in listOf(35f, 47f, 59f)) {
                    drawCircle(primary, 1.6f * u, p(38f, y.toFloat()))
                    drawLine(outline, p(46f, y.toFloat()), p(74f, y.toFloat()), 1.5f * u, StrokeCap.Round)
                }
                drawCircle(primary, 5 * u, p(81f, 64f), style = stroke)
            }
            HuiIllustrationKind.SETTINGS -> {
                for ((y, x) in listOf(28f to 43f, 47f to 68f, 66f to 52f)) {
                    drawLine(outline, p(28f, y.toFloat()), p(84f, y.toFloat()), 1.5f * u, StrokeCap.Round)
                    drawCircle(if (y == 47f) primary else outline, 6 * u, p(x.toFloat(), y.toFloat()), style = stroke)
                }
            }
        }
    }
}

@Composable
fun HuiEmptyState(title: String, description: String, kind: HuiIllustrationKind, actionLabel: String, onAction: () -> Unit) {
    HuiGlassSurface(modifier = Modifier.fillMaxWidth(), cornerRadius = 28.dp) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(HuiSpacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HuiEmptyIllustration(kind)
            Spacer(Modifier.height(HuiSpacing.md))
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(HuiSpacing.xxs))
            Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.height(HuiSpacing.md))
            Button(onClick = onAction, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text(actionLabel) }
        }
    }
}

/** Static skeleton (no shimmer), container semantics only. */
@Composable
fun HuiLoadingSkeleton(lines: Int = 5, modifier: Modifier = Modifier) {
    val bar = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(
        modifier.fillMaxWidth().padding(HuiSpacing.md).semantics { contentDescription = "正在加载…" },
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
    ) {
        repeat(lines) { i ->
            Box(Modifier.fillMaxWidth(if (i % 3 == 2) 0.6f else 1f).height(16.dp).background(bar, HuiShapes.badge))
        }
    }
}

@Composable
fun HuiErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    HuiGlassSurface(modifier = modifier.fillMaxWidth(), cornerRadius = 28.dp) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(HuiSpacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HuiGlyph(HuiGlyphKey.Alert, Modifier.size(30.dp), LocalHuiSemanticColors.current.failed.content)
            Spacer(Modifier.height(HuiSpacing.xs))
            Text("出错了", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(HuiSpacing.xxs))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(HuiSpacing.md))
            Button(onClick = onRetry, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("重试") }
        }
    }
}

/**
 * A5 · 段落级流式 Markdown：模型每输出完整一段（以空行 \n\n 分隔）才淡入 180ms，
 * 最后一段保留微弱呼吸光标（alpha 0.3↔0.9、1.5s 循环），避免逐字出现造成阅读节奏丢失。
 */
@Composable
fun HuiStreamingMarkdown(text: String, streaming: Boolean, onInsertCode: ((String) -> Unit)? = null, onCopy: (String) -> Unit = {}) {
    val paragraphs = remember(text) { splitParagraphs(text.replace("\r\n", "\n")) }
    Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
        for ((idx, para) in paragraphs.withIndex()) {
            val live = streaming && idx == paragraphs.lastIndex
            ParagraphBlock(
                text = para,
                live = live,
                streaming = streaming,
                key = idx,
                onInsertCode = onInsertCode,
                onCopy = onCopy,
            )
        }
    }
}

/** 段落切分：以空行分段；未结束的代码块（``` 未闭合）整段并入最后一段，避免代码块被拆开。 */
private fun splitParagraphs(text: String): List<String> {
    if (text.isEmpty()) return listOf("")
    val paragraphs = ArrayList<String>()
    var start = 0
    var i = 0
    var inFence = false
    while (i < text.length) {
        if (text.startsWith("```", i)) {
            inFence = !inFence
            i += 3
            continue
        }
        if (!inFence && text.startsWith("\n\n", i)) {
            paragraphs += text.substring(start, i)
            start = i + 2
            i += 2
            continue
        }
        i++
    }
    paragraphs += text.substring(start)
    return paragraphs
}

@Composable
private fun ParagraphBlock(
    text: String,
    live: Boolean,
    streaming: Boolean,
    key: Int,
    onInsertCode: ((String) -> Unit)?,
    onCopy: (String) -> Unit,
) {
    // 新段落出现时淡入（180ms）；key 不变时不会重新播放
    val reduce = LocalReduceMotion.current
    val alpha = remember(key) { Animatable(if (streaming && !reduce) 0f else 1f) }
    LaunchedEffect(key, reduce) {
        if (reduce) alpha.snapTo(1f) else alpha.animateTo(1f, tween(HuiMotion.ParagraphFadeMs, easing = HuiMotion.Standard))
    }
    Column(Modifier.graphicsLayer { this.alpha = alpha.value }, verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
        // The live paragraph is not parsed on every token. Closed blocks are formatted once.
        if (live) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(text, modifier = Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge)
                HuiBreathingCursor(active = true)
            }
            return@Column
        }
        val blocks = remember(text) { splitCodeBlocks(text) }
        for (b in blocks) {
            if (b.isCode) {
                CodeBlock(b.text, b.lang, onCopy, onInsertCode)
            } else if (b.text.isNotBlank()) {
                SelectionContainer {
                    val ink = MaterialTheme.colorScheme.primary
                    val bg = MaterialTheme.colorScheme.surfaceContainer
                    Text(remember(b.text, ink, bg) { renderPlain(b.text.trim('\n'), ink, bg) },
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

private data class MdBlock(val isCode: Boolean, val lang: String, val text: String)

private fun splitCodeBlocks(text: String): List<MdBlock> {
    val out = ArrayList<MdBlock>()
    val fence = Regex("```([A-Za-z0-9_+\\-]*)\\n([\\s\\S]*?)(```|$)")
    var last = 0
    for (m in fence.findAll(text)) {
        if (m.range.first > last) out += MdBlock(false, "", text.substring(last, m.range.first))
        out += MdBlock(true, m.groupValues[1], m.groupValues[2].trimEnd('\n'))
        last = m.range.last + 1
    }
    if (last < text.length) out += MdBlock(false, "", text.substring(last))
    return out.ifEmpty { listOf(MdBlock(false, "", text)) }
}

private val inlineMarks = Regex("`[^`\\n]+`|\\*\\*[^*\\n]+\\*\\*")
private val headingMark = Regex("^#{1,4} +")

/** Render a safe, selectable subset; never turn model text into an executable link. */
internal fun renderPlain(s: String, ink: Color, background: Color) = buildAnnotatedString {
    s.lineSequence().forEachIndexed { i, raw ->
        if (i > 0) append('\n')
        val heading = headingMark.find(raw)
        val line = when {
            heading != null -> raw.drop(heading.value.length)
            raw.startsWith("- ") || raw.startsWith("* ") -> "•  " + raw.drop(2)
            raw.startsWith("> ") -> "│  " + raw.drop(2)
            else -> raw
        }
        if (heading != null) pushStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = if (heading.value.length <= 3) 20.sp else 17.sp))
        var position = 0
        for (match in inlineMarks.findAll(line)) {
            append(line.substring(position, match.range.first))
            if (match.value.startsWith('`')) withStyle(SpanStyle(color = ink, background = background, fontFamily = FontFamily.Monospace)) {
                append(match.value.drop(1).dropLast(1))
            } else withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(match.value.drop(2).dropLast(2)) }
            position = match.range.last + 1
        }
        append(line.substring(position))
        if (heading != null) pop()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CodeBlock(code: String, lang: String, onCopy: (String) -> Unit, onInsert: ((String) -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, HuiShapes.card).padding(HuiSpacing.sm)
    ) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
            Text(lang.ifEmpty { "code" }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterVertically))
            TextButton(onClick = { onCopy(code) }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("复制") }
            if (onInsert != null) TextButton(onClick = { onInsert(code) }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("复制并打开编辑器") }
        }
        SelectionContainer {
            Text(code, Modifier.horizontalScroll(rememberScrollState()), softWrap = false, style = HuiCodeTextStyle, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** A5 · 末段呼吸光标：alpha 0.3↔0.9，一个来回 1.5s（半周期 750ms）。 */
@Composable
fun HuiBreathingCursor(active: Boolean) {
    if (!active) return
    if (LocalReduceMotion.current) {
        Text("▍", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
        return
    }
    val transition = rememberInfiniteTransition(label = "breathCursor")
    val alpha = transition.animateFloat(
        initialValue = 0.3f, targetValue = 0.9f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = HuiMotion.CursorCycleMs
                0.30f at 0
                0.90f at HuiMotion.CursorBreathMs / 2
                0.30f at HuiMotion.CursorBreathMs
                0.30f at (HuiMotion.CursorBreathMs + HuiMotion.BreathHoldMs)
            },
            repeatMode = RepeatMode.Restart,
        ), label = "breathCursorAlpha",
    )
    Text("▍", color = MaterialTheme.colorScheme.primary.copy(alpha = alpha.value), style = MaterialTheme.typography.bodyMedium)
}

/** 兼容保留：旧版快速闪烁光标（AgentChatScreen 已改用 HuiBreathingCursor）。 */
@Composable
fun HuiStreamingCursor(active: Boolean) {
    if (!active || LocalReduceMotion.current) return
    val transition = rememberInfiniteTransition(label = "cursor")
    val alpha by transition.animateFloat(
        initialValue = 1f, targetValue = 0.1f,
        animationSpec = infiniteRepeatable(tween(HuiMotion.CursorBlinkHalfMs), RepeatMode.Reverse), label = "cursorAlpha",
    )
    Text("▍", color = MaterialTheme.colorScheme.primary.copy(alpha = alpha), style = MaterialTheme.typography.bodyMedium)
}
