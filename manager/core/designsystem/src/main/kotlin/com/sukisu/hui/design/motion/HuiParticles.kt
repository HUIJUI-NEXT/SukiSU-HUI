package com.sukisu.hui.design.motion

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.sukisu.hui.design.theme.HuiMotionLevel
import com.sukisu.hui.design.theme.LocalHuiMotionLevel
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 大密度粒子层：1200 颗星尘 + 48 个可连线节点 + 一颗呼吸光源。
 *
 * 实现取舍：
 *  - 粒子位置不存表、不逐帧分配对象：随机值在组合期生成一次，帧内只做三角函数。
 *  - 节点坐标写进复用 FloatArray，避免每帧构造 Offset 列表。
 *  - 连线只连距离内的节点，O(n²) 只跑在 48 个节点上，不跑在 1200 颗尘上。
 *  - Reduced 档砍到 1/5 且不画节点与连线；Off 档整层不组合，不创建 transition。
 *
 */
@Composable
fun HuiParticleStorm(
    color: Color,
    modifier: Modifier = Modifier,
    particleCount: Int = 1200,
    knotCount: Int = 48,
    pointer: Offset? = null,
) {
    val level = LocalHuiMotionLevel.current
    if (level == HuiMotionLevel.Off) return

    val full = level == HuiMotionLevel.Full
    val count = if (full) particleCount else (particleCount / 5).coerceAtLeast(64)
    val knots = if (full) knotCount else 0

    val dust = remember(count) {
        val random = Random(count)
        List(count) {
            Dust(
                x = random.nextFloat(),
                y = random.nextFloat(),
                radius = 0.5f + random.nextFloat() * 1.5f,
                phase = random.nextFloat(),
                cycles = random.nextInt(1, 4),
                sway = 0.3f + random.nextFloat() * 0.9f,
            )
        }
    }
    val knotList = remember(knots) {
        val random = Random(knots + 7)
        List(knots) {
            Knot(
                x = 0.12f + random.nextFloat() * 0.76f,
                y = 0.12f + random.nextFloat() * 0.76f,
                phase = random.nextFloat(),
                orbit = 0.02f + random.nextFloat() * 0.06f,
                radius = 1.4f + random.nextFloat() * 1.6f,
            )
        }
    }
    val knotX = remember(knots) { FloatArray(knots) }
    val knotY = remember(knots) { FloatArray(knots) }

    val transition = rememberInfiniteTransition(label = "storm")
    val clock by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(24_000, easing = LinearEasing)),
        label = "stormClock",
    )
    val breathe by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(3_600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "stormBreath",
    )

    Box(modifier.drawWithCache {
        val linkPx = 106.dp.toPx()
        val radius = size.minDimension * 0.55f
        val center = Offset(size.width * 0.5f, size.height * 0.18f)
        val glow = Brush.radialGradient(
            colors = listOf(color.copy(alpha = 0.14f), Color.Transparent),
            center = center,
            radius = radius.coerceAtLeast(1f),
        )
        onDrawBehind {
            if (radius <= 0f) return@onDrawBehind
            val phase = clock
            val pulse = breathe
            drawCircle(glow, radius, center, alpha = 0.72f + 0.28f * pulse)
            drawStormDust(dust, color, phase, size.width, size.height, pointer)
            if (knotList.isNotEmpty()) {
                drawStormKnots(
                    knots = knotList,
                    xs = knotX,
                    ys = knotY,
                    color = color,
                    clock = phase,
                    breathe = pulse,
                    w = size.width,
                    h = size.height,
                    link = linkPx,
                    pointer = pointer,
                )
            }
        }
    })
}

/**
 * 星尘：漂浮 + 横摆 + 闪烁，全部由 clock 推导。
 *
 * 触点附近的星尘额外提亮并轻微外扩，让“手指在动，粒子有反应”成立，
 * 而这只是乘一次距离衰减，没有额外对象分配。
 */
