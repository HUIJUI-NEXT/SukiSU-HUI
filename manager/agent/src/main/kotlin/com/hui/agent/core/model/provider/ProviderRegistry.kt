package com.hui.agent.core.model.provider

import com.hui.agent.core.model.protocol.ProviderCapabilities
import kotlinx.serialization.json.*

/**
 * Holds every live Provider. Built-ins are registered from config; custom providers
 * are registered from a JSON manifest so new providers ship without recompiling the APK.
 *
 * Manifest schema (provider.manifest.json):
 * {
 *   "id": "my-gateway",
 *   "type": "openai-compatible" | "anthropic" | "gemini" | "ollama" | "llamacpp" | "local",
 *   "baseUrl": "https://.../v1",
 *   "model": "gpt-4.1-mini",
 *   "apiKeyRef": "keystore-alias",          // resolved at runtime via KeyStore
 *   "contextWindow": 128000,
 *   "capabilities": { "toolCalling": true, "streaming": true, "vision": true,
 *                     "parallelToolCalls": true, "reasoning": false,
 *                     "promptCache": false, "jsonMode": true },
 *   "headers": { "X-Tenant": "acme" }
 * }
 */
class ProviderRegistry(private val keyResolver: (String) -> String? = { null }) {

    private val providers = LinkedHashMap<String, Provider>()

    fun register(provider: Provider) { providers[provider.id] = provider }

    fun get(id: String): Provider? = providers[id]
    fun all(): List<Provider> = providers.values.toList()
    fun ids(): Set<String> = providers.keys

