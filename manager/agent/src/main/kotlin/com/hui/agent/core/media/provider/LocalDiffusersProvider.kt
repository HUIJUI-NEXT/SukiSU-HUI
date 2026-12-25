package com.hui.agent.core.media.provider

import com.hui.agent.core.media.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File
import java.util.Base64

/**
 * M2 · 本地推理 HTTP 服务（Automatic1111 / SD.Next / diffusers server 兼容）：
 *  - 文生图 POST /sdapi/v1/txt2img
 *  - 图生图/编辑 POST /sdapi/v1/img2img（init_images + denoising_strength）
 *  - 放大 POST /sdapi/v1/extra-single-image（upscaling_resize）
 * 本地服务完全离线；返回的 base64 图片以 "b64:" remoteUrl 交给统一下载器解码落盘。
 */
class LocalDiffusersProvider(
    override val id: String = "local-diffusers",
    private val baseUrl: String = "http://127.0.0.1:7860",
    private val timeoutSec: Long = 300,
) : MediaProvider {

    private val root = baseUrl.trimEnd('/')

    override fun capabilities(): MediaCapabilities = MediaCapabilities(
        kinds = setOf(MediaKind.IMAGE, MediaKind.IMAGE_EDIT, MediaKind.UPSCALE),
        maxImageSide = 4096, maxDurationSeconds = 0, maxBatch = 4,
        supportsMask = true, supportsFirstLastFrame = false, supportsReferenceImages = true,
        supportsNegativePrompt = true, supportsSeed = true, supportsStreamingProgress = false,
        supportsCancel = false, pricePerUnitCents = 0, unit = "image",
    )

    override suspend fun submitImage(request: ImageRequest): MediaJob = withContext(Dispatchers.IO) {
        val jobId = request.extra["clientJobId"] ?: MediaIds.jobId()
        val kind = when {
            request.extra["mode"] == "upscale" -> MediaKind.UPSCALE
            request.referenceImages.isNotEmpty() || request.mask != null -> MediaKind.IMAGE_EDIT
            else -> MediaKind.IMAGE
        }
        try {
            val (code, text) = when (kind) {
                MediaKind.UPSCALE -> {
                    val ref = request.referenceImages.firstOrNull()
                    val f = ref?.localPath?.let { File(it) }?.takeIf { it.isFile }
                        ?: return@withContext mediaFailedJob(jobId, id, "local-diffusers", kind, "放大需要本地参考图")
                    val b64 = Base64.getEncoder().encodeToString(f.readBytes())
                    val scale = (request.extra["scale"]?.toIntOrNull() ?: 2).coerceIn(2, 4)
                    val body = buildJsonObject {
                        put("image", b64); put("upscaling_resize", scale); put("upscaler_1", request.extra["upscaler"] ?: "R-ESRGAN 4x+")
                    }.toString()
                    MediaHttp.postJson("$root/sdapi/v1/extra-single-image", emptyMap(), body, timeoutSec)
                }
                MediaKind.IMAGE_EDIT -> {
                    val ref = request.referenceImages.firstOrNull()
                    val f = ref?.localPath?.let { File(it) }?.takeIf { it.isFile }
                        ?: return@withContext mediaFailedJob(jobId, id, "local-diffusers", kind, "图编辑需要本地参考图")
                    val b64 = Base64.getEncoder().encodeToString(f.readBytes())
                    val (w, h) = parseSize(request.size) ?: (ref.width to ref.height).let { if (it.first > 0) it else (1024 to 1024) }
                    val body = buildJsonObject {
                        put("init_images", buildJsonArray { add(JsonPrimitive(b64)) })
                        put("prompt", request.prompt)
                        put("negative_prompt", request.negativePrompt ?: "")
                        put("denoising_strength", request.extra["strength"]?.toDoubleOrNull() ?: 0.55)
                        put("width", w); put("height", h)
                        put("steps", request.steps ?: 25)
                        put("cfg_scale", request.guidance ?: 6.5)
                        request.seed?.let { put("seed", it) }
                        put("batch_size", request.n.coerceIn(1, 4))
                    }.toString()
                    MediaHttp.postJson("$root/sdapi/v1/img2img", emptyMap(), body, timeoutSec)
                }
                else -> {
                    val (w, h) = parseSize(request.size) ?: (1024 to 1024)
                    val body = buildJsonObject {
                        put("prompt", request.prompt)
                        put("negative_prompt", request.negativePrompt ?: "")
                        put("width", w); put("height", h)
                        put("steps", request.steps ?: 25)
                        put("cfg_scale", request.guidance ?: 6.5)
                        request.seed?.let { put("seed", it) }
                        put("batch_size", request.n.coerceIn(1, 4))
                    }.toString()
                    MediaHttp.postJson("$root/sdapi/v1/txt2img", emptyMap(), body, timeoutSec)
                }
            }
            if (code !in 200..299) return@withContext mediaFailedJob(jobId, id, "local-diffusers", kind, "HTTP $code: ${text.take(200)}")
            val assets = parseLocalImages(text, kind, id)
            if (assets.isEmpty()) return@withContext mediaFailedJob(jobId, id, "local-diffusers", kind, "响应中没有图片数据（检查 $root 是否为 A1111/SD.Next/diffusers server）")
            val now = System.currentTimeMillis()
            MediaJob(id = jobId, providerId = id, model = request.extra["model"] ?: "local-sd", kind = kind, status = MediaJobStatus.DONE,
                progress = 1f, outputs = assets, createdAt = now, startedAt = now, completedAt = now, promptHash = promptHashOf(request.prompt))
        } catch (e: Exception) {
            mediaFailedJob(jobId, id, "local-diffusers", kind, "本地推理服务不可用（$root）：${e.message ?: e.javaClass.simpleName}")
        }
    }

    override suspend fun submitVideo(request: VideoRequest): MediaJob {
        val jobId = request.extra["clientJobId"] ?: MediaIds.jobId()
        return mediaFailedJob(jobId, id, "local-diffusers", MediaKind.VIDEO, "local-diffusers 仅支持图像；视频用 comfyui 视频工作流或 stability / runway")
    }

    override suspend fun poll(jobId: String): MediaJob =
        throw MediaException("local-diffusers: 同步接口，无远程轮询（job $jobId）", "unknown_job")

    override suspend fun cancel(jobId: String): Boolean = false

    override suspend fun download(job: MediaJob, destDir: File): List<MediaAsset> = withContext(Dispatchers.IO) {
        MediaDownload.fetchOutputs(job, destDir, emptyMap())
    }

    companion object {
        internal fun parseLocalImages(text: String, kind: MediaKind, providerId: String): List<MediaAsset> {
            val now = System.currentTimeMillis()
            val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
            val list = ArrayList<String>()
            root["images"]?.jsonArray?.forEach { (it as? JsonPrimitive)?.contentOrNull?.let(list::add) }
            root["image"]?.jsonPrimitive?.contentOrNull?.let(list::add)
            return list.filter { it.isNotBlank() }.mapIndexed { i, b64 ->
                MediaAsset(id = MediaIds.assetId(), kind = MediaAssetKind.IMAGE, mime = "image/png",
                    remoteUrl = "b64:$b64", providerId = providerId, model = "local-diffusers", createdAt = now,
                    meta = mapOf("batchIndex" to i.toString(), "mode" to kind.name))
            }
        }
    }
}
