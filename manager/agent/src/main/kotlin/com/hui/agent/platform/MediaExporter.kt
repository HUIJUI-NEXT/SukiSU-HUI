package com.hui.agent.platform

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.hui.agent.core.media.MediaAsset
import java.io.File

/**
 * MediaForge · 导出单个资产：写入系统媒体库（Pictures/HUI Media 或 Movies/HUI Media，API 29+ 无需存储权限），
 * 然后发起系统分享 Intent（ACTION_SEND + EXTRA_STREAM content://，FLAG_GRANT_READ_URI_PERMISSION）。
 * 返回 null 表示成功，否则为可读错误文本。
 */
object MediaExporter {
    fun export(context: Context, asset: MediaAsset): String? {
        val src = asset.localPath?.let { File(it) } ?: return "该资产没有本地文件（尚未下载完成或已被清理）"
        if (!src.isFile) return "文件不存在：${src.name}"
        return try {
            val resolver = context.contentResolver
            val isVideo = asset.mime.startsWith("video/")
            val collection = if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, src.name)
                put(MediaStore.MediaColumns.MIME_TYPE, asset.mime.ifBlank { "application/octet-stream" })
                put(MediaStore.MediaColumns.RELATIVE_PATH, if (isVideo) "Movies/HUI Media" else "Pictures/HUI Media")
            }
            val uri: Uri = resolver.insert(collection, values) ?: return "无法创建媒体库条目（被系统拒绝）"
            resolver.openOutputStream(uri)?.use { out -> src.inputStream().use { it.copyTo(out) } } ?: return "无法写入媒体库"
            val send = Intent(Intent.ACTION_SEND).apply {
                type = asset.mime.ifBlank { "image/*" }
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, "分享媒体").apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            context.startActivity(chooser)
            null
        } catch (e: Exception) {
            "导出失败：${e.message ?: e.javaClass.simpleName}"
        }
    }
}
