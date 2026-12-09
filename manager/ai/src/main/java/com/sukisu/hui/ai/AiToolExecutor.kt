package com.sukisu.hui.ai

import android.net.Uri
import com.sukisu.hui.ai.api.AiEnvironmentScopes
import com.sukisu.hui.ai.api.AiHost
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Result of executing one tool call, as the text the model will read back. */
sealed interface AiToolResult {
    data class Ok(val text: String) : AiToolResult
    data class Denied(val reason: String) : AiToolResult
    data class Failed(val reason: String) : AiToolResult
}

/**
 * Executes tool calls against the host SPI.
 *
 * Destruction is gated twice: the tool list is already filtered by access level, and
 * anything that writes is additionally marked [isDestructive] so the UI can ask the
 * user first. The model can propose, but only the user can confirm.
 */
internal class AiToolExecutor(private val host: AiHost) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun isDestructive(tool: String): Boolean = tool in destructiveTools

    suspend fun execute(tool: String, argumentsJson: String): AiToolResult {
        val args = runCatching { json.parseToJsonElement(argumentsJson.ifBlank { "{}" }).let {
            it as? JsonObject ?: JsonObject(emptyMap())
        } }.getOrElse { JsonObject(emptyMap()) }
        return runCatching { dispatch(tool, args) }
            .getOrElse { error -> AiToolResult.Failed(error.message ?: error.javaClass.simpleName) }
    }

    private suspend fun dispatch(tool: String, args: JsonObject): AiToolResult = when (tool) {
        AiTools.ENVIRONMENT -> AiToolResult.Ok(host.environment.snapshot(fullScopes(), force = true))
        AiTools.LIST_FEATURES -> AiToolResult.Ok(host.features.entriesJson())
        AiTools.APP_QUERY -> {
            val pkg = args.str("package_name")
            when {
                pkg.isBlank() -> AiToolResult.Failed("缺少 package_name")
                else -> AiToolResult.Ok(host.superuser.appInfo(packageName = pkg))
            }
        }

        AiTools.SHELL -> {
            val command = args.str("command")
            if (command.isBlank()) return AiToolResult.Failed("缺少 command")
            val out = host.executeRootShell(command)
            AiToolResult.Ok(
                buildString {
                    append("exit=").append(out.exitCode)
                    if (out.timedOut) append(" (超时已终止)")
                    if (out.output.isNotBlank()) append('\n').append(out.output)
                },
            )
        }

        AiTools.MODULE_SEARCH -> AiToolResult.Ok(
            host.modules.search(args.str("query").ifBlank { null }, args.int("limit", 8)),
        )

        AiTools.MODULE_INSTALL -> {
            val id = args.str("module_id")
            if (id.isBlank()) return AiToolResult.Failed("缺少 module_id")
            AiToolResult.Ok(
                host.modules.install(id, args.str("version").ifBlank { null }),
            )
        }

        AiTools.MODULE_LIST -> AiToolResult.Ok(host.modules.installedModules(args.int("limit", 80)))
        AiTools.SUPERUSER_LIST -> AiToolResult.Ok(
            host.superuser.readApps(args.int("limit", 50), args.bool("include_denied", false)),
        )

        AiTools.SUPERUSER_SET -> {
            val pkg = args.str("package_name")
            if (pkg.isBlank()) return AiToolResult.Failed("缺少 package_name")
            AiToolResult.Ok(host.superuser.setRoot(pkg, null, args.bool("enabled", false)))
        }

        AiTools.EXTENSION_READ -> AiToolResult.Ok(host.extensions.readOverview())
        AiTools.EXTENSION_SET -> {
            val action = args.str("action")
            if (action.isBlank()) return AiToolResult.Failed("缺少 action")
            AiToolResult.Ok(host.extensions.toggleExtension(action, args.bool("enabled", false)))
        }

        AiTools.SUSFS_READ -> AiToolResult.Ok(host.extensions.susfsConfigRead())
        AiTools.SUSFS_SET -> {
            val action = args.str("action")
            if (action.isBlank()) return AiToolResult.Failed("缺少 action")
            val value = args.str("value")
            AiToolResult.Ok(
                when (action) {
                    "add_path", "remove_path", "add_loop_path", "remove_loop_path",
                    "add_sus_map", "remove_sus_map" -> host.extensions.susfsConfigSet(
                        action = action,
                        path = value,
                    )

                    "set_uname" -> host.extensions.susfsConfigSet(action = action, uname = value)
                    "set_build_time" -> host.extensions.susfsConfigSet(action = action, buildTime = value)
                    else -> host.extensions.susfsConfigSet(
                        action = action,
                        enabled = value.equals("true", true) || value == "1",
                    )
                },
            )
        }

        AiTools.THEME_READ -> AiToolResult.Ok(host.theme.read())
        AiTools.THEME_SET -> {
            val key = args.str("key")
            if (key.isBlank()) return AiToolResult.Failed("缺少 key")
            AiToolResult.Ok(host.theme.set(key, args.str("value")))
        }

        AiTools.OPEN_PAGE -> {
            val id = args.str("page_id")
            if (id.isBlank()) return AiToolResult.Failed("缺少 page_id")
            val result = host.features.openPage(id)
            AiToolResult.Ok(result.text)
        }

        else -> AiToolResult.Denied("未知工具：$tool")
    }

    private fun fullScopes() = AiEnvironmentScopes(
        root = true,
        superuser = true,
        superuserRootControl = true,
        superuserTemporaryRoot = true,
        superuserSwitch = true,
        modules = true,
        extensions = true,
        web = true,
        theme = true,
        includeContext = true,
    )

    private fun JsonObject.str(key: String): String =
        this[key]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

    private fun JsonObject.bool(key: String, fallback: Boolean): Boolean =
        this[key]?.jsonPrimitive?.booleanOrNull ?: fallback

    private fun JsonObject.int(key: String, fallback: Int): Int =
        this[key]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: fallback

    private companion object {
        /** Tools that write to the device and therefore require a user confirmation. */
        val destructiveTools = setOf(
            AiTools.SHELL,
            AiTools.MODULE_INSTALL,
            AiTools.SUPERUSER_SET,
            AiTools.EXTENSION_SET,
            AiTools.SUSFS_SET,
            AiTools.THEME_SET,
        )
    }
}

/** Serializable shape of a pending confirmation, so it survives configuration changes. */
data class AiPendingAction(
    val tool: String,
    val arguments: String,
    val title: String,
    val detail: String,
)
