package com.hui.agent.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.hui.agent.ui.theme.HuiMotion
import com.hui.agent.ui.theme.LocalReduceMotion
import com.hui.agent.ui.theme.HuiSpacing

/**
 * HuiCardArt · 全 App 卡片通用的「曲线动态」装饰画。
 *
 * 设计纪律：
 *  - 纯装饰 Canvas 一律 clearAndSetSemantics（不新增 TalkBack 节点）；图表型才带 description。
 *  - 循环动效只给「正在执行」的单张状态卡（active=true）；列表卡用静态曲线。
 *  - 所有时长走 HuiMotion 常量（MotionSpecTest 会扫描硬编码 tween/durationMillis）。
 *  - 颜色只用 MaterialTheme.colorScheme 角色，无硬编码 hex。
 */

/** 卡片顶部的一条流动贝塞尔曲线（12dp 槽）。active 时上移 2dp 并加深，进入 80ms / 退出 120ms。 */
@Composable
fun HuiCardCurveAccent(
    modifier: Modifier = Modifier,
    active: Boolean = false,
    motionEnabled: Boolean = true,
) {
    val primary = MaterialTheme.colorScheme.primary
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val target = if (active) 1f else 0f
    val animated = if (motionEnabled && !LocalReduceMotion.current) {
        animateFloatAsState(
            targetValue = target,
            animationSpec = tween(
                durationMillis = if (active) HuiMotion.PressInMs else HuiMotion.PressOutMs,
                easing = HuiMotion.Standard,
            ),
            label = "huiCardCurveAccent",
        )
    } else {
        null
    }

    HuiCardArtCanvas(modifier.fillMaxWidth().height(12.dp)) {
        val inset = minOf(HuiSpacing.md.toPx(), size.width * .12f)
        val span = size.width - inset * 2f
        val h = size.height
        val travel = minOf(2.dp.toPx(), h * .17f)
        val stroke = cardStroke(1.5.dp)
        val curve = Path().apply {
            moveTo(inset, h * .68f)
            cubicTo(
                inset + span * .22f, h * .68f,
                inset + span * .29f, h * .26f,
                inset + span * .52f, h * .39f,
            )
            cubicTo(
                inset + span * .72f, h * .51f,
                inset + span * .84f, h * .67f,
                inset + span, h * .32f,
            )
        }
        onDrawBehind {
            val phase = animated?.value ?: target
            val tint = primary.copy(alpha = .20f + .22f * phase)
            if (rtl) scale(scaleX = -1f, scaleY = 1f, pivot = center) {
                translate(top = -travel * phase) { drawPath(curve, color = tint, style = stroke) }
            } else {
                translate(top = -travel * phase) { drawPath(curve, color = tint, style = stroke) }
            }
        }
    }
}

/** 卡片右上角的极光弧（静态，112×56）。Hero 卡专用。 */
@Composable
fun HuiCardAurora(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    HuiCardArtCanvas(modifier.size(width = 112.dp, height = 56.dp)) {
        val w = size.width
        val h = size.height
        val accent = Path().apply {
            moveTo(w * .08f, h * .77f)
            cubicTo(w * .42f, h * .74f, w * .50f, h * .15f, w * .92f, h * .17f)
        }
        val echo = Path().apply {
            moveTo(w * .30f, h * .83f)
            cubicTo(w * .53f, h * .84f, w * .65f, h * .40f, w * .91f, h * .37f)
        }
        val ink = Brush.horizontalGradient(
            colors = listOf(scheme.primary.copy(alpha = .04f), scheme.primary.copy(alpha = .20f)),
            startX = w * .08f, endX = w * .92f,
        )
        val echoColor = scheme.outlineVariant.copy(alpha = .35f)
        val accentStroke = cardStroke(1.5.dp)
        val echoStroke = cardStroke(HuiSpacing.divider)
        onDrawBehind {
            if (w <= 0f || h <= 0f) return@onDrawBehind
            if (rtl) scale(scaleX = -1f, scaleY = 1f, pivot = center) {
                drawPath(echo, color = echoColor, style = echoStroke)
                drawPath(accent, brush = ink, style = accentStroke)
            } else {
                drawPath(echo, color = echoColor, style = echoStroke)
                drawPath(accent, brush = ink, style = accentStroke)
            }
        }
    }
}

