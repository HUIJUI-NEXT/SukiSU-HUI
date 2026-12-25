package com.hui.agent.core.workspace

import com.hui.agent.core.safety.SafetyGuard
import com.hui.agent.core.safety.realPathForAccess
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

class SandboxViolation(message: String) : Exception(message)

data class FileNode(val path: String, val name: String, val isDir: Boolean, val size: Long)
data class GrepMatch(val path: String, val line: Int, val text: String)

data class DiffLine(val kind: Char, val text: String, val noNewline: Boolean = false) // ' ' context, '+' add, '-' remove
data class DiffHunk(
    val oldStart: Int, val oldLines: Int, val newStart: Int, val newLines: Int,
    val header: String, val lines: List<DiffLine>,
) {
    fun toPatch(filePath: String, reverse: Boolean = false): String = buildString {
        append("--- a/").append(filePath).append('\n')
        append("+++ b/").append(filePath).append('\n')
        append("@@ -").append(oldStart).append(',').append(oldLines).append(" +").append(newStart).append(',').append(newLines).append(" @@\n")
        for (l in lines) {
            append(l.kind).append(l.text).append('\n')
            if (l.noNewline) append("\\ No newline at end of file\n")
        }
        if (reverse) append("@@END@@\n")
    }
}
data class DiffFile(val path: String, val oldPath: String? = null, val hunks: List<DiffHunk> = emptyList(), val binary: Boolean = false)
data class PatchResult(val ok: Boolean, val filesChanged: List<String>, val hunksApplied: Int, val errors: List<String>)
data class FileSnapshot(val relPath: String, val existed: Boolean, val bytes: ByteArray?)

/**
 * Workspace file service: canonical sandbox, file lock, snapshots and rollback.
 * apply_patch is the ONLY entry point the agent uses to modify files; it always snapshots first.
 */
