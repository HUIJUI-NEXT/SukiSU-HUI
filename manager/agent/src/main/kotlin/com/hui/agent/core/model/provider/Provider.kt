package com.hui.agent.core.model.provider

import com.hui.agent.core.model.protocol.*

/**
 * Every provider implements this. UI and Agent Core never see provider-native JSON.
 */
interface Provider {
    val id: String
    /** Local inference adapters need no remote credential and may start a same-device runner. */
    val isLocalRuntime: Boolean get() = false
    /** Shown for providers outside the auto-routing pool; never borrow another provider's model. */
    val defaultModelId: String? get() = null

    fun capabilities(): ProviderCapabilities

    /** 是否已具备调用凭据。本地 provider 默认 true；需要 API Key 的 provider 覆盖为 Key 非空。 */
    fun hasCredentials(): Boolean = true

    /** Build provider-specific tool payload from unified specs. */
    fun convertTools(tools: List<ToolSpec>): Any

    /** Build provider-specific message payload from unified messages. */
    fun convertMessages(request: ModelRequest): Any

    /** Stream unified events; providers without streaming emit one TextDelta then Done. */
    fun stream(request: ModelRequest): kotlinx.coroutines.flow.Flow<StreamEvent>

    /** Non-streaming path (used by fallback and by capability=!streaming providers). */
    suspend fun complete(request: ModelRequest): ModelResponse

    fun parseToolCalls(response: ModelResponse): List<ToolCall> = response.toolCalls

    /** Cheap char/4 heuristic; providers can override with a tokenizer. */
    fun estimateTokens(messages: List<ChatMessage>, tools: List<ToolSpec>): Int {
        var chars = 0
        for (m in messages) for (b in m.blocks) when (b) {
            is ContentBlock.Text -> chars += b.text.length
            is ContentBlock.Reasoning -> chars += b.text.length
            is ContentBlock.ToolCallBlock -> chars += b.call.name.length + b.call.args.toString().length
            is ContentBlock.ToolResultBlock -> chars += b.result.content.length
            is ContentBlock.Image -> chars += 1024
        }
        for (t in tools) chars += t.name.length + t.description.length + t.parameters.toString().length
        return (chars / 4).coerceAtLeast(1)
    }
}

/**
 * Prompt-based JSON action protocol for providers without native tool_calling.
 * Output contract: any single fenced json block containing {"tool": "...", "args": {...}}
 * The parser returns null if unparsable -> caller MUST treat as action-extraction
 * failure and run repair retry; never as "done".
 */
object PromptToolProtocol {
    private val fenced = Regex("```(?:json)?\\s*(\\{[\\s\\S]*?})\\s*```", RegexOption.IGNORE_CASE)

    fun buildSystemSuffix(tools: List<ToolSpec>): String = buildString {
        append("\n\n# TOOL PROTOCOL (prompt-based)\n")
        append("You have no native tool calls. To call a tool reply with EXACTLY one fenced JSON block:\n")
        append("```json\n{\"tool\":\"<name>\",\"args\":{...}}\n```\n")
        append("Rules: one tool per reply; args must match schema; if finished reply with plain text containing DONE_MARKER.\n")
        append("Available tools:\n")
        for (t in tools) {
            append("- ").append(t.name).append(": ").append(t.description)
                .append(" | schema=").append(t.parameters).append('\n')
        }
    }

    fun parse(text: String): ParsedAction? {
        val m = fenced.find(text) ?: return null
        return try {
            val el = kotlinx.serialization.json.Json.parseToJsonElement(m.groupValues[1])
            val obj = el as? kotlinx.serialization.json.JsonObject ?: return null
            val tool = obj["tool"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: return null
            val args = obj["args"] as? kotlinx.serialization.json.JsonObject
                ?: kotlinx.serialization.json.JsonObject(emptyMap())
            ParsedAction(tool, args)
        } catch (e: Exception) { null }
    }

    data class ParsedAction(val tool: String, val args: kotlinx.serialization.json.JsonObject)
}
