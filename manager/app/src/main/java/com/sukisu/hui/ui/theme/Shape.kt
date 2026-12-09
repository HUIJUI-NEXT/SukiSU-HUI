package com.sukisu.hui.ui.theme

import com.sukisu.hui.design.tokens.HuiRadius
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

// Rounder than the Material defaults to give cards and dialogs a softer, distinct silhouette.
val Shapes = Shapes(
    extraSmall = RoundedCornerShape(HuiRadius.tag),
    small = RoundedCornerShape(HuiRadius.small),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(HuiRadius.card),
    extraLarge = RoundedCornerShape(32.dp),
)

/**
 * The same radius table reshaped by a visual style.
 *
 * A scale of 1 returns [Shapes] itself, so the identity style keeps the exact instances (and the
 * exact pixels) the app shipped with; only a skin that asks for rounder or tighter corners builds
 * a new table.
 */
fun huiShapes(scale: Float): Shapes =
    if (scale == 1f) {
        Shapes
    } else {
        Shapes(
            extraSmall = RoundedCornerShape(8.dp * scale),
            small = RoundedCornerShape(12.dp * scale),
            medium = RoundedCornerShape(18.dp * scale),
            large = RoundedCornerShape(24.dp * scale),
            extraLarge = RoundedCornerShape(32.dp * scale),
        )
    }
