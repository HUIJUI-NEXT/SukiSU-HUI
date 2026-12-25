package com.hui.agent.core.env

import com.hui.agent.core.model.provider.Http
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

sealed class DownloadOutcome {
    data class Success(val bytes: Long, val resumed: Boolean) : DownloadOutcome()
    data class Failure(val message: String, val retryable: Boolean = true) : DownloadOutcome()
}

/** 可注入的下载器（测试里用 Fake 替换）。download 为阻塞调用，必须在 IO 线程使用。 */
interface EnvDownloader {
    fun download(url: String, dest: File, onProgress: (Long, Long) -> Unit): DownloadOutcome
    fun fetchText(url: String): String?
}

/** 断点续传决策（纯函数，可单测）：根据已有字节数与响应码决定 APPEND / OVERWRITE / COMPLETE / FAIL。 */
object ResumePlanner {
    enum class Action { APPEND, OVERWRITE, COMPLETE, FAIL }

    fun plan(existingBytes: Long, responseCode: Int): Action = when {
        existingBytes > 0 && responseCode == 206 -> Action.APPEND
        responseCode == 200 -> Action.OVERWRITE
        responseCode == 416 -> Action.COMPLETE   // Range 超出文件大小 → 本地文件已完整（交给 sha256 校验判定）
        else -> Action.FAIL
    }

    fun percent(done: Long, total: Long): Int = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else 0
}

/** OkHttp 实现：支持 Range 续传（dest 即 .part 文件，续传时按 APPEND 追加）；失败/取消保留已下部分供下次续传。 */
class HttpEnvDownloader(private val timeoutSeconds: Long = 600) : EnvDownloader {

    private fun client() = Http.client.newBuilder()
        .callTimeout(timeoutSeconds, TimeUnit.SECONDS)
        .connectTimeout(30, TimeUnit.SECONDS)
        .build()

    override fun download(url: String, dest: File, onProgress: (Long, Long) -> Unit): DownloadOutcome {
        return try {
            dest.parentFile?.mkdirs()
            val existing = if (dest.isFile) dest.length() else 0L
            val builder = Request.Builder().url(url).header("Accept-Encoding", "identity")
            if (existing > 0) builder.header("Range", "bytes=$existing-")
            client().newCall(builder.build()).execute().use { resp ->
                val action = ResumePlanner.plan(existing, resp.code)
                if (action == ResumePlanner.Action.FAIL) {
                    val body = runCatching { resp.body?.string()?.take(200) ?: "" }.getOrDefault("")
                    return DownloadOutcome.Failure("HTTP ${resp.code} ${body.trim()}".trim(), retryable = resp.code in 408..599)
                }
                if (action == ResumePlanner.Action.COMPLETE) {
                    onProgress(existing, existing)
                    return DownloadOutcome.Success(existing, resumed = true)
                }
                val body = resp.body ?: return DownloadOutcome.Failure("空响应")
                val resumed = action == ResumePlanner.Action.APPEND
                val base = if (resumed) existing else 0L
                val len = body.contentLength()
                val total = if (resumed && len > 0) existing + len else len
                var done = base
                val fileOut = FileOutputStream(dest, resumed)
                try {
                    body.byteStream().use { ins ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = ins.read(buf)
                            if (n <= 0) break
                            fileOut.write(buf, 0, n)
                            done += n
                            onProgress(done, if (total > 0) total else done)
                        }
                    }
                } finally {
                    fileOut.close()
                }
                onProgress(done, if (total > 0) total else done)
                DownloadOutcome.Success(done, resumed)
            }
        } catch (e: Exception) {
            DownloadOutcome.Failure(e.message ?: e.javaClass.simpleName)
        }
    }

    override fun fetchText(url: String): String? = try {
        val req = Request.Builder().url(url).header("Accept-Encoding", "identity").build()
        client().newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
    } catch (e: Exception) { null }
}
