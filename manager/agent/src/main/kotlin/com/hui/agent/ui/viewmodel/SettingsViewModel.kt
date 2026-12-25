package com.hui.agent.ui.viewmodel

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hui.agent.AppContainer
import com.hui.agent.core.storage.ModelConfig
import com.hui.agent.core.workspace.RootfsProgress
import com.hui.agent.core.workspace.RootfsStatus
import com.hui.agent.ui.theme.HuiThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

@Immutable
data class SettingsUiState(
    val themeMode: HuiThemeMode = HuiThemeMode.FOLLOW_SYSTEM,
    val wallpaperPath: String? = null,
    val wallpaperIsVideo: Boolean = false,
    val wallpaperBlur: Int = 18,
    val wallpaperAlpha: Float = 1f,
    val wallpaperDim: Float = 0.30f,
    val networkEnabled: Boolean = true,
    val offlineOnly: Boolean = false,
    val privacyGateEnabled: Boolean = true,
    val localRuntime: String = "llamacpp",
    val localModelPath: String? = null,
    val rootfs: RootfsProgress = RootfsProgress(),
    val message: String? = null,
    val secretStoreError: String? = null,
    val appVersion: String = "2.0.0",
    val reduceMotion: Boolean = false,
    val wallpaperBusy: Boolean = false,
)

/**
 * Runs tasks strictly in submission order, even when the caller's dispatcher is multi-threaded.
 * Model-config loads/writes and secret-store reads/retries each go through one queue, so a refresh
 * that was submitted before a user change can never publish its older snapshot after that change,
 * and two rapid toggles cannot reach disk in reverse order.
 */
internal class SettingsTaskQueue {
    private val lock = Any()
    private var tail: Job? = null

    fun submit(scope: CoroutineScope, block: suspend () -> Unit): Job = synchronized(lock) {
        val previous = tail
        val job = scope.launch {
            previous?.join()
            block()
        }
        tail = job
        job
    }
}

