package com.hui.agent.ui.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hui.agent.AppContainer
import com.hui.agent.core.media.*
import com.hui.agent.core.storage.ProjectMeta
import com.hui.agent.ui.state.FileHeatBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** MediaForge · 顶部模式切换：5 种生成方式。 */
enum class MediaMode(val label: String, val kind: MediaKind, val irreversible: Boolean) {
    TEXT_TO_IMAGE("文生图", MediaKind.IMAGE, false),
    EDIT_IMAGE("图编辑", MediaKind.IMAGE_EDIT, false),
    TEXT_TO_VIDEO("文生视频", MediaKind.VIDEO, true),
    IMAGE_TO_VIDEO("图生视频", MediaKind.IMAGE_TO_VIDEO, true),
    UPSCALE("放大", MediaKind.UPSCALE, false),
}

@Immutable
data class MediaProviderRow(
    val id: String,
    val capabilities: MediaCapabilities,
    val compatible: Boolean,
    val reason: String,
    val hasKey: Boolean,
    val isLocal: Boolean,
)

@Immutable
data class MediaUiState(
    val mode: MediaMode = MediaMode.TEXT_TO_IMAGE,
    val prompt: String = "",
    val negative: String = "",
    val showNegative: Boolean = false,
    val providerId: String? = null,
    val size: String = "1024x1024",
    val seed: String = "",
    val steps: String = "",
    val guidance: String = "",
    val n: Int = 1,
    val durationSeconds: Int = 5,
    val fps: Int = 24,
    val resolution: String = "1280x720",
    val motion: String = "",
    val styleId: String? = null,
    val referenceAssetId: String? = null,
    val maskAssetId: String? = null,
    val strength: String = "",
    val upscale: Int = 2,
    val providers: List<MediaProviderRow> = emptyList(),
    val presets: List<StylePreset> = emptyList(),
    val jobs: List<MediaJob> = emptyList(),
    val assets: List<MediaAsset> = emptyList(),
    val estimate: MediaEstimate? = null,
    val verdict: MediaBudgetVerdict = MediaBudgetVerdict.ALLOW,
    val verdictReason: String = "",
    val pendingConfirm: MediaEstimate? = null,
    val pendingKind: MediaKind? = null,
    val busy: Boolean = false,
    val message: String? = null,
    val budget: MediaBudgetSnapshot = MediaBudgetSnapshot(),
    val quotaBytes: Long = 0L,
    val usedBytes: Long = 0L,
    val attached: Boolean = false,
)

/**
 * MediaForge · MediaStudioScreen 的 ViewModel。
 * 只通过 StateFlow 暴露状态；所有网络/磁盘操作发生在 MediaJobManager 的后台协程（Dispatchers.IO）。
 */
class MediaViewModel(private val container: AppContainer) : ViewModel() {

    private val _state = MutableStateFlow(MediaUiState())
    val state: StateFlow<MediaUiState> = _state.asStateFlow()

    private var workspaceRoot: File? = null
    private var projectId: String? = null
    private var jobsJob: Job? = null
    private var updatesJob: Job? = null
    private var estimateJob: Job? = null
    private var pendingPlan: MediaPlan? = null

    private val manager: MediaJobManager? get() = workspaceRoot?.let { container.mediaManager(it) }
    private val store: MediaStore get() = container.mediaStore

    private val localIds = setOf("local-diffusers", "comfyui")

