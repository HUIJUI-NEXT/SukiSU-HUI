package com.sukisu.hui.design.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Static layers of [HuiLaunchSequence]: orbital field, portrait, wordmark.
 *
 * Every function here is a pure function of the progress values the entry point computes, so the
 * entrance timeline stays single-sourced. No `delay`, no easing and no phase constant lives in
 * this file — each one is passed in — which is what keeps the sequence frame-identical after
 * the split.
 */

@Composable
internal fun LaunchOrbitField(
    accent: Color,
    portraitSize: Dp,
    spin: Float,
    orbitIn: Float,
    ringsT: Float,
    burstT: Float,
    reduced: Boolean,
) {
    Canvas(Modifier.fillMaxSize()) {
        val cx = size.width / 2f
        val cy = size.height / 2f - 24f
        val r = (portraitSize.toPx()) * 0.95f

        // Two arcs of different sweep and speed, drawn as strokes with round caps.
        drawArc(
            color = accent.copy(alpha = 0.55f * orbitIn),
            startAngle = spin,
            sweepAngle = 96f,
            useCenter = false,
            topLeft = Offset(cx - r, cy - r),
            size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
            style = Stroke(width = 3f, cap = StrokeCap.Round),
        )
        drawArc(
            color = accent.copy(alpha = 0.28f * orbitIn),
            startAngle = -spin * 1.6f + 120f,
            sweepAngle = 130f,
            useCenter = false,
            topLeft = Offset(cx - r * 0.78f, cy - r * 0.78f),
            size = androidx.compose.ui.geometry.Size(r * 1.56f, r * 1.56f),
            style = Stroke(width = 1.6f, cap = StrokeCap.Round),
        )

        // --- pulse rings leaving the portrait
        if (!reduced) {
            repeat(3) { i ->
                val off = i * 0.12f
                val p = ((ringsT - off) / (1f - off)).coerceIn(0f, 1f)
                if (p > 0f && p < 1f) {
                    drawCircle(
                        color = accent.copy(alpha = (1f - p) * 0.34f),
                        radius = r * 0.55f + r * 0.75f * p,
                        center = Offset(cx, cy),
                        style = Stroke(width = 2f * (1f - p) + 0.6f),
                    )
                }
            }
        }

        // --- particle burst, golden-angle distributed
        if (!reduced && burstT > 0f) {
            val count = 18
            repeat(count) { i ->
                val angle = i * 2.39996f // golden angle in radians
                val speed = 0.55f + (i % 5) * 0.11f
                val dist = r * (0.5f + burstT * speed * 1.5f)
                val alpha = (1f - burstT) * 0.65f
                val px = cx + cos(angle) * dist
                val py = cy + sin(angle) * dist
                drawCircle(
                    color = accent.copy(alpha = alpha),
                    radius = (2.4f - burstT * 1.6f).coerceAtLeast(0.6f),
                    center = Offset(px, py),
                )
            }
        }
    }
}

@Composable
internal fun LaunchPortrait(
    portrait: Painter,
    portraitSize: Dp,
    logoIn: Float,
    reduced: Boolean,
) {
    Image(
        painter = portrait,
        contentDescription = null,
        modifier = Modifier
            .size(portraitSize)
            .graphicsLayer {
                // 0.7 → 1.0 with a 3% overshoot for weight.
                val base = 0.70f + 0.30f * logoIn
                val overshoot = if (reduced || logoIn >= 1f) 0f else {
                    sin(logoIn * PI.toFloat()) * 0.03f
                }
                val s = base + overshoot
                scaleX = s
                scaleY = s
                alpha = logoIn
                rotationZ = if (reduced) 0f else (1f - logoIn) * -12f
                translationY = (1f - logoIn) * (if (reduced) 0f else 56f) * density
            },
    )
}

@Composable
internal fun LaunchWordmark(
    wordmark: String,
    accent: Color,
    wordT: Float,
) {
    // Wordmark: letters rise and fade in sequence. One timeline, no per-letter coroutine.
    val letters = wordmark.length.coerceAtLeast(1)
    androidx.compose.material3.Text(
        text = buildAnnotatedString {
            wordmark.forEachIndexed { i, ch ->
                val start = i.toFloat() / letters * 0.62f
                val local = ((wordT - start) / 0.38f).coerceIn(0f, 1f)
                withStyle(
                    SpanStyle(
                        color = accent.copy(alpha = 0.10f + 0.90f * local),
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 2.sp,
                    ),
                ) { append(ch) }
            }
        },
        style = MaterialTheme.typography.displaySmall,
    )
}
