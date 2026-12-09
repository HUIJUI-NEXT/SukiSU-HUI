package com.sukisu.hui.ai.host

import android.content.Context
import android.content.SharedPreferences
import com.sukisu.hui.KernelSUApplication
import com.sukisu.hui.ai.api.AiAvatarDrawables
import com.sukisu.hui.ai.api.AiExtensionsService
import com.sukisu.hui.ai.api.AiFeatureService
import com.sukisu.hui.ai.api.AiHost
import com.sukisu.hui.ai.api.AiModuleService
import com.sukisu.hui.ai.api.AiShellOutput
import com.sukisu.hui.ai.api.AiSuperuserService
import com.sukisu.hui.ai.api.AiThemeImageService
import com.sukisu.hui.ai.api.AiThemeService
import com.sukisu.hui.data.repository.SettingsRepositoryImpl
import com.sukisu.hui.rootx.ShizukuProbe
import com.sukisu.hui.ui.util.BuiltinAppIcons
import com.sukisu.hui.ui.util.ImageStorage
import com.sukisu.hui.ui.util.withNewRootShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

/**
 * SukiSU manager implementation of the assistant host SPI.
 *
 * Everything manager-specific lives in this module's host package; the `:ai`
 * library only sees the interfaces in [AiHost].
 */
class ManagerAiHost(
    private val app: KernelSUApplication,
) : AiHost {

    override val context: Context get() = app

    /**
     * Shizuku is the middle tier: present, running, and this app holds API_V23.
     * `canProvideRoot` is not required here — a Shizuku that runs as shell uid is
     * still enough for package queries and activity control, which is exactly what
     * the assistant is allowed to do at that level.
     *
     * `ShizukuProbe.probe` is suspending, so the value is served from a cache that
     * [warmShizukuState] refreshes. Reading the cache keeps the assistant's access
     * probe synchronous, and a cold cache means "not authorized" rather than a
     * blocking binder call on the caller's thread.
     */
    override fun shizukuAuthorized(): Boolean {
        warmShizukuState()
        return shizukuAuthorizedCache
    }

    private fun warmShizukuState() {
        shizukuScope.launch {
            val state = runCatching { ShizukuProbe.probe(app.packageManager).state }
                .getOrDefault(ShizukuProbe.State.Absent)
            shizukuAuthorizedCache = state == ShizukuProbe.State.Authorized
        }
    }

    @Volatile
    private var shizukuAuthorizedCache: Boolean = false

    private val shizukuScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun isBackgroundImageActive(): Boolean {
        val settings = SettingsRepositoryImpl()
        val systemWallpaper = settings.useSystemWallpaper &&
            ImageStorage.systemWallpaperFile(app).isFile
        return systemWallpaper || settings.customBackgroundUri.isNotBlank()
    }

    override fun cardBackgroundAlpha(): Float =
        SettingsRepositoryImpl().cardBackgroundAlphaPercent / 100f

    override fun avatarDrawables(): AiAvatarDrawables? = runCatching {
        val icon = BuiltinAppIcons.find(SettingsRepositoryImpl().appIconId)
        AiAvatarDrawables(icon.iconRes, icon.foregroundRes)
    }.getOrNull()

    override fun showAiHomeCard(): Boolean = SettingsRepositoryImpl().showAiHomeCard

    override fun registerShowAiHomeCardListener(listener: () -> Unit): AutoCloseable {
        val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val registration = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == "show_ai_home_card") listener()
        }
        prefs.registerOnSharedPreferenceChangeListener(registration)
        return AutoCloseable { prefs.unregisterOnSharedPreferenceChangeListener(registration) }
    }

    override suspend fun executeRootShell(command: String): AiShellOutput =
        withContext(Dispatchers.IO) {
            val output = withTimeoutOrNull(ROOT_TIMEOUT_MS.milliseconds) {
                runInterruptible(Dispatchers.IO) {
                    runCatching {
                        withNewRootShell {
                            val stdout = mutableListOf<String>()
                            val stderr = mutableListOf<String>()
                            val result = newJob().add(command).to(stdout, stderr).exec()
                            AiShellOutput(
                                output = buildString {
                                    if (stdout.isNotEmpty()) append(stdout.joinToString("\n"))
                                    if (stderr.isNotEmpty()) {
                                        if (isNotEmpty()) append('\n')
                                        append(stderr.joinToString("\n"))
                                    }
                                },
                                exitCode = result.code,
                            )
                        }
                    }.getOrElse { error ->
                        AiShellOutput(
                            output = error.message ?: error.javaClass.simpleName,
                            exitCode = -1,
                        )
                    }
                }
            }
            output?.let { capped(it) } ?: AiShellOutput(output = "", exitCode = -1, timedOut = true)
        }

    private fun capped(result: AiShellOutput): AiShellOutput =
        if (result.output.length <= MAX_OUTPUT) {
            result
        } else {
            result.copy(output = result.output.take(MAX_OUTPUT))
        }

    override val environment = AiEnvironment
    override val theme: AiThemeService = AiThemeController
    override val extensions: AiExtensionsService = AiExtensionsController
    override val superuser: AiSuperuserService = AiSuperuserController
    override val modules: AiModuleService = AiModuleServiceHost
    override val features: AiFeatureService = AiFeatureCatalog
    override val themeImages: AiThemeImageService = AiThemeImageStore

    private companion object {
        const val ROOT_TIMEOUT_MS = 60_000L
        const val MAX_OUTPUT = 20_000
    }
}
