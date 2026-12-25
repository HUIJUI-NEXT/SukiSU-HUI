package com.hui.agent.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.hui.agent.core.agent.AttachmentUi
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 轻量缩略图解码：按目标像素采样，不把原图整张读进内存。 */
@Composable
fun rememberThumbBitmap(path: String, targetPx: Int = 192): ImageBitmap? {
    val bmp by produceState<ImageBitmap?>(initialValue = null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val f = File(path)
                if (!f.isFile) return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                var sample = 1
                val long = maxOf(bounds.outWidth, bounds.outHeight)
                if (long > 0) while (long / (sample * 2) >= targetPx) sample *= 2
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
            }.getOrNull()
        }
    }
    return bmp
}

/** 聊天输入区 / 用户消息里的附件缩略卡片：图片显示真缩略图，文件显示图标+名称+大小；右上角可移除。 */
@Composable
fun AttachmentThumbCard(
    att: AttachmentUi,
    onRemove: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    size: Dp = 64.dp,
) {
    val colors = MaterialTheme.colorScheme
    val bmp = if (att.isImage) rememberThumbBitmap(att.path, 128) else null
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.size(if (att.isImage) size else size + 44.dp, size)
            .clip(shape)
            .background(colors.surfaceContainerHigh)
            .then(if (att.isImage) Modifier else Modifier.border(1.dp, colors.outlineVariant.copy(alpha = .5f), shape))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics { contentDescription = "附件 ${att.name}，${att.mime}，${AttachmentFormat.bytes(att.bytes)}" },
    ) {
        if (att.isImage) {
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    HuiGlyph(HuiGlyphKey.Media, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
                }
            }
        } else {
            Row(
                Modifier.fillMaxSize().padding(horizontal = HuiSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xxs),
            ) {
                HuiGlyph(HuiGlyphKey.Folder, Modifier.size(18.dp), tint = colors.primary)
                Column(Modifier.weight(1f)) {
                    Text(
                        att.name, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, color = colors.onSurface,
                    )
                    Text(
                        AttachmentFormat.bytes(att.bytes), style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant, maxLines = 1,
                    )
                }
            }
        }
        if (onRemove != null) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(2.dp).size(18.dp)
                    .clip(HuiShapes.full)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(onClick = onRemove)
                    .semantics { contentDescription = "移除附件 ${att.name}" },
                contentAlignment = Alignment.Center,
            ) {
                Text("✕", style = MaterialTheme.typography.labelSmall, color = Color.White)
            }
        }
    }
}

/** 用户消息气泡里的附件行（横向滚动，点击查看）。 */
@Composable
fun MessageAttachmentRow(
    attachments: List<AttachmentUi>,
    onOpen: (AttachmentUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
    ) {
        attachments.forEach { a ->
            AttachmentThumbCard(att = a, onRemove = null, onClick = { onOpen(a) }, size = 72.dp)
        }
    }
}

object AttachmentFormat {
    fun bytes(n: Long): String = when {
        n >= 1L shl 30 -> "%.1fGB".format(n / 1073741824.0)
        n >= 1L shl 20 -> "%.1fMB".format(n / 1048576.0)
        n >= 1024 -> "%.1fKB".format(n / 1024.0)
        else -> "${n}B"
    }

    fun kindLabel(mime: String, name: String): String {
        val ext = name.substringAfterLast('.', "").uppercase()
        return when {
            mime.startsWith("image/") -> "图片"
            mime.startsWith("video/") -> "视频"
            mime.startsWith("audio/") -> "音频"
            mime == "application/pdf" -> "PDF"
            mime.startsWith("text/") || ext in setOf("KT", "JAVA", "PY", "JS", "TS", "JSON", "MD", "XML", "YAML", "YML", "CSV") -> "文本"
            else -> "文件"
        }
    }
}

