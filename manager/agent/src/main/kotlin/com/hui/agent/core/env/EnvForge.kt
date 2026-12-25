package com.hui.agent.core.env

import com.hui.agent.core.audit.AuditSink
import com.hui.agent.core.permission.ShellExecutor
import com.hui.agent.core.permission.ShellOutput
import com.hui.agent.core.workspace.RootfsManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

enum class EnvStage {
    IDLE, CHECKING, NEED_SPACE, DOWNLOADING_ROOTFS, VERIFYING_ROOTFS, EXTRACTING_ROOTFS,
    INSTALLING_PROOT, INSTALLING_TOOLS, VERIFYING, DONE, FAILED, CANCELLED, OFFLINE_DEGRADED, NO_SHELL
}

data class EnvToolState(
    val id: String,
    val required: Boolean,
    val installed: Boolean,
    val version: String? = null,
    val error: String? = null,
)

data class EnvProgress(
    val stage: EnvStage = EnvStage.IDLE,
    val profile: EnvProfile? = null,
    val stepIndex: Int = 0,
    val stepCount: Int = 0,
    val stepLabel: String = "",
    val bytes: Long = 0L,
    val totalBytes: Long = 0L,
    val message: String? = null,
    val error: String? = null,
    val canRetry: Boolean = false,
    val freeBytes: Long = 0L,
    val requiredBytes: Long = 0L,
    val tools: List<EnvToolState> = emptyList(),
    val log: List<String> = emptyList(),
) {
    val fraction: Float get() = if (totalBytes > 0) (bytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    val running: Boolean get() = stage in setOf(
        EnvStage.CHECKING, EnvStage.DOWNLOADING_ROOTFS, EnvStage.VERIFYING_ROOTFS, EnvStage.EXTRACTING_ROOTFS,
        EnvStage.INSTALLING_PROOT, EnvStage.INSTALLING_TOOLS, EnvStage.VERIFYING,
    )
}

data class EnvCheck(
    val profile: EnvProfile,
    val arch: String,
    val rootfsReady: Boolean,
    val rootfsPath: String,
    val prootReady: Boolean,
    val prootVersion: String?,
    val tools: List<EnvToolState>,
    val allRequiredOk: Boolean,
    val missingRequired: List<String>,
    val freeBytes: Long,
    val shellAvailable: Boolean = true,
)

data class EnvState(
    val profile: EnvProfile,
    val arch: String,
    val prootVersion: String?,
    val tools: Map<String, String>,
    val allRequiredOk: Boolean,
    val updatedAt: Long,
)

/**
 * EnvForge · 一键安装状态机：rootfs（断点续传下载 → SHA256 → tar 解压）→ proot（Termux deb 解包 + wrapper，或单文件二进制）
 * → 工具链（apk add 逐个安装 + verify）→ 全量验证。
 *
 * 约束：
 *  - 已装好的步骤跳过（rootfs.isReady() / proot --version 可执行 / 每个工具 verify 通过）
 *  - 下载用 .part 文件续传；SHA256 不匹配删除重下
 *  - 空间不足 → NEED_SPACE；无网络 → OFFLINE_DEGRADED（已装部分可用）
 *  - 需要 shell（Shizuku）；不可用 → NO_SHELL 并给可读原因
 *  - 失败可重试：再次调用 install() 从断点继续
 */
class EnvForge(
    private val linuxDir: File,
    private val shell: ShellExecutor,
    private val rootfs: RootfsManager,
    private val downloader: EnvDownloader = HttpEnvDownloader(),
    private val freeSpaceBytes: () -> Long = { Long.MAX_VALUE },
    private val networkAvailable: () -> Boolean = { true },
    private val audit: AuditSink? = null,
    private val stateFile: File = File(linuxDir, "env-state.json"),
    val arch: String = "aarch64",
) {
    private val _progress = MutableStateFlow(EnvProgress())
    val progress: StateFlow<EnvProgress> = _progress.asStateFlow()

    private val mutex = Mutex()
    private val cancelRequested = AtomicBoolean(false)
    private val logLines = ArrayList<String>()

    private fun rootfsDir(): File = File(rootfs.rootfsPath())
    private fun prootFile(): File = rootfs.prootBinary
    private fun downloadsDir(): File = File(linuxDir, "downloads").apply { mkdirs() }
    private fun markerFile(): File = File(rootfsDir(), ".hui-rootfs-ready")

    fun cancel() { cancelRequested.set(true) }

    fun reset() { _progress.value = EnvProgress() }

    private fun setP(block: (EnvProgress) -> EnvProgress) { _progress.value = block(_progress.value) }

    private fun log(line: String) {
        synchronized(logLines) { if (logLines.size >= 300) logLines.removeAt(0); logLines.add(line) }
        setP { it.copy(log = synchronized(logLines) { logLines.toList() }) }
    }

    private fun fail(stage: EnvStage, msg: String, canRetry: Boolean = true) {
        log("✗ $msg")
        setP { it.copy(stage = stage, error = msg, message = msg, canRetry = canRetry) }
        audit?.audit("EnvInstall", mapOf("phase" to "failed", "stage" to stage.name, "error" to msg.take(300), "profile" to (_progress.value.profile?.name ?: "")))
    }

    // ---- check ------------------------------------------------------------------------------

    private fun prootVersion(out: ShellOutput): String? {
        if (!out.ok) return null
        val text = out.text().trim()
        return text.lineSequence().map { it.trim() }.firstOrNull { it.contains("proot", true) }
            ?: text.takeIf { it.isNotEmpty() }?.take(60)
    }

    suspend fun check(manifest: EnvManifest): EnvCheck = withContext(Dispatchers.IO) {
        val m = manifest.forArch(arch)
        val rootfsReady = rootfs.isReady()
        val pf = prootFile()
        val prootExec = pf.isFile && pf.canExecute()
        val version = if (prootExec && shell.available) prootVersion(shell.exec("${q(pf.absolutePath)} --version", 15_000)) else null
        val tools = m.tools.map { t -> verifyTool(m, t, rootfsReady) }
        val missing = tools.filter { it.required && !it.installed }.map { it.id }
        EnvCheck(
            profile = m.profile, arch = arch, rootfsReady = rootfsReady, rootfsPath = rootfsDir().absolutePath,
            prootReady = version != null, prootVersion = version, tools = tools,
            allRequiredOk = rootfsReady && (m.proot == null || version != null) && missing.isEmpty(),
            missingRequired = missing, freeBytes = freeSpaceBytes(), shellAvailable = shell.available,
        )
    }

    private suspend fun verifyTool(m: EnvManifest, tool: EnvToolSpec, rootfsReady: Boolean): EnvToolState {
        if (!rootfsReady) return EnvToolState(tool.id, tool.required, false, null, "rootfs 未就绪")
        if (!shell.available) return EnvToolState(tool.id, tool.required, false, null, "shell 不可用：${shell.unavailableReason ?: "Shizuku 未授权"}")
        val out = runInRootfs(m, tool.verify, 20_000)
        if (!out.ok) {
            val msg = out.text().trim().lineSequence().firstOrNull { it.isNotBlank() }?.take(120) ?: "exit ${out.exitCode}"
            return EnvToolState(tool.id, tool.required, false, null, msg)
        }
        val text = out.text().trim()
        val first = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: ""
        val ok = if (tool.expectedPrefix.isBlank()) first.isNotEmpty() else (first.startsWith(tool.expectedPrefix) || text.contains(tool.expectedPrefix))
        return if (ok) EnvToolState(tool.id, tool.required, true, first.take(80), null)
        else EnvToolState(tool.id, tool.required, false, first.take(80), "版本前缀不匹配（期望 ${tool.expectedPrefix}）")
    }

    // ---- install ----------------------------------------------------------------------------

    suspend fun install(manifest: EnvManifest): Boolean = mutex.withLock {
        if (_progress.value.running) return@withLock false
        cancelRequested.set(false)
        synchronized(logLines) { logLines.clear() }
        val m = manifest.forArch(arch)
        _progress.value = EnvProgress(stage = EnvStage.CHECKING, profile = m.profile, stepLabel = "检测现有环境", tools = emptyList())
        audit?.audit("EnvInstall", mapOf("phase" to "start", "profile" to m.profile.name, "arch" to arch))

        try {
            log("开始安装：${m.profile.label}（arch=$arch，约 ${m.profile.approxMb}MB）")
            if (!shell.available) {
                val reason = shell.unavailableReason?.takeIf { it.isNotBlank() } ?: "Shizuku 未运行或未授权"
                fail(EnvStage.NO_SHELL, "$reason。请到「权限」页检查 Shizuku 的运行和授权状态（无需 Root）。")
                return@withLock false
            }
            val pre = check(m)
            setP { it.copy(tools = pre.tools) }
            log("预检：rootfs=${if (pre.rootfsReady) "就绪" else "缺失"} proot=${pre.prootVersion ?: if (pre.prootReady) "存在" else "缺失"} 工具=${pre.tools.count { it.installed }}/${pre.tools.size}")

            // 步骤列表（用于进度显示）
            val steps = ArrayList<String>()
            if (!pre.rootfsReady) { steps += "下载 rootfs"; steps += "校验 SHA256"; steps += "解压 rootfs" }
            if (m.proot != null && !pre.prootReady) steps += "安装 proot"
            pre.tools.filter { !it.installed }.forEach { steps += "安装 ${it.id}" }
            steps += "验证环境"
            setP { it.copy(stepCount = steps.size, stepIndex = 0, stepLabel = steps.first()) }

            // 空间检查
            var required = 0L
            if (!pre.rootfsReady) required += m.rootfs.sizeBytes + m.estimatedInstallBytes
            if (m.proot != null && !pre.prootReady) required += m.proot.downloadBytes()
            if (required > 0 && (m.proot != null && !pre.prootReady || !pre.rootfsReady)) required += SPACE_MARGIN_BYTES
            val free = freeSpaceBytes()
            setP { it.copy(freeBytes = free, requiredBytes = required) }
            if (required > 0 && free < required) {
                fail(EnvStage.NEED_SPACE, "空间不足：需要约 ${mb(required)} MB，可用 ${mb(free)} MB。请清理存储后点「重试」。")
                return@withLock false
            }

            // 无网络降级
            val needsNetwork = steps.any { it != "验证环境" } && (pre.tools.any { !it.installed } || !pre.rootfsReady || (m.proot != null && !pre.prootReady))
            if (!networkAvailable() && needsNetwork) {
                val missing = ArrayList<String>()
                if (!pre.rootfsReady) missing += "rootfs"
                if (m.proot != null && !pre.prootReady) missing += "proot"
                missing += pre.missingRequired
                fail(EnvStage.OFFLINE_DEGRADED, "当前无网络：无法下载/安装 ${missing.joinToString(" / ")}。已装部分可继续使用，联网后点「重试」继续。")
                return@withLock false
            }

            var idx = 0
            fun next() { idx++; setP { it.copy(stepIndex = idx, stepLabel = steps.getOrElse(idx) { steps.last() }) } }
            fun cancelled(): Boolean {
                if (cancelRequested.get()) {
                    setP { it.copy(stage = EnvStage.CANCELLED, message = "已取消：已下载/已安装部分保留，可稍后继续。", canRetry = true) }
                    audit?.audit("EnvInstall", mapOf("phase" to "cancelled", "step" to idx))
                    return true
                }
                return false
            }

            // 1) rootfs
            if (!pre.rootfsReady) {
                if (!installRootfs(m, idx)) return@withLock false
                if (cancelled()) return@withLock false
                idx += 3
                setP { it.copy(stepIndex = idx, stepLabel = steps.getOrElse(idx) { steps.last() }) }
            }

            // 2) proot
            if (m.proot != null && !pre.prootReady) {
                if (!installProot(m, steps[idx])) return@withLock false
                if (cancelled()) return@withLock false
                next()
            } else if (m.proot == null) {
                log("未配置 proot：终端将使用 PATH 降级模式")
            } else {
                log("proot 已就绪（${pre.prootVersion ?: "跳过"}），跳过下载")
            }

            // 3) 工具
            val apkReady = prepareApkConfig(m)
            if (!apkReady) { fail(EnvStage.FAILED, "无法写入 rootfs 的 /etc/apk/repositories（rootfs 目录不可写）"); return@withLock false }

            var toolsState = _progress.value.tools.associateBy { it.id }.toMutableMap()
            for (t in m.tools) {
                if (cancelled()) return@withLock false
                val existing = toolsState[t.id]
                if (existing?.installed == true) { log("${t.id} 已安装（${existing.version ?: ""}），跳过"); continue }
                val label = "安装 ${t.id}"
                setP { it.copy(stage = EnvStage.INSTALLING_TOOLS, stepLabel = label, stepIndex = idx) }
                val state = installTool(m, t)
                toolsState[t.id] = state
                setP { it.copy(tools = m.tools.map { toolsState[it.id] ?: EnvToolState(it.id, it.required, false) }) }
                if (state.installed) log("✓ ${t.id} ${state.version ?: ""}") else log("✗ ${t.id} 失败：${state.error ?: "unknown"}")
                next()
            }

            // 4) 验证
            setP { it.copy(stage = EnvStage.VERIFYING, stepLabel = "验证环境") }
            val final = check(m)
            setP { it.copy(tools = final.tools, freeBytes = final.freeBytes) }
            if (final.allRequiredOk) {
                saveState(m, final)
                setP {
                    it.copy(stage = EnvStage.DONE, stepIndex = steps.size, stepLabel = "完成", message = "环境已就绪：终端 / 编码 Agent / TestRunner 可用。",
                        error = null, canRetry = false, bytes = it.totalBytes, totalBytes = it.totalBytes)
                }
                audit?.audit("EnvInstall", mapOf("phase" to "done", "profile" to m.profile.name, "arch" to arch,
                    "proot" to (final.prootVersion ?: ""), "tools" to final.tools.count { it.installed }))
                return@withLock true
            } else {
                val missing = ArrayList<String>()
                if (!final.rootfsReady) missing += "rootfs"
                if (m.proot != null && !final.prootReady) missing += "proot"
                missing += final.missingRequired
                val detail = final.tools.filter { !it.installed && it.required }.joinToString("; ") { "${it.id}: ${it.error ?: "缺失"}" }
                fail(EnvStage.FAILED, "验证未通过：缺少 ${missing.joinToString(", ")}${if (detail.isNotBlank()) "（$detail）" else ""}。可点「重试」继续（已装部分不会重下）。")
                return@withLock false
            }
        } catch (e: CancellationException) {
            setP { it.copy(stage = EnvStage.CANCELLED, message = "已取消：已下载/已安装部分保留，可稍后继续。", canRetry = true) }
            audit?.audit("EnvInstall", mapOf("phase" to "cancelled", "profile" to m.profile.name))
            return@withLock false
        } catch (e: Exception) {
            fail(EnvStage.FAILED, "安装异常：${e.message ?: e.javaClass.simpleName}")
            return@withLock false
        }
    }

    // ---- rootfs ------------------------------------------------------------------------------

    private suspend fun installRootfs(m: EnvManifest, baseStep: Int): Boolean {
        val r = m.rootfs
        val archive = File(downloadsDir(), "rootfs-${r.flavor}-$arch-${r.archiveName}")
        val part = File(archive.absolutePath + ".part")

        // 已经下完（archive 存在且长度>0）→ 直接校验；否则断点续传下载
        val needDownload = !(archive.isFile && archive.length() > 0L)
        if (needDownload) {
            setP { it.copy(stage = EnvStage.DOWNLOADING_ROOTFS, stepLabel = "下载 rootfs", stepIndex = baseStep, bytes = if (part.isFile) part.length() else 0L, totalBytes = r.sizeBytes, message = "下载 ${r.flavor}（${mb(r.sizeBytes)} MB，支持断点续传）…") }
            log("下载 ${r.url}")
            val outcome = withContext(Dispatchers.IO) {
                downloader.download(r.url, part, { done, total ->
                    setP { p ->
                        val t = if (total > 0) total else r.sizeBytes
                        p.copy(bytes = done, totalBytes = t, stepLabel = "下载 rootfs ${ResumePlanner.percent(done, t)}%")
                    }
                })
            }
            when (outcome) {
                is DownloadOutcome.Failure -> { fail(EnvStage.FAILED, "下载 rootfs 失败：${outcome.message}（已下载 ${mb(if (part.isFile) part.length() else 0L)} MB 已保留，可重试续传）"); return false }
                is DownloadOutcome.Success -> {
                    if (archive.exists()) archive.delete()
                    if (!part.renameTo(archive)) { fail(EnvStage.FAILED, "无法保存 rootfs 归档文件"); return false }
                    log("下载完成：${mb(archive.length())} MB（续传=${outcome.resumed}）")
                }
            }
        } else log("已有 rootfs 归档缓存，跳过下载")

        // verify
        setP { it.copy(stage = EnvStage.VERIFYING_ROOTFS, stepLabel = "校验 SHA256", stepIndex = baseStep + 1, bytes = 0, totalBytes = 0, message = "校验 SHA256…") }
        val expected = resolveSha(r.sha256, r.sha256Url)
        if (expected.isNullOrBlank()) { fail(EnvStage.FAILED, "rootfs 缺少 SHA256 校验值（manifest 未提供 sha256/sha256Url），拒绝安装未经校验的 rootfs"); return false }
        val actual = withContext(Dispatchers.IO) { sha256Of(archive) }
        if (!actual.equals(expected, ignoreCase = true)) {
            withContext(Dispatchers.IO) { archive.delete() }
            fail(EnvStage.FAILED, "rootfs SHA256 不匹配：期望 ${expected.take(16)}… 实际 ${actual.take(16)}…（已删除损坏文件，重试会重新下载）")
            return false
        }
        log("SHA256 校验通过：${actual.take(16)}…")

        // extract (via shell: tar 解压到 tmp，再由 shell mv 到最终 rootfs 目录并写 marker)
        setP { it.copy(stage = EnvStage.EXTRACTING_ROOTFS, stepLabel = "解压 rootfs", stepIndex = baseStep + 2, message = "解压 rootfs…") }
        val tmp = File(linuxDir, "rootfs.tmp")
        val root = rootfsDir()
        val q: (String) -> String = { EnvForge.q(it) }
        shell.exec("rm -rf ${q(tmp.absolutePath)} ${q(root.absolutePath)}", 60_000)
        shell.exec("mkdir -p ${q(tmp.absolutePath)}", 30_000)
        val out = shell.exec("tar -xzf ${q(archive.absolutePath)} -C ${q(tmp.absolutePath)}", 600_000)
        if (!out.ok) {
            shell.exec("rm -rf ${q(tmp.absolutePath)}", 30_000)
            fail(EnvStage.FAILED, "解压 rootfs 失败：${out.stderr.ifBlank { out.stdout }.ifBlank { "exit ${out.exitCode}" }.take(200)}")
            return false
        }
        val mv = shell.exec("mv ${q(tmp.absolutePath)} ${q(root.absolutePath)}", 60_000)
        if (!mv.ok || !root.isDirectory) {
            fail(EnvStage.FAILED, "无法就位 rootfs 目录：${mv.stderr.ifBlank { "exit ${mv.exitCode}" }.take(160)}")
            return false
        }
        shell.exec("printf %s ${q(expected)} > ${q(markerFile().absolutePath)}", 20_000)
        rootfs.refresh()
        log("rootfs 已就绪：${root.absolutePath}")
        audit?.audit("EnvInstall", mapOf("phase" to "rootfs", "profile" to m.profile.name, "arch" to arch, "sha256" to expected.take(16)))
        runCatching { archive.delete() }
        // 解压成功的临时标记（便于外部观察）
        runCatching { markerFile().setLastModified(System.currentTimeMillis()) }
        return true
    }

    // ---- proot --------------------------------------------------------------------------------

    private suspend fun installProot(m: EnvManifest, label: String): Boolean {
        val spec = m.proot ?: return true
        val dest = prootFile()
        val q: (String) -> String = { EnvForge.q(it) }
        setP { it.copy(stage = EnvStage.INSTALLING_PROOT, stepLabel = label, message = "安装 proot（${if (spec.isDeb) "termux-deb" else "binary"}）…") }

        if (spec.isDeb) {
            val prootRoot = File(linuxDir, spec.installDir)
            if (prootRoot.exists()) shell.exec("rm -rf ${q(prootRoot.absolutePath)}", 30_000)
            prootRoot.mkdirs()
            for (pkg in spec.packages) {
                val deb = File(downloadsDir(), pkg.name.ifBlank { "pkg-${pkg.url.hashCode()}.deb" })
                val part = File(deb.absolutePath + ".part")
                if (!(deb.isFile && deb.length() > 0L && (pkg.sha256.isBlank() || sha256Of(deb).equals(pkg.sha256, true)))) {
                    setP { it.copy(message = "下载 ${pkg.name}…") }
                    log("下载 ${pkg.url}")
                    val outcome = withContext(Dispatchers.IO) {
                        downloader.download(pkg.url, part, { done, total -> setP { p -> p.copy(bytes = done, totalBytes = if (total > 0) total else pkg.sizeBytes) } })
                    }
                    if (outcome is DownloadOutcome.Failure) { fail(EnvStage.FAILED, "下载 ${pkg.name} 失败：${outcome.message}"); return false }
                    if (deb.exists()) deb.delete()
                    if (!part.renameTo(deb)) { fail(EnvStage.FAILED, "无法保存 ${pkg.name}"); return false }
                }
                if (pkg.sha256.isNotBlank()) {
                    val actual = withContext(Dispatchers.IO) { sha256Of(deb) }
                    if (!actual.equals(pkg.sha256, ignoreCase = true)) {
                        withContext(Dispatchers.IO) { deb.delete() }
                        fail(EnvStage.FAILED, "${pkg.name} SHA256 不匹配（期望 ${pkg.sha256.take(12)}… 实际 ${actual.take(12)}…）")
                        return false
                    }
                }
                val res = withContext(Dispatchers.IO) { DebExtractor.extract(deb, spec.prefix, prootRoot) }
                if (!res.ok) { fail(EnvStage.FAILED, "解压 ${pkg.name} 失败：${res.error}"); return false }
                log("解压 ${pkg.name}：${res.extracted.size} 个文件（跳过 ${res.skipped}，拒绝 ${res.rejected}）")
                runCatching { deb.delete() }
            }
            val realBin = File(prootRoot, "bin/${spec.executableName}")
            if (!realBin.isFile) { fail(EnvStage.FAILED, "proot 包中没有 bin/${spec.executableName}"); return false }
            realBin.setExecutable(true, false)
            val loader = File(prootRoot, "libexec/proot/loader")
            if (loader.isFile) loader.setExecutable(true, false)
            File(linuxDir, "tmp").mkdirs()
            // 包装器的解释器是 Android /system/bin/sh，脚本内的路径始终使用 POSIX 分隔符。
            fun scriptPath(file: File) = q(file.absoluteFile.invariantSeparatorsPath)
            val script = buildString {
                append("#!/system/bin/sh\n")
                append("# HUI EnvForge proot wrapper（自动生成，请勿手改）\n")
                if (loader.isFile) append("export PROOT_LOADER=").append(scriptPath(loader)).append('\n')
                append("export PROOT_TMP_DIR=").append(scriptPath(File(linuxDir, "tmp"))).append('\n')
                append("export LD_LIBRARY_PATH=").append(scriptPath(File(prootRoot, "lib"))).append('\n')
                append("exec ").append(scriptPath(realBin)).append(" \"${'$'}@\"\n")
            }
            dest.writeText(script)
            dest.setExecutable(true, false)
            log("已写入 proot wrapper：${dest.absolutePath} → ${realBin.absolutePath}")
        } else {
            val part = File(dest.absolutePath + ".part")
            if (!(dest.isFile && dest.length() > 0L && (spec.sha256.isBlank() || sha256Of(dest).equals(spec.sha256, true)))) {
                val outcome = withContext(Dispatchers.IO) {
                    downloader.download(spec.url, part, { done, total -> setP { p -> p.copy(bytes = done, totalBytes = if (total > 0) total else spec.sizeBytes) } })
                }
                if (outcome is DownloadOutcome.Failure) { fail(EnvStage.FAILED, "下载 proot 失败：${outcome.message}"); return false }
                if (dest.exists()) dest.delete()
                if (!part.renameTo(dest)) { fail(EnvStage.FAILED, "无法保存 proot 二进制"); return false }
            }
            val expected = resolveSha(spec.sha256, spec.sha256Url)
            if (!expected.isNullOrBlank()) {
                val actual = withContext(Dispatchers.IO) { sha256Of(dest) }
                if (!actual.equals(expected, ignoreCase = true)) {
                    withContext(Dispatchers.IO) { dest.delete() }
                    fail(EnvStage.FAILED, "proot SHA256 不匹配（期望 ${expected.take(12)}… 实际 ${actual.take(12)}…）")
                    return false
                }
            }
            dest.setExecutable(true, false)
        }

        // verify: proot --version
        val v = shell.exec("${q(dest.absolutePath)} --version", 15_000)
        val ver = prootVersion(v)
        if (ver == null) {
            fail(EnvStage.FAILED, "proot 安装后验证失败：${v.stderr.ifBlank { v.stdout }.trim().take(160).ifEmpty { "exit ${v.exitCode}" }}（可重试；若设备 SELinux 禁止在应用目录执行 ELF，需改用 /data/local/tmp）")
            return false
        }
        log("✓ proot：$ver")
        audit?.audit("EnvInstall", mapOf("phase" to "proot", "version" to ver, "mode" to spec.install))
        return true
    }

    // ---- tools --------------------------------------------------------------------------------

    /** 写 /etc/apk/repositories 与 /etc/resolv.conf（都经由 shell 写入，避免 app 进程无权限写 shell 拥有的 rootfs 目录）。 */
    private suspend fun prepareApkConfig(m: EnvManifest): Boolean {
        val root = rootfsDir()
        if (!root.isDirectory) return false
        val q: (String) -> String = { EnvForge.q(it) }
        val apkDir = File(root, "etc/apk")
        val repos = File(apkDir, "repositories")
        val r0 = shell.exec("mkdir -p ${q(apkDir.absolutePath)}", 20_000)
        if (!r0.ok) return false
        val r1 = shell.exec("printf '%s\\n' ${q(m.mirrors.apk)} ${q(m.mirrors.community)} > ${q(repos.absolutePath)}", 20_000)
        if (!r1.ok) return false
        val dns = m.dns.ifEmpty { listOf("1.1.1.1", "8.8.8.8") }
        val resolv = File(root, "etc/resolv.conf")
        shell.exec("printf '%s\\n' " + dns.joinToString(" ") { q("nameserver $it") } + " > ${q(resolv.absolutePath)}", 20_000)
        return true
    }

    private suspend fun installTool(m: EnvManifest, t: EnvToolSpec): EnvToolState {
        val cmd = "apk " + t.args.joinToString(" ")
        setP { it.copy(message = "$ $cmd") }
        log("$ $cmd")
        val out = runInRootfs(m, cmd, 600_000)
        if (!out.ok) {
            val lines = out.text().trim().lines().filter { it.isNotBlank() }
            val msg = lines.takeLast(2).joinToString(" ").take(180)
            return EnvToolState(t.id, t.required, false, null, "apk 安装失败：${msg.ifEmpty { "exit ${out.exitCode}" }}")
        }
        var v = verifyTool(m, t, rootfsReady = true)
        if (!v.installed) {
            log("${t.id} 首次验证未通过（${v.error ?: "unknown"}），重试一次安装")
            val retry = runInRootfs(m, cmd, 600_000)
            if (retry.ok) v = verifyTool(m, t, true)
        }
        return v
    }

    /** 在 rootfs 内执行命令：优先 proot 包装器（可绑定 /dev /proc /sys）；无 proot 时降级 PATH 前置。 */
    private suspend fun runInRootfs(m: EnvManifest, cmd: String, timeoutMs: Long): ShellOutput {
        val root = rootfsDir()
        val pf = prootFile()
        val q: (String) -> String = { EnvForge.q(it) }
        val full = if (pf.isFile && pf.canExecute()) {
            "${q(pf.absolutePath)} -0 -r ${q(root.absolutePath)} -b /dev -b /proc -b /sys -w / /bin/sh -c ${q(cmd)}"
        } else {
            "PATH=${q(root.absolutePath + "/usr/bin:" + root.absolutePath + "/bin")}:\$PATH " +
                "LD_LIBRARY_PATH=${q(root.absolutePath + "/lib:" + root.absolutePath + "/usr/lib")} sh -c ${q(cmd)}"
        }
        return shell.exec(full, timeoutMs)
    }

    // ---- state --------------------------------------------------------------------------------

    fun cachedReady(): Boolean {
        val st = loadState() ?: return false
        return st.allRequiredOk && rootfs.isReady()
    }

    fun loadState(): EnvState? {
        if (!stateFile.isFile) return null
        return runCatching {
            val o = Json.parseToJsonElement(stateFile.readText()).jsonObject
            val prof = EnvProfile.values().firstOrNull { it.name == o["profile"]?.jsonPrimitive?.contentOrNull } ?: return null
            val toolsObj = o["tools"] as? JsonObject
            val tools = LinkedHashMap<String, String>()
            if (toolsObj != null) for ((k, v) in toolsObj) tools[k] = (v as? JsonPrimitive)?.contentOrNull ?: ""
            EnvState(
                profile = prof,
                arch = o["arch"]?.jsonPrimitive?.contentOrNull ?: "aarch64",
                prootVersion = o["prootVersion"]?.jsonPrimitive?.contentOrNull,
                tools = tools,
                allRequiredOk = o["allRequiredOk"]?.jsonPrimitive?.booleanOrNull ?: false,
                updatedAt = o["updatedAt"]?.jsonPrimitive?.longOrNull ?: 0L,
            )
        }.getOrNull()
    }

    private fun saveState(m: EnvManifest, c: EnvCheck) {
        runCatching {
            stateFile.parentFile?.mkdirs()
            val o = buildJsonObject {
                put("profile", m.profile.name)
                put("arch", arch)
                put("rootfsSha256", m.rootfs.sha256.take(64))
                c.prootVersion?.let { put("prootVersion", it) }
                put("tools", buildJsonObject { for (t in c.tools) if (t.installed) put(t.id, t.version ?: "ok") })
                put("allRequiredOk", c.allRequiredOk)
                put("updatedAt", System.currentTimeMillis())
            }
            stateFile.writeText(o.toString())
        }
    }

    // ---- helpers ------------------------------------------------------------------------------

    private fun resolveSha(sha: String, shaUrl: String?): String? {
        if (sha.isNotBlank()) return sha.trim().lowercase()
        if (shaUrl.isNullOrBlank()) return null
        val text = downloader.fetchText(shaUrl) ?: return null
        return parseShaSidecar(text)
    }

    private suspend fun sha256Of(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = ins.read(buf); if (n <= 0) break; md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun mb(bytes: Long): Long = (bytes / (1024 * 1024)).coerceAtLeast(if (bytes > 0) 1 else 0)

    companion object {
        const val SPACE_MARGIN_BYTES = 32L * 1024 * 1024

        /** 解析 `<hex>  <filename>` 或裸 hex 的 sha256 侧文件。 */
        fun parseShaSidecar(text: String): String? {
            val m = Regex("""\b([0-9a-fA-F]{64})\b""").find(text) ?: return null
            return m.groupValues[1].lowercase()
        }

        /** POSIX 单引号转义。 */
        fun q(s: String): String = "'" + s.replace("'", "'\\''") + "'"
    }
}
