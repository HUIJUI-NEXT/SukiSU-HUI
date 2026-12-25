package com.hui.agent.core.media.provider

import com.hui.agent.core.media.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * M2 · 通过 `media-providers/<id>/manifest.json` 注册的自定义媒体后端（不重编译 APK）。
 *
 * manifest 字段：
 *   id, name, baseUrl, authKind(bearer|header|query), authHeader, authQuery, apiKeyRef, model,
 *   submitPath, pollPath("/jobs/{{id}}"), cancelPath, outputsPath,
 *   requestTemplate(JsonObject，支持 {{prompt}}/{{negative}}/{{seed}}/{{width}}/{{height}}/{{n}}/{{duration}}/{{image}}/{{model}}/{{strength}} 占位符),
 *   idPath("id"), statusPath("status"), progressPath, doneValues, failValues, outputsField, outputsItemPath("url"),
 *   pricePerUnitCents, unit, capabilities{ kinds[], maxImageSide, maxDurationSeconds, maxBatch, supportsMask, ... }
 */
data class ManifestSpec(
    val id: String,
    val name: String,
    val baseUrl: String,
    val authKind: String,
    val authHeader: String,
    val authQuery: String,
    val apiKeyRef: String?,
    val model: String,
    val submitPath: String,
    val pollPath: String,
    val cancelPath: String?,
    val requestTemplate: JsonObject,
    val idPath: String,
    val statusPath: String,
    val progressPath: String?,
    val doneValues: Set<String>,
    val failValues: Set<String>,
    val outputsField: String?,
    val outputsItemPath: String,
    val capabilities: MediaCapabilities,
)

