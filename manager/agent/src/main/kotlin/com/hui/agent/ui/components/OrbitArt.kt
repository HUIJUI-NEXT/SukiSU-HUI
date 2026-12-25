package com.hui.agent.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.hui.agent.R
import com.hui.agent.ui.theme.HuiMotion
import com.hui.agent.ui.theme.LocalReduceMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The split H doubles as a pair of angled code strokes. */
@Composable
fun HuiMonogram(modifier: Modifier = Modifier) {
    Canvas(modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(
        Brush.linearGradient(listOf(Color(0xFF7A8CFF), Color(0xFF4352E1), Color(0xFF2932A0)))
    )) {
        fun point(x: Float, y: Float) = Offset(size.width * x, size.height * y)
        val w = size.width * .095f
        drawLine(Color.White, point(.39f, .26f), point(.26f, .74f), w, StrokeCap.Round)
        drawLine(Color.White, point(.74f, .26f), point(.61f, .74f), w, StrokeCap.Round)
        drawLine(Color.White, point(.35f, .5f), point(.65f, .5f), w, StrokeCap.Round)
        drawCircle(Color(0xFF93F5E4), size.width * .054f, point(.75f, .26f))
    }
}

/** All movement stays in the draw/layer phase; the list, buttons and labels stay still. */
@Composable
fun BoxScope.OrbitArt(showMascot: Boolean) {
    val reduced = LocalReduceMotion.current
    val drift = if (!reduced) rememberInfiniteTransition(label = "orbit").animateFloat(
        0f, 1f, infiniteRepeatable(tween(HuiMotion.OrbitDriftMs, easing = LinearEasing), RepeatMode.Restart),
        label = "orbit-phase",
    ) else null
    val enter = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(reduced) {
        if (reduced) enter.snapTo(1f) else enter.animateTo(1f, tween(HuiMotion.OrbitEntryMs, easing = HuiMotion.Standard))
    }
    Canvas(Modifier.matchParentSize()) {
        val phase = (drift?.value ?: 0f) * 2 * PI
        val origin = Offset(size.width * .795f, size.height * .5f)
        val r = minOf(size.width * .179f, size.height * .36f)
        drawCircle(Brush.radialGradient(listOf(Color(0x805ECFFF), Color.Transparent), origin, r * 2.2f), r * 2.2f, origin)
        val ink = Color.White
        for (i in 0..12) for (j in 0..11) {
            val point = Offset(size.width - i * 14.dp.toPx(), 7.dp.toPx() + j * 14.dp.toPx())
            if (point.x > size.width * .50f) drawCircle(ink.copy(alpha = .16f), .65.dp.toPx(), point)
        }
        rotate(-26f, origin) {
            for (i in 0..2) {
                val x = r * (1.56f + .4f * i)
                val y = r * (.85f + .33f * i)
                drawOval(ink.copy(alpha = .3f - i * .075f), origin - Offset(x, y), Size(x * 2, y * 2),
                    style = Stroke(.85.dp.toPx()))
            }
            val angle = phase + .9
            val planet = origin + Offset(r * 1.56f * cos(angle).toFloat(), r * .85f * sin(angle).toFloat())
            drawCircle(Color(0x4066F5DE), 7.dp.toPx(), planet)
            drawCircle(Color(0xFFABF8EE), 3.dp.toPx(), planet)
        }
        fun star(x: Float, y: Float, radius: Float) {
            val a = Offset(size.width * x, size.height * y)
            val s = radius.dp.toPx() * (.95f + .15f * sin(phase + y).toFloat())
            val p = Path().apply {
                moveTo(a.x, a.y - s)
                quadraticTo(a.x, a.y, a.x + s, a.y)
                quadraticTo(a.x, a.y, a.x, a.y + s)
                quadraticTo(a.x, a.y, a.x - s, a.y)
                quadraticTo(a.x, a.y, a.x, a.y - s)
            }
            drawPath(p, ink.copy(alpha = .88f))
        }
        star(.605f, .21f, 6f); star(.93f, .19f, 9f); star(.64f, .80f, 8f); star(.885f, .89f, 4f)
    }
    if (showMascot) {
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            Image(painterResource(R.drawable.hui_mascot), null,
                Modifier.fillMaxWidth(.41f).aspectRatio(1f).graphicsLayer {
                    val phase = (drift?.value ?: 0f) * 2 * PI
                    translationY = sin(phase).toFloat() * 3.dp.toPx() + (1f - enter.value) * 10.dp.toPx()
                    rotationZ = if (reduced) 0f else cos(phase).toFloat() * 1.8f
                    scaleX = 1.12f + .1f * enter.value
                    scaleY = scaleX
                    alpha = enter.value
                })
        }
    }
}
