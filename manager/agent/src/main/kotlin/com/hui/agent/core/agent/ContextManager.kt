package com.hui.agent.core.agent

import com.hui.agent.core.model.protocol.*

data class CompactionResult(
    val messages: List<ChatMessage>,
    val compacted: Boolean,
    val droppedMessages: Int,
    val summary: String?,
    val estimatedTokens: Int,
)

/**
 * Token estimation + history compaction.
 * Guarantees:
 *  - system prompt always kept first
 *  - last user task kept
 *  - file map + key tool result summaries kept
 *  - a TOOL message is never separated from the ASSISTANT tool_call that produced it
 */
class ContextManager(
    private val maxContextTokens: Int = 24_000,
    private val keepRecentMessages: Int = 12,
    private val maxSummaryChars: Int = 2_400,
) {
    fun estimateTokens(messages: List<ChatMessage>, tools: List<ToolSpec> = emptyList()): Int {
        var chars = 0
        for (m in messages) for (b in m.blocks) chars += when (b) {
            is ContentBlock.Text -> b.text.length
            is ContentBlock.Reasoning -> b.text.length
            is ContentBlock.ToolCallBlock -> b.call.name.length + b.call.args.toString().length + 16
            is ContentBlock.ToolResultBlock -> b.result.content.length + (b.result.error?.length ?: 0)
            is ContentBlock.Image -> 1024
        }
        for (t in tools) chars += t.name.length + t.description.length + t.parameters.toString().length
        return (chars / 4).coerceAtLeast(1)
    }

    /**
     * Compact `messages` into a window that fits maxContextTokens.
     * When it doesn't fit: build a synthetic summary system message (task + file map +
     * key tool results) followed by whole atomic message groups from the tail.
     */
    fun compact(
        messages: List<ChatMessage>,
        tools: List<ToolSpec> = emptyList(),
        fileMap: String? = null,
        keyToolResults: Map<String, String> = emptyMap(),
        maxTokensOverride: Int? = null,
    ): CompactionResult {
        val budget = maxTokensOverride ?: maxContextTokens
        val before = estimateTokens(messages, tools)
        if (before <= budget) return CompactionResult(messages, false, 0, null, before)

        val system = messages.filter { it.role == ChatMessage.Role.SYSTEM }
        val body = messages.filter { it.role != ChatMessage.Role.SYSTEM }
        val groups = atomicGroups(body)

        val lastUser = body.lastOrNull { it.role == ChatMessage.Role.USER && it.blocks.any { b -> b is ContentBlock.Text } }
        val summaryText = buildSummary(body, fileMap, keyToolResults)
        val summaryMsg = ChatMessage(
            ChatMessage.Role.SYSTEM,
            listOf(ContentBlock.Text("[Compacted context — older messages omitted]\n$summaryText")),
        )

        val kept = ArrayList<List<ChatMessage>>()
        var used = system.sumOf { estimateTokens(listOf(it), tools) } + estimateTokens(listOf(summaryMsg), tools)
        var dropped = 0
        for (g in groups.reversed()) {
            val cost = estimateTokens(g, tools)
            if (kept.size >= keepRecentMessages.coerceAtMost(groups.size) && used + cost > budget) { dropped += g.size; continue }
            if (used + cost > budget && kept.isNotEmpty()) { dropped += g.size; continue }
            kept.add(0, g); used += cost
        }
        // The most recent user task is always retained verbatim.
        val keptFlat = kept.flatten().toMutableList()
        if (lastUser != null && keptFlat.none { it === lastUser }) {
            val idx = keptFlat.indexOfFirst { it.role == ChatMessage.Role.USER }.let { if (it < 0) 0 else it }
            keptFlat.add(idx, lastUser)
            used += estimateTokens(listOf(lastUser), tools)
        }

        val out = ArrayList<ChatMessage>()
        out += system
        out += summaryMsg
        out += keptFlat
        return CompactionResult(out, true, dropped, summaryText, used)
    }

    /** Groups where an ASSISTANT message carrying tool calls stays glued to its following TOOL results. */
    private fun atomicGroups(body: List<ChatMessage>): List<List<ChatMessage>> {
        val groups = ArrayList<List<ChatMessage>>()
        var i = 0
        while (i < body.size) {
            val m = body[i]
            val hasCalls = m.role == ChatMessage.Role.ASSISTANT && m.blocks.any { it is ContentBlock.ToolCallBlock }
            if (hasCalls) {
                val g = ArrayList<ChatMessage>(); g += m; i++
                while (i < body.size && body[i].role == ChatMessage.Role.TOOL) { g += body[i]; i++ }
                groups += g
            } else if (m.role == ChatMessage.Role.TOOL) {
                // orphan tool result (should not happen) — keep alone
                groups += listOf(m); i++
            } else { groups += listOf(m); i++ }
        }
        return groups
    }

    private fun buildSummary(body: List<ChatMessage>, fileMap: String?, keyToolResults: Map<String, String>): String = buildString {
        val lastUser = body.lastOrNull { it.role == ChatMessage.Role.USER }
            ?.blocks?.filterIsInstance<ContentBlock.Text>()?.joinToString("\n") { it.text }?.take(600)
        if (lastUser != null) append("Current task: $lastUser\n")
        if (body.isNotEmpty()) append("History: ${body.size} messages, ${body.count { it.role == ChatMessage.Role.ASSISTANT }} assistant replies.\n")
        if (!fileMap.isNullOrBlank()) {
            append("File map:\n").append(fileMap.take(900)).append('\n')
        }
        if (keyToolResults.isNotEmpty()) {
            append("Key tool results:\n")
            for ((k, v) in keyToolResults.entries.take(8)) append("- $k: ").append(v.take(220)).append('\n')
        }
        // Last few tool results from history as a fallback summary
        val recentTool = body.filter { it.role == ChatMessage.Role.TOOL }
            .flatMap { it.blocks.filterIsInstance<ContentBlock.ToolResultBlock>() }.takeLast(6)
        for (r in recentTool) {
            val txt = (r.result.content.ifBlank { r.result.error ?: "" }).replace('\n', ' ').take(180)
            append("- tool ${r.result.id} ok=${r.result.ok}: $txt\n")
        }
        while (length > maxSummaryChars) setLength(maxSummaryChars)
    }

    companion object {
        /** Rough cost estimate used by the router for context-window candidates. */
        fun estimate(request: ModelRequest): Int {
            val cm = ContextManager()
            return cm.estimateTokens(request.messages, request.tools)
        }
    }
}
