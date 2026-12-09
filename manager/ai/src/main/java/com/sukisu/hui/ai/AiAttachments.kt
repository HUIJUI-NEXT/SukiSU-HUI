package com.sukisu.hui.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/**
 * What the user attached to a message.
 *
 * An image is inlined as a data URL because gateways accept that form; a document
 * is not inlined (it would blow the context window), it is read as text when small
 * and described by path otherwise. Either way the local path travels with the
 * message, so a follow-up like "改一下这个文件" resolves without asking again.
 */
sealed interface AiAttachment {
    val displayName: String
    val localPath: String?

    data class Image(
        override val displayName: String,
        override val localPath: String?,
        val mimeType: String,
        val dataUrl: String,
        val pixelWidth: Int,
        val pixelHeight: Int,
    ) : AiAttachment

    data class Text(
        override val displayName: String,
        override val localPath: String?,
        val content: String,
        val truncated: Boolean,
    ) : AiAttachment

    data class OtherFile(
        override val displayName: String,
        override val localPath: String?,
        val size: Long,
        val mimeType: String,
    ) : AiAttachment
}

internal object AiAttachments {

    /** Long edge cap: a full-res phone photo costs too many tokens and adds nothing. */
    private const val MAX_EDGE = 1280
    private const val JPEG_QUALITY = 82
    private const val MAX_TEXT_BYTES = 96 * 1024
    private const val MAX_IMAGE_BYTES = 4 * 1024 * 1024

    private val TEXT_EXTENSIONS = setOf(
        "txt", "md", "json", "json5", "kt", "java", "sh", "py", "js", "ts", "css", "html",
        "xml", "yml", "yaml", "toml", "ini", "conf", "cfg", "log", "prop", "gradle", "kts",
        "c", "h", "cpp", "hpp", "rs", "go", "sql", "csv", "patch", "diff", "smali", "dex.txt",
        // 备份与配置文件：.bak/.old/.orig 这些几乎都是纯文本，只是后缀不同，
        // 用户明确要求能直接拖进来读，所以按文本处理而不是当成二进制。
        "bak", "backup", "old", "orig", "save", "sav", "txt~", "tmp.txt",
        "rc", "service", "prop.bak", "plist", "nfo", "readme",
    )

    /**
     * 明确拒绝的类型。
     *
     * 只挡 mp4：它是长视频，内联会撑爆上下文，作为“其它文件”又几乎没有可读信息。
     * 其余格式一律放行——能读成文本的读文本，图片转 data URL，二进制只带元信息。
     */
    private val BLOCKED_EXTENSIONS = setOf("mp4", "m4v")

