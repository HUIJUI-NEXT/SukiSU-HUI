package com.hui.agent.core.workspace

import com.hui.agent.core.permission.ShellExecutor
import com.hui.agent.core.safety.SafetyGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

data class TerminalTab(val id: String, val title: String, val cwd: String, val createdAt: Long = System.currentTimeMillis(), val agentFollow: Boolean = false)
data class TerminalLine(val tabId: String, val text: String, val agent: Boolean = false, val seq: Long = System.nanoTime())

data class TerminalRunResult(
    val ok: Boolean,
    val exitCode: Int,
    val output: String,
    val error: String? = null,
    val blocked: Boolean = false,
    val timedOut: Boolean = false,
    val needsConfirmation: Boolean = false,
    val fallbackUsed: Boolean = false,
    val outputTruncated: Boolean = false,
)

/**
 * PTY-like terminal over the Linux rootfs (PRoot when available, PATH-prefixed sh fallback with a
 * visible warning). Multi-tab, streaming output, kill, SafetyGuard whitelist/blacklist, and
 * "follow agent command" tabs.
 */
class TerminalService(
    private val rootfs: RootfsManager,
    private val shell: ShellExecutor,
    private val guard: SafetyGuard,
    private val workspaceDir: File,
    private val maxBufferLines: Int = 2000,
) {
    private val _tabs = MutableStateFlow<List<TerminalTab>>(emptyList())
    val tabs: StateFlow<List<TerminalTab>> = _tabs.asStateFlow()

    private val _output = MutableSharedFlow<TerminalLine>(extraBufferCapacity = 2048)
    val output: SharedFlow<TerminalLine> = _output.asSharedFlow()

    private val buffers = LinkedHashMap<String, ArrayDeque<String>>()
    private val processes = HashMap<String, Process>()
    private val counter = AtomicInteger(0)

    @Synchronized
    fun openTab(title: String? = null, cwd: String = "/workspace", agentFollow: Boolean = false): TerminalTab {
        val n = counter.incrementAndGet()
        val tab = TerminalTab("tab-$n", title ?: "终端 $n", cwd, agentFollow = agentFollow)
        _tabs.value = _tabs.value + tab
        synchronized(buffers) { buffers[tab.id] = ArrayDeque() }
        emitLine(tab.id, "HUI Terminal — ${if (rootfs.isReady()) "rootfs 已就绪" else "rootfs 未初始化，请先下载"}")
        if (rootfs.isReady() && !prootReady()) emitLine(tab.id, "[warn] 未找到可执行的 proot，将以 PATH 前置 rootfs 的 sh 降级运行（部分命令可能失败）")
        return tab
    }

    @Synchronized
    fun closeTab(id: String) {
        processes.remove(id)?.let { runCatching { it.destroyForcibly() } }
        _tabs.value = _tabs.value.filterNot { it.id == id }
        synchronized(buffers) { buffers.remove(id) }
    }

    fun buffer(id: String): List<String> = synchronized(buffers) { buffers[id]?.toList() ?: emptyList() }

    fun markAgentFollow(id: String, follow: Boolean) {
        _tabs.value = _tabs.value.map { if (it.id == id) it.copy(agentFollow = follow) else it }
    }

    private fun emitLine(tabId: String, text: String, agent: Boolean = false) {
        synchronized(buffers) {
            val b = buffers.getOrPut(tabId) { ArrayDeque() }
            for (l in text.split('\n')) {
                if (b.size >= maxBufferLines) b.removeFirst()
                b.addLast(l)
            }
        }
        for (l in text.split('\n')) _output.tryEmit(TerminalLine(tabId, l, agent))
    }

    /**
     * Run a command in a tab. `confirmed=false` means the caller has not shown the confirmation
     * sheet yet: a policy requiring confirmation returns needsConfirmation=true without executing.
     */
    suspend fun run(tabId: String, command: String, confirmed: Boolean = true, timeoutMs: Long = 120_000): TerminalRunResult = withContext(Dispatchers.IO) {
        val cmd = command.trim()
        if (cmd.isEmpty()) return@withContext TerminalRunResult(false, -1, "", "空命令")
        when (val policy = guard.checkCommand(cmd)) {
            is SafetyGuard.GuardResult.Deny -> {
                emitLine(tabId, "[blocked] ${policy.reason}")
                return@withContext TerminalRunResult(false, -1, "", "已阻止：${policy.reason}", blocked = true)
            }
            is SafetyGuard.GuardResult.NeedsConfirm -> if (!confirmed) {
                return@withContext TerminalRunResult(false, -1, "", "needs confirmation: ${policy.reason}", needsConfirmation = true)
            }
            else -> Unit
        }
        if (!rootfs.isReady()) {
            val msg = "rootfs 未初始化，请先在终端页下载 Linux 环境（Alpine/Debian）"
            emitLine(tabId, "[error] $msg")
            return@withContext TerminalRunResult(false, -1, "", msg)
        }
        if (!shell.available) {
            val msg = shell.unavailableReason ?: "Shizuku 不可用，无法启动终端"
            emitLine(tabId, "[error] $msg")
            return@withContext TerminalRunResult(false, -1, "", msg)
        }
        val fallback = !prootReady()
        val full = buildCommand(cmd)
        if (fallback) emitLine(tabId, "[warn] proot 不可用，降级为 PATH 前置运行（非完整隔离）")
        emitLine(tabId, "$ $cmd", agent = false)
        try {
            val p = shell.openProcess(arrayOf("sh", "-c", full), workspaceDir.absolutePath)
                ?: return@withContext TerminalRunResult(false, -1, "", "无法启动进程（执行器返回 null）", fallbackUsed = fallback)
            synchronized(processes) { processes[tabId] = p }
            val out = StringBuilder()
            val tOut = Thread({ p.inputStream.bufferedReader().useLines { lines -> lines.forEach { l -> out.append(l).append('\n'); if (l.isNotEmpty()) emitLine(tabId, l) } } }, "hui-term-out-$tabId")
            val tErr = Thread({ p.errorStream.bufferedReader().useLines { lines -> lines.forEach { l -> out.append(l).append('\n'); if (l.isNotEmpty()) emitLine(tabId, l) } } }, "hui-term-err-$tabId")
            tOut.isDaemon = true; tErr.isDaemon = true
            tOut.start(); tErr.start()
            val finished = p.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            if (!finished) {
                runCatching { p.destroyForcibly() }
                emitLine(tabId, "[timeout]")
                return@withContext TerminalRunResult(false, -1, out.toString(), "命令超时（${timeoutMs}ms）", timedOut = true, fallbackUsed = fallback)
            }
            tOut.join(800); tErr.join(800)
            val code = p.exitValue()
            emitLine(tabId, "[exit $code]")
            val text = out.toString()
            val truncated = text.length > MAX_RETURN_CHARS
            val returned = if (truncated) text.take(MAX_RETURN_CHARS / 2) + "\n…[truncated]…\n" + text.takeLast(MAX_RETURN_CHARS / 2) else text
            TerminalRunResult(code == 0, code, returned, fallbackUsed = fallback, outputTruncated = truncated)
        } catch (e: Exception) {
            val msg = e.message ?: "终端执行失败"
            emitLine(tabId, "[error] $msg")
            TerminalRunResult(false, -1, "", msg, fallbackUsed = fallback)
        } finally {
            synchronized(processes) { processes.remove(tabId) }
        }
    }

    /** Kill the running process of a tab. Returns true only when a live process existed. */
    fun kill(tabId: String): Boolean {
        val p = synchronized(processes) { processes.remove(tabId) } ?: return false
        runCatching { p.destroyForcibly() }
        emitLine(tabId, "[killed]")
        return true
    }

    fun killAll() { for (id in synchronized(processes) { processes.keys.toList() }) kill(id) }

    fun runningTabs(): List<String> = synchronized(processes) { processes.keys.toList() }

    private fun prootReady(): Boolean = rootfs.prootBinary.exists() && rootfs.prootBinary.canExecute()

    private fun buildCommand(cmd: String): String {
        val root = rootfs.rootfsPath()
        val proot = rootfs.prootBinary
        val q = { s: String -> "'" + s.replace("'", "'\\''") + "'" }
        return if (prootReady()) {
            "${q(proot.absolutePath)} -0 -r ${q(root)} -b ${q(workspaceDir.absolutePath)}:/workspace -w /workspace /bin/sh -c ${q(cmd)}"
        } else {
            "PATH=${q("$root/usr/bin:$root/bin")}:\$PATH LD_LIBRARY_PATH=${q("$root/lib:$root/usr/lib")} sh -c ${q(cmd)}"
        }
    }

    companion object {
        const val MAX_RETURN_CHARS = 16_000
    }
}