private fun DrawScope.drawStormDust(
    dust: List<Dust>,
    color: Color,
    clock: Float,
    w: Float,
    h: Float,
    pointer: Offset?,
) {
    val touchRadius = w * 0.28f
    val touchRadiusSq = touchRadius * touchRadius
    dust.forEach { p ->
        val t = (clock * p.cycles + p.phase) % 1f
        val y = p.y + sin(t * TWO_PI) * 0.045f
        val x = (p.x + sin((t + p.phase) * TWO_PI) * 0.014f * p.sway).coerceIn(0f, 1f)
        val twinkle = 0.15f + 0.85f * ((sin(t * TWO_PI * 2f + p.phase * 11f) + 1f) * 0.5f)
        var alpha = 0.16f * twinkle
        var radius = p.radius
        if (pointer != null) {
            val px = x * w
            val py = y * h
            val dx = px - pointer.x
            val dy = py - pointer.y
            val distSq = dx * dx + dy * dy
            if (distSq < touchRadiusSq) {
                val near = 1f - sqrt(distSq) / touchRadius
                alpha += 0.42f * near * near
                radius += 1.1f * near
            }
        }
        drawCircle(
            color = color.copy(alpha = alpha.coerceAtMost(0.85f)),
            radius = radius,
            center = Offset(x * w, y * h),
        )
    }
}

/** 节点与连线：距离内才连，越近越亮；触点附近的节点被点亮并拉近。 */
private fun DrawScope.drawStormKnots(
    knots: List<Knot>,
    xs: FloatArray,
    ys: FloatArray,
    color: Color,
    clock: Float,
    breathe: Float,
    w: Float,
    h: Float,
    link: Float,
    pointer: Offset?,
) {
    knots.forEachIndexed { i, n ->
        val t = (clock + n.phase) % 1f
        xs[i] = (n.x + cos(t * TWO_PI) * n.orbit) * w
        ys[i] = (n.y + sin(t * TWO_PI) * n.orbit) * h
    }
    val linkSq = link * link
    for (i in knots.indices) {
        for (j in i + 1 until knots.size) {
            val dx = xs[i] - xs[j]
            val dy = ys[i] - ys[j]
            val distSq = dx * dx + dy * dy
            if (distSq < linkSq) {
                val strength = 1f - sqrt(distSq) / link
                drawLine(
                    color = color.copy(alpha = 0.11f * strength),
                    start = Offset(xs[i], ys[i]),
                    end = Offset(xs[j], ys[j]),
                    strokeWidth = 0.7f,
                )
            }
        }
        drawCircle(
            color = color.copy(alpha = nodeAlpha(i, xs, ys, breathe, pointer, w)),
            radius = knots[i].radius + nodeBoost(xs[i], ys[i], pointer, w),
            center = Offset(xs[i], ys[i]),
        )
    }
}

/** 触点附近的节点更亮；只有一个乘法与一次距离比较，不新增对象。 */
private fun nodeAlpha(
    i: Int,
    xs: FloatArray,
    ys: FloatArray,
    breathe: Float,
    pointer: Offset?,
    w: Float,
): Float {
    val base = 0.22f + 0.14f * breathe
    if (pointer == null) return base
    val reach = w * 0.34f
    val dx = xs[i] - pointer.x
    val dy = ys[i] - pointer.y
    val distSq = dx * dx + dy * dy
    if (distSq >= reach * reach) return base
    val near = 1f - sqrt(distSq) / reach
    return (base + 0.4f * near).coerceAtMost(0.9f)
}

private fun nodeBoost(x: Float, y: Float, pointer: Offset?, w: Float): Float {
    if (pointer == null) return 0f
    val reach = w * 0.34f
    val dx = x - pointer.x
    val dy = y - pointer.y
    val distSq = dx * dx + dy * dy
    if (distSq >= reach * reach) return 0f
    return 2.6f * (1f - sqrt(distSq) / reach)
}

private class Dust(
    val x: Float,
    val y: Float,
    val radius: Float,
    val phase: Float,
    val cycles: Int,
    val sway: Float,
)

private class Knot(
    val x: Float,
    val y: Float,
    val phase: Float,
    val orbit: Float,
    val radius: Float,
)

private const val TWO_PI = 6.2831855f
