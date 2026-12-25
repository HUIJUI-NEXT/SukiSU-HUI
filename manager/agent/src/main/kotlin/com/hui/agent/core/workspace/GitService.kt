package com.hui.agent.core.workspace

import com.hui.agent.core.permission.ShellExecutor
import com.hui.agent.core.permission.ShellOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class GitChange(val path: String, val indexStatus: Char, val workTreeStatus: Char, val staged: Boolean) {
    val label: String get() = when {
        indexStatus == '?' -> "未跟踪"
        indexStatus == 'A' -> "新增"
        indexStatus == 'D' || workTreeStatus == 'D' -> "删除"
        indexStatus == 'R' -> "重命名"
        indexStatus == 'M' || workTreeStatus == 'M' -> "已修改"
        else -> statusText(indexStatus, workTreeStatus)
    }
    private fun statusText(a: Char, b: Char) = "状态 $a$b"
}

data class GitCommit(val hash: String, val author: String, val date: String, val subject: String)
data class GitStatus(val available: Boolean, val branch: String, val changes: List<GitChange>, val error: String?)

/**
 * Git integration. All commands run through ShellExecutor (Shizuku on device, local in tests).
 * Diff is parsed into DiffFile/DiffHunk and accepted/rejected hunk-by-hunk through FileService.
 */
class GitService(private val root: File, private val shell: ShellExecutor, private val parser: FileService = FileService(root)) {

    private suspend fun git(vararg args: String, timeoutMs: Long = 20_000): ShellOutput {
        if (!shell.available) return ShellOutput(-1, "", shell.unavailableReason ?: "shell unavailable")
        val cmd = buildString {
            append("git -C ").append(quote(root.absolutePath)).append(' ')
            append(args.joinToString(" ") { quote(it) })
        }
        return shell.exec(cmd, timeoutMs)
    }

    suspend fun status(): GitStatus = withContext(Dispatchers.IO) {
        if (!shell.available) return@withContext GitStatus(false, "", emptyList(), shell.unavailableReason ?: "shell unavailable")
        val out = git("status", "--porcelain=v1", "-b")
        if (!out.ok) return@withContext GitStatus(false, "", emptyList(), out.stderr.ifBlank { "git status failed (${out.exitCode})" })
        var branch = ""
        val changes = ArrayList<GitChange>()
        for (line in out.stdout.lines()) {
            if (line.isBlank()) continue
            if (line.startsWith("## ")) { branch = line.removePrefix("## ").substringBefore("...").trim(); continue }
            if (line.length < 4) continue
            val x = line[0]; val y = line[1]
            val path = line.substring(3).substringAfter(" -> ").trim('"')
            changes += GitChange(path, x, y, staged = x != ' ' && x != '?')
        }
        GitStatus(true, branch, changes, null)
    }

    suspend fun diff(staged: Boolean = false, path: String? = null): List<DiffFile> = withContext(Dispatchers.IO) {
        val args = ArrayList<String>().apply { add("diff"); add("--no-color"); if (staged) add("--cached"); path?.let { add("--"); add(it) } }
        val out = git(*args.toTypedArray())
        if (!out.ok) return@withContext emptyList()
        parser.parsePatch(out.stdout)
    }

    suspend fun diffForNewFiles(): List<DiffFile> {
        // Untracked files need --no-index style diff; render them as full-add hunks
        val st = status()
        val out = ArrayList<DiffFile>()
        for (c in st.changes) {
            if (c.indexStatus != '?') continue
            val f = File(root, c.path)
            if (!f.isFile || f.length() > 512_000) continue
            val lines = runCatching { f.readLines() }.getOrNull() ?: continue
            val hunk = DiffHunk(0, 0, 1, lines.size, "new file", lines.map { DiffLine('+', it) })
            out += DiffFile(c.path, null, listOf(hunk))
        }
        return out
    }

    suspend fun add(paths: List<String>): ShellOutput = git(*(listOf("add", "--") + paths).toTypedArray())

    suspend fun commit(message: String): ShellOutput = git("commit", "-m", message)

    suspend fun branch(): List<String> = git("branch", "--format=%(refname:short)").takeIf { it.ok }?.stdout
        ?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

    suspend fun createBranch(name: String): ShellOutput = git("checkout", "-b", name)

    suspend fun checkout(ref: String): ShellOutput = git("checkout", ref)

    suspend fun log(limit: Int = 20): List<GitCommit> = git("log", "-n", limit.toString(), "--pretty=format:%h\u001f%an\u001f%ad\u001f%s", "--date=short")
        .takeIf { it.ok }?.stdout?.lines()?.mapNotNull { l ->
            val p = l.split('\u001f')
            if (p.size < 4) null else GitCommit(p[0], p[1], p[2], p[3])
        } ?: emptyList()

    /** Accept or reject one hunk in the working tree (DiffReviewScreen). */
    fun applyHunk(file: DiffFile, hunk: DiffHunk, accept: Boolean, stepKey: String): PatchResult =
        parser.applySingleHunk(file.path, hunk, accept, stepKey)

    /** Reject all hunks of a file (working tree back to index state). */
    suspend fun discardWorkingChanges(path: String): ShellOutput = git("checkout", "--", path)

    private fun quote(s: String) = "'" + s.replace("'", "'\\''") + "'"
}
