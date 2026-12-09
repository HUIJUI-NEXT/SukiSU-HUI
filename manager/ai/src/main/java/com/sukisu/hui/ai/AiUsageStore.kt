package com.sukisu.hui.ai

import android.content.Context
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 累计 token 用量。
 *
 * 只记录网关在 usage 里真实回报的数字；网关不回 usage 时累计不变，
 * 而不是按字符数估算——估出来的数字和账单对不上，用户会以为是应用算错了。
 */
class AiUsageStore(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private val file: File get() = File(File(context.filesDir, "ai_chat"), "usage.json")

    fun load(): TokenUsage = runCatching {
        if (!file.isFile) return TokenUsage()
        json.decodeFromString<TokenUsage>(file.readText())
    }.getOrDefault(TokenUsage())

    fun add(prompt: Int, completion: Int): TokenUsage {
        if (prompt <= 0 && completion <= 0) return load()
        val updated = load().plus(prompt, completion)
        runCatching {
            val dir = file.parentFile ?: return updated
            dir.mkdirs()
            file.writeText(json.encodeToString(updated))
        }
        return updated
    }

    fun reset(): TokenUsage {
        runCatching { file.delete() }
        return TokenUsage()
    }
}
