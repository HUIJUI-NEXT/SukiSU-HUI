package com.hui.agent.ui.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hui.agent.AppContainer
import com.hui.agent.core.env.EnvCheck
import com.hui.agent.core.env.EnvProgress
import com.hui.agent.core.env.EnvProfile
import com.hui.agent.core.env.EnvStage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class EnvUiState(
    val profile: EnvProfile = EnvProfile.STANDARD,
    val progress: EnvProgress = EnvProgress(),
    val check: EnvCheck? = null,
    val manifestLabel: String = "",
    val manifestWarning: String? = null,
    val checking: Boolean = false,
) {
    val running: Boolean get() = progress.running
    val installed: Boolean get() = progress.stage == EnvStage.DONE || (check?.allRequiredOk == true)
}

/**
 * EnvForge · 一键安装 UI 的 ViewModel。
 * 只通过 StateFlow 暴露状态；安装（下载/解压/apk add）在 EnvForge / IO 线程里完成。
 */
class EnvSetupViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(EnvUiState())
    val state: StateFlow<EnvUiState> = _state.asStateFlow()

    private var installJob: Job? = null
    private var collectJob: Job? = null

    init {
        collectJob = viewModelScope.launch {
            container.envForge.progress.collect { p -> _state.update { it.copy(progress = p) } }
        }
        refresh()
    }

    fun selectProfile(profile: EnvProfile) {
        if (_state.value.running) return
        _state.update { it.copy(profile = profile) }
        refresh()
    }

    /** 检测当前环境（rootfs / proot / 每个工具版本 / 磁盘空间）。 */
    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(checking = true) }
            val profile = _state.value.profile
            val res = container.envManifestResolution(profile)
            val chk = withContext(Dispatchers.IO) { runCatching { container.envForge.check(res.manifest) }.getOrNull() }
            _state.update {
                it.copy(
                    checking = false, check = chk,
                    manifestLabel = "${res.manifest.rootfs.flavor} · ${res.manifest.arch} · 约 ${profile.approxMb}MB · 来源 ${res.source}",
                    manifestWarning = res.warning,
                )
            }
        }
    }

    /** 一键安装 / 重试（幂等：已装步骤自动跳过，.part 断点续传）。 */
    fun install() {
        if (_state.value.running) return
        val profile = _state.value.profile
        container.envForge.reset()
        installJob?.cancel()
        installJob = viewModelScope.launch {
            val manifest = container.envManifest(profile)
            withContext(Dispatchers.IO) { container.envForge.install(manifest) }
            refresh()
        }
    }

    fun retry() = install()

    fun cancel() {
        container.envForge.cancel()
    }

    override fun onCleared() {
        installJob?.cancel(); collectJob?.cancel()
        super.onCleared()
    }
}
