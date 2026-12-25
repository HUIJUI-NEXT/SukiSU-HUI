package com.hui.agent.core.workspace

import java.io.File
import java.io.FileOutputStream

data class PreviewResult(val ok: Boolean, val url: String? = null, val file: File? = null, val error: String? = null)

/**
 * Local preview + screenshot persistence. No Android types here: the app captures the WebView
 * bitmap, compresses it to PNG bytes and passes the bytes in; the bitmap is recycled app-side.
 */
class PreviewService(private val workspaceRoot: File) {
    private val previewDir: File get() = File(workspaceRoot, ".hui-agent/preview")

    fun writeHtml(name: String = "index.html", html: String): PreviewResult = try {
        previewDir.mkdirs()
        val safe = name.replace(Regex("[^A-Za-z0-9_.-]"), "_")
        val f = File(previewDir, safe)
        f.writeText(html)
        PreviewResult(true, "file://${f.absolutePath}", f)
    } catch (e: Exception) {
        PreviewResult(false, error = e.message ?: "preview write failed")
    }

    fun previewFile(relPath: String): PreviewResult {
        val f = File(workspaceRoot, relPath)
        if (!f.exists()) return PreviewResult(false, error = "文件不存在: $relPath")
        if (f.length() > 4 * 1024 * 1024) return PreviewResult(false, error = "文件过大，无法预览（>4MB）")
        return PreviewResult(true, "file://${f.absolutePath}", f)
    }

    /** Persist PNG bytes captured from the preview WebView. Returns the absolute path or null. */
    fun saveScreenshot(pngBytes: ByteArray?, name: String = "screenshot.png"): String? {
        if (pngBytes == null || pngBytes.isEmpty()) return null
        return try {
            previewDir.mkdirs()
            val out = File(previewDir, name.replace(Regex("[^A-Za-z0-9_.-]"), "_"))
            FileOutputStream(out).use { os -> os.write(pngBytes) }
            out.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    fun previewDir(): File = previewDir.apply { mkdirs() }
}
