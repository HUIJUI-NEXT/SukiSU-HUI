package com.hui.agent.core.media.provider

import com.hui.agent.core.media.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * M2 · ComfyUI：用户上传自定义 workflow JSON 模板（API 格式），provider 把
 * {{prompt}} / {{negative}} / {{seed}} / {{width}} / {{height}} / {{image}} / {{steps}} / {{cfg}} / {{denoise}} / {{batch}}
 * 占位符替换后 POST /prompt，轮询 /history/{prompt_id}，从 /view 下载输出。
 * 这是 MediaForge “自定义工作流”的核心：换一个 workflow JSON 即换一种生成管线，无需改代码。
 */
class ComfyUIProvider(
    override val id: String = "comfyui",
    private val baseUrl: String = "http://127.0.0.1:8188",
    private val workflowJson: String,
    private val workflowKind: MediaKind = MediaKind.IMAGE,
    private val apiKey: () -> String? = { null },
    private val clientId: String = "hui-" + UUID.randomUUID().toString().take(8),
    private val timeoutSec: Long = 60,
) : MediaProvider {

    private class Remote(val promptId: String, val kind: MediaKind)

    private val root = baseUrl.trimEnd('/')
    private val state = ConcurrentHashMap<String, Remote>()

    override fun capabilities(): MediaCapabilities {
        val kinds = if (workflowKind == MediaKind.IMAGE) setOf(MediaKind.IMAGE, MediaKind.IMAGE_EDIT) else setOf(workflowKind)
        return MediaCapabilities(
            kinds = kinds, maxImageSide = 4096, maxDurationSeconds = if (workspaceIsVideo()) 30 else 0, maxBatch = 4,
            supportsMask = true, supportsFirstLastFrame = workflowKind == MediaKind.IMAGE_TO_VIDEO,
            supportsReferenceImages = true, supportsNegativePrompt = true, supportsSeed = true,
            supportsStreamingProgress = false, supportsCancel = true, pricePerUnitCents = 0, unit = if (workflowIsVideo()) "second" else "image",
        )
    }

    private fun workspaceIsVideo(): Boolean = workflowKind == MediaKind.VIDEO || workflowKind == MediaKind.IMAGE_TO_VIDEO
    private fun workflowIsVideo(): Boolean = workspaceIsVideo()

    private fun authHeaders(): Map<String, String> {
        val k = apiKey()
        return if (k.isNullOrBlank()) emptyMap() else mapOf("Authorization" to "Bearer $k")
    }

    override suspend fun submitImage(request: ImageRequest): MediaJob = withContext(Dispatchers.IO) {
        val jobId = request.extra["clientJobId"] ?: MediaIds.jobId()
        if (workflowKind != MediaKind.IMAGE) {
            return@withContext mediaFailedJob(jobId, id, "comfyui", MediaKind.IMAGE, "该 ComfyUI 工作流是 ${workflowKind.name} 类型，不能用于图像生成")
        }
        try {
            val (w, h) = parseSize(request.size) ?: (1024 to 1024)
            val vars = HashMap<String, String>()
            vars["prompt"] = request.prompt
            vars["negative"] = request.negativePrompt ?: ""
            vars["seed"] = (request.seed ?: kotlin.random.Random.nextLong(0, 1L shl 31)).toString()
            vars["width"] = w.toString(); vars["height"] = h.toString()
            vars["steps"] = (request.steps ?: 25).toString()
            vars["cfg"] = (request.guidance ?: 6.5).toString()
            vars["denoise"] = request.extra["strength"] ?: request.extra["denoise"] ?: "0.75"
            vars["batch"] = request.n.coerceIn(1, 4).toString()
            vars["scale"] = request.extra["scale"] ?: "2"

            val ref = request.referenceImages.firstOrNull()
            if (ref != null) {
                val f = ref.localPath?.let { File(it) }?.takeIf { it.isFile }
                    ?: return@withContext mediaFailedJob(jobId, id, "comfyui", MediaKind.IMAGE_EDIT, "参考图缺少本地文件")
                val uploaded = uploadImage(f)
                    ?: return@withContext mediaFailedJob(jobId, id, "comfyui", MediaKind.IMAGE_EDIT, "/upload/image 失败")
                vars["image"] = uploaded
            }
            val workflow = renderComfyWorkflow(Json.parseToJsonElement(workflowJson), vars)
            val body = buildJsonObject { put("prompt", workflow); put("client_id", clientId) }.toString()
            val (code, text) = MediaHttp.postJson("$root/prompt", authHeaders(), body, timeoutSec)
            if (code !in 200..299) {
                return@withContext mediaFailedJob(jobId, id, "comfyui", MediaKind.IMAGE, "POST /prompt HTTP $code: ${text.take(300)}")
            }
            val promptId = parsePromptId(text)
                ?: return@withContext mediaFailedJob(jobId, id, "comfyui", MediaKind.IMAGE, "/prompt 响应缺少 prompt_id: ${text.take(200)}")
            state[jobId] = Remote(promptId, MediaKind.IMAGE)
            val now = System.currentTimeMillis()
            MediaJob(id = jobId, providerId = id, model = "comfyui", kind = MediaKind.IMAGE, status = MediaJobStatus.POLLING,
                progress = 0.05f, pollUrl = "$root/history/$promptId", cancelHandle = promptId, createdAt = now, startedAt = now)
        } catch (e: Exception) {
            mediaFailedJob(jobId, id, "comfyui", MediaKind.IMAGE, "ComfyUI 请求异常: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    override suspend fun submitVideo(request: VideoRequest): MediaJob = withContext(Dispatchers.IO) {
        val jobId = request.extra["clientJobId"] ?: MediaIds.jobId()
        val kind = if (workflowKind == MediaKind.IMAGE_TO_VIDEO || workflowKind == MediaKind.VIDEO) workflowKind
        else return@withContext mediaFailedJob(jobId, id, "comfyui", MediaKind.VIDEO, "该 ComfyUI 工作流是 ${workflowKind.name} 类型，不能用于视频")
        try {
            val (w, h) = parseSize(request.resolution) ?: (1280 to 720)
            val vars = HashMap<String, String>()
            vars["prompt"] = request.prompt
            vars["negative"] = request.negativePrompt ?: ""
            vars["seed"] = (request.seed ?: kotlin.random.Random.nextLong(0, 1L shl 31)).toString()
            vars["width"] = w.toString(); vars["height"] = h.toString()
            vars["duration"] = request.durationSeconds.toString()
            vars["fps"] = request.fps.toString()
            vars["frames"] = (request.durationSeconds * request.fps).coerceAtLeast(1).toString()
            vars["motion"] = (request.motionStrength ?: 0.6).toString()
            val frame = request.firstFrame ?: request.lastFrame
            if (frame != null) {
                val f = frame.localPath?.let { File(it) }?.takeIf { it.isFile }
                    ?: return@withContext mediaFailedJob(jobId, id, "comfyui", kind, "首帧图缺少本地文件")
                vars["image"] = uploadImage(f) ?: return@withContext mediaFailedJob(jobId, id, "comfyui", kind, "/upload/image 失败")
            }
            val workflow = renderComfyWorkflow(Json.parseToJsonElement(workflowJson), vars)
            val body = buildJsonObject { put("prompt", workflow); put("client_id", clientId) }.toString()
            val (code, text) = MediaHttp.postJson("$root/prompt", authHeaders(), body, timeoutSec)
            if (code !in 200..299) return@withContext mediaFailedJob(jobId, id, "comfyui", kind, "POST /prompt HTTP $code: ${text.take(300)}")
            val promptId = parsePromptId(text) ?: return@withContext mediaFailedJob(jobId, id, "comfyui", kind, "/prompt 响应缺少 prompt_id")
            state[jobId] = Remote(promptId, kind)
            val now = System.currentTimeMillis()
            MediaJob(id = jobId, providerId = id, model = "comfyui", kind = kind, status = MediaJobStatus.POLLING, progress = 0.05f,
                pollUrl = "$root/history/$promptId", cancelHandle = promptId, createdAt = now, startedAt = now)
        } catch (e: Exception) {
            mediaFailedJob(jobId, id, "comfyui", kind, "ComfyUI 请求异常: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun uploadImage(file: File): String? {
        val (code, text) = MediaHttp.postMultipart("$root/upload/image", authHeaders(), mapOf("overwrite" to "true"), mapOf("image" to file), timeoutSec)
        if (code !in 200..299) return null
        return parseUploadedName(text)
    }

    override suspend fun poll(jobId: String): MediaJob = withContext(Dispatchers.IO) {
        val st = state[jobId] ?: throw MediaException("comfyui: unknown job $jobId", "unknown_job")
        val (code, text) = MediaHttp.getJson("$root/history/${st.promptId}", authHeaders(), timeoutSec)
        if (code !in 200..299) return@withContext mediaFailedJob(jobId, id, "comfyui", st.kind, "GET /history HTTP $code")
        parseComfyHistory(jobId, id, st.kind, st.promptId, text, root)
    }

    override suspend fun cancel(jobId: String): Boolean {
        val st = state.remove(jobId) ?: return false
        runCatching { MediaHttp.postJson("$root/interrupt", authHeaders(), "{}", timeoutSec) }
        return true
    }

    override suspend fun download(job: MediaJob, destDir: File): List<MediaAsset> = withContext(Dispatchers.IO) {
        MediaDownload.fetchOutputs(job, destDir, authHeaders())
    }

    companion object {
        /** 递归替换占位符；整个字符串恰好是 `{{num}}` 且值为数字时输出 JSON 数字。 */
        internal fun renderComfyWorkflow(node: JsonElement, vars: Map<String, String>): JsonElement = when (node) {
            is JsonObject -> JsonObject(node.mapValues { renderComfyWorkflow(it.value, vars) })
            is JsonArray -> JsonArray(node.map { renderComfyWorkflow(it, vars) })
            is JsonPrimitive -> if (node.isString) {
                val s = node.content
                val exact = Regex("""^\{\{([A-Za-z0-9_]+)\}\}$""").matchEntire(s)
                if (exact != null) {
                    val v = vars[exact.groupValues[1]] ?: s
                    when {
                        v.toLongOrNull() != null -> JsonPrimitive(v.toLong())
                        v.toDoubleOrNull() != null && v.contains('.') -> JsonPrimitive(v.toDouble())
                        else -> JsonPrimitive(v)
                    }
                } else {
                    var out = s
                    for ((k, v) in vars) out = out.replace("{{$k}}", v)
                    JsonPrimitive(out)
                }
            } else node
            else -> node
        }

        internal fun parsePromptId(text: String): String? = runCatching {
            Json.parseToJsonElement(text).jsonObject["prompt_id"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()

        internal fun parseUploadedName(text: String): String? = runCatching {
            val o = Json.parseToJsonElement(text).jsonObject
            val name = o["name"]?.jsonPrimitive?.contentOrNull ?: return null
            val sub = o["subfolder"]?.jsonPrimitive?.contentOrNull ?: ""
            if (sub.isNotBlank()) "$sub/$name" else name
        }.getOrNull()

        /**
         * 解析 /history/{prompt_id} 响应：
         *  - 空对象 / 不含 promptId → RUNNING
         *  - 含 outputs 且找到 images/gifs/videos → DONE + remoteUrl（/view?filename=...）
         *  - status.status_str == "error" → FAILED
         */
        internal fun parseComfyHistory(jobId: String, providerId: String, kind: MediaKind, promptId: String, body: String, root: String): MediaJob {
            val now = System.currentTimeMillis()
            val obj = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
                ?: return mediaFailedJob(jobId, providerId, "comfyui", kind, "history 响应不是 JSON")
            val entry = obj[promptId]?.jsonObject
                ?: return MediaJob(id = jobId, providerId = providerId, model = "comfyui", kind = kind, status = MediaJobStatus.POLLING, progress = 0.4f, createdAt = now)
            val statusStr = entry["status"]?.jsonObject?.get("status_str")?.jsonPrimitive?.contentOrNull
            if (statusStr == "error") return mediaFailedJob(jobId, providerId, "comfyui", kind, "ComfyUI 执行出错（status_str=error）")
            val outputs = entry["outputs"]?.jsonObject
            val assets = ArrayList<MediaAsset>()
            if (outputs != null) {
                for ((_, nodeEl) in outputs) {
                    val nodeObj = nodeEl.jsonObject
                    for (key in listOf("images", "videos", "gifs")) {
                        val arr = nodeObj[key]?.jsonArray ?: continue
                        for (el in arr) {
                            val o = el.jsonObject
                            val filename = o["filename"]?.jsonPrimitive?.contentOrNull ?: continue
                            val sub = o["subfolder"]?.jsonPrimitive?.contentOrNull ?: ""
                            val type = o["type"]?.jsonPrimitive?.contentOrNull ?: "output"
                            val url = "$root/view?filename=$filename&subfolder=$sub&type=$type"
                            val mime = mimeForExt(filename.substringAfterLast('.', ""))
                            assets += MediaAsset(id = MediaIds.assetId(),
                                kind = if (mime.startsWith("video/")) MediaAssetKind.VIDEO else MediaAssetKind.IMAGE,
                                mime = mime, remoteUrl = url, providerId = providerId, model = "comfyui", createdAt = now,
                                meta = mapOf("filename" to filename))
                        }
                    }
                }
            }
            if (assets.isEmpty()) return MediaJob(id = jobId, providerId = providerId, model = "comfyui", kind = kind, status = MediaJobStatus.POLLING, progress = 0.5f, createdAt = now)
            return MediaJob(id = jobId, providerId = providerId, model = "comfyui", kind = kind, status = MediaJobStatus.DONE, progress = 1f,
                outputs = assets, createdAt = now, completedAt = now)
        }
    }
}
