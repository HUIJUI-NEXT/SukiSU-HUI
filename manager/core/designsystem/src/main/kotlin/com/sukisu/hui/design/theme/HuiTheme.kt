package com.sukisu.hui.design.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.sukisu.hui.design.style.HuiStyleTokens
import com.sukisu.hui.design.style.HuiVisualStyle
import com.sukisu.hui.design.style.LocalHuiVisualStyle
import com.sukisu.hui.design.style.cornerSize
import com.sukisu.hui.design.style.titleWeight
import com.sukisu.hui.design.style.tokens
import com.sukisu.hui.design.tokens.HuiBrand
import com.sukisu.hui.design.tokens.HuiRadius
import com.sukisu.hui.design.tokens.HuiState

/** Global motion budget switch, driven by OS "remove animations" + user preference. */
enum class HuiMotionLevel { Full, Reduced, Off }

val LocalHuiMotionLevel = staticCompositionLocalOf { HuiMotionLevel.Full }

val LocalPureBlack = staticCompositionLocalOf { false }

private val LightScheme: ColorScheme = lightColorScheme(
    primary = HuiBrand.primary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE1FF),
    onPrimaryContainer = Color(0xFF001158),
    inversePrimary = Color(0xFFB8C3FF),
    secondary = Color(0xFF00A38D),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFB8F5EA),
    onSecondaryContainer = Color(0xFF00201B),
    tertiary = HuiBrand.tertiary,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEADDFF),
    onTertiaryContainer = Color(0xFF21005D),
    background = Color(0xFFFAF9FD),
    onBackground = Color(0xFF1A1B21),
    surface = Color(0xFFFAF9FD),
    onSurface = Color(0xFF1A1B21),
    surfaceVariant = Color(0xFFE3E1EC),
    onSurfaceVariant = Color(0xFF46464F),
    outline = Color(0xFF777680),
    outlineVariant = Color(0xFFC7C5D0),
    error = HuiState.denied,
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF4F3F9),
    surfaceContainer = Color(0xFFEFEEF4),
    surfaceContainerHigh = Color(0xFFE9E8EE),
    surfaceContainerHighest = Color(0xFFE3E2E8),
    surfaceDim = Color(0xFFDAD9DF),
    surfaceBright = Color(0xFFFAF9FD),
)

private val DarkScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFFB8C3FF),
    onPrimary = Color(0xFF00218A),
    primaryContainer = Color(0xFF1B37B8),
    onPrimaryContainer = Color(0xFFDDE1FF),
    inversePrimary = HuiBrand.primary,
    secondary = Color(0xFF5AE6CE),
    onSecondary = Color(0xFF00382F),
    secondaryContainer = Color(0xFF005146),
    onSecondaryContainer = Color(0xFFB8F5EA),
    tertiary = Color(0xFFD0BCFF),
    onTertiary = Color(0xFF381E72),
    tertiaryContainer = Color(0xFF4F378B),
    onTertiaryContainer = Color(0xFFEADDFF),
    background = Color(0xFF121318),
    onBackground = Color(0xFFE4E1E9),
    surface = Color(0xFF121318),
    onSurface = Color(0xFFE4E1E9),
    surfaceVariant = Color(0xFF46464F),
    onSurfaceVariant = Color(0xFFC7C5D0),
    outline = Color(0xFF918F9A),
    outlineVariant = Color(0xFF46464F),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    surfaceContainerLowest = Color(0xFF0D0E13),
    surfaceContainerLow = Color(0xFF1A1B21),
    surfaceContainer = Color(0xFF1E1F25),
    surfaceContainerHigh = Color(0xFF282930),
    surfaceContainerHighest = Color(0xFF33343B),
    surfaceDim = Color(0xFF121318),
    surfaceBright = Color(0xFF383940),
)

/** OLED mode: only the surfaces that cover the viewport go fully black. */
private fun ColorScheme.asPureBlack(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0A0A0C),
    surfaceContainer = Color(0xFF101014),
    surfaceContainerHigh = Color(0xFF16161B),
    surfaceContainerHighest = Color(0xFF1C1C22),
    surfaceDim = Color.Black,
)

private val BaseTypography = Typography()

