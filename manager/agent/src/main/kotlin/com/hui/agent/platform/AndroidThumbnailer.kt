package com.hui.agent.platform

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.hui.agent.core.media.MediaThumbnailer
import java.io.File
import java.io.FileOutputStream

/**
 * MediaForge · Android 缩略图实现（BitmapFactory 降采样 → PNG 压缩 → 立即 recycle）。
 * 仅处理图片；视频帧缩略图暂不支持（返回 false → MediaAsset.thumbnailPath = null，UI 显示占位而不是假图）。
 */
class AndroidThumbnailer : MediaThumbnailer {
    override fun makeThumbnail(source: File, dest: File, maxSide: Int): Boolean {
        return try {
            if (!source.isFile || source.length() == 0L) return false
            val ext = source.extension.lowercase()
            if (ext in setOf("mp4", "webm", "mov", "mkv", "gif")) return false
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(source.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide * 2) sample *= 2
            val decoded = BitmapFactory.decodeFile(source.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return false
            var scaled: Bitmap? = null
            try {
                val longest = maxOf(decoded.width, decoded.height).coerceAtLeast(1)
                val out: Bitmap = if (longest > maxSide) {
                    val ratio = maxSide.toFloat() / longest
                    val w = (decoded.width * ratio).toInt().coerceAtLeast(1)
                    val h = (decoded.height * ratio).toInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(decoded, w, h, true).also { scaled = it }
                } else decoded
                dest.parentFile?.mkdirs()
                FileOutputStream(dest).use { os -> out.compress(Bitmap.CompressFormat.PNG, 85, os) }
                true
            } finally {
                scaled?.let { if (!it.isRecycled) it.recycle() }
                if (!decoded.isRecycled) decoded.recycle()
            }
        } catch (e: Exception) {
            runCatching { dest.delete() }
            false
        }
    }
}
