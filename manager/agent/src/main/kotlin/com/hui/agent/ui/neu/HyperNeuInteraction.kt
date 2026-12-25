package com.hui.agent.ui.neu

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hui.agent.ui.theme.HuiMotion
import com.hui.agent.ui.theme.rememberHyperHapticFeedback
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * HyperNeuMorphic 交互：无涟漪点击 + 缩放 + 触觉 + 光影联动（按下凹，抬起凸）。
 * 时长全部走 HuiMotion（HyperPressMs / HyperReleaseMs）。
 */
@Composable
fun Modifier.neumorphicClickable(
    enabled: Boolean = true,
    cornerRadius: Dp = 24.dp,
    convexElevation: Dp = 6.dp,
    concaveElevation: Dp = 4.dp,
    scalePressed: Float = 0.95f,
    haptic: Boolean = true,
    onClick: () -> Unit,
): Modifier {
    val hapticFb = rememberHyperHapticFeedback()
    var isPressed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scaleAnim = remember { Animatable(1f) }

    return this
        .scale(scaleAnim.value)
        .then(
            if (isPressed && enabled) Modifier.glassConcave(cornerRadius)
            else Modifier.glassConvex(cornerRadius)
        )
        .pointerInput(enabled) {
            if (enabled) {
                detectTapGestures(
                    onPress = {
                        isPressed = true
                        scope.launch { scaleAnim.snapTo(scalePressed) }
                        tryAwaitRelease()
                        isPressed = false
                        scope.launch {
                            delay(60)
                            scaleAnim.animateTo(1f, tween(HuiMotion.HyperReleaseMs, easing = HuiMotion.Standard))
                        }
                    },
                    onTap = {
                        if (haptic) hapticFb(HapticFeedbackType.TextHandleMove)
                        onClick()
                    },
                )
            }
        }
}

/** 简化版：仅缩放 + 触觉，不改变阴影状态 */
@Composable
fun Modifier.neumorphicTap(
    enabled: Boolean = true,
    scalePressed: Float = 0.95f,
    onClick: () -> Unit,
): Modifier {
    val hapticFb = rememberHyperHapticFeedback()
    var isPressed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scaleAnim = remember { Animatable(1f) }

    return this
        .scale(scaleAnim.value)
        .pointerInput(enabled) {
            if (enabled) {
                detectTapGestures(
                    onPress = {
                        isPressed = true
                        scope.launch { scaleAnim.snapTo(scalePressed) }
                        tryAwaitRelease()
                        isPressed = false
                        scope.launch {
                            delay(60)
                            scaleAnim.animateTo(1f, tween(HuiMotion.HyperReleaseMs, easing = HuiMotion.Standard))
                        }
                    },
                    onTap = {
                        hapticFb(HapticFeedbackType.TextHandleMove)
                        onClick()
                    },
                )
            }
        }
}

/** HyperOS 无涟漪点击：按下 0.95，松开弹性恢复 1.0（无触觉，用于纯视觉按钮） */
fun Modifier.hyperosClickable(enabled: Boolean = true, onClick: () -> Unit = {}): Modifier = composed {
    var isPressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.95f else 1f,
        animationSpec = tween(HuiMotion.HyperPressMs, easing = HuiMotion.Standard),
        label = "hs",
    )
    this.graphicsLayer { scaleX = scale; scaleY = scale }
        .pointerInput(enabled) {
            if (enabled) detectTapGestures(
                onPress = { isPressed = true; tryAwaitRelease(); isPressed = false },
                onTap = { onClick() },
            )
        }
}