val HuiTypography: Typography = BaseTypography.copy(
    displaySmall = BaseTypography.displaySmall.copy(
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.02f).em,
    ),
    headlineMedium = BaseTypography.headlineMedium.copy(
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.01f).em,
    ),
    headlineSmall = BaseTypography.headlineSmall.copy(
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.01f).em,
    ),
    titleLarge = BaseTypography.titleLarge.copy(
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.005f).em,
    ),
    titleMedium = BaseTypography.titleMedium.copy(
        fontWeight = FontWeight.SemiBold,
    ),
    titleSmall = BaseTypography.titleSmall.copy(
        fontWeight = FontWeight.Medium,
    ),
    labelLarge = BaseTypography.labelLarge.copy(
        fontWeight = FontWeight.Medium,
    ),
    labelSmall = BaseTypography.labelSmall.copy(
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.04f.em,
    ),
    bodySmall = BaseTypography.bodySmall.copy(
        lineHeight = 18.sp,
    ),
    bodyMedium = BaseTypography.bodyMedium.copy(
        lineHeight = 21.sp,
    ),
)

/** Numeric readouts: tabular feel from wide tracking, no custom font needed yet. */
val HuiNumericStyle = TextStyle(
    fontWeight = FontWeight.SemiBold,
    fontSize = 24.sp,
    lineHeight = 30.sp,
    letterSpacing = (-0.01f).em,
)

val HuiShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(HuiRadius.tag),
    small = androidx.compose.foundation.shape.RoundedCornerShape(HuiRadius.small),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(HuiRadius.inner),
    large = androidx.compose.foundation.shape.RoundedCornerShape(HuiRadius.card),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(HuiRadius.header),
)

@Composable
fun HuiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    pureBlack: Boolean = false,
    motionLevel: HuiMotionLevel = HuiMotionLevel.Full,
    visualStyle: HuiVisualStyle = HuiVisualStyle.CLASSIC,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val supportsDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val base: ColorScheme = when {
        dynamicColor && supportsDynamic ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

        darkTheme -> DarkScheme
        else -> LightScheme
    }

    val scheme = if (darkTheme && pureBlack) base.asPureBlack() else base

    // Remembered per skin so a recomposition without a skin change reuses the same instances,
    // which keeps MaterialTheme from invalidating its subtree on every frame.
    val styleTokens = visualStyle.tokens()
    val shapes = remember(visualStyle) { styleTokens.applyToShapes(HuiShapes) }
    val typography = remember(visualStyle) { styleTokens.applyToTypography(HuiTypography) }

    MaterialTheme(
        colorScheme = scheme,
        typography = typography,
        shapes = shapes,
    ) {
        CompositionLocalProvider(
            LocalHuiMotionLevel provides motionLevel,
            LocalPureBlack provides (darkTheme && pureBlack),
            LocalHuiVisualStyle provides visualStyle,
            content = content,
        )
    }
}

/** Corner table for a skin. The identity skin returns [base] itself, so nothing re-measures. */
private fun HuiStyleTokens.applyToShapes(base: Shapes): Shapes {
    if (cornerScale == 1f) return base
    return Shapes(
        extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(cornerSize(HuiRadius.tag)),
        small = androidx.compose.foundation.shape.RoundedCornerShape(cornerSize(HuiRadius.small)),
        medium = androidx.compose.foundation.shape.RoundedCornerShape(cornerSize(HuiRadius.inner)),
        large = androidx.compose.foundation.shape.RoundedCornerShape(cornerSize(HuiRadius.card)),
        extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(cornerSize(HuiRadius.header)),
    )
}

/** Title weights for a skin. The identity skin keeps the shared typography untouched. */
private fun HuiStyleTokens.applyToTypography(base: Typography): Typography {
    if (titleWeightDelta == 0) return base
    return base.copy(
        displaySmall = shift(base.displaySmall),
        headlineMedium = shift(base.headlineMedium),
        headlineSmall = shift(base.headlineSmall),
        titleLarge = shift(base.titleLarge),
        titleMedium = shift(base.titleMedium),
        titleSmall = shift(base.titleSmall),
    )
}

private fun HuiStyleTokens.shift(style: TextStyle): TextStyle =
    style.copy(fontWeight = titleWeight(style.fontWeight))

