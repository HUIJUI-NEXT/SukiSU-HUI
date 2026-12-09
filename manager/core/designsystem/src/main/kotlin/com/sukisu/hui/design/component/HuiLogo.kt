package com.sukisu.hui.design.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import com.sukisu.hui.design.theme.HuiMotionLevel
import com.sukisu.hui.design.theme.HuiPalette
import com.sukisu.hui.design.theme.LocalHuiMotionLevel
import com.sukisu.hui.design.tokens.HuiMotion
import com.sukisu.hui.design.tokens.HuiRadius
import com.sukisu.hui.design.tokens.HuiSpacing
import kotlinx.coroutines.delay

/**
 * The mascot, animated.
 *
 * Three effects stacked, each on its own property so they never fight for the same one:
 *   1. entrance — scale 0.86 → 1.0 and fade, once
 *   2. idle float — ±3dp vertical drift, 2.6s, ease-in-out
 *   3. glow — a soft radial halo behind the art whose alpha breathes
 *
 * All of it is draw-phase (`graphicsLayer` + a background brush), so the logo costs zero
 * recomposition and zero layout while it idles. Motion level Off collapses it to a static image.
 */
@Composable
fun HuiAnimatedLogo(
    painter: Painter,
    modifier: Modifier = Modifier,
    size: Dp = 96.dp,
    glowColor: Color = MaterialTheme.colorScheme.secondary,
    floatAmplitude: Dp = 3.dp,
    contentDescription: String? = null,
) {
    val level = LocalHuiMotionLevel.current

    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (level == HuiMotionLevel.Full) delay(80)
        entered = true
    }
    val entrance by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (level == HuiMotionLevel.Full) HuiMotion.Emphasized else HuiMotion.Fast,
            easing = FastOutSlowInEasing,
        ),
        label = "logoEntrance",
    )

    val floatOffset: Float
    val glowAlpha: Float
    if (level == HuiMotionLevel.Full) {
        val transition = rememberInfiniteTransition(label = "logoIdle")
        val f by transition.animateFloat(
            initialValue = -1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(2600, easing = LinearEasing),
                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
            ),
            label = "logoFloat",
        )
        val g by transition.animateFloat(
            initialValue = 0.28f,
            targetValue = 0.62f,
            animationSpec = infiniteRepeatable(
                animation = tween(1800, easing = FastOutSlowInEasing),
                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
            ),
            label = "logoGlow",
        )
        floatOffset = f
        glowAlpha = g
    } else {
        floatOffset = 0f
        glowAlpha = 0.40f
    }

    val scale = if (level == HuiMotionLevel.Full) 0.86f + 0.14f * entrance else 1f

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        // Halo: a radial gradient behind the art, drawn once, alpha animated.
        Box(
            modifier = Modifier
                .size(size * 1.35f)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            glowColor.copy(alpha = glowAlpha * 0.55f),
                            glowColor.copy(alpha = 0f),
                        ),
                    ),
                    shape = RoundedCornerShape(percent = 50),
                ),
        )
        Image(
            painter = painter,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    alpha = entrance
                    scaleX = scale
                    scaleY = scale
                    translationY = floatOffset * floatAmplitude.toPx()
                },
        )
    }
}

/** Vector overload, so a caller can pass an ImageVector without wrapping it. */
@Composable
fun HuiAnimatedLogo(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 96.dp,
    tint: Color = MaterialTheme.colorScheme.primary,
    contentDescription: String? = null,
) {
    val painter = rememberVectorPainter(icon)
    HuiAnimatedLogo(
        painter = painter,
        modifier = modifier,
        size = size,
        glowColor = tint,
        contentDescription = contentDescription,
    )
}

/**
 * A palette swatch row that animates its three colours in sequence.
 *
 * The stagger is what makes a grid of eight palettes readable at a glance: the eye follows the
 * sweep and lands on the accent, instead of seeing eight identical cards.
 */
@Composable
fun HuiPaletteStrip(
    palette: HuiPalette,
    modifier: Modifier = Modifier,
    height: Dp = 48.dp,
) {
    val level = LocalHuiMotionLevel.current
    var shown by remember(palette.id) { mutableStateOf(false) }
    LaunchedEffect(palette.id) {
        if (level != HuiMotionLevel.Full) {
            shown = true
        } else {
            delay(60)
            shown = true
        }
    }
    val p by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (level == HuiMotionLevel.Full) HuiMotion.Container else HuiMotion.Fast,
            easing = FastOutSlowInEasing,
        ),
        label = "paletteStrip",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(HuiRadius.inner)),
    ) {
        listOf(palette.primary, palette.secondary, palette.tertiary).forEachIndexed { index, color ->
            Box(
                modifier = Modifier
                    .weight(if (index == 0) 1.4f else 1f)
                    .fillMaxWidth()
                    .background(color)
                    .graphicsLayer {
                        alpha = (p * 1.6f - index * 0.3f).coerceIn(0f, 1f)
                        translationY = (1f - p) * 6.dp.toPx() * (index + 1)
                    },
            )
        }
    }
}

/** Card for one palette: strip, name, tagline, and an applied marker. */
@Composable
fun HuiPaletteCard(
    palette: HuiPalette,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(HuiRadius.card)
    val border = if (selected) palette.primary else Color.Transparent
    androidx.compose.material3.Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = if (selected) {
            androidx.compose.foundation.BorderStroke(2.dp, border)
        } else {
            null
        },
    ) {
        Column(Modifier.padding(HuiSpacing.m)) {
            HuiPaletteStrip(palette, height = 44.dp)
            Spacer(Modifier.height(HuiSpacing.s))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = palette.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = palette.tagline,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(palette.secondary, RoundedCornerShape(percent = 50)),
                    )
                }
            }
        }
    }
}