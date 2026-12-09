package com.sukisu.hui.design.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver

/**
 * A built-in palette.
 *
 * Deliberately seed-only: the four seeds below are enough to derive every Material 3 role, so a
 * theme is four colours and three strings, not a 40-line colour scheme. That keeps the catalog
 * cheap to extend and impossible to get internally inconsistent.
 */
data class HuiPalette(
    val id: String,
    val name: String,
    val tagline: String,
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val glow: Color = secondary,
)

/**
 * Themes shipped in the APK.
 *
 * Miku is the flagship: its cyan-green is the most recognisable colour in this space, and it is
 * the one seed that looks right on both a black and a white background without adjustment.
 */
object HuiBuiltinThemes {

    val Miku = HuiPalette(
        id = "miku",
        name = "初音未来",
        tagline = "39 · 电音青绿",
        primary = Color(0xFF39C5BB),
        secondary = Color(0xFF00E5C0),
        tertiary = Color(0xFF7CE0D3),
        glow = Color(0xFF39C5BB),
    )

    val Sakura = HuiPalette(
        id = "sakura",
        name = "樱",
        tagline = "淡粉 · 春日",
        primary = Color(0xFFE86A8A),
        secondary = Color(0xFFFFB7C5),
        tertiary = Color(0xFFF48FB1),
        glow = Color(0xFFFF8FA3),
    )

    val Cyber = HuiPalette(
        id = "cyber",
        name = "赛博",
        tagline = "霓虹紫 · 深空",
        primary = Color(0xFF7C4DFF),
        secondary = Color(0xFF00E5FF),
        tertiary = Color(0xFFFF2E88),
        glow = Color(0xFFB388FF),
    )

    val Glacier = HuiPalette(
        id = "glacier",
        name = "冰川",
        tagline = "冰蓝 · 冷静",
        primary = Color(0xFF2E7DFF),
        secondary = Color(0xFF6FD3FF),
        tertiary = Color(0xFF9BB8FF),
        glow = Color(0xFF6FD3FF),
    )

    val Sunset = HuiPalette(
        id = "sunset",
        name = "落日",
        tagline = "橙紫 · 渐层",
        primary = Color(0xFFFF7A45),
        secondary = Color(0xFFFFB86B),
        tertiary = Color(0xFFC86BFF),
        glow = Color(0xFFFF9A5C),
    )

    val Amber = HuiPalette(
        id = "amber",
        name = "琥珀",
        tagline = "暖金 · 复古",
        primary = Color(0xFFC9982F),
        secondary = Color(0xFFE8C86A),
        tertiary = Color(0xFF8D6E3A),
        glow = Color(0xFFE8C86A),
    )

    val Aurora = HuiPalette(
        id = "aurora",
        name = "极光",
        tagline = "绿紫 · 高空",
        primary = Color(0xFF34D399),
        secondary = Color(0xFF8B5CF6),
        tertiary = Color(0xFF38BDF8),
        glow = Color(0xFF34D399),
    )

    val Mono = HuiPalette(
        id = "mono",
        name = "墨",
        tagline = "无彩 · 极简",
        primary = Color(0xFF4A4A52),
        secondary = Color(0xFF8A8A96),
        tertiary = Color(0xFF2A2A31),
        glow = Color(0xFF6E6E7A),
    )

    val all: List<HuiPalette> = listOf(Miku, Sakura, Cyber, Glacier, Sunset, Amber, Aurora, Mono)

    fun byId(id: String): HuiPalette = all.firstOrNull { it.id == id } ?: Miku
}

/**
 * Derive a full Material 3 scheme from a palette.
 *
 * Container roles are mixed toward the surface rather than toward white, otherwise every dark
 * theme ends up with the same grey cards and the seed stops mattering.
 */
fun HuiPalette.toColorScheme(dark: Boolean): ColorScheme = if (dark) {
    darkColorScheme(
        primary = primary,
        onPrimary = Color(0xFF05100F),
        primaryContainer = primary.copy(alpha = 0.24f).compositeOver(Color(0xFF121318)),
        onPrimaryContainer = primary.copy(alpha = 0.92f).compositeOver(Color.White),
        secondary = secondary,
        onSecondary = Color(0xFF07130F),
        secondaryContainer = secondary.copy(alpha = 0.22f).compositeOver(Color(0xFF121318)),
        onSecondaryContainer = secondary,
        tertiary = tertiary,
        onTertiary = Color(0xFF0A0A12),
        background = Color(0xFF121318),
        onBackground = Color(0xFFE4E1E9),
        surface = Color(0xFF121318),
        onSurface = Color(0xFFE4E1E9),
        surfaceVariant = Color(0xFF46464F),
        onSurfaceVariant = Color(0xFFC7C5D0),
        outline = Color(0xFF918F9A),
        outlineVariant = Color(0xFF46464F),
        surfaceContainerLowest = Color(0xFF0D0E13),
        surfaceContainerLow = Color(0xFF1A1B21),
        surfaceContainer = Color(0xFF1E1F25),
        surfaceContainerHigh = Color(0xFF282930),
        surfaceContainerHighest = Color(0xFF33343B),
    )
} else {
    lightColorScheme(
        primary = primary,
        onPrimary = Color.White,
        primaryContainer = primary.copy(alpha = 0.16f).compositeOver(Color.White),
        onPrimaryContainer = primary.copy(alpha = 0.85f).compositeOver(Color.Black),
        secondary = secondary,
        onSecondary = Color.White,
        secondaryContainer = secondary.copy(alpha = 0.18f).compositeOver(Color.White),
        onSecondaryContainer = secondary.copy(alpha = 0.80f).compositeOver(Color.Black),
        tertiary = tertiary,
        onTertiary = Color.White,
        background = Color(0xFFFAF9FD),
        onBackground = Color(0xFF1A1B21),
        surface = Color(0xFFFAF9FD),
        onSurface = Color(0xFF1A1B21),
        surfaceVariant = Color(0xFFE3E1EC),
        onSurfaceVariant = Color(0xFF46464F),
        outline = Color(0xFF777680),
        outlineVariant = Color(0xFFC7C5D0),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF4F3F9),
        surfaceContainer = Color(0xFFEFEEF4),
        surfaceContainerHigh = Color(0xFFE9E8EE),
        surfaceContainerHighest = Color(0xFFE3E2E8),
    )
}