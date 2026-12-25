package com.hui.agent.core.permission

import com.hui.agent.core.agent.ToolRouter
import com.hui.agent.core.model.protocol.SideEffect
import com.hui.agent.core.model.protocol.ToolResult
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Thin Android UI gateway implemented by the app's AccessibilityService. Only four tools exist;
 * none of them can run shell commands, read/write arbitrary files or start Linux processes.
 */
interface AccessibilityGateway {
    fun isConnected(): Boolean
    fun readUiState(maxNodes: Int): String
    fun tapNode(nodeId: String?): Boolean
    fun typeText(text: String): Boolean
    fun openApp(packageName: String): Boolean
    fun lastError(): String?
}

class NoAccessibilityGateway(private val reason: String = "无障碍服务未开启") : AccessibilityGateway {
    override fun isConnected() = false
    override fun readUiState(maxNodes: Int): String = error(reason)
    override fun tapNode(nodeId: String?): Boolean = false
    override fun typeText(text: String): Boolean = false
    override fun openApp(packageName: String): Boolean = false
    override fun lastError(): String = reason
}

/**
 * 无障碍 is the THIN adapter, only filling gaps Shizuku cannot reach: setup guidance,
 * wireless-debugging pairing, Shizuku authorization UI, reading Android UI context, SAF helpers.
 */
class AccessibilityAdapter(private val gateway: AccessibilityGateway = NoAccessibilityGateway()) {

    fun isConnected(): Boolean = try { gateway.isConnected() } catch (e: Exception) { false }

    fun register(router: ToolRouter) {
        router.register(
            ToolRouter.spec(
                name = "read_android_ui_state",
                description = "读取当前 Android 界面的 UI 树摘要（只读，用于初始化引导、配对、SAF 等 Shizuku 够不到的场景）",
                sideEffect = SideEffect.READ_ONLY,
                requiresConfirmation = false,
                schema = """{"type":"object","properties":{"maxNodes":{"type":"integer","minimum":1,"maximum":120}},"additionalProperties":false}""",
            ),
        ) { args, _ ->
            if (!isConnected()) return@register ToolResult("read_android_ui_state", false, "", error = "无障碍服务未连接")
            val max = (args["maxNodes"] as? JsonPrimitive)?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 60
            ToolResult("", true, gateway.readUiState(max))
        }

        router.register(
            ToolRouter.spec(
                name = "tap_android_node",
                description = "点击 Android 界面上的一个节点（仅限引导/授权场景；会改变设备界面状态）",
                sideEffect = SideEffect.WORLD_MUTATING,
                requiresConfirmation = true,
                schema = """{"type":"object","properties":{"nodeId":{"type":"string"},"description":{"type":"string"}},"required":["nodeId","description"],"additionalProperties":false}""",
            ),
        ) { args, _ ->
            if (!isConnected()) return@register ToolResult("tap_android_node", false, "", error = "无障碍服务未连接")
            val id = args["nodeId"]?.jsonPrimitive?.contentOrNull
            val ok = gateway.tapNode(id)
            ToolResult("", ok, if (ok) "已点击节点 ${id ?: "?"}" else "", error = if (ok) null else (gateway.lastError() ?: "节点不存在或不可点击"))
        }

        router.register(
            ToolRouter.spec(
                name = "type_android_text",
                description = "向当前聚焦的 Android 输入框输入文本（仅限引导/配对场景）",
                sideEffect = SideEffect.WORLD_MUTATING,
                requiresConfirmation = true,
                schema = """{"type":"object","properties":{"text":{"type":"string","maxLength":2000}},"required":["text"],"additionalProperties":false}""",
            ),
        ) { args, _ ->
            if (!isConnected()) return@register ToolResult("type_android_text", false, "", error = "无障碍服务未连接")
            val text = args["text"]?.jsonPrimitive?.contentOrNull ?: ""
            val ok = gateway.typeText(text)
            ToolResult("", ok, if (ok) "已输入 ${text.length} 个字符" else "", error = if (ok) null else (gateway.lastError() ?: "无法输入文本"))
        }

        router.register(
            ToolRouter.spec(
                name = "open_android_app",
                description = "打开一个已安装的 Android 应用（仅限引导/授权场景）",
                sideEffect = SideEffect.WORLD_MUTATING,
                requiresConfirmation = true,
                schema = """{"type":"object","properties":{"package":{"type":"string"}},"required":["package"],"additionalProperties":false}""",
            ),
        ) { args, _ ->
            if (!isConnected()) return@register ToolResult("open_android_app", false, "", error = "无障碍服务未连接")
            val pkg = args["package"]?.jsonPrimitive?.contentOrNull ?: ""
            val ok = gateway.openApp(pkg)
            ToolResult("", ok, if (ok) "已请求打开 $pkg" else "", error = if (ok) null else (gateway.lastError() ?: "无法打开 $pkg"))
        }
    }

    companion object {
        /** Static description shown in PermissionSetupScreen's capability matrix. */
        fun toolNames() = listOf("read_android_ui_state", "tap_android_node", "type_android_text", "open_android_app")
    }
}

/** Optional root enhancement: DISABLED by default, never a startup precondition. */
class RootEnhancement(
    private val probe: () -> Boolean = { defaultProbe() },
    private val onAudit: (String, Map<String, Any?>) -> Unit = { _, _ -> },
) {
    @Volatile private var enabled = false

    fun isAvailable(): Boolean = try { probe() } catch (e: Exception) { false }
    fun isEnabled(): Boolean = enabled

    fun setEnabled(userExplicit: Boolean): Boolean {
        if (userExplicit && !isAvailable()) { enabled = false; return false }
        enabled = userExplicit
        onAudit("RootEnhancementToggled", mapOf("enabled" to enabled))
        return true
    }

    fun registerTools(router: ToolRouter, executor: ShellExecutor) {
        if (!enabled) return
        router.register(
            ToolRouter.spec(
                name = "root_shell",
                description = "Root 增强命令（默认关闭，仅用户显式开启后可用）",
                sideEffect = SideEffect.IRREVERSIBLE,
                requiresConfirmation = true,
                schema = """{"type":"object","properties":{"command":{"type":"string","maxLength":2000},"reason":{"type":"string","maxLength":500}},"required":["command","reason"],"additionalProperties":false}""",
            ),
            timeoutMs = 60_000,
        ) { args, _ ->
            val cmd = args["command"]?.jsonPrimitive?.contentOrNull ?: return@register ToolResult("", false, "", error = "empty command")
            val out = executor.exec("su -c ${shellQuote(cmd)}", 55_000)
            ToolResult("", out.ok, out.text(), error = if (out.ok) null else (out.stderr.ifBlank { "root command failed (exit ${out.exitCode})" }))
        }
    }

    private fun shellQuote(s: String) = "'" + s.replace("'", "'\\''") + "'"

    companion object {
        fun defaultProbe(): Boolean = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su").any { java.io.File(it).exists() }
    }
}
