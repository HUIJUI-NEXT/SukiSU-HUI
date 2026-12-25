package com.hui.agent.ui.neu

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hui.agent.ui.theme.HuiMotion
import com.hui.agent.ui.theme.LocalReduceMotion
import com.hui.agent.ui.components.OrbitSurface
import com.hui.agent.ui.components.orbitSurface

/**
 * HyperNeuMorphic 玻璃态容器：glassConvex（半透叠加 + 渐变描边 + 顶部高光）。
 * 替代 Material3 Surface 作为「卡片」的基础容器。
 * 可点击时有按下缩放反馈（0.97 → 1.0，HuiMotion.PressInMs/PressOutMs），无涟漪。
 */
@Composable
fun HuiGlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    tint: Color = Color.Transparent,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val radius = minOf(cornerRadius, 22.dp)
    val face = Modifier.orbitSurface(if (tint == Color.Transparent) OrbitSurface.Raised else OrbitSurface.Soft, radius)

    if (onClick != null) {
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val scale by animateFloatAsState(
            targetValue = if (pressed && enabled && !LocalReduceMotion.current) 0.985f else 1f,
            animationSpec = tween(if (pressed) HuiMotion.PressInMs else HuiMotion.PressOutMs, easing = HuiMotion.Standard),
            label = "glassPress",
        )
        Box(
            modifier.graphicsLayer { scaleX = scale; scaleY = scale }.then(face)
                .clickable(interactionSource = interaction, indication = androidx.compose.foundation.LocalIndication.current,
                    enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
            content = content,
        )
    } else {
        Box(modifier.then(face), content = content)
    }
}