/** 270° 弧形进度（48dp）。progress=null 只画轨道（未知 ≠ 0）。 */
@Composable
fun HuiCardArcGauge(
    progress: Float?,
    modifier: Modifier = Modifier,
    motionEnabled: Boolean = true,
    description: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val target = progress?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
    val animated = if (motionEnabled && target != null) {
        animateFloatAsState(
            targetValue = target,
            animationSpec = tween(durationMillis = HuiMotion.ExpandMs, easing = HuiMotion.Standard),
            label = "huiCardGauge",
        )
    } else null

    HuiCardArtCanvas(modifier.size(48.dp), description) {
        val diameter = (size.minDimension - 8.dp.toPx()).coerceAtLeast(0f)
        val arcSize = Size(diameter, diameter)
        val origin = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
        val stroke = cardStroke(3.dp)
        val track = scheme.outlineVariant.copy(alpha = .80f)
        onDrawBehind {
            if (diameter <= 0f) return@onDrawBehind
            drawArc(
                color = track, startAngle = 135f, sweepAngle = 270f, useCenter = false,
                topLeft = origin, size = arcSize, style = stroke,
            )
            val value = animated?.value ?: target ?: 0f
            if (value > 0f) {
                drawArc(
                    color = scheme.primary, startAngle = 135f, sweepAngle = 270f * value, useCenter = false,
                    topLeft = origin, size = arcSize, style = stroke,
                )
            }
        }
    }
}

/** 波浪分隔线（8dp）。静态。 */
@Composable
fun HuiCardWaveDivider(modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .80f)

    HuiCardArtCanvas(modifier.fillMaxWidth().height(8.dp)) {
        val w = size.width
        val h = size.height
        val inset = minOf(HuiSpacing.xs.toPx(), w * .10f)
        val span = w - inset * 2f
        val stroke = cardStroke(HuiSpacing.divider)
        val wave = Path().apply {
            moveTo(inset, h * .5f)
            cubicTo(
                inset + span * .25f, h * .25f,
                inset + span * .25f, h * .75f,
                inset + span * .50f, h * .50f,
            )
            cubicTo(
                inset + span * .75f, h * .25f,
                inset + span * .75f, h * .75f,
                w - inset, h * .50f,
            )
        }
        onDrawBehind { drawPath(wave, color = ink, style = stroke) }
    }
}

/** 呼吸脉冲点（16dp）。active=true 才循环（160ms 升 + 160ms 降 + 880ms 停）。 */
@Composable
fun HuiCardPulse(
    modifier: Modifier = Modifier,
    active: Boolean = false,
    motionEnabled: Boolean = true,
) {
    val primary = MaterialTheme.colorScheme.primary
    val ringAlpha = if (active && motionEnabled && !LocalReduceMotion.current) {
        val cycle = rememberInfiniteTransition(label = "huiCardPulse")
        cycle.animateFloat(
            initialValue = .40f,
            targetValue = .40f,
            animationSpec = infiniteRepeatable(
                animation = keyframes {
                    val half = HuiMotion.BreathSegmentMs
                    durationMillis = half * 2 + HuiMotion.BreathHoldMs
                    .40f at 0 using HuiMotion.Standard
                    .85f at half using HuiMotion.Standard
                    .40f at (half * 2)
                },
                repeatMode = RepeatMode.Restart,
            ),
            label = "huiCardRingAlpha",
        )
    } else null

    HuiCardArtCanvas(modifier.size(16.dp)) {
        val ringRadius = minOf(size.minDimension * .375f, 6.dp.toPx())
        val dotRadius = minOf(size.minDimension * .15625f, 2.5.dp.toPx())
        val stroke = cardStroke(HuiSpacing.divider)
        onDrawBehind {
            if (ringRadius <= 0f) return@onDrawBehind
            val alpha = ringAlpha?.value ?: if (active) .85f else .40f
            drawCircle(color = primary.copy(alpha = alpha), radius = ringRadius, style = stroke)
            drawCircle(color = primary, radius = dotRadius)
        }
    }
}

