package com.hui.agent.ui.neu

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hui.agent.ui.theme.HuiMotion
import com.hui.agent.ui.theme.rememberHyperHapticFeedback
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * HyperNeuMorphic 通用组件（源自 Yang-Ya-Chao/HyperNeumorphicShowcase 的 designsystem.component）。
 * 已适配 HUI Agent：时长走 HuiMotion、触觉走 rememberHyperHapticFeedback。
 */

@Composable
fun NeumorphicButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, isPrimary: Boolean = true, isLoading: Boolean = false,
    height: Dp = 52.dp, cornerRadius: Dp = 26.dp, icon: (@Composable () -> Unit)? = null,
) {
    val haptic = rememberHyperHapticFeedback()
    val colors = LocalHyperColors.current
    val isDark = colors === DarkHyperColors

    var isPressed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scaleAnim = remember { androidx.compose.animation.core.Animatable(1f) }

    fun pressDown() {
        isPressed = true
        scope.launch { scaleAnim.snapTo(0.95f) }
    }
    fun pressUp() {
        isPressed = false
        scope.launch {
            delay(60)
            scaleAnim.animateTo(1f, tween(HuiMotion.HyperReleaseMs, easing = HuiMotion.Standard))
        }
    }

    val textColor = when {
        !enabled -> (if (isDark) Color.White else Color.Black).copy(alpha = 0.3f)
        isPrimary -> colors.primary
        else -> colors.textSecondary
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(height)
            .scale(scaleAnim.value)
            .then(
                when {
                    !enabled -> Modifier.glassConcave(cornerRadius)
                    isPressed -> Modifier.glassConcave(cornerRadius)
                    else -> Modifier.glassConvex(cornerRadius)
                }
            )
            .clip(RoundedCornerShape(cornerRadius))
            .background(textColor.copy(alpha = 0.03f))
            .pointerInput(enabled) {
                if (enabled && !isLoading) {
                    detectTapGestures(
                        onPress = { pressDown(); tryAwaitRelease(); pressUp() },
                        onTap = { haptic(HapticFeedbackType.TextHandleMove); onClick() },
                    )
                }
            }
            .padding(horizontal = 24.dp),
    ) {
        if (isLoading) CircularProgressIndicator(Modifier.size(22.dp), color = colors.primary, strokeWidth = 2.dp)
        else if (icon != null) Row(verticalAlignment = Alignment.CenterVertically) {
            icon(); Spacer(Modifier.width(6.dp))
            Text(text, color = textColor, fontSize = 16.sp, fontWeight = if (isPrimary) FontWeight.SemiBold else FontWeight.Normal)
        } else Text(text, color = textColor, fontSize = 16.sp, fontWeight = if (isPrimary) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
fun NeumorphicSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val haptic = rememberHyperHapticFeedback()
    val colors = LocalHyperColors.current
    val isDark = colors === DarkHyperColors
    val thumbOffset by animateDpAsState(
        if (checked) 24.dp else 4.dp,
        tween(HuiMotion.HyperSwitchMs, easing = HuiMotion.Standard), label = "so",
    )
    val trackColor by animateColorAsState(
        if (checked) { if (isDark) colors.primary else colors.success } else Color.Transparent,
        tween(HuiMotion.HyperSwitchMs), label = "tc",
    )
    Box(
        modifier = modifier.width(52.dp).height(28.dp)
            .glassConcave(cornerRadius = 14.dp)
            .background(trackColor, RoundedCornerShape(14.dp))
            .clickable(remember { MutableInteractionSource() }, null) {
                haptic(HapticFeedbackType.LongPress); onCheckedChange(!checked)
            }
    ) {
        Box(Modifier.offset(x = thumbOffset).align(Alignment.CenterStart).size(20.dp).glassConvex(cornerRadius = 10.dp))
    }
}

@Composable
fun NeumorphicInputField(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier,
    placeholder: String = "", leadingIcon: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null, isFocused: Boolean = false,
) {
    val colors = LocalHyperColors.current
    Box(
        modifier = modifier.height(56.dp).fillMaxWidth()
            .glassConcave(cornerRadius = 16.dp)
            .then(if (isFocused) Modifier.border(1.dp, colors.primary, RoundedCornerShape(16.dp)) else Modifier)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (leadingIcon != null) leadingIcon()
            BasicTextField(
                value, onValueChange, Modifier.weight(1f),
                textStyle = LocalTextStyle.current.copy(color = colors.textPrimary, fontSize = 16.sp),
                decorationBox = { inner ->
                    if (value.isEmpty()) Text(placeholder, color = colors.textSecondary, fontSize = 16.sp)
                    inner()
                },
            )
            if (trailingContent != null) trailingContent()
        }
    }
}

@Composable
fun HyperOSDialog(
    title: String, message: String, confirmText: String, cancelText: String,
    onConfirm: () -> Unit, onCancel: () -> Unit,
) {
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.width(320.dp).wrapContentHeight().glassConvexOverlay(cornerRadius = 24.dp)) {
            Column(Modifier.padding(top = 32.dp, bottom = 24.dp, start = 24.dp, end = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.Medium, color = LocalHyperColors.current.textPrimary)
                Spacer(Modifier.height(16.dp))
                Text(message, fontSize = 15.sp, lineHeight = 22.sp, color = LocalHyperColors.current.textSecondary, textAlign = TextAlign.Center)
                Spacer(Modifier.height(32.dp))
                Row(Modifier.width(272.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NeumorphicButton(cancelText, onCancel, isPrimary = false, modifier = Modifier.weight(1f))
                    NeumorphicButton(confirmText, onConfirm, isPrimary = true, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** 新拟态线性进度条 */
@Composable
fun NeumorphicLinearProgress(
    progress: Float, modifier: Modifier = Modifier,
    color: Color = LocalHyperColors.current.primary,
    trackHeight: Dp = 8.dp, showLabel: Boolean = true,
    labelText: String = "${(progress * 100).toInt()}%",
) {
    val colors = LocalHyperColors.current
    val animProgress by animateFloatAsState(progress, tween(HuiMotion.HyperProgressMs), label = "lp")
    Column(modifier = modifier) {
        Box(
            modifier = Modifier.fillMaxWidth().height(trackHeight)
                .clip(RoundedCornerShape(trackHeight / 2))
                .glassConcave(cornerRadius = trackHeight / 2)
        ) {
            Box(
                modifier = Modifier.fillMaxHeight().fillMaxWidth(animProgress)
                    .background(color.copy(alpha = 0.7f), RoundedCornerShape(trackHeight / 2))
            )
        }
        if (showLabel) { Spacer(Modifier.height(4.dp)); Text(labelText, fontSize = 12.sp, color = colors.textSecondary) }
    }
}

/** 新拟态骨架屏 */
@Composable
fun NeumorphicSkeleton(modifier: Modifier = Modifier, width: Dp = 200.dp, height: Dp = 16.dp, cornerRadius: Dp = 8.dp) {
    val colors = LocalHyperColors.current
    val isDark = colors === DarkHyperColors
    val shimmerColor = if (isDark) colors.textPrimary.copy(alpha = 0.08f) else colors.textPrimary.copy(alpha = 0.06f)
    val infinite = androidx.compose.animation.core.rememberInfiniteTransition(label = "sk")
    val translate by infinite.animateFloat(
        0f, 1000f,
        androidx.compose.animation.core.infiniteRepeatable(
            tween(HuiMotion.ToolSpinMs, easing = androidx.compose.animation.core.LinearEasing),
            androidx.compose.animation.core.RepeatMode.Restart,
        ),
        label = "skt",
    )
    val brush = Brush.linearGradient(
        listOf(shimmerColor, shimmerColor.copy(alpha = 0.3f), shimmerColor),
        start = androidx.compose.ui.geometry.Offset(translate - 200f, 0f),
        end = androidx.compose.ui.geometry.Offset(translate, 0f),
    )
    Box(modifier = modifier.width(width).height(height).clip(RoundedCornerShape(cornerRadius)).glassConcave(cornerRadius = cornerRadius).background(brush))
}
