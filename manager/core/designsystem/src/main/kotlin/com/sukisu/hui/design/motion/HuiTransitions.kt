package com.sukisu.hui.design.motion

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.IntOffset
import com.sukisu.hui.design.theme.HuiMotionLevel
import com.sukisu.hui.design.theme.LocalHuiMotionLevel
import com.sukisu.hui.design.tokens.HuiMotion

/**
 * Motion vocabulary for HUI.
 *
 * Rules that every spec here obeys:
 *  - nothing exceeds [HuiMotion.Emphasized] (480 ms);
 *  - [HuiMotionLevel.Off] always collapses to an instant swap with no intermediate frame;
 *  - [HuiMotionLevel.Reduced] keeps opacity only and drops spatial movement, because
 *    translation is what triggers motion sickness, not cross-fades.
 */
object HuiTransitions {

    /** Standard decelerate curve: fast out of the gate, settles softly. */
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.70f, 0.10f, 1.00f)

    /** Accelerate curve for exits: leaves quickly so the next thing can arrive. */
    val EmphasizedAccelerate = CubicBezierEasing(0.30f, 0.00f, 0.80f, 0.15f)

    fun <T> fast(): FiniteAnimationSpec<T> =
        tween(HuiMotion.Fast, easing = LinearOutSlowInEasing)

    fun <T> standard(): FiniteAnimationSpec<T> =
        tween(HuiMotion.Standard, easing = FastOutSlowInEasing)

    fun <T> emphasized(): FiniteAnimationSpec<T> =
        tween(HuiMotion.Emphasized, easing = EmphasizedDecelerate)

    fun <T> spatial(): FiniteAnimationSpec<T> = spring(
        dampingRatio = HuiMotion.SpatialDamping,
        stiffness = HuiMotion.SpatialStiffness,
    )

    fun <T> snap(): FiniteAnimationSpec<T> = spring(
        dampingRatio = HuiMotion.SpringDamping,
        stiffness = HuiMotion.SpringStiffness,
    )
}

/** The direction a content swap travels; drives which slide is used. */
enum class SwapAxis { Vertical, Horizontal, None }

/**
 * Content swap that respects the global motion budget.
 *
 * [HuiMotionLevel.Off] renders the target directly with no [AnimatedContent] frame at all,
 * so a user who disabled animations pays nothing — no extra composition, no lambda capture.
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
fun <S> HuiAnimatedContent(
    targetState: S,
    modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier,
    axis: SwapAxis = SwapAxis.Vertical,
    label: String = "huiSwap",
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable (S) -> Unit,
) {
    val level = LocalHuiMotionLevel.current
    if (level == HuiMotionLevel.Off) {
        content(targetState)
        return
    }

    val reduced = level == HuiMotionLevel.Reduced

    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        contentAlignment = contentAlignment,
        transitionSpec = {
            val transform: ContentTransform = if (reduced || axis == SwapAxis.None) {
                fadeIn(HuiTransitions.standard()) togetherWith fadeOut(HuiTransitions.fast())
            } else {
                val inset: (Int) -> Int = { full -> full / 12 }
                val enter: EnterTransition = when (axis) {
                    SwapAxis.Vertical ->
                        slideInVertically(HuiTransitions.emphasized()) { inset(it) } +
                            fadeIn(HuiTransitions.standard())

                    SwapAxis.Horizontal ->
                        slideInHorizontally(HuiTransitions.emphasized()) { inset(it) } +
                            fadeIn(HuiTransitions.standard())

                    SwapAxis.None -> fadeIn(HuiTransitions.standard())
                }
                val exit: ExitTransition = when (axis) {
                    SwapAxis.Vertical ->
                        slideOutVertically(HuiTransitions.fast()) { inset(it) } +
                            fadeOut(HuiTransitions.fast())

                    SwapAxis.Horizontal ->
                        slideOutHorizontally(HuiTransitions.fast()) { inset(it) } +
                            fadeOut(HuiTransitions.fast())

                    SwapAxis.None -> fadeOut(HuiTransitions.fast())
                }
                enter togetherWith exit
            }
            transform.using(SizeTransform(clip = false))
        },
        label = label,
    ) { state -> content(state) }
}

/**
 * Container transform: a card expands into a full page and contracts back.
 *
 * Implemented with scale + fade rather than a true shared element, because a real shared
 * element transition needs both nodes in one composition — every caller here navigates to a
 * separate screen. 0.94 → 1.0 over the emphasized spec reads as "the card grew" without the
 * cost of a geometry animation.
 */
@Composable
fun huiContainerEnter(): ContentTransform {
    val level = LocalHuiMotionLevel.current
    return when (level) {
        HuiMotionLevel.Off -> fadeIn(tween(0)) togetherWith fadeOut(tween(0))
        HuiMotionLevel.Reduced -> fadeIn(HuiTransitions.standard()) togetherWith
            fadeOut(HuiTransitions.fast())
        HuiMotionLevel.Full -> (
            fadeIn(HuiTransitions.emphasized()) +
                scaleIn(HuiTransitions.emphasized(), initialScale = 0.94f)
            ) togetherWith (
            fadeOut(HuiTransitions.fast()) +
                scaleOut(HuiTransitions.fast(), targetScale = 1.02f)
            )
    }
}

/**
 * Slide-in for a list that appears all at once.
 *
 * Only the first frame is offset; items do not stagger here. Staggering a 200-row list costs
 * 200 delayed coroutines and reads as lag, not polish — per-item stagger is reserved for
 * grids under ten cells (see [huiStaggeredEntrance]).
 */
@Composable
fun huiListEnter(): ContentTransform {
    val level = LocalHuiMotionLevel.current
    return when (level) {
        HuiMotionLevel.Off -> fadeIn(tween(0)) togetherWith fadeOut(tween(0))
        HuiMotionLevel.Reduced -> fadeIn(HuiTransitions.standard()) togetherWith
            fadeOut(HuiTransitions.fast())
        HuiMotionLevel.Full -> (
            fadeIn(HuiTransitions.standard()) +
                slideInVertically(HuiTransitions.emphasized()) { it / 16 }
            ) togetherWith fadeOut(HuiTransitions.fast())
    }
}

/** Small pop used when a value changes in place (counts, badges, status text). */
@Composable
fun huiValueSwap(): ContentTransform {
    val level = LocalHuiMotionLevel.current
    return when (level) {
        HuiMotionLevel.Off -> fadeIn(tween(0)) togetherWith fadeOut(tween(0))
        HuiMotionLevel.Reduced -> fadeIn(HuiTransitions.fast()) togetherWith
            fadeOut(HuiTransitions.fast())
        HuiMotionLevel.Full -> (
            fadeIn(HuiTransitions.fast()) +
                scaleIn(HuiTransitions.standard(), initialScale = 0.92f)
            ) togetherWith (
            fadeOut(HuiTransitions.fast()) +
                scaleOut(HuiTransitions.fast(), targetScale = 1.06f)
            )
    }
}

/** Offset helper kept here so callers never hand-roll an IntOffset lambda. */
fun verticalOffset(fraction: Int): (Int) -> IntOffset = { full -> IntOffset(0, full / fraction) }
