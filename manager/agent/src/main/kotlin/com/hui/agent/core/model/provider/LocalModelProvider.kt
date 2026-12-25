package com.hui.agent.core.model.provider

import com.hui.agent.core.model.protocol.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * llama.cpp server (llama-server / llama.cpp's OpenAI-compatible endpoint, /v1/chat/completions).
 * Also serves LM Studio / vLLM / generic local OpenAI-compatible servers.
 */
object LlamaCppProvider {
    fun create(
        id: String = "llamacpp",
        baseUrl: String = "http://127.0.0.1:8080",
        model: String = "local",
        contextWindow: Int = 32_000,
        toolCalling: Boolean = true,
    ): Provider = object : Provider by OpenAICompatibleProvider(
        id = id,
        baseUrl = baseUrl.trim().trimEnd('/').removeSuffix("/chat/completions").removeSuffix("/v1") + "/v1",
        apiKeyProvider = { "sk-local" },
        model = model,
        caps = ProviderCapabilities(
            toolCalling = toolCalling, parallelToolCalls = false, streaming = true,
            vision = false, reasoning = true, contextWindow = contextWindow,
            promptCache = true, jsonMode = true,
        ),
    ) { override val isLocalRuntime: Boolean get() = true }
}

/**
 * On-device inference bridge for MNN / LiteRT / llama.cpp JNI.
 * The native engine implements LocalEngine; the provider maps unified protocol <-> engine calls.
 * Loaded lazily: only used when the user installs a local model pack (no network needed).
 */
interface LocalEngine {
    fun isReady(): Boolean
    suspend fun generate(
        system: String?,
        messages: List<ChatMessage>,
        tools: List<ToolSpec>,
        temperature: Double,
        maxTokens: Int,
        onToken: (String) -> Unit,
        onReasoning: (String) -> Unit = {},
    ): LocalGenResult

    data class LocalGenResult(
        val text: String,
        val toolCalls: List<ToolCall>,
        val inputTokens: Int,
        val outputTokens: Int,
        val finish: FinishReason,
    )
}

class LocalModelProvider(
    override val id: String,
    private val engine: LocalEngine,
    private val contextWindow: Int = 16_000,
    private val supportsTools: Boolean = true,
    private val supportsVision: Boolean = false,
) : Provider {

    override fun capabilities() = ProviderCapabilities(
        toolCalling = supportsTools, parallelToolCalls = false, streaming = true,
        vision = supportsVision, reasoning = true, contextWindow = contextWindow,
        promptCache = false, jsonMode = true,
    )

    override fun convertTools(tools: List<ToolSpec>): Any = tools
    override fun convertMessages(request: ModelRequest): Any = request.messages

    override fun stream(request: ModelRequest): Flow<StreamEvent> = flow {
        try {
            val r = complete(request)
            for (b in r.contentBlocks) when (b) {
                is ContentBlock.Text -> emit(StreamEvent.TextDelta(b.text))
                is ContentBlock.Reasoning -> emit(StreamEvent.ReasoningDelta(b.text))
                is ContentBlock.ToolCallBlock -> emit(StreamEvent.ToolCallComplete(b.call))
                else -> Unit
            }
            emit(StreamEvent.UsageReport(r.usage))
            emit(StreamEvent.Done(r.finishReason))
        } catch (e: Exception) {
            emit(StreamEvent.Failure(e.message ?: "local engine error"))
        }
    }

    override suspend fun complete(request: ModelRequest): ModelResponse {
        if (!engine.isReady()) throw ProviderException("local engine not loaded", retryable = false)
        val sys = buildString {
            request.systemPrompt?.let { append(it) }
            request.messages.filter { it.role == ChatMessage.Role.SYSTEM }.forEach {
                if (isNotEmpty()) append("\n\n")
                append(it.blocks.filterIsInstance<ContentBlock.Text>().joinToString("\n") { b -> b.text })
            }
        }
        val res = engine.generate(sys, request.messages, request.tools, request.temperature, request.maxTokens, {})
        val blocks = ArrayList<ContentBlock>()
        if (res.text.isNotBlank()) blocks += ContentBlock.Text(res.text)
        for (c in res.toolCalls) blocks += ContentBlock.ToolCallBlock(c)
        return ModelResponse(blocks, res.toolCalls, res.finish, Usage(res.inputTokens, res.outputTokens))
    }
}
