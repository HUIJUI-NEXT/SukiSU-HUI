package com.hui.agent.core.media

import com.hui.agent.core.agent.PrivacyGate
import com.hui.agent.core.agent.ToolBudget
import com.hui.agent.core.audit.AuditSink
import com.hui.agent.core.session.SessionLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** M3 · 提交的媒体请求（图像 / 视频）。 */
sealed class MediaRequest {
    abstract val kind: MediaKind
    abstract val units: Int
    abstract val hasUpload: Boolean
    abstract val prompt: String
    abstract val uploadAssetIds: List<String>

    data class Image(val request: ImageRequest, val kindOverride: MediaKind? = null) : MediaRequest() {
        override val kind: MediaKind
            get() = kindOverride ?: when {
                request.extra["mode"] == "upscale" -> MediaKind.UPSCALE
                request.referenceImages.isNotEmpty() || request.mask != null -> MediaKind.IMAGE_EDIT
                else -> MediaKind.IMAGE
            }
        override val units: Int get() = request.n.coerceAtLeast(1)
        override val hasUpload: Boolean get() = request.referenceImages.isNotEmpty() || request.mask != null
        override val prompt: String get() = request.prompt
        override val uploadAssetIds: List<String> get() = (request.referenceImages.map { it.id } + listOfNotNull(request.mask?.id)).filter { it.isNotBlank() }
    }

    data class Video(val request: VideoRequest) : MediaRequest() {
        override val kind: MediaKind get() = if (request.firstFrame != null || request.lastFrame != null) MediaKind.IMAGE_TO_VIDEO else MediaKind.VIDEO
        override val units: Int get() = request.durationSeconds.coerceAtLeast(1)
        override val hasUpload: Boolean get() = request.firstFrame != null || request.lastFrame != null || request.referenceImages.isNotEmpty()
        override val prompt: String get() = request.prompt
        override val uploadAssetIds: List<String>
            get() = (listOfNotNull(request.firstFrame?.id, request.lastFrame?.id) + request.referenceImages.map { it.id }).filter { it.isNotBlank() }
    }
}

data class MediaJobConfig(
    val maxConcurrentJobs: Int = 2,
    val pollStartMs: Long = 2_000L,
    val pollMaxMs: Long = 20_000L,
    val maxJobDurationMs: Long = 10 * 60 * 1000L,
    val staleAfterMs: Long = 24 * 3600 * 1000L,
)

data class MediaPlan(
    val request: MediaRequest,
    val kind: MediaKind,
    val providerId: String,
    val model: String,
    val capabilities: MediaCapabilities,
    val estimate: MediaEstimate,
    val verdict: MediaBudgetVerdict,
    val verdictReason: String,
)

sealed class MediaSubmitResult {
    data class Submitted(val job: MediaJob, val estimate: MediaEstimate) : MediaSubmitResult()
    data class ConfirmationRequired(val estimate: MediaEstimate, val reason: String) : MediaSubmitResult()
    data class Rejected(val reason: String) : MediaSubmitResult()
}

sealed class MediaJobUpdate {
    data class StatusChanged(val job: MediaJob) : MediaJobUpdate()
    data class Completed(val job: MediaJob, val assets: List<MediaAsset>) : MediaJobUpdate()
    data class Failed(val job: MediaJob, val error: String) : MediaJobUpdate()
    data class Cancelled(val job: MediaJob) : MediaJobUpdate()
}

/**
 * M3 · 媒体作业管理：
 *  - plan(request) 选后端 + 预算判定；submit(plan, confirmed) 三态：Submitted / ConfirmationRequired / Rejected(OUT_OF_BUDGET_MEDIA)
 *  - 提交后入队：并发上限 maxConcurrentJobs，指数退避轮询（2s→4s→8s→16s→20s…），超 maxJobDurationMs 标 EXPIRED
 *  - 下载到 workspace/media/<yyyyMM>/<sha256前12>.<ext>，校验 sha256，生成缩略图（注入的 MediaThumbnailer；无实现时 thumbnailPath=null）
 *  - 每次状态变化写 MediaStore、SessionLog（MediaJobQueued/Completed/Failed/Cancelled）、AuditStore（MediaJob/MediaBudget/MediaConfirmation）
 *  - 不把媒体字节写入 SessionLog，只写元数据与 sha256
 */
