package com.hui.agent.core.safety

import com.hui.agent.core.model.protocol.SideEffect
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path

/** Resolve the existing prefix even for a new file. A dangling link is not a missing name. */
internal fun File.realPathForAccess(): Path {
    val path = toPath().toAbsolutePath()
    var existing = path
    while (Files.notExists(existing, LinkOption.NOFOLLOW_LINKS)) {
        // Do not normalize an unresolved parent traversal into an unchecked existing path.
        if (existing.fileName.toString() == "..") throw NoSuchFileException(path.toString())
        existing = existing.parent ?: throw NoSuchFileException(path.toString())
    }
    return existing.toRealPath().resolve(existing.relativize(path)).normalize()
}

/**
 * Hard safety gate in front of every tool.
 * - workspace sandbox: all paths must resolve inside an allowed root (canonical, symlink-safe)
 * - command policy: allowlist / denylist for run_command
 * - approval policy: by sideEffect, with an optional dry-run mode
 */
class SafetyGuard(
    allowedRoots: List<File>,
    private val dryRun: Boolean = false,
    private val extraAllowlist: Set<String> = emptySet(),
) {
    private val roots: List<Path> = allowedRoots.map { it.realPathForAccess() }

    fun isPathAllowed(path: File): Boolean {
        return try {
            val p = path.realPathForAccess()
            roots.any { root -> p.startsWith(root) }
        } catch (e: Exception) { false }
    }

    fun checkPath(path: File): GuardResult {
        if (!isPathAllowed(path)) return GuardResult.Deny("path outside workspace: ${path.name}")
        return GuardResult.Allow
    }

    sealed class GuardResult {
        object Allow : GuardResult()
        data class Deny(val reason: String) : GuardResult()
        data class NeedsConfirm(val reason: String) : GuardResult()
    }

    /** Policy table: read_only/planning/bookkeeping run free; mutating asks; irreversible double-confirms. */
    fun policyFor(effect: SideEffect): GuardResult = when (effect) {
        SideEffect.READ_ONLY, SideEffect.PLANNING, SideEffect.BOOKKEEPING -> GuardResult.Allow
        SideEffect.WORLD_MUTATING -> GuardResult.NeedsConfirm("world_mutating")
        SideEffect.IRREVERSIBLE -> GuardResult.NeedsConfirm("irreversible:double-confirm")
    }

    fun dryRun(): Boolean = dryRun

    // ---- command policy ---------------------------------------------------------------

    private val hardDeny = listOf(
        Regex("""\brm\s+(-[a-zA-Z]*\s+)*-[a-zA-Z]*r[a-zA-Z]*f[a-zA-Z]*\s+/(\s|$)"""),
        Regex("""\brm\s+(-[a-zA-Z]*\s+)*-[a-zA-Z]*f[a-zA-Z]*r[a-zA-Z]*\s+/(\s|$)"""),
        Regex("""\brm\s+-rf\s+/(\s|$)"""),
        Regex("""\brm\s+-rf\s+/\*"""),
        Regex("""\b(dd|mkfs(\.[a-z0-9]+)?|fdisk|parted|wipefs|shred)\b"""),
        Regex("""\b(format)\s+[a-z]:"""),
        Regex("""\b(shutdown|reboot|poweroff|halt)\b"""),
        Regex("""\b(su|sudo)\s+"""),
        Regex("""\bchmod\s+(-R\s+)?777\s+/(\s|$)"""),
        Regex(""">\s*/dev/(sd|mmcblk|block)"""),
        Regex("""\b(curl|wget)[^|]*\|\s*(sh|bash|zsh)\b"""),
        Regex("""\binit\s+0\b"""),
        Regex(""":\(\)\s*\{\s*:\s*\|\s*:\s*&\s*\}\s*;\s*:"""),
    )

    private val allowPrefixes = (listOf(
        "ls", "pwd", "cat", "head", "tail", "wc", "file", "stat", "find", "grep", "rg", "tree",
        "git ", "python", "python3", "node", "npm ", "npx ", "pnpm ", "yarn ",
        "echo", "printf", "sed ", "awk ", "cut", "sort", "uniq", "diff", "patch",
        "mkdir", "touch", "cp ", "mv ", "tar ", "zip", "unzip", "gzip", "gunzip",
        "make", "cmake", "gcc ", "g++ ", "clang ", "javac ", "java ", "kotlinc ",
        "gradle", "gradlew", "go ", "cargo ", "rustc ", "rustup ", "pip ", "pip3 ",
        "pytest", "jest", "vitest", "tsc ", "npm test", "go test",
        "which", "env", "date", "uname", "id", "whoami", "du ", "df ",
        "apk ", "opkg ", "apt ", "apt-get "
    ) + extraAllowlist).sortedByDescending { it.length }

    fun checkCommand(cmd: String): GuardResult {
        val c = cmd.trim()
        if (c.isEmpty()) return GuardResult.Deny("empty command")
        if (hardDeny.any { it.containsMatchIn(c) }) return GuardResult.Deny("command matched hard-deny rule: ${c.take(60)}")

        // command chaining: every segment must pass the policy independently
        val segments = splitSegments(c).map { it.trim() }.filter { it.isNotEmpty() }
        if (segments.size > 1) {
            var worst: GuardResult = GuardResult.Allow
            for (s in segments) {
                when (val r = checkCommand(s)) {
                    is GuardResult.Deny -> return r
                    is GuardResult.NeedsConfirm -> worst = r
                    else -> Unit
                }
            }
            if (worst is GuardResult.NeedsConfirm) return worst
        }

        val allowed = allowPrefixes.any { c == it.trim() || c.startsWith(it) }
        if (allowed) return GuardResult.Allow
        // unknown command: not a deny, but must be confirmed
        return GuardResult.NeedsConfirm("command not in allowlist")
    }

    private fun splitSegments(c: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var quote: Char? = null
        var i = 0
        while (i < c.length) {
            val ch = c[i]
            if (quote != null) {
                cur.append(ch); if (ch == quote) quote = null; i++; continue
            }
            if (ch == '\'' || ch == '"') { quote = ch; cur.append(ch); i++; continue }
            if (ch == ';' || ch == '|' || ch == '&' || ch == '\n') {
                out += cur.toString(); cur.clear(); i++; continue
            }
            cur.append(ch); i++
        }
        out += cur.toString()
        return out
    }
}