    fun isBlocked(name: String, mime: String? = null): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext in BLOCKED_EXTENSIONS) return true
        return mime?.lowercase()?.startsWith("video/mp4") == true
    }

    /** 单次会话里附件数量上限。20 个是“一次看一批配置/日志”的实用上限。 */
    const val MAX_ATTACHMENTS = 20

    /** 所有文本附件的总字节预算：单个 96 KB，批量则整体封顶 480 KB。 */
    private const val MAX_TOTAL_TEXT_BYTES = 480 * 1024

    /** 内置服务下的单文件上限。用户自带端点时 [Limits.unlimited] 为真，不再限制。 */
    private const val BUILT_IN_MAX_IMAGE_BYTES = 100L * 1024 * 1024
    private const val BUILT_IN_MAX_FILE_BYTES = 500L * 1024 * 1024

    /**
     * 单文件大小上限。
     *
     * 内置服务与自建服务分开：内置额度有限，超出就明确拒绝；用户用自己的中转站与密钥时
     * 不再设限，因为能不能收这么大的文件由他选的网关和模型决定，不该由客户端替他决定。
     */
    data class Limits(
        val maxImageBytes: Long,
        val maxFileBytes: Long,
        val unlimited: Boolean,
    ) {
        companion object {
            val BuiltIn = Limits(BUILT_IN_MAX_IMAGE_BYTES, BUILT_IN_MAX_FILE_BYTES, unlimited = false)
            val Unlimited = Limits(Long.MAX_VALUE, Long.MAX_VALUE, unlimited = true)
        }
    }

    /** 按用户是否填过自己的配置决定用哪套上限。 */
    fun limitsFor(context: Context): Limits =
        if (AiConfig.isUserConfigured(context)) Limits.Unlimited else Limits.BuiltIn

    fun fromUri(context: Context, uri: Uri, limits: Limits = limitsFor(context)): Result<AiAttachment> = runCatching {
        val name = queryName(context, uri) ?: uri.lastPathSegment ?: "attachment"
        val mime = context.contentResolver.getType(uri).orEmpty()
        if (isBlocked(name, mime)) throw IOException("MP4 不支持上传：$name")
        val path = resolveRealPath(context, uri)
        val extension = name.substringAfterLast('.', "").lowercase()
        when {
            mime.startsWith("image/") || extension in IMAGE_EXTENSIONS ->
                readImage(context, uri, name, path, limits)

            extension in TEXT_EXTENSIONS || mime.startsWith("text/") -> readText(context, uri, name, path)

            else -> {
                val size = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                val actual = size.coerceAtLeast(0L)
                if (!limits.unlimited && actual > limits.maxFileBytes) {
                    throw IOException(
                        "文件过大：${name}（${actual / 1024 / 1024} MB，上限 ${limits.maxFileBytes / 1024 / 1024} MB）",
                    )
                }
                AiAttachment.OtherFile(name, path, actual, mime.ifBlank { "application/octet-stream" })
            }
        }
    }

    /**
     * 批量导入。
     *
     * 逐个处理而不是并发：一次选十几个文件时，并发解码图片会瞬间吃掉几百兆内存，
     * 而用户对“慢一点”的容忍度远高于“应用闪退”。超限与 MP4 会被跳过并回报原因。
     */
    fun fromUris(context: Context, uris: List<Uri>): Pair<List<AiAttachment>, List<String>> {
        val accepted = mutableListOf<AiAttachment>()
        val rejected = mutableListOf<String>()
        var textBudget = MAX_TOTAL_TEXT_BYTES
        uris.take(MAX_ATTACHMENTS).forEach { uri ->
            val result = fromUri(context, uri)
            val attachment = result.getOrNull()
            if (attachment == null) {
                rejected += (result.exceptionOrNull()?.message ?: "无法读取文件")
                return@forEach
            }
            // 总预算保护：20 个文本文件叠起来可能远超模型窗口，
            // 超出预算的按“已跳过”回报，而不是悄悄截断成一堆半截内容。
            if (attachment is AiAttachment.Text) {
                val cost = attachment.content.toByteArray(Charsets.UTF_8).size
                if (cost > textBudget) {
                    rejected += "${attachment.displayName}：文本总量超出预算，已跳过"
                    return@forEach
                }
                textBudget -= cost
            }
            accepted += attachment
        }
        if (uris.size > MAX_ATTACHMENTS) {
            rejected += "一次最多 ${MAX_ATTACHMENTS} 个文件，已忽略其余 ${uris.size - MAX_ATTACHMENTS} 个"
        }
        return accepted to rejected
    }

    /**
     * Resolves a path the user typed. The manager runs with root, so a path below
     * /data or /storage is readable even when no picker was used; media-store
     * lookups cover the case of a URI rather than a filesystem path.
     */
    fun fromPath(context: Context, raw: String): Result<AiAttachment> = runCatching {
        val path = raw.trim().removePrefix("file://")
        val file = File(path)
        if (!file.exists()) throw IOException("No such file: $path")
        val name = file.name
        val extension = name.substringAfterLast('.', "").lowercase()
        val limits = limitsFor(context)
        when {
            extension in IMAGE_EXTENSIONS ->
                readImage(context, Uri.fromFile(file), name, file.absolutePath, limits)

            extension in TEXT_EXTENSIONS ->
                readText(context, Uri.fromFile(file), name, file.absolutePath)

            else -> {
                if (!limits.unlimited && file.length() > limits.maxFileBytes) {
                    throw IOException(
                        "文件过大：$name（${file.length() / 1024 / 1024} MB，上限 ${limits.maxFileBytes / 1024 / 1024} MB）",
                    )
                }
                AiAttachment.OtherFile(name, file.absolutePath, file.length(), "application/octet-stream")
            }
        }
    }

    /**
     * 读取图片。
     *
     * 不能先 readBytes()：100 MB 的原图连同解码后的位图会瞬间吃掉几百兆内存。
     * 这里先流式拷到临时文件（超过上限立即中断），再用 inJustDecodeBounds 读尺寸、
     * 按 inSampleSize 采样解码，最后压到长边 1280 的 JPEG。峰值内存只跟目标尺寸有关，
     * 与源文件大小无关。
     */
    private fun readImage(
        context: Context,
        uri: Uri,
        name: String,
        path: String?,
        limits: Limits,
    ): AiAttachment {
        val temp = File.createTempFile("ai-img-", ".bin", context.cacheDir)
        try {
            var written = 0L
            context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        written += read
                        if (!limits.unlimited && written > limits.maxImageBytes) {
                            throw IOException(
                                "图片过大：${name}（超过 ${limits.maxImageBytes / 1024 / 1024} MB）",
                            )
                        }
                        output.write(buffer, 0, read)
                    }
                }
            } ?: throw IOException("Cannot open image: $name")

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temp.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                throw IOException("Cannot decode image: $name")
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight)
            }
            val bitmap = BitmapFactory.decodeFile(temp.absolutePath, options)
                ?: throw IOException("Cannot decode image: $name")
            val scaled = scaleDown(bitmap)
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            if (!scaled.isRecycled) scaled.recycle()
            val encoded = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            return AiAttachment.Image(
                displayName = name,
                localPath = path,
                mimeType = "image/jpeg",
                dataUrl = "data:image/jpeg;base64,$encoded",
                pixelWidth = scaled.width,
                pixelHeight = scaled.height,
            )
        } finally {
            runCatching { temp.delete() }
        }
    }

    private fun readText(context: Context, uri: Uri, name: String, path: String?): AiAttachment {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IOException("Cannot open file: $name")
        val truncated = bytes.size > MAX_TEXT_BYTES
        val slice = if (truncated) bytes.copyOf(MAX_TEXT_BYTES) else bytes
        return AiAttachment.Text(
            displayName = name,
            localPath = path,
            content = slice.toString(Charsets.UTF_8),
            truncated = truncated,
        )
    }

    private fun sampleSize(width: Int, height: Int): Int {
        if (width <= 0 || height <= 0) return 1
        var sample = 1
        while (width / sample > MAX_EDGE * 2 || height / sample > MAX_EDGE * 2) sample *= 2
        return sample
    }

    private fun scaleDown(source: Bitmap): Bitmap {
        val longEdge = maxOf(source.width, source.height)
        if (longEdge <= MAX_EDGE) return source
        val ratio = MAX_EDGE.toFloat() / longEdge
        return Bitmap.createScaledBitmap(
            source,
            (source.width * ratio).toInt().coerceAtLeast(1),
            (source.height * ratio).toInt().coerceAtLeast(1),
            true,
        )
    }

    private fun queryName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex("_display_name")
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    }.getOrNull()

    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "heic", "gif", "bmp")

    /** MediaStore exposes a plain path for files the manager is allowed to see. */
    private fun resolveRealPath(context: Context, uri: Uri): String? {
        if (uri.scheme == "file") return uri.path
        return runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex("_data")
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            }
        }.getOrNull()
    }
}

