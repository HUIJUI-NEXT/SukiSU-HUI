package com.sukisu.hui.design.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import com.sukisu.hui.design.theme.HuiMotionLevel
import com.sukisu.hui.design.theme.LocalHuiMotionLevel
import com.sukisu.hui.design.tokens.HuiMotion
import kotlinx.coroutines.delay

/**
 * Draw-phase motion.
 *
 * Everything in this file animates through [graphicsLayer], which is read during the draw
 * phase. That means no recomposition and no relayout per frame — the properties are read by
 * the renderer directly. Animating `Modifier.offset` or `Modifier.size` instead would re-run
 * layout for every frame of every animating node, which is where list jank comes from.
 *
 * All of it collapses to a no-op under [HuiMotionLevel.Off].
 */

/**
 * Press feedback: scale down to [pressedScale] while the pointer is down.
 *
 * Uses [InteractionSource] rather than a raw pointer modifier so it composes with
 * clickable/combinedClickable exactly once and never swallows the gesture.
 */
@Composable
fun Modifier.huiPressFeedback(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.972f,
): Modifier {
    val level = LocalHuiMotionLevel.current
    if (level == HuiMotionLevel.Off) return this

    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = if (level == HuiMotionLevel.Reduced) {
            tween(HuiMotion.Fast)
        } else {
            spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow,
            )
        },
        label = "huiPressScale",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Staggered entrance for grid cells and short lists.
 *
 * Index is clamped so a 40th item does not wait 1.6 s. Callers pass the item's position in the
 * current screen, not a global index.
 */
@Composable
fun Modifier.huiStaggeredEntrance(
    index: Int,
    maxStaggered: Int = 10,
    riseDp: Float = 12f,
): Modifier {
    val level = LocalHuiMotionLevel.current
    if (level == HuiMotionLevel.Off) return this

    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (level == HuiMotionLevel.Reduced) {
            armed = true
        } else {
            delay((index.coerceIn(0, maxStaggered) * HuiMotion.StaggerStep).toLong())
            armed = true
        }
    }

    val progress by animateFloatAsState(
        targetValue = if (armed) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (level == HuiMotionLevel.Reduced) {
                HuiMotion.Fast
            } else {
                HuiMotion.Container
            },
            easing = FastOutSlowInEasing,
        ),
        label = "huiStagger",
    )

    val scale = if (level == HuiMotionLevel.Reduced) 1f else 0.96f + 0.04f * progress
    val rise = if (level == HuiMotionLevel.Reduced) 0f else (1f - progress) * riseDp

    return graphicsLayer {
        alpha = progress
        scaleX = scale
        scaleY = scale
        translationY = rise * density
    }
}

/**
 * Decorative lift for draggable or long-pressed cards.
 *
 * [lift] is 0..1; the caller decides what raises it. Shadow radius is animated in the draw
 * phase through [graphicsLayer.shadowElevation], so it does not re-measure.
 */
@Composable
fun Modifier.huiLift(lift: Boolean, maxElevationDp: Float = 8f): Modifier {
    val level = LocalHuiMotionLevel.current
    val target = if (lift && level != HuiMotionLevel.Off) 1f else 0f
    val value by animateFloatAsState(
        targetValue = target,
        animationSpec = if (level == HuiMotionLevel.Reduced) {
            tween(HuiMotion.Fast)
        } else {
            spring(dampingRatio = 0.7f, stiffness = 500f)
        },
        label = "huiLift",
    )
    return graphicsLayer {
        val s = 1f + 0.02f * value
        scaleX = s
        scaleY = s
        shadowElevation = maxElevationDp * value * density
        this.alpha = 1f - 0.04f * value
    }
}

/**
 * Shimmer phase for skeletons. Returns 0..1 and loops only while composed and visible.
 *
 * A skeleton that is scrolled off screen stops being composed by LazyColumn, so the infinite
 * transition is torn down with it — no orphaned animation ticking against an invisible node.
 */
@Composable
fun huiShimmerPhase(periodMs: Int = HuiMotion.Shimmer): Float {
    val level = LocalHuiMotionLevel.current
    if (level == HuiMotionLevel.Off) return 0.5f
    val transition = rememberInfiniteTransition(label = "huiShimmer")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(periodMs, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "huiShimmerPhase",
    )
    return phase
}

/**
 * Horizontal shimmer sweep drawn as a gradient band, no alpha pulsing.
 *
 * Alpha pulsing forces a recomposition of the brush every frame; a translated gradient is
 * computed in [drawWithCache] and only invalidated when the phase bucket changes.
 */
@Composable
fun Modifier.huiShimmerSweep(
    base: androidx.compose.ui.graphics.Color,
    highlight: androidx.compose.ui.graphics.Color,
    periodMs: Int = HuiMotion.Shimmer,
): Modifier {
    val level = LocalHuiMotionLevel.current
    if (level == HuiMotionLevel.Off) return this
    val phase = huiShimmerPhase(periodMs)
    return drawWithCache {
        val band = size.width * 0.6f
        val start = -band + (size.width + band * 2f) * phase
        val brush = Brush.linearGradient(
            colors = listOf(base, highlight, base),
            start = Offset(start, 0f),
            end = Offset(start + band, 0f),
        )
        onDrawBehind { drawRect(brush) }
    }
}

/**
 * Count-up for numeric readouts.
 *
 * Returns the displayed integer; the caller formats it. Discrete by design — animating a
 * floating value into a text node re-lays-out on every frame, so the value is bucketed to
 * whole units and only changes when the integer changes.
 */
@Composable
fun huiCountUp(target: Int, durationMs: Int = 600): Int {
    val level = LocalHuiMotionLevel.current
    if (level == HuiMotionLevel.Off) return target
    val animatable = remember(target) { Animatable(0f) }
    LaunchedEffect(target) {
        animatable.animateTo(
            targetValue = target.toFloat(),
            animationSpec = tween(
                durationMillis = if (level == HuiMotionLevel.Reduced) HuiMotion.Fast else durationMs,
                easing = FastOutSlowInEasing,
            ),
        )
    }
    return animatable.value.toInt()
}
