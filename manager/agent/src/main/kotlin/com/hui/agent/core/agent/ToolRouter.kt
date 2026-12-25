package com.hui.agent.core.agent

import com.hui.agent.core.model.protocol.SideEffect
import com.hui.agent.core.model.protocol.ToolCall
import com.hui.agent.core.model.protocol.ToolResult
import com.hui.agent.core.model.protocol.ToolSpec
import com.hui.agent.core.safety.SafetyGuard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*
import java.io.File

/** Minimal JSON-Schema validator for tool arguments (type/required/properties/enum/items/min/max/additionalProperties). */
object JsonSchemaValidator {
    fun validate(schema: JsonObject, args: JsonObject): List<String> {
        val errors = ArrayList<String>()
        validateObject(schema, args, "", errors)
        return errors
    }

    private fun validateObject(schema: JsonObject, obj: JsonObject, path: String, errors: MutableList<String>) {
        val required = (schema["required"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
        for (r in required) if (!obj.containsKey(r)) errors += "${field(path, r)}: missing required field"
        val props = schema["properties"] as? JsonObject
        val allowAdditional = (schema["additionalProperties"] as? JsonPrimitive)?.booleanOrNull ?: true
        for ((k, v) in obj) {
            val propSchema = props?.get(k) as? JsonObject
            if (propSchema == null) {
                if (!allowAdditional) errors += "${field(path, k)}: unexpected field"
                continue
            }
            checkValue(propSchema, v, field(path, k), errors)
        }
    }

    private fun checkValue(schema: JsonObject, v: JsonElement, at: String, errors: MutableList<String>) {
        val type = (schema["type"] as? JsonPrimitive)?.content
        val prim = v as? JsonPrimitive
        when (type) {
            "string" -> {
                if (prim == null || prim is JsonNull || !prim.isString) { errors += "$at: expected string"; return }
                val maxLen = (schema["maxLength"] as? JsonPrimitive)?.intOrNull
                if (maxLen != null && prim.content.length > maxLen) errors += "$at: longer than $maxLen"
                val minLen = (schema["minLength"] as? JsonPrimitive)?.intOrNull
                if (minLen != null && prim.content.length < minLen) errors += "$at: shorter than $minLen"
                val en = schema["enum"] as? JsonArray
                if (en != null && en.none { (it as? JsonPrimitive)?.content == prim.content }) {
                    errors += "$at: must be one of ${en.joinToString(",") { e -> e.toString() }}"
                }
            }
            "integer" -> {
                val n = prim?.intOrNull
                if (n == null) { errors += "$at: expected integer"; return }
                bounds(schema, n.toDouble(), at, errors)
            }
            "number" -> {
                val n = prim?.contentOrNull?.toDoubleOrNull()
                if (n == null) { errors += "$at: expected number"; return }
                bounds(schema, n, at, errors)
            }
            "boolean" -> if (prim?.booleanOrNull == null) errors += "$at: expected boolean"
            "array" -> {
                val arr = v as? JsonArray ?: run { errors += "$at: expected array"; return }
                val items = schema["items"] as? JsonObject
                if (items != null) arr.forEachIndexed { i, e -> checkValue(items, e, "$at[$i]", errors) }
                val minItems = (schema["minItems"] as? JsonPrimitive)?.intOrNull
                if (minItems != null && arr.size < minItems) errors += "$at: needs at least $minItems items"
            }
            "object" -> {
                val obj = v as? JsonObject ?: run { errors += "$at: expected object"; return }
                validateObject(schema, obj, at, errors)
            }
            null -> Unit
            else -> Unit
        }
    }

    private fun bounds(schema: JsonObject, n: Double, at: String, errors: MutableList<String>) {
        val min = (schema["minimum"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
        val max = (schema["maximum"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
        if (min != null && n < min) errors += "$at: below minimum $min"
        if (max != null && n > max) errors += "$at: above maximum $max"
    }

    private fun field(path: String, name: String) = if (path.isEmpty()) name else "$path.$name"
}

/**
 * Tool registry + execution boundary: schema validation, timeout, cancellation, output truncation,
 * side-effect policy, and concurrency control (read-only parallel, mutating serialized).
 */
class ToolRouter(
    private val guard: SafetyGuard,
    private val defaultTimeoutMs: Long = 30_000,
    private val maxOutputChars: Int = 16_000,
) {
    data class Entry(
        val spec: ToolSpec,
        val timeoutMs: Long = 30_000,
        val handler: suspend (JsonObject, ToolContext) -> ToolResult,
    )

    data class ToolContext(
        val workspaceDir: File,
        val step: Int,
        val callId: String,
        val dryRun: Boolean = false,
    )

    private val entries = LinkedHashMap<String, Entry>()
    private val writeLock = Mutex()

    fun register(entry: Entry) { entries[entry.spec.name] = entry }
    fun register(spec: ToolSpec, timeoutMs: Long = defaultTimeoutMs, handler: suspend (JsonObject, ToolContext) -> ToolResult) =
        register(Entry(spec, timeoutMs, handler))

    fun contains(name: String): Boolean = entries.containsKey(name)
    fun spec(name: String): ToolSpec? = entries[name]?.spec
    fun specs(): List<ToolSpec> = entries.values.map { it.spec }
    fun names(): Set<String> = entries.keys
    fun unregister(name: String) { entries.remove(name) }

    /** 给子智能体复制一套工具面：可排除 subagent（防嵌套）或只保留只读工具。 */
    fun copyFiltered(exclude: Set<String> = emptySet(), onlyReadOnly: Boolean = false): ToolRouter {
        val copy = ToolRouter(guard, defaultTimeoutMs, maxOutputChars)
        for ((name, entry) in entries) {
            if (name in exclude) continue
            if (onlyReadOnly && isMutating(entry.spec)) continue
            copy.register(entry)
        }
        return copy
    }

    fun isMutating(spec: ToolSpec): Boolean =
        spec.sideEffect == SideEffect.WORLD_MUTATING || spec.sideEffect == SideEffect.IRREVERSIBLE

    /** Execute one tool call. Never throws (except cancellation): every failure becomes a structured ToolResult. */
    suspend fun execute(call: ToolCall, ctx: ToolContext, timeoutOverrideMs: Long? = null): ToolResult {
        val entry = entries[call.name] ?: return fail(call, "unknown tool: ${call.name}")
        val spec = entry.spec

        val schemaErrors = JsonSchemaValidator.validate(spec.parameters, call.args)
        if (schemaErrors.isNotEmpty()) return fail(call, "invalid arguments: " + schemaErrors.joinToString("; ").take(600))

        val dry = ctx.dryRun || guard.dryRun()
        if (call.name == "run_command") {
            val cmd = (call.args["command"] as? JsonPrimitive)?.contentOrNull ?: ""
            when (val g = guard.checkCommand(cmd)) {
                is SafetyGuard.GuardResult.Deny -> return fail(call, "blocked: ${g.reason}", blocked = true)
                is SafetyGuard.GuardResult.NeedsConfirm ->
                    if (!dry) return fail(call, "blocked: needs confirmation (${g.reason})", blocked = true)
                else -> Unit
            }
        }

        if (dry) {
            return ToolResult(call.id, true, "[dry-run] would execute ${call.name} args=${call.args.toString().take(1000)}", artifacts = listOf("dry-run"))
        }

        val timeout = timeoutOverrideMs ?: entry.timeoutMs
        return try {
            val run: suspend () -> ToolResult = {
                if (isMutating(spec)) writeLock.withLock { entry.handler(call.args, ctx) } else entry.handler(call.args, ctx)
            }
            val result = withTimeout(timeout) { run() }
            truncate(result)
        } catch (e: TimeoutCancellationException) {
            fail(call, "timeout after ${timeout}ms")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(call, "tool error: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /**
     * Batch execution: read-only/planning/bookkeeping calls run concurrently,
     * mutating calls run one at a time in original order.
     */
    suspend fun executeBatch(
        calls: List<ToolCall>,
        ctx: ToolContext,
        onStart: suspend (ToolCall, SideEffect) -> Unit = { _, _ -> },
        onFinish: suspend (ToolCall, ToolResult, Long, SideEffect) -> Unit = { _, _, _, _ -> },
    ): List<Pair<ToolCall, ToolResult>> {
        val results = arrayOfNulls<ToolResult>(calls.size)
        val durations = LongArray(calls.size)
        coroutineScope {
            val readJobs = ArrayList<Job>()
            val writeCalls = ArrayList<Int>()
            for ((i, c) in calls.withIndex()) {
                val spec = spec(c.name)
                if (spec != null && isMutating(spec)) { writeCalls += i; continue }
                val effect = spec?.sideEffect ?: SideEffect.READ_ONLY
                readJobs += launch {
                    onStart(c, effect)
                    val t0 = System.nanoTime()
                    val r = execute(c, ctx.copy(callId = c.id))
                    durations[i] = (System.nanoTime() - t0) / 1_000_000
                    results[i] = r
                    onFinish(c, r, durations[i], effect)
                }
            }
            readJobs.forEach { it.join() }
            for (i in writeCalls) {
                val c = calls[i]
                val effect = spec(c.name)?.sideEffect ?: SideEffect.WORLD_MUTATING
                onStart(c, effect)
                val t0 = System.nanoTime()
                val r = execute(c, ctx.copy(callId = c.id))
                durations[i] = (System.nanoTime() - t0) / 1_000_000
                results[i] = r
                onFinish(c, r, durations[i], effect)
            }
        }
        return calls.mapIndexed { i, c -> c to (results[i] ?: fail(c, "no result")) }
    }

    private fun truncate(r: ToolResult): ToolResult {
        if (r.content.length <= maxOutputChars) return r
        val head = r.content.take(maxOutputChars / 2)
        val tail = r.content.takeLast(maxOutputChars / 2)
        return r.copy(content = "$head\n…[truncated ${r.content.length - maxOutputChars} chars]…\n$tail")
    }

    private fun fail(call: ToolCall, msg: String, blocked: Boolean = false): ToolResult =
        ToolResult(call.id, false, "", error = msg, artifacts = if (blocked) listOf("blocked") else emptyList())

    companion object {
        fun spec(name: String, description: String, sideEffect: SideEffect, requiresConfirmation: Boolean, schema: String): ToolSpec =
            ToolSpec(name, description, Json.parseToJsonElement(schema).jsonObject, sideEffect, requiresConfirmation)
    }
}
