package com.hui.agent.core.media

import com.hui.agent.core.model.provider.Http
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.Base64

/**
 * MediaForge · 轻量 HTTP 工具（OkHttp，复用 Http.client 的连接池；每次请求带 callTimeout，避免死等）。
 * 所有函数都是阻塞调用，只能在 Dispatchers.IO 的协程里使用。
 */
internal object MediaHttp {

    private fun client(timeoutSec: Long) =
        Http.client.newBuilder().callTimeout(timeoutSec, java.util.concurrent.TimeUnit.SECONDS).build()

    fun postJson(url: String, headers: Map<String, String>, body: String, timeoutSec: Long = 90): Pair<Int, String> {
        val b = Request.Builder().url(url).post(body.toRequestBody(Http.JSON))
        headers.forEach { (k, v) -> b.header(k, v) }
        b.header("Accept", "application/json")
        return client(timeoutSec).newCall(b.build()).execute().use { r -> r.code to (r.body?.string() ?: "") }
    }

    fun getJson(url: String, headers: Map<String, String>, timeoutSec: Long = 90): Pair<Int, String> {
        val b = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> b.header(k, v) }
        b.header("Accept", "application/json")
        return client(timeoutSec).newCall(b.build()).execute().use { r -> r.code to (r.body?.string() ?: "") }
    }

    fun postMultipart(
        url: String,
        headers: Map<String, String>,
        fields: Map<String, String>,
        files: Map<String, File>,
        timeoutSec: Long = 180,
    ): Pair<Int, String> {
        val mb = MultipartBody.Builder().setType(MultipartBody.FORM)
        fields.forEach { (k, v) -> mb.addFormDataPart(k, v) }
        files.forEach { (k, f) -> mb.addFormDataPart(k, f.name, f.asRequestBody("application/octet-stream".toMediaType())) }
        val b = Request.Builder().url(url).post(mb.build())
        headers.forEach { (k, v) -> b.header(k, v) }
        b.header("Accept", "application/json")
        return client(timeoutSec).newCall(b.build()).execute().use { r -> r.code to (r.body?.string() ?: "") }
    }

    /** POST 并返回原始字节（用于返回图片二进制的接口，例如 Stability 的生成端点）。 */
    fun postForBytes(url: String, headers: Map<String, String>, body: okhttp3.RequestBody, timeoutSec: Long = 180): Pair<Int, ByteArray> {
        val b = Request.Builder().url(url).post(body)
        headers.forEach { (k, v) -> b.header(k, v) }
        return client(timeoutSec).newCall(b.build()).execute().use { r -> r.code to (r.body?.bytes() ?: ByteArray(0)) }
    }

    fun getForBytesOrJson(url: String, headers: Map<String, String>, timeoutSec: Long = 180): Pair<Int, ByteArray> {
        val b = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> b.header(k, v) }
        return client(timeoutSec).newCall(b.build()).execute().use { r -> r.code to (r.body?.bytes() ?: ByteArray(0)) }
    }

    /** 下载到 dest；null 表示成功，否则为错误文本。失败时删除半成品。 */
    fun downloadTo(url: String, headers: Map<String, String>, dest: File, timeoutSec: Long = 600): String? {
        return try {
            val b = Request.Builder().url(url).get()
            headers.forEach { (k, v) -> b.header(k, v) }
            client(timeoutSec).newCall(b.build()).execute().use { r ->
                if (!r.isSuccessful) return "HTTP ${r.code}"
                val body = r.body ?: return "empty body"
                dest.parentFile?.mkdirs()
                dest.outputStream().use { out -> body.byteStream().use { it.copyTo(out) } }
                if (dest.length() == 0L) { dest.delete(); return "empty download" }
                null
            }
        } catch (e: Exception) {
            runCatching { dest.delete() }
            e.message ?: "download error"
        }
    }

    fun base64Of(file: File): String = Base64.getEncoder().encodeToString(file.readBytes())
}

/**
 * 统一下载实现：把 MediaJob.outputs 里的 remoteUrl（或 b64: 内联数据）落盘到 destDir，
 * 计算 sha256，校验（若 asset.sha256 已给出），失败删半成品并抛 MediaException。
 */
internal object MediaDownload {
    fun fetchOutputs(job: MediaJob, destDir: File, headers: Map<String, String>): List<MediaAsset> {
        destDir.mkdirs()
        val out = ArrayList<MediaAsset>()
        job.outputs.forEachIndexed { idx, asset ->
            val url = asset.remoteUrl
            val local = asset.localPath
            if (url.isNullOrBlank()) {
                if (!local.isNullOrBlank() && File(local).isFile) { out += asset; return@forEachIndexed }
                throw MediaException("output #$idx has neither remoteUrl nor localPath", "no_output")
            }
            val tmp = File(destDir, "part_${job.id}_$idx")
            if (url.startsWith("b64:")) {
                try {
                    val bytes = Base64.getDecoder().decode(url.removePrefix("b64:"))
                    tmp.writeBytes(bytes)
                } catch (e: Exception) {
                    runCatching { tmp.delete() }
                    throw MediaException("invalid inline base64 output #$idx: ${e.message}", "decode_failed")
                }
            } else {
                val err = MediaHttp.downloadTo(url, headers, tmp)
                if (err != null) { runCatching { tmp.delete() }; throw MediaException("download #$idx failed: $err", "download_failed") }
            }
            val bytes = tmp.readBytes()
            val sha = sha256Hex(bytes)
            if (asset.sha256.isNotBlank() && !asset.sha256.equals(sha, ignoreCase = true)) {
                runCatching { tmp.delete() }
                throw MediaException("sha256 mismatch for output #$idx", "sha_mismatch")
            }
            val final = File(destDir, "raw_${job.id}_$idx.${extForMime(asset.mime)}")
            if (final.exists()) final.delete()
            if (!tmp.renameTo(final)) { tmp.copyTo(final, overwrite = true); tmp.delete() }
            out += asset.copy(localPath = final.absolutePath, bytes = bytes.size.toLong(), sha256 = sha)
        }
        return out
    }
}

/** 失败任务的统一构造，方便 provider 对不支持的 kind 给出明确错误。 */
internal fun mediaFailedJob(
    id: String,
    providerId: String,
    model: String,
    kind: MediaKind,
    error: String,
    createdAt: Long = System.currentTimeMillis(),
): MediaJob = MediaJob(
    id = id, providerId = providerId, model = model, kind = kind, status = MediaJobStatus.FAILED,
    progress = 0f, error = error, createdAt = createdAt, completedAt = createdAt,
)
