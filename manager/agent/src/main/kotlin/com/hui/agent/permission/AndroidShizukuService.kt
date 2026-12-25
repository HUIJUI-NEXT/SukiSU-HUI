package com.hui.agent.permission

import android.content.Context
import android.content.pm.PackageManager
import com.hui.agent.core.permission.ShizukuStatus
import com.hui.agent.core.permission.ShellExecutor
import com.hui.agent.core.permission.ShellOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.util.concurrent.TimeUnit

/**
 * Android implementation of the core ShizukuService contract.
 *
 * Shizuku is the PRIMARY execution identity on non-root devices: it gives a UID 2000 shell
 * process via Binder. It does not provide filesystem isolation — PRoot/Shroot + the workspace
 * sandbox do. Every call degrades to a readable error when Shizuku is absent or not running.
 */
class AndroidShizukuService(private val context: Context) : com.hui.agent.core.permission.ShizukuService {

    private val _status = MutableStateFlow(ShizukuStatus.UNAVAILABLE)
    override val statusFlow: StateFlow<ShizukuStatus> = _status.asStateFlow()

    override val executor: ShellExecutor = ShizukuShellExecutor(this)

    override fun needsReconnect(): Boolean =
        _status.value == ShizukuStatus.NOT_RUNNING || _status.value == ShizukuStatus.NOT_AUTHORIZED

    override fun refresh(): ShizukuStatus {
        val next = probe()
        _status.value = next
        return next
    }

    private fun probe(): ShizukuStatus {
        val installed = try {
            context.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0); true
        } catch (e: Exception) { false }
        return try {
            if (!Shizuku.pingBinder()) {
                if (!installed) ShizukuStatus.NOT_INSTALLED else ShizukuStatus.NOT_RUNNING
            } else {
                val granted = try {
                    Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
                } catch (e: Exception) { false }
                if (granted) ShizukuStatus.AUTHORIZED else ShizukuStatus.NOT_AUTHORIZED
            }
        } catch (e: Throwable) {
            if (!installed) ShizukuStatus.NOT_INSTALLED else ShizukuStatus.UNAVAILABLE
        }
    }

    override fun requestPermission(requestCode: Int) {
        try {
            if (!Shizuku.pingBinder()) { refresh(); return }
            Shizuku.requestPermission(requestCode)
        } catch (e: Throwable) { refresh() }
    }

    override fun isAuthorized(): Boolean = try {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (e: Throwable) { false }

    override fun version(): String = try {
        if (Shizuku.pingBinder()) Shizuku.getVersion().toString() else "n/a"
    } catch (e: Throwable) { "n/a" }

    fun readableStatus(): String = when (refresh()) {
        ShizukuStatus.NOT_INSTALLED -> "Shizuku 未安装（moe.shizuku.privileged.api）"
        ShizukuStatus.NOT_RUNNING -> "Shizuku 服务未运行，请通过 ADB 或无线调试重新激活"
        ShizukuStatus.NOT_AUTHORIZED -> "Shizuku 未授权，请在 Shizuku 应用中授权 HUI Agent"
        ShizukuStatus.UNAVAILABLE -> "Shizuku 通道不可用"
        ShizukuStatus.AUTHORIZED -> "Shizuku 已就绪"
    }

    inner class ShizukuShellExecutor(private val service: AndroidShizukuService) : ShellExecutor {
        override val available: Boolean get() = service.isAuthorized()
        override val unavailableReason: String? get() = if (available) null else service.readableStatus()

        override suspend fun exec(command: String, timeoutMs: Long, cwd: String?): ShellOutput = withContext(Dispatchers.IO) {
            if (!available) return@withContext ShellOutput(-1, "", unavailableReason ?: "Shizuku 不可用")
            val p = openProcess(arrayOf("sh", "-c", command), cwd)
                ?: return@withContext ShellOutput(-1, "", "Shizuku 启动进程失败")
            try {
                val out = StringBuilder(); val err = StringBuilder()
                val tOut = Thread({ p.inputStream.bufferedReader().useLines { it.forEach { l -> out.append(l).append('\n') } } }, "hui-sh-out")
                val tErr = Thread({ p.errorStream.bufferedReader().useLines { it.forEach { l -> err.append(l).append('\n') } } }, "hui-sh-err")
                tOut.isDaemon = true; tErr.isDaemon = true
                tOut.start(); tErr.start()
                val finished = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
                if (!finished) {
                    runCatching { p.destroyForcibly() }
                    return@withContext ShellOutput(-1, out.toString(), "timeout", timedOut = true)
                }
                tOut.join(1000); tErr.join(1000)
                ShellOutput(p.exitValue(), out.toString(), err.toString())
            } catch (e: Exception) {
                ShellOutput(-1, "", "Shizuku 执行异常: ${e.message}")
            }
        }

        override fun openProcess(argv: Array<String>, cwd: String?, env: Map<String, String>): Process? {
            if (!available) return null
            val envArr = env.entries.map { "${it.key}=${it.value}" }.toTypedArray().takeIf { it.isNotEmpty() }
            // 反射适配多版本签名；失败时降级 ProcessBuilder（不假装有 Shizuku 特权）
            ShizukuProcessCompat.newProcess(argv, envArr, cwd)?.let { return it }
            return ShizukuProcessCompat.fallbackProcess(argv, envArr, cwd)
        }
    }
}