/** Applies only the fields owned by the model-config file; appearance/wallpaper preferences stay put. */
internal fun SettingsUiState.withModelConfig(cfg: ModelConfig): SettingsUiState = copy(
    networkEnabled = cfg.networkEnabled,
    offlineOnly = cfg.offlineOnly,
    localRuntime = cfg.runtime,
    localModelPath = cfg.localModelPath,
)

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    private val prefs = container.app.getSharedPreferences("hui_prefs", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        // 首帧即应用外观与动效偏好；模型配置 / rootfs / Keystore 延后到设置页打开时再加载。
        _state.value = SettingsUiState(
            themeMode = runCatching { HuiThemeMode.valueOf(prefs.getString("theme_mode", "FOLLOW_SYSTEM") ?: "FOLLOW_SYSTEM") }.getOrDefault(HuiThemeMode.FOLLOW_SYSTEM),
            reduceMotion = prefs.getBoolean("reduce_motion", false),
            wallpaperPath = prefs.getString("wallpaper_path", null),
            wallpaperIsVideo = prefs.getBoolean("wallpaper_is_video", false),
            wallpaperBlur = prefs.getInt("wallpaper_blur", 18),
            wallpaperAlpha = prefs.getFloat("wallpaper_alpha", 1f),
            wallpaperDim = prefs.getFloat("wallpaper_dim", 0.30f),
            privacyGateEnabled = prefs.getBoolean("privacy_gate", true),
        )
    }

    private var progressJob: Job? = null
    private val configQueue = SettingsTaskQueue()
    private val secretQueue = SettingsTaskQueue()

    /** Called from SettingsScreen's LaunchedEffect: loads config, rootfs progress, Keystore state, version. */
    fun refresh() {
        ensureProgressCollector()
        configQueue.submit(viewModelScope) {
            val (cfg, version) = withContext(Dispatchers.IO) {
                val cfg = runCatching { container.modelConfigStore.load() }.getOrNull()
                val version = runCatching {
                    container.app.packageManager.getPackageInfo(container.app.packageName, 0).versionName
                }.getOrNull() ?: "2.0.0"
                refreshRootfsIfIdle()
                cfg to version
            }
            _state.update { cur ->
                val next = if (cfg != null) cur.withModelConfig(cfg) else cur
                next.copy(appVersion = version)
            }
        }
        secretQueue.submit(viewModelScope) {
            val err: String? = try {
                withContext(Dispatchers.IO) { container.secretStoreError() }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { return@submit }
            _state.update { it.copy(secretStoreError = err) }
        }
    }

    private fun ensureProgressCollector() {
        if (progressJob?.isActive == true) return
        progressJob = viewModelScope.launch {
            container.rootfsManager.progress.collect { p -> _state.update { it.copy(rootfs = p) } }
        }
    }

    /** Never let a refresh probe overwrite live progress while an install is running. */
    private fun refreshRootfsIfIdle() {
        val rootfs = container.rootfsManager
        when (rootfs.progress.value.status) {
            RootfsStatus.DOWNLOADING, RootfsStatus.VERIFYING, RootfsStatus.EXTRACTING -> Unit
            else -> runCatching { rootfs.refresh() }
        }
    }

    fun setThemeMode(mode: HuiThemeMode) {
        prefs.edit().putString("theme_mode", mode.name).apply()
        _state.update { it.copy(themeMode = mode) }
    }

    fun setReduceMotion(enabled: Boolean) {
        prefs.edit().putBoolean("reduce_motion", enabled).apply()
        _state.update { it.copy(reduceMotion = enabled) }
    }

    private val wallpaperLock = Mutex()

    fun wallpaperPickerUnavailable() {
        _state.update { it.copy(message = "无法打开相册或文件选择器") }
    }

    /** Copy to a new private file: a failed/cancelled replacement must not damage the current wallpaper. */
    fun setWallpaper(uri: String?, isVideo: Boolean = false) {
        viewModelScope.launch {
            wallpaperLock.withLock {
                _state.update { it.copy(wallpaperBusy = true) }
                try {
                    val dir = File(container.baseDir, "wallpaper")
                    val video = uri != null && isVideo
                    val saved = withContext(Dispatchers.IO) {
                        val file = uri?.let { copyWallpaper(dir, Uri.parse(it), video) }
                        val old = _state.value
                        // commit() also updates the in-memory prefs on a disk failure. Restore both keys then.
                        val committed = prefs.edit().putString("wallpaper_path", file?.absolutePath)
                            .putBoolean("wallpaper_is_video", video).commit()
                        if (!committed) {
                            prefs.edit().putString("wallpaper_path", old.wallpaperPath)
                                .putBoolean("wallpaper_is_video", old.wallpaperIsVideo).apply()
                            file?.delete()
                            throw IOException("Wallpaper preference write failed")
                        }
                        file
                    }
                    _state.update {
                        it.copy(
                            wallpaperPath = saved?.absolutePath, wallpaperIsVideo = video,
                            message = when {
                                saved == null -> "已清除自定义壁纸"
                                video -> "已设置视频壁纸"
                                else -> "已设置图片壁纸"
                            },
                        )
                    }
                    withContext(Dispatchers.IO) {
                        // Files left behind by a previous process are safe to remove only after publication.
                        runCatching { dir.listFiles()?.filter { it != saved && it.isFile }?.forEach { it.delete() } }
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (e: Exception) {
                    _state.update {
                        it.copy(message = when (e) {
                            is WallpaperTooLarge -> "${if (isVideo) "视频不能超过 256" else "图片不能超过 32"} MiB"
                            else -> "壁纸未更改，请检查文件格式和存储空间后重试"
                        })
                    }
                } finally {
                    _state.update { it.copy(wallpaperBusy = false) }
                }
            }
        }
    }

    private class WallpaperTooLarge : IOException()

    private suspend fun copyWallpaper(dir: File, uri: Uri, video: Boolean): File {
        require(uri.scheme == "content")
        dir.mkdirs()
        val out = File.createTempFile("wallpaper-", if (video) ".mp4" else ".img", dir)
        try {
            val maxBytes = (if (video) 256L else 32L) * 1024 * 1024
            val input = container.app.contentResolver.openInputStream(uri) ?: throw IOException()
            input.use { source ->
                out.outputStream().buffered().use { sink ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var copied = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        copied += count
                        if (copied > maxBytes) throw WallpaperTooLarge()
                        sink.write(buffer, 0, count)
                    }
                }
            }
            if (video) {
                val metadata = MediaMetadataRetriever()
                try {
                    metadata.setDataSource(out.absolutePath)
                    check(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes")
                } finally {
                    metadata.release()
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(out.absolutePath, bounds)
                check(bounds.outWidth > 0 && bounds.outHeight > 0)
            }
            currentCoroutineContext().ensureActive()
            return out
        } catch (e: Exception) {
            out.delete()
            throw e
        }
    }

    fun setWallpaperBlur(dp: Int) {
        val v = dp.coerceIn(0, 60)
        prefs.edit().putInt("wallpaper_blur", v).apply()
        _state.update { it.copy(wallpaperBlur = v) }
    }

    fun setWallpaperAlpha(alpha: Float) {
        val v = alpha.coerceIn(0f, 1f)
        prefs.edit().putFloat("wallpaper_alpha", v).apply()
        _state.update { it.copy(wallpaperAlpha = v) }
    }

    fun setWallpaperDim(dim: Float) {
        val v = dim.coerceIn(0f, 0.9f)
        prefs.edit().putFloat("wallpaper_dim", v).apply()
        _state.update { it.copy(wallpaperDim = v) }
    }

    fun setNetworkEnabled(enabled: Boolean) {
        configQueue.submit(viewModelScope) {
            try {
                val cfg = withContext(Dispatchers.IO) {
                    val next = container.modelConfigStore.update { it.copy(networkEnabled = enabled) }
                    runCatching { container.refreshRouting() }
                    next
                }
                _state.update {
                    it.copy(
                        networkEnabled = cfg.networkEnabled,
                        message = if (cfg.networkEnabled) "联网已开启" else "联网已禁用，仅使用本地模型",
                    )
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                _state.update { it.copy(message = "联网设置未保存，请检查存储空间后重试") }
            }
        }
    }

    fun setOfflineOnly(offline: Boolean) {
        configQueue.submit(viewModelScope) {
            try {
                val cfg = withContext(Dispatchers.IO) {
                    val next = container.modelConfigStore.update { it.copy(offlineOnly = offline) }
                    runCatching { container.refreshRouting() }
                    next
                }
                _state.update {
                    it.copy(
                        offlineOnly = cfg.offlineOnly,
                        message = if (cfg.offlineOnly) "已开启离线优先（仅本地/离线模型）" else "离线限制已关闭",
                    )
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                _state.update { it.copy(message = "离线设置未保存，请检查存储空间后重试") }
            }
        }
    }

    fun setPrivacyGate(enabled: Boolean) {
        // note: PrivacyGate enforcement is wired in AgentLoop; this preference records user intent for the HUD only.
        prefs.edit().putBoolean("privacy_gate", enabled).apply()
        _state.update { it.copy(privacyGateEnabled = enabled) }
    }

    fun setLocalRuntime(runtime: String, modelPath: String?) {
        configQueue.submit(viewModelScope) {
            try {
                val cfg = withContext(Dispatchers.IO) {
                    container.modelConfigStore.update {
                        it.copy(runtime = runtime, localModelPath = modelPath?.takeIf { p -> p.isNotBlank() })
                    }
                }
                _state.update {
                    it.copy(
                        localRuntime = cfg.runtime,
                        localModelPath = cfg.localModelPath,
                        message = "已保存本地模型配置",
                    )
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                _state.update { it.copy(message = "本地模型配置未保存，请检查存储空间后重试") }
            }
        }
    }

    /** Re-attempt Keystore initialization from Settings → 重试初始化. */
    fun retrySecretStore() {
        secretQueue.submit(viewModelScope) {
            val err = try {
                withContext(Dispatchers.IO) { container.retrySecrets() }
            } catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) {
                runCatching { container.secretStoreError() }.getOrNull() ?: e.message ?: "Keystore 初始化失败"
            }
            _state.update {
                it.copy(
                    secretStoreError = err,
                    message = if (err == null) "密钥存储已恢复（Android Keystore）" else "密钥存储仍不可用，请稍后重试",
                )
            }
        }
    }

    fun clearMessage() { _state.update { it.copy(message = null) } }
}
