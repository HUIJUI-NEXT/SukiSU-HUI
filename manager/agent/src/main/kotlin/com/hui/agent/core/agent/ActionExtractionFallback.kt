package com.hui.agent.core.agent

import com.hui.agent.core.model.protocol.ToolCall
import com.hui.agent.core.model.protocol.ToolSpec
import kotlinx.serialization.json.*

/**
 * When the model answers with plain prose containing a fenced code block or a shell command but
 * no structured tool_calls, the turn is NOT complete. We either:
 *  1) detect a plausible action -> ask the model to repair into the json action protocol, or
 *  2) surface a "pending proposal" the user can accept with one tap.
 */
object ActionExtractionFallback {
    data class DetectedAction(val toolName: String, val args: JsonObject, val sourceText: String, val kind: String)
    data class Proposal(val proposalId: String, val toolName: String, val args: JsonObject, val sourceText: String, val reason: String)

    private val fence = Regex("```([A-Za-z0-9_+\\-]*)\\s*\\n([\\s\\S]*?)```")
    private val shellPromptLine = Regex("(?m)^\\s*\\$\\s+(.+)$")
    private val shellLangs = setOf("bash", "sh", "shell", "zsh", "console", "terminal", "cmd")
    private val diffLangs = setOf("diff", "patch")

    fun detect(text: String, tools: List<ToolSpec>): DetectedAction? {
        if (text.isBlank()) return null
        val names = tools.map { it.name }.toSet()

        for (m in fence.findAll(text)) {
            val lang = m.groupValues[1].lowercase()
            val body = m.groupValues[2].trim()
            if (body.isEmpty()) continue
            if (lang in diffLangs || (body.lines().take(3).any { it.startsWith("--- ") || it.startsWith("@@") } && names.contains("apply_patch"))) {
                if (names.contains("apply_patch")) {
                    return DetectedAction("apply_patch", buildJsonObject { put("patch", body) }, body.take(600), "diff_fence")
                }
            }
            if (lang in shellLangs) {
                if (names.contains("run_command")) {
                    val cmd = body.lines().filter { it.isNotBlank() }.joinToString(" && ")
                    return DetectedAction("run_command", buildJsonObject { put("command", cmd) }, body.take(600), "shell_fence")
                }
            }
        }
        // bare "$ cmd" lines
        val prompt = shellPromptLine.find(text)?.groupValues?.get(1)?.trim()
        if (!prompt.isNullOrBlank() && names.contains("run_command")) {
            return DetectedAction("run_command", buildJsonObject { put("command", prompt) }, text.take(600), "shell_prompt")
        }
        return null
    }

    fun repairPrompt(reason: String, tools: List<ToolSpec>): String = buildString {
        append("Your previous reply looked like it wanted to act but contained no tool call (${reason}). ")
        append("Do not answer in prose. Emit exactly one tool call using the native tool-calling interface. ")
        append("If no action is needed, reply with your final answer and no code block. Available tools: ")
        append(tools.joinToString(", ") { it.name }).append('.')
    }

    fun toProposal(action: DetectedAction, reason: String = "no_structured_tool_call"): Proposal =
        Proposal("proposal_${System.nanoTime()}", action.toolName, action.args, action.sourceText, reason)

    fun proposalToToolCall(p: Proposal): ToolCall = ToolCall("call_${p.proposalId}", p.toolName, p.args)

    fun sourceJson(p: Proposal): String = p.args.toString()
}
