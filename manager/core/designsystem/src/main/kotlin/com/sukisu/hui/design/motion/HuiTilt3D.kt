package com.sukisu.hui.design.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import com.sukisu.hui.design.theme.HuiMotionLevel
import com.sukisu.hui.design.theme.LocalHuiMotionLevel
import kotlinx.coroutines.launch

/**
 * 触摸手势下的 3D 倾斜，并把触点交给内容。
 *
 * 倾斜只写 graphicsLayer 的 rotationX / rotationY：这两个属性由渲染器直接读取，
 * 每帧不重新测量、不重新布局、不触发子内容重组。触点通过参数传给内容，
 * 粒子层据此在手指附近聚拢亮度。
 *
 * 动效档位：Full 完整倾斜；Reduced 只保留 35% 幅度；Off 完全不挂手势与动画对象，
 * 只保留 onClick。
 */
@Composable
fun HuiTilt3D(
    modifier: Modifier = Modifier,
    maxTiltDegrees: Float = 7f,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.(pointer: Offset?) -> Unit,
) {
    val level = LocalHuiMotionLevel.current
    val density = LocalDensity.current
    var pointer by remember { mutableStateOf<Offset?>(null) }
    val tiltX = remember { Animatable(0f) }
    val tiltY = remember { Animatable(0f) }

    val enabled = level != HuiMotionLevel.Off
    val amplitude = if (level == HuiMotionLevel.Reduced) maxTiltDegrees * 0.35f else maxTiltDegrees

    Box(
        modifier = modifier
            .graphicsLayer {
                cameraDistance = 14f * density.density
                rotationX = if (enabled) tiltX.value else 0f
                rotationY = if (enabled) tiltY.value else 0f
            }
            .then(
                if (!enabled) {
                    Modifier
                } else {
                    Modifier.pointerInput(amplitude) {
                        detectTapGestures(
                            onPress = { down ->
                                pointer = down
                                val nx = (down.x / size.width.coerceAtLeast(1)).coerceIn(-1f, 1f) * 2f - 1f
                                val ny = (down.y / size.height.coerceAtLeast(1)).coerceIn(-1f, 1f) * 2f - 1f
                                tiltX.snapTo(-ny * amplitude)
                                tiltY.snapTo(nx * amplitude)
                                tryAwaitRelease()
                                pointer = null
                                tiltX.animateTo(0f, tween(260, easing = FastOutSlowInEasing))
                                tiltY.animateTo(0f, tween(260, easing = FastOutSlowInEasing))
                            },
                            onTap = { if (onClick != null) onClick() },
                        )
                    }
                },
            ),
    ) {
        content(if (enabled) pointer else null)
    }
}

/** 触点是否落在给定尺寸内；给内容判断是否要画高亮用。 */
internal fun Offset?.inside(size: IntSize): Boolean =
    this != null && size.width > 0 && size.height > 0 &&
        x in 0f..size.width.toFloat() && y in 0f..size.height.toFloat()
