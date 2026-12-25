package com.hui.agent.ui.neu

import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.os.Build
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.hui.agent.ui.theme.LocalReduceMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 玻璃态背景（壁纸层本身不添加任何动画）：
 *  - 图片壁纸：铺满 + 模糊（可调）+ 透明度（可调）+ 暗化（可调）
 *  - 视频壁纸：VideoView 循环、静音、铺满（crop）—— 「动态壁纸」= 视频类型
 *  - 无壁纸 / 壁纸半透明时：底层静态 Mesh 光斑
 */
@Composable
fun GlassBackdrop(
    dark: Boolean,
    wallpaperPath: String? = null,
    wallpaperIsVideo: Boolean = false,
    blurDp: Int = 18,
    alpha: Float = 1f,
    dim: Float = 0.30f,
    modifier: Modifier = Modifier,
) {
    val tokens = glassTokensFor(dark)
    val a = alpha.coerceIn(0f, 1f)
    val d = dim.coerceIn(0f, 0.9f)
    val blur = blurDp.coerceIn(0, 60)

    Box(modifier.fillMaxSize().clipToBounds()) {
        // 底层静态 Mesh：壁纸半透明时透出
        GlassMeshBackground(tokens, animate = false)
        val path = wallpaperPath
        val showVideo = !LocalReduceMotion.current && LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.STARTED)
        if (!path.isNullOrBlank() && a > 0f && (!wallpaperIsVideo || showVideo)) {
            val layer = Modifier.fillMaxSize().graphicsLayer { this.alpha = a }
            key(path) {
                if (wallpaperIsVideo) VideoBackdrop(path, layer, blur) else ImageBackdrop(path, layer, blur)
            }
            // Keep text outside cards readable over user-provided wallpapers as well.
            val veil = if (dark) Color(0xFF090D1C) else Color.White
            Box(Modifier.fillMaxSize().background(veil.copy(alpha = .30f + .65f * d)))
        }
    }
}

@Composable
private fun ImageBackdrop(path: String, layer: Modifier, blurDp: Int) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
                BitmapFactory.decodeFile(path, options)
                if (options.outWidth <= 0 || options.outHeight <= 0) return@runCatching null
                options.inJustDecodeBounds = false
                while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 2880 ||
                    (options.outWidth / options.inSampleSize).toLong() * (options.outHeight / options.inSampleSize) > 4_000_000L
                ) options.inSampleSize *= 2
                BitmapFactory.decodeFile(path, options)?.asImageBitmap()
            }.getOrNull()
        }
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = layer.then(
                if (Build.VERSION.SDK_INT >= 31 && blurDp > 0) Modifier.blur(blurDp.dp) else Modifier
            ),
        )
    }
}

/** 视频动态壁纸：静音循环播放，铺满裁剪（VideoView + SCALE_TO_FIT_WITH_CROPPING）。 */
@Composable
private fun VideoBackdrop(path: String, layer: Modifier, blurDp: Int) {
    AndroidView(
        modifier = layer.then(
            if (Build.VERSION.SDK_INT >= 31 && blurDp > 0) Modifier.blur(blurDp.dp) else Modifier
        ),
        factory = { ctx ->
            VideoView(ctx).apply {
                setOnErrorListener { _, _, _ -> true }
                setOnPreparedListener { mp: MediaPlayer ->
                    mp.isLooping = true
                    mp.setVolume(0f, 0f)
                    runCatching { mp.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING) }
                    start()
                }
                if (File(path).isFile) setVideoPath(path)
            }
        },
        onRelease = { it.stopPlayback() },
    )
}
