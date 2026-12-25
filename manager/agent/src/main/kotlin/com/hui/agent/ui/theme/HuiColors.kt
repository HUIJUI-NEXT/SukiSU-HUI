package com.hui.agent.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** Orbit: indigo actions on an ice neutral canvas; teal is a secondary, not a status. */
object HuiColors {
    val LightSeed = Color(0xFF414CD8)
    val DarkSeed = Color(0xFFB7BEFF)

    val LightScheme: ColorScheme = lightColorScheme(
        primary = LightSeed, onPrimary = Color.White,
        primaryContainer = Color(0xFFE7EBFF), onPrimaryContainer = Color(0xFF3039A3),
        inversePrimary = DarkSeed,
        secondary = Color(0xFF694AB3), onSecondary = Color.White,
        secondaryContainer = Color(0xFFF0E9FF), onSecondaryContainer = Color(0xFF50328F),
        tertiary = Color(0xFF006F68), onTertiary = Color.White,
        tertiaryContainer = Color(0xFFD5F6F0), onTertiaryContainer = Color(0xFF005A55),
        background = Color(0xFFF5F8FE), onBackground = Color(0xFF121A30),
        surface = Color.White, onSurface = Color(0xFF121A30),
        surfaceVariant = Color(0xFFE8EEF8), onSurfaceVariant = Color(0xFF54627D),
        surfaceTint = LightSeed,
        inverseSurface = Color(0xFF2D3139), inverseOnSurface = Color(0xFFEFF2F8),
        error = Color(0xFFA12C3B), onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFE2E6), onErrorContainer = Color(0xFF410912),
        outline = Color(0xFF78839B), outlineVariant = Color(0xFFD7DEEE),
        scrim = Color(0xFF000000),
        surfaceBright = Color(0xFFF8F9FD), surfaceDim = Color(0xFFD8DDE7),
        surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF2F5FC),
        surfaceContainer = Color(0xFFE8EEF8), surfaceContainerHigh = Color(0xFFDFE7F3),
        surfaceContainerHighest = Color(0xFFD7E0EE),
    )

    val DarkScheme: ColorScheme = darkColorScheme(
        primary = DarkSeed, onPrimary = Color(0xFF1B226A),
        primaryContainer = Color(0xFF30386C), onPrimaryContainer = Color(0xFFE3E6FF),
        inversePrimary = LightSeed,
        secondary = Color(0xFFB5C8E3), onSecondary = Color(0xFF203148),
        secondaryContainer = Color(0xFF374961), onSecondaryContainer = Color(0xFFD5E4FA),
        tertiary = Color(0xFF78E1D4), onTertiary = Color(0xFF003B39),
        tertiaryContainer = Color(0xFF104541), onTertiaryContainer = Color(0xFFACF7ED),
        background = Color(0xFF0A1120), onBackground = Color(0xFFEDF2FF),
        surface = Color(0xFF151F33), onSurface = Color(0xFFEDF2FF),
        surfaceVariant = Color(0xFF2E3B56), onSurfaceVariant = Color(0xFFB5C3DC),
        surfaceTint = DarkSeed,
        inverseSurface = Color(0xFFE1E5EE), inverseOnSurface = Color(0xFF2D3139),
        error = Color(0xFFFFAFB8), onError = Color(0xFF590F20),
        errorContainer = Color(0xFF4D252D), onErrorContainer = Color(0xFFFFE2E6),
        outline = Color(0xFF919CB8), outlineVariant = Color(0xFF38415D),
        scrim = Color(0xFF000000),
        surfaceBright = Color(0xFF33405C), surfaceDim = Color(0xFF0A1120),
        surfaceContainerLowest = Color(0xFF070D19), surfaceContainerLow = Color(0xFF121C30),
        surfaceContainer = Color(0xFF1D2A42), surfaceContainerHigh = Color(0xFF263651),
        surfaceContainerHighest = Color(0xFF304260),
    )
}

/** Pair of foreground + container colors with >= 4.5:1 contrast against surface/container. */
@Immutable
data class SemanticColorPair(val content: Color, val container: Color)

/** Side-effect + result colors. Never recomputed from the wallpaper. */
@Immutable
data class HuiSemanticColors(
    val readOnly: SemanticColorPair,
    val worldMutating: SemanticColorPair,
    val success: SemanticColorPair,
    val failed: SemanticColorPair,
    val blocked: SemanticColorPair,
    val diffAddedContent: Color,
    val diffAddedContainer: Color,
    val diffRemovedContent: Color,
    val diffRemovedContainer: Color,
)

val LightSemanticColors = HuiSemanticColors(
    readOnly = SemanticColorPair(Color(0xFF465263), Color(0xFFE5EAF1)),
    worldMutating = SemanticColorPair(Color(0xFF8B3F11), Color(0xFFFFE5D5)),
    success = SemanticColorPair(Color(0xFF20623F), Color(0xFFDCF4E5)),
    failed = SemanticColorPair(Color(0xFFA12C3B), Color(0xFFFFE2E6)),
    blocked = SemanticColorPair(Color(0xFF795000), Color(0xFFFFF0CB)),
    diffAddedContent = Color(0xFF1E6040), diffAddedContainer = Color(0xFFE3F5E9),
    diffRemovedContent = Color(0xFF9C2B3C), diffRemovedContainer = Color(0xFFFDE8EB),
)

val DarkSemanticColors = HuiSemanticColors(
    readOnly = SemanticColorPair(Color(0xFFBCC8D8), Color(0xFF293443)),
    worldMutating = SemanticColorPair(Color(0xFFFFB88B), Color(0xFF482816)),
    success = SemanticColorPair(Color(0xFF9BE0B2), Color(0xFF173B2A)),
    failed = SemanticColorPair(Color(0xFFFFAFB8), Color(0xFF4D252D)),
    blocked = SemanticColorPair(Color(0xFFF8D180), Color(0xFF453416)),
    diffAddedContent = Color(0xFF9BE0B2), diffAddedContainer = Color(0xFF193429),
    diffRemovedContent = Color(0xFFFFAFB8), diffRemovedContainer = Color(0xFF3C242D),
)
