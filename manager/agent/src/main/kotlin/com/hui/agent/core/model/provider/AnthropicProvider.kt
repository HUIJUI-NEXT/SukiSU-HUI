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

/** Anthropic Messages API (claude-*). Native tool_use / tool_result, SSE streaming. */
class AnthropicProvider(
    override val id: String,
    private val baseUrl: String,
    private val apiKeyProvider: () -> String?,
    private val model: String,
    private val contextWindow: Int = 200_000,
    private val version: String = "2023-06-01",
) : Provider {

    private val root = baseUrl.trim().trimEnd('/').removeSuffix("/messages").removeSuffix("/v1")
    override val defaultModelId get() = model

    override fun capabilities() = ProviderCapabilities(
        toolCalling = true, parallelToolCalls = true, streaming = true, vision = true,
        reasoning = true, contextWindow = contextWindow, promptCache = true, jsonMode = false,
    )

    override fun hasCredentials(): Boolean = !apiKeyProvider().isNullOrBlank()

    override fun convertTools(tools: List<ToolSpec>): Any = buildJsonArray {
        for (t in tools) addJsonObject {
            put("name", t.name)
            put("description", t.description)
            put("input_schema", t.parameters)
        }
    }

    override fun convertMessages(request: ModelRequest): Any = buildJsonArray {
        for (m in request.messages) {
            when (m.role) {
                ChatMessage.Role.SYSTEM -> Unit
                ChatMessage.Role.USER -> addJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        for (b in m.blocks) when (b) {
                            is ContentBlock.Text -> addJsonObject { put("type", "text"); put("text", b.text) }
                            is ContentBlock.Image -> addJsonObject {
                                put("type", "image")
                                putJsonObject("source") {
                                    put("type", "base64")
                                    put("media_type", b.mediaType)
                                    put("data", b.dataUrl.substringAfter("base64,", b.dataUrl))
                                }
                            }
                            is ContentBlock.ToolResultBlock -> addJsonObject {
                                put("type", "tool_result")
                                put("tool_use_id", b.result.id)
                                put("content", b.result.content.ifEmpty { b.result.error ?: "" })
                                put("is_error", !b.result.ok)
                            }
                            else -> Unit
                        }
                    }
                }
                ChatMessage.Role.ASSISTANT -> addJsonObject {
                    put("role", "assistant")
                    putJsonArray("content") {
                        for (b in m.blocks) when (b) {
                            is ContentBlock.Text -> addJsonObject { put("type", "text"); put("text", b.text) }
                            is ContentBlock.ToolCallBlock -> addJsonObject {
                                put("type", "tool_use")
                                put("id", b.call.id)
                                put("name", b.call.name)
                                put("input", b.call.args)
                            }
                            else -> Unit
                        }
                    }
                }
                ChatMessage.Role.TOOL -> addJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        for (b in m.blocks.filterIsInstance<ContentBlock.ToolResultBlock>()) addJsonObject {
                            put("type", "tool_result")
                            put("tool_use_id", b.result.id)
                            put("content", b.result.content.ifEmpty { b.result.error ?: "" })
                            put("is_error", !b.result.ok)
                        }
                    }
                }
            }
        }
    }

    private fun body(request: ModelRequest, stream: Boolean): String = buildJsonObject {
        put("model", request.modelOverride?.takeIf { it.isNotBlank() } ?: model)
        put("max_tokens", request.maxTokens)
        put("temperature", request.temperature)
        put("stream", stream)
        val sys = buildString {
            request.systemPrompt?.let { append(it) }
            request.messages.filter { it.role == ChatMessage.Role.SYSTEM }.forEach {
                if (isNotEmpty()) append("\n\n")
                append(it.blocks.filterIsInstance<ContentBlock.Text>().joinToString("\n") { b -> b.text })
            }
        }
        if (sys.isNotBlank()) put("system", sys)
        put("messages", convertMessages(request) as JsonArray)
        if (request.tools.isNotEmpty()) put("tools", convertTools(request.tools) as JsonArray)
    }.toString()

    private fun httpRequest(request: ModelRequest, stream: Boolean): Request {
        val b = Request.Builder()
            .url(if (root.endsWith("/v1")) "$root/messages" else "$root/v1/messages")
            .header("content-type", "application/json")
            .header("x-api-key", apiKeyProvider() ?: "")
            .header("anthropic-version", version)
            .header("anthropic-beta", "prompt-caching-2024-07-31")
            .post(body(request, stream).toRequestBody(Http.JSON))
        return b.build()
    }

    override fun stream(request: ModelRequest): Flow<StreamEvent> = flow {
        val call = Http.client.newCall(httpRequest(request, stream = true))
        try {
            val resp = call.execute()
            if (!resp.isSuccessful) {
                emit(StreamEvent.Failure("HTTP ${resp.code}: ${resp.body?.string()?.take(400)}"))
                return@flow
            }
            val src = resp.body?.source() ?: run { emit(StreamEvent.Failure("empty")); return@flow }

            var usage = Usage()
            val blockTypes = HashMap<Int, String>()
            val blockIds = HashMap<Int, String>()
            val blockNames = HashMap<Int, String>()
            val blockJson = HashMap<Int, StringBuilder>()
            var stopReason: String? = null

            while (true) {
                val line = src.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val payload = line.removePrefix("data:").trim()
                val obj = try { Json.parseToJsonElement(payload).jsonObject } catch (e: Exception) { continue }
                when (obj["type"]?.jsonPrimitive?.contentOrNull) {
                    "message_start" -> {
                        val u = obj["message"]?.jsonObject?.get("usage")?.jsonObject
                        usage = Usage(
                            u?.get("input_tokens")?.jsonPrimitive?.intOrNull ?: 0,
                            u?.get("output_tokens")?.jsonPrimitive?.intOrNull ?: 0,
                        )
                    }
                    "content_block_start" -> {
                        val idx = obj["index"]?.jsonPrimitive?.intOrNull ?: 0
                        val cb = obj["content_block"]?.jsonObject
                        val type = cb?.get("type")?.jsonPrimitive?.contentOrNull ?: ""
                        blockTypes[idx] = type
                        if (type == "tool_use") {
                            blockIds[idx] = cb?.get("id")?.jsonPrimitive?.contentOrNull ?: "tool_$idx"
                            blockNames[idx] = cb?.get("name")?.jsonPrimitive?.contentOrNull ?: ""
                            blockJson[idx] = StringBuilder()
                            emit(StreamEvent.ToolCallDelta(blockIds[idx]!!, blockNames[idx]!!, ""))
                        }
                    }
                    "content_block_delta" -> {
                        val idx = obj["index"]?.jsonPrimitive?.intOrNull ?: 0
                        val d = obj["delta"]?.jsonObject
                        when (d?.get("type")?.jsonPrimitive?.contentOrNull) {
                            "text_delta" -> d["text"]?.jsonPrimitive?.contentOrNull?.let { emit(StreamEvent.TextDelta(it)) }
                            "thinking_delta" -> d["thinking"]?.jsonPrimitive?.contentOrNull?.let { emit(StreamEvent.ReasoningDelta(it)) }
                            "input_json_delta" -> {
                                val part = d["partial_json"]?.jsonPrimitive?.contentOrNull ?: ""
                                blockJson.getOrPut(idx) { StringBuilder() }.append(part)
                                emit(StreamEvent.ToolCallDelta(blockIds[idx] ?: "tool_$idx", blockNames[idx] ?: "", part))
                            }
                        }
                    }
                    "content_block_stop" -> {
                        val idx = obj["index"]?.jsonPrimitive?.intOrNull ?: 0
                        if (blockTypes[idx] == "tool_use") {
                            val args = try {
                                Json.parseToJsonElement(blockJson[idx]?.toString()?.ifBlank { "{}" } ?: "{}").jsonObject
                            } catch (e: Exception) { JsonObject(emptyMap()) }
                            emit(StreamEvent.ToolCallComplete(ToolCall(blockIds[idx] ?: "tool_$idx", blockNames[idx] ?: "", args)))
                        }
                    }
                    "message_delta" -> {
                        stopReason = obj["delta"]?.jsonObject?.get("stop_reason")?.jsonPrimitive?.contentOrNull
                        obj["usage"]?.jsonObject?.get("output_tokens")?.jsonPrimitive?.intOrNull?.let {
                            usage = usage.copy(outputTokens = it)
                        }
                    }
                    "message_stop" -> Unit
                    "error" -> emit(StreamEvent.Failure(obj["error"]?.jsonObject?.toString() ?: "anthropic error"))
                }
            }
            val finish = when (stopReason) {
                "tool_use" -> FinishReason.TOOL_CALLS
                "max_tokens" -> FinishReason.LENGTH
                else -> FinishReason.STOP
            }
            emit(StreamEvent.UsageReport(usage))
            emit(StreamEvent.Done(finish))
        } catch (e: Exception) {
            emit(StreamEvent.Failure("transport: ${e.message}"))
        } finally { call.cancel() }
    }.flowOn(Dispatchers.IO)

    override suspend fun complete(request: ModelRequest): ModelResponse = withContext(Dispatchers.IO) {
        val call = Http.client.newCall(httpRequest(request, stream = false))
        try {
            call.execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (!resp.isSuccessful) throw ProviderException("HTTP ${resp.code}: ${text.take(400)}", retryable = resp.code == 429 || resp.code >= 500, httpCode = resp.code)
                val root = Json.parseToJsonElement(text).jsonObject
                val blocks = ArrayList<ContentBlock>()
                val calls = ArrayList<ToolCall>()
                root["content"]?.jsonArray?.forEach { el ->
                    val o = el.jsonObject
                    when (o["type"]?.jsonPrimitive?.contentOrNull) {
                        "text" -> blocks += ContentBlock.Text(o["text"]?.jsonPrimitive?.contentOrNull ?: "")
                        "thinking" -> blocks += ContentBlock.Reasoning(o["thinking"]?.jsonPrimitive?.contentOrNull ?: "")
                        "tool_use" -> {
                            val c = ToolCall(
                                o["id"]?.jsonPrimitive?.contentOrNull ?: "tool_${calls.size}",
                                o["name"]?.jsonPrimitive?.contentOrNull ?: "",
                                o["input"]?.jsonObject ?: JsonObject(emptyMap()),
                            )
                            calls += c; blocks += ContentBlock.ToolCallBlock(c)
                        }
                    }
                }
                val u = root["usage"]?.jsonObject
                val usage = Usage(
                    u?.get("input_tokens")?.jsonPrimitive?.intOrNull ?: 0,
                    u?.get("output_tokens")?.jsonPrimitive?.intOrNull ?: 0,
                )
                val finish = when (root["stop_reason"]?.jsonPrimitive?.contentOrNull) {
                    "tool_use" -> FinishReason.TOOL_CALLS
                    "max_tokens" -> FinishReason.LENGTH
                    else -> FinishReason.STOP
                }
                ModelResponse(blocks, calls, finish, usage, raw = text)
            }
        } catch (e: ProviderException) { throw e }
        catch (e: Exception) { throw ProviderException("transport: ${e.message}", retryable = true, cause = e) }
    }
}