/** 迷你趋势曲线（88×28）。samples 里的 null / 非有限值表示缺口（不补 0、不跨缺口连线）。 */
@Composable
fun HuiCardSparkline(
    samples: List<Float?>,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val window = samples.takeLast(32)
    val finite = window.filterNotNull().filter { it.isFinite() }
    val low = finite.minOrNull()?.toDouble() ?: 0.0
    val high = finite.maxOrNull()?.toDouble() ?: 0.0

    HuiCardArtCanvas(modifier.size(width = 88.dp, height = 28.dp), description) {
        val pad = minOf(HuiSpacing.xxs.toPx(), size.minDimension * .25f)
        val usableWidth = (size.width - pad * 2f).coerceAtLeast(0f)
        val usableHeight = (size.height - pad * 2f).coerceAtLeast(0f)
        val stroke = cardStroke(1.5.dp)
        val trackStroke = HuiSpacing.divider.toPx()
        val track = scheme.outlineVariant.copy(alpha = .65f)
        val ink = scheme.primary.copy(alpha = .85f)
        val path = Path()
        val isolated = mutableListOf<Offset>()
        var previous: Offset? = null
        var runSize = 0
        var latest: Offset? = null

        window.forEachIndexed { index, sample ->
            if (sample == null || !sample.isFinite()) {
                if (runSize == 1) previous?.let { isolated.add(it) }
                previous = null; runSize = 0
            } else {
                val fraction = if (high == low) .5f else ((sample.toDouble() - low) / (high - low)).toFloat()
                val xFraction = if (window.size == 1) .5f else index.toFloat() / window.lastIndex
                val point = Offset(pad + usableWidth * xFraction, pad + usableHeight * (1f - fraction))
                val last = previous
                if (last == null) path.moveTo(point.x, point.y)
                else {
                    val midX = (last.x + point.x) / 2f
                    path.cubicTo(midX, last.y, midX, point.y, point.x, point.y)
                }
                previous = point; runSize++
                if (index == window.lastIndex) latest = point
            }
        }
        if (runSize == 1) previous?.let { isolated.add(it) }
        val endPoint = latest
        val baseline = size.height - pad
        val dotRadius = minOf(2.dp.toPx(), pad)
        onDrawBehind {
            if (finite.isEmpty() || usableWidth <= 0f || usableHeight <= 0f) return@onDrawBehind
            drawLine(track, Offset(pad, baseline), Offset(pad + usableWidth, baseline), trackStroke, StrokeCap.Round)
            drawPath(path, color = ink, style = stroke)
            isolated.forEach { if (it != endPoint) drawCircle(ink, dotRadius, it) }
            if (endPoint != null) drawCircle(scheme.primary, dotRadius, endPoint)
        }
    }
}

/** 记忆星座（112×96）——Hindsight 记忆页空状态专用。 */
@Composable
fun HuiCardMemoryConstellation(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme

    HuiCardArtCanvas(modifier.size(width = 112.dp, height = 96.dp)) {
        val factor = minOf(size.width / 112f, size.height / 96f)
        val dx = (size.width - 112f * factor) / 2f
        val dy = (size.height - 96f * factor) / 2f
        fun p(x: Float, y: Float) = Offset(dx + x * factor, dy + y * factor)

        val a = p(20f, 55f); val b = p(43f, 34f); val c = p(65f, 51f); val d = p(91f, 29f); val e = p(83f, 71f)
        val structure = Path().apply {
            moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c.x, c.y); lineTo(e.x, e.y)
        }
        val branch = Path().apply {
            val c1 = p(73f, 43f); val c2 = p(80f, 31f)
            moveTo(c.x, c.y); cubicTo(c1.x, c1.y, c2.x, c2.y, d.x, d.y)
        }
        val skeleton = scheme.outline.copy(alpha = .65f)
        val accent = scheme.primary.copy(alpha = .90f)
        val mainStroke = cardStroke(1.5.dp)
        val accentStroke = cardStroke(2.dp)
        val nodes = listOf(a, b, d, e)
        val nodeRadius = minOf(2.dp.toPx(), 2f * factor)
        val mainRadius = minOf(3.dp.toPx(), 3f * factor)
        onDrawBehind {
            if (factor <= 0f) return@onDrawBehind
            drawPath(structure, color = skeleton, style = mainStroke)
            drawPath(branch, color = accent, style = accentStroke)
            nodes.forEach { drawCircle(skeleton, nodeRadius, it) }
            drawCircle(scheme.primary, mainRadius, c)
        }
    }
}

