package com.hui.agent.core.agent

import com.hui.agent.core.audit.AuditSink
import com.hui.agent.core.model.protocol.Usage

/** F2 · 全局预算上限。默认值等同于“无限制”，由调用方按场景收紧。 */
data class BudgetLimits(
    val maxTotalTokens: Long = Long.MAX_VALUE,
    val maxToolCalls: Int = Int.MAX_VALUE,
    val maxWallTimeMs: Long = Long.MAX_VALUE,
)

data class ToolUsageStat(
    val name: String,
    val calls: Int = 0,
    val failures: Int = 0,
    val blocked: Int = 0,
    val totalDurationMs: Long = 0L,
    val tokens: Long = 0L,
)

enum class BudgetBreach { NONE, TOTAL_TOKENS, TOOL_CALLS, WALL_TIME }

data class BudgetSnapshot(
    val tokens: Long = 0L,
    val toolCalls: Int = 0,
    val wallTimeMs: Long = 0L,
    val limits: BudgetLimits = BudgetLimits(),
    val perTool: List<ToolUsageStat> = emptyList(),
    val totalFailures: Int = 0,
    val totalBlocked: Int = 0,
) {
    /** 0f..1f+；取三个维度中占比最大者。 */
    val ratio: Float
        get() {
            val t = if (limits.maxTotalTokens in 1 until Long.MAX_VALUE) tokens.toFloat() / limits.maxTotalTokens else 0f
            val c = if (limits.maxToolCalls in 1 until Int.MAX_VALUE) toolCalls.toFloat() / limits.maxToolCalls else 0f
            val w = if (limits.maxWallTimeMs in 1 until Long.MAX_VALUE) wallTimeMs.toFloat() / limits.maxWallTimeMs else 0f
            return maxOf(t, c, w)
        }

    val tokenRatio: Float
        get() = if (limits.maxTotalTokens in 1 until Long.MAX_VALUE) (tokens.toFloat() / limits.maxTotalTokens).coerceIn(0f, 1f) else 0f

    val breach: BudgetBreach
        get() = when {
            tokens > limits.maxTotalTokens -> BudgetBreach.TOTAL_TOKENS
            toolCalls > limits.maxToolCalls -> BudgetBreach.TOOL_CALLS
            wallTimeMs > limits.maxWallTimeMs -> BudgetBreach.WALL_TIME
            else -> BudgetBreach.NONE
        }

    fun topTools(n: Int = 3): List<ToolUsageStat> = perTool.sortedByDescending { it.totalDurationMs }.take(n)
}

/**
 * F2 · 工具预算追踪器：按工具统计调用次数 / 耗时 / 失败 / 被拦截，并汇总 token 与墙钟时间。
 * AgentLoop 在每一步开始、每次模型返回后调用 checkAndReport；超预算时以 OUT_OF_BUDGET 结束本轮。
 * 记录是线程安全的；clock 可注入，便于测试虚拟时间。
 */
class ToolBudget(
    val limits: BudgetLimits = BudgetLimits(),
    private val audit: AuditSink? = null,
    private val nanoClock: () -> Long = { System.nanoTime() },
) {
    private val lock = Any()
    private var startedAtNs: Long = nanoClock()
    private var totalTokens: Long = 0L
    private var toolCalls: Int = 0
    private var totalToolDurationMs: Long = 0L
    private val perTool = LinkedHashMap<String, ToolUsageStat>()
    private var reported: BudgetBreach = BudgetBreach.NONE

    fun reset() {
        synchronized(lock) {
            startedAtNs = nanoClock()
            totalTokens = 0L; toolCalls = 0; totalToolDurationMs = 0L
            perTool.clear(); reported = BudgetBreach.NONE
        }
    }

    fun recordModel(usage: Usage) {
        synchronized(lock) { totalTokens += usage.total.toLong() }
    }

    fun recordTool(name: String, durationMs: Long, ok: Boolean, blocked: Boolean = false) {
        synchronized(lock) {
            toolCalls++
            val d = durationMs.coerceAtLeast(0L)
            totalToolDurationMs += d
            val e = perTool[name] ?: ToolUsageStat(name)
            perTool[name] = e.copy(
                calls = e.calls + 1,
                failures = e.failures + if (!ok) 1 else 0,
                blocked = e.blocked + if (blocked) 1 else 0,
                totalDurationMs = e.totalDurationMs + d,
            )
        }
    }

    fun snapshot(): BudgetSnapshot = synchronized(lock) {
        val wall = ((nanoClock() - startedAtNs) / 1_000_000L).coerceAtLeast(0L)
        BudgetSnapshot(
            tokens = totalTokens, toolCalls = toolCalls, wallTimeMs = wall,
            limits = limits, perTool = perTool.values.toList(),
            totalFailures = perTool.values.sumOf { it.failures },
            totalBlocked = perTool.values.sumOf { it.blocked },
        )
    }

    fun breach(): BudgetBreach = snapshot().breach

    /**
     * 返回当前超预算原因；首次出现时写一条 `BudgetExceeded` 审计（同一原因不会重复写）。
     * 返回值 NONE 表示仍在预算内。
     */
    fun checkAndReport(turn: Int, step: Int): BudgetBreach {
        val b = breach()
        if (b == BudgetBreach.NONE) return b
        synchronized(lock) {
            if (reported != b) {
                reported = b
                val s = snapshot()
                val (used, limit) = when (b) {
                    BudgetBreach.TOTAL_TOKENS -> s.tokens to s.limits.maxTotalTokens
                    BudgetBreach.TOOL_CALLS -> s.toolCalls.toLong() to s.limits.maxToolCalls.toLong()
                    else -> s.wallTimeMs to s.limits.maxWallTimeMs
                }
                audit?.audit("BudgetExceeded", mapOf(
                    "turn" to turn, "step" to step, "reason" to b.name, "outcome" to "OUT_OF_BUDGET",
                    "used" to used, "limit" to limit, "tokens" to s.tokens, "toolCalls" to s.toolCalls,
                    "wallTimeMs" to s.wallTimeMs, "maxTotalTokens" to s.limits.maxTotalTokens,
                    "maxToolCalls" to s.limits.maxToolCalls, "maxWallTimeMs" to s.limits.maxWallTimeMs,
                ))
            }
        }
        return b
    }

    /** 当前 breach 对应的 (used, limit)，用于 TurnBudgetExceeded 事件与 UI。 */
    fun usedAndLimit(b: BudgetBreach): Pair<Long, Long> {
        val s = snapshot()
        return when (b) {
            BudgetBreach.TOTAL_TOKENS -> s.tokens to s.limits.maxTotalTokens
            BudgetBreach.TOOL_CALLS -> s.toolCalls.toLong() to s.limits.maxToolCalls.toLong()
            BudgetBreach.WALL_TIME -> s.wallTimeMs to s.limits.maxWallTimeMs
            BudgetBreach.NONE -> 0L to 0L
        }
    }
}
