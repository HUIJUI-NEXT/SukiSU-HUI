package com.hui.agent.core.workspace

import com.hui.agent.core.agent.ToolRouter
import com.hui.agent.core.model.protocol.SideEffect
import com.hui.agent.core.model.protocol.ToolResult
import kotlinx.serialization.json.*
import java.io.File

/**
 * Registers the complete coding tool surface on a ToolRouter.
 * Every handler returns a structured ToolResult (never throws); failures carry readable errors.
 */
class WorkspaceTools(
    private val files: FileService,
    private val git: GitService,
    private val terminal: TerminalService,
    private val tests: TestRunner,
    private val preview: PreviewService,
    private val memory: MemoryStore = MemoryStore(),
) {
    private fun ok(ctx: ToolRouter.ToolContext, text: String, artifacts: List<String> = emptyList()) =
        ToolResult(ctx.callId, true, text, artifacts = artifacts)
    private fun err(ctx: ToolRouter.ToolContext, text: String) = ToolResult(ctx.callId, false, "", error = text)

    private fun str(args: JsonObject, key: String): String? = (args[key] as? JsonPrimitive)?.contentOrNull
    private fun int(args: JsonObject, key: String): Int? = (args[key] as? JsonPrimitive)?.intOrNull
    private fun bool(args: JsonObject, key: String): Boolean? = (args[key] as? JsonPrimitive)?.booleanOrNull

    fun register(router: ToolRouter) {
        router.register(ToolRouter.spec("list_dir", "列出工作区目录（只读）", SideEffect.READ_ONLY, false,
            """{"type":"object","properties":{"path":{"type":"string"},"depth":{"type":"integer","minimum":1,"maximum":4}},"additionalProperties":false}""")
        ) { a, ctx ->
            try {
                val nodes = files.listDir(str(a, "path") ?: "", int(a, "depth") ?: 1)
                ok(ctx, nodes.joinToString("\n") { "${if (it.isDir) "d" else "-"} ${it.path}${if (it.isDir) "/" else " (${it.size}B)"}" }.ifEmpty { "(空目录)" })
            } catch (e: SandboxViolation) { err(ctx, e.message ?: "sandbox violation") }
            catch (e: Exception) { err(ctx, e.message ?: "list_dir failed") }
        }

        router.register(ToolRouter.spec("read_file", "读取工作区文件（只读，自动截断大文件）", SideEffect.READ_ONLY, false,
            """{"type":"object","properties":{"path":{"type":"string"},"maxBytes":{"type":"integer","minimum":1,"maximum":2000000}},"required":["path"],"additionalProperties":false}""")
        ) { a, ctx ->
            try { ok(ctx, files.readFile(str(a, "path") ?: "", (int(a, "maxBytes") ?: 200_000).toLong())) }
            catch (e: SandboxViolation) { err(ctx, e.message ?: "sandbox violation") }
            catch (e: java.io.FileNotFoundException) { err(ctx, e.message ?: "file not found") }
            catch (e: Exception) { err(ctx, e.message ?: "read_file failed") }
        }

        router.register(ToolRouter.spec("write_file", "写入工作区文件（会先快照，可回滚）", SideEffect.WORLD_MUTATING, true,
            """{"type":"object","properties":{"path":{"type":"string"},"content":{"type":"string"}},"required":["path","content"],"additionalProperties":false}""")
        ) { a, ctx ->
            try {
                val path = str(a, "path") ?: return@register err(ctx, "path is required")
                val f = files.writeFile(path, str(a, "content") ?: "", stepKey = "step_${ctx.step}")
                ok(ctx, "已写入 ${files.rel(f)}（${f.length()} 字节）", listOf(files.rel(f)))
            } catch (e: SandboxViolation) { err(ctx, e.message ?: "sandbox violation") }
            catch (e: Exception) { err(ctx, e.message ?: "write_file failed") }
        }

        router.register(ToolRouter.spec("apply_patch", "用统一 diff 修改文件（Agent 唯一文件修改入口，自动快照）", SideEffect.WORLD_MUTATING, true,
            """{"type":"object","properties":{"patch":{"type":"string"}},"required":["patch"],"additionalProperties":false}""")
        ) { a, ctx ->
            val res = files.applyPatch(str(a, "patch") ?: "", "step_${ctx.step}")
            if (res.ok) ok(ctx, "已应用 ${res.hunksApplied} 个 hunk：${res.filesChanged.joinToString(", ")}", res.filesChanged)
            else err(ctx, res.errors.joinToString("; "))
        }

        router.register(ToolRouter.spec("grep", "在工作区中按正则搜索（只读）", SideEffect.READ_ONLY, false,
            """{"type":"object","properties":{"query":{"type":"string"},"path":{"type":"string"},"glob":{"type":"string"}},"required":["query"],"additionalProperties":false}""")
        ) { a, ctx ->
            try {
                val m = files.grep(str(a, "query") ?: "", str(a, "path") ?: "", str(a, "glob"))
                ok(ctx, m.joinToString("\n") { "${it.path}:${it.line}: ${it.text}" }.ifEmpty { "无匹配" })
            } catch (e: Exception) { err(ctx, e.message ?: "grep failed") }
        }

        router.register(ToolRouter.spec("glob", "按通配符查找工作区文件（只读）", SideEffect.READ_ONLY, false,
            """{"type":"object","properties":{"pattern":{"type":"string"}},"required":["pattern"],"additionalProperties":false}""")
        ) { a, ctx ->
            try { ok(ctx, files.glob(str(a, "pattern") ?: "**/*").joinToString("\n").ifEmpty { "无匹配" }) }
            catch (e: Exception) { err(ctx, e.message ?: "glob failed") }
        }

        router.register(ToolRouter.spec("run_command", "在 Linux 环境执行 shell 命令（经过白名单/黑名单策略）", SideEffect.WORLD_MUTATING, true,
            """{"type":"object","properties":{"command":{"type":"string"},"timeoutMs":{"type":"integer","minimum":1000,"maximum":600000},"tabId":{"type":"string"}},"required":["command"],"additionalProperties":false}"""),
            timeoutMs = 620_000,
        ) { a, ctx ->
            val cmd = str(a, "command") ?: return@register err(ctx, "command is required")
            val tabId = str(a, "tabId") ?: terminal.openTab(title = "Agent", agentFollow = true).id
            val r = terminal.run(tabId, cmd, confirmed = true, timeoutMs = (int(a, "timeoutMs") ?: 120_000).toLong())
            if (r.ok) ok(ctx, r.output)
            else err(ctx, r.error ?: "command failed (exit ${r.exitCode})")
        }

        router.register(ToolRouter.spec("kill_process", "终止终端标签页中运行的进程", SideEffect.WORLD_MUTATING, true,
            """{"type":"object","properties":{"tabId":{"type":"string"}},"required":["tabId"],"additionalProperties":false}""")
        ) { a, ctx -> if (terminal.kill(str(a, "tabId") ?: "")) ok(ctx, "已终止") else err(ctx, "该标签页没有运行中的进程") }

        router.register(ToolRouter.spec("read_process_output", "读取终端标签页最近输出（只读）", SideEffect.READ_ONLY, false,
            """{"type":"object","properties":{"tabId":{"type":"string"},"lines":{"type":"integer","minimum":1,"maximum":500}},"required":["tabId"],"additionalProperties":false}""")
        ) { a, ctx ->
            val lines = terminal.buffer(str(a, "tabId") ?: "").takeLast(int(a, "lines") ?: 100)
            ok(ctx, lines.joinToString("\n").ifEmpty { "(无输出)" })
        }

        router.register(ToolRouter.spec("git_status", "查看 git 状态（只读）", SideEffect.READ_ONLY, false,
            """{"type":"object","properties":{},"additionalProperties":false}""")
        ) { _, ctx ->
            val st = git.status()
            if (!st.available) err(ctx, st.error ?: "git 不可用")
            else ok(ctx, buildString {
                append("branch: ").append(st.branch.ifBlank { "(detached)" }).append('\n')
                for (c in st.changes) append(c.indexStatus).append(c.workTreeStatus).append(' ').append(c.path).append('\n')
                if (st.changes.isEmpty()) append("工作区干净")
            })
        }

        router.register(ToolRouter.spec("git_diff", "查看 git diff（只读，结构化 hunk）", SideEffect.READ_ONLY, false,
            """{"type":"object","properties":{"staged":{"type":"boolean"},"path":{"type":"string"}},"additionalProperties":false}""")
        ) { a, ctx ->
            val filesDiff = git.diff(bool(a, "staged") ?: false, str(a, "path"))
            if (filesDiff.isEmpty()) return@register ok(ctx, "(无差异)")
            val text = buildString {
                for (f in filesDiff) {
                    append("diff --git a/").append(f.path).append(" b/").append(f.path).append('\n')
                    for (h in f.hunks) {
                        append("@@ -").append(h.oldStart).append(',').append(h.oldLines).append(" +").append(h.newStart).append(',').append(h.newLines).append(" @@ ").append(h.header).append('\n')
                        for (l in h.lines) append(l.kind).append(l.text).append('\n')
                    }
                }
            }
            ok(ctx, text)
        }

        router.register(ToolRouter.spec("git_add", "git add 文件", SideEffect.WORLD_MUTATING, true,
            """{"type":"object","properties":{"paths":{"type":"array","items":{"type":"string"},"minItems":1}},"required":["paths"],"additionalProperties":false}""")
        ) { a, ctx ->
            val paths = (a["paths"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
            val safe = paths.filter { !it.contains("..") }
            if (safe.isEmpty()) err(ctx, "没有可添加的路径")
            else { val out = git.add(safe); if (out.ok) ok(ctx, out.stdout.ifBlank { "已 add ${safe.size} 个文件" }) else err(ctx, out.stderr) }
        }

        router.register(ToolRouter.spec("git_commit", "提交 git 变更", SideEffect.WORLD_MUTATING, true,
            """{"type":"object","properties":{"message":{"type":"string","minLength":1,"maxLength":500}},"required":["message"],"additionalProperties":false}""")
        ) { a, ctx ->
            val out = git.commit(str(a, "message") ?: "")
            if (out.ok) ok(ctx, out.stdout) else err(ctx, out.stderr.ifBlank { "commit failed" })
        }

        router.register(ToolRouter.spec("git_checkout", "切换分支或恢复工作区文件（会改变工作区）", SideEffect.WORLD_MUTATING, true,
            """{"type":"object","properties":{"ref":{"type":"string"}},"required":["ref"],"additionalProperties":false}""")
        ) { a, ctx ->
            val out = git.checkout(str(a, "ref") ?: "")
            if (out.ok) ok(ctx, out.stdout.ifBlank { "已切换到 ${str(a, "ref")}" }) else err(ctx, out.stderr)
        }

        router.register(ToolRouter.spec("git_log", "查看提交历史（只读）", SideEffect.READ_ONLY, false,
            """{"type":"object","properties":{"limit":{"type":"integer","minimum":1,"maximum":50}},"additionalProperties":false}""")
        ) { a, ctx ->
            val log = git.log(int(a, "limit") ?: 20)
            ok(ctx, log.joinToString("\n") { "${it.hash} ${it.date} ${it.author}: ${it.subject}" }.ifEmpty { "(无提交)" })
        }

        router.register(ToolRouter.spec("run_tests", "自动识别项目类型并运行测试", SideEffect.WORLD_MUTATING, true,
            """{"type":"object","properties":{"command":{"type":"string"},"timeoutMs":{"type":"integer","minimum":5000,"maximum":1800000}},"additionalProperties":false}"""),
            timeoutMs = 1_810_000,
        ) { a, ctx ->
            val sum = tests.run(files.rootDir(), str(a, "command"), (int(a, "timeoutMs") ?: 600_000).toLong())
            when {
                !sum.applicable -> err(ctx, sum.error ?: "not_applicable")
                sum.error != null -> err(ctx, sum.error ?: "test run failed")
                else -> ok(ctx, "framework=${sum.framework} passed=${sum.passed} failed=${sum.failed} exit=${sum.exitCode}\n${sum.rawTail.takeLast(1500)}")
            }
        }

        router.register(ToolRouter.spec("parse_test_output", "解析测试输出为结构化结果（只读）", SideEffect.READ_ONLY, false,
            """{"type":"object","properties":{"framework":{"type":"string"},"output":{"type":"string"}},"required":["output"],"additionalProperties":false}""")
        ) { a, ctx ->
            val p = tests.parse(str(a, "framework") ?: "custom", str(a, "output") ?: "")
            ok(ctx, buildJsonObject {
                put("passed", p.passed); put("failed", p.failed); put("total", p.total)
                putJsonArray("cases") { p.cases.forEach { c -> addJsonObject { put("name", c.name); put("passed", c.passed) } } }
            }.toString())
        }

        router.register(ToolRouter.spec("open_preview", "在工作区预览 HTML/文件", SideEffect.READ_ONLY, false,
            """{"type":"object","properties":{"path":{"type":"string"},"html":{"type":"string"}},"additionalProperties":false}""")
        ) { a, ctx ->
            val html = str(a, "html")
            val r = if (html != null) preview.writeHtml(str(a, "path") ?: "index.html", html) else preview.previewFile(str(a, "path") ?: "index.html")
            if (r.ok) ok(ctx, r.url ?: "", listOfNotNull(r.file?.absolutePath)) else err(ctx, r.error ?: "preview failed")
        }

        router.register(ToolRouter.spec("screenshot_preview", "记录预览截图（界面层负责实际截图与回收）", SideEffect.BOOKKEEPING, false,
            """{"type":"object","properties":{"name":{"type":"string"},"html":{"type":"string"}},"additionalProperties":false}""")
        ) { a, ctx ->
            val html = str(a, "html")
            val name = str(a, "name") ?: "screenshot.png"
            if (html != null) {
                val r = preview.writeHtml("screenshot_source.html", html)
                ok(ctx, "已写入截图源 ${r.url ?: ""}，等待界面层渲染后保存为 $name", listOfNotNull(r.file?.absolutePath))
            } else ok(ctx, "screenshot 请求已排队：$name")
        }

        router.register(ToolRouter.spec("remember", "记录一条项目记忆（键值，跨会话可用）", SideEffect.BOOKKEEPING, false,
            """{"type":"object","properties":{"key":{"type":"string"},"value":{"type":"string"}},"required":["key","value"],"additionalProperties":false}""")
        ) { a, ctx -> memory.remember(str(a, "key") ?: "", str(a, "value") ?: ""); ok(ctx, "已记住 ${str(a, "key")}") }

        router.register(ToolRouter.spec("recall", "召回项目记忆（只读）", SideEffect.READ_ONLY, false,
            """{"type":"object","properties":{"query":{"type":"string"}},"additionalProperties":false}""")
        ) { a, ctx ->
            val q = str(a, "query") ?: ""
            val hit = memory.recall(q)
            ok(ctx, hit.entries.joinToString("\n") { "${it.key}: ${it.value}" }.ifEmpty { "无匹配记忆" })
        }

        router.register(ToolRouter.spec("summarize_context", "返回当前项目文件地图与记忆摘要（上下文压缩辅助）", SideEffect.BOOKKEEPING, false,
            """{"type":"object","properties":{},"additionalProperties":false}""")
        ) { _, ctx -> ok(ctx, "文件地图（前 200 项）：\n" + files.fileMap(200)) }
    }
}

/** Tiny persistent key-value memory stored in memory.json inside the workspace (.hui-agent). */
class MemoryStore(private val file: File? = null) {
    private val map = LinkedHashMap<String, String>()

    init { load() }

    private fun load() {
        val f = file ?: return
        if (!f.exists()) return
        runCatching {
            val o = Json.parseToJsonElement(f.readText()).jsonObject
            for ((k, v) in o) map[k] = (v as? JsonPrimitive)?.contentOrNull ?: v.toString()
        }
    }

    fun remember(key: String, value: String) {
        if (key.isBlank()) return
        map[key] = value
        persist()
    }

    fun recall(query: String): Map<String, String> {
        if (query.isBlank()) return map.toMap()
        return map.filter { it.key.contains(query, true) || it.value.contains(query, true) }
    }

    private fun persist() {
        val f = file ?: return
        runCatching {
            f.parentFile?.mkdirs()
            f.writeText(buildJsonObject { for ((k, v) in map) put(k, v) }.toString())
        }
    }
}
