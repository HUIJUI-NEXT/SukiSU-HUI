/*
 * SukiSU HUI — design tokens.
 * Every visual constant in the app resolves here. No literal dp/sp outside this file.
 */
package com.sukisu.hui.design.tokens

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 4dp base scale. Page padding 16, card gap 12, group gap 24. */
object HuiSpacing {
    val xxs: Dp = 2.dp
    val xs: Dp = 4.dp
    val s: Dp = 8.dp
    val m: Dp = 12.dp
    val l: Dp = 16.dp
    val xl: Dp = 24.dp
    val xxl: Dp = 32.dp

    val page: Dp = 16.dp
    val cardGap: Dp = 12.dp
    val groupGap: Dp = 24.dp
    val cardPadding: Dp = 16.dp
}

object HuiRadius {
    val tag: Dp = 8.dp
    val small: Dp = 12.dp
    val inner: Dp = 16.dp
    val button: Dp = 20.dp
    val card: Dp = 24.dp
    val header: Dp = 28.dp
    val sheet: Dp = 28.dp
    val dialog: Dp = 28.dp
}

/** Motion budget in ms. Anything above [Emphasized] needs review. */
object HuiMotion {
    const val Fast = 120
    const val Standard = 220
    const val Container = 320
    const val Emphasized = 480
    const val StaggerStep = 40
    const val Shimmer = 1200

    const val SpringDamping = 0.80f
    const val SpringStiffness = 380f
    const val SpatialDamping = 0.85f
    const val SpatialStiffness = 300f
}

object HuiSize {
    val headerMinHeight: Dp = 148.dp
    val rowHeight: Dp = 56.dp
    val touchTarget: Dp = 48.dp
    val iconSmall: Dp = 18.dp
    val icon: Dp = 24.dp
    val iconLarge: Dp = 28.dp
    val avatar: Dp = 40.dp
    val pillHeight: Dp = 24.dp
    val dot: Dp = 8.dp
    val dragHandleWidth: Dp = 32.dp
    val dragHandleHeight: Dp = 4.dp
    val hairline: Dp = 1.dp
}

object HuiAlpha {
    const val disabled = 0.38f
    const val secondary = 0.72f
    const val tertiary = 0.60f
    const val gradientOverlay = 0.18f
    const val pressed = 0.12f
    const val scrim = 0.32f
}