class MediaJobManager(
    private val registry: MediaProviderRegistry,
    private val router: MediaRouter,
    private val store: MediaStore,
    private val budget: MediaBudget,
    private val workspaceRoot: File,
    private val sessionLog: SessionLog? = null,
    private val audit: AuditSink? = null,
    private val privacyGate: PrivacyGate? = null,
    private val thumbnails: MediaThumbnailer = NoopThumbnailer,
    externalScope: CoroutineScope? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
    /** 可选：与 F2 的 ToolBudget 共享统计（媒体作业记为一次工具调用调用 `media_<kind>`） */
    private val toolBudget: ToolBudget? = null,
    val config: MediaJobConfig = MediaJobConfig(),
) {
    private val ownScope: CoroutineScope = externalScope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val semaphore = Semaphore(config.maxConcurrentJobs.coerceAtLeast(1))
    private val running = ConcurrentHashMap<String, Job>()
    private val stateLock = Any()
    private val terminal = setOf(MediaJobStatus.DONE, MediaJobStatus.FAILED, MediaJobStatus.CANCELLED, MediaJobStatus.EXPIRED)

    private val _jobs = MutableStateFlow(store.jobs().filter { it.workspace == workspaceRoot.absolutePath })
    val jobs: StateFlow<List<MediaJob>> = _jobs.asStateFlow()

    private val _updates = MutableSharedFlow<MediaJobUpdate>(extraBufferCapacity = 256)
    val updates: SharedFlow<MediaJobUpdate> = _updates.asSharedFlow()

    // ---- plan ---------------------------------------------------------------------------------

    fun plan(request: MediaRequest, providerId: String? = null): MediaPlan {
        val provider = router.pick(request.kind, providerId)
        val caps = provider.capabilities()
        validate(request, caps)
        val est = budget.estimate(provider.id, request.kind, caps, request.units)
        val check = budget.check(est)
        return MediaPlan(request, request.kind, provider.id, provider.id, caps, est, check.verdict, check.reason)
    }

    private fun validate(request: MediaRequest, caps: MediaCapabilities) {
        if (!caps.supports(request.kind)) {
            throw MediaException("${request.kind.name} 不被该后端支持（支持：${caps.kinds.joinToString(",") { it.name }}）", "kind_not_supported")
        }
        when (request) {
            is MediaRequest.Image -> {
                val r = request.request
                if (r.prompt.isBlank() && request.kind != MediaKind.UPSCALE) throw MediaException("prompt 不能为空", "bad_request")
                if (r.n > caps.maxBatch) throw MediaException("n=${r.n} 超过后端批量上限 ${caps.maxBatch}", "bad_request")
                parseSize(r.size)?.let { (w, h) ->
                    if (w > caps.maxImageSide || h > caps.maxImageSide) throw MediaException("尺寸 ${r.size} 超过后端上限 ${caps.maxImageSide}px", "bad_request")
                }
                if (request.kind == MediaKind.IMAGE_EDIT && r.referenceImages.isEmpty()) throw MediaException("图编辑需要参考图", "bad_request")
                if (request.kind == MediaKind.IMAGE_EDIT && r.mask != null && !caps.supportsMask) throw MediaException("该后端不支持 mask（局部重绘）", "mask_unsupported")
                if (r.referenceImages.isNotEmpty() && !caps.supportsReferenceImages) throw MediaException("该后端不支持参考图", "ref_unsupported")
                if (r.negativePrompt?.isNotBlank() == true && !caps.supportsNegativePrompt) throw MediaException("该后端不支持 negative prompt", "neg_unsupported")
                if (r.seed != null && !caps.supportsSeed) throw MediaException("该后端不支持 seed", "seed_unsupported")
            }
            is MediaRequest.Video -> {
                val r = request.request
                if (r.durationSeconds < 1) throw MediaException("durationSeconds 必须 ≥ 1", "bad_request")
                if (caps.maxDurationSeconds in 1 until r.durationSeconds) throw MediaException("时长 ${r.durationSeconds}s 超过后端上限 ${caps.maxDurationSeconds}s", "bad_request")
                if ((r.firstFrame != null || r.lastFrame != null) && !caps.supportsFirstLastFrame) throw MediaException("该后端不支持首/尾帧（图生视频）", "frames_unsupported")
                if (r.negativePrompt?.isNotBlank() == true && !caps.supportsNegativePrompt) throw MediaException("该后端不支持 negative prompt", "neg_unsupported")
                if (r.referenceImages.isNotEmpty() && !caps.supportsReferenceImages) throw MediaException("该后端不支持参考图", "ref_unsupported")
            }
        }
    }

    // ---- submit -------------------------------------------------------------------------------

    suspend fun submit(plan: MediaPlan, confirmed: Boolean = false): MediaSubmitResult {
        if (plan.verdict == MediaBudgetVerdict.DENY) {
            audit?.audit("MediaBudget", mapOf("phase" to "deny", "outcome" to "OUT_OF_BUDGET_MEDIA", "reason" to plan.verdictReason,
                "provider" to plan.providerId, "kind" to plan.kind.name, "estimateCents" to plan.estimate.costCents))
            return MediaSubmitResult.Rejected(plan.verdictReason)
        }
        if (plan.verdict == MediaBudgetVerdict.CONFIRM) {
            audit?.audit("MediaConfirmation", mapOf("provider" to plan.providerId, "kind" to plan.kind.name,
                "estimateCents" to plan.estimate.costCents, "reason" to plan.verdictReason, "approved" to confirmed))
            if (!confirmed) return MediaSubmitResult.ConfirmationRequired(plan.estimate, plan.verdictReason)
        }
        val jobId = MediaIds.jobId()
        val now = clock()
        val job = MediaJob(
            id = jobId, providerId = plan.providerId, model = plan.model, kind = plan.kind,
            status = MediaJobStatus.QUEUED, estimatedCostCents = plan.estimate.costCents,
            createdAt = now, workspace = workspaceRoot.absolutePath, requestKind = plan.request.kind.name,
            promptHash = promptHashOf(plan.request.prompt),
        )
        budget.recordGenerationStart(job)
        publish(job)
        val logFields = mapOf("jobId" to jobId, "provider" to plan.providerId, "kind" to plan.kind.name,
            "model" to plan.model, "estimatedCostCents" to plan.estimate.costCents, "promptHash" to job.promptHash)
        sessionLog?.audit("MediaJobQueued", logFields)
        audit?.audit("MediaJob", mapOf("phase" to "queued") + logFields)
        if (plan.request.hasUpload && privacyGate != null) {
            privacyGate.mediaUploadNotice(
                assetIds = plan.request.uploadAssetIds.joinToString(",").ifEmpty { "inline" },
                providerId = plan.providerId,
                bytes = 0L,
                destination = plan.providerId,
                turn = 0,
            )
        }
        val jobCoroutine = ownScope.launch(start = CoroutineStart.LAZY) { execute(job, plan) }
        running[jobId] = jobCoroutine
        jobCoroutine.invokeOnCompletion { running.remove(jobId) }
        jobCoroutine.start()
        return MediaSubmitResult.Submitted(job, plan.estimate)
    }

    // ---- execute（后台执行：submit → poll → download → finalize） -----------------------------

    private suspend fun execute(initial: MediaJob, plan: MediaPlan) {
        val provider = registry.get(plan.providerId) ?: return fail(initial, "media provider 未注册: ${plan.providerId}")
        var job = initial
        try {
            semaphore.withPermit {
                job = job.copy(status = MediaJobStatus.RUNNING, startedAt = clock(), progress = 0.05f)
                if (!publish(job)) return@withPermit

                val clientExtra = plan.request.let { req ->
                    when (req) {
                        is MediaRequest.Image -> req.request.extra + ("clientJobId" to job.id)
                        is MediaRequest.Video -> req.request.extra + ("clientJobId" to job.id)
                    }
                }
                var remote = when (val req = plan.request) {
                    is MediaRequest.Image -> provider.submitImage(req.request.copy(extra = clientExtra))
                    is MediaRequest.Video -> provider.submitVideo(req.request.copy(extra = clientExtra))
                }
                var pollDelay = config.pollStartMs.coerceAtLeast(1L)
                while (true) {
                    job = handleProviderUpdate(job, provider, remote) ?: return@withPermit
                    if (clock() - job.createdAt > config.maxJobDurationMs) {
                        markExpired(job, "超过 maxJobDurationMs=${config.maxJobDurationMs}ms 未完成")
                        return@withPermit
                    }
                    delay(pollDelay)
                    pollDelay = (pollDelay * 2).coerceAtMost(config.pollMaxMs.coerceAtLeast(pollDelay))
                    remote = try { provider.poll(job.id) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                        fail(job, "poll 失败: ${e.message ?: e.javaClass.simpleName}"); return@withPermit
                    }
                }
            }
        } catch (e: CancellationException) {
            markCancelled(job)
            throw e
        } catch (e: Exception) {
            fail(job, e.message ?: e.javaClass.simpleName)
        }
    }

    /** 提交、轮询和恢复共用同一条路径。后端 DONE 仅表示可以下载，不是本地终态。 */
    private suspend fun handleProviderUpdate(job: MediaJob, provider: MediaProvider, remote: MediaJob): MediaJob? {
        when (remote.status) {
            MediaJobStatus.FAILED -> fail(job, remote.error ?: "provider failed")
            MediaJobStatus.CANCELLED -> markCancelled(job)
            MediaJobStatus.EXPIRED -> markExpired(job, remote.error ?: "provider expired")
            MediaJobStatus.DONE -> {
                val downloading = job.copy(status = MediaJobStatus.DOWNLOADING, progress = 0.9f)
                if (!publish(downloading)) return null
                // 现有后端未返回结算金额时为 0，按已确认的预估记账。
                val cost = remote.actualCostCents.takeIf { it > 0 } ?: job.estimatedCostCents
                val assets = try {
                    downloadAssets(provider, remote, downloading, cost)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    fail(downloading, "下载失败: ${e.message ?: e.javaClass.simpleName}")
                    return null
                }
                val done = downloading.copy(status = MediaJobStatus.DONE, progress = 1f, outputs = assets,
                    completedAt = clock(), actualCostCents = cost, error = null)
                complete(done)
            }
            else -> {
                val next = job.copy(
                    status = if (remote.status == MediaJobStatus.QUEUED) MediaJobStatus.POLLING else remote.status,
                    progress = maxOf(job.progress, remote.progress.coerceIn(0f, 1f)),
                    pollUrl = remote.pollUrl ?: job.pollUrl, cancelHandle = remote.cancelHandle ?: job.cancelHandle,
                )
                return next.takeIf { publish(it) }
            }
        }
        return null
    }

    private fun complete(done: MediaJob) {
        val committed = publish(done) {
            done.outputs.forEach { store.upsertAsset(it) }
            writeWorkspaceMediaIndex()
            budget.recordMediaSpend(done)
            toolBudget?.recordTool("media_${done.kind.name.lowercase()}", clock() - (done.startedAt ?: done.createdAt), ok = true)
            sessionLog?.audit("MediaJobCompleted", mapOf(
                "jobId" to done.id, "provider" to done.providerId, "kind" to done.kind.name,
                "assets" to done.outputs.map { mapOf("id" to it.id, "sha256" to it.sha256, "bytes" to it.bytes, "mime" to it.mime, "path" to (it.localPath ?: "")) },
                "actualCostCents" to done.actualCostCents,
            ))
            audit?.audit("MediaJob", mapOf("phase" to "completed", "jobId" to done.id, "provider" to done.providerId,
                "kind" to done.kind.name, "assetCount" to done.outputs.size, "actualCostCents" to done.actualCostCents))
        }
        if (committed) _updates.tryEmit(MediaJobUpdate.Completed(done, done.outputs))
    }

    private suspend fun downloadAssets(provider: MediaProvider, remote: MediaJob, job: MediaJob, cost: Long): List<MediaAsset> {
        val mediaDir = mediaDirectory(workspaceRoot, "media")
        val tmpRoot = mediaDirectory(mediaDir, ".tmp")
        require(job.id.matches(Regex("[A-Za-z0-9_-]+")) && remote.id == job.id) { "作业 ID 无效或不匹配" }
        val tmpDir = mediaDirectory(tmpRoot, job.id)
        try {
            val downloaded = provider.download(remote, tmpDir)
            if (downloaded.isEmpty()) throw MediaException("provider 返回 0 个输出", "no_output")
            val outDir = mediaDirectory(mediaDir, yyyyMM(job.createdAt))
            return downloaded.map { finalizeAsset(it, tmpDir, outDir, job, cost) }
        } finally {
            // 先归档再清理；失败或取消也清理半成品，不跟随临时目录里的链接。
            Files.walk(tmpDir.toPath()).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }
    }

    private fun mediaDirectory(parent: File, name: String): File {
        val dir = File(parent, name)
        check(dir.mkdir() || Files.isDirectory(dir.toPath(), LinkOption.NOFOLLOW_LINKS)) { "无效的媒体目录：$name" }
        return dir
    }

    private fun fileSha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** 把下载到 tmp 的文件移动到 media/<yyyyMM>/<sha12>.<ext>，并生成缩略图。 */
    private fun finalizeAsset(a: MediaAsset, tmpDir: File, outDir: File, job: MediaJob, cost: Long): MediaAsset {
        val src = a.localPath?.let { File(it) }
        if (src == null || !Files.isRegularFile(src.toPath(), LinkOption.NOFOLLOW_LINKS) || src.length() == 0L ||
            !src.toPath().toRealPath().startsWith(tmpDir.toPath().toRealPath())) {
            throw MediaException("下载结果缺失、为空或不在作业临时目录中", "no_output")
        }
        val sha = fileSha256(src)
        if (a.sha256.isNotBlank() && !a.sha256.equals(sha, ignoreCase = true)) throw MediaException("SHA256 不匹配", "sha_mismatch")
        val name = sha.take(12)
        val dest = File(outDir, "$name.${extForMime(a.mime)}")
        try {
            Files.move(src.toPath(), dest.toPath())
        } catch (_: FileAlreadyExistsException) {
            // 仅复用内容完全相同的普通文件，不能信任文件名前 12 位。
            check(Files.isRegularFile(dest.toPath(), LinkOption.NOFOLLOW_LINKS) && fileSha256(dest) == sha) { "媒体文件内容冲突：${dest.name}" }
        }
        val thumb = File(outDir, "$name.thumb.png")
        val thumbOk = !Files.isSymbolicLink(thumb.toPath()) && (thumb.isFile || runCatching { thumbnails.makeThumbnail(dest, thumb, 256) }.getOrDefault(false))
        return a.copy(
            localPath = dest.absolutePath,
            remoteUrl = a.remoteUrl?.takeUnless { it.startsWith("b64:") },
            sha256 = sha,
            bytes = dest.length(),
            thumbnailPath = if (thumbOk && thumb.isFile) thumb.absolutePath else null,
            promptHash = a.promptHash.ifBlank { job.promptHash ?: "" },
            meta = a.meta + mapOf("jobId" to job.id, "costCents" to cost.toString(),
                "providerId" to job.providerId, "model" to job.model),
        )
    }

    private fun fail(job: MediaJob, error: String) {
        val now = clock()
        val failed = job.copy(status = MediaJobStatus.FAILED, error = error, completedAt = now)
        val committed = publish(failed) {
            toolBudget?.recordTool("media_${job.kind.name.lowercase()}", now - (job.startedAt ?: job.createdAt), ok = false)
            sessionLog?.audit("MediaJobFailed", mapOf("jobId" to failed.id, "provider" to failed.providerId,
                "kind" to failed.kind.name, "error" to error.take(400)))
            audit?.audit("MediaJob", mapOf("phase" to "failed", "jobId" to failed.id, "provider" to failed.providerId,
                "kind" to failed.kind.name, "error" to error.take(400)))
        }
        if (committed) _updates.tryEmit(MediaJobUpdate.Failed(failed, error))
    }

    private fun markCancelled(job: MediaJob): Boolean {
        val c = job.copy(status = MediaJobStatus.CANCELLED, completedAt = clock())
        val committed = publish(c) {
            sessionLog?.audit("MediaJobCancelled", mapOf("jobId" to c.id, "provider" to c.providerId, "kind" to c.kind.name))
            audit?.audit("MediaJob", mapOf("phase" to "cancelled", "jobId" to c.id, "provider" to c.providerId))
        }
        if (committed) _updates.tryEmit(MediaJobUpdate.Cancelled(c))
        return committed
    }

    private fun markExpired(job: MediaJob, reason: String) {
        val now = clock()
        val e = job.copy(status = MediaJobStatus.EXPIRED, error = reason, completedAt = now)
        val committed = publish(e) {
            sessionLog?.audit("MediaJobFailed", mapOf("jobId" to e.id, "provider" to e.providerId, "kind" to e.kind.name, "error" to "EXPIRED: $reason"))
            audit?.audit("MediaJob", mapOf("phase" to "expired", "jobId" to e.id, "reason" to reason.take(200)))
        }
        if (committed) _updates.tryEmit(MediaJobUpdate.Failed(e, "EXPIRED: $reason"))
    }

    // ---- cancel / await / recover -------------------------------------------------------------

    /** 取消进行中的作业：调 provider.cancel 或取消本地协程；不删除已有资产。返回是否找到并取消了一个活跃作业。 */
    suspend fun cancel(jobId: String): Boolean {
        val job = _jobs.value.firstOrNull { it.id == jobId } ?: store.job(jobId) ?: return false
        if (job.status.isTerminal()) return false
        val provider = registry.get(job.providerId)
        val remote = runCatching { provider?.cancel(jobId) ?: false }.getOrDefault(false)
        if (!markCancelled(job)) return false
        running.remove(jobId)?.cancel()
        audit?.audit("MediaJob", mapOf("phase" to "cancel_requested", "jobId" to jobId, "remoteCancelled" to remote))
        return true
    }

    /** 等待作业到达终态（测试与工具用）；超时返回当前快照。 */
    suspend fun awaitJob(jobId: String, timeoutMs: Long = 120_000L): MediaJob {
        val current = _jobs.value.firstOrNull { it.id == jobId }
        if (current != null && current.status in terminal) return current
        val result = withTimeoutOrNull(timeoutMs) {
            _jobs.map { list -> list.firstOrNull { it.id == jobId } }.first { it != null && it.status in terminal }
        }
        return result ?: _jobs.value.firstOrNull { it.id == jobId }
            ?: MediaJob(id = jobId, providerId = "", model = "", kind = MediaKind.IMAGE, status = MediaJobStatus.FAILED,
                error = "job not found: $jobId", createdAt = clock())
    }

    /**
     * App 重启后的恢复：
     *  - 未完成且超过 staleAfterMs(24h) → EXPIRED
     *  - 未完成且不超时 → 尝试 provider.poll(id)（无状态 provider 可恢复则继续；否则明确标 FAILED 并给原因）
     */
    suspend fun recover(): Int {
        val now = clock()
        val stale = store.jobs().filter { it.workspace == workspaceRoot.absolutePath && it.status !in terminal && !running.containsKey(it.id) }
        var touched = 0
        for (j in stale) {
            if (now - j.createdAt > config.staleAfterMs) {
                markExpired(j, "超过 ${config.staleAfterMs}ms 未完成（重启恢复）")
                touched++
                continue
            }
            val provider = registry.get(j.providerId)
            if (provider == null) { fail(j, "恢复失败：provider ${j.providerId} 未注册"); touched++; continue }
            try {
                semaphore.withPermit { handleProviderUpdate(j, provider, provider.poll(j.id)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(j, "恢复失败：${e.message ?: e.javaClass.simpleName}，请重新提交")
            }
            touched++
        }
        return touched
    }

    /** 关闭内部 scope（App 级 manager 在进程结束/项目切换时调用）。 */
    fun close() {
        running.values.forEach { it.cancel() }
        if (ownScope.coroutineContext[Job] != null) ownScope.cancel()
    }

    // ---- internals ----------------------------------------------------------------------------

    /** 终态只提交一次，先完成计费、索引与日志，再唤醒 awaitJob 和 UI。 */
    private fun publish(job: MediaJob, beforePublish: () -> Unit = {}): Boolean = synchronized(stateLock) {
        if (store.job(job.id)?.status?.isTerminal() == true) return@synchronized false
        beforePublish()
        store.upsertJob(job)
        _jobs.update { list -> if (list.any { it.id == job.id }) list.map { if (it.id == job.id) job else it } else list + job }
        _updates.tryEmit(MediaJobUpdate.StatusChanged(job))
        true
    }

    /** 写 workspace/media/index.json：本工作区所有资产的元数据索引（CheckpointManager 会把它纳入快照）。 */
    private fun writeWorkspaceMediaIndex() {
        val mediaDir = File(workspaceRoot, "media").apply { mkdirs() }
        val prefix = mediaDir.absolutePath + File.separator
        val entries = store.assets().filter { it.localPath?.startsWith(prefix) == true }
        val arr = JsonArray(entries.map { a ->
            buildJsonObject {
                put("assetId", a.id); put("sha256", a.sha256); put("kind", a.kind.name.lowercase())
                put("relPath", (a.localPath ?: "").removePrefix(prefix).replace(File.separatorChar, '/')); put("bytes", a.bytes); put("mime", a.mime)
                put("providerId", a.providerId); put("model", a.model); put("createdAt", a.createdAt)
                put("costCents", a.meta["costCents"] ?: "0")
            }
        })
        val index = File(mediaDir, "index.json")
        check(!Files.isSymbolicLink(index.toPath())) { "媒体索引不能是符号链接" }
        index.writeText(arr.toString())
    }

    private fun yyyyMM(ms: Long): String = SimpleDateFormat("yyyyMM", Locale.US).format(Date(if (ms > 0) ms else System.currentTimeMillis()))

}