    /** Build a Provider from a plugin manifest JSON string (no recompile needed). */
    fun registerFromManifest(manifest: JsonObject): Provider {
        val id = manifest["id"]?.jsonPrimitive?.contentOrNull
            ?: error("manifest missing id")
        val type = manifest["type"]?.jsonPrimitive?.contentOrNull ?: "openai-compatible"
        val fallbackUrl = when (type) {
            "anthropic" -> "https://api.anthropic.com"
            "gemini" -> "https://generativelanguage.googleapis.com"
            "ollama" -> "http://127.0.0.1:11434"
            "llamacpp" -> "http://127.0.0.1:8080"
            else -> ""
        }
        val baseUrl = manifest["baseUrl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifEmpty { fallbackUrl }
        val model = manifest["model"]?.jsonPrimitive?.contentOrNull ?: "default"
        val keyRef = manifest["apiKeyRef"]?.jsonPrimitive?.contentOrNull
        val keyProvider: () -> String? = { keyRef?.let(keyResolver) }

        val capObj = manifest["capabilities"]?.jsonObject
        val caps = ProviderCapabilities(
            toolCalling = capObj?.get("toolCalling")?.jsonPrimitive?.booleanOrNull ?: true,
            parallelToolCalls = capObj?.get("parallelToolCalls")?.jsonPrimitive?.booleanOrNull ?: true,
            streaming = capObj?.get("streaming")?.jsonPrimitive?.booleanOrNull ?: true,
            vision = capObj?.get("vision")?.jsonPrimitive?.booleanOrNull ?: false,
            reasoning = capObj?.get("reasoning")?.jsonPrimitive?.booleanOrNull ?: false,
            contextWindow = manifest["contextWindow"]?.jsonPrimitive?.intOrNull
                ?: capObj?.get("contextWindow")?.jsonPrimitive?.intOrNull ?: 32_000,
            promptCache = capObj?.get("promptCache")?.jsonPrimitive?.booleanOrNull ?: false,
            jsonMode = capObj?.get("jsonMode")?.jsonPrimitive?.booleanOrNull ?: false,
        )
        val headers = manifest["headers"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content } ?: emptyMap()
        if (baseUrl.isNotEmpty()) {
            val uri = runCatching { java.net.URI(baseUrl) }.getOrNull() ?: throw IllegalArgumentException("manifest has invalid baseUrl")
            val host = uri.host?.lowercase() ?: throw IllegalArgumentException("manifest has no host")
            val local = host == "localhost" || host == "127.0.0.1" || host == "::1"
            require(uri.scheme.equals("https", true) || local && uri.scheme.equals("http", true)) { "manifest baseUrl must use HTTPS" }
            require(uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null && uri.rawAuthority == uri.authority) { "credentials and query parameters belong outside baseUrl" }
        }
        header@ for ((name, value) in headers) {
            require(name.matches(Regex("[A-Za-z0-9-]+")) && value.none { it == '\r' || it == '\n' }) { "invalid manifest header" }
        }

        val p: Provider = when (type) {
            "anthropic" -> AnthropicProvider(id, baseUrl.ifEmpty { "https://api.anthropic.com" }, keyProvider, model, caps.contextWindow)
            "gemini" -> GeminiProvider(id, baseUrl.ifEmpty { "https://generativelanguage.googleapis.com" }, keyProvider, model, caps.contextWindow)
            "ollama" -> OllamaProvider(id, baseUrl.ifEmpty { "http://127.0.0.1:11434" }, model, caps.contextWindow)
            "llamacpp" -> LlamaCppProvider.create(id, baseUrl.ifEmpty { "http://127.0.0.1:8080" }, model, caps.contextWindow, caps.toolCalling)
            else -> OpenAICompatibleProvider(id, baseUrl, keyProvider, model, caps, headers)
        }
        providers[id] = p
        return p
    }

    companion object {
        /** Factory for the standard zero-config built-in set (keys resolved lazily). */
        fun defaultSet(
            keyResolver: (String) -> String?,
            modelResolver: (String) -> String? = { null },
            xiaoliKeyForModel: (String?) -> String? = { null },
        ): ProviderRegistry {
            val r = ProviderRegistry(keyResolver)
            // 内置小栎 API：BaseURL 已预置，用户只需在「小栎 API」页登录并一键导入 Key / 模型。
            r.register(OpenAICompatibleProvider(
                XiaoliApi.ID, XiaoliApi.BASE_URL, { keyResolver(XiaoliApi.ID) }, XiaoliApi.DEFAULT_MODEL,
                ProviderCapabilities(true, true, true, true, true, XiaoliApi.CONTEXT_WINDOW, true, false),
                modelProvider = { modelResolver(XiaoliApi.ID) },
                apiKeyForModel = { model -> xiaoliKeyForModel(model) },
            ))
            r.register(OpenAICompatibleProvider("openai", "https://api.openai.com/v1", { keyResolver("openai") }, "gpt-4.1-mini",
                ProviderCapabilities(true, true, true, true, true, 128_000, true, true)))
            r.register(OpenAICompatibleProvider("deepseek", "https://api.deepseek.com/v1", { keyResolver("deepseek") }, "deepseek-v4.1-flash-1214",
                ProviderCapabilities(true, true, true, false, true, 128_000, true, true)))
            r.register(OpenAICompatibleProvider("moonshot", "https://api.moonshot.cn/v1", { keyResolver("moonshot") }, "kimi-k2-0905-preview",
                ProviderCapabilities(true, true, true, false, true, 128_000, false, true)))
            r.register(OpenAICompatibleProvider("qwen", "https://dashscope.aliyuncs.com/compatible-mode/v1", { keyResolver("qwen") }, "qwen-max",
                ProviderCapabilities(true, true, true, true, true, 128_000, false, true)))
            r.register(OpenAICompatibleProvider("groq", "https://api.groq.com/openai/v1", { keyResolver("groq") }, "llama-3.3-70b-versatile",
                ProviderCapabilities(true, true, true, false, false, 128_000, false, true)))
            r.register(OpenAICompatibleProvider("openrouter", "https://openrouter.ai/api/v1", { keyResolver("openrouter") }, "openrouter/auto",
                ProviderCapabilities(true, true, true, true, true, 200_000, false, true)))
            r.register(OpenAICompatibleProvider("vllm", "http://127.0.0.1:8000/v1", { keyResolver("vllm") }, "default",
                ProviderCapabilities(true, true, true, false, true, 32_000, true, true)))
            r.register(OpenAICompatibleProvider("lmstudio", "http://127.0.0.1:1234/v1", { "sk-local" }, "local-model",
                ProviderCapabilities(true, true, true, true, true, 32_000, true, true)))
            r.register(AnthropicProvider("anthropic", "https://api.anthropic.com", { keyResolver("anthropic") }, "claude-sonnet-4-5"))
            r.register(GeminiProvider("gemini", apiKeyProvider = { keyResolver("gemini") }, model = "gemini-2.5-pro"))
            r.register(OllamaProvider("ollama", "http://127.0.0.1:11434", "qwen2.5-coder:7b"))
            r.register(LlamaCppProvider.create())
            return r
        }
    }
}
