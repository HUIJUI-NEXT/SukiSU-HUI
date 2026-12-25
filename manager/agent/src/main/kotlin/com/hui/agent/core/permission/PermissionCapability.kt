package com.hui.agent.core.permission

import com.hui.agent.core.agent.ToolRouter
import com.hui.agent.core.model.protocol.SideEffect
import java.io.File

data class ShellOutput(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val timedOut: Boolean = false,
) {
    val ok: Boolean get() = exitCode == 0 && !timedOut
    fun text(): String = stdout.ifEmpty { stderr }
}

/** The single process-execution abstraction. Shizuku is the primary implementation; local is the test/emulator fallback. */
interface ShellExecutor {
    val available: Boolean
    val unavailableReason: String?
    suspend fun exec(command: String, timeoutMs: Long = 30_000, cwd: String? = null): ShellOutput
    fun openProcess(argv: Array<String>, cwd: String? = null, env: Map<String, String> = emptyMap()): Process?
}

/** Local JVM/Linux process executor: used for unit tests and for devices where the app runs a native toolchain directly. */
class LocalShellExecutor(private val enabled: Boolean = true) : ShellExecutor {
    override val available: Boolean get() = enabled
    override val unavailableReason: String? get() = if (enabled) null else "local shell disabled"

    override suspend fun exec(command: String, timeoutMs: Long, cwd: String?): ShellOutput {
        val p = openProcess(arrayOf("sh", "-c", command), cwd)
            ?: return ShellOutput(-1, "", unavailableReason ?: "cannot start process")
        return try {
            val out = StringBuilder(); val err = StringBuilder()
            val tOut = Thread { p.inputStream.bufferedReader().useLines { it.forEach { l -> out.append(l).append('\n') } } }
            val tErr = Thread { p.errorStream.bufferedReader().useLines { it.forEach { l -> err.append(l).append('\n') } } }
            tOut.start(); tErr.start()
            val finished = p.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            if (!finished) { p.destroyForcibly(); return ShellOutput(-1, out.toString(), "timeout", timedOut = true) }
            tOut.join(1000); tErr.join(1000)
            ShellOutput(p.exitValue(), out.toString(), err.toString())
        } catch (e: Exception) { ShellOutput(-1, "", e.message ?: "exec failed") }
    }

    override fun openProcess(argv: Array<String>, cwd: String?, env: Map<String, String>): Process? = try {
        ProcessBuilder(*argv).apply {
            cwd?.let { directory(File(it)) }
            environment().putAll(env)
        }.start()
    } catch (e: Exception) { null }
}

/** Unified capability probe used by ToolRouter registration and the PermissionSetupScreen. */
enum class Capability { SHELL_EXEC, PTY, WORKSPACE_FS, UI_AUTOMATION, ROOT_SHELL }

data class CapabilityMatrix(
    val shizukuStatus: String,
    val accessibilityConnected: Boolean,
    val rootAvailable: Boolean,
    val rootEnabled: Boolean,
    val available: Set<Capability>,
    val degradations: List<String>,
) {
    fun has(c: Capability) = c in available
}

class PermissionCapability(
    private val shizuku: ShizukuService,
    private val accessibility: AccessibilityAdapter,
    private val root: RootEnhancement,
) {
    fun matrix(): CapabilityMatrix {
        val status = shizuku.refresh()
        val sh = status == ShizukuStatus.AUTHORIZED
        val acc = accessibility.isConnected()
        val available = buildSet {
            if (sh) { add(Capability.SHELL_EXEC); add(Capability.PTY); add(Capability.WORKSPACE_FS) }
            if (acc) add(Capability.UI_AUTOMATION)
            if (root.isEnabled() && root.isAvailable()) add(Capability.ROOT_SHELL)
        }
        val deg = ArrayList<String>()
        when (status) {
            ShizukuStatus.NOT_INSTALLED -> deg += "未安装 Shizuku，无法启动 Linux 环境与终端"
            ShizukuStatus.NOT_RUNNING -> deg += "Shizuku 服务未运行，请通过无线调试重新激活"
            ShizukuStatus.NOT_AUTHORIZED -> deg += "尚未授权 HUI Agent 使用 Shizuku"
            ShizukuStatus.UNAVAILABLE -> deg += "Shizuku 通道不可用"
            ShizukuStatus.AUTHORIZED -> Unit
        }
        if (!acc) deg += "无障碍服务未开启，Android UI 自动化不可用（编码任务不受影响）"
        if (!root.isEnabled()) deg += "Root 增强未开启（可选，不影响无 Root 主路径）"
        return CapabilityMatrix(status.name, acc, root.isAvailable(), root.isEnabled(), available, deg)
    }

    /** Register the unified tool surface that the current capability level actually allows. */
    fun registerAvailableTools(router: ToolRouter, shared: (ToolRouter) -> Unit) {
        shared(router)
        if (accessibility.isConnected()) accessibility.register(router)
        if (root.isEnabled() && root.isAvailable()) root.registerTools(router, shizuku.executor)
    }
}
