package com.sukisu.hui.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Typography = Typography(
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp
    )
)

/**
 * The same typography with the title family shifted by a visual style.
 *
 * The shift is applied per role instead of through a wrapper style so layout, size and tracking
 * of every role stay untouched; a delta of 0 returns the base object unchanged.
 */
fun huiTypography(weightDelta: Int): Typography {
    if (weightDelta == 0) return Typography
    return Typography.copy(
        displayLarge = Typography.displayLarge.shiftWeight(weightDelta),
        displayMedium = Typography.displayMedium.shiftWeight(weightDelta),
        displaySmall = Typography.displaySmall.shiftWeight(weightDelta),
        headlineLarge = Typography.headlineLarge.shiftWeight(weightDelta),
        headlineMedium = Typography.headlineMedium.shiftWeight(weightDelta),
        headlineSmall = Typography.headlineSmall.shiftWeight(weightDelta),
        titleLarge = Typography.titleLarge.shiftWeight(weightDelta),
        titleMedium = Typography.titleMedium.shiftWeight(weightDelta),
        titleSmall = Typography.titleSmall.shiftWeight(weightDelta),
    )
}

/** One role moved by [delta] steps of 100, clamped to the range [FontWeight] accepts. */
private fun TextStyle.shiftWeight(delta: Int): TextStyle {
    val weight = (fontWeight?.weight ?: 400) + delta * 100
    return copy(fontWeight = FontWeight(weight.coerceIn(100, 900)))
}
