package com.hui.agent.ui.theme

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.hui.agent.ui.neu.DarkHyperColors
import com.hui.agent.ui.neu.GlassBackdrop
import com.hui.agent.ui.neu.LightHyperColors
import com.hui.agent.ui.neu.LocalGlassTokens
import com.hui.agent.ui.neu.LocalHyperColors
import com.hui.agent.ui.neu.glassTokensFor
import com.hui.agent.ui.theme.HuiColors.DarkScheme
import com.hui.agent.ui.theme.HuiColors.LightScheme

/** Four theme modes from the spec; FollowWallpaper falls back to brand on API < 31. */
enum class HuiThemeMode { LIGHT, DARK, FOLLOW_SYSTEM, FOLLOW_WALLPAPER }

val LocalHuiSemanticColors = staticCompositionLocalOf { LightSemanticColors }
val LocalHuiThemeMode = staticCompositionLocalOf { HuiThemeMode.FOLLOW_SYSTEM }
val LocalReduceMotion = staticCompositionLocalOf { false }

@Immutable
data class HuiExtendedColors(
    val semantic: HuiSemanticColors,
    val diffAddedContent: Color,
    val diffAddedContainer: Color,
    val diffRemovedContent: Color,
    val diffRemovedContainer: Color,
    val codeBlockBackground: Color,
    val terminalBackground: Color,
    val focusRing: Color,
)

val LocalHuiColors = staticCompositionLocalOf<HuiExtendedColors> {
    HuiExtendedColors(
        semantic = LightSemanticColors,
        diffAddedContent = LightSemanticColors.diffAddedContent,
        diffAddedContainer = LightSemanticColors.diffAddedContainer,
        diffRemovedContent = LightSemanticColors.diffRemovedContent,
        diffRemovedContainer = LightSemanticColors.diffRemovedContainer,
        codeBlockBackground = Color(0xFFE9EDF5),
        terminalBackground = Color(0xFFE9EDF5),
        focusRing = Color(0xFF285D9D),
    )
}

private fun brandScheme(dark: Boolean): ColorScheme = if (dark) DarkScheme else LightScheme

private fun dynamicScheme(context: android.content.Context, dark: Boolean): ColorScheme? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    return runCatching {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }.getOrNull()
}

/** Animate every role with a 180ms Standard tween; no navigation state rebuild. */
@Composable
private fun animateScheme(target: ColorScheme, spec: androidx.compose.animation.core.FiniteAnimationSpec<Color>): ColorScheme =
    target.copy(
        primary = animateColorAsState(target.primary, spec, label = "primary").value,
        onPrimary = animateColorAsState(target.onPrimary, spec, label = "onPrimary").value,
        primaryContainer = animateColorAsState(target.primaryContainer, spec, label = "primaryContainer").value,
        onPrimaryContainer = animateColorAsState(target.onPrimaryContainer, spec, label = "onPrimaryContainer").value,
        secondary = animateColorAsState(target.secondary, spec, label = "secondary").value,
        onSecondary = animateColorAsState(target.onSecondary, spec, label = "onSecondary").value,
        secondaryContainer = animateColorAsState(target.secondaryContainer, spec, label = "secondaryContainer").value,
        onSecondaryContainer = animateColorAsState(target.onSecondaryContainer, spec, label = "onSecondaryContainer").value,
        tertiary = animateColorAsState(target.tertiary, spec, label = "tertiary").value,
        onTertiary = animateColorAsState(target.onTertiary, spec, label = "onTertiary").value,
        tertiaryContainer = animateColorAsState(target.tertiaryContainer, spec, label = "tertiaryContainer").value,
        onTertiaryContainer = animateColorAsState(target.onTertiaryContainer, spec, label = "onTertiaryContainer").value,
        background = animateColorAsState(target.background, spec, label = "background").value,
        onBackground = animateColorAsState(target.onBackground, spec, label = "onBackground").value,
        surface = animateColorAsState(target.surface, spec, label = "surface").value,
        onSurface = animateColorAsState(target.onSurface, spec, label = "onSurface").value,
        surfaceVariant = animateColorAsState(target.surfaceVariant, spec, label = "surfaceVariant").value,
        onSurfaceVariant = animateColorAsState(target.onSurfaceVariant, spec, label = "onSurfaceVariant").value,
        surfaceContainerLowest = animateColorAsState(target.surfaceContainerLowest, spec, label = "cLowest").value,
        surfaceContainerLow = animateColorAsState(target.surfaceContainerLow, spec, label = "cLow").value,
        surfaceContainer = animateColorAsState(target.surfaceContainer, spec, label = "cMid").value,
        surfaceContainerHigh = animateColorAsState(target.surfaceContainerHigh, spec, label = "cHigh").value,
        surfaceContainerHighest = animateColorAsState(target.surfaceContainerHighest, spec, label = "cHighest").value,
        outline = animateColorAsState(target.outline, spec, label = "outline").value,
        outlineVariant = animateColorAsState(target.outlineVariant, spec, label = "outlineVariant").value,
        error = animateColorAsState(target.error, spec, label = "error").value,
        errorContainer = animateColorAsState(target.errorContainer, spec, label = "errorContainer").value,
        onError = animateColorAsState(target.onError, spec, label = "onError").value,
        onErrorContainer = animateColorAsState(target.onErrorContainer, spec, label = "onErrorContainer").value,
        inverseSurface = animateColorAsState(target.inverseSurface, spec, label = "invSurface").value,
        inverseOnSurface = animateColorAsState(target.inverseOnSurface, spec, label = "invOnSurface").value,
        inversePrimary = animateColorAsState(target.inversePrimary, spec, label = "invPrimary").value,
        scrim = target.scrim,
    )

