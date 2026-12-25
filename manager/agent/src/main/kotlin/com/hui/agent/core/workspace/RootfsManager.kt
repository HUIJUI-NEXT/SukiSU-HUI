package com.hui.agent.core.workspace

import com.hui.agent.core.model.provider.Http
import com.hui.agent.core.permission.ShellExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

enum class RootfsStatus { NOT_INSTALLED, DOWNLOADING, VERIFYING, EXTRACTING, READY, FAILED }

data class RootfsProgress(
    val status: RootfsStatus = RootfsStatus.NOT_INSTALLED,
    val bytes: Long = 0,
    val total: Long = 0,
    val message: String? = null,
) {
    val fraction: Float get() = if (total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/**
 * Downloads the Linux rootfs on demand (never bundled in the APK), verifies SHA256,
 * extracts with tar, and rolls back completely on any failure. Progress is observable.
 */
class RootfsManager(
    private val baseDir: File,
    private val shell: ShellExecutor,
    private val download: (url: String, dest: File, onProgress: (Long, Long) -> Unit) -> Unit = ::httpDownload,
) {
    private val _progress = MutableStateFlow(checkInstalled())
    val progress: StateFlow<RootfsProgress> = _progress.asStateFlow()

    private val rootfsDir: File get() = File(baseDir, "rootfs")
    private val stagingDir: File get() = File(baseDir, "staging")
    val prootBinary: File get() = File(baseDir, "proot")
    private val marker: File get() = File(rootfsDir, ".hui-rootfs-ready")

    fun isReady(): Boolean = marker.exists() && rootfsDir.isDirectory
    fun rootfsPath(): String = rootfsDir.absolutePath

    private fun checkInstalled(): RootfsProgress =
        if (isReady()) RootfsProgress(RootfsStatus.READY, message = "rootfs 已就绪") else RootfsProgress(RootfsStatus.NOT_INSTALLED)

    fun refresh(): RootfsProgress { _progress.value = checkInstalled(); return _progress.value }

    suspend fun install(url: String, sha256: String, archiveName: String = "rootfs.tar.gz"): Boolean = withContext(Dispatchers.IO) {
        if (!shell.available) {
            _progress.value = RootfsProgress(RootfsStatus.FAILED, message = "无法解压：${shell.unavailableReason ?: "执行环境不可用"}")
            return@withContext false
        }
        if (url.isBlank() || sha256.isBlank()) {
            _progress.value = RootfsProgress(RootfsStatus.FAILED, message = "缺少 rootfs 地址或 SHA256")
            return@withContext false
        }
        val stage = stagingDir
        if (stage.exists()) stage.deleteRecursively()
        stage.mkdirs()
        val archive = File(stage, archiveName)
        try {
            _progress.value = RootfsProgress(RootfsStatus.DOWNLOADING, message = "正在下载 rootfs…")
            download(url, archive) { done, total -> _progress.value = RootfsProgress(RootfsStatus.DOWNLOADING, done, total) }

            _progress.value = RootfsProgress(RootfsStatus.VERIFYING, archive.length(), archive.length(), "校验 SHA256…")
            val actual = sha256Of(archive)
            if (!actual.equals(sha256, ignoreCase = true)) {
                stage.deleteRecursively()
                _progress.value = RootfsProgress(RootfsStatus.FAILED, message = "SHA256 不匹配：期望 $sha256，实际 $actual")
                return@withContext false
            }

            _progress.value = RootfsProgress(RootfsStatus.EXTRACTING, archive.length(), archive.length(), "正在解压…")
            val tmpTarget = File(baseDir, "rootfs.tmp")
            if (tmpTarget.exists()) tmpTarget.deleteRecursively()
            tmpTarget.mkdirs()
            val out = shell.exec("tar -xzf '${archive.absolutePath.replace("'", "'\\''")}' -C '${tmpTarget.absolutePath}'", 300_000)
            if (!out.ok) {
                tmpTarget.deleteRecursively(); stage.deleteRecursively()
                _progress.value = RootfsProgress(RootfsStatus.FAILED, message = "解压失败：${out.stderr.ifBlank { "exit ${out.exitCode}" }.take(200)}")
                return@withContext false
            }
            if (rootfsDir.exists()) rootfsDir.deleteRecursively()
            if (!tmpTarget.renameTo(rootfsDir)) { tmpTarget.deleteRecursively(); stage.deleteRecursively(); _progress.value = RootfsProgress(RootfsStatus.FAILED, message = "无法安装 rootfs 目录"); return@withContext false }
            marker.writeText(sha256)
            stage.deleteRecursively()
            _progress.value = RootfsProgress(RootfsStatus.READY, message = "rootfs 已就绪")
            true
        } catch (e: Exception) {
            stage.deleteRecursively()
            _progress.value = RootfsProgress(RootfsStatus.FAILED, message = e.message ?: "下载失败")
            false
        }
    }

    private fun sha256Of(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = ins.read(buf); if (n <= 0) break; md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        /** Default HTTP downloader using the app-wide OkHttp client. */
        fun httpDownload(url: String, dest: File, onProgress: (Long, Long) -> Unit) {
            val call = Http.client.newCall(Request.Builder().url(url).build())
            val resp = call.execute()
            resp.use {
                if (!it.isSuccessful) error("HTTP ${it.code} 下载 rootfs 失败")
                val body = it.body ?: error("空响应")
                val total = body.contentLength().coerceAtLeast(-1L)
                dest.parentFile?.mkdirs()
                var done = 0L
                body.byteStream().use { ins ->
                    dest.outputStream().use { outs ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = ins.read(buf); if (n <= 0) break
                            outs.write(buf, 0, n); done += n
                            onProgress(done, if (total > 0) total else -1L)
                        }
                    }
                }
                onProgress(done, if (total > 0) total else done)
            }
        }
    }
}
