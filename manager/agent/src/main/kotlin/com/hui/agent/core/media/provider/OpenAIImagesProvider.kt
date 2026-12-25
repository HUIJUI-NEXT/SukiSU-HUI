package com.hui.agent.core.media.provider

import com.hui.agent.core.media.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * M2 · OpenAI Images 兼容后端（/images/generations + /images/edits）。
 * 覆盖 OpenAI 官方、任意兼容网关（base_url 可配）、以及通过 manifest 指向的代理。
 * 注意：OpenAI Images 是同步接口，submit 成功后返回 status=DONE + outputs(remoteUrl)；
 * 有 url 用 url 下载，只有 b64_json 时用 "b64:<data>" 内联，由 MediaDownload 解码落盘。
 */
class OpenAIImagesProvider(
    override val id: String = "openai-images",
    private val baseUrl: String = "https://api.openai.com/v1",
    private val apiKey: () -> String? = { null },
    private val model: String = "gpt-image-1",
    private val timeoutSec: Long = 180,
) : MediaProvider {

    private val root = baseUrl.trimEnd('/')
    private val state = ConcurrentHashMap<String, MediaJob>()

    override fun capabilities(): MediaCapabilities = MediaCapabilities(
        kinds = setOf(MediaKind.IMAGE, MediaKind.IMAGE_EDIT),
        maxImageSide = 4096, maxDurationSeconds = 0, maxBatch = 4,
        supportsMask = true, supportsFirstLastFrame = false, supportsReferenceImages = true,
        supportsNegativePrompt = true, supportsSeed = false, supportsStreamingProgress = false,
        supportsCancel = false, pricePerUnitCents = 4, unit = "image",
    )

    private fun authHeaders(): Map<String, String> {
        val k = apiKey()
        return if (k.isNullOrBlank()) emptyMap() else mapOf("Authorization" to "Bearer $k")
    }

    override suspend fun submitImage(request: ImageRequest): MediaJob = withContext(Dispatchers.IO) {
        val jobId = request.extra["clientJobId"] ?: MediaIds.jobId()
        val kind = when {
            request.extra["mode"] == "upscale" -> MediaKind.UPSCALE
            request.referenceImages.isNotEmpty() || request.mask != null -> MediaKind.IMAGE_EDIT
            else -> MediaKind.IMAGE
        }
        if (kind == MediaKind.UPSCALE) {
            return@withContext mediaFailedJob(jobId, id, model, kind, "openai-images 不支持 upscale（可用 stability / local-diffusers / comfyui）")
        }
        if (kind == MediaKind.IMAGE_EDIT) {
            val ref = request.referenceImages.firstOrNull()
                ?: return@withContext mediaFailedJob(jobId, id, model, kind, "image edit 需要 referenceImages[0]")
            val refFile = ref.localPath?.let { File(it) }?.takeIf { it.isFile }
                ?: return@withContext mediaFailedJob(jobId, id, model, kind, "参考图缺少本地文件，无法上传（先下载到本地）")
            val fields = LinkedHashMap<String, String>()
            fields["model"] = model
            fields["prompt"] = request.prompt
            fields["size"] = request.size.ifBlank { "1024x1024" }
            fields["n"] = request.n.coerceIn(1, 4).toString()
            request.negativePrompt?.takeIf { it.isNotBlank() }?.let { fields["negative_prompt"] = it }
            val files = LinkedHashMap<String, File>()
            files["image"] = refFile
            request.mask?.localPath?.let { File(it) }?.takeIf { it.isFile }?.let { files["mask"] = it }
            val (code, body) = MediaHttp.postMultipart("$root/images/edits", authHeaders(), fields, files, timeoutSec)
            if (code !in 200..299) {
                val err = jsonErrorMessage(body) ?: body.take(300)
                return@withContext mediaFailedJob(jobId, id, model, kind, "HTTP $code: $err")
            }
            val job = parseImageResponse(jobId, id, model, kind, body, promptHashOf(request.prompt))
            if (job.status == MediaJobStatus.DONE) state[jobId] = job
            job
        } else {
            val size = effectiveSize(request)
            val bodyText = buildGenerationBody(request, model, size)
            val (code, body) = MediaHttp.postJson("$root/images/generations", authHeaders(), bodyText, timeoutSec)
            if (code !in 200..299) {
                val err = jsonErrorMessage(body) ?: body.take(300)
                return@withContext mediaFailedJob(jobId, id, model, kind, "HTTP $code: $err")
            }
            val job = parseImageResponse(jobId, id, model, kind, body, promptHashOf(request.prompt))
            if (job.status == MediaJobStatus.DONE) state[jobId] = job
            job
        }
    }

    override suspend fun submitVideo(request: VideoRequest): MediaJob {
        val jobId = request.extra["clientJobId"] ?: MediaIds.jobId()
        return mediaFailedJob(jobId, id, model, MediaKind.VIDEO, "openai-images 仅支持图像；视频请使用 runway / stability / comfyui")
    }

    override suspend fun poll(jobId: String): MediaJob {
        state[jobId]?.let { return it }
        throw MediaException("openai-images: unknown job $jobId（同步接口，无远程轮询）", "unknown_job")
    }

    override suspend fun cancel(jobId: String): Boolean = state.remove(jobId) != null

    override suspend fun download(job: MediaJob, destDir: File): List<MediaAsset> = withContext(Dispatchers.IO) {
        MediaDownload.fetchOutputs(job, destDir, authHeaders())
    }

    companion object {
        internal fun effectiveSize(request: ImageRequest): String = request.size.ifBlank {
            when (request.aspectRatio?.lowercase()) {
                "portrait", "3:4", "9:16" -> "1024x1536"
                "landscape", "16:9", "4:3" -> "1536x1024"
                else -> "1024x1024"
            }
        }

        /** 纯函数：构造 /images/generations 请求体（可单测）。 */
        internal fun buildGenerationBody(request: ImageRequest, model: String, size: String): String = buildJsonObject {
            put("model", model)
            put("prompt", request.prompt)
            put("n", request.n.coerceIn(1, 4))
            put("size", size)
            put("response_format", "b64_json")
            request.negativePrompt?.takeIf { it.isNotBlank() }?.let { put("negative_prompt", it) }
            request.seed?.let { put("seed", it) }
            request.steps?.let { put("steps", it) }
            request.guidance?.let { put("guidance_scale", it) }
            request.style?.takeIf { it.isNotBlank() }?.let { put("style", it) }
            for ((k, v) in request.extra) if (k != "clientJobId") put(k, v)
        }.toString()

        /** 纯函数：解析 `/images/generations|edits` 响应为 MediaJob（url 或 b64_json 都转成 outputs）。 */
        internal fun parseImageResponse(jobId: String, providerId: String, model: String, kind: MediaKind, body: String, promptHash: String): MediaJob {
            val now = System.currentTimeMillis()
            return try {
                val root = Json.parseToJsonElement(body).jsonObject
                val data = root["data"]?.jsonArray ?: error("missing data[]")
                val assets = ArrayList<MediaAsset>()
                var idx = 0
                for (el in data) {
                    val o = el.jsonObject
                    val url = o["url"]?.jsonPrimitive?.contentOrNull
                    val b64 = o["b64_json"]?.jsonPrimitive?.contentOrNull
                    val remote = url ?: b64?.let { "b64:$it" } ?: continue
                    val revised = o["revised_prompt"]?.jsonPrimitive?.contentOrNull ?: ""
                    assets += MediaAsset(
                        id = MediaIds.assetId(), kind = MediaAssetKind.IMAGE, mime = "image/png",
                        remoteUrl = remote, providerId = providerId, model = model, promptHash = promptHash,
                        createdAt = now, meta = buildMap {
                            put("batchIndex", idx.toString())
                            if (revised.isNotBlank()) put("revisedPrompt", revised.take(300))
                        },
                    )
                    idx++
                }
                if (assets.isEmpty()) error("empty data[]")
                MediaJob(id = jobId, providerId = providerId, model = model, kind = kind, status = MediaJobStatus.DONE,
                    progress = 1f, outputs = assets, createdAt = now, startedAt = now, completedAt = now, promptHash = promptHash)
            } catch (e: Exception) {
                mediaFailedJob(jobId, providerId, model, kind, "响应解析失败: ${e.message ?: e.javaClass.simpleName}")
            }
        }

        internal fun jsonErrorMessage(body: String): String? = runCatching {
            val root = Json.parseToJsonElement(body).jsonObject
            val err = root["error"]
            when (err) {
                is JsonObject -> err["message"]?.jsonPrimitive?.contentOrNull
                is JsonPrimitive -> err.contentOrNull
                else -> root["message"]?.jsonPrimitive?.contentOrNull
            }
        }.getOrNull()
    }
}
