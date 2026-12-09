package com.sukisu.hui.design.motion

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.sukisu.hui.design.style.HuiVisualStyle
import com.sukisu.hui.design.style.LocalHuiVisualStyle
import com.sukisu.hui.design.theme.HuiMotionLevel
import com.sukisu.hui.design.theme.LocalHuiMotionLevel
import kotlin.math.sin

/**
 * 皮肤专属的表面质感层。
 *
 * 放在这里而不是每个页面里，是为了让“换皮肤”真的改变观感：AURORA 得到流动的极光带，
 * PAPER 得到静止但有颗粒的纸纹，CLASSIC 完全不加层（保持逐像素旧渲染）。
 * 全部走绘制阶段，Off 档不组合，Reduced 档只保留静态纹理。
 */
@Composable
fun HuiSkinTexture(
    modifier: Modifier = Modifier,
    accent: Color = Color(0xFF57E6C8),
) {
    when (LocalHuiVisualStyle.current) {
        HuiVisualStyle.CLASSIC -> Unit
        HuiVisualStyle.AURORA -> HuiAuroraField(modifier = modifier, intensity = 1f, colors = auroraColors(accent))
        HuiVisualStyle.PAPER -> HuiPaperGrain(modifier = modifier)
    }
}

private fun auroraColors(accent: Color): List<Color> = listOf(
    accent,
    Color(0xFF7B7BFF),
    Color(0xFF35B7FF),
)

/**
 * 纸纹：细密噪点 + 极浅的横向纤维。
 *
 * 噪点由确定性哈希生成，同一尺寸每次重绘完全一致，不会闪；用 drawWithCache
 * 让它在尺寸变化时才重建一次。
 */
@Composable
fun HuiPaperGrain(modifier: Modifier = Modifier) {
    val level = LocalHuiMotionLevel.current
    if (level == HuiMotionLevel.Off) return
    Box(modifier.drawWithCache {
        val step = 3.dp.toPx().coerceAtLeast(1.5f)
        val cols = (size.width / step).toInt().coerceAtLeast(1)
        val rows = (size.height / step).toInt().coerceAtLeast(1)
        val fibers = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.020f),
                Color.Black.copy(alpha = 0.012f),
                Color.White.copy(alpha = 0.016f),
            ),
        )
        onDrawWithContent {
            drawContent()
            drawRect(brush = fibers)
            for (row in 0 until rows) {
                for (col in 0 until cols) {
                    // 确定性噪声：同一个格子永远是同一个值
                    val hash = ((row * 73856093) xor (col * 19349663)).toFloat()
                    val noise = (sin(hash) * 0.5f + 0.5f)
                    if (noise > 0.86f) {
                        drawCircle(
                            color = Color.Black.copy(alpha = 0.020f + 0.018f * noise),
                            radius = 0.6f,
                            center = androidx.compose.ui.geometry.Offset(col * step, row * step),
                        )
                    }
                }
            }
        }
    })
}

/** 供状态卡使用的轻量高光：只有 AURORA 皮肤下会真正绘制。 */
@Composable
fun Modifier.huiSkinSheen(accent: Color): Modifier {
    val style = LocalHuiVisualStyle.current
    val level = LocalHuiMotionLevel.current
    if (style != HuiVisualStyle.AURORA || level == HuiMotionLevel.Off) return this
    val transition = rememberInfiniteTransition(label = "sheen")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(if (level == HuiMotionLevel.Reduced) 18000 else 9000, easing = LinearEasing)),
        label = "sheenPhase",
    )
    return drawWithCache {
        val w = size.width.coerceAtLeast(1f)
        val start = (phase * 1.8f - 0.4f) * w
        val brush = Brush.horizontalGradient(
            listOf(Color.Transparent, accent.copy(alpha = 0.10f), Color.Transparent),
            startX = start,
            endX = start + w * 0.55f,
        )
        onDrawWithContent {
            drawContent()
            drawRect(brush = brush)
        }
    }
}
