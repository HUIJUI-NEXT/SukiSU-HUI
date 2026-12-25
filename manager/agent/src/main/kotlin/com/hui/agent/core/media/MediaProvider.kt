package com.hui.agent.core.media

import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.serialization.json.contentOrNull

/** MediaForge · M1 · 媒体类型与统一协议（不依赖任何 Provider 细节）。 */
enum class MediaKind { IMAGE, VIDEO, IMAGE_EDIT, IMAGE_TO_VIDEO, UPSCALE }

enum class MediaAssetKind { IMAGE, VIDEO, MASK }

enum class MediaJobStatus { QUEUED, RUNNING, POLLING, DOWNLOADING, DONE, FAILED, CANCELLED, EXPIRED }

fun MediaJobStatus.isTerminal(): Boolean =
    this == MediaJobStatus.DONE || this == MediaJobStatus.FAILED || this == MediaJobStatus.CANCELLED || this == MediaJobStatus.EXPIRED

/** 单个媒体后端的成本/能力声明；MediaRouter 用它过滤，MediaBudget 用它估价。 */
data class MediaCapabilities(
    val kinds: Set<MediaKind>,
    val maxImageSide: Int = 2048,
    val maxDurationSeconds: Int = 0,
    val maxBatch: Int = 1,
    val supportsMask: Boolean = false,
    val supportsFirstLastFrame: Boolean = false,
    val supportsReferenceImages: Boolean = false,
    val supportsNegativePrompt: Boolean = true,
    val supportsSeed: Boolean = true,
    val supportsStreamingProgress: Boolean = false,
    val supportsCancel: Boolean = false,
    val pricePerUnitCents: Long = 0L,
    /** "image"（每张）| "second"（每秒）| "job"（每次任务） */
    val unit: String = "image",
) {
    fun supports(kind: MediaKind): Boolean = kind in kinds
    fun label(): String = buildString {
        append(kinds.joinToString("/") { it.name.lowercase() })
        append(" · maxSide=").append(maxImageSide)
        if (maxDurationSeconds > 0) append(" · maxDur=").append(maxDurationSeconds).append('s')
        append(" · batch≤").append(maxBatch)
        append(" · ").append(pricePerUnitCents).append("c/").append(unit)
        if (supportsMask) append(" · mask")
        if (supportsFirstLastFrame) append(" · first/last-frame")
        if (supportsCancel) append(" · cancel")
    }
}

/** 生成物（落盘后 localPath 指向工作区 media/ 下的文件；未下载时只有 remoteUrl）。 */
data class MediaAsset(
    val id: String,
    val kind: MediaAssetKind,
    val mime: String,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long? = null,
    val bytes: Long = 0L,
    val sha256: String = "",
    val localPath: String? = null,
    val remoteUrl: String? = null,
    val thumbnailPath: String? = null,
    val providerId: String = "",
    val model: String = "",
    val promptHash: String = "",
    val createdAt: Long = 0L,
    val meta: Map<String, String> = emptyMap(),
)

/** 文生图 / 图编辑 / 放大 的统一入参（kind 由 manager 通过 kindOverride 或字段推断）。 */
data class ImageRequest(
    val prompt: String,
    val negativePrompt: String? = null,
    val size: String = "1024x1024",
    val aspectRatio: String? = null,
    val seed: Long? = null,
    val steps: Int? = null,
    val guidance: Double? = null,
    val style: String? = null,
    val n: Int = 1,
    val referenceImages: List<MediaAsset> = emptyList(),
    val mask: MediaAsset? = null,
    val extra: Map<String, String> = emptyMap(),
)

/** 文生视频 / 首尾帧 / 图生视频 的统一入参。 */
data class VideoRequest(
    val prompt: String,
    val negativePrompt: String? = null,
    val firstFrame: MediaAsset? = null,
    val lastFrame: MediaAsset? = null,
    val durationSeconds: Int = 5,
    val fps: Int = 24,
    val resolution: String = "1280x720",
    val motionStrength: Double? = null,
    val cameraControl: String? = null,
    val seed: Long? = null,
    val referenceImages: List<MediaAsset> = emptyList(),
    val audio: Boolean = false,
    val extra: Map<String, String> = emptyMap(),
)

