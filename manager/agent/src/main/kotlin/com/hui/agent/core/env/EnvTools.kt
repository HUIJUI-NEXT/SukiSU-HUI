package com.hui.agent.core.env

import com.hui.agent.core.agent.ToolRouter
import com.hui.agent.core.model.protocol.SideEffect
import com.hui.agent.core.model.protocol.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * EnvForge 工具面（注册到 AgentLoop 的 ToolRouter）：
 *  - check_env（READ_ONLY）：查询 rootfs / proot / 各工具版本 / 磁盘空间 / 缺失列表
 *  - install_env（WORLD_MUTATING，需确认）：一键安装（等价 UI 的「一键安装」按钮）
 */
class EnvTools(private val forge: EnvForge, private val manifestFor: (EnvProfile) -> EnvManifest) {

    fun register(router: ToolRouter) {
        router.register(ToolRouter.spec(
            name = "check_env",
            description = "查询编码环境状态：rootfs 是否就绪、proot 版本、各工具（python3/node/git/rg…）是否安装及版本、磁盘空间、缺失工具",
            sideEffect = SideEffect.READ_ONLY, requiresConfirmation = false,
            schema = """{"type":"object","properties":{"profile":{"type":"string","enum":["MINIMAL","STANDARD","FULL"]}},"additionalProperties":false}""",
        )) { a, ctx ->
            try {
                val profile = profileOf(a["profile"]?.jsonPrimitive?.contentOrNull) ?: EnvProfile.STANDARD
                val m = manifestFor(profile)
                val c = withContext(Dispatchers.IO) { forge.check(m) }
                val text = render(c)
                ToolResult(ctx.callId, true, text, artifacts = buildList {
                    add(if (c.rootfsReady) "env_rootfs:ready" else "env_rootfs:missing")
                    if (c.prootReady) add("env_proot:${c.prootVersion ?: "ok"}") else add("env_proot:missing")
                    c.missingRequired.forEach { add("env_missing:$it") }
                })
            } catch (e: Exception) {
                ToolResult(ctx.callId, false, "", error = "check_env failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }

        router.register(ToolRouter.spec(
            name = "install_env",
            description = "一键安装编码环境（rootfs + proot + 工具链），等价于「媒体/环境」页的安装按钮；已装部分不会重复下载",
            sideEffect = SideEffect.WORLD_MUTATING, requiresConfirmation = true,
            schema = """{"type":"object","properties":{"profile":{"type":"string","enum":["MINIMAL","STANDARD","FULL"]}},"required":["profile"],"additionalProperties":false}""",
        ), timeoutMs = 1_800_000) { a, ctx ->
            try {
                val profile = profileOf(a["profile"]?.jsonPrimitive?.contentOrNull)
                    ?: return@register ToolResult(ctx.callId, false, "", error = "profile 必须是 MINIMAL / STANDARD / FULL")
                val ok = withContext(Dispatchers.IO) { forge.install(manifestFor(profile)) }
                val p = forge.progress.value
                if (ok) ToolResult(ctx.callId, true, "环境安装完成（${profile.label}）：${render(forge.check(manifestFor(profile)))}",
                    artifacts = listOf("env_profile:${profile.name}", "env_ready"))
                else ToolResult(ctx.callId, false, "", error = "${p.stage.name}: ${p.error ?: p.message ?: "安装未完成"}")
            } catch (e: Exception) {
                ToolResult(ctx.callId, false, "", error = "install_env failed: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun profileOf(s: String?): EnvProfile? = s?.let { n -> EnvProfile.values().firstOrNull { it.name.equals(n.trim(), true) } }

    private fun render(c: EnvCheck): String = buildString {
        append("profile=").append(c.profile.label).append(" arch=").append(c.arch)
        append(" rootfs=").append(if (c.rootfsReady) "ready" else "missing")
        append(" proot=").append(c.prootVersion ?: if (c.prootReady) "ok" else "missing")
        append(" allRequiredOk=").append(c.allRequiredOk)
        append(" freeMb=").append(c.freeBytes / (1024 * 1024))
        append('\n').append("tools: ")
        append(c.tools.joinToString(" ") { t ->
            if (t.installed) "${t.id}=ok(${t.version?.take(24) ?: ""})" else "${t.id}=MISSING(${t.error ?: "未安装"})"
        })
        if (c.missingRequired.isNotEmpty()) append("\nmissing: ").append(c.missingRequired.joinToString(", "))
        append("\nrootfsPath=").append(c.rootfsPath)
    }
}
