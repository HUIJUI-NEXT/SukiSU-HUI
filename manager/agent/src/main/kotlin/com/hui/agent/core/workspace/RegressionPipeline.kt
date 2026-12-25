package com.hui.agent.core.workspace

import com.hui.agent.core.audit.AuditSink
import com.hui.agent.core.session.SessionLog
import java.io.File

/** F5 · 单次回归运行的记录（写入 SessionLog 事件 RegressionRun）。 */
data class RegressionRun(
    val turn: Int,
    val step: Int,
    val framework: String,
    val passed: Int,
    val failed: Int,
    val newFailures: Int,
    val fixedFailures: Int,
    val durationMs: Long,
    val applicable: Boolean,
    val error: String? = null,
) {
    val ok: Boolean get() = applicable && error == null && failed == 0
}

enum class RegressionState { IDLE, RUNNING, PASSED, NEW_FAILURES, FIXING, FIX_SUCCEEDED, FIX_FAILED, NOT_APPLICABLE }

data class RegressionOutcome(
    val run: RegressionRun,
    val state: RegressionState,
    val fixAttempted: Boolean = false,
    val fixSucceeded: Boolean = false,
    val newFailureNames: List<String> = emptyList(),
) {
    val ok: Boolean get() = state == RegressionState.PASSED || state == RegressionState.FIX_SUCCEEDED || state == RegressionState.NOT_APPLICABLE
}

/**
 * F5 · 回归测试流水线。
 *
 * - 每次 mutating 工具执行之后由 AgentLoop 调用 afterMutation（可关闭 enabled=false）
 * - 记录 passed / failed / newFailures（与上一次运行的失败集合对比）/ durationMs
 * - 结构化结果写 SessionLog 事件 `RegressionRun`
 * - newFailures > 0 时调用注入的 fixer（只做一次修复），修复后重跑验证：成功 → FIX_SUCCEEDED，失败 → FIX_FAILED
 */
class RegressionPipeline(
    private val runner: suspend (File) -> TestSummary,
    private val log: SessionLog? = null,
    private val audit: AuditSink? = null,
    private val enabled: Boolean = true,
) {
    private val lock = Any()
    private var lastFailureNames: Set<String> = emptySet()
    private var lastFailedCount: Int = 0
    private var hasBaseline: Boolean = false

    fun resetBaseline() {
        synchronized(lock) { lastFailureNames = emptySet(); lastFailedCount = 0; hasBaseline = false }
    }

    fun baselineFailures(): Set<String> = synchronized(lock) { lastFailureNames }

    suspend fun afterMutation(
        projectDir: File,
        turn: Int,
        step: Int,
        fixer: (suspend (RegressionOutcome) -> Boolean)? = null,
    ): RegressionOutcome {
        if (!enabled) {
            val run = RegressionRun(turn, step, "disabled", 0, 0, 0, 0, 0, applicable = false, error = "regression pipeline disabled")
            return RegressionOutcome(run, RegressionState.NOT_APPLICABLE)
        }
        val summary = try {
            runner(projectDir)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val run = RegressionRun(turn, step, "unknown", 0, 0, 0, 0, 0, applicable = true, error = e.message ?: "runner failed")
            record(run)
            return RegressionOutcome(run, RegressionState.FIX_FAILED)
        }
        if (!summary.applicable) {
            val run = RegressionRun(turn, step, summary.framework, 0, 0, 0, 0, summary.durationMs, applicable = false, error = summary.error)
            record(run)
            return RegressionOutcome(run, RegressionState.NOT_APPLICABLE)
        }

        val (baseNames, baseCount) = synchronized(lock) { lastFailureNames to lastFailedCount }
        val failedNames = summary.cases.filter { !it.passed }.map { it.name }.toSet()
        val countOnly = summary.cases.isEmpty()
        val newCount = if (countOnly) (summary.failed - baseCount).coerceAtLeast(0)
        else failedNames.count { it !in baseNames }
        val newFailureNames = if (countOnly) emptyList() else failedNames.filter { it !in baseNames }
        val fixedCount = (baseCount - summary.failed).coerceAtLeast(0)

        val run = RegressionRun(
            turn = turn, step = step, framework = summary.framework,
            passed = summary.passed, failed = summary.failed, newFailures = newCount,
            fixedFailures = fixedCount, durationMs = summary.durationMs, applicable = true, error = summary.error,
        )
        record(run)
        synchronized(lock) {
            lastFailureNames = failedNames
            lastFailedCount = summary.failed
            hasBaseline = true
        }

        var outcome = RegressionOutcome(
            run = run,
            state = when {
                summary.error != null -> RegressionState.FIX_FAILED
                newCount > 0 -> RegressionState.NEW_FAILURES
                else -> RegressionState.PASSED
            },
            newFailureNames = newFailureNames,
        )

        if (newCount > 0 && fixer != null) {
            audit?.audit("RegressionFixStart", mapOf("turn" to turn, "step" to step, "newFailures" to newCount, "names" to newFailureNames.joinToString(",")))
            val fixedOk = try {
                fixer(outcome.copy(state = RegressionState.FIXING))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            val after = try { runner(projectDir) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
            val succeeded = fixedOk && after != null && after.applicable && after.failed == 0 && after.error == null
            if (after != null && after.applicable) {
                val afterFailedNames = after.cases.filter { !it.passed }.map { it.name }.toSet()
                record(RegressionRun(
                    turn = turn, step = step, framework = after.framework,
                    passed = after.passed, failed = after.failed, newFailures = 0,
                    fixedFailures = (newCount - after.failed).coerceAtLeast(0),
                    durationMs = after.durationMs, applicable = true, error = after.error,
                ))
                synchronized(lock) {
                    lastFailureNames = afterFailedNames
                    lastFailedCount = after.failed
                }
            }
            outcome = outcome.copy(
                state = if (succeeded) RegressionState.FIX_SUCCEEDED else RegressionState.FIX_FAILED,
                fixAttempted = true, fixSucceeded = succeeded,
            )
            audit?.audit("RegressionFix", mapOf("turn" to turn, "step" to step, "succeeded" to succeeded, "state" to outcome.state.name))
        }
        return outcome
    }

    private fun record(run: RegressionRun) {
        val fields = mapOf(
            "turn" to run.turn, "step" to run.step, "framework" to run.framework,
            "passed" to run.passed, "failed" to run.failed, "newFailures" to run.newFailures,
            "fixedFailures" to run.fixedFailures, "durationMs" to run.durationMs,
            "ok" to run.ok, "applicable" to run.applicable, "error" to run.error,
        )
        log?.audit("RegressionRun", fields)
        audit?.audit("RegressionRun", fields)
    }
}