data class MediaJob(
    val id: String,
    val providerId: String,
    val model: String,
    val kind: MediaKind,
    val status: MediaJobStatus,
    val progress: Float = 0f,
    val outputs: List<MediaAsset> = emptyList(),
    val error: String? = null,
    val estimatedCostCents: Long = 0L,
    val actualCostCents: Long = 0L,
    val createdAt: Long = 0L,
    val startedAt: Long? = null,
    val completedAt: Long? = null,
    val pollUrl: String? = null,
    val cancelHandle: String? = null,
    /** 由 MediaJobManager 写入，用于按工作区分组；Provider 不关心 */
    val workspace: String? = null,
    /** 弹回/参数快照（用于 UI “重新生成/变体”），由 manager 写入 */
    val requestKind: String? = null,
    val promptHash: String? = null,
)

class MediaException(message: String, val code: String = "media_error", cause: Throwable? = null) : Exception(message, cause)

/**
 * M1 · MediaProvider 抽象。
 * 约定：
 *  - `submitImage/submitVideo` 使用 `request.extra["clientJobId"]` 作为本地 job id（若未提供则自生成），
 *    这样 MediaJobManager 能用同一个 id 调 `poll(id) / cancel(id)`。
 *  - 不支持的 kind 返回 status=FAILED 的 MediaJob（error 给出原因），不抛异常、不假装成功。
 *  - `download(job, destDir)` 负责下载 / 解码 / 校验 sha256，返回 localPath 指向 destDir 内文件。
 */
interface MediaProvider {
    val id: String
    fun capabilities(): MediaCapabilities
    suspend fun submitImage(request: ImageRequest): MediaJob
    suspend fun submitVideo(request: VideoRequest): MediaJob
    suspend fun poll(jobId: String): MediaJob
    suspend fun cancel(jobId: String): Boolean
    suspend fun download(job: MediaJob, destDir: File): List<MediaAsset>
}

/** 缩略图生成抽象：core 不做 Bitmap 解码（无 Android API），由 app 注入实现；Noop 明确返回 false。 */
interface MediaThumbnailer {
    fun makeThumbnail(source: File, dest: File, maxSide: Int): Boolean
}

object NoopThumbnailer : MediaThumbnailer {
    override fun makeThumbnail(source: File, dest: File, maxSide: Int): Boolean = false
}

object MediaIds {
    fun jobId(): String = "mj_" + UUID.randomUUID().toString().replace("-", "").take(12)
    fun assetId(): String = "ma_" + UUID.randomUUID().toString().replace("-", "").take(12)
}

fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

fun promptHashOf(prompt: String): String = sha256Hex(prompt.toByteArray()).take(16)

fun extForMime(mime: String): String = when {
    mime.contains("png") -> "png"
    mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
    mime.contains("webp") -> "webp"
    mime.contains("gif") -> "gif"
    mime.contains("mp4") -> "mp4"
    mime.contains("webm") -> "webm"
    mime.contains("quicktime") || mime.contains("mov") -> "mov"
    else -> "bin"
}

fun mimeForExt(ext: String): String = when (ext.lowercase()) {
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "webp" -> "image/webp"
    "gif" -> "image/gif"
    "mp4" -> "video/mp4"
    "webm" -> "video/webm"
    "mov" -> "video/quicktime"
    else -> "application/octet-stream"
}

/** 从 "1024x768" 解析 (w,h)；非法返回 null。 */
fun parseSize(size: String): Pair<Int, Int>? {
    val m = Regex("""^\s*(\d{2,5})\s*[xX×]\s*(\d{2,5})\s*$""").matchEntire(size) ?: return null
    return m.groupValues[1].toInt() to m.groupValues[2].toInt()
}

/** 极简 dot-path 取值："data.0.taskId" 或 "data.output[0].url"。数组用数字段。 */
fun jsonPath(root: kotlinx.serialization.json.JsonElement, path: String): kotlinx.serialization.json.JsonElement? {
    if (path.isBlank()) return null
    var cur: kotlinx.serialization.json.JsonElement = root
    for (raw in path.replace("[", ".").replace("]", "").split('.')) {
        val seg = raw.trim()
        if (seg.isEmpty()) continue
        cur = when (cur) {
            is kotlinx.serialization.json.JsonObject -> cur[seg] ?: return null
            is kotlinx.serialization.json.JsonArray -> cur.getOrNull(seg.toIntOrNull() ?: return null) ?: return null
            else -> return null
        }
    }
    return cur
}

fun jsonPathString(root: kotlinx.serialization.json.JsonElement, path: String): String? =
    (jsonPath(root, path) as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
