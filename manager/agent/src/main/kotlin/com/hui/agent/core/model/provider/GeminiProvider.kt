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
import java.util.UUID

/** Google Gemini generateContent / streamGenerateContent. */
class GeminiProvider(
    override val id: String,
    private val baseUrl: String = "https://generativelanguage.googleapis.com",
    private val apiKeyProvider: () -> String?,
    private val model: String,
    private val contextWindow: Int = 1_048_576,
) : Provider {

    private val root = baseUrl.trim().trimEnd('/').removeSuffix("/v1beta")
    override val defaultModelId get() = model

    override fun capabilities() = ProviderCapabilities(
        toolCalling = true, parallelToolCalls = true, streaming = true, vision = true,
        reasoning = true, contextWindow = contextWindow, promptCache = true, jsonMode = true,
    )

    override fun hasCredentials(): Boolean = !apiKeyProvider().isNullOrBlank()

    override fun convertTools(tools: List<ToolSpec>): Any = buildJsonArray {
        addJsonObject {
            putJsonArray("functionDeclarations") {
                for (t in tools) addJsonObject {
                    put("name", t.name)
                    put("description", t.description)
                    put("parameters", t.parameters)
                }
            }
        }
    }

    override fun convertMessages(request: ModelRequest): Any = buildJsonArray {
        // A functionResponse references the function's NAME, not our ephemeral local call id.
        val functions = request.messages.flatMap { it.blocks }.filterIsInstance<ContentBlock.ToolCallBlock>()
            .associate { it.call.id to it.call.name }
        for (m in request.messages) {
            when (m.role) {
                ChatMessage.Role.SYSTEM -> Unit
                ChatMessage.Role.USER -> addJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        for (b in m.blocks) when (b) {
                            is ContentBlock.Text -> addJsonObject { put("text", b.text) }
                            is ContentBlock.Image -> addJsonObject { putJsonObject("inlineData") { put("mimeType", b.mediaType); put("data", b.dataUrl.substringAfter("base64,", b.dataUrl)) } }
                            is ContentBlock.ToolResultBlock -> addJsonObject {
                                putJsonObject("functionResponse") {
                                    put("name", functions[b.result.id] ?: b.result.id)
                                    putJsonObject("response") { put("content", b.result.content.ifEmpty { b.result.error ?: "" }) }
                                }
                            }
                            else -> Unit
                        }
                    }
                }
                ChatMessage.Role.ASSISTANT -> addJsonObject {
                    put("role", "model")
                    putJsonArray("parts") {
                        for (b in m.blocks) when (b) {
                            is ContentBlock.Text -> addJsonObject { put("text", b.text) }
                            is ContentBlock.ToolCallBlock -> addJsonObject {
                                putJsonObject("functionCall") {
                                    put("name", b.call.name)
                                    put("args", b.call.args)
                                }
                            }
                            else -> Unit
                        }
                    }
                }
                ChatMessage.Role.TOOL -> addJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        for (b in m.blocks.filterIsInstance<ContentBlock.ToolResultBlock>()) addJsonObject {
                            putJsonObject("functionResponse") {
                                put("name", functions[b.result.id] ?: b.result.id)
                                putJsonObject("response") { put("content", b.result.content.ifEmpty { b.result.error ?: "" }) }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun body(request: ModelRequest): String = buildJsonObject {
        put("contents", convertMessages(request) as JsonArray)
        val sys = buildString {
            request.systemPrompt?.let { append(it) }
            request.messages.filter { it.role == ChatMessage.Role.SYSTEM }.forEach {
                if (isNotEmpty()) append("\n\n")
                append(it.blocks.filterIsInstance<ContentBlock.Text>().joinToString("\n") { b -> b.text })
            }
        }
        if (sys.isNotBlank()) putJsonObject("systemInstruction") {
            putJsonArray("parts") { addJsonObject { put("text", sys) } }
        }
        if (request.tools.isNotEmpty()) put("tools", convertTools(request.tools) as JsonArray)
        putJsonObject("generationConfig") {
            put("temperature", request.temperature)
            put("maxOutputTokens", request.maxTokens)
        }
    }.toString()

    private fun url(request: ModelRequest, stream: Boolean): String {
        val id = (request.modelOverride?.takeIf { it.isNotBlank() } ?: model).removePrefix("models/")
        require(id.matches(Regex("[a-zA-Z0-9_.-]+")) && id != "." && id != "..") { "Gemini 模型 ID 无效" }
        val action = if (stream) "streamGenerateContent?alt=sse" else "generateContent"
        return "$root/v1beta/models/$id:$action"
    }

    private fun parseParts(obj: JsonObject, outBlocks: MutableList<ContentBlock>, outCalls: MutableList<ToolCall>) {
        val parts = obj["candidates"]?.jsonArray?.firstOrNull()?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray ?: return
        for (p in parts) {
            val po = p.jsonObject
            po["text"]?.jsonPrimitive?.contentOrNull?.let { outBlocks += ContentBlock.Text(it) }
            po["functionCall"]?.jsonObject?.let { fc ->
                val name = fc["name"]?.jsonPrimitive?.contentOrNull ?: return@let
                val call = ToolCall("call_" + UUID.randomUUID().toString().take(8), name, fc["args"]?.jsonObject ?: JsonObject(emptyMap()))
                outCalls += call; outBlocks += ContentBlock.ToolCallBlock(call)
            }
        }
    }

    override fun stream(request: ModelRequest): Flow<StreamEvent> = flow {
        val req = Request.Builder().url(url(request, stream = true))
            .header("x-goog-api-key", apiKeyProvider().orEmpty())
            .post(body(request).toRequestBody(Http.JSON))
            .header("content-type", "application/json").build()
        val call = Http.client.newCall(req)
        try {
            val resp = call.execute()
            if (!resp.isSuccessful) {
                emit(StreamEvent.Failure("HTTP ${resp.code}: ${resp.body?.string()?.take(400)}"))
                return@flow
            }
            val src = resp.body?.source() ?: run { emit(StreamEvent.Failure("empty")); return@flow }
            val blocks = ArrayList<ContentBlock>()
            var calls = ArrayList<ToolCall>()
            var usage = Usage()
            while (true) {
                val line = src.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val payload = line.removePrefix("data:").trim()
                if (payload.isEmpty()) continue
                val obj = try { Json.parseToJsonElement(payload).jsonObject } catch (e: Exception) { continue }
                obj["usageMetadata"]?.jsonObject?.let { u ->
                    usage = Usage(
                        u["promptTokenCount"]?.jsonPrimitive?.intOrNull ?: usage.inputTokens,
                        u["candidatesTokenCount"]?.jsonPrimitive?.intOrNull ?: usage.outputTokens,
                    )
                }
                val before = blocks.size
                val callsBefore = calls.size
                parseParts(obj, blocks, calls)
                for (i in before until blocks.size) when (val b = blocks[i]) {
                    is ContentBlock.Text -> emit(StreamEvent.TextDelta(b.text))
                    is ContentBlock.ToolCallBlock -> emit(StreamEvent.ToolCallComplete(b.call))
                    else -> Unit
                }
            }
            for (c in calls) { /* calls emitted inline above */ }
            emit(StreamEvent.UsageReport(usage))
            emit(StreamEvent.Done(if (calls.isNotEmpty()) FinishReason.TOOL_CALLS else FinishReason.STOP))
        } catch (e: Exception) { emit(StreamEvent.Failure("transport: ${e.message}")) }
        finally { call.cancel() }
    }.flowOn(Dispatchers.IO)

    override suspend fun complete(request: ModelRequest): ModelResponse = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url(request, stream = false))
            .header("x-goog-api-key", apiKeyProvider().orEmpty())
            .post(body(request).toRequestBody(Http.JSON))
            .header("content-type", "application/json").build()
        val call = Http.client.newCall(req)
        try {
            call.execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (!resp.isSuccessful) throw ProviderException("HTTP ${resp.code}: ${text.take(400)}", retryable = resp.code == 429 || resp.code >= 500, httpCode = resp.code)
                val root = Json.parseToJsonElement(text).jsonObject
                val blocks = ArrayList<ContentBlock>()
                val calls = ArrayList<ToolCall>()
                parseParts(root, blocks, calls)
                val u = root["usageMetadata"]?.jsonObject
                val usage = Usage(
                    u?.get("promptTokenCount")?.jsonPrimitive?.intOrNull ?: 0,
                    u?.get("candidatesTokenCount")?.jsonPrimitive?.intOrNull ?: 0,
                )
                ModelResponse(blocks, calls, if (calls.isNotEmpty()) FinishReason.TOOL_CALLS else FinishReason.STOP, usage, raw = text)
            }
        } catch (e: ProviderException) { throw e }
        catch (e: Exception) { throw ProviderException("transport: ${e.message}", retryable = true, cause = e) }
    }
}
