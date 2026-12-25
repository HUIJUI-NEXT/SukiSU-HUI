package com.hui.agent.ui.state

/** 跨页面请求「打开某个项目的某个旧对话」的一次性通道（Dashboard 最近会话 → 对话页）。 */
object OpenSessionBus {
    private val pending = java.util.concurrent.atomic.AtomicReference<Pair<String, String>?>()

    fun request(projectId: String, sessionId: String) { pending.set(projectId to sessionId) }

    /** 旧导航请求只允许目标项目消费，不能串到后来打开的项目。 */
    fun consume(projectId: String): String? = pending.getAndSet(null)?.takeIf { it.first == projectId }?.second
}
