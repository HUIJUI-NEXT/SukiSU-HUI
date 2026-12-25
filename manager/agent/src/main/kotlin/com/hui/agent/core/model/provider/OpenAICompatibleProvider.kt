package com.hui.agent.core.model.provider

import com.hui.agent.core.model.protocol.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * One provider for the whole OpenAI-compatible family:
 * OpenAI, DeepSeek, Moonshot, Qwen(DashScope compat), Groq, OpenRouter, vLLM, LM Studio.
 * Only base_url + auth + model differ; capability flags are injected by the registry.
 */
class OpenAICompatibleProvider(
    override val id: String,
    private val baseUrl: String,          // e.g. https://api.deepseek.com/v1
    private val apiKeyProvider: () -> String?,
    private val model: String,
    private val caps: ProviderCapabilities,
    private val extraHeaders: Map<String, String> = emptyMap(),
    /** 动态模型：模型页/小栎 API 页导入新模型后无需重建 Provider 即可生效。 */
    private val modelProvider: (() -> String?)? = null,
    /** 按模型选 Key：同一小栎供应商下 DeepSeek / GPT 分组各用各的 Key。 */
    private val apiKeyForModel: ((String?) -> String?)? = null,
) : Provider {

    private val root = baseUrl.trim().trimEnd('/').removeSuffix("/chat/completions")
    override val defaultModelId get() = effectiveModel()
    override val isLocalRuntime: Boolean get() = id in setOf("vllm", "lmstudio")

    private fun effectiveModel(): String =
        modelProvider?.invoke()?.takeIf { it.isNotBlank() } ?: model

    override fun capabilities(): ProviderCapabilities = caps

    override fun hasCredentials(): Boolean = !apiKeyProvider().isNullOrBlank()

    override fun convertTools(tools: List<ToolSpec>): Any = buildJsonArray {
        for (t in tools) addJsonObject {
            put("type", "function")
            putJsonObject("function") {
                put("name", t.name)
                put("description", t.description)
                put("parameters", t.parameters)
            }
        }
    }

    override fun convertMessages(request: ModelRequest): Any = buildJsonArray {
        val sys = buildString {
            request.systemPrompt?.let { append(it) }
            request.messages.filter { it.role == ChatMessage.Role.SYSTEM }.forEach {
                if (isNotEmpty()) append("\n\n")
                append(it.blocks.filterIsInstance<ContentBlock.Text>().joinToString("\n") { b -> b.text })
            }
        }
        if (sys.isNotBlank()) addJsonObject { put("role", "system"); put("content", sys) }

        for (m in request.messages) {
            when (m.role) {
                ChatMessage.Role.SYSTEM -> Unit
                ChatMessage.Role.USER -> addJsonObject {
                    put("role", "user")
                    val images = m.blocks.filterIsInstance<ContentBlock.Image>()
                    if (images.isEmpty()) {
                        put("content", m.blocks.filterIsInstance<ContentBlock.Text>().joinToString("\n") { it.text })
                    } else if (caps.vision) {
                        putJsonArray("content") {
                            for (b in m.blocks) when (b) {
                                is ContentBlock.Text -> addJsonObject {
                                    put("type", "text"); put("text", b.text)
                                }
                                is ContentBlock.Image -> addJsonObject {
                                    put("type", "image_url")
                                    putJsonObject("image_url") { put("url", b.dataUrl) }
                                }
                                else -> Unit
                            }
                        }
                    } else {
                        put("content", m.blocks.filterIsInstance<ContentBlock.Text>().joinToString("\n") { it.text } +
                            "\n[image omitted: provider has no vision]")
                    }
                }
                ChatMessage.Role.ASSISTANT -> addJsonObject {
                    put("role", "assistant")
                    val text = m.blocks.filterIsInstance<ContentBlock.Text>().joinToString("\n") { it.text }
                    val calls = m.blocks.filterIsInstance<ContentBlock.ToolCallBlock>().map { it.call }
                    if (text.isNotEmpty()) put("content", text) else put("content", JsonNull)
                    if (calls.isNotEmpty()) putJsonArray("tool_calls") {
                        for (c in calls) addJsonObject {
                            put("id", c.id)
                            put("type", "function")
                            putJsonObject("function") {
                                put("name", c.name)
                                put("arguments", c.args.toString())
                            }
                        }
                    }
                }
                ChatMessage.Role.TOOL -> {
                    for (b in m.blocks.filterIsInstance<ContentBlock.ToolResultBlock>()) addJsonObject {
                        put("role", "tool")
                        put("tool_call_id", b.result.id)
                        put("content", b.result.content.ifEmpty { b.result.error ?: "" })
                    }
                }
            }
        }
    }

    private fun buildBody(request: ModelRequest, stream: Boolean): String {
        val body = buildJsonObject {
            put("model", request.modelOverride?.takeIf { it.isNotBlank() } ?: effectiveModel())
            put("messages", convertMessages(request) as JsonArray)
            put("temperature", request.temperature)
            put("max_tokens", request.maxTokens)
            put("stream", stream)
            if (stream) putJsonObject("stream_options") { put("include_usage", true) }
            val tools = request.tools
            if (tools.isNotEmpty() && caps.toolCalling) put("tools", convertTools(tools) as JsonArray)
            if (caps.jsonMode) putJsonObject("response_format") { put("type", "json_object") }
        }
        return body.toString()
    }

    private fun httpRequest(request: ModelRequest, stream: Boolean): Request {
        val b = Request.Builder()
            .url("$root/chat/completions")
            .post(buildBody(request, stream).toRequestBody(Http.JSON))
            .header("Content-Type", "application/json")
        val effectiveModelId = request.modelOverride?.takeIf { it.isNotBlank() } ?: effectiveModel()
        val key = apiKeyForModel?.invoke(effectiveModelId)?.takeIf { it.isNotBlank() } ?: apiKeyProvider()
        key?.takeIf { it.isNotBlank() }?.let { b.header("Authorization", "Bearer $it") }
        extraHeaders.forEach { (k, v) -> b.header(k, v) }
        return b.build()
    }

    override fun stream(request: ModelRequest): Flow<StreamEvent> = flow {
        if (!caps.streaming) {
            val r = complete(request)
            for (b in r.contentBlocks) when (b) {
                is ContentBlock.Text -> emit(StreamEvent.TextDelta(b.text))
                is ContentBlock.Reasoning -> emit(StreamEvent.ReasoningDelta(b.text))
                else -> Unit
            }
            for (c in r.toolCalls) emit(StreamEvent.ToolCallComplete(c))
            emit(StreamEvent.UsageReport(r.usage))
            emit(StreamEvent.Done(r.finishReason))
            return@flow
        }
        val call = Http.client.newCall(httpRequest(request, stream = true))
        try {
            val resp = call.execute()
            if (!resp.isSuccessful) {
                val err = resp.body?.string()?.take(600) ?: ""
                emit(StreamEvent.Failure("HTTP ${resp.code}: $err"))
                return@flow
            }
            val src = resp.body?.source()
            if (src == null) { emit(StreamEvent.Failure("empty body")); return@flow }

            val toolAcc = LinkedHashMap<Int, ToolAcc>()
            var usage = Usage()
            var finish = FinishReason.STOP

            while (true) {
                val line = src.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val payload = line.removePrefix("data:").trim()
                if (payload.isEmpty()) continue
                if (payload == "[DONE]") break
                val obj = try { Json.parseToJsonElement(payload).jsonObject } catch (e: Exception) { continue }

                (obj["usage"] as? JsonObject)?.let { io ->
                    usage = Usage(
                        (io["prompt_tokens"] as? JsonPrimitive)?.intOrNull ?: usage.inputTokens,
                        (io["completion_tokens"] as? JsonPrimitive)?.intOrNull ?: usage.outputTokens,
                    )
                }
                val choice = (obj["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: continue
                val delta = choice["delta"] as? JsonObject ?: JsonObject(emptyMap())

                (delta["content"] as? JsonPrimitive)?.contentOrNull?.let { if (it.isNotEmpty()) emit(StreamEvent.TextDelta(it)) }
                ((delta["reasoning_content"] as? JsonPrimitive) ?: (delta["reasoning"] as? JsonPrimitive))?.contentOrNull?.let {
                    if (it.isNotEmpty()) emit(StreamEvent.ReasoningDelta(it))
                }

                (delta["tool_calls"] as? JsonArray)?.forEach { tcEl ->
                    val tc = tcEl as? JsonObject ?: return@forEach
                    val idx = (tc["index"] as? JsonPrimitive)?.intOrNull ?: 0
                    val acc = toolAcc.getOrPut(idx) { ToolAcc() }
                    (tc["id"] as? JsonPrimitive)?.contentOrNull?.let { acc.id = it }
                    (tc["function"] as? JsonObject)?.let { f ->
                        (f["name"] as? JsonPrimitive)?.contentOrNull?.let { acc.name = it }
                        (f["arguments"] as? JsonPrimitive)?.contentOrNull?.let {
                            acc.args.append(it)
                            emit(StreamEvent.ToolCallDelta(acc.id, acc.name, it))
                        }
                    }
                }

                (choice["finish_reason"] as? JsonPrimitive)?.contentOrNull?.let { fr ->
                    finish = when (fr) {
                        "tool_calls", "function_call" -> FinishReason.TOOL_CALLS
                        "length" -> FinishReason.LENGTH
                        else -> FinishReason.STOP
                    }
                }
            }

            for (acc in toolAcc.values) {
                val args = try { Json.parseToJsonElement(acc.args.toString()).jsonObject } catch (e: Exception) { JsonObject(emptyMap()) }
                emit(StreamEvent.ToolCallComplete(ToolCall(acc.id.ifEmpty { "call_${acc.name}" }, acc.name, args)))
            }
            if (toolAcc.isNotEmpty()) finish = FinishReason.TOOL_CALLS
            emit(StreamEvent.UsageReport(usage))
            emit(StreamEvent.Done(finish))
        } catch (e: Exception) {
            emit(StreamEvent.Failure("transport: ${e.message}"))
        } finally {
            call.cancel()
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun complete(request: ModelRequest): ModelResponse = withContext(Dispatchers.IO) {
        val call = Http.client.newCall(httpRequest(request, stream = false))
        try {
            call.execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (!resp.isSuccessful) throw ProviderException("HTTP ${resp.code}: ${text.take(400)}", retryable = resp.code in 429..503 || resp.code >= 500, httpCode = resp.code)
                val root = Json.parseToJsonElement(text).jsonObject
                val choice = ((root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject) ?: throw ProviderException("no choices")
                val msg = choice["message"] as? JsonObject ?: JsonObject(emptyMap())
                val blocks = ArrayList<ContentBlock>()
                (msg["content"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { blocks += ContentBlock.Text(it) }
                (msg["reasoning_content"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { blocks += ContentBlock.Reasoning(it) }
                val calls = ArrayList<ToolCall>()
                (msg["tool_calls"] as? JsonArray)?.forEach { tcEl ->
                    val tc = tcEl as? JsonObject ?: return@forEach
                    val fn = tc["function"] as? JsonObject ?: return@forEach
                    val name = (fn["name"] as? JsonPrimitive)?.contentOrNull ?: return@forEach
                    val args = try { Json.parseToJsonElement((fn["arguments"] as? JsonPrimitive)?.contentOrNull ?: "{}").jsonObject } catch (e: Exception) { JsonObject(emptyMap()) }
                    val call2 = ToolCall((tc["id"] as? JsonPrimitive)?.contentOrNull ?: "call_$name", name, args)
                    calls += call2
                    blocks += ContentBlock.ToolCallBlock(call2)
                }
                val u = root["usage"] as? JsonObject
                val usage = Usage(
                    (u?.get("prompt_tokens") as? JsonPrimitive)?.intOrNull ?: 0,
                    (u?.get("completion_tokens") as? JsonPrimitive)?.intOrNull ?: 0,
                )
                val finish = when ((choice["finish_reason"] as? JsonPrimitive)?.contentOrNull) {
                    "tool_calls" -> FinishReason.TOOL_CALLS
                    "length" -> FinishReason.LENGTH
                    else -> FinishReason.STOP
                }
                ModelResponse(blocks, calls, finish, usage, raw = text)
            }
        } catch (e: ProviderException) { throw e }
        catch (e: Exception) { throw ProviderException("transport: ${e.message}", retryable = true, cause = e) }
    }

    private class ToolAcc { var id: String = ""; var name: String = ""; val args = StringBuilder() }
}
