package com.hui.agent.core.workspace

import com.hui.agent.core.permission.ShellExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class TestCaseResult(val name: String, val passed: Boolean, val detail: String? = null)
data class TestSummary(
    val framework: String,
    val command: String,
    val exitCode: Int,
    val passed: Int,
    val failed: Int,
    val total: Int,
    val durationMs: Long,
    val cases: List<TestCaseResult>,
    val rawTail: String,
    val error: String? = null,
) {
    /** False when no test framework was detected (framework == "not_applicable"). */
    val applicable: Boolean get() = framework != NOT_APPLICABLE
    val ok: Boolean get() = applicable && exitCode == 0 && failed == 0 && error == null

    companion object { const val NOT_APPLICABLE = "not_applicable" }
}

/** Detects project type, runs the test command in the Linux environment, parses output. */
class TestRunner(private val shell: ShellExecutor) {

    fun detect(projectDir: File): Pair<String, String>? {
        val f = { name: String -> File(projectDir, name).exists() }
        return when {
            f("gradlew") -> "gradle" to "./gradlew test"
            f("build.gradle.kts") || f("build.gradle") -> "gradle" to "gradle test"
            f("package.json") -> {
                val pkg = runCatching { File(projectDir, "package.json").readText() }.getOrDefault("")
                if (Regex("\"test\"\\s*:").containsMatchIn(pkg)) "npm" to "npm test -- --run" else "npm" to "npm test"
            }
            f("pyproject.toml") || f("pytest.ini") || f("setup.cfg") -> "pytest" to "python3 -m pytest -q"
            f("Cargo.toml") -> "cargo" to "cargo test"
            f("go.mod") -> "go" to "go test ./..."
            f("pom.xml") -> "maven" to "mvn -q test"
            else -> null
        }
    }

    suspend fun run(
        projectDir: File,
        commandOverride: String? = null,
        timeoutMs: Long = 600_000,
        onLine: (String) -> Unit = {},
    ): TestSummary = withContext(Dispatchers.IO) {
        val detected = detect(projectDir)
        val command = commandOverride ?: detected?.second
        if (command == null) {
            // Never throws: explicit not_applicable result.
            return@withContext TestSummary(
                framework = TestSummary.NOT_APPLICABLE, command = "", exitCode = 0,
                passed = 0, failed = 0, total = 0, durationMs = 0, cases = emptyList(), rawTail = "",
                error = "not_applicable: 未识别到测试框架（无 gradlew/package.json/pytest/Cargo.toml/go.mod/pom.xml）",
            )
        }
        val framework = detected?.first ?: "custom"
        if (!shell.available) {
            return@withContext TestSummary(framework, command, -1, 0, 0, 0, 0, emptyList(), "",
                error = shell.unavailableReason ?: "执行环境不可用（需要 Shizuku 或本地 Shell）")
        }
        val t0 = System.nanoTime()
        val out = shell.exec("cd '${projectDir.absolutePath.replace("'", "'\\''")}' && $command", timeoutMs)
        val ms = (System.nanoTime() - t0) / 1_000_000
        out.stdout.lines().forEach(onLine)
        if (out.stderr.isNotBlank()) out.stderr.lines().forEach(onLine)
        val parsed = parse(framework, out.stdout + "\n" + out.stderr)
        TestSummary(
            framework = framework, command = command, exitCode = out.exitCode,
            passed = parsed.passed, failed = parsed.failed, total = parsed.total,
            durationMs = ms, cases = parsed.cases, rawTail = (out.stdout + "\n" + out.stderr).takeLast(4000),
            error = if (out.timedOut) "测试超时（${timeoutMs}ms）" else null,
        )
    }

    data class Parsed(val passed: Int, val failed: Int, val total: Int, val cases: List<TestCaseResult>)

    fun parse(framework: String, output: String): Parsed {
        val cases = ArrayList<TestCaseResult>()
        var passed = 0; var failed = 0
        val lines = output.lines()

        // JUnit / Gradle: "ClassName > testName PASSED/FAILED"
        val junit = Regex("""^(.+?)\s*>\s*(.+?)\s+(PASSED|FAILED|SKIPPED)\s*$""")
        for (l in lines) {
            val m = junit.find(l.trim()) ?: continue
            when (m.groupValues[3]) {
                "PASSED" -> { passed++; cases += TestCaseResult("${m.groupValues[1]}.${m.groupValues[2]}", true) }
                "FAILED" -> { failed++; cases += TestCaseResult("${m.groupValues[1]}.${m.groupValues[2]}", false) }
            }
        }
        // pytest summary
        Regex("""(\d+)\s+passed""").find(output)?.let { passed = maxOf(passed, it.groupValues[1].toInt()) }
        Regex("""(\d+)\s+failed""").find(output)?.let { failed = maxOf(failed, it.groupValues[1].toInt()) }
        Regex("""^(\S+::\S+)\s+(PASSED|FAILED)""", RegexOption.MULTILINE).findAll(output).forEach { m ->
            val ok = m.groupValues[2] == "PASSED"
            cases += TestCaseResult(m.groupValues[1], ok)
        }
        // jest / vitest
        Regex("""^\s*([✓✔])\s+(.+)$""", RegexOption.MULTILINE).findAll(output).forEach { m ->
            cases += TestCaseResult(m.groupValues[2].trim(), true)
        }
        Regex("""^\s*([✕✘×])\s+(.+)$""", RegexOption.MULTILINE).findAll(output).forEach { m ->
            cases += TestCaseResult(m.groupValues[2].trim(), false)
        }
        // cargo
        Regex("""test result:\s+\w+\.\s+(\d+)\s+passed;\s+(\d+)\s+failed""").find(output)?.let {
            passed = maxOf(passed, it.groupValues[1].toInt())
            failed = maxOf(failed, it.groupValues[2].toInt())
        }
        if (cases.isNotEmpty()) {
            passed = maxOf(passed, cases.count { it.passed })
            failed = maxOf(failed, cases.count { !it.passed })
        }
        return Parsed(passed, failed, passed + failed, cases)
    }
}
