package com.sukisu.hui.design.motion

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.sukisu.hui.design.theme.HuiMotionLevel
import com.sukisu.hui.design.theme.LocalHuiMotionLevel
import com.sukisu.hui.design.tokens.HuiMotion

/**
 * A coordinated transform: several properties move as one transition instead of each one
 * owning its own `animate*AsState`.
 *
 * Why this exists: three separate `animateFloatAsState` calls for scale, alpha and lift each
 * allocate a coroutine and a snapshot observer, and they can finish at different times so the
 * motion looks smeared. One [updateTransition] drives all three from the same clock, which is
 * both cheaper and visually tighter.
 *
 * @param active the single piece of state that drives the whole transform
 */
@Composable
fun Modifier.huiCoordinated(
    active: Boolean,
    pressedScale: Float = 0.97f,
    pressedAlpha: Float = 0.92f,
    pressedLiftDp: Float = 2f,
): Modifier {
    val level = LocalHuiMotionLevel.current
    if (level == HuiMotionLevel.Off) return this

    val transition = updateTransition(targetState = active, label = "huiCoordinated")
    val spec = if (level == HuiMotionLevel.Reduced) {
        tween<Float>(HuiMotion.Fast)
    } else {
        spring(dampingRatio = 0.75f, stiffness = 520f)
    }

    val scale by transition.animateFloat(
        transitionSpec = { spec },
        label = "scale",
    ) { on -> if (on) pressedScale else 1f }

    val alpha by transition.animateFloat(
        transitionSpec = { spec },
        label = "alpha",
    ) { on -> if (on) pressedAlpha else 1f }

    val lift by transition.animateFloat(
        transitionSpec = { spec },
        label = "lift",
    ) { on -> if (on) pressedLiftDp else 0f }

    return graphicsLayer {
        scaleX = scale
        scaleY = scale
        this.alpha = alpha
        shadowElevation = lift * density
    }
}
