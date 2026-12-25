package com.hui.agent.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hui.agent.ui.theme.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

enum class OrbitSurface { Raised, Soft, Hero, Accent, Quiet }
enum class OrbitTone { Indigo, Aqua, Violet, Peach, Rose, Neutral }

/**
 * Three visible planes: ambient canvas, inset grouping and raised surfaces.
 * Only the raised plane has an ambient shadow. Active work adds a subtle rim pulse,
 * never perpetual motion on resting lists or while the app is in the background.
 */
@Composable
fun Modifier.orbitSurface(level: OrbitSurface = OrbitSurface.Raised, radius: Dp = 22.dp, glow: Boolean = false): Modifier {
    val p = LocalOrbitPalette.current
    val reduced = LocalReduceMotion.current
    val pulse = if (glow && !reduced) rememberInfiniteTransition(label = "orbit-edge-glow").animateFloat(
        .42f, .84f, infiniteRepeatable(tween(HuiMotion.CursorBreathMs, easing = HuiMotion.Standard), RepeatMode.Reverse), label = "orbit-edge-light",
    ) else null
    val spec = remember(level, p.isDark) { OrbitSurfaceSpec(level, p.isDark) }
    return this.drawWithCache {
        val r = minOf(radius.toPx(), minOf(size.width, size.height) / 2f)
        val corner = CornerRadius(r, r)
        val face = Brush.verticalGradient(listOf(spec.top, spec.bottom), endY = size.height)
        val sheen = Brush.linearGradient(listOf(Color.White.copy(alpha = if (p.isDark) .024f else .48f), Color.Transparent), Offset.Zero, Offset(size.width * .7f, size.height * .6f))
        val rim = if (level == OrbitSurface.Hero) Brush.horizontalGradient(listOf(Color.White.copy(alpha = .30f), Color(0xFF7AF0E0).copy(alpha = .34f), Color.White.copy(alpha = .12f)))
        else Brush.verticalGradient(listOf(if (p.isDark) Color.White.copy(alpha = .14f) else Color.White.copy(alpha = .95f), p.hairline.copy(alpha = .78f)), endY = size.height)
        val halo = if (!p.isDark && level == OrbitSurface.Raised && !glow) Brush.verticalGradient(listOf(p.shadow.copy(alpha = .075f), p.shadow.copy(alpha = .025f), Color.Transparent)) else null
        onDrawBehind {
            if (halo != null) drawRoundRect(halo, Offset(0f, 5.dp.toPx()), size, corner)
            drawRoundRect(face, cornerRadius = corner)
            drawRoundRect(sheen, cornerRadius = corner)
            drawRoundRect(rim, cornerRadius = corner, style = Stroke(width = if (level == OrbitSurface.Raised) .85.dp.toPx() else 1.dp.toPx()))
        }
    }.clip(RoundedCornerShape(radius))
}

private data class OrbitSurfaceSpec(val level: OrbitSurface, val dark: Boolean) {
    private val p get() = if (dark) DarkOrbitPalette else LightOrbitPalette
    val top get() = when (level) {
        OrbitSurface.Raised -> p.raisedTop
        OrbitSurface.Soft -> p.softTop
        OrbitSurface.Hero -> p.heroStart
        OrbitSurface.Accent -> p.indigoSoft
        OrbitSurface.Quiet -> Color.Transparent
    }
    val bottom get() = when (level) {
        OrbitSurface.Raised -> p.raisedBottom
        OrbitSurface.Soft -> p.softBottom
        OrbitSurface.Hero -> p.heroMid
        OrbitSurface.Accent -> p.indigoSoft
        OrbitSurface.Quiet -> Color.Transparent
    }
}

@Composable
fun OrbitToneColors(tone: OrbitTone): Pair<Color, Color> {
    val p = LocalOrbitPalette.current
    return when (tone) {
        OrbitTone.Indigo -> Color(0xFF4554E3) to Color.White
        OrbitTone.Aqua -> (if (p.isDark) Color(0xFF3ABDB2) else Color(0xFF8DE8DE)) to (if (p.isDark) Color(0xFF062D2B) else Color(0xFF035E59))
        OrbitTone.Violet -> (if (p.isDark) Color(0xFF9F8BFA) else Color(0xFFDCD4FF)) to (if (p.isDark) Color(0xFF221750) else Color(0xFF4933A4))
        OrbitTone.Peach -> (if (p.isDark) Color(0xFFE3A58C) else Color(0xFFFFD9C5)) to (if (p.isDark) Color(0xFF461E10) else Color(0xFF8E411E))
        OrbitTone.Rose -> (if (p.isDark) Color(0xFFE7A1BE) else Color(0xFFFAD2E0)) to (if (p.isDark) Color(0xFF4D1D30) else Color(0xFF8F3455))
        OrbitTone.Neutral -> p.indigoSoft to p.indigoOnSoft
    }
}

@Composable
fun OrbitTile(icon: HuiGlyphKey, tone: OrbitTone, modifier: Modifier = Modifier, size: Dp = 42.dp) {
    val (bg, fg) = OrbitToneColors(tone)
    Box(modifier.size(size).clip(RoundedCornerShape(size * .32f)).background(Brush.linearGradient(listOf(bg.copy(alpha = .96f), bg.copy(alpha = .82f))))
        .border(.75.dp, Color.White.copy(alpha = if (LocalOrbitPalette.current.isDark) .16f else .52f), RoundedCornerShape(size * .32f)), contentAlignment = Alignment.Center) {
        HuiGlyph(icon, Modifier.size(size * .52f), fg)
    }
}

