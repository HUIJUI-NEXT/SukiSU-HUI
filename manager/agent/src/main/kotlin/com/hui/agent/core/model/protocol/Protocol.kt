package com.hui.agent.core.model.protocol

import kotlinx.serialization.json.JsonObject

/**
 * Unified internal protocol. No provider-native shape leaks past this file.
 * ContentBlock / ToolSpec / ToolCall / ToolResult / ModelRequest / ModelResponse / StreamEvent.
 */
sealed class ContentBlock {
    data class Text(val text: String) : ContentBlock()
    data class Image(val mediaType: String, val dataUrl: String) : ContentBlock()
    data class ToolCallBlock(val call: ToolCall) : ContentBlock()
    data class ToolResultBlock(val result: ToolResult) : ContentBlock()
    data class Reasoning(val text: String) : ContentBlock()
}

enum class SideEffect {
    READ_ONLY, PLANNING, BOOKKEEPING, WORLD_MUTATING, IRREVERSIBLE
}

data class ToolSpec(
    val name: String,
    val description: String,
    val parameters: JsonObject,
    val sideEffect: SideEffect,
    val requiresConfirmation: Boolean,
)

data class ToolCall(
    val id: String,
    val name: String,
    val args: JsonObject,
)

data class ToolResult(
    val id: String,
    val ok: Boolean,
    val content: String,
    val error: String? = null,
    val artifacts: List<String> = emptyList(),
)

data class ChatMessage(
    val role: Role,
    val blocks: List<ContentBlock>,
) {
    enum class Role { SYSTEM, USER, ASSISTANT, TOOL }

    companion object {
        fun system(text: String) = ChatMessage(Role.SYSTEM, listOf(ContentBlock.Text(text)))
        fun user(text: String) = ChatMessage(Role.USER, listOf(ContentBlock.Text(text)))
        fun assistant(vararg blocks: ContentBlock) = ChatMessage(Role.ASSISTANT, blocks.toList())
    }
}

data class ModelRequest(
    val messages: List<ChatMessage>,
    val tools: List<ToolSpec>,
    val systemPrompt: String? = null,
    val temperature: Double = 0.2,
    val maxTokens: Int = 4096,
    val stream: Boolean = true,
    val metadata: Map<String, String> = emptyMap(),
    /** 路由选中的模型 id；OpenAI 兼容 provider 优先用它，支持同一供应商下多模型并存。 */
    val modelOverride: String? = null,
)

data class Usage(val inputTokens: Int = 0, val outputTokens: Int = 0) {
    val total: Int get() = inputTokens + outputTokens
}

enum class FinishReason { STOP, LENGTH, TOOL_CALLS, ERROR, CANCELLED }

data class ModelResponse(
    val contentBlocks: List<ContentBlock>,
    val toolCalls: List<ToolCall>,
    val finishReason: FinishReason,
    val usage: Usage,
    val raw: String? = null,
)

/** Unified streaming event stream returned by every Provider.stream(). */
sealed class StreamEvent {
    data class TextDelta(val text: String) : StreamEvent()
    data class ReasoningDelta(val text: String) : StreamEvent()
    data class ToolCallDelta(val id: String, val name: String, val argsJsonDelta: String) : StreamEvent()
    data class ToolCallComplete(val call: ToolCall) : StreamEvent()
    data class UsageReport(val usage: Usage) : StreamEvent()
    data class Done(val finishReason: FinishReason) : StreamEvent()
    data class Failure(val message: String) : StreamEvent()
}

data class ProviderCapabilities(
    val toolCalling: Boolean,
    val parallelToolCalls: Boolean,
    val streaming: Boolean,
    val vision: Boolean,
    val reasoning: Boolean,
    val contextWindow: Int,
    val promptCache: Boolean,
    val jsonMode: Boolean,
)

/** Common error surface so the router can decide fallback / retry. */
class ProviderException(
    message: String,
    val retryable: Boolean = false,
    val httpCode: Int? = null,
    cause: Throwable? = null,
) : Exception(message, cause)
