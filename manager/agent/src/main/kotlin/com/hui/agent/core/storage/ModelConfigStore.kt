package com.hui.agent.core.storage

import com.hui.agent.core.audit.AuditSink
import com.hui.agent.core.model.router.ModelTarget
import com.hui.agent.core.model.router.RoutingConfig
import com.hui.agent.core.model.router.RoutingStrategy
import com.hui.agent.core.model.router.TaskType
import kotlinx.serialization.json.*
import java.io.File

/** Secret storage abstraction; the app binds this to EncryptedSharedPreferences (Android Keystore). */
interface SecretStore {
    fun get(alias: String): String?
    fun put(alias: String, value: String)
    fun remove(alias: String)
}

class InMemorySecretStore : SecretStore {
    private val map = HashMap<String, String>()
    override fun get(alias: String) = map[alias]
    override fun put(alias: String, value: String) { map[alias] = value }
    override fun remove(alias: String) { map.remove(alias) }
    /** Alias list for migrating in-memory keys into encrypted storage after a retry. */
    fun aliases(): Set<String> = map.keys.toSet()
}

data class ProviderConfig(
    val id: String,
    val type: String = "openai-compatible",
    val baseUrl: String = "",
    val model: String = "",
    val enabled: Boolean = true,
)

data class TargetConfig(
    val providerId: String,
    val model: String,
    val offline: Boolean = false,
    val inputCost: Double = 0.0,
    val outputCost: Double = 0.0,
    val latencyMs: Int = 800,
    val contextWindow: Int = 128_000,
    val allowsVision: Boolean = true,
)

data class ModelConfig(
    val defaultProvider: String = "deepseek",
    val defaultModel: String = "deepseek-v4.1-flash-1214",
    val lockedProvider: String? = null,
    val lockedModel: String? = null,
    val strategy: String = "COST_FIRST",
    val offlineOnly: Boolean = false,
    val networkEnabled: Boolean = true,
    val runtime: String = "llamacpp",
    val localModelPath: String? = null,
    val targets: List<TargetConfig> = emptyList(),
    val providers: List<ProviderConfig> = emptyList(),
    /** F4 · 影子模型 provider id 列表（并行收到同一请求，只记录“会调用什么工具”，从不执行） */
    val shadowProviders: List<String> = emptyList(),
)

/**
 * Persists non-secret model routing config to JSON and API keys only to SecretStore
 * (never to disk in plain text, never logged).
 */