/** Reads any path through the root shell, used when no ContentResolver access exists. */
internal suspend fun readRootFile(host: com.sukisu.hui.ai.api.AiHost, path: String, maxBytes: Int): String? {
    val out = host.executeRootShell("head -c $maxBytes -- '${path.replace("'", "'\\''")}'")
    if (out.exitCode != 0) return null
    return out.output
}

/** Turns a message plus attachments into the wire form the gateway expects. */
internal fun buildUserContent(userText: String, attachments: List<AiAttachment>): String =
    buildString {
        append(userText)
        attachments.forEach { attachment ->
            if (isNotEmpty()) append("\n\n")
            when (attachment) {
                is AiAttachment.Image -> {
                    append("[图片] ").append(attachment.displayName)
                    attachment.localPath?.let { append("（路径：").append(it).append("）") }
                }

                is AiAttachment.Text -> {
                    append("[文件] ").append(attachment.displayName)
                    attachment.localPath?.let { append("（路径：").append(it).append("）") }
                    append("\n```\n").append(attachment.content).append("\n```")
                    if (attachment.truncated) append("\n（内容过长，已截断）")
                }

                is AiAttachment.OtherFile -> {
                    append("[文件] ").append(attachment.displayName)
                    append("（").append(attachment.size).append(" 字节，").append(attachment.mimeType).append("）")
                    attachment.localPath?.let { append(" 路径：").append(it) }
                }
            }
        }
    }
