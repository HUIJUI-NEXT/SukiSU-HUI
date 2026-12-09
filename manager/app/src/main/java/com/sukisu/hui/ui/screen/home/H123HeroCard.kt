package com.sukisu.hui.ui.screen.home

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.design.component.HuiCardVariant
import com.sukisu.hui.design.motion.HuiTilt3D
import com.sukisu.hui.design.style.LocalHuiVisualStyle
import com.sukisu.hui.design.style.cornerSize
import com.sukisu.hui.design.style.tokens
import com.sukisu.hui.design.theme.HuiMotionLevel
import com.sukisu.hui.design.theme.LocalHuiMotionLevel
import com.sukisu.hui.design.tokens.HuiRadius
import com.sukisu.hui.design.tokens.HuiSpacing

/**
 * H123 助手的主入口卡片。
 *
 * 它是首页第一张卡，所以要比普通卡片更“有存在感”：渐变底、跟随手指的 3D 倾斜、
 * 一个呼吸的光点。渲染仍然只在绘制阶段进行，滚动列表时不会因为它在首屏而多付成本。
 */
@Composable
internal fun H123HeroCard(
    onOpen: () -> Unit,
    kernelInstalled: Boolean,
    progress: Float,
) {
    val accent = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.tertiary
    val level = LocalHuiMotionLevel.current
    val shape = RoundedCornerShape(
        LocalHuiVisualStyle.current.tokens().cornerSize(HuiRadius.header),
    )

    val breath = if (level == HuiMotionLevel.Off) {
        0.5f
    } else {
        val transition = rememberInfiniteTransition(label = "h123Breath")
        val value by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(if (level == HuiMotionLevel.Reduced) 5200 else 2800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "h123BreathValue",
        )
        value
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = progress },
    ) {
        HuiTilt3D(
            modifier = Modifier.fillMaxWidth(),
            maxTiltDegrees = 8f,
            onClick = onOpen,
        ) {
            Surface(
                onClick = onOpen,
                modifier = Modifier.fillMaxWidth(),
                shape = shape,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawWithCache {
                            val glow = Brush.radialGradient(
                                colors = listOf(
                                    accent.copy(alpha = 0.22f + 0.16f * breath),
                                    secondary.copy(alpha = 0.12f),
                                    Color.Transparent,
                                ),
                                center = Offset(size.width * 0.18f, size.height * 0.1f),
                                radius = size.maxDimension * 0.9f,
                            )
                            onDrawBehind { drawRect(brush = glow) }
                        }
                        .padding(HuiSpacing.xl),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.l),
                    ) {
                        // 圆形头像位：用品牌色底 + 呼吸光点表示“在线”
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(HuiRadius.inner))
                                .background(accent.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .graphicsLayer { alpha = 0.55f + 0.45f * breath }
                                    .clip(RoundedCornerShape(50))
                                    .background(accent),
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = stringResource(R.string.hui_h123_title),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Spacer(Modifier.size(HuiSpacing.s))
                                Text(
                                    text = stringResource(
                                        if (kernelInstalled) R.string.hui_h123_ready else R.string.hui_h123_limited,
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent,
                                )
                            }
                            Spacer(Modifier.height(HuiSpacing.xs))
                            Text(
                                text = stringResource(R.string.hui_h123_summary),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.78f),
                                maxLines = 2,
                            )
                        }
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            tint = accent,
                        )
                    }
                }
            }
        }
    }
}