/**
 * 贴在卡片内容 Column 上的淡曲线水印：只在右侧 45% 画一条极淡的贝塞尔弧，不挡文字。
 * 用法：Column(Modifier.padding(HuiSpacing.sm).huiCardCurveWash()) { ... }
 */
@Composable
fun Modifier.huiCardCurveWash(
    tint: Color = MaterialTheme.colorScheme.primary,
    alpha: Float = 0.035f,
): Modifier {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return this.drawWithCache {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * .52f, 0f)
            cubicTo(w * .70f, h * .06f, w * .80f, h * .26f, w * 1.02f, h * .22f)
        }
        val stroke = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val brush = Brush.horizontalGradient(
            colors = listOf(tint.copy(alpha = 0f), tint.copy(alpha = alpha)),
            startX = w * .52f, endX = w,
        )
        onDrawBehind {
            if (w <= 0f || h <= 0f) return@onDrawBehind
            if (rtl) scale(scaleX = -1f, scaleY = 1f, pivot = center) { drawPath(path, brush, style = stroke) }
            else drawPath(path, brush, style = stroke)
        }
    }
}

/**
 * 聊天主页（新建对话）横幅艺术：360×132 设计坐标，「双气泡接力」——
 * 两条对话气泡 + 一条流动丝带曲线 + 节点 + 一个呼吸点。
 * 画在 primaryContainer 卡片里，颜色取 onPrimaryContainer 的透明度，不压文字。
 */
