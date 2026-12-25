package com.hui.agent.core.agent

/**
 * 记忆钩子：AgentLoop 唯一需要知道的「记忆」接口。
 * 实现放在 com.hui.agent.core.memory（HindsightEngine），AgentLoop 不依赖具体实现。
 */
interface MemoryHook {
    /** 每轮第一步调用一次：返回可注入 system prompt 的记忆摘要（空串 = 不注入）。 */
    suspend fun recallBlock(turn: Int, query: String): String = ""

    /** 一轮以 STOP 正常结束后调用：把本轮的「用户请求 + 结论」写回记忆库。 */
    suspend fun onTurnEnd(turn: Int, userText: String, finalText: String, tools: List<String>) {}
}