    fun attach(project: ProjectMeta) {
        if (projectId == project.id && workspaceRoot != null) return
        projectId = project.id
        val root = File(project.rootPath).apply { mkdirs() }
        workspaceRoot = root
        val m = container.mediaManager(root)
        jobsJob?.cancel(); updatesJob?.cancel()
        jobsJob = viewModelScope.launch {
            m.jobs.collect { jobs -> _state.update { it.copy(jobs = jobs.sortedByDescending { j -> j.createdAt }, attached = true) } }
        }
        updatesJob = viewModelScope.launch {
            m.updates.collect { upd ->
                when (upd) {
                    is MediaJobUpdate.Completed -> {
                        refreshAssets()
                        refreshBudget()
                        // A3 · 文件热力：生成物落到 workspace/media/ 后脉冲
                        val rels = upd.assets.mapNotNull { a ->
                            a.localPath?.let { p -> runCatching { File(p).relativeTo(root).path.replace(File.separatorChar, '/') }.getOrNull() }
                        }.filter { it.isNotEmpty() }
                        if (rels.isNotEmpty()) FileHeatBus.publish(rels)
                        _state.update { it.copy(message = "生成完成：${upd.assets.size} 个资产（${upd.job.providerId} · ${upd.job.kind.name.lowercase()}）") }
                        runCatching { container.notifier.notify("MediaForge 生成完成", "${upd.job.kind.name.lowercase()} · ${upd.job.providerId} · ${upd.assets.size} 个资产") }
                    }
                    is MediaJobUpdate.Failed -> {
                        refreshAssets(); refreshBudget()
                        _state.update { it.copy(message = "生成失败：${upd.error}") }
                    }
                    is MediaJobUpdate.Cancelled -> {
                        refreshBudget()
                        _state.update { it.copy(message = "已取消 ${upd.job.id}") }
                    }
                    is MediaJobUpdate.StatusChanged -> refreshBudget()
                }
            }
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { m.recover() } }
            refreshAssets(); refreshBudget(); refreshPresets(); refreshProviders(); refreshEstimate()
        }
    }

    // ---- refresh helpers --------------------------------------------------------------

    private fun refreshBudget() {
        _state.update {
            it.copy(budget = container.mediaBudget.snapshot(), usedBytes = store.totalBytes(), quotaBytes = store.quotaBytes)
        }
    }

    fun refreshAssets() {
        _state.update { it.copy(assets = store.assets()) }
        refreshBudget()
    }

    fun refreshPresets() {
        _state.update { it.copy(presets = store.allPresets()) }
    }

    fun refreshProviders() {
        val mode = _state.value.mode
        val offline = container.mediaRouter.config().offlineOnly
        val rows = container.mediaRegistry.all().map { p ->
            val caps = p.capabilities()
            val supports = caps.supports(mode.kind)
            val offlineBlocked = offline && p.id !in container.mediaRouter.config().offlineProviders
            val reason = when {
                !supports -> "该模型不支持 ${mode.label}"
                offlineBlocked -> "离线模式已开启（云端后端不可用）"
                else -> ""
            }
            MediaProviderRow(
                id = p.id, capabilities = caps, compatible = reason.isEmpty(), reason = reason,
                hasKey = !container.mediaKey(p.id).isNullOrBlank() || p.id in localIds,
                isLocal = p.id in localIds,
            )
        }.sortedBy { if (it.compatible) 0 else 1 }
        _state.update { it.copy(providers = rows) }
    }

    // ---- field setters ------------------------------------------------------------------

    fun selectMode(mode: MediaMode) {
        val cur = _state.value.providerId
        val keep = cur?.takeIf { id -> container.mediaRegistry.get(id)?.capabilities()?.supports(mode.kind) == true }
        _state.update { it.copy(mode = mode, providerId = keep, referenceAssetId = if (mode == MediaMode.TEXT_TO_IMAGE || mode == MediaMode.TEXT_TO_VIDEO) null else it.referenceAssetId) }
        refreshProviders(); refreshEstimate()
    }
    fun setPrompt(v: String) { _state.update { it.copy(prompt = v) }; refreshEstimate() }
    fun setNegative(v: String) { _state.update { it.copy(negative = v) } }
    fun toggleNegative() { _state.update { it.copy(showNegative = !it.showNegative) } }
    fun setProvider(id: String?) { _state.update { it.copy(providerId = id) }; refreshEstimate() }
    fun setSize(v: String) { _state.update { it.copy(size = v) }; refreshEstimate() }
    fun setSeed(v: String) { _state.update { it.copy(seed = v.filter { c -> c.isDigit() || c == '-' }) } }
    fun randomizeSeed() = _state.update { it.copy(seed = kotlin.random.Random.nextLong(0, 1L shl 31).toString()) }
    fun setSteps(v: String) { _state.update { it.copy(steps = v.filter { c -> c.isDigit() }) } }
    fun setGuidance(v: String) { _state.update { it.copy(guidance = v) } }
    fun setN(n: Int) { _state.update { it.copy(n = n.coerceIn(1, 4)) }; refreshEstimate() }
    fun setDuration(v: Int) { _state.update { it.copy(durationSeconds = v.coerceIn(1, 30)) }; refreshEstimate() }
    fun setFps(v: Int) { _state.update { it.copy(fps = v.coerceIn(1, 60)) } }
    fun setResolution(v: String) { _state.update { it.copy(resolution = v) }; refreshEstimate() }
    fun setMotion(v: String) { _state.update { it.copy(motion = v) } }
    fun setStyle(id: String?) { _state.update { it.copy(styleId = id) }; refreshEstimate() }
    fun setReference(id: String?) { _state.update { it.copy(referenceAssetId = id) }; refreshEstimate() }
    fun setMask(id: String?) { _state.update { it.copy(maskAssetId = id) } }
    fun setStrength(v: String) { _state.update { it.copy(strength = v) } }
    fun setUpscale(scale: Int) { _state.update { it.copy(upscale = scale.coerceIn(2, 4)) }; refreshEstimate() }
    fun clearMessage() = _state.update { it.copy(message = null) }

    /** 从画廊资产触发“变体 / 放大 / 以此图生视频”。 */
    fun variantFrom(asset: MediaAsset) {
        val p = asset.meta["prompt"] ?: ""
        _state.update { it.copy(mode = MediaMode.TEXT_TO_IMAGE, prompt = p, styleId = null, referenceAssetId = null) }
        refreshProviders(); refreshEstimate()
    }
    fun upscaleFrom(asset: MediaAsset) {
        _state.update { it.copy(mode = MediaMode.UPSCALE, referenceAssetId = asset.id) }
        refreshProviders(); refreshEstimate()
    }
    fun imageToVideoFrom(asset: MediaAsset) {
        _state.update { it.copy(mode = MediaMode.IMAGE_TO_VIDEO, referenceAssetId = asset.id) }
        refreshProviders(); refreshEstimate()
    }

    // ---- request building & estimate -----------------------------------------------------

    private fun buildRequest(): MediaRequest? {
        val st = _state.value
        val style = st.styleId?.let { id -> st.presets.firstOrNull { it.id == id } }
        val prompt = st.prompt.trim()
        val negative = st.negative.trim().ifEmpty { style?.negativePrompt ?: "" }.ifEmpty { null }
        return when (st.mode) {
            MediaMode.TEXT_TO_IMAGE -> {
                if (prompt.isBlank()) return null
                val finalPrompt = style?.let { MediaPresets.apply(it, prompt) } ?: prompt
                MediaRequest.Image(ImageRequest(prompt = finalPrompt, negativePrompt = negative, size = st.size,
                    seed = st.seed.toLongOrNull(), steps = st.steps.toIntOrNull(), guidance = st.guidance.toDoubleOrNull(),
                    style = st.styleId, n = st.n))
            }
            MediaMode.EDIT_IMAGE -> {
                val asset = st.referenceAssetId?.let { store.asset(it) } ?: return null
                if (prompt.isBlank()) return null
                val extra = if (st.strength.isNotBlank()) mapOf("strength" to st.strength) else emptyMap()
                MediaRequest.Image(ImageRequest(prompt = prompt, negativePrompt = negative,
                    size = if (asset.width > 0 && asset.height > 0) "${asset.width}x${asset.height}" else "1024x1024",
                    referenceImages = listOf(asset), mask = st.maskAssetId?.let { store.asset(it) }, extra = extra),
                    kindOverride = MediaKind.IMAGE_EDIT)
            }
            MediaMode.TEXT_TO_VIDEO -> {
                if (prompt.isBlank()) return null
                MediaRequest.Video(VideoRequest(prompt = prompt, negativePrompt = negative, durationSeconds = st.durationSeconds,
                    fps = st.fps, resolution = st.resolution, motionStrength = st.motion.toDoubleOrNull()))
            }
            MediaMode.IMAGE_TO_VIDEO -> {
                val asset = st.referenceAssetId?.let { store.asset(it) } ?: return null
                MediaRequest.Video(VideoRequest(prompt = prompt, firstFrame = asset, durationSeconds = st.durationSeconds,
                    fps = st.fps, resolution = st.resolution, motionStrength = st.motion.toDoubleOrNull()))
            }
            MediaMode.UPSCALE -> {
                val asset = st.referenceAssetId?.let { store.asset(it) } ?: return null
                MediaRequest.Image(ImageRequest(prompt = "upscale", referenceImages = listOf(asset), n = 1,
                    size = if (asset.width > 0 && asset.height > 0) "${asset.width}x${asset.height}" else "1024x1024",
                    extra = mapOf("mode" to "upscale", "scale" to st.upscale.toString())), kindOverride = MediaKind.UPSCALE)
            }
        }
    }

    fun refreshEstimate() {
        estimateJob?.cancel()
        val m = manager ?: return
        val req = buildRequest()
        if (req == null) { _state.update { it.copy(estimate = null, verdict = MediaBudgetVerdict.ALLOW, verdictReason = "") }; return }
        val pid = _state.value.providerId
        estimateJob = viewModelScope.launch {
            val plan = withContext(Dispatchers.IO) { runCatching { m.plan(req, pid) }.getOrNull() }
            if (plan != null) {
                _state.update { it.copy(estimate = plan.estimate, verdict = plan.verdict, verdictReason = plan.verdictReason) }
            } else {
                _state.update { it.copy(estimate = null) }
            }
        }
    }

    // ---- submit / confirm / cancel --------------------------------------------------------

    fun submit() {
        val m = manager ?: return
        val req = buildRequest() ?: run { _state.update { it.copy(message = "请填写 prompt / 选择参考图") }; return }
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = null) }
            val plan = withContext(Dispatchers.IO) {
                runCatching { m.plan(req, _state.value.providerId) }
            }
            plan.onFailure { e ->
                _state.update { it.copy(busy = false, message = e.message ?: "无法创建生成计划") }
                return@launch
            }
            val p = plan.getOrThrow()
            _state.update { it.copy(estimate = p.estimate, verdict = p.verdict, verdictReason = p.verdictReason) }
            if (p.verdict == MediaBudgetVerdict.DENY) {
                _state.update { it.copy(busy = false, message = p.verdictReason) }
                return@launch
            }
            if (p.verdict == MediaBudgetVerdict.CONFIRM) {
                pendingPlan = p
                _state.update { it.copy(busy = false, pendingConfirm = p.estimate, pendingKind = p.kind) }
                return@launch
            }
            finishSubmit(p, confirmed = true)
        }
    }

    fun confirmPending() {
        val p = pendingPlan ?: return
        pendingPlan = null
        _state.update { it.copy(pendingConfirm = null, pendingKind = null) }
        viewModelScope.launch { finishSubmit(p, confirmed = true) }
    }

    fun cancelPending() {
        pendingPlan = null
        _state.update { it.copy(pendingConfirm = null, pendingKind = null) }
    }

    private suspend fun finishSubmit(plan: MediaPlan, confirmed: Boolean) {
        val m = manager ?: return
        _state.update { it.copy(busy = true) }
        val res = withContext(Dispatchers.IO) { runCatching { m.submit(plan, confirmed) }.getOrNull() }
        when (val r = res) {
            is MediaSubmitResult.Submitted -> _state.update {
                it.copy(busy = false, message = "已提交 ${r.job.id} · ${plan.providerId} · 预估 ${r.estimate.money()}（${r.estimate.note}）")
            }
            is MediaSubmitResult.ConfirmationRequired -> {
                pendingPlan = plan
                _state.update { it.copy(busy = false, pendingConfirm = r.estimate, pendingKind = plan.kind) }
            }
            is MediaSubmitResult.Rejected -> _state.update { it.copy(busy = false, message = r.reason) }
            null -> _state.update { it.copy(busy = false, message = "提交失败：内部错误") }
        }
        refreshBudget()
    }

    fun cancelJob(jobId: String) {
        val m = manager ?: return
        viewModelScope.launch { withContext(Dispatchers.IO) { runCatching { m.cancel(jobId) } } }
    }

    fun retryJob(job: MediaJob) {
        // 重新用当前表单参数提交一次（不复制 job 的远程 id）
        submit()
    }

    // ---- presets / assets / keys ---------------------------------------------------------

    fun savePreset(name: String, template: String, negative: String) {
        val id = "user_" + sha256Hex(name.toByteArray()).take(8)
        store.savePreset(StylePreset(id = id, name = name, template = template.ifBlank { "{prompt}" }, negativePrompt = negative))
        refreshPresets()
        _state.update { it.copy(styleId = id, message = "已保存预设：$name") }
        refreshEstimate()
    }

    fun deletePreset(id: String) {
        if (store.deletePreset(id)) {
            if (_state.value.styleId == id) _state.update { it.copy(styleId = null) }
            refreshPresets()
        }
    }

    fun exportPresets(): String = store.exportPresets()

    fun importPresets(json: String) {
        val n = store.importPresets(json)
        refreshPresets()
        _state.update { it.copy(message = if (n > 0) "已导入 $n 个风格预设" else "没有可导入的用户预设（builtin 会被跳过或 JSON 无效）") }
    }

    fun deleteAsset(id: String) {
        store.removeAsset(id, deleteFile = true)
        if (_state.value.referenceAssetId == id) _state.update { it.copy(referenceAssetId = null) }
        refreshAssets()
    }

    fun cleanupUnreferenced() {
        val removed = store.cleanupUnreferenced(deleteFiles = true)
        refreshAssets()
        _state.update { it.copy(message = if (removed.isEmpty()) "没有未引用的资产" else "已清理 ${removed.size} 个未引用资产") }
    }

    fun setKey(providerId: String, key: String?) {
        container.setMediaKey(providerId, key)
        refreshProviders()
        _state.update { it.copy(message = if (key.isNullOrBlank()) "已清除 $providerId 的媒体 Key" else "已保存 $providerId 的媒体 Key（Keystore 加密）") }
    }

    /** 预览用：不经 UI 直接查 store（例如确认弹窗展示资产路径）。 */
    fun asset(id: String): MediaAsset? = store.asset(id)

    override fun onCleared() {
        jobsJob?.cancel(); updatesJob?.cancel(); estimateJob?.cancel()
        super.onCleared()
    }
}
