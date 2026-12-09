package com.sukisu.hui.ai

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One streamed event from the gateway. Either text or a fully assembled tool call. */
sealed interface AiStreamEvent {
    data class Text(val delta: String) : AiStreamEvent
    data class ToolCall(val id: String, val name: String, val arguments: String) : AiStreamEvent
    data class Finished(val promptTokens: Int, val completionTokens: Int) : AiStreamEvent
}

/** A single chat message in the gateway's wire format. */
data class AiMessage(val role: String, val content: String)

class AiHttpException(val status: Int, message: String) : IOException(message)

/**
 * Talks to an OpenAI-compatible gateway.
 *
 * Two rules hold everywhere in this class:
 *  - the key is only ever put in the Authorization header, never in a URL and
 *    never in a log line, so a log dump cannot leak it;
 *  - the endpoint host is not logged either, because pointing at a private gateway
 *    is itself information the user did not agree to publish.
 */
internal class AiClient(
    private val config: AiConfig,
    private val client: OkHttpClient = defaultClient,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; explicitNulls = false }

    fun chat(
        messages: List<AiMessage>,
        tools: List<JsonObject>,
        stream: Boolean = true,
    ): Flow<AiStreamEvent> = callbackFlow {

        fun fail(t: Throwable) {
            close(t)
        }

        val payload = buildJsonObject {
            put("model", config.model)
            put("temperature", config.temperature)
            put("stream", stream)
            putJsonArray("messages") {
                messages.forEach { message ->
                    addJsonObject {
                        put("role", message.role)
                        put("content", message.content)
                    }
                }
            }
            if (tools.isNotEmpty()) {
                putJsonArray("tools") {
                    tools.forEach { add(it) }
                }
                put("tool_choice", "auto")
            }
        }
        val request = Request.Builder()
            .url(config.chatUrl)
            .header("Authorization", "Bearer ${config.apiKey}")
            .header("Content-Type", "application/json")
            .header("Accept", if (stream) "text/event-stream" else "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        val call = client.newCall(request)
        val thread = Thread({
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        // The body may quote the key back; drop it before surfacing.
                        val text = runCatching { response.body.string() }.getOrDefault("")
                        fail(AiHttpException(response.code, safeMessage(response.code, text)))
                        return@use
                    }
                    val body = response.body
                    if (!stream) {
                        val text = body.string()
                        emitAllNonStreaming(text, ::trySend)
                        close()
                        return@use
                    }
                    val source = body.source()
                    val assembler = ToolCallAssembler()
                    while (!source.exhausted()) {
                        val line = source.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val data = line.removePrefix("data:").trim()
                        if (data.isEmpty()) continue
                        if (data == "[DONE]") {
                            assembler.finish()?.let { trySend(it) }
                            close()
                            return@use
                        }
                        when (val event = parseChunk(data)) {
                            is Chunk.Delta -> trySend(AiStreamEvent.Text(event.text))
                            is Chunk.Tool -> assembler.add(event)
                            is Chunk.Usage -> trySend(AiStreamEvent.Finished(event.prompt, event.completion))
                            Chunk.Ignore -> Unit
                        }
                    }
                    assembler.finish()?.let { trySend(it) }
                    close()
                }
            } catch (e: IOException) {
                fail(e)
            } catch (e: Exception) {
                fail(e)
            }
        }, "ai-stream")
        thread.isDaemon = true
        thread.start()

        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)

    private fun emitAllNonStreaming(text: String, send: (AiStreamEvent) -> Unit) {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        val choice = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject ?: return
        val message = choice["message"]?.jsonObject ?: return
        message["content"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }
            ?.let { send(AiStreamEvent.Text(it)) }
        message["tool_calls"]?.jsonArray?.forEach { element ->
            val call = element.jsonObject
            send(
                AiStreamEvent.ToolCall(
                    id = call["id"]?.jsonPrimitive?.content.orEmpty(),
                    name = call["function"]?.jsonObject?.get("name")?.jsonPrimitive?.content.orEmpty(),
                    arguments = call["function"]?.jsonObject?.get("arguments")?.jsonPrimitive?.content.orEmpty(),
                ),
            )
        }
    }

    private sealed interface Chunk {
        data class Delta(val text: String) : Chunk
        data class Tool(val index: Int, val id: String, val name: String, val arguments: String) : Chunk
        data class Usage(val prompt: Int, val completion: Int) : Chunk
        data object Ignore : Chunk
    }

    private fun parseChunk(data: String): Chunk {
        val root = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: return Chunk.Ignore
        root["usage"]?.jsonObject?.let { usage ->
            val prompt = usage["prompt_tokens"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
            val completion = usage["completion_tokens"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
            if (prompt > 0 || completion > 0) return Chunk.Usage(prompt, completion)
        }
        val delta = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("delta")?.jsonObject
            ?: return Chunk.Ignore
        delta["tool_calls"]?.jsonArray?.firstOrNull()?.jsonObject?.let { tool ->
            val fn = tool["function"]?.jsonObject
            return Chunk.Tool(
                index = tool["index"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
                id = tool["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                name = fn?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty(),
                arguments = fn?.get("arguments")?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
        val text = delta["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
        return if (text.isEmpty()) Chunk.Ignore else Chunk.Delta(text)
    }

    private fun safeMessage(status: Int, body: String): String {
        val trimmed = body.take(400)
        return "HTTP $status from the configured gateway" +
            if (trimmed.contains(config.apiKey) && config.apiKey.isNotBlank()) "" else
                if (trimmed.isBlank()) "" else ": $trimmed"
    }

    /** Streamed tool calls arrive as fragments keyed by index; join them per call. */
    private class ToolCallAssembler {
        private val byIndex = LinkedHashMap<Int, Triple<String, String, StringBuilder>>()

        fun add(chunk: Chunk.Tool) {
            val existing = byIndex[chunk.index]
            if (existing == null) {
                byIndex[chunk.index] = Triple(chunk.id, chunk.name, StringBuilder(chunk.arguments))
            } else {
                val id = existing.first.ifBlank { chunk.id }
                val name = existing.second.ifBlank { chunk.name }
                existing.third.append(chunk.arguments)
                byIndex[chunk.index] = Triple(id, name, existing.third)
            }
        }

        fun finish(): AiStreamEvent.ToolCall? {
            val first = byIndex.entries.firstOrNull() ?: return null
            val (id, name, args) = first.value
            if (name.isBlank()) return null
            return AiStreamEvent.ToolCall(id.ifBlank { "call_${first.key}" }, name, args.toString())
        }
    }

    companion object {
        private const val TAG = "AiClient"
        private val JSON_MEDIA = "application/json".toMediaType()

        private val defaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .callTimeout(0, TimeUnit.MILLISECONDS)
                .build()
        }

        /** Logged diagnostics never include the key or the gateway host. */
        fun logFailure(stage: String, error: Throwable) {
            when (error) {
                is AiHttpException -> Log.w(TAG, "$stage failed: HTTP ${error.status}")
                is IOException -> Log.w(TAG, "$stage failed: ${error.javaClass.simpleName}")
                else -> Log.w(TAG, "$stage failed: ${error.javaClass.simpleName}")
            }
        }
    }
}


