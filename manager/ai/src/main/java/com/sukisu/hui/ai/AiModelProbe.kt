package com.sukisu.hui.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Checks a gateway before the user commits to it.
 *
 * `/models` is the cheapest authenticated call in the OpenAI-compatible surface, so
 * a 200 proves the address, the key and reachability in one request. The reply is
 * reduced to a count plus the model names, and never echoes the key.
 */
internal object AiModelProbe {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun test(context: android.content.Context, config: AiConfig): String = withContext(Dispatchers.IO) {
        if (!config.isConfigured) return@withContext "请先把地址、密钥和模型填完整。"
        val request = Request.Builder()
            .url(config.modelsUrl)
            .header("Authorization", "Bearer ${config.apiKey}")
            .get()
            .build()
        runCatching {
            client.newCall(request).execute().use { response ->
                when {
                    response.code == 401 || response.code == 403 -> "密钥无效（HTTP ${response.code}）。"
                    !response.isSuccessful -> "连接失败（HTTP ${response.code}）。"
                    else -> {
                        val body = response.body.string()
                        val names = runCatching {
                            json.parseToJsonElement(body).jsonObject["data"]?.jsonArray
                                ?.mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.content }
                                .orEmpty()
                        }.getOrDefault(emptyList())
                        val hasModel = names.any { it == config.model }
                        when {
                            names.isEmpty() -> "连接正常，但网关没有返回模型列表。"
                            hasModel -> "连接正常，共 ${names.size} 个模型，已找到 ${config.model}。"
                            else -> "连接正常，共 ${names.size} 个模型；其中没有 ${config.model}，" +
                                "可能名字不同，前几个：${names.take(5).joinToString(", ")}"
                        }
                    }
                }
            }
        }.getOrElse { error -> "连接失败：${error.javaClass.simpleName}" }
    }
}
