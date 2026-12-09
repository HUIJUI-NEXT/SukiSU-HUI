package com.sukisu.hui.ai

import android.content.Context
import com.sukisu.hui.ai.api.AiEnvironmentScopes
import com.sukisu.hui.ai.api.AiHost

/**
 * Where the assistant talks to, and with which key.
 *
 * The shipped build contains no endpoint, key or model on purpose: a bundled key
 * or gateway in a public repository gets drained by everyone who finds it, and the
 * owner cannot tell abuse from real use. Values therefore come from the user, saved
 * on this device only. A build can still inject defaults through -Pai.* or the
 * git-ignored ai.properties, which is how a personal build bakes in its own values.
 */
data class AiConfig(
    val endpoint: String,
    val apiKey: String,
    val model: String,
    val temperature: Double,
) {
    val isConfigured: Boolean get() = endpoint.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank()

    val chatUrl: String get() = endpoint.trimEnd('/') + "/chat/completions"

    val modelsUrl: String get() = endpoint.trimEnd('/') + "/models"

    fun withEndpoint(value: String): AiConfig = copy(endpoint = normalizeEndpoint(value))

    companion object {
        private const val PREFS = "ai_assistant"
        private const val KEY_ENDPOINT = "endpoint"
        private const val KEY_API_KEY = "api_key"
        private const val KEY_MODEL = "model"
        private const val KEY_TEMPERATURE = "temperature"

        /** Build-time defaults; empty in any build that does not inject its own. */
        private const val BUILT_IN_ENDPOINT = BuildConfig.AI_ENDPOINT
        private const val BUILT_IN_KEY_OBFUSCATED = BuildConfig.AI_API_KEY_OBFUSCATED
        private const val BUILT_IN_MODEL = BuildConfig.AI_MODEL

        private val BUILT_IN_KEY: String by lazy { AiKeyBox.decode(BUILT_IN_KEY_OBFUSCATED) }

        fun defaults(): AiConfig = AiConfig(
            endpoint = normalizeEndpoint(BUILT_IN_ENDPOINT),
            apiKey = BUILT_IN_KEY,
            model = BUILT_IN_MODEL,
            temperature = 0.7,
        )

        /** Accepts a bare host, a host with a path, or a full completions URL. */
        fun normalizeEndpoint(raw: String): String {
            var value = raw.trim()
            if (value.isEmpty()) return ""
            if (!value.startsWith("https://") && !value.startsWith("http://")) value = "https://$value"
            value = value.trimEnd('/')
            for (suffix in listOf("/chat/completions", "/chat", "/completions")) {
                if (value.endsWith(suffix)) {
                    value = value.removeSuffix(suffix)
                    break
                }
            }
            return value
        }

        fun load(context: Context): AiConfig {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val base = defaults()
            val savedKey = prefs.getString(KEY_API_KEY, null)
            return AiConfig(
                endpoint = normalizeEndpoint(
                    prefs.getString(KEY_ENDPOINT, null) ?: base.endpoint,
                ).ifBlank { base.endpoint },
                apiKey = if (savedKey == null) base.apiKey else savedKey,
                model = prefs.getString(KEY_MODEL, null)?.takeIf { it.isNotBlank() } ?: base.model,
                temperature = prefs.getFloat(KEY_TEMPERATURE, base.temperature.toFloat()).toDouble(),
            )
        }

        /**
         * 用户是否自己填写过配置。
         *
         * 与 [AiConfig.isConfigured] 不同：后者把编译期内置的默认值也算作“已配置”，
         * 而设置页需要区分“用户填过”和“只有内置默认”——内置值不允许在界面上出现，
         * 所以只有用户自己填过才显示“已保存”这类状态。
         */
        fun isUserConfigured(context: Context): Boolean {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val key = prefs.getString(KEY_API_KEY, null).orEmpty()
            val endpoint = prefs.getString(KEY_ENDPOINT, null).orEmpty()
            return key.isNotBlank() && endpoint.isNotBlank()
        }

        fun save(context: Context, config: AiConfig) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_ENDPOINT, normalizeEndpoint(config.endpoint))
                .putString(KEY_API_KEY, config.apiKey)
                .putString(KEY_MODEL, config.model)
                .putFloat(KEY_TEMPERATURE, config.temperature.toFloat())
                .apply()
        }
    }
}

/** Root is the precondition for every action the assistant can take on the device. */
internal object AiAvailability {
    /**
     * Root is probed through the host: the environment snapshot is the only
     * surface that runs a real root shell instead of reading a cached flag.
     */
    suspend fun isActive(host: AiHost): Boolean = runCatching {
        host.environment.snapshot(
            AiEnvironmentScopes(
                root = true,
                superuser = false,
                superuserRootControl = false,
                superuserTemporaryRoot = false,
                superuserSwitch = false,
                modules = false,
                extensions = false,
                web = false,
                theme = false,
                includeContext = false,
            ),
            force = false,
        ).contains("\"available\":true")
    }.getOrDefault(false)
}
