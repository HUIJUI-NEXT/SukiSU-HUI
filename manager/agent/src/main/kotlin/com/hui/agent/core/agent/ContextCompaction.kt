package com.hui.agent.core.agent

import com.hui.agent.core.model.protocol.ChatMessage
import com.hui.agent.core.model.protocol.ContentBlock
import com.hui.agent.core.model.protocol.ToolSpec
import com.hui.agent.core.session.SessionLog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 一条被丢弃消息的结构化摘要（fullText 仅本地用于“点开看完整内容”，写日志时只用 preview）。 */
data class DroppedMessage(
    val index: Int,
    val role: String,
    val preview: String,
    val chars: Int,
    val reason: String,
    val fullText: String,
)

data class KeptMessage(val index: Int, val role: String, val preview: String, val chars: Int)

/** 原子组：assistant(tool_call...) + 紧随其后的 TOOL 消息，压缩时要么整组保留要么整组丢弃。 */
data class AtomicGroupInfo(
    val startIndex: Int,
    val messageCount: Int,
    val hasToolCall: Boolean,
    val toolCallCount: Int,
    val toolResultCount: Int,
    val kept: Boolean,
)

/** F3 · 上下文压缩报告。 */
data class CompactionReport(
    val beforeTokens: Int,
    val afterTokens: Int,
    val compacted: Boolean,
    val droppedMessages: List<DroppedMessage>,
    val keptMessages: List<KeptMessage>,
    val atomicGroupsKept: List<AtomicGroupInfo>,
    val atomicGroupsDropped: List<AtomicGroupInfo>,
    val messages: List<ChatMessage>,
    val summary: String?,
) {
    val droppedTokens: Int get() = (beforeTokens - afterTokens).coerceAtLeast(0)
}

/** 单条消息的纯文本概览。 */
fun ChatMessage.textPreview(maxChars: Int = 80): String = messageFullText(this).preview(maxChars)

private fun String.preview(maxChars: Int): String {
    val limit = maxChars.coerceAtLeast(0)
    if (length <= limit) return replace('\n', ' ')
    val end = if (limit > 0 && this[limit - 1].isHighSurrogate()) limit - 1 else limit
    return substring(0, end).replace('\n', ' ') + "…"
}

private fun messageFullText(m: ChatMessage): String = buildString {
    for (b in m.blocks) when (b) {
        is ContentBlock.Text -> appendLine(b.text)
        is ContentBlock.Reasoning -> appendLine("[reasoning]").appendLine(b.text)
        is ContentBlock.ToolCallBlock -> append("[tool_call] ").append(b.call.name).append(' ').appendLine(b.call.args)
        is ContentBlock.ToolResultBlock -> append("[tool_result ok=").append(b.result.ok).append("] ").appendLine(b.result.content.ifBlank { b.result.error ?: "" })
        is ContentBlock.Image -> appendLine("[image]")
    }
}.trim()

fun ChatMessage.textChars(): Int = blocks.sumOf { b ->
    when (b) {
        is ContentBlock.Text -> b.text.length
        is ContentBlock.Reasoning -> b.text.length
        is ContentBlock.ToolCallBlock -> b.call.name.length + b.call.args.toString().length
        is ContentBlock.ToolResultBlock -> b.result.content.length + (b.result.error?.length ?: 0)
        is ContentBlock.Image -> 0
    }
}

/**
 * F3 · 上下文压缩器（在 ContextManager 之上给出结构化报告）。
 *
 * 选择策略与 ContextManager 一致并更保守：
 *  - 系统消息永远保留在最前
 *  - 按原子组从尾部向前保留：最后 keepRecentMessages 个组必留；更早的组只在“加入后仍 ≤ 预算”时保留
 *  - 最近一条用户任务永远保留（若被丢弃则按原顺序插回）
 *  - 被丢弃的组整组进入 droppedMessages，不拆散 tool_call 与 tool_result
 */
