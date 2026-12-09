package com.sukisu.hui.ai

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 一条消息的持久化形态。
 *
 * 只存文本与角色：附件里的大图不进历史（一张图几百 KB，几十轮就会把会话文件撑爆），
 * 需要时保留附件名让人能认出来这轮提到过什么。
 */
@Serializable
data class StoredMessage(
    val role: String,
    val text: String,
    val attachments: List<String> = emptyList(),
    val time: Long = 0L,
)

/**
 * 一个会话。
 *
 * `branches` 让"编辑后重发"产生新分支而不是覆盖原对话：每条分支都是完整消息列表，
 * 用 `activeBranch` 指向当前展示的那条。这样用户回到历史时还能看到被改掉的那条
 * 原来长什么样，也不需要为了回退而重放工具调用。
 */
@Serializable
data class StoredConversation(
    val id: String,
    val title: String,
    val branches: List<List<StoredMessage>> = listOf(emptyList()),
    val activeBranch: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    val messages: List<StoredMessage>
        get() = branches.getOrElse(activeBranch) { emptyList() }

    val preview: String
        get() = messages.firstOrNull { it.role == "user" }?.text?.take(60).orEmpty()
}

/**
 * 会话仓库。
 *
 * 一个文件存全部会话，写入走临时文件再改名——中途被杀不会留下半截 JSON。
 * 上限 50 条会话，超出按更新时间淘汰最旧的，避免无限增长。
 */
class AiConversationStore(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val file: File get() = File(File(context.filesDir, "ai_chat"), "conversations.json")

    fun loadAll(): List<StoredConversation> = runCatching {
        if (!file.isFile) return emptyList()
        json.decodeFromString<List<StoredConversation>>(file.readText())
            .sortedByDescending { it.updatedAt }
    }.getOrDefault(emptyList())

    fun load(id: String): StoredConversation? = loadAll().firstOrNull { it.id == id }

    /** 写入或替换一条会话；返回合并后的列表。 */
    fun upsert(conversation: StoredConversation): List<StoredConversation> {
        val existing = loadAll().toMutableList()
        val index = existing.indexOfFirst { it.id == conversation.id }
        if (index >= 0) existing[index] = conversation else existing.add(conversation)
        val trimmed = existing.sortedByDescending { it.updatedAt }.take(MAX_CONVERSATIONS)
        write(trimmed)
        return trimmed
    }

    fun delete(id: String): List<StoredConversation> {
        val remaining = loadAll().filterNot { it.id == id }
        write(remaining)
        return remaining
    }

    private fun write(conversations: List<StoredConversation>) {
        runCatching {
            val dir = file.parentFile ?: return
            dir.mkdirs()
            val temp = File(dir, "conversations.json.tmp")
            temp.writeText(json.encodeToString(conversations))
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        }
    }

    private companion object {
        const val MAX_CONVERSATIONS = 50
    }
}

/**
 * Token 用量。
 *
 * 网关按 usage 字段回报本轮消耗；累计值存在本机，用来回答"1 亿额度用了多少"。
 * 额度本身由网关决定，所以这里只展示已用，不推测剩余——推测出的剩余额度一旦
 * 和网关不一致，比不显示更糟。
 */
@Serializable
data class TokenUsage(
    val promptTokens: Long = 0L,
    val completionTokens: Long = 0L,
) {
    val total: Long get() = promptTokens + completionTokens

    /** 1 亿为一单位；网关额度变化时改这里。 */
    val quota: Long get() = 100_000_000L

    val fraction: Float get() = if (quota <= 0L) 0f else (total.toDouble() / quota).toFloat().coerceIn(0f, 1f)

    fun plus(prompt: Int, completion: Int): TokenUsage =
        copy(promptTokens = promptTokens + prompt, completionTokens = completionTokens + completion)
}
