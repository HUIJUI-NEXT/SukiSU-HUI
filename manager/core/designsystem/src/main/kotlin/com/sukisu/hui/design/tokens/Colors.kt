package com.sukisu.hui.design.tokens

import androidx.compose.ui.graphics.Color

/**
 * Brand palette. Seeds are used to build the full Material 3 scheme in [HuiTheme];
 * they are not consumed directly by feature code.
 */
object HuiBrand {
    /** Primary seed — deep indigo. */
    val primary = Color(0xFF3D5AFE)

    /** Accent seed — mint cyan. */
    val accent = Color(0xFF00E5C0)

    /** Tertiary seed — violet haze, used for highlights only. */
    val tertiary = Color(0xFF7C4DFF)
}

/** Semantic state colors. Identical in light and dark for legibility. */
object HuiState {
    val granted = Color(0xFF34C759)
    val denied = Color(0xFFFF5252)
    val pending = Color(0xFFFFB020)
    val inactive = Color(0xFF9E9E9E)
    val danger = Color(0xFFFF5252)
    val warn = Color(0xFFFFB020)
    val info = Color(0xFF3D5AFE)

    val grantedContainer = Color(0x2634C759)
    val deniedContainer = Color(0x26FF5252)
    val pendingContainer = Color(0x26FFB020)
    val inactiveContainer = Color(0x1F9E9E9E)
    val dangerContainer = Color(0x26FF5252)
}

/** Pure black surfaces for OLED mode. */
object HuiBlack {
    val surface = Color(0xFF000000)
    val surfaceContainer = Color(0xFF0A0A0C)
    val surfaceContainerHigh = Color(0xFF121216)
    val surfaceContainerHighest = Color(0xFF1A1A1F)
    val outline = Color(0xFF2A2A31)
}
