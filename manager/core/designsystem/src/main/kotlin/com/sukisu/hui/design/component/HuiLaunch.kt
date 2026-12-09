package com.sukisu.hui.design.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sukisu.hui.design.theme.HuiMotionLevel
import com.sukisu.hui.design.theme.LocalHuiMotionLevel

/**
 * Opening sequence.
 *
 * The previous version failed for a reason worth writing down: between the portrait easing in
 * and the letters resolving, there was nothing moving except a 72dp rule growing. Over two
 * seconds that reads as a frozen frame with a fade attached — "潦草".
 *
 * This version keeps something in motion at every instant:
 *
 *   0.00–0.50  orbital arcs sweep in and settle into a ring around the mark (they rotate
 *              continuously afterwards, so the frame is never still)
 *   0.10–0.42  portrait scales 0.7 → 1.0 with a slight overshoot, rising 56dp
 *   0.25–0.75  three rings pulse outward from the portrait, staggered 90ms
 *   0.30–0.88  particle burst: 18 dots fly out and fade, golden-angle distributed
 *   0.55–1.00  wordmark letters rise into place, 55ms apart, each with its own opacity curve
 *   0.90–1.00  whole layer lifts 24dp and fades as it hands off
 *
 * All of it is driven by ONE [Animatable] on a single timeline, plus one infinite transition for
 * the ring rotation that outlives the entrance. Every property lands in `graphicsLayer` or a
 * draw call inside [LaunchOrbitField], so a frame costs no relayout and no recomposition of the
 * subtree.
 *
 * This function owns the clock and nothing else: every phase value is computed here once and
 * handed to the three static layers in HuiLaunchParts.kt, which never read the clock themselves.
 */
@Composable
fun HuiLaunchSequence(
    portrait: Painter,
    wordmark: String,
    accent: Color,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    portraitSize: Dp = 116.dp,
    totalMs: Int = 2400,
) {
    val level = LocalHuiMotionLevel.current

    if (level == HuiMotionLevel.Off) {
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(180L)
            onFinished()
        }
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Image(painter = portrait, contentDescription = null, modifier = Modifier.size(portraitSize))
        }
        return
    }

    val reduced = level == HuiMotionLevel.Reduced
    val duration = if (reduced) 1100 else totalMs

    // One clock for the entrance.
    val clock = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        clock.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = duration,
                easing = CubicBezierEasing(0.18f, 0f, 0.16f, 1f),
            ),
        )
        onFinished()
    }
    val t = clock.value

    // Independent clock for the orbital ring so it keeps turning after the entrance ends.
    val orbit = rememberInfiniteTransition(label = "orbit")
    val spin by orbit.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (reduced) 0 else 9000, easing = LinearEasing),
        ),
        label = "spin",
    )

    fun phase(start: Float, end: Float): Float =
        ((t - start) / (end - start)).coerceIn(0f, 1f)

    val ringsT = phase(0.25f, 0.75f)
    val burstT = phase(0.30f, 0.88f)
    val orbitIn = phase(0f, 0.50f).let { FastOutSlowInEasing.transform(it) }
    val logoIn = phase(0.10f, 0.42f).let { LinearOutSlowInEasing.transform(it) }
    val wordT = phase(0.55f, 1.0f)
    val exitT = phase(0.90f, 1f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .graphicsLayer {
                alpha = 1f - exitT
                translationY = if (reduced) 0f else -exitT * 24f * density
            },
        contentAlignment = Alignment.Center,
    ) {
        LaunchOrbitField(
            accent = accent,
            portraitSize = portraitSize,
            spin = spin,
            orbitIn = orbitIn,
            ringsT = ringsT,
            burstT = burstT,
            reduced = reduced,
        )

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            LaunchPortrait(
                portrait = portrait,
                portraitSize = portraitSize,
                logoIn = logoIn,
                reduced = reduced,
            )

            Spacer(Modifier.height(28.dp))

            LaunchWordmark(wordmark = wordmark, accent = accent, wordT = wordT)
        }
    }
}