@Composable
fun HuiTheme(
    mode: HuiThemeMode = HuiThemeMode.FOLLOW_SYSTEM,
    wallpaperPath: String? = null,
    wallpaperIsVideo: Boolean = false,
    wallpaperBlur: Int = 18,
    wallpaperAlpha: Float = 1f,
    wallpaperDim: Float = 0.30f,
    reduceMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        HuiThemeMode.LIGHT -> false
        HuiThemeMode.DARK -> true
        HuiThemeMode.FOLLOW_SYSTEM, HuiThemeMode.FOLLOW_WALLPAPER -> isSystemInDarkTheme()
    }
    val context = LocalContext.current

    val hyper = if (dark) DarkHyperColors else LightHyperColors
    val raw = if (mode == HuiThemeMode.FOLLOW_WALLPAPER) dynamicScheme(context, dark) else null
    val target = raw ?: brandScheme(dark)
    val osReduced = !android.animation.ValueAnimator.areAnimatorsEnabled()
    val reduced = reduceMotion || osReduced || com.hui.agent.ui.state.AppVisibility.resumed < 2

    val spec = tween<Color>(durationMillis = HuiMotion.ThemeSwitchMs, easing = HuiMotion.Standard)
    val scheme = if (reduced) target else animateScheme(target, spec)

    val semantic = if (dark) DarkSemanticColors else LightSemanticColors
    val ext = HuiExtendedColors(
        semantic = semantic,
        diffAddedContent = semantic.diffAddedContent,
        diffAddedContainer = semantic.diffAddedContainer,
        diffRemovedContent = semantic.diffRemovedContent,
        diffRemovedContainer = semantic.diffRemovedContainer,
        codeBlockBackground = scheme.surfaceContainer,
        terminalBackground = scheme.surfaceContainer,
        focusRing = scheme.primary,
    )

    CompositionLocalProvider(
        LocalHuiSemanticColors provides semantic,
        LocalHuiColors provides ext,
        LocalReduceMotion provides reduced,
        LocalHuiThemeMode provides mode,
        LocalOrbitPalette provides if (dark) DarkOrbitPalette else LightOrbitPalette,
        LocalHyperColors provides hyper,
        LocalGlassTokens provides glassTokensFor(dark),
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = HuiTypography,
            shapes = HuiShapeSet,
        ) {
            // 透明 Scaffold 不会自动为未包在 Surface 中的标题、正文设置正确的深色前景。
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides scheme.onSurface) {
                Box(Modifier.fillMaxSize()) {
                    GlassBackdrop(
                        dark = dark, wallpaperPath = wallpaperPath, wallpaperIsVideo = wallpaperIsVideo,
                        blurDp = wallpaperBlur, alpha = wallpaperAlpha, dim = wallpaperDim,
                    )
                    content()
                }
            }
        }
    }
}