class ContextCompactor(
    private val contextManager: ContextManager = ContextManager(),
    private val keepRecentMessages: Int = 12,
) {
    private data class Group(val indices: IntArray, val messages: List<ChatMessage>)

    fun compact(
        messages: List<ChatMessage>,
        tools: List<ToolSpec> = emptyList(),
        maxTokensOverride: Int? = null,
        fileMap: String? = null,
        keyToolResults: Map<String, String> = emptyMap(),
    ): CompactionReport {
        val budget = maxTokensOverride ?: DEFAULT_MAX_CONTEXT_TOKENS
        val before = contextManager.estimateTokens(messages, tools)
        if (before <= budget) {
            return CompactionReport(
                beforeTokens = before, afterTokens = before, compacted = false,
                droppedMessages = emptyList(),
                keptMessages = messages.mapIndexed { i, m -> KeptMessage(i, m.role.name.lowercase(), m.textPreview(), m.textChars()) },
                atomicGroupsKept = groupInfos(messages, kept = true).filter { it.hasToolCall },
                atomicGroupsDropped = emptyList(), messages = messages, summary = null,
            )
        }

        val system: List<ChatMessage> = messages.filter { it.role == ChatMessage.Role.SYSTEM }
        val bodyWithIndex: List<Pair<Int, ChatMessage>> = messages.mapIndexedNotNull { i, m -> if (m.role == ChatMessage.Role.SYSTEM) null else i to m }
        val groups: List<Group> = atomicGroups(bodyWithIndex)

        val summaryText = buildSummary(bodyWithIndex.map { it.second }, fileMap, keyToolResults)
        val summaryMsg = ChatMessage(ChatMessage.Role.SYSTEM, listOf(ContentBlock.Text("[Compacted context — older messages omitted]\n$summaryText")))

        val systemTokens = contextManager.estimateTokens(system, tools)
        val summaryTokens = contextManager.estimateTokens(listOf(summaryMsg), tools)
        var used = systemTokens + summaryTokens
        val minKeep = minOf(keepRecentMessages, groups.size)
        val keptGroups = ArrayList<Group>()
        val droppedGroups = ArrayList<Group>()

        for (g in groups.reversed()) {
            val cost = contextManager.estimateTokens(g.messages, tools)
            val mustKeep = keptGroups.size < minKeep
            if (!mustKeep && used + cost > budget) { droppedGroups.add(0, g); continue }
            keptGroups.add(0, g)
            used += cost
        }

        // last user task is always kept verbatim (in original order)
        val lastUserIdx = bodyWithIndex.indexOfLast { (_, m) -> m.role == ChatMessage.Role.USER && m.blocks.any { it is ContentBlock.Text } }
        if (lastUserIdx >= 0) {
            val keptIdx = keptGroups.flatMap { it.indices.toList() }.toSet()
            val globalIdx = bodyWithIndex[lastUserIdx].first
            if (globalIdx !in keptIdx) {
                val m = bodyWithIndex[lastUserIdx].second
                // remove from dropped report, re-add as kept single-message group at original order
                droppedGroups.removeAll { it.indices.contains(globalIdx) }
                val insertAt = keptGroups.indexOfFirst { it.indices.first() > globalIdx }.let { if (it < 0) keptGroups.size else it }
                keptGroups.add(insertAt, Group(intArrayOf(globalIdx), listOf(m)))
                used += contextManager.estimateTokens(listOf(m), tools)
            }
        }

        val keptFlat = keptGroups.flatMap { g -> g.indices.toList().map { it to g.messages[g.indices.indexOf(it)] } }
        val keptSet = keptFlat.map { it.first }.toSet()

        val droppedMessages = bodyWithIndex.filter { it.first !in keptSet }.map { (idx, m) ->
            val fullText = messageFullText(m)
            DroppedMessage(
                index = idx, role = m.role.name.lowercase(), preview = fullText.preview(80),
                chars = m.textChars(), reason = "over_budget: dropped atomic group", fullText = fullText,
            )
        }
        val keptMessages = keptFlat.map { (idx, m) -> KeptMessage(idx, m.role.name.lowercase(), m.textPreview(80), m.textChars()) }

        val allGroupsInfo = groupInfos(messages, kept = true)
        val infoKept = allGroupsInfo.filter { info -> info.startIndex in keptSet }
        val infoDropped = allGroupsInfo.filter { info -> info.startIndex !in keptSet && info.messageCount > 0 && allIndicesDropped(info, keptSet) }

        val out = ArrayList<ChatMessage>()
        out += system
        out += summaryMsg
        out += keptFlat.map { it.second }

        val after = contextManager.estimateTokens(out, tools)
        return CompactionReport(
            beforeTokens = before, afterTokens = after, compacted = true,
            droppedMessages = droppedMessages, keptMessages = keptMessages,
            atomicGroupsKept = infoKept.filter { it.hasToolCall },
            atomicGroupsDropped = infoDropped.filter { it.hasToolCall },
            messages = out, summary = summaryText,
        )
    }

    private fun allIndicesDropped(info: AtomicGroupInfo, keptSet: Set<Int>): Boolean =
        (info.startIndex until (info.startIndex + info.messageCount)).none { it in keptSet }

    /** assistant(tool_call) 与其后连续的 TOOL 消息合成一个原子组；其余单条成组。 */
    private fun atomicGroups(body: List<Pair<Int, ChatMessage>>): List<Group> {
        val groups = ArrayList<Group>()
        var i = 0
        while (i < body.size) {
            val (idx, m) = body[i]
            val hasCalls = m.role == ChatMessage.Role.ASSISTANT && m.blocks.any { it is ContentBlock.ToolCallBlock }
            if (hasCalls) {
                val inds = ArrayList<Int>(); val msgs = ArrayList<ChatMessage>()
                inds += idx; msgs += m; i++
                while (i < body.size && body[i].second.role == ChatMessage.Role.TOOL) {
                    inds += body[i].first; msgs += body[i].second; i++
                }
                groups += Group(inds.toIntArray(), msgs)
            } else if (m.role == ChatMessage.Role.TOOL) {
                groups += Group(intArrayOf(idx), listOf(m)); i++
            } else {
                groups += Group(intArrayOf(idx), listOf(m)); i++
            }
        }
        return groups
    }

    /** 按原始 messages 的相邻关系重建原子组信息（用于 kept/dropped 展示）。 */
    private fun groupInfos(messages: List<ChatMessage>, kept: Boolean): List<AtomicGroupInfo> {
        val out = ArrayList<AtomicGroupInfo>()
        var i = 0
        while (i < messages.size) {
            val m = messages[i]
            val hasCalls = m.role == ChatMessage.Role.ASSISTANT && m.blocks.any { it is ContentBlock.ToolCallBlock }
            if (hasCalls) {
                var j = i
                while (j + 1 < messages.size && messages[j + 1].role == ChatMessage.Role.TOOL) j++
                val callCount = messages.subList(i, j + 1).sumOf { msg -> msg.blocks.count { it is ContentBlock.ToolCallBlock } }
                val resCount = messages.subList(i, j + 1).sumOf { msg -> msg.blocks.count { it is ContentBlock.ToolResultBlock } }
                out += AtomicGroupInfo(i, j - i + 1, true, callCount, resCount, kept)
                i = j + 1
            } else {
                out += AtomicGroupInfo(i, 1, false, 0, 0, kept)
                i++
            }
        }
        return out
    }

    private fun buildSummary(body: List<ChatMessage>, fileMap: String?, keyToolResults: Map<String, String>): String = buildString {
        val lastUser = body.lastOrNull { it.role == ChatMessage.Role.USER }
            ?.blocks?.filterIsInstance<ContentBlock.Text>()?.joinToString("\n") { it.text }?.take(600)
        if (lastUser != null) append("Current task: $lastUser\n")
        if (body.isNotEmpty()) append("History: ${body.size} messages, ${body.count { it.role == ChatMessage.Role.ASSISTANT }} assistant replies.\n")
        if (!fileMap.isNullOrBlank()) append("File map:\n").append(fileMap.take(900)).append('\n')
        if (keyToolResults.isNotEmpty()) {
            append("Key tool results:\n")
            for ((k, v) in keyToolResults.entries.take(8)) append("- $k: ").append(v.take(220)).append('\n')
        }
        val recentTool = body.filter { it.role == ChatMessage.Role.TOOL }
            .flatMap { it.blocks.filterIsInstance<ContentBlock.ToolResultBlock>() }.takeLast(6)
        for (r in recentTool) {
            val txt = (r.result.content.ifBlank { r.result.error ?: "" }).replace('\n', ' ').take(180)
            append("- tool ${r.result.id} ok=${r.result.ok}: $txt\n")
        }
        if (length > 2400) setLength(2400)
    }

    companion object {
        const val DEFAULT_MAX_CONTEXT_TOKENS = 24_000

        /** 写 `ContextCompacted` 事件到 SessionLog（只写预览，不写 fullText，日志有界）。 */
        fun logCompacted(sessionLog: SessionLog, turn: Int, report: CompactionReport) {
            val droppedJson = buildJsonArrayOfObjects(report.droppedMessages)
            sessionLog.audit("ContextCompacted", mapOf(
                "turn" to turn,
                "beforeTokens" to report.beforeTokens,
                "afterTokens" to report.afterTokens,
                "droppedTokens" to report.droppedTokens,
                "droppedCount" to report.droppedMessages.size,
                "keptCount" to report.keptMessages.size,
                "atomicGroupsKept" to report.atomicGroupsKept.size,
                "atomicGroupsDropped" to report.atomicGroupsDropped.size,
                "dropped" to droppedJson,
            ))
        }

        private fun buildJsonArrayOfObjects(list: List<DroppedMessage>): String =
            list.joinToString(prefix = "[", postfix = "]", separator = ",") { d ->
                buildJsonObject {
                    put("index", d.index); put("role", d.role); put("chars", d.chars)
                    put("preview", d.preview); put("reason", d.reason)
                }.toString()
            }
    }
    // Json import kept for symmetric use by callers reading dropped JSON
    @Suppress("unused")
    private val json = Json
}