class FileService(
    private val root: File,
    private val guard: SafetyGuard? = null,
    private val maxFileBytes: Long = 2L * 1024 * 1024,
) {
    private val lock = ReentrantReadWriteLock()
    private val stepSnapshots = LinkedHashMap<String, LinkedHashMap<String, FileSnapshot>>()
    private val sessionBaseline = LinkedHashMap<String, FileSnapshot>()
    private val skipDirs = setOf(".git", ".hui-agent", "node_modules", "build", ".gradle", ".idea", "__pycache__")

    init { root.mkdirs() }
    private val rootPath = root.realPathForAccess()

    fun rootDir(): File = root

    private fun skipEntry(f: File): Boolean = try {
        val attrs = Files.readAttributes(f.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        attrs.isSymbolicLink || attrs.isOther
    } catch (e: Exception) { true }

    private fun workspaceFiles(base: File) = base.walkTopDown()
        .onEnter { it.name !in skipDirs && !skipEntry(it) }
        .filter { !skipEntry(it) && it.isFile }

    fun resolve(path: String): File {
        val f = if (File(path).isAbsolute) File(path) else File(root, path)
        val resolved = try { f.realPathForAccess() } catch (e: Exception) { throw SandboxViolation("invalid path: ${path.take(120)}") }
        if (!resolved.startsWith(rootPath)) {
            throw SandboxViolation("path escapes workspace sandbox: ${path.take(120)}")
        }
        val canon = resolved.toFile()
        if (guard != null && !guard.isPathAllowed(canon)) throw SandboxViolation("path not allowed by SafetyGuard: ${path.take(120)}")
        return canon
    }

    fun rel(f: File): String = rootPath.relativize(f.toPath().toAbsolutePath()).toString().replace(File.separatorChar, '/')

    fun exists(path: String): Boolean = lock.read { resolve(path).exists() }

    fun isDir(path: String): Boolean = lock.read { resolve(path).isDirectory }

    fun listDir(path: String = "", depth: Int = 1): List<FileNode> = lock.read {
        val base = resolve(path)
        if (!base.exists()) throw java.io.FileNotFoundException("not found: $path")
        val out = ArrayList<FileNode>()
        fun walk(dir: File, level: Int) {
            val children = dir.listFiles()?.filterNot(::skipEntry)?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: return
            for (c in children) {
                if (c.isDirectory && c.name in skipDirs) continue
                val r = rel(c)
                out += FileNode(r, c.name, c.isDirectory, if (c.isFile) c.length() else 0L)
                if (c.isDirectory && level < depth) walk(c, level + 1)
            }
        }
        walk(base, 1)
        out
    }

    fun readFile(path: String, maxBytes: Long = maxFileBytes): String = lock.read {
        val f = resolve(path)
        if (!f.exists()) throw java.io.FileNotFoundException("file not found: $path")
        if (f.isDirectory) throw IllegalArgumentException("is a directory: $path")
        val bytes = f.inputStream().use { it.readNBytes(maxBytes.toInt().coerceAtMost(Int.MAX_VALUE)) }
        val text = bytes.toString(Charsets.UTF_8)
        if (f.length() > maxBytes) text + "\n…[truncated ${f.length() - maxBytes} bytes]" else text
    }

    fun readBytes(path: String): ByteArray = lock.read { resolve(path).readBytes() }

    /** Snapshot before any mutation; snapshots are grouped by stepKey for rollback. */
    private fun snapshot(relPath: String, stepKey: String?, before: FileSnapshot? = null) {
        val step = stepKey?.let { stepSnapshots.getOrPut(it) { LinkedHashMap() } }
        if ((step == null || relPath in step) && relPath in sessionBaseline) return
        val snap = before ?: capture(relPath)
        step?.putIfAbsent(relPath, snap)
        sessionBaseline.putIfAbsent(relPath, snap)
    }

    private fun capture(relPath: String): FileSnapshot {
        val f = resolve(relPath)
        return if (f.exists() && f.isFile) FileSnapshot(relPath, true, f.readBytes()) else FileSnapshot(relPath, false, null)
    }

    fun writeFile(path: String, content: String, stepKey: String? = null, snapshot: Boolean = true): File = lock.write {
        val f = resolve(path)
        if (f.isDirectory) throw IllegalArgumentException("cannot write to directory: $path")
        val r = rel(f)
        if (snapshot) snapshot(r, stepKey)
        f.parentFile?.mkdirs()
        f.writeText(content)
        f
    }

    fun deleteFile(path: String, stepKey: String? = null): Boolean = lock.write {
        val f = resolve(path)
        if (!f.exists()) return@write false
        snapshot(rel(f), stepKey)
        f.delete()
    }

    /** Parse a unified diff into files + hunks. Tolerant of missing timestamps and /dev/null. */
    fun parsePatch(patch: String): List<DiffFile> {
        // The final line terminator belongs to the diff, not to the last hunk's context.
        val lines = patch.replace("\r\n", "\n").removeSuffix("\n").split('\n')
        val files = ArrayList<DiffFile>()
        var i = 0
        var currentPath: String? = null
        var oldPath: String? = null
        var hunks = ArrayList<DiffHunk>()
        var binary = false

        fun flush() {
            val p = currentPath
            if (p != null) { files += DiffFile(p, oldPath, hunks.toList(), binary) }
            currentPath = null; oldPath = null; hunks = ArrayList(); binary = false
        }

        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("--- ")) {
                if (currentPath != null) flush()
                oldPath = cleanPathHeader(line.removePrefix("--- "))
                i++
                if (i >= lines.size || !lines[i].startsWith("+++ ")) return emptyList()
                currentPath = cleanPathHeader(lines[i].removePrefix("+++ ")); i++
                continue
            }
            if (line.startsWith("Binary files ")) { binary = true; i++; continue }
            if (line.startsWith("@@ ")) {
                val m = Regex("""^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@(.*)$""").find(line)
                if (m == null || currentPath == null) return emptyList()
                val oldStart = m.groupValues[1].toIntOrNull() ?: return emptyList()
                val oldLines = m.groupValues[2].ifEmpty { "1" }.toIntOrNull() ?: return emptyList()
                val newStart = m.groupValues[3].toIntOrNull() ?: return emptyList()
                val newLines = m.groupValues[4].ifEmpty { "1" }.toIntOrNull() ?: return emptyList()
                val header = m.groupValues[5].trim()
                val hunkLines = ArrayList<DiffLine>()
                var oldLeft = oldLines
                var newLeft = newLines
                i++
                while (i < lines.size) {
                    val l = lines[i]
                    if (l == "\\ No newline at end of file") {
                        val last = hunkLines.lastOrNull() ?: return emptyList()
                        hunkLines[hunkLines.lastIndex] = last.copy(noNewline = true)
                        i++; continue
                    }
                    // Counts distinguish body text such as "--- ..." from the next file header.
                    if (oldLeft == 0 && newLeft == 0) break
                    val kind = l.firstOrNull() ?: ' ' // git may omit the prefix on blank context lines
                    if (kind !in " +-") return emptyList()
                    if (kind != '+') oldLeft--
                    if (kind != '-') newLeft--
                    if (oldLeft < 0 || newLeft < 0) return emptyList()
                    hunkLines += DiffLine(kind, l.drop(1))
                    i++
                }
                if (oldLeft != 0 || newLeft != 0) return emptyList()
                hunks += DiffHunk(oldStart, oldLines, newStart, newLines, header, hunkLines)
                continue
            }
            if (currentPath != null && line.isNotEmpty() && line.first() in " +-") return emptyList()
            if (line.startsWith("diff --git ") && currentPath != null) flush()
            i++
        }
        flush()
        return files
    }

    private fun cleanPathHeader(raw: String): String {
        val p = raw.trim().substringBefore('\t').trim('"')
        return when {
            p == "/dev/null" -> "/dev/null"
            p.startsWith("a/") || p.startsWith("b/") -> p.substring(2)
            else -> p
        }
    }

    /**
     * Apply a unified diff. All file changes share one stepKey so rollbackStep(stepKey)
     * restores the exact pre-step content. Fails closed: if any file fails, earlier files
     * in the same patch are rolled back automatically.
     */
    fun applyPatch(patch: String, stepKey: String): PatchResult = lock.write {
        val files = parsePatch(patch)
        if (files.isEmpty()) return@write PatchResult(false, emptyList(), 0, listOf("no valid unified diff found"))
        applyFiles(files, stepKey)
    }

    private data class PendingEdit(val before: FileSnapshot, val content: String)

    private fun applyFiles(files: List<DiffFile>, stepKey: String): PatchResult {
        val pending = LinkedHashMap<File, PendingEdit>()
        val written = ArrayList<FileSnapshot>()
        try {
            // Preflight the entire patch. Repeated sections for one path build on its pending edit.
            for (df in files) {
                require(df.path != "/dev/null" && df.path.isNotBlank()) { "invalid target path" }
                require(!df.binary) { "${df.path}: binary patch not supported" }
                require(df.hunks.isNotEmpty()) { "${df.path}: missing diff hunk" }
                val target = resolve(df.path)
                require(!target.isDirectory) { "${df.path}: cannot patch a directory" }
                val prior = pending[target]
                val before = prior?.before ?: capture(rel(target))
                val original = prior?.content ?: before.bytes?.toString(Charsets.UTF_8).orEmpty()
                val updated = requireNotNull(patchedText(original, df.hunks)) { "${df.path}: hunk context mismatch" }
                pending[target] = PendingEdit(before, updated)
            }
            for ((target, edit) in pending) {
                val path = edit.before.relPath
                require(resolve(path) == target) { "$path: target changed" }
                target.parentFile?.mkdirs()
                written += edit.before
                target.writeText(edit.content)
            }
        } catch (e: Exception) {
            for (snap in written.asReversed()) restore(snap)
            return PatchResult(false, emptyList(), 0, listOf(e.message ?: "patch error"))
        }
        for (snap in written) snapshot(snap.relPath, stepKey, snap)
        return PatchResult(true, written.map { it.relPath }, files.sumOf { it.hunks.size }, emptyList())
    }

    private fun contentLines(text: String): List<String> =
        if (text.isEmpty()) emptyList() else text.replace("\r\n", "\n").removeSuffix("\n").split('\n')

    /** Returns new full-file lines or null when a hunk cannot be located. */
    fun applyHunks(original: String, hunks: List<DiffHunk>): List<String>? =
        patchedText(original, hunks)?.let(::contentLines)

    private fun patchedText(original: String, hunks: List<DiffHunk>): String? {
        val src = contentLines(original).toMutableList()
        val separator = if ("\r\n" in original) "\r\n" else "\n"
        var newline = original.endsWith('\n')
        var offset = 0
        for (h in hunks) {
            val oldBlock = h.lines.filter { it.kind != '+' }
            val newBlock = h.lines.filter { it.kind != '-' }
            if (oldBlock.size != h.oldLines || newBlock.size != h.newLines) return null
            val start = (if (h.oldLines == 0) h.oldStart else h.oldStart - 1) + offset
            val idx = if (oldBlock.isEmpty()) {
                if (start !in 0..src.size) return null
                start
            } else {
                val context = oldBlock.map { it.text }
                val at = indexOfBlock(src, context, start)
                if (at >= 0) at else indexOfBlock(src, context, 0)
            }
            if (idx < 0) return null
            val atEnd = idx + oldBlock.size == src.size
            if (oldBlock.lastOrNull()?.noNewline == true && (!atEnd || newline)) return null
            if (newBlock.lastOrNull()?.noNewline == true && !atEnd) return null
            if (atEnd) {
                // A missing final newline is carried by the preceding diff line, not the patch string.
                newline = when (val last = newBlock.lastOrNull()) {
                    null -> idx > 0
                    else -> !last.noNewline && (last.kind == '+' || newline)
                }
            }
            src.subList(idx, idx + oldBlock.size).clear()
            src.addAll(idx, newBlock.map { it.text })
            offset += newBlock.size - oldBlock.size
        }
        return src.joinToString(separator, postfix = if (newline) separator else "")
    }

    private fun indexOfBlock(src: List<String>, block: List<String>, from: Int): Int {
        if (from < 0 || from > src.size - block.size) return -1
        outer@ for (i in from..(src.size - block.size)) {
            for (j in block.indices) if (src[i + j] != block[j]) continue@outer
            return i
        }
        // try one line earlier for fuzzy offsets
        if (from > 0) {
            for (i in (from - 1) downTo maxOf(0, from - 2)) {
                if (i + block.size > src.size) continue
                var ok = true
                for (j in block.indices) if (src[i + j] != block[j]) { ok = false; break }
                if (ok) return i
            }
        }
        return -1
    }

    /** Update one file with full new content derived from a single hunk (called by DiffChunkCard). */
    fun applySingleHunk(filePath: String, hunk: DiffHunk, accept: Boolean, stepKey: String): PatchResult = lock.write {
        val change = if (accept) hunk else hunk.copy(
            oldStart = hunk.newStart, oldLines = hunk.newLines,
            newStart = hunk.oldStart, newLines = hunk.oldLines,
            lines = hunk.lines.map { line ->
                when (line.kind) {
                    '+' -> line.copy(kind = '-')
                    '-' -> line.copy(kind = '+')
                    else -> line
                }
            },
        )
        applyFiles(listOf(DiffFile(filePath, hunks = listOf(change))), stepKey)
    }

    /** Restore every file touched under stepKey (single Step rollback). Returns restored paths. */
    fun rollbackStep(stepKey: String): List<String> = lock.write {
        val map = stepSnapshots.remove(stepKey) ?: return emptyList()
        val restored = ArrayList<String>()
        for ((p, snap) in map) { restore(snap); restored += p }
        restored
    }

    /** Restore every file touched in this session to its first-seen state. */
    fun rollbackToSessionStart(): List<String> = lock.write {
        val restored = ArrayList<String>()
        for ((p, snap) in sessionBaseline) { restore(snap); restored += p }
        sessionBaseline.clear(); stepSnapshots.clear()
        restored
    }

    private fun restore(snap: FileSnapshot) {
        try {
            val f = resolve(snap.relPath)
            if (snap.existed && snap.bytes != null) { f.parentFile?.mkdirs(); f.writeBytes(snap.bytes) }
            else if (f.exists()) f.delete()
        } catch (e: Exception) { /* recorded nowhere: rollback is best-effort per file */ }
    }

    fun snapshotKeys(): List<String> = lock.read { stepSnapshots.keys.toList() }

    fun grep(query: String, path: String = "", glob: String? = null, maxResults: Int = 200): List<GrepMatch> = lock.read {
        val base = resolve(path)
        val regex = runCatching { Regex(query, setOf()) }.getOrElse { Regex(Regex.escape(query)) }
        val regexGlob = glob?.let { globToRegex(it) }
        val out = ArrayList<GrepMatch>()
        val files = if (base.isFile) listOf(base) else workspaceFiles(base)
            .filter { it.length() <= maxFileBytes && !it.name.endsWith(".class") && !it.name.endsWith(".png") && !it.name.endsWith(".jpg") && !it.name.endsWith(".so") }
            .filter { regexGlob == null || regexGlob.matches(rel(it)) }
            .toList()
        for (f in files) {
            val lines = runCatching { f.readLines() }.getOrNull() ?: continue
            for ((idx, line) in lines.withIndex()) {
                if (regex.containsMatchIn(line)) {
                    out += GrepMatch(rel(f), idx + 1, line.take(400))
                    if (out.size >= maxResults) return@read out
                }
            }
        }
        out
    }

    fun glob(pattern: String, maxResults: Int = 500): List<String> = lock.read {
        val regex = globToRegex(pattern)
        workspaceFiles(resolve(""))
            .map { rel(it) }
            .filter { regex.matches(it) }
            .take(maxResults)
            .toList()
    }

    fun fileMap(maxEntries: Int = 200): String = lock.read {
        workspaceFiles(resolve(""))
            .filter { it.length() < 200_000 }
            .map { rel(it) }
            .sorted()
            .take(maxEntries)
            .joinToString("\n")
    }

    private fun globToRegex(glob: String): Regex {
        val sb = StringBuilder("^")
        var i = 0
        while (i < glob.length) {
            val c = glob[i]
            when {
                c == '*' && i + 1 < glob.length && glob[i + 1] == '*' -> { sb.append(".*"); i++ }
                c == '*' -> sb.append("[^/]*")
                c == '?' -> sb.append("[^/]")
                c == '.' || c == '(' || c == ')' || c == '+' || c == '|' || c == '^' || c == '$' || c == '{' || c == '}' || c == '[' || c == ']' || c == '\\' -> sb.append('\\').append(c)
                else -> sb.append(c)
            }
            i++
        }
        sb.append("$")
        return Regex(sb.toString())
    }
}
