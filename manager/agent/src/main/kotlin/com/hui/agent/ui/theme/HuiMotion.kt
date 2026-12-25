package com.hui.agent.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/** Motion table from §5. Every single interaction is <= 400ms. */
object HuiMotion {
    val Standard: Easing = CubicBezierEasing(0.20f, 0.00f, 0.00f, 1.00f)
    val Exit: Easing = CubicBezierEasing(0.30f, 0f, 1f, 1f)
    /** A long, soft tail for intentional entrances; never used for blocking feedback. */
    val Expressive: Easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

    const val PressInMs = 80
    const val PressOutMs = 120
    const val FocusRingMs = 120
    const val ThemeSwitchMs = 180
    const val SharedTransitionMs = 280
    const val FadeMs = 160
    const val ItemFadeInMs = 120
    const val ItemMoveMs = 220
    const val ItemFadeOutMs = 100
    const val ExpandMs = 200
    const val DialogEnterMs = 220
    const val DialogExitMs = 160
    const val SkeletonSwapMs = 120
    const val BadgePlaceMs = 100
    const val CursorBlinkHalfMs = 120
    const val BreathSegmentMs = 160
    const val BreathHoldMs = 880
    const val OrbitDriftMs = 5200
    const val OrbitEntryMs = 380
    const val EnterMs = 280
    const val StaggerMs = 55
    const val RevealOffsetDp = 14
    const val PressedScale = 0.985f
    const val SendWidthDp = 48

    /** Live content uses a guided spring; reduced motion replaces it with no animation. */
    val BubbleSpring = spring<Float>(dampingRatio = 0.83f, stiffness = 420f)
    val GentleSpring = spring<Float>(dampingRatio = 0.86f, stiffness = 360f)

    // ---- 超越迭代 A1-A9 专用（交互 <= 400ms；长周期只用于“生命体征”循环） ----
    /** A1 路 ACTING 工具图标旋转一圈 */
    const val ToolSpinMs = 1200
    /** A1 路 FAILED 该步单次抖动 */
    const val ShakeMs = 120
    const val ShakeOffsetDp = 2
    /** A2 路 工具状态条执行中脉冲 */
    const val ToolBarPulseMs = 800
    /** A2 路 失败状态条闪红次数 */
    const val FailureFlashes = 3
    /** A3 路 文件树节点变更脉冲 */
    const val FileHeatMs = 300
    /** A3 路 Diff hunk 卡片揭示 */
    const val HunkRevealMs = 200
    const val HunkRevealOffsetDp = 8
    /** A5 路 段落淡入 */
    const val ParagraphFadeMs = 180
    /** A5 路 末段呼吸光标（一个来回 1500ms） */
    const val CursorBreathMs = 1500
    const val CursorCycleMs = CursorBreathMs * 2 + BreathHoldMs
    /** A6 路 路由切换提示条停留（展示时长，不是过渡时长） */
    const val RouteToastMs = 2500
    /** A7 路 被丢弃消息块收缩 */
    const val CompactionCollapseMs = 300
    /** A8 路 回归徽章心跳 */
    const val RegressionHeartbeatMs = 900
    /** A9 路 Step 卡片倒带滑出 */
    const val UndoRewindMs = 200

    // ---- HyperNeuMorphic 新拟态组件（HyperOS 设计系统）----
    /** 新拟态按下缩放（0.95 → 1.0）的恢复时长 */
    const val HyperPressMs = 150
    /** 新拟态松开回弹时长 */
    const val HyperReleaseMs = 200
    /** 新拟态 Switch 滑块/轨道动画 */
    const val HyperSwitchMs = 250
    /** 新拟态线性进度条动画 */
    const val HyperProgressMs = 400

    /** thinking/acting/verifying ring breathing: 160ms up, 160ms down, 880ms hold, alpha 0.40..0.85. */
    val BreathTransition = infiniteRepeatable<Float>(
        animation = tween(durationMillis = BreathSegmentMs, easing = Standard),
        repeatMode = RepeatMode.Reverse,
        initialStartOffset = androidx.compose.animation.core.StartOffset(0),
    )

    val CursorBlink = infiniteRepeatable<Float>(
        animation = tween(durationMillis = CursorBlinkHalfMs, easing = LinearEasing),
        repeatMode = RepeatMode.Reverse,
    )
}

/**
 * 触觉仅限：写操作确认（轻震）、不可逆二次确认通过（强震）、工具失败、动作提取失败；
 * 以及 A4 滑动确认未过阈值弹回时的轻震。其余任何地方不振动。
 */
enum class HuiHapticEvent { WRITE_CONFIRM, IRREVERSIBLE_CONFIRM, TOOL_FAILED, ACTION_EXTRACT_FAILED, SLIDE_BOUNCE }

@Composable
fun rememberHuiHaptics(): (HuiHapticEvent) -> Unit {
    val haptics = LocalHapticFeedback.current
    return remember(haptics) {
        { event ->
            when (event) {
                HuiHapticEvent.WRITE_CONFIRM -> haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                HuiHapticEvent.IRREVERSIBLE_CONFIRM -> haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                HuiHapticEvent.SLIDE_BOUNCE -> haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                HuiHapticEvent.TOOL_FAILED,
                HuiHapticEvent.ACTION_EXTRACT_FAILED -> haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
    }
}


/** HyperNeuMorphic 组件用的原始触觉回调（只允许在 HuiMotion.kt 里出现 performHapticFeedback）。 */
@Composable
fun rememberHyperHapticFeedback(): (HapticFeedbackType) -> Unit {
    val haptics = LocalHapticFeedback.current
    return remember(haptics) { { type -> haptics.performHapticFeedback(type) } }
}