@Composable
fun HuiChatHeroArt(modifier: Modifier = Modifier, active: Boolean = true) {
    val ink = MaterialTheme.colorScheme.onPrimaryContainer
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val breath = if (active && !LocalReduceMotion.current) {
        val cycle = rememberInfiniteTransition(label = "huiChatHero")
        cycle.animateFloat(
            initialValue = .14f,
            targetValue = .40f,
            animationSpec = infiniteRepeatable(
                animation = tween(HuiMotion.CursorBreathMs / 2, easing = HuiMotion.Standard),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "huiChatHeroDot",
        )
    } else null

    HuiCardArtCanvas(modifier.fillMaxWidth().height(132.dp)) {
        val s = minOf(size.width / 360f, size.height / 132f)
        val dx = (size.width - 360f * s) / 2f
        val dy = (size.height - 132f * s) / 2f
        fun px(v: Float) = dx + (if (rtl) 360f - v else v) * s
        fun py(v: Float) = dy + v * s
        fun pt(a: Float, b: Float) = Offset(px(a), py(b))

        val ribbon = Path().apply {
            moveTo(px(16f), py(97f))
            cubicTo(px(54f), py(112f), px(79f), py(90f), px(116f), py(81f))
            cubicTo(px(151f), py(71f), px(184f), py(84f), px(226f), py(60f))
            cubicTo(px(265f), py(38f), px(303f), py(61f), px(344f), py(36f))
        }
        val echo = Path().apply {
            moveTo(px(22f), py(110f))
            cubicTo(px(62f), py(124f), px(94f), py(98f), px(135f), py(94f))
            cubicTo(px(173f), py(90f), px(199f), py(88f), px(232f), py(72f))
            cubicTo(px(270f), py(54f), px(308f), py(68f), px(338f), py(49f))
        }
        val incoming = Path().apply {
            moveTo(px(75f), py(24f)); lineTo(px(131f), py(24f))
            cubicTo(px(140f), py(24f), px(144f), py(28f), px(144f), py(37f)); lineTo(px(144f), py(53f))
            cubicTo(px(144f), py(61f), px(140f), py(65f), px(131f), py(65f))
            lineTo(px(91f), py(65f)); lineTo(px(78f), py(75f)); lineTo(px(80f), py(65f)); lineTo(px(75f), py(65f))
            cubicTo(px(67f), py(65f), px(63f), py(61f), px(63f), py(53f)); lineTo(px(63f), py(37f))
            cubicTo(px(63f), py(28f), px(67f), py(24f), px(75f), py(24f)); close()
        }
        val outgoing = Path().apply {
            moveTo(px(232f), py(80f)); lineTo(px(284f), py(80f))
            cubicTo(px(293f), py(80f), px(297f), py(84f), px(297f), py(92f)); lineTo(px(297f), py(101f))
            cubicTo(px(297f), py(109f), px(293f), py(113f), px(284f), py(113f))
            lineTo(px(282f), py(113f)); lineTo(px(284f), py(123f)); lineTo(px(271f), py(113f)); lineTo(px(232f), py(113f))
            cubicTo(px(223f), py(113f), px(219f), py(109f), px(219f), py(101f)); lineTo(px(219f), py(92f))
            cubicTo(px(219f), py(84f), px(223f), py(80f), px(232f), py(80f)); close()
        }
        val low = ink.copy(alpha = .06f)
        val high = ink.copy(alpha = .32f)
        val gradient = Brush.horizontalGradient(
            colors = if (rtl) listOf(high, low) else listOf(low, high),
            startX = dx + 16f * s, endX = dx + 344f * s,
        )
        val mainStroke = cardStroke(minOf(2.dp, (2f * s).toDp()))
        val fineStroke = cardStroke(minOf(1.dp, s.toDp()))
        val leftDots = listOf(pt(94f, 44f), pt(104f, 44f), pt(114f, 44f))
        val rightDots = listOf(pt(248f, 96f), pt(258f, 96f))
        val pulse = pt(268f, 96f)
        val nodes = listOf(pt(116f, 81f), pt(226f, 60f), pt(344f, 36f))

        onDrawBehind {
            if (s <= 0f) return@onDrawBehind
            drawPath(echo, ink.copy(alpha = .10f), style = fineStroke)
            drawPath(ribbon, gradient, style = mainStroke)
            drawPath(incoming, ink.copy(alpha = .06f))
            drawPath(outgoing, ink.copy(alpha = .08f))
            drawPath(incoming, ink.copy(alpha = .18f), style = fineStroke)
            drawPath(outgoing, ink.copy(alpha = .24f), style = fineStroke)
            nodes.forEach { drawCircle(ink.copy(alpha = .32f), 2.4f * s, it) }
            leftDots.forEach { drawCircle(ink.copy(alpha = .22f), 1.7f * s, it) }
            rightDots.forEach { drawCircle(ink.copy(alpha = .27f), 1.7f * s, it) }
            drawCircle(ink.copy(alpha = breath?.value ?: .22f), 2.3f * s, pulse)
        }
    }
}

@Composable
private fun HuiCardArtCanvas(
    modifier: Modifier,
    description: String? = null,
    draw: CacheDrawScope.() -> DrawResult,
) {
    val label = description?.takeIf { it.isNotBlank() }
    val semanticsModifier = if (label == null) {
        Modifier.clearAndSetSemantics {}
    } else {
        Modifier.semantics { contentDescription = label }
    }
    Canvas(
        modifier = modifier.then(semanticsModifier).clipToBounds().drawWithCache(draw),
        onDraw = {},
    )
}

private fun CacheDrawScope.cardStroke(width: Dp): Stroke =
    Stroke(width = width.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
