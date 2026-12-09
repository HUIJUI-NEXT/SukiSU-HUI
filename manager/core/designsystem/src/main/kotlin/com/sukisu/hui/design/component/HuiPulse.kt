package com.sukisu.hui.design.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.sukisu.hui.design.theme.HuiMotionLevel
import com.sukisu.hui.design.theme.LocalHuiMotionLevel

/**
 * Breathing multiplier for live status dots.
 *
 * Returns 1f — the resting value — whenever motion is off or the dot is inactive, so an
 * inactive dot allocates no animation at all. Only the alpha of a single small box changes,
 * which is a draw-phase property, so this costs no layout.
 */
@Composable
fun huiPulseAlpha(active: Boolean, periodMs: Int = 2000): Float {
    val level = LocalHuiMotionLevel.current
    if (!active || level != HuiMotionLevel.Full) return 1f
    val transition = rememberInfiniteTransition(label = "huiPulse")
    val alpha by transition.animateFloat(
        initialValue = 0.40f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = periodMs / 2, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "huiPulseAlpha",
    )
    return alpha
}