@Composable
fun OrbitPressBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    role: Role = Role.Button,
    onClickLabel: String? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val reduced = LocalReduceMotion.current
    val scale by animateFloatAsState(if (pressed && enabled && !reduced) HuiMotion.PressedScale else 1f,
        if (reduced) snap() else HuiMotion.GentleSpring, label = "orbit-press")
    Box(modifier.graphicsLayer { scaleX = scale; scaleY = scale }.clickable(source, indication = LocalIndication.current, enabled = enabled, role = role,
        onClickLabel = onClickLabel, onClick = onClick), content = content)
}

/**
 * Staggered entrance for a screen's primary groups. Index is local to the group,
 * capped so a returning list never feels slow; static history stays static.
 */
@Composable
fun Modifier.orbitReveal(index: Int = 0): Modifier {
    if (LocalReduceMotion.current) return this
    val progress = remember { Animatable(0f) }
    LaunchedEffect(progress) {
        delay((index.coerceIn(0, 6) * HuiMotion.StaggerMs).toLong())
        progress.animateTo(1f, tween(HuiMotion.EnterMs, easing = HuiMotion.Expressive))
    }
    return graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * HuiMotion.RevealOffsetDp.dp.toPx()
        scaleX = .985f + progress.value * .015f
        scaleY = .985f + progress.value * .015f
    }
}

@Composable
fun OrbitEyebrow(text: String, modifier: Modifier = Modifier, color: Color = LocalOrbitPalette.current.indigoOnSoft) {
    Text(text, modifier, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = .7.sp, fontWeight = FontWeight.Bold), color = color, maxLines = 1)
}

@Composable
fun OrbitSectionTitle(title: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = LocalOrbitPalette.current.ink)
        trailing?.invoke()
    }
}

@Composable
fun OrbitBadge(text: String, tone: OrbitTone, modifier: Modifier = Modifier) {
    val p = LocalOrbitPalette.current
    val (bg, fg) = when (tone) {
        OrbitTone.Indigo -> p.indigoSoft to p.indigoOnSoft
        OrbitTone.Aqua -> p.aquaSoft to p.aquaDeep
        OrbitTone.Violet -> p.violetSoft to p.violetDeep
        OrbitTone.Peach -> p.peachSoft to p.peachDeep
        OrbitTone.Rose -> p.roseSoft to p.rose
        OrbitTone.Neutral -> p.softBottom to p.muted
    }
    Box(modifier.clip(HuiShapes.badge).background(bg).padding(horizontal = 8.dp, vertical = 4.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = fg, maxLines = 2)
    }
}

/** A progress line with a brief travelling highlight, strictly only while work is running. */
@Composable
fun OrbitActivityLine(active: Boolean, modifier: Modifier = Modifier) {
    val p = LocalOrbitPalette.current
    val reduced = LocalReduceMotion.current
    val transition = if (active && !reduced) rememberInfiniteTransition(label = "orbit-activity").animateFloat(
        0f, 1f, infiniteRepeatable(tween(HuiMotion.ToolSpinMs, easing = LinearEasing), RepeatMode.Restart), label = "orbit-activity-phase",
    ) else null
    Canvas(modifier.fillMaxWidth().height(2.dp).clearAndSetSemantics {}) {
        drawRect(p.hairline.copy(alpha = .45f))
        val phase = transition?.value ?: .46f
        if (active) {
            val w = size.width * .29f
            val x = phase * (size.width + w) - w
            drawRoundRect(Brush.horizontalGradient(listOf(Color.Transparent, p.indigo, p.aqua, Color.Transparent), startX = x, endX = x + w),
                Offset(x, 0f), Size(w, size.height), CornerRadius(size.height, size.height))
        }
    }
}

@Composable
fun OrbitHeroBackdrop(modifier: Modifier = Modifier, showMascot: Boolean = true) {
    val p = LocalOrbitPalette.current
    Box(modifier.clip(RoundedCornerShape(26.dp))) {
        Canvas(Modifier.matchParentSize().clearAndSetSemantics {}) {
            val cx = size.width * .81f
            val cy = size.height * .47f
            val radius = minOf(size.height * .44f, size.width * .23f)
            drawRect(Brush.linearGradient(listOf(p.heroStart, p.heroMid, p.heroEnd), start = Offset.Zero, end = Offset(size.width, size.height)))
            drawCircle(Brush.radialGradient(listOf(Color(0x80688DFF), Color.Transparent), Offset(cx, cy), radius * 2.2f), radius * 2.2f, Offset(cx, cy))
            for (dx in listOf(-.36f, .37f, .85f, 1.06f)) for (dy in listOf(-.15f, .2f, .74f, 1.05f)) {
                drawCircle(Color.White.copy(alpha = .24f), .7.dp.toPx(), Offset(size.width * dx, size.height * dy))
            }
        }
        if (showMascot) OrbitArt(showMascot = true)
    }
}
