package com.hui.agent.ui.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hui.agent.AppContainer
import com.hui.agent.core.permission.ShizukuStatus
import com.hui.agent.core.storage.ChatSessionMeta
import com.hui.agent.core.storage.ChatSessionStore
import com.hui.agent.core.storage.ProjectMeta
import com.hui.agent.core.workspace.RootfsProgress
import com.hui.agent.core.workspace.RootfsStatus
import com.hui.agent.core.workspace.WorkspaceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import java.io.File

@Immutable
data class ProjectUiState(
    val projects: List<ProjectMeta> = emptyList(),
    val active: ProjectMeta? = null,
    val shizukuStatus: ShizukuStatus? = null,
    val rootfs: RootfsProgress = RootfsProgress(),
    val recentSessions: List<ChatSessionMeta> = emptyList(),
    val loading: Boolean = true,
    val saving: Boolean = false,
    val error: String? = null,
    val mutationError: String? = null,
    val envReady: Boolean = false,
) {
    // Pinning only affects the project list, never which project's conversations are shown.
    val focus: ProjectMeta? get() = active ?: projects.firstOrNull()
}

class ProjectViewModel(private val container: AppContainer) : ViewModel() {
    private companion object {
        const val SHIZUKU_PROBE_TIMEOUT_MS = 1_500L
    }

    private val _state = MutableStateFlow(ProjectUiState())
    val state: StateFlow<ProjectUiState> = _state.asStateFlow()
    private var refreshJob: Job? = null
    private var capabilitiesJob: Job? = null
    /** Serialises workspace snapshots and mutations so a refresh can never publish a pre-mutation snapshot. */
    private val workspaceLock = Mutex()
    /** Main-thread token: any snapshot loaded under an older generation is discarded. */
    private var generation = 0L

    /**
     * A slow binder probe must not delay opening a local project. Called on every screen resume:
     * an existing list stays visible while the new snapshot loads, and a newer refresh supersedes
     * an older one instead of waiting for it.
     */
    fun refresh() {
        val gen = ++generation
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val previousFocus = _state.value.focus?.id
            // Only cover the screen with a skeleton when there is nothing to show yet.
            _state.update { it.copy(loading = it.projects.isEmpty() && !it.saving, error = null) }
            try {
                val (projects, active) = withContext(Dispatchers.IO) {
                    workspaceLock.withLock { container.workspaceManager.snapshot() }
                }
                if (gen != generation) return@launch
                val focus = active ?: projects.firstOrNull()
                _state.update {
                    it.copy(
                        projects = projects, active = active, loading = false, error = null,
                        recentSessions = if (previousFocus != null && previousFocus == focus?.id) it.recentSessions else emptyList(),
                    )
                }
                loadSessions(gen, focus)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                if (gen == generation) _state.update {
                    it.copy(loading = false, error = "无法读取项目或对话记录，请检查本机存储后重试。")
                }
            }
        }
        launchCapabilities()
    }

    /** Session history is secondary: its failure must not turn a successful project load into an error. */
    private suspend fun loadSessions(gen: Long, focus: ProjectMeta?) {
        if (focus == null) return
        val sessions = try {
            withContext(Dispatchers.IO) {
                ChatSessionStore(File(focus.rootPath, ".hui-agent/sessions")).list()
                    .filter { it.messageCount > 0 }.take(8)
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { return }
        if (gen != generation) return
        _state.update { if (it.focus?.id == focus.id) it.copy(recentSessions = sessions) else it }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun launchCapabilities() {
        if (capabilitiesJob?.isActive == true) return
        capabilitiesJob = viewModelScope.launch {
            val status: ShizukuStatus = (try {
                withTimeoutOrNull(SHIZUKU_PROBE_TIMEOUT_MS) {
                    runInterruptible(Dispatchers.IO) { container.shizukuService.refresh() }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { null }) ?: ShizukuStatus.UNAVAILABLE
            val progress = try {
                withContext(Dispatchers.IO) {
                    // A resume probe must not reset the live download/extract progress mid-install.
                    when (container.rootfsManager.progress.value.status) {
                        RootfsStatus.DOWNLOADING, RootfsStatus.VERIFYING, RootfsStatus.EXTRACTING -> null
                        else -> container.rootfsManager.refresh()
                    }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { null }
            val ready = try {
                withContext(Dispatchers.IO) { container.envForge.cachedReady() }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { false }
            _state.update {
                it.copy(shizukuStatus = status, rootfs = progress ?: it.rootfs, envReady = ready)
            }
        }
    }

    fun clearError() = _state.update { it.copy(mutationError = null) }

    private fun mutate(action: WorkspaceManager.() -> String, onSuccess: (String) -> Unit) {
        if (_state.value.saving) return
        _state.update { it.copy(saving = true, mutationError = null) }
        viewModelScope.launch {
            val (id, snapshot) = try {
                withContext(Dispatchers.IO) {
                    workspaceLock.withLock {
                        val id = container.workspaceManager.action()
                        // Read the post-mutation list while still holding the lock: it is newer than any
                        // snapshot an in-flight refresh may have taken before this mutation ran.
                        id to container.workspaceManager.snapshot()
                    }
                }
            } catch (cancel: CancellationException) {
                _state.update { it.copy(saving = false) }
                throw cancel
            }
            catch (_: Exception) {
                _state.update { it.copy(saving = false, mutationError = "项目没有保存，请检查项目列表和可用存储空间。") }
                return@launch
            }
            // Invalidate any refresh that started before this mutation completed.
            val gen = ++generation
            refreshJob?.cancel()
            val (projects, active) = snapshot
            val focus = active ?: projects.firstOrNull()
            _state.update {
                it.copy(
                    saving = false, projects = projects, active = active, loading = false, error = null,
                    recentSessions = if (it.focus?.id == focus?.id) it.recentSessions else emptyList(),
                )
            }
            onSuccess(id)
            loadSessions(gen, focus)
        }
    }

    fun create(name: String, onSuccess: (String) -> Unit) = mutate({ createProject(name).id }, onSuccess)
    fun rename(id: String, name: String, onSuccess: (String) -> Unit) = mutate({ editProject(id, name = name); id }, onSuccess)
    // Toggle against the persisted value: a stale row from a previous list must not re-send its old pin state.
    fun pin(project: ProjectMeta) = mutate({ togglePinned(project.id).id }) {}
    fun remove(id: String, onSuccess: (String) -> Unit) = mutate({ removeProject(id); id }, onSuccess)
}
