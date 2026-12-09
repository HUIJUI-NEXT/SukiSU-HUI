package com.sukisu.hui.design.motion

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.sukisu.hui.design.theme.HuiMotionLevel
import com.sukisu.hui.design.theme.LocalHuiMotionLevel
import kotlin.math.cos
import kotlin.math.sin

/**
 * 动态极光层。
 *
 * 真极光的观感来自三件事，缺一件就会像贴纸：带状、缓慢错位的多色渐变、以及
 * 亮度沿带子流动。这里用三条不同相位/速度的径向渐变带叠加，再乘一层垂直衰减，
 * 让上沿亮、下沿淡，贴近真实极光的分布。
 *
 * 全部画在 drawWithCache 的绘制阶段：帧内只有一个时间相位在变，重建的只是 brush，
 * 不触发重组、不触发重新布局。Off 档整层不组合，Reduced 档降低相位速度与层数。
 */
@Composable
fun HuiAuroraField(
    modifier: Modifier = Modifier,
    intensity: Float = 1f,
    colors: List<Color> = defaultAuroraColors(),
) {
    val level = LocalHuiMotionLevel.current
    if (level == HuiMotionLevel.Off) return

    val reduced = level == HuiMotionLevel.Reduced
    val transition = rememberInfiniteTransition(label = "aurora")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (reduced) 52000 else 26000, easing = LinearEasing),
        ),
        label = "auroraDrift",
    )
    val shimmer by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (reduced) 12000 else 6400, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "auroraShimmer",
    )

    Box(modifier.drawWithCache {
        val w = size.width.coerceAtLeast(1f)
        val h = size.height.coerceAtLeast(1f)
        val bandHeight = h * 0.62f
        val bands = if (reduced) 2 else 3
        val alpha = (0.30f * intensity).coerceIn(0f, 0.5f)

        // 每条带子一个偏移与倾斜，避免三条完全平行
        val geometry = Array(bands) { index ->
            floatArrayOf(
                (drift * (0.6f + 0.22f * index)) % 1f,
                0.16f + 0.12f * index,
                (if (index % 2 == 0) 1f else -1f) * (0.10f + 0.05f * index),
            )
        }

        onDrawWithContent {
            drawContent()
            for (index in 0 until bands) {
                val g = geometry[index]
                val phase = g[0]
                val cx = (phase * 1.4f - 0.2f) * w
                val cy = g[1] * h + sin((phase + index * 0.3f) * 6.28318f) * h * 0.05f
                val radiusX = w * (0.72f + 0.10f * index)
                val radiusY = bandHeight * (0.55f + 0.08f * shimmer)
                val color = colors[index % colors.size]

                val brush = Brush.radialGradient(
                    colors = listOf(
                        color.copy(alpha = alpha * (0.9f - 0.15f * index)),
                        color.copy(alpha = alpha * 0.35f),
                        Color.Transparent,
                    ),
                    center = Offset(cx, cy),
                    radius = maxOf(radiusX, radiusY),
                )

                // 垂直衰减：极光上沿亮、下沿融进背景
                drawRect(
                    brush = brush,
                    topLeft = Offset(cx - radiusX, cy - radiusY),
                    size = Size(radiusX * 2f, radiusY * 2f),
                    alpha = 1f,
                    blendMode = BlendMode.Plus,
                )
            }
            // 飘动的细亮线，让带子内部有流动感而不是整块明暗变化
            val lineY = h * (0.18f + 0.1f * shimmer)
            drawRect(
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, colors.first().copy(alpha = 0.22f * intensity), Color.Transparent),
                    startX = (drift * 1.6f - 0.3f) * w,
                    endX = (drift * 1.6f + 0.4f) * w,
                ),
                topLeft = Offset(0f, lineY),
                size = Size(w, 1.6f),
                blendMode = BlendMode.Plus,
            )
        }
    })
}

/** 极光的三种色：青、紫、蓝绿，都在品牌色附近。 */
private fun defaultAuroraColors(): List<Color> = listOf(
    Color(0xFF57E6C8),
    Color(0xFF7B7BFF),
    Color(0xFF35B7FF),
)

/** 供卡片内部使用的极光角标：一小段流动的弧形光。 */
@Composable
fun Modifier.huiAuroraEdge(
    intensity: Float = 0.8f,
    color: Color = Color(0xFF57E6C8),
): Modifier {
    val level = LocalHuiMotionLevel.current
    if (level == HuiMotionLevel.Off) return this
    val transition = rememberInfiniteTransition(label = "auroraEdge")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (level == HuiMotionLevel.Reduced) 16000 else 7200, easing = LinearEasing),
        ),
        label = "auroraEdgePhase",
    )
    return drawWithCache {
        val w = size.width.coerceAtLeast(1f)
        val start = (phase * 1.5f - 0.25f) * w
        val brush = Brush.horizontalGradient(
            listOf(Color.Transparent, color.copy(alpha = 0.55f * intensity), Color.Transparent),
            startX = start,
            endX = start + w * 0.35f,
        )
        onDrawWithContent {
            drawContent()
            drawRect(
                brush = brush,
                topLeft = Offset.Zero,
                size = Size(w, 1.5f),
                blendMode = BlendMode.Plus,
            )
        }
    }
}
