package com.hui.agent.core.media.provider

import com.hui.agent.core.media.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * M2 · 视频生成后端（Runway Gen-3 / 兼容 /v1/image_to_video 的网关；Luma 风格接口可经 manifest 适配）。
 *  - 提交：POST /v1/image_to_video（首帧 data URL + promptText + duration + ratio）
 *  - 轮询：GET /v1/tasks/{id}
 *  - 取消：POST /v1/tasks/{id}/cancel
 */
class RunwayProvider(
    override val id: String = "runway",
    private val baseUrl: String = "https://api.dev.runwayml.com/v1",
    private val apiKey: () -> String? = { null },
    private val model: String = "gen3a_turbo",
    private val timeoutSec: Long = 90,
) : MediaProvider {

    private class Remote(val taskId: String)

    private val root = baseUrl.trimEnd('/')
    private val state = ConcurrentHashMap<String, Remote>()

    override fun capabilities(): MediaCapabilities = MediaCapabilities(
        kinds = setOf(MediaKind.VIDEO, MediaKind.IMAGE_TO_VIDEO),
        maxImageSide = 4096, maxDurationSeconds = 10, maxBatch = 1,
        supportsMask = false, supportsFirstLastFrame = false, supportsReferenceImages = true,
        supportsNegativePrompt = false, supportsSeed = true, supportsStreamingProgress = false,
        supportsCancel = true, pricePerUnitCents = 10, unit = "second",
    )

    private fun headers(): Map<String, String> {
        val k = apiKey() ?: ""
        return mapOf("Authorization" to "Bearer $k", "X-Runway-Version" to "2024-11-06")
    }

    override suspend fun submitImage(request: ImageRequest): MediaJob {
        val jobId = request.extra["clientJobId"] ?: MediaIds.jobId()
        return mediaFailedJob(jobId, id, model, MediaKind.IMAGE, "runway 仅支持视频；图像请使用 openai-images / stability / comfyui")
    }

    override suspend fun submitVideo(request: VideoRequest): MediaJob = withContext(Dispatchers.IO) {
        val jobId = request.extra["clientJobId"] ?: MediaIds.jobId()
        if (apiKey().isNullOrBlank()) return@withContext mediaFailedJob(jobId, id, model, MediaKind.IMAGE_TO_VIDEO, "Runway API Key 未配置")
        val first = request.firstFrame
        if (first == null) {
            return@withContext mediaFailedJob(jobId, id, model, MediaKind.IMAGE_TO_VIDEO, "runway 需要首帧图 firstFrame（文生视频请用稳定性/ComfyUI 视频工作流，或直接传首帧）")
        }
        val file = first.localPath?.let { File(it) }?.takeIf { it.isFile }
            ?: return@withContext mediaFailedJob(jobId, id, model, MediaKind.IMAGE_TO_VIDEO, "首帧图缺少本地文件")
        val b64 = Base64.getEncoder().encodeToString(file.readBytes())
        val dataUrl = "data:${first.mime.ifBlank { "image/png" }};base64,$b64"
        val body = buildJsonObject {
            put("promptImage", dataUrl)
            if (request.prompt.isNotBlank()) put("promptText", request.prompt)
            put("model", model)
            put("duration", if (request.durationSeconds >= 10) 10 else 5)
            put("ratio", ratioOf(request.resolution))
            put("watermark", false)
            request.seed?.let { put("seed", it) }
        }.toString()
        val (code, text) = MediaHttp.postJson("$root/image_to_video", headers(), body, timeoutSec)
        if (code !in 200..299) return@withContext mediaFailedJob(jobId, id, model, MediaKind.IMAGE_TO_VIDEO, "HTTP $code: ${text.take(300)}")
        val taskId = runCatching { Json.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.contentOrNull }.getOrNull()
            ?: return@withContext mediaFailedJob(jobId, id, model, MediaKind.IMAGE_TO_VIDEO, "响应缺少 id: ${text.take(200)}")
        state[jobId] = Remote(taskId)
        val now = System.currentTimeMillis()
        MediaJob(id = jobId, providerId = id, model = model, kind = MediaKind.IMAGE_TO_VIDEO, status = MediaJobStatus.POLLING, progress = 0.05f,
            pollUrl = "$root/tasks/$taskId", cancelHandle = taskId, createdAt = now, startedAt = now)
    }

    override suspend fun poll(jobId: String): MediaJob = withContext(Dispatchers.IO) {
        val st = state[jobId] ?: throw MediaException("runway: unknown job $jobId", "unknown_job")
        val (code, text) = MediaHttp.getJson("$root/tasks/${st.taskId}", headers(), timeoutSec)
        if (code !in 200..299) return@withContext mediaFailedJob(jobId, id, model, MediaKind.IMAGE_TO_VIDEO, "GET /tasks HTTP $code: ${text.take(200)}")
        parseTask(jobId, id, model, text, System.currentTimeMillis())
    }

    override suspend fun cancel(jobId: String): Boolean {
        val st = state.remove(jobId) ?: return false
        runCatching { MediaHttp.postJson("$root/tasks/${st.taskId}/cancel", headers(), "{}", timeoutSec) }
        return true
    }

    override suspend fun download(job: MediaJob, destDir: File): List<MediaAsset> = withContext(Dispatchers.IO) {
        MediaDownload.fetchOutputs(job, destDir, mapOf("Authorization" to "Bearer ${apiKey() ?: ""}"))
    }

    private fun ratioOf(resolution: String): String {
        val (w, h) = parseSize(resolution) ?: (1280 to 720)
        return if (w >= h) "1280:720" else "720:1280"
    }

    companion object {
        /** 纯函数：解析 /tasks/{id} 响应为 MediaJob。 */
        internal fun parseTask(jobId: String, providerId: String, model: String, text: String, now: Long): MediaJob {
            val o = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
                ?: return mediaFailedJob(jobId, providerId, model, MediaKind.IMAGE_TO_VIDEO, "tasks 响应不是 JSON")
            val status = o["status"]?.jsonPrimitive?.contentOrNull?.uppercase() ?: "RUNNING"
            val progress = o["progress"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.toFloat()?.coerceIn(0f, 1f) ?: 0.4f
            return when (status) {
                "SUCCEEDED" -> {
                    val outputs = o["output"]?.jsonArray?.mapNotNull { it.jsonPrimitive?.contentOrNull } ?: emptyList()
                    val assets = outputs.map { url ->
                        MediaAsset(id = MediaIds.assetId(), kind = MediaAssetKind.VIDEO, mime = "video/mp4", remoteUrl = url,
                            providerId = providerId, model = model, createdAt = now)
                    }
                    if (assets.isEmpty()) mediaFailedJob(jobId, providerId, model, MediaKind.IMAGE_TO_VIDEO, "SUCCEEDED 但 output 为空")
                    else MediaJob(id = jobId, providerId = providerId, model = model, kind = MediaKind.IMAGE_TO_VIDEO, status = MediaJobStatus.DONE,
                        progress = 1f, outputs = assets, createdAt = now, completedAt = now)
                }
                "FAILED" -> mediaFailedJob(jobId, providerId, model, MediaKind.IMAGE_TO_VIDEO, "任务失败：${o["failure"]?.jsonPrimitive?.contentOrNull ?: "unknown"}")
                "CANCELLED", "CANCELED" -> MediaJob(id = jobId, providerId = providerId, model = model, kind = MediaKind.IMAGE_TO_VIDEO, status = MediaJobStatus.CANCELLED, createdAt = now, completedAt = now)
                else -> MediaJob(id = jobId, providerId = providerId, model = model, kind = MediaKind.IMAGE_TO_VIDEO, status = MediaJobStatus.POLLING, progress = progress, createdAt = now)
            }
        }
    }
}
