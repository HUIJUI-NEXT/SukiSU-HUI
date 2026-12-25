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

/** Ollama native /api/chat (NDJSON streaming + native tool_calls). */
class OllamaProvider(
    override val id: String,
    private val baseUrl: String,
    private val model: String,
    private val contextWindow: Int = 32_000,
) : Provider {
    override val isLocalRuntime: Boolean get() = true

    private val root = baseUrl.trim().trimEnd('/').removeSuffix("/api/chat")
    override val defaultModelId get() = model

    override fun capabilities() = ProviderCapabilities(
        toolCalling = true, parallelToolCalls = false, streaming = true, vision = true,
        reasoning = true, contextWindow = contextWindow, promptCache = false, jsonMode = true,
    )

    override fun convertTools(tools: List<ToolSpec>): Any = buildJsonArray {
        for (t in tools) addJsonObject {
            put("type", "function")
            putJsonObject("function") {
                put("name", t.name); put("description", t.description); put("parameters", t.parameters)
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
        for (m in request.messages) when (m.role) {
            ChatMessage.Role.SYSTEM -> Unit
            ChatMessage.Role.USER -> addJsonObject {
                put("role", "user")
                put("content", m.blocks.filterIsInstance<ContentBlock.Text>().joinToString("\n") { it.text })
                val imgs = m.blocks.filterIsInstance<ContentBlock.Image>()
                if (imgs.isNotEmpty()) putJsonArray("images") { imgs.forEach { add(it.dataUrl.substringAfter("base64,", it.dataUrl)) } }
            }
            ChatMessage.Role.ASSISTANT -> addJsonObject {
                put("role", "assistant")
                put("content", m.blocks.filterIsInstance<ContentBlock.Text>().joinToString("\n") { it.text })
                val calls = m.blocks.filterIsInstance<ContentBlock.ToolCallBlock>()
                if (calls.isNotEmpty()) putJsonArray("tool_calls") {
                    for (c in calls) addJsonObject {
                        putJsonObject("function") { put("name", c.call.name); put("arguments", c.call.args) }
                    }
                }
            }
            ChatMessage.Role.TOOL -> addJsonObject {
                put("role", "tool")
                put("content", m.blocks.filterIsInstance<ContentBlock.ToolResultBlock>().joinToString("\n") { it.result.content.ifEmpty { it.result.error ?: "" } })
            }
        }
    }

    private fun body(request: ModelRequest, stream: Boolean): String = buildJsonObject {
        put("model", request.modelOverride?.takeIf { it.isNotBlank() } ?: model)
        put("messages", convertMessages(request) as JsonArray)
        put("stream", stream)
        if (request.tools.isNotEmpty()) put("tools", convertTools(request.tools) as JsonArray)
        putJsonObject("options") {
            put("temperature", request.temperature)
            put("num_predict", request.maxTokens)
        }
    }.toString()

    override fun stream(request: ModelRequest): Flow<StreamEvent> = flow {
        val req = Request.Builder().url("$root/api/chat")
            .post(body(request, true).toRequestBody(Http.JSON)).build()
        val call = Http.client.newCall(req)
        try {
            val resp = call.execute()
            if (!resp.isSuccessful) {
                emit(StreamEvent.Failure("HTTP ${resp.code}: ${resp.body?.string()?.take(400)}"))
                return@flow
            }
            val src = resp.body?.source() ?: run { emit(StreamEvent.Failure("empty")); return@flow }
            var usage = Usage()
            var haveTools = false
            while (true) {
                val line = src.readUtf8Line() ?: break
                if (line.isBlank()) continue
                val obj = try { Json.parseToJsonElement(line).jsonObject } catch (e: Exception) { continue }
                obj["message"]?.jsonObject?.let { msg ->
                    msg["content"]?.jsonPrimitive?.contentOrNull?.let { if (it.isNotEmpty()) emit(StreamEvent.TextDelta(it)) }
                    msg["thinking"]?.jsonPrimitive?.contentOrNull?.let { if (it.isNotEmpty()) emit(StreamEvent.ReasoningDelta(it)) }
                    msg["tool_calls"]?.jsonArray?.forEachIndexed { i, el ->
                        val fn = el.jsonObject["function"]?.jsonObject ?: return@forEachIndexed
                        val name = fn["name"]?.jsonPrimitive?.contentOrNull ?: return@forEachIndexed
                        val args = fn["arguments"] as? JsonObject ?: JsonObject(emptyMap())
                        haveTools = true
                        emit(StreamEvent.ToolCallComplete(ToolCall("ollama_${System.nanoTime()}_$i", name, args)))
                    }
                }
                if (obj["done"]?.jsonPrimitive?.booleanOrNull == true) {
                    usage = Usage(
                        obj["prompt_eval_count"]?.jsonPrimitive?.intOrNull ?: 0,
                        obj["eval_count"]?.jsonPrimitive?.intOrNull ?: 0,
                    )
                    break
                }
            }
            emit(StreamEvent.UsageReport(usage))
            emit(StreamEvent.Done(if (haveTools) FinishReason.TOOL_CALLS else FinishReason.STOP))
        } catch (e: Exception) { emit(StreamEvent.Failure("transport: ${e.message}")) }
        finally { call.cancel() }
    }.flowOn(Dispatchers.IO)

    override suspend fun complete(request: ModelRequest): ModelResponse = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$root/api/chat")
            .post(body(request, false).toRequestBody(Http.JSON)).build()
        val call = Http.client.newCall(req)
        try {
            call.execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (!resp.isSuccessful) throw ProviderException("HTTP ${resp.code}: ${text.take(400)}", retryable = resp.code >= 500 || resp.code == 429, httpCode = resp.code)
                val obj = Json.parseToJsonElement(text).jsonObject
                val msg = obj["message"]?.jsonObject
                val blocks = ArrayList<ContentBlock>()
                val calls = ArrayList<ToolCall>()
                msg?.get("content")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { blocks += ContentBlock.Text(it) }
                msg?.get("tool_calls")?.jsonArray?.forEachIndexed { i, el ->
                    val fn = el.jsonObject["function"]?.jsonObject ?: return@forEachIndexed
                    val c = ToolCall("ollama_${System.nanoTime()}_$i", fn["name"]?.jsonPrimitive?.contentOrNull ?: "", fn["arguments"] as? JsonObject ?: JsonObject(emptyMap()))
                    calls += c; blocks += ContentBlock.ToolCallBlock(c)
                }
                val usage = Usage(obj["prompt_eval_count"]?.jsonPrimitive?.intOrNull ?: 0, obj["eval_count"]?.jsonPrimitive?.intOrNull ?: 0)
                ModelResponse(blocks, calls, if (calls.isNotEmpty()) FinishReason.TOOL_CALLS else FinishReason.STOP, usage, raw = text)
            }
        } catch (e: ProviderException) { throw e }
        catch (e: Exception) { throw ProviderException("transport: ${e.message}", retryable = true, cause = e) }
    }
}