class ManifestMediaProvider(
    private val spec: ManifestSpec,
    private val keyResolver: (String) -> String? = { null },
    private val timeoutSec: Long = 90,
) : MediaProvider {

    private class Remote(val remoteId: String, val kind: MediaKind)
    private val state = ConcurrentHashMap<String, Remote>()
    override val id: String get() = spec.id
    private val root = spec.baseUrl.trimEnd('/')

    override fun capabilities(): MediaCapabilities = spec.capabilities

    private fun key(): String? = spec.apiKeyRef?.let(keyResolver)?.takeIf { it.isNotBlank() }

    private fun headers(): Map<String, String> {
        val k = key() ?: return emptyMap()
        return when (spec.authKind) {
            "bearer" -> mapOf("Authorization" to "Bearer $k")
            "header" -> mapOf(spec.authHeader.ifBlank { "X-API-Key" } to k)
            else -> emptyMap()
        }
    }

    private fun withQuery(url: String): String {
        if (spec.authKind != "query") return url
        val k = key() ?: return url
        val sep = if (url.contains('?')) "&" else "?"
        return url + sep + spec.authQuery.ifBlank { "key" } + "=" + k
    }

    override suspend fun submitImage(request: ImageRequest): MediaJob = withContext(Dispatchers.IO) {
        val jobId = request.extra["clientJobId"] ?: MediaIds.jobId()
        val kind = when {
            request.extra["mode"] == "upscale" -> MediaKind.UPSCALE
            request.referenceImages.isNotEmpty() || request.mask != null -> MediaKind.IMAGE_EDIT
            else -> MediaKind.IMAGE
        }
        if (!spec.capabilities.supports(kind)) {
            return@withContext mediaFailedJob(jobId, id, spec.model, kind, "manifest ${spec.id} 不支持 ${kind.name}")
        }
        val (w, h) = parseSize(request.size) ?: (1024 to 1024)
        val image = request.referenceImages.firstOrNull()?.localPath?.let { File(it) }?.takeIf { it.isFile }?.let { f ->
            "data:image/png;base64," + Base64.getEncoder().encodeToString(f.readBytes())
        } ?: ""
        val vars = mapOf(
            "prompt" to request.prompt, "negative" to (request.negativePrompt ?: ""),
            "seed" to (request.seed ?: 0L).toString(), "width" to w.toString(), "height" to h.toString(),
            "n" to request.n.coerceIn(1, spec.capabilities.maxBatch.coerceAtLeast(1)).toString(),
            "steps" to (request.steps ?: 25).toString(), "guidance" to (request.guidance ?: 6.5).toString(),
            "strength" to (request.extra["strength"] ?: "0.6"), "image" to image,
            "model" to spec.model, "duration" to "0",
        )
        val body = ComfyUIProvider.renderComfyWorkflow(spec.requestTemplate, vars).toString()
        val (code, text) = MediaHttp.postJson(withQuery("$root${spec.submitPath}"), headers(), body, timeoutSec)
        if (code !in 200..299) return@withContext mediaFailedJob(jobId, id, spec.model, kind, "HTTP $code: ${text.take(300)}")
        val remoteId = parseId(text) ?: return@withContext mediaFailedJob(jobId, id, spec.model, kind, "响应缺少 ${spec.idPath}: ${text.take(200)}")
        state[jobId] = Remote(remoteId, kind)
        val now = System.currentTimeMillis()
        MediaJob(id = jobId, providerId = id, model = spec.model, kind = kind, status = MediaJobStatus.POLLING, progress = 0.05f,
            pollUrl = withQuery("$root${spec.pollPath.replace("{{id}}", remoteId)}"), cancelHandle = remoteId, createdAt = now, startedAt = now)
    }

    override suspend fun submitVideo(request: VideoRequest): MediaJob = withContext(Dispatchers.IO) {
        val jobId = request.extra["clientJobId"] ?: MediaIds.jobId()
        val kind = if (request.firstFrame != null || request.lastFrame != null) MediaKind.IMAGE_TO_VIDEO else MediaKind.VIDEO
        if (!spec.capabilities.supports(kind)) {
            return@withContext mediaFailedJob(jobId, id, spec.model, kind, "manifest ${spec.id} 不支持 ${kind.name}")
        }
        val (w, h) = parseSize(request.resolution) ?: (1280 to 720)
        val first = request.firstFrame ?: request.referenceImages.firstOrNull()
        val image = first?.localPath?.let { File(it) }?.takeIf { it.isFile }?.let { f ->
            "data:image/png;base64," + Base64.getEncoder().encodeToString(f.readBytes())
        } ?: ""
        val vars = mapOf(
            "prompt" to request.prompt, "negative" to (request.negativePrompt ?: ""),
            "seed" to (request.seed ?: 0L).toString(), "width" to w.toString(), "height" to h.toString(),
            "n" to "1", "steps" to "0", "guidance" to "0", "strength" to (request.motionStrength ?: 0.6).toString(),
            "image" to image, "model" to spec.model, "duration" to request.durationSeconds.toString(),
        )
        val body = ComfyUIProvider.renderComfyWorkflow(spec.requestTemplate, vars).toString()
        val (code, text) = MediaHttp.postJson(withQuery("$root${spec.submitPath}"), headers(), body, timeoutSec)
        if (code !in 200..299) return@withContext mediaFailedJob(jobId, id, spec.model, kind, "HTTP $code: ${text.take(300)}")
        val remoteId = parseId(text) ?: return@withContext mediaFailedJob(jobId, id, spec.model, kind, "响应缺少 ${spec.idPath}: ${text.take(200)}")
        state[jobId] = Remote(remoteId, kind)
        val now = System.currentTimeMillis()
        MediaJob(id = jobId, providerId = id, model = spec.model, kind = kind, status = MediaJobStatus.POLLING, progress = 0.05f,
            pollUrl = withQuery("$root${spec.pollPath.replace("{{id}}", remoteId)}"), cancelHandle = remoteId, createdAt = now, startedAt = now)
    }

    override suspend fun poll(jobId: String): MediaJob = withContext(Dispatchers.IO) {
        val st = state[jobId] ?: throw MediaException("${spec.id}: unknown job $jobId", "unknown_job")
        val (code, text) = MediaHttp.getJson(withQuery("$root${spec.pollPath.replace("{{id}}", st.remoteId)}"), headers(), timeoutSec)
        if (code !in 200..299) return@withContext mediaFailedJob(jobId, id, spec.model, st.kind, "poll HTTP $code: ${text.take(200)}")
        parsePoll(jobId, st.kind, text, System.currentTimeMillis())
    }

    override suspend fun cancel(jobId: String): Boolean {
        val st = state.remove(jobId) ?: return false
        val path = spec.cancelPath ?: return true
        runCatching { MediaHttp.postJson(withQuery("$root${path.replace("{{id}}", st.remoteId)}"), headers(), "{}", timeoutSec) }
        return true
    }

    override suspend fun download(job: MediaJob, destDir: File): List<MediaAsset> = withContext(Dispatchers.IO) {
        MediaDownload.fetchOutputs(job, destDir, headers())
    }

    private fun parseId(text: String): String? = runCatching {
        jsonPathString(Json.parseToJsonElement(text), spec.idPath)
    }.getOrNull()

    /** 纯函数：解析 poll 响应（状态 / 进度 / 输出），可单测。 */
    internal fun parsePoll(jobId: String, kind: MediaKind, text: String, now: Long): MediaJob {
        val rootEl = runCatching { Json.parseToJsonElement(text) }.getOrNull()
            ?: return mediaFailedJob(jobId, id, spec.model, kind, "poll 响应不是 JSON")
        val status = jsonPathString(rootEl, spec.statusPath)?.uppercase()
        val progress = spec.progressPath?.let { jsonPathString(rootEl, it)?.toDoubleOrNull() }?.toFloat()
        if (status != null && status in spec.failValues.map { it.uppercase() }) {
            return mediaFailedJob(jobId, id, spec.model, kind, "任务失败（$status）")
        }
        if (status == null || status !in spec.doneValues.map { it.uppercase() }) {
            return MediaJob(id = jobId, providerId = id, model = spec.model, kind = kind, status = MediaJobStatus.POLLING,
                progress = (progress ?: 0.4f).coerceIn(0f, 0.99f), createdAt = now)
        }
        val urls = ArrayList<String>()
        val field = spec.outputsField
        if (field != null) {
            val out = jsonPath(rootEl, field)
            if (out is JsonArray) {
                for (el in out) {
                    when (el) {
                        is JsonPrimitive -> urls += el.content
                        is JsonObject -> jsonPathString(el, spec.outputsItemPath)?.let { urls += it }
                        else -> Unit
                    }
                }
            } else if (out is JsonPrimitive) {
                urls += out.content
            }
        }
        val assets = urls.map { url ->
            val ext = url.substringBefore('?').substringAfterLast('.', "png")
            val mime = mimeForExt(ext)
            MediaAsset(id = MediaIds.assetId(), kind = if (mime.startsWith("video/")) MediaAssetKind.VIDEO else MediaAssetKind.IMAGE,
                mime = mime, remoteUrl = url, providerId = id, model = spec.model, createdAt = now)
        }
        return if (assets.isEmpty()) mediaFailedJob(jobId, id, spec.model, kind, "状态为 $status 但 outputs 为空")
        else MediaJob(id = jobId, providerId = id, model = spec.model, kind = kind, status = MediaJobStatus.DONE, progress = 1f,
            outputs = assets, createdAt = now, completedAt = now)
    }

    companion object {
        private fun kinds(o: JsonObject): Set<MediaKind> =
            (o["kinds"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.let { n -> MediaKind.values().firstOrNull { k -> k.name.equals(n, true) } } }?.toSet()
                ?: setOf(MediaKind.IMAGE)

        fun parse(manifest: JsonObject): ManifestSpec {
            val cap = manifest["capabilities"] as? JsonObject ?: JsonObject(emptyMap())
            fun b(o: JsonObject, k: String, d: Boolean) = (o[k] as? JsonPrimitive)?.booleanOrNull ?: d
            fun s(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
            fun i(o: JsonObject, k: String, d: Int) = (o[k] as? JsonPrimitive)?.intOrNull ?: d
            fun l(o: JsonObject, k: String, d: Long) = (o[k] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: d
            val caps = MediaCapabilities(
                kinds = kinds(cap),
                maxImageSide = i(cap, "maxImageSide", 2048),
                maxDurationSeconds = i(cap, "maxDurationSeconds", 0),
                maxBatch = i(cap, "maxBatch", 1),
                supportsMask = b(cap, "supportsMask", false),
                supportsFirstLastFrame = b(cap, "supportsFirstLastFrame", false),
                supportsReferenceImages = b(cap, "supportsReferenceImages", true),
                supportsNegativePrompt = b(cap, "supportsNegativePrompt", true),
                supportsSeed = b(cap, "supportsSeed", true),
                supportsStreamingProgress = b(cap, "supportsStreamingProgress", false),
                supportsCancel = b(cap, "supportsCancel", false),
                pricePerUnitCents = l(manifest, "pricePerUnitCents", 0),
                unit = s(manifest, "unit") ?: "image",
            )
            return ManifestSpec(
                id = s(manifest, "id") ?: error("manifest missing id"),
                name = s(manifest, "name") ?: s(manifest, "id") ?: "manifest",
                baseUrl = s(manifest, "baseUrl") ?: error("manifest missing baseUrl"),
                authKind = s(manifest, "authKind") ?: "bearer",
                authHeader = s(manifest, "authHeader") ?: "X-API-Key",
                authQuery = s(manifest, "authQuery") ?: "key",
                apiKeyRef = s(manifest, "apiKeyRef"),
                model = s(manifest, "model") ?: "default",
                submitPath = s(manifest, "submitPath") ?: "",
                pollPath = s(manifest, "pollPath") ?: "/jobs/{{id}}",
                cancelPath = s(manifest, "cancelPath"),
                requestTemplate = manifest["requestTemplate"] as? JsonObject ?: buildJsonObject { put("prompt", "{{prompt}}") },
                idPath = s(manifest, "idPath") ?: "id",
                statusPath = s(manifest, "statusPath") ?: "status",
                progressPath = s(manifest, "progressPath"),
                doneValues = ((manifest["doneValues"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: listOf("SUCCEEDED", "DONE", "SUCCESS")).toSet(),
                failValues = ((manifest["failValues"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: listOf("FAILED", "ERROR")).toSet(),
                outputsField = s(manifest, "outputsField") ?: "outputs",
                outputsItemPath = s(manifest, "outputsItemPath") ?: "url",
                capabilities = caps,
            )
        }
    }
}
