package com.hui.agent.ui.neu

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** HyperNeuMorphic 玻璃态令牌（Mesh 光斑 + 半透叠加 + 渐变描边）。 */
data class MeshSpot(
    val xFraction: Float, val yFraction: Float, val color: Color, val radiusFraction: Float,
)

data class GlassTokens(
    val meshBase: Color, val meshSpots: List<MeshSpot>,
    val tintConvex: Color, val tintConcave: Color,
    val borderHi: Color, val borderLo: Color,
    val innerHighlight: Color, val outerShadow: Color,
    val textPrimary: Color, val textSecondary: Color, val textTertiary: Color,
)

val DarkGlassTokens = GlassTokens(
    meshBase = Color(0xFF0A1120),
    meshSpots = listOf(
        MeshSpot(0.94f, 0.02f, Color(0x353852B5), 0.82f),
        MeshSpot(0.02f, 0.72f, Color(0x15288897), 0.74f),
        MeshSpot(0.55f, 1.07f, Color(0x102D38A0), 0.72f),
    ),
    tintConvex = Color(0xEB191F32),
    tintConcave = Color(0x24000000),
    borderHi = Color(0x344F6190),
    borderLo = Color(0x2635456C),
    innerHighlight = Color(0x12FFFFFF),
    outerShadow = Color(0x24000000),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xC7FFFFFF),
    textTertiary = Color(0x8CFFFFFF),
)

val LightGlassTokens = GlassTokens(
    meshBase = Color(0xFFF5F8FE),
    meshSpots = listOf(
        MeshSpot(0.94f, 0.01f, Color(0x2E5162F4), 0.84f),
        MeshSpot(0.02f, 0.65f, Color(0x152CB9B2), 0.73f),
        MeshSpot(0.85f, 0.98f, Color(0x24F2ADCC), 0.62f),
    ),
    tintConvex = Color(0xEBFFFFFF),
    tintConcave = Color(0x12000000),
    borderHi = Color(0x9CFFFFFF),
    borderLo = Color(0x25465EA7),
    innerHighlight = Color(0x80FFFFFF),
    outerShadow = Color(0x09435C94),
    textPrimary = Color(0xFF1A1B1E),
    textSecondary = Color(0xB31A1B1E),
    textTertiary = Color(0x801A1B1E),
)

val LocalGlassTokens = staticCompositionLocalOf { DarkGlassTokens }

fun glassTokensFor(isDark: Boolean): GlassTokens = if (isDark) DarkGlassTokens else LightGlassTokens
