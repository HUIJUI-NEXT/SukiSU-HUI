package com.hui.agent.core.media.provider

import com.hui.agent.core.media.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * M2 · RunningHub（国内 ComfyUI 工作流托管平台）：/task/open → /task/status → /task/outputs → /task/cancel。
 * 工作流 ID（workflowId）由用户在 manifest 或构造参数中给出；图像/视频取决于所绑定工作流。
 */
class RunningHubProvider(
    override val id: String = "runninghub",
    private val baseUrl: String = "https://www.runninghub.ai",
    private val apiKey: () -> String? = { null },
    private val workflowId: String,
    private val kind: MediaKind = MediaKind.IMAGE,
    private val timeoutSec: Long = 60,
) : MediaProvider {

    private class Remote(val taskId: String)

    private val root = baseUrl.trimEnd('/')
    private val state = ConcurrentHashMap<String, Remote>()

    override fun capabilities(): MediaCapabilities = MediaCapabilities(
        kinds = if (kind == MediaKind.IMAGE) setOf(MediaKind.IMAGE, MediaKind.IMAGE_EDIT) else setOf(kind),
        maxImageSide = 4096, maxDurationSeconds = if (kind == MediaKind.VIDEO || kind == MediaKind.IMAGE_TO_VIDEO) 30 else 0, maxBatch = 4,
        supportsMask = true, supportsFirstLastFrame = kind == MediaKind.IMAGE_TO_VIDEO,
        supportsReferenceImages = true, supportsNegativePrompt = true, supportsSeed = true,
        supportsStreamingProgress = false, supportsCancel = true, pricePerUnitCents = 1,
        unit = if (kind == MediaKind.VIDEO || kind == MediaKind.IMAGE_TO_VIDEO) "second" else "image",
    )

    private fun key(): String = apiKey() ?: ""

    override suspend fun submitImage(request: ImageRequest): MediaJob = withContext(Dispatchers.IO) {
        val jobId = request.extra["clientJobId"] ?: MediaIds.jobId()
        if (kind != MediaKind.IMAGE) return@withContext mediaFailedJob(jobId, id, "runninghub", MediaKind.IMAGE, "该 RunningHub 工作流是 ${kind.name} 类型，不能用于图像生成")
        if (key().isBlank()) return@withContext mediaFailedJob(jobId, id, "runninghub", MediaKind.IMAGE, "RunningHub API Key 未配置（设置 → 媒体 → runninghub）")
        val (w, h) = parseSize(request.size) ?: (1024 to 1024)
        val nodeInfo = buildJsonArray {
            add(node("6", "text", request.prompt))
            request.negativePrompt?.takeIf { it.isNotBlank() }?.let { add(node("7", "text", it)) }
            add(node("5", "width", w.toString()))
            add(node("5", "height", h.toString()))
            add(node("3", "seed", (request.seed ?: kotlin.random.Random.nextLong(0, 1L shl 31)).toString()))
            add(node("3", "steps", (request.steps ?: 25).toString()))
            request.extra["strength"]?.let { add(node("3", "denoise", it)) }
            add(node("3", "batch_size", request.n.coerceIn(1, 4).toString()))
        }
        val body = buildJsonObject {
            put("apiKey", key()); put("workflowId", workflowId); put("nodeInfoList", nodeInfo)
        }.toString()
        val (code, text) = MediaHttp.postJson("$root/task/open", emptyMap(), body, timeoutSec)
        if (code !in 200..299) return@withContext mediaFailedJob(jobId, id, "runninghub", MediaKind.IMAGE, "POST /task/open HTTP $code: ${text.take(200)}")
        val taskId = parseTaskId(text) ?: return@withContext mediaFailedJob(jobId, id, "runninghub", MediaKind.IMAGE, "task/open 响应缺少 taskId: ${text.take(200)}")
        state[jobId] = Remote(taskId)
        val now = System.currentTimeMillis()
        MediaJob(id = jobId, providerId = id, model = "runninghub:$workflowId", kind = MediaKind.IMAGE, status = MediaJobStatus.POLLING,
            progress = 0.05f, pollUrl = "$root/task/status", cancelHandle = taskId, createdAt = now, startedAt = now)
    }

    override suspend fun submitVideo(request: VideoRequest): MediaJob = withContext(Dispatchers.IO) {
        val jobId = request.extra["clientJobId"] ?: MediaIds.jobId()
        val k = if (kind == MediaKind.IMAGE_TO_VIDEO || kind == MediaKind.VIDEO) kind
        else return@withContext mediaFailedJob(jobId, id, "runninghub", MediaKind.VIDEO, "该 RunningHub 工作流是 ${kind.name} 类型，不能用于视频")
        if (key().isBlank()) return@withContext mediaFailedJob(jobId, id, "runninghub", k, "RunningHub API Key 未配置")
        val (w, h) = parseSize(request.resolution) ?: (1280 to 720)
        val nodeInfo = buildJsonArray {
            add(node("6", "text", request.prompt))
            add(node("5", "width", w.toString())); add(node("5", "height", h.toString()))
            add(node("3", "seed", (request.seed ?: 1L).toString()))
            add(node("9", "duration", request.durationSeconds.toString()))
            add(node("9", "fps", request.fps.toString()))
        }
        val body = buildJsonObject { put("apiKey", key()); put("workflowId", workflowId); put("nodeInfoList", nodeInfo) }.toString()
        val (code, text) = MediaHttp.postJson("$root/task/open", emptyMap(), body, timeoutSec)
        if (code !in 200..299) return@withContext mediaFailedJob(jobId, id, "runninghub", k, "POST /task/open HTTP $code: ${text.take(200)}")
        val taskId = parseTaskId(text) ?: return@withContext mediaFailedJob(jobId, id, "runninghub", k, "task/open 响应缺少 taskId")
        state[jobId] = Remote(taskId)
        val now = System.currentTimeMillis()
        MediaJob(id = jobId, providerId = id, model = "runninghub:$workflowId", kind = k, status = MediaJobStatus.POLLING, progress = 0.05f,
            pollUrl = "$root/task/status", cancelHandle = taskId, createdAt = now, startedAt = now)
    }

    override suspend fun poll(jobId: String): MediaJob = withContext(Dispatchers.IO) {
        val st = state[jobId] ?: throw MediaException("runninghub: unknown job $jobId", "unknown_job")
        val body = buildJsonObject { put("apiKey", key()); put("taskId", st.taskId) }.toString()
        val (code, text) = MediaHttp.postJson("$root/task/status", emptyMap(), body, timeoutSec)
        if (code !in 200..299) return@withContext mediaFailedJob(jobId, id, "runninghub:$workflowId", kind, "POST /task/status HTTP $code")
        val status = parseTaskStatus(text)
        val now = System.currentTimeMillis()
        when (status) {
            "SUCCESS", "SUCCEEDED", "DONE" -> {
                val (c2, t2) = MediaHttp.postJson("$root/task/outputs", emptyMap(), body, timeoutSec)
                if (c2 !in 200..299) return@withContext mediaFailedJob(jobId, id, "runninghub", kind, "POST /task/outputs HTTP $c2")
                val assets = parseOutputs(t2, id)
                if (assets.isEmpty()) mediaFailedJob(jobId, id, "runninghub", kind, "outputs 为空：${t2.take(200)}")
                else MediaJob(id = jobId, providerId = id, model = "runninghub:$workflowId", kind = kind, status = MediaJobStatus.DONE, progress = 1f,
                    outputs = assets, createdAt = now, completedAt = now)
            }
            "FAILED", "ERROR" -> mediaFailedJob(jobId, id, "runninghub:$workflowId", kind, "任务失败：${parseTaskMessage(text) ?: "unknown"}")
            "CANCELED", "CANCELLED" -> MediaJob(id = jobId, providerId = id, model = "runninghub:$workflowId", kind = kind, status = MediaJobStatus.CANCELLED, createdAt = now, completedAt = now)
            else -> MediaJob(id = jobId, providerId = id, model = "runninghub:$workflowId", kind = kind, status = MediaJobStatus.POLLING, progress = 0.4f, createdAt = now)
        }
    }

    override suspend fun cancel(jobId: String): Boolean {
        val st = state.remove(jobId) ?: return false
        val body = buildJsonObject { put("apiKey", key()); put("taskId", st.taskId) }.toString()
        runCatching { MediaHttp.postJson("$root/task/cancel", emptyMap(), body, timeoutSec) }
        return true
    }

    override suspend fun download(job: MediaJob, destDir: File): List<MediaAsset> = withContext(Dispatchers.IO) {
        MediaDownload.fetchOutputs(job, destDir, emptyMap())
    }

    private fun node(nodeId: String, fieldName: String, fieldValue: String) = buildJsonObject {
        put("nodeId", nodeId); put("fieldName", fieldName); put("fieldValue", fieldValue)
    }

    companion object {
        internal fun parseTaskId(text: String): String? = runCatching {
            val o = Json.parseToJsonElement(text).jsonObject
            o["data"]?.jsonObject?.get("taskId")?.jsonPrimitive?.contentOrNull
                ?: o["taskId"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()

        internal fun parseTaskStatus(text: String): String? = runCatching {
            val o = Json.parseToJsonElement(text).jsonObject
            (o["data"]?.jsonObject?.get("taskStatus")?.jsonPrimitive?.contentOrNull
                ?: o["taskStatus"]?.jsonPrimitive?.contentOrNull)?.uppercase()
        }.getOrNull()

        internal fun parseTaskMessage(text: String): String? = runCatching {
            val o = Json.parseToJsonElement(text).jsonObject
            o["data"]?.jsonObject?.get("failedReason")?.jsonPrimitive?.contentOrNull
                ?: o["msg"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()

        internal fun parseOutputs(text: String, providerId: String): List<MediaAsset> {
            val now = System.currentTimeMillis()
            return runCatching {
                val root = Json.parseToJsonElement(text).jsonObject
                val arr = root["data"]?.jsonArray ?: return emptyList()
                arr.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val url = o["fileUrl"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val ext = o["fileType"]?.jsonPrimitive?.contentOrNull
                        ?: url.substringBefore('?').substringAfterLast('.', "png")
                    val mime = mimeForExt(ext)
                    MediaAsset(id = MediaIds.assetId(),
                        kind = if (mime.startsWith("video/")) MediaAssetKind.VIDEO else MediaAssetKind.IMAGE,
                        mime = mime, remoteUrl = url, providerId = providerId, model = "runninghub", createdAt = now)
                }
            }.getOrDefault(emptyList())
        }
    }
}
