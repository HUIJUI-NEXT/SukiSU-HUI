package com.hui.agent.core.media.provider

import com.hui.agent.core.media.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * M2 · Stability AI（Stable Image Core / SD3.5 / Stable Video Diffusion）。
 *  - 图像：POST /v2beta/stable-image/generate/{core|sd3|edit}（multipart，Accept: image 二进制），直接返回二进制
 *  - 视频：POST /v2beta/image-to-video（multipart，返回 {id}），GET /v2beta/image-to-video/result/{id} 轮询
 * 二进制结果保存在内存（state[jobId]），download() 落盘；App 重启后内存丢失会明确报错，不假装可下载。
 */
class StabilityProvider(
    override val id: String = "stability",
    private val baseUrl: String = "https://api.stability.ai",
    private val apiKey: () -> String? = { null },
    private val imageEndpoint: String = "core",
    private val timeoutSec: Long = 180,
) : MediaProvider {

    private class Remote(
        val bytes: List<ByteArray> = emptyList(),
        val mime: String = "image/png",
        val remoteId: String? = null,
        val kind: MediaKind = MediaKind.IMAGE,
        val done: Boolean = false,
    )

    private val root = baseUrl.trimEnd('/')
    private val state = ConcurrentHashMap<String, Remote>()

    override fun capabilities(): MediaCapabilities = MediaCapabilities(
        kinds = setOf(MediaKind.IMAGE, MediaKind.IMAGE_EDIT, MediaKind.VIDEO, MediaKind.IMAGE_TO_VIDEO, MediaKind.UPSCALE),
        maxImageSide = 2048, maxDurationSeconds = 10, maxBatch = 4,
        supportsMask = false, supportsFirstLastFrame = false, supportsReferenceImages = true,
        supportsNegativePrompt = true, supportsSeed = true, supportsStreamingProgress = false,
        supportsCancel = false, pricePerUnitCents = 3, unit = "image",
    )

    private fun authHeaders(): MutableMap<String, String> {
        val k = apiKey()
        return if (k.isNullOrBlank()) mutableMapOf() else mutableMapOf("Authorization" to "Bearer $k")
    }

    private fun endpointFor(kind: MediaKind): String = when (kind) {
        MediaKind.IMAGE_EDIT -> "edit"
        MediaKind.UPSCALE -> "upscale/fast"
        else -> imageEndpoint
    }

    override suspend fun submitImage(request: ImageRequest): MediaJob = withContext(Dispatchers.IO) {
        val jobId = request.extra["clientJobId"] ?: MediaIds.jobId()
        val kind = when {
            request.extra["mode"] == "upscale" -> MediaKind.UPSCALE
            request.referenceImages.isNotEmpty() || request.mask != null -> MediaKind.IMAGE_EDIT
            else -> MediaKind.IMAGE
        }
        if (apiKey().isNullOrBlank()) {
            return@withContext mediaFailedJob(jobId, id, "stability", kind, "Stability API Key 未配置（设置 → 媒体 → stability）")
        }
        val (w, h) = parseSize(request.size) ?: (1024 to 1024)
        val fields = LinkedHashMap<String, String>()
        fields["prompt"] = request.prompt.ifBlank { "upscale" }
        request.negativePrompt?.takeIf { it.isNotBlank() }?.let { fields["negative_prompt"] = it }
        fields["aspect_ratio"] = aspectOf(w to h)
        fields["output_format"] = "png"
        request.seed?.let { fields["seed"] = it.toString() }
        request.extra["strength"]?.let { fields["strength"] = it }
        request.extra["scale"]?.let { fields["upscale_image_scale"] = it }

        val files = LinkedHashMap<String, File>()
        if (kind != MediaKind.IMAGE) {
            val ref = request.referenceImages.firstOrNull()
            val f = ref?.localPath?.let { File(it) }?.takeIf { it.isFile }
                ?: return@withContext mediaFailedJob(jobId, id, "stability", kind, "该操作需要本地参考图文件（referenceImages[0].localPath）")
            files["image"] = f
        }
        val url = "$root/v2beta/stable-image/generate/${endpointFor(kind)}"
        return@withContext try {
            val mb = MultipartBody.Builder().setType(MultipartBody.FORM)
            fields.forEach { (k, v) -> mb.addFormDataPart(k, v) }
            files.forEach { (k, f) -> mb.addFormDataPart(k, f.name, f.asRequestBody("application/octet-stream".toMediaType())) }
            val req = okhttp3.Request.Builder().url(url).post(mb.build())
                .header("Accept", "image/*")
                .apply { authHeaders().forEach { (k, v) -> header(k, v) } }
                .build()
            val client = com.hui.agent.core.model.provider.Http.client.newBuilder()
                .callTimeout(timeoutSec, java.util.concurrent.TimeUnit.SECONDS).build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) {
                    val err = r.body?.string()?.take(300) ?: ""
                    mediaFailedJob(jobId, id, "stability", kind, "HTTP ${r.code}: $err")
                } else {
                    val bytes = r.body?.bytes() ?: ByteArray(0)
                    if (bytes.isEmpty()) return@use mediaFailedJob(jobId, id, "stability", kind, "空响应")
                    state[jobId] = Remote(bytes = listOf(bytes), mime = "image/png", kind = kind, done = true)
                    val now = System.currentTimeMillis()
                    MediaJob(
                        id = jobId, providerId = id, model = "stability:${endpointFor(kind)}", kind = kind,
                        status = MediaJobStatus.DONE, progress = 1f,
                        outputs = listOf(MediaAsset(id = MediaIds.assetId(), kind = MediaAssetKind.IMAGE, mime = "image/png",
                            remoteUrl = "stability-mem:$jobId:0", providerId = id, model = "stability", promptHash = promptHashOf(request.prompt), createdAt = now)),
                        createdAt = now, startedAt = now, completedAt = now, promptHash = promptHashOf(request.prompt),
                    )
                }
            }
        } catch (e: Exception) {
            mediaFailedJob(jobId, id, "stability", kind, "请求异常: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    override suspend fun submitVideo(request: VideoRequest): MediaJob = withContext(Dispatchers.IO) {
        val jobId = request.extra["clientJobId"] ?: MediaIds.jobId()
        val first = request.firstFrame
            ?: return@withContext mediaFailedJob(jobId, id, "svd", MediaKind.VIDEO, "Stability 视频需要首帧图 firstFrame（当前仅支持图生视频）")
        val file = first.localPath?.let { File(it) }?.takeIf { it.isFile }
            ?: return@withContext mediaFailedJob(jobId, id, "svd", MediaKind.VIDEO, "首帧图缺少本地文件")
        if (apiKey().isNullOrBlank()) {
            return@withContext mediaFailedJob(jobId, id, "svd", MediaKind.VIDEO, "Stability API Key 未配置")
        }
        try {
            val mb = MultipartBody.Builder().setType(MultipartBody.FORM)
            mb.addFormDataPart("image", file.name, file.asRequestBody("application/octet-stream".toMediaType()))
            mb.addFormDataPart("duration_seconds", request.durationSeconds.coerceIn(1, 10).toString())
            request.seed?.let { mb.addFormDataPart("seed", it.toString()) }
            request.motionStrength?.let { mb.addFormDataPart("motion_bucket_id", (it * 127).toInt().coerceIn(0, 255).toString()) }
            val req = okhttp3.Request.Builder().url("$root/v2beta/image-to-video").post(mb.build())
                .header("Accept", "application/json")
                .apply { authHeaders().forEach { (k, v) -> header(k, v) } }.build()
            val client = com.hui.agent.core.model.provider.Http.client.newBuilder()
                .callTimeout(timeoutSec, java.util.concurrent.TimeUnit.SECONDS).build()
            client.newCall(req).execute().use { r ->
                val text = r.body?.string() ?: ""
                if (!r.isSuccessful) {
                    return@use mediaFailedJob(jobId, id, "svd", MediaKind.IMAGE_TO_VIDEO, "HTTP ${r.code}: ${text.take(300)}")
                }
                val remoteId = runCatching { Json.parseToJsonElement(text).jsonObject["id"]?.jsonPrimitive?.contentOrNull }.getOrNull()
                    ?: return@use mediaFailedJob(jobId, id, "svd", MediaKind.IMAGE_TO_VIDEO, "响应缺少 id: ${text.take(200)}")
                state[jobId] = Remote(remoteId = remoteId, kind = MediaKind.IMAGE_TO_VIDEO)
                val now = System.currentTimeMillis()
                MediaJob(id = jobId, providerId = id, model = "svd", kind = MediaKind.IMAGE_TO_VIDEO, status = MediaJobStatus.POLLING,
                    progress = 0.05f, pollUrl = "$root/v2beta/image-to-video/result/$remoteId", createdAt = now, startedAt = now)
            }
        } catch (e: Exception) {
            mediaFailedJob(jobId, id, "svd", MediaKind.IMAGE_TO_VIDEO, "请求异常: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    override suspend fun poll(jobId: String): MediaJob = withContext(Dispatchers.IO) {
        val st = state[jobId] ?: throw MediaException("stability: unknown job $jobId", "unknown_job")
        if (st.done) {
            return@withContext MediaJob(id = jobId, providerId = id, model = "stability", kind = st.kind, status = MediaJobStatus.DONE,
                progress = 1f, outputs = st.bytes.mapIndexed { i, _ ->
                    MediaAsset(id = MediaIds.assetId(), kind = if (st.kind == MediaKind.IMAGE_TO_VIDEO || st.kind == MediaKind.VIDEO) MediaAssetKind.VIDEO else MediaAssetKind.IMAGE,
                        mime = st.mime, remoteUrl = "stability-mem:$jobId:$i", providerId = id, model = "stability")
                }, createdAt = System.currentTimeMillis())
        }
        val rid = st.remoteId ?: throw MediaException("stability: job $jobId 无 remoteId", "no_remote_id")
        val req = okhttp3.Request.Builder().url("$root/v2beta/image-to-video/result/$rid").get()
            .header("Accept", "video/*").apply { authHeaders().forEach { (k, v) -> header(k, v) } }.build()
        val client = com.hui.agent.core.model.provider.Http.client.newBuilder()
            .callTimeout(timeoutSec, java.util.concurrent.TimeUnit.SECONDS).build()
        client.newCall(req).execute().use { r ->
            val ct = r.header("Content-Type") ?: ""
            val now = System.currentTimeMillis()
            when {
                r.isSuccessful && ct.startsWith("video/") -> {
                    val bytes = r.body?.bytes() ?: ByteArray(0)
                    state[jobId] = Remote(bytes = listOf(bytes), mime = "video/mp4", remoteId = rid, kind = MediaKind.IMAGE_TO_VIDEO, done = true)
                    MediaJob(id = jobId, providerId = id, model = "svd", kind = MediaKind.IMAGE_TO_VIDEO, status = MediaJobStatus.DONE, progress = 1f,
                        outputs = listOf(MediaAsset(id = MediaIds.assetId(), kind = MediaAssetKind.VIDEO, mime = "video/mp4",
                            remoteUrl = "stability-mem:$jobId:0", providerId = id, model = "svd")), createdAt = now, completedAt = now)
                }
                r.code == 202 || ct.startsWith("application/json") && r.code in 200..299 -> {
                    val text = r.body?.string() ?: ""
                    val status = runCatching { Json.parseToJsonElement(text).jsonObject["status"]?.jsonPrimitive?.contentOrNull }.getOrNull() ?: "in-progress"
                    if (status == "in-progress") {
                        MediaJob(id = jobId, providerId = id, model = "svd", kind = MediaKind.IMAGE_TO_VIDEO, status = MediaJobStatus.POLLING, progress = 0.5f, createdAt = now)
                    } else {
                        mediaFailedJob(jobId, id, "svd", MediaKind.IMAGE_TO_VIDEO, "生成失败：$status")
                    }
                }
                else -> mediaFailedJob(jobId, id, "svd", MediaKind.IMAGE_TO_VIDEO, "HTTP ${r.code}: ${r.body?.string()?.take(200) ?: ""}")
            }
        }
    }

    override suspend fun cancel(jobId: String): Boolean = state.remove(jobId) != null

    override suspend fun download(job: MediaJob, destDir: File): List<MediaAsset> = withContext(Dispatchers.IO) {
        val st = state[job.id] ?: throw MediaException("stability 结果字节不在内存（App 重启后无法下载），请重新生成", "result_evicted")
        destDir.mkdirs()
        val out = ArrayList<MediaAsset>()
        job.outputs.forEachIndexed { idx, asset ->
            val bytes = st.bytes.getOrNull(idx) ?: return@forEachIndexed
            val sha = sha256Hex(bytes)
            val f = File(destDir, "raw_${job.id}_$idx.${extForMime(st.mime)}")
            f.writeBytes(bytes)
            out += asset.copy(localPath = f.absolutePath, bytes = bytes.size.toLong(), sha256 = sha)
        }
        out
    }

    private fun aspectOf(size: Pair<Int, Int>): String {
        val (w, h) = size
        return when {
            w == h -> "1:1"
            w > h -> if (w * 9 == h * 16) "16:9" else if (w * 3 == h * 4) "4:3" else "16:9"
            else -> if (h * 9 == w * 16) "9:16" else "3:4"
        }
    }
}
