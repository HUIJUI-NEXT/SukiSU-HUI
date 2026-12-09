package com.sukisu.hui.design.style

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sukisu.hui.design.tokens.HuiRadius
import com.sukisu.hui.design.tokens.HuiSize

/**
 * The surface skins the design system ships.
 *
 * The enum only names a skin. Every visual consequence is a row in [tokens], so a fourth skin
 * is one enum entry, one token row and one label — no component changes. [CLASSIC] is the
 * identity skin: all of its tokens are neutral and every helper in this file returns its input
 * unchanged for it, which keeps existing devices rendering exactly what they rendered before
 * the skins existed.
 */
enum class HuiVisualStyle(val key: String) {
    CLASSIC("classic"),
    AURORA("aurora"),
    PAPER("paper");

    companion object {
        /** Parse a persisted key. Missing or unknown keys fall back to the identity skin. */
        fun fromKey(key: String?): HuiVisualStyle =
            entries.firstOrNull { it.key == key } ?: CLASSIC
    }
}

/**
 * Numeric deltas a skin applies on top of the shared tokens.
 *
 * [cornerScale] multiplies a corner radius, [elevationScale] a tonal elevation, [surfaceAlpha]
 * the opacity of an opaque surface colour. [borderAlpha] is the border opacity, and 0 means
 * "no border at all" — that is what makes CLASSIC identical to the pre-skin rendering.
 * [titleWeightDelta] counts 100-weight steps, [backgroundTintAlpha] is the page wash.
 */
data class HuiStyleTokens(
    val cornerScale: Float,
    val elevationScale: Float,
    val surfaceAlpha: Float,
    val borderAlpha: Float,
    val titleWeightDelta: Int,
    val backgroundTintAlpha: Float,
)

/**
 * The token table: one skin, six numbers, no colours of its own.
 *
 * AURORA is the luminous skin — rounder corners, taller elevation, translucent surfaces, a
 * bright accent hairline and one step of extra title weight. PAPER is the flat skin — tighter
 * corners, no elevation, opaque surfaces, a neutral hairline and one step less title weight.
 */
fun HuiVisualStyle.tokens(): HuiStyleTokens = when (this) {
    HuiVisualStyle.CLASSIC -> HuiStyleTokens(1f, 1f, 1f, 0f, 0, 0f)
    HuiVisualStyle.AURORA -> HuiStyleTokens(1.85f, 1.6f, 0.84f, 0.42f, 1, 0.08f)
    HuiVisualStyle.PAPER -> HuiStyleTokens(0.45f, 0f, 1f, 0.20f, -1, 0f)
}

/** The skin in effect. Provided once at the theme root, defaulted to the identity skin. */
val LocalHuiVisualStyle = staticCompositionLocalOf { HuiVisualStyle.CLASSIC }

/** Tokens of the skin in effect, for a component that needs more than [HuiStyleSurface]. */
@Composable
fun huiStyleTokens(): HuiStyleTokens = LocalHuiVisualStyle.current.tokens()

/** True when the skin asks for no decoration, so a caller can take the cheap path. */
val HuiStyleTokens.isNeutral: Boolean
    get() = cornerScale == 1f &&
        elevationScale == 1f &&
        surfaceAlpha == 1f &&
        borderAlpha == 0f &&
        titleWeightDelta == 0 &&
        backgroundTintAlpha == 0f

/** Scale a corner radius. The identity skin returns the radius unchanged. */
fun HuiStyleTokens.cornerSize(radius: Dp): Dp = radius * cornerScale

/** Scale a tonal elevation. A flat skin collapses it to 0dp. */
fun HuiStyleTokens.elevationLevel(level: Dp): Dp = level * elevationScale

/** Apply the surface alpha to an existing colour role; never invents a colour. */
fun HuiStyleTokens.surfaceColor(base: Color): Color =
    if (surfaceAlpha >= 1f) base else base.copy(alpha = base.alpha * surfaceAlpha)

/** Page wash behind content, derived from an existing role. Transparent when the skin has none. */
fun HuiStyleTokens.backgroundTint(tint: Color): Color =
    if (backgroundTintAlpha <= 0f) Color.Transparent else tint.copy(alpha = backgroundTintAlpha)

/** Shift a title weight by [titleWeightDelta], clamped to the range [FontWeight] accepts. */
fun HuiStyleTokens.titleWeight(base: FontWeight?): FontWeight? {
    if (titleWeightDelta == 0) return base
    val shifted = (base?.weight ?: 400) + titleWeightDelta * 100
    return FontWeight(shifted.coerceIn(100, 900))
}

/**
 * Border for a skin, assembled from two roles the theme already owns instead of a new colour:
 * a luminous skin outlines with [accent], a flat skin with [neutral], the identity skin with
 * nothing.
 */
fun HuiVisualStyle.borderStroke(
    neutral: Color,
    accent: Color,
    width: Dp = HuiSize.hairline,
): BorderStroke? = when (this) {
    HuiVisualStyle.CLASSIC -> null
    HuiVisualStyle.AURORA -> BorderStroke(width, accent.copy(alpha = tokens().borderAlpha))
    HuiVisualStyle.PAPER -> BorderStroke(width, neutral.copy(alpha = tokens().borderAlpha))
}

/**
 * Surface treatment as a modifier, for a container that already owns its content.
 *
 * Returns `this` untouched for the identity skin, so a screen that opts in does not change the
 * rendering it had before the skins existed.
 */
@Composable
fun Modifier.huiStyleSurface(
    radius: Dp = HuiRadius.card,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    neutralBorder: Color = MaterialTheme.colorScheme.outlineVariant,
    accentBorder: Color = MaterialTheme.colorScheme.primary,
): Modifier {
    val style = LocalHuiVisualStyle.current
    val tokens = style.tokens()
    if (tokens.isNeutral) return this
    val shape = RoundedCornerShape(tokens.cornerSize(radius))
    val stroke = style.borderStroke(neutralBorder, accentBorder)
    val tint = tokens.backgroundTint(accentBorder)
    return this
        .clip(shape)
        .background(tokens.surfaceColor(color))
        .then(if (tint.alpha > 0f) Modifier.background(tint) else Modifier)
        .then(if (stroke != null) Modifier.border(stroke, shape) else Modifier)
}

/**
 * Surface that follows the skin: the container a component would otherwise build by hand, with
 * shape, alpha, border and elevation read from the token row of [LocalHuiVisualStyle].
 *
 * Screens opt in by replacing a plain `Surface` with this call; nothing else about the screen
 * changes, and under CLASSIC the rendered pixels are identical.
 */
@Composable
fun HuiStyleSurface(
    modifier: Modifier = Modifier,
    radius: Dp = HuiRadius.card,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor: Color = LocalContentColor.current,
    neutralBorder: Color = MaterialTheme.colorScheme.outlineVariant,
    accentBorder: Color = MaterialTheme.colorScheme.primary,
    tonalElevation: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalHuiVisualStyle.current
    val tokens = style.tokens()
    val tint = tokens.backgroundTint(accentBorder)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(tokens.cornerSize(radius)),
        color = tokens.surfaceColor(color),
        contentColor = contentColor,
        tonalElevation = tokens.elevationLevel(tonalElevation),
        border = style.borderStroke(neutralBorder, accentBorder),
    ) {
        Column(
            modifier = if (tint.alpha > 0f) {
                Modifier.fillMaxWidth().background(tint)
            } else {
                Modifier.fillMaxWidth()
            },
            content = content,
        )
    }
}
