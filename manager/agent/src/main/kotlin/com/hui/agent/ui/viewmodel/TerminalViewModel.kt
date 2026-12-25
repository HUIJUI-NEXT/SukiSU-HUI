package com.hui.agent.ui.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hui.agent.AppContainer
import com.hui.agent.core.storage.ProjectMeta
import com.hui.agent.core.workspace.RootfsProgress
import com.hui.agent.core.workspace.TerminalRunResult
import com.hui.agent.core.workspace.TerminalTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.LinkedHashSet

@Immutable
data class TerminalUiState(
    val tabs: List<TerminalTab> = emptyList(),
    val activeTabId: String? = null,
    val lines: List<String> = emptyList(),
    val rootfs: RootfsProgress = RootfsProgress(),
    val installing: Boolean = false,
    val ctrlActive: Boolean = false,
    val message: String? = null,
    val busy: Boolean = false,
    val runningTabIds: Set<String> = emptySet(),
    val pendingConfirmation: TerminalConfirmation? = null,
)

/** A confirmation is scoped to one project, one tab and one exact normalized command. */
@Immutable
data class TerminalConfirmation(
    val projectId: String,
    val tabId: String,
    val command: String,
    val reason: String? = null,
)

class TerminalViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(TerminalUiState(rootfs = container.rootfsManager.refresh()))
    val state: StateFlow<TerminalUiState> = _state.asStateFlow()

    private var service: com.hui.agent.core.workspace.TerminalService? = null
    private var tabsJob: Job? = null
    private var outputJob: Job? = null
    private val runJobs = mutableMapOf<String, Job>()
    private var attachedProjectId: String? = null

    init {
        viewModelScope.launch {
            container.rootfsManager.progress.collect { p -> _state.update { it.copy(rootfs = p) } }
        }
    }

    fun attach(project: ProjectMeta) {
        if (attachedProjectId == project.id && service != null) return
        if (attachedProjectId != null && attachedProjectId != project.id) {
            // Stop the previous project's process before replacing its service; otherwise a
            // cancelled coroutine could leave a shell alive while the new tab UI is displayed.
            service?.killAll()
        }
        tabsJob?.cancel()
        outputJob?.cancel()
        runJobs.values.forEach { it.cancel() }
        runJobs.clear()
        val rt = runCatching { container.openSession(project) }.getOrNull() ?: run {
            attachedProjectId = project.id
            service = null
            _state.update {
                it.copy(
                    tabs = emptyList(), activeTabId = null, lines = emptyList(),
                    runningTabIds = emptySet(), busy = false, pendingConfirmation = null,
                    message = "无法打开项目工作区",
                )
            }
            return
        }
        service = rt.terminalService
        attachedProjectId = project.id
        _state.update {
            it.copy(
                tabs = emptyList(), activeTabId = null, lines = emptyList(),
                runningTabIds = emptySet(), busy = false, pendingConfirmation = null,
                message = null,
            )
        }
        tabsJob = viewModelScope.launch {
            rt.terminalService.tabs.collect { tabs ->
                val active = _state.value.activeTabId?.takeIf { id -> tabs.any { it.id == id } } ?: tabs.lastOrNull()?.id
                _state.update {
                    val pending = it.pendingConfirmation?.takeIf { p ->
                        p.projectId == project.id && tabs.any { tab -> tab.id == p.tabId }
                    }
                    it.copy(
                        tabs = tabs,
                        activeTabId = active,
                        lines = active?.let { id -> rt.terminalService.buffer(id) } ?: emptyList(),
                        pendingConfirmation = pending,
                    )
                }
            }
        }
        // 连续输出按 50ms 批量刷新：每帧最多一次 state 更新，不逐 token 重组
        outputJob?.cancel()
        outputJob = viewModelScope.launch {
            // Never append the emitted line directly: the service buffer is authoritative. This
            // prevents a line received for tab A from being flushed into tab B after a switch, and
            // also avoids duplicating lines that were already present when a tab was selected.
            val dirtyTabs = Collections.synchronizedSet(LinkedHashSet<String>())
            val signal = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
            val reader = launch {
                rt.terminalService.output.collect { line ->
                    dirtyTabs.add(line.tabId)
                    signal.trySend(Unit)
                }
            }
            launch {
                for (tick in signal) {
                    kotlinx.coroutines.delay(50)
                    val tabsToRefresh = synchronized(dirtyTabs) {
                        val out = dirtyTabs.toList()
                        dirtyTabs.clear()
                        out
                    }
                    for (tabId in tabsToRefresh) {
                        val snapshot = rt.terminalService.buffer(tabId)
                        _state.update { current ->
                            if (attachedProjectId == project.id && current.activeTabId == tabId) {
                                current.copy(lines = snapshot)
                            } else {
                                current
                            }
                        }
                    }
                }
            }
            reader.join()
        }
        if (rt.terminalService.tabs.value.isEmpty()) rt.terminalService.openTab()
    }

    fun openTab() {
        val svc = service ?: return
        val tab = svc.openTab()
        _state.update { it.copy(activeTabId = tab.id, lines = svc.buffer(tab.id), pendingConfirmation = null, message = null) }
    }

    fun selectTab(id: String) {
        val svc = service ?: return
        if (_state.value.tabs.none { it.id == id }) return
        _state.update {
            it.copy(
                activeTabId = id,
                lines = svc.buffer(id),
                // A confirmation must not follow the user into another tab.
                pendingConfirmation = it.pendingConfirmation?.takeIf { pending -> pending.tabId == id },
                message = null,
            )
        }
    }

    fun closeTab(id: String) {
        runJobs.remove(id)?.cancel()
        service?.closeTab(id)
        _state.update {
            val running = it.runningTabIds - id
            it.copy(
                runningTabIds = running,
                busy = running.isNotEmpty(),
                pendingConfirmation = it.pendingConfirmation?.takeIf { pending -> pending.tabId != id },
            )
        }
    }

    fun installRootfs(url: String, sha256: String) {
        if (_state.value.installing) return
        viewModelScope.launch {
            _state.update { it.copy(installing = true, message = null) }
            val ok = withContext(Dispatchers.IO) { container.rootfsManager.install(url.trim(), sha256.trim()) }
            _state.update { it.copy(installing = false, message = if (ok) "rootfs 安装完成" else container.rootfsManager.progress.value.message) }
        }
    }

    /** First pass always asks the existing policy to decide; it never bypasses confirmation. */
    fun run(command: String) {
        val svc = service ?: return
        val tab = _state.value.activeTabId ?: svc.openTab().id
        val normalized = command.trim()
        if (normalized.isBlank()) return
        _state.update { it.copy(activeTabId = tab, lines = svc.buffer(tab), pendingConfirmation = null, message = null) }
        execute(tab, normalized, confirmed = false)
    }

    /** Explicit second step for the exact project/tab/command that requested confirmation. */
    fun confirmPending() {
        val pending = _state.value.pendingConfirmation ?: return
        val svc = service
        val currentProject = attachedProjectId
        if (svc == null || currentProject != pending.projectId || _state.value.activeTabId != pending.tabId ||
            _state.value.tabs.none { it.id == pending.tabId }
        ) {
            _state.update { it.copy(pendingConfirmation = null, message = "确认已失效，请在原标签重新运行该命令") }
            return
        }
        _state.update { it.copy(pendingConfirmation = null, message = null) }
        execute(pending.tabId, pending.command, confirmed = true)
    }

    fun cancelPending() {
        _state.update { it.copy(pendingConfirmation = null) }
    }

    private fun execute(tabId: String, command: String, confirmed: Boolean) {
        val svc = service ?: return
        val projectId = attachedProjectId ?: return
        if (runJobs[tabId]?.isActive == true) return
        val job = viewModelScope.launch {
            _state.update { current ->
                if (current.activeTabId == tabId && attachedProjectId == projectId) {
                    val running = current.runningTabIds + tabId
                    current.copy(runningTabIds = running, busy = running.isNotEmpty())
                } else current
            }
            val t0 = System.nanoTime()
            val result = try {
                withContext(Dispatchers.IO) { svc.run(tabId, command, confirmed) }
            } catch (cancelled: CancellationException) {
                // Do not turn lifecycle/project-switch cancellation into a visible command error.
                throw cancelled
            } catch (error: Exception) {
                TerminalRunResult(false, -1, "", error.message ?: "终端执行失败")
            }
            // The process has returned, so a confirmation tap can immediately start the
            // explicitly-approved second pass without racing the old job entry.
            runJobs.remove(tabId)
            val ms = (System.nanoTime() - t0) / 1_000_000
            _state.update { current ->
                if (attachedProjectId != projectId) return@update current
                val running = current.runningTabIds - tabId
                val confirmation = if (result.needsConfirmation) {
                    TerminalConfirmation(
                        projectId = projectId,
                        tabId = tabId,
                        command = command,
                        reason = result.error?.removePrefix("needs confirmation:")?.trim(),
                    )
                } else null
                current.copy(
                    runningTabIds = running,
                    busy = running.isNotEmpty(),
                    pendingConfirmation = confirmation,
                    message = when {
                        result.needsConfirmation -> null
                        result.error != null -> result.error
                        result.fallbackUsed -> "已执行（proot 不可用，PATH 降级运行）"
                        else -> null
                    },
                )
            }
            // Background task notification for long-running commands (>3s)
            if (ms > 3_000 && attachedProjectId == projectId && !result.needsConfirmation) {
                val title = if (result.ok) "终端命令完成" else "终端命令失败（exit ${result.exitCode}）"
                container.notifier.notify(title, command.take(80))
            }
        }
        runJobs[tabId] = job
    }

    fun killActive() { _state.value.activeTabId?.let { service?.kill(it) } }

    fun toggleCtrl() { _state.update { it.copy(ctrlActive = !it.ctrlActive) } }

    fun consumeCtrl(): Boolean {
        val on = _state.value.ctrlActive
        if (on) _state.update { it.copy(ctrlActive = false) }
        return on
    }

    fun clearMessage() { _state.update { it.copy(message = null) } }

    override fun onCleared() {
        service?.killAll()
        tabsJob?.cancel()
        outputJob?.cancel()
        runJobs.values.forEach { it.cancel() }
        runJobs.clear()
        super.onCleared()
    }
}
