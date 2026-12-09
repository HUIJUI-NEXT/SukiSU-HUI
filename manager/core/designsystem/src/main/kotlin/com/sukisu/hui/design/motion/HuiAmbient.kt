package com.sukisu.hui.design.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import com.sukisu.hui.design.tokens.HuiMotion
import com.sukisu.hui.design.theme.HuiMotionLevel
import com.sukisu.hui.design.theme.LocalHuiMotionLevel
import kotlin.math.sin

/**
 * Ambient decoration layer.
 *
 * One Canvas behind the content drawing slow, cheap things: a breathing ring and a drifting
 * particle field. Everything is a single draw pass — no composable per particle, no per-item
 * state, no allocation in the frame loop. 28 particles cost less than one blurred card.
 *
 * Particle positions are a pure function of the clock plus a golden-ratio seed, so the field
 * looks scattered without a lookup table and without storing anything between frames.
 *
 * Motion level Off removes the layer entirely rather than freezing it: a static particle field
 * that does not move is just noise.
 */
@Composable
fun HuiAmbientField(
    color: Color,
    modifier: Modifier = Modifier,
    particleCount: Int = 28,
    ringRadiusFraction: Float = 0.42f,
) {
    val level = LocalHuiMotionLevel.current
    if (level == HuiMotionLevel.Off) return

    val slow = level != HuiMotionLevel.Reduced
    val transition = rememberInfiniteTransition(label = "ambient")

    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (slow) 24000 else 36000, easing = LinearEasing),
        ),
        label = "drift",
    )
    val breath by transition.animateFloat(
        initialValue = 0.30f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(5200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breath",
    )

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val cy = h * 0.22f

        val r1 = minOf(w, h) * ringRadiusFraction
        drawCircle(
            color = color.copy(alpha = 0.05f * breath),
            radius = r1 * (0.92f + 0.08f * breath),
            center = Offset(cx, cy),
            style = Stroke(width = 1.2f),
        )
        drawCircle(
            color = color.copy(alpha = 0.035f * (1f - breath)),
            radius = r1 * (1.10f + 0.10f * drift),
            center = Offset(cx, cy),
            style = Stroke(width = 1f),
        )

        repeat(particleCount) { i ->
            val seed = (i + 1) * 0.6180339887f
            val baseX = ((seed * 7.31f) % 1f) * w
            val baseY = ((seed * 13.77f) % 1f) * h
            val phase = (drift + seed) % 1f
            val rise = if (slow) h * 0.06f else 0f
            val x = baseX + sin(phase * 6.28318f + seed * 12f) * w * 0.018f
            val y = baseY - phase * rise
            val twinkle = 0.25f + 0.75f * ((sin(phase * 6.28318f * 3f + seed * 9f) + 1f) / 2f)
            drawCircle(
                color = color.copy(alpha = 0.10f * twinkle),
                radius = 0.8f + seed * 2.2f,
                center = Offset(x, y),
            )
        }
    }
}

/**
 * Shine sweep — a highlight that crosses a surface once per [trigger] change.
 *
 * The gradient is cached for the current bounds and translated during drawing.
 */
@Composable
fun Modifier.huiShineSweep(
    trigger: Any?,
    highlight: Color = Color.White,
    durationMs: Int = HuiMotion.Emphasized,
): Modifier {
    if (trigger == null || LocalHuiMotionLevel.current != HuiMotionLevel.Full) return this

    val sweep = remember(trigger) { Animatable(0f) }
    LaunchedEffect(sweep, durationMs) {
        sweep.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMs, easing = CubicBezierEasing(0.35f, 0f, 0.25f, 1f)),
        )
    }

    return drawWithCache {
        val band = size.width * 0.28f
        val tile = androidx.compose.ui.geometry.Size(band, size.height)
        val brush = Brush.horizontalGradient(
            colors = listOf(Color.Transparent, highlight.copy(alpha = 0.16f), Color.Transparent),
            startX = 0f,
            endX = band.coerceAtLeast(1f),
        )
        onDrawWithContent {
            drawContent()
            val progress = sweep.value
            if (progress > 0f && progress < 1f) {
                clipRect {
                    translate(left = (size.width + band) * progress - band) {
                        drawRect(brush = brush, size = tile)
                    }
                }
            }
        }
    }
}

/**
 * One-shot expanding rings around a focal point.
 *
 * Three rings leave the mascot when the screen opens, then stop. A loop would draw the eye
 * once and keep nagging; a single burst reads as an entrance and gets out of the way.
 */
@Composable
fun HuiBurstRipple(
    color: Color,
    modifier: Modifier = Modifier,
    rings: Int = 3,
    durationMs: Int = 1400,
) {
    val level = LocalHuiMotionLevel.current
    if (level == HuiMotionLevel.Off) return

    val clock = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        clock.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = if (level == HuiMotionLevel.Reduced) 600 else durationMs,
                easing = LinearOutSlowInEasing,
            ),
        )
    }

    Canvas(modifier) {
        val maxR = minOf(size.width, size.height) * 0.62f
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        repeat(rings) { i ->
            val offset = i * 0.16f
            val p = ((clock.value - offset) / (1f - offset)).coerceIn(0f, 1f)
            if (p <= 0f || p >= 1f) return@repeat
            drawCircle(
                color = color.copy(alpha = (1f - p) * 0.30f),
                radius = maxR * p,
                center = Offset(cx, cy),
                style = Stroke(width = 1.5f * (1f - p) + 0.5f),
            )
        }
    }
}