class ModelConfigStore(
    private val file: File,
    private val secrets: SecretStore,
    private val audit: AuditSink? = null,
) {
    private val lock = Any()
    private var cached: ModelConfig? = null

    fun secretAlias(providerId: String) = "hui_api_key_$providerId"

    fun apiKey(providerId: String): String? = secrets.get(secretAlias(providerId))

    fun setApiKey(providerId: String, key: String?) {
        if (key.isNullOrBlank()) secrets.remove(secretAlias(providerId)) else secrets.put(secretAlias(providerId), key)
        audit?.audit("ApiKeyUpdated", mapOf("provider" to providerId, "present" to !key.isNullOrBlank()))
    }

    fun hasKey(providerId: String): Boolean = !apiKey(providerId).isNullOrBlank()

    /** F4 · 当前影子 provider id 列表。 */
    fun shadowProviders(): List<String> = load().shadowProviders

    /** Offline-only settings must cover background comparisons, not only primary requests. */
    fun allowedShadows(): List<String> {
        val cfg = load()
        if (cfg.networkEnabled && !cfg.offlineOnly) return cfg.shadowProviders
        return cfg.shadowProviders.filter { it in setOf("ollama", "llamacpp", "lmstudio", "vllm") || cfg.providers.any { p ->
            p.id == it && p.type in setOf("ollama", "llamacpp", "local", "vllm", "lmstudio") &&
                (runCatching { java.net.URI(p.baseUrl).host }.getOrNull() in setOf("127.0.0.1", "localhost", "::1", "[::1]"))
        } }
    }

    /** F4 · 开关某个 provider 的影子模式（写入配置并返回新的列表）。 */
    fun toggleShadowProvider(providerId: String): List<String> {
        val next = update { c ->
            val cur = c.shadowProviders
            c.copy(shadowProviders = if (providerId in cur) cur - providerId else cur + providerId)
        }
        return next.shadowProviders
    }

    fun load(): ModelConfig = synchronized(lock) {
        cached?.let { return it }
        val cfg = if (!file.exists()) ModelConfig() else runCatching { parse(file.readText()) }.getOrElse { ModelConfig() }
        cached = cfg
        cfg
    }

    fun save(config: ModelConfig) = synchronized(lock) {
        file.parentFile?.mkdirs()
        val tmp = File.createTempFile("routing-", ".tmp", file.absoluteFile.parentFile)
        try {
            tmp.writeText(toJson(config).toString())
            java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            cached = config
        } finally { tmp.delete() }
    }

    fun update(transform: (ModelConfig) -> ModelConfig): ModelConfig = synchronized(lock) {
        val next = transform(load())
        save(next)
        next
    }

    /** Build the router config; the user lock is honoured and never replaced silently. */
    fun toRoutingConfig(): RoutingConfig {
        val c = load()
        val targets = if (c.targets.isEmpty()) RoutingConfig.DEFAULT_TARGETS else c.targets.map {
            ModelTarget(it.providerId, it.model, it.offline, it.inputCost, it.outputCost, it.latencyMs, it.contextWindow, TaskType.values().toSet(), it.allowsVision)
        }
        val locked = if (c.lockedProvider != null && c.lockedModel != null) {
            targets.firstOrNull { it.providerId == c.lockedProvider && it.model == c.lockedModel }
                ?: ModelTarget(c.lockedProvider, c.lockedModel)
        } else null
        return RoutingConfig(
            strategy = runCatching { RoutingStrategy.valueOf(c.strategy) }.getOrDefault(RoutingStrategy.COST_FIRST),
            offlineOnly = c.offlineOnly || !c.networkEnabled,
            locked = locked,
            targets = targets,
            preferred = run {
                val default = targets.firstOrNull { it.providerId == c.defaultProvider && it.model == c.defaultModel }
                    ?: targets.firstOrNull { it.providerId == c.defaultProvider && c.targets.none { saved -> saved.providerId == c.defaultProvider } }
                default?.copy(model = c.defaultModel)
            },
        )
    }

    private fun toJson(c: ModelConfig): JsonObject = buildJsonObject {
        put("defaultProvider", c.defaultProvider); put("defaultModel", c.defaultModel)
        c.lockedProvider?.let { put("lockedProvider", it) }; c.lockedModel?.let { put("lockedModel", it) }
        put("strategy", c.strategy); put("offlineOnly", c.offlineOnly); put("networkEnabled", c.networkEnabled)
        put("runtime", c.runtime); c.localModelPath?.let { put("localModelPath", it) }
        put("targets", buildJsonArray { c.targets.forEach { t -> add(buildJsonObject {
            put("providerId", t.providerId); put("model", t.model); put("offline", t.offline)
            put("inputCost", t.inputCost); put("outputCost", t.outputCost); put("latencyMs", t.latencyMs)
            put("contextWindow", t.contextWindow); put("allowsVision", t.allowsVision)
        }) } })
        put("providers", buildJsonArray { c.providers.forEach { p -> add(buildJsonObject {
            put("id", p.id); put("type", p.type); put("baseUrl", p.baseUrl); put("model", p.model); put("enabled", p.enabled)
        }) } })
        put("shadowProviders", buildJsonArray { c.shadowProviders.forEach { add(JsonPrimitive(it)) } })
    }

    private fun parse(text: String): ModelConfig {
        val o = Json.parseToJsonElement(text).jsonObject
        fun s(k: String) = o[k]?.jsonPrimitive?.contentOrNull
        fun b(k: String) = o[k]?.jsonPrimitive?.booleanOrNull
        val targets = (o["targets"] as? JsonArray)?.mapNotNull { el ->
            val t = el as? JsonObject ?: return@mapNotNull null
            TargetConfig(
                providerId = t["providerId"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                model = t["model"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                offline = t["offline"]?.jsonPrimitive?.booleanOrNull ?: false,
                inputCost = t["inputCost"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: 0.0,
                outputCost = t["outputCost"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: 0.0,
                latencyMs = t["latencyMs"]?.jsonPrimitive?.intOrNull ?: 800,
                contextWindow = t["contextWindow"]?.jsonPrimitive?.intOrNull ?: 128_000,
                allowsVision = t["allowsVision"]?.jsonPrimitive?.booleanOrNull ?: true,
            )
        } ?: emptyList()
        val providers = (o["providers"] as? JsonArray)?.mapNotNull { el ->
            val p = el as? JsonObject ?: return@mapNotNull null
            ProviderConfig(
                id = p["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                type = p["type"]?.jsonPrimitive?.contentOrNull ?: "openai-compatible",
                baseUrl = p["baseUrl"]?.jsonPrimitive?.contentOrNull ?: "",
                model = p["model"]?.jsonPrimitive?.contentOrNull ?: "",
                enabled = p["enabled"]?.jsonPrimitive?.booleanOrNull ?: true,
            )
        } ?: emptyList()
        return ModelConfig(
            defaultProvider = s("defaultProvider") ?: "deepseek",
            defaultModel = s("defaultModel") ?: "deepseek-v4.1-flash-1214",
            lockedProvider = s("lockedProvider"), lockedModel = s("lockedModel"),
            strategy = s("strategy") ?: "COST_FIRST",
            offlineOnly = b("offlineOnly") ?: false, networkEnabled = b("networkEnabled") ?: true,
            runtime = s("runtime") ?: "llamacpp", localModelPath = s("localModelPath"),
            targets = targets, providers = providers,
            shadowProviders = (o["shadowProviders"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList(),
        )
    }
}
