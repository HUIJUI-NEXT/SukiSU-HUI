package com.hui.agent.core.media

import java.io.File

/**
 * 纯 JVM 的图片尺寸探测（PNG IHDR / JPEG SOF），供 read_media_info 与文件型 asset 使用。
 * 不依赖 Android BitmapFactory；无法识别（webp/gif/视频）返回 null。
 */
object MediaProbe {
    fun imageSize(file: File): Pair<Int, Int>? = runCatching {
        if (!file.isFile) return null
        val bytes = file.inputStream().use { it.readNBytes(64 * 1024) }
        png(bytes) ?: jpeg(bytes)
    }.getOrNull()

    private fun u8(b: ByteArray, i: Int): Int = b[i].toInt() and 0xFF
    private fun be32(b: ByteArray, i: Int): Int =
        (u8(b, i) shl 24) or (u8(b, i + 1) shl 16) or (u8(b, i + 2) shl 8) or u8(b, i + 3)
    private fun be16(b: ByteArray, i: Int): Int = (u8(b, i) shl 8) or u8(b, i + 1)

    private fun png(b: ByteArray): Pair<Int, Int>? {
        if (b.size < 24) return null
        val sig = intArrayOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        for (i in sig.indices) if (u8(b, i) != sig[i]) return null
        val w = be32(b, 16); val h = be32(b, 20)
        return if (w in 1..100_000 && h in 1..100_000) w to h else null
    }

    private fun jpeg(b: ByteArray): Pair<Int, Int>? {
        if (b.size < 4 || u8(b, 0) != 0xFF || u8(b, 1) != 0xD8) return null
        var i = 2
        while (i + 9 < b.size) {
            if (u8(b, i) != 0xFF) { i++; continue }
            var m = u8(b, i + 1)
            if (m == 0xFF) { i++; continue }
            if (m == 0xD8 || m == 0x01 || m in 0xD0..0xD7) { i += 2; continue }
            val len = be16(b, i + 2)
            if (len < 2) return null
            val isSof = m in 0xC0..0xC3 || m in 0xC5..0xC7 || m in 0xC9..0xCB || m in 0xCD..0xCF
            if (isSof) {
                val h = be16(b, i + 5); val w = be16(b, i + 7)
                return if (w in 1..100_000 && h in 1..100_000) w to h else null
            }
            i += 2 + len
        }
        return null
    }
}