/** 用外部应用打开附件（FileProvider content URI）。 */
private fun openWithExternal(context: Context, att: AttachmentUi): Boolean = runCatching {
    val uri: Uri = FileProvider.getUriForFile(context, context.packageName + ".files", File(att.path))
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, att.mime.ifBlank { "*/*" })
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(Intent.createChooser(intent, "打开 ${att.name}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
}.getOrDefault(false)

/** 文本预览：按文件名识别语言，最多读 1MB 前 20000 字。 */
private fun loadTextPreview(path: String): String? = runCatching {
    val f = File(path)
    if (!f.isFile) return@runCatching null
    val bytes = f.inputStream().use { it.readNBytes(1_000_000) }
    val text = String(bytes, Charsets.UTF_8)
    if (text.count { it == '\u0000' } > 8) return@runCatching null
    if (text.length > 20_000) text.take(20_000) + "\n…（已截断，仅预览前 20000 字）" else text
}.getOrNull()

/**
 * 附件查看器（全屏 Dialog）：
 *  - 图片：可缩放/拖动查看（双指捏合、双击复位）
 *  - 文本 / 代码 / JSON 等：等宽字体滚动查看
 *  - 其它二进制：显示元数据 + 前 48 字节十六进制 + 「用其他应用打开」
 */
@Composable
fun AttachmentViewerDialog(att: AttachmentUi, onDismiss: () -> Unit) {
    val context = LocalContext.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            Modifier.fillMaxSize().background(Color(0xE6000000)).clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(HuiSpacing.md)
                    .pointerInput(Unit) { detectTapGestures(onTap = {}, onLongPress = {}) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            att.name, style = MaterialTheme.typography.titleMedium, color = Color.White,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${AttachmentFormat.kindLabel(att.mime, att.name)} · ${att.mime.ifBlank { "未知类型" }} · ${AttachmentFormat.bytes(att.bytes)}",
                            style = MaterialTheme.typography.labelMedium, color = Color(0xFFB9C2D0), maxLines = 1,
                        )
                    }
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.semantics { contentDescription = "关闭预览" },
                    ) { Text("关闭", color = Color.White) }
                }

                when {
                    att.isImage && File(att.path).isFile -> {
                        var scale by remember(att.path) { mutableStateOf(1f) }
                        var offsetX by remember(att.path) { mutableStateOf(0f) }
                        var offsetY by remember(att.path) { mutableStateOf(0f) }
                        val bmp = rememberFullBitmap(att.path)
                        Box(
                            Modifier.fillMaxWidth().heightIn(max = 560.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.Black)
                                .pointerInput(att.path) {
                                    detectTransformGestures { _, pan, zoom, _ ->
                                        scale = (scale * zoom).coerceIn(1f, 6f)
                                        if (scale > 1f) {
                                            offsetX += pan.x; offsetY += pan.y
                                        } else { offsetX = 0f; offsetY = 0f }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = "图片预览 ${att.name}",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize().graphicsLayer {
                                        scaleX = scale; scaleY = scale
                                        translationX = offsetX; translationY = offsetY
                                    },
                                )
                            } else {
                                Text("图片无法解码", color = Color(0xFFB9C2D0), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Text(
                            "双指缩放 · 拖动平移 · 点空白处关闭",
                            style = MaterialTheme.typography.labelMedium, color = Color(0xFF9AA5B4),
                        )
                    }
                    else -> {
                        val text by produceState<String?>(initialValue = null, att.path) {
                            value = withContext(Dispatchers.IO) { loadTextPreview(att.path) }
                        }
                        val t = text
                        if (t != null) {
                            Box(
                                Modifier.fillMaxWidth().heightIn(max = 520.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0xFF11151C))
                                    .verticalScroll(rememberScrollState())
                                    .padding(HuiSpacing.sm),
                            ) {
                                Text(
                                    t,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = Color(0xFFE3E8F0),
                                )
                            }
                        } else {
                            Box(
                                Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 360.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0xFF11151C))
                                    .padding(HuiSpacing.sm),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                                    HuiGlyph(HuiGlyphKey.Folder, Modifier.size(32.dp), tint = Color(0xFF9AA5B4))
                                    Text(
                                        "二进制文件（${att.mime.ifBlank { "未知类型" }}）",
                                        style = MaterialTheme.typography.bodySmall, color = Color(0xFFE3E8F0),
                                    )
                                    Text(
                                        hexHead(att.path),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = Color(0xFF8A94A6),
                                    )
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                            TextButton(onClick = { openWithExternal(context, att) }) { Text("用其他应用打开", color = Color(0xFF8AB4FF)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberFullBitmap(path: String): ImageBitmap? {
    val bmp by produceState<ImageBitmap?>(initialValue = null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val f = File(path)
                if (!f.isFile) return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                val maxSide = 2048
                var sample = 1
                val long = maxOf(bounds.outWidth, bounds.outHeight)
                if (long > 0) while (long / (sample * 2) >= maxSide) sample *= 2
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
            }.getOrNull()
        }
    }
    return bmp
}

private fun hexHead(path: String): String = runCatching {
    val f = File(path)
    if (!f.isFile) return@runCatching "（文件不存在）"
    val bytes = f.inputStream().use { it.readNBytes(48) }
    bytes.joinToString(" ") { "%02X".format(it) } + if (f.length() > 48) " …" else ""
}.getOrDefault("")
