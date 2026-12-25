package com.hui.agent.core.orchestration

/**
 * 子智能体首轮 user 消息的运行信封（参考 Eta SubagentContextEnvelope）。
 * 身份、边界、时间放 user 侧，系统提示与主会话保持一致，便于复用服务端缓存。
 */
object SubagentEnvelope {
    fun wrap(
        subagentId: String,
        description: String,
        prompt: String,
        readonly: Boolean,
        workspace: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): String = buildString(prompt.length + 900) {
        appendLine("<subagent_context>")
        append("subagent_id: ").appendLine(subagentId)
        append("task_title: ").appendLine(description)
        appendLine("delegation_depth: 1/1 (do not call `subagent` again; execute directly)")
        append("access_mode: ").appendLine(if (readonly) "readonly" else "full")
        append("workspace: ").appendLine(workspace)
        append("device_time: ").appendLine(java.time.Instant.ofEpochMilli(nowMillis).toString())
        appendLine()
        appendLine("运行契约：你是主 Agent 派发的子智能体，收到的指令来自主 Agent 而非终端用户。")
        appendLine("主 Agent 看不到你的中间思考与工具原始结果，只能收到你结束时的最后一条回复。")
        appendLine("不要向终端用户直接提问；缺少前置条件或遇到权限限制时，在最终回复中清晰说明证据与缺口。")
        if (readonly) {
            appendLine("当前处于只读取证锁（readonly=true）：写文件、跑命令等变更工具已在执行器边界移除，请只用只读工具取证。")
        } else {
            appendLine("当前处于可执行模式：不可嵌套调用 subagent；写文件/跑命令前先确认路径在 workspace 内。")
        }
        appendLine("</subagent_context>")
        appendLine()
        val brief = WorkerBrief.header()
        if (brief.isNotEmpty()) {
            append(brief)
            appendLine()
        }
        append(prompt)
    }
}
