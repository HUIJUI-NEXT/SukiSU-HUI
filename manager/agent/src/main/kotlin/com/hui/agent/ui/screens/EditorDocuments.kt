package com.hui.agent.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hui.agent.core.workspace.FileNode
import com.hui.agent.core.workspace.FileService
import com.hui.agent.core.workspace.SandboxViolation
import java.io.File
import java.nio.charset.CharacterCodingException
import java.nio.file.Files

internal const val EDITOR_BYTE_LIMIT = 2 * 1024 * 1024

/** A save is always for these exact bytes, even if the user types again before IO completes. */
internal data class EditorSave(val path: String, val original: String, val text: String)

internal class EditorDocument(val path: String, initial: String) {
    private var saved by mutableStateOf(initial)
    var text by mutableStateOf(initial)
        private set
    var lines by mutableIntStateOf(initial.lineSequence().count())
        private set
    var start by mutableIntStateOf(0)
        private set
    var end by mutableIntStateOf(0)
        private set
    var line by mutableIntStateOf(0)
        private set
    var column by mutableIntStateOf(0)
        private set
    val dirty: Boolean get() = text != saved

    fun edit(value: String, lineCount: Int) {
        text = value
        lines = lineCount
    }

    fun select(left: Int, right: Int, row: Int, col: Int) {
        start = left
        end = right
        line = row
        column = col
    }

    fun snapshot() = EditorSave(path, saved, text)

    fun markSaved(snapshot: EditorSave) {
        require(path == snapshot.path && saved == snapshot.original)
        saved = snapshot.text
    }
}

internal class EditorTabs {
    var documents by mutableStateOf<List<EditorDocument>>(emptyList())
        private set
    var active by mutableStateOf<EditorDocument?>(null)
        private set

    fun select(path: String): Boolean {
        active = documents.firstOrNull { it.path == path } ?: return false
        return true
    }

    fun open(path: String, initial: String) {
        if (select(path)) return
        val document = EditorDocument(path, initial)
        documents = documents + document
        active = document
    }

    fun close(document: EditorDocument) {
        val index = documents.indexOf(document)
        if (index < 0) return
        documents = documents - document
        if (document === active) active = documents.getOrNull(index) ?: documents.lastOrNull()
    }
}

/** Only user-facing workspace entries; never offer internal stores as editable text. */
private fun isEditorPath(path: String): Boolean =
    '\\' !in path && ':' !in path && path.none { it.isISOControl() } &&
        path.split('/').none { it.isBlank() || it == "." || it == ".." ||
            it.equals(".git", true) || it.equals(".hui-agent", true) }

private val newName = Regex("""[\p{L}\p{N}_][\p{L}\p{N}_. -]*\.[a-zA-Z0-9]+""")
private val textExtensions = setOf(
    "txt", "md", "json", "xml", "toml", "yaml", "yml", "csv", "html", "htm", "css", "js", "jsx", "ts", "tsx",
    "py", "java", "kt", "kts", "go", "rs", "c", "cpp", "h", "sh", "sql", "dart", "vue", "properties",
)

internal fun editorFileNameError(name: String): String? = when {
    name.isBlank() -> "请输入文件名"
    name.toByteArray().size > 200 -> "文件名过长"
    !newName.matches(name) || ".." in name -> "请只填文件名，不含路径、连续点或隐藏前缀"
    name.substringAfterLast('.').lowercase() !in textExtensions -> "请选择文本扩展名，如 .txt、.md、.kt 或 .html"
    else -> null
}

internal class EditorFiles(private val service: FileService) {
    fun list(): List<FileNode> = service.listDir("", 4).filter { !it.isDir && isEditorPath(it.path) }

    /** Resolve through FileService/SafetyGuard and also reject aliases into a hidden store. */
    fun resolve(path: String): File {
        if (!isEditorPath(path)) throw SandboxViolation("不可编辑此路径")
        val expected = File(service.resolve(""), path)
        val file = service.resolve(path)
        if (file != expected || Files.isSymbolicLink(expected.toPath())) throw SandboxViolation("不可编辑链接")
        return file
    }

    fun create(name: String) {
        editorFileNameError(name)?.let { throw IllegalArgumentException(it) }
        // FileService.writeFile overwrites existing files. CREATE_NEW reserves just an empty,
        // root-level document in one operation; content saves still use FileService snapshots.
        Files.createFile(resolve(name).toPath())
    }

    fun read(path: String): String {
        val file = resolve(path)
        require(file.isFile) { "文件已移动或不存在" }
        require(file.length() <= EDITOR_BYTE_LIMIT) { "超过 2 MiB，无法安全编辑" }
        // readFile() appends a truncation marker and tolerates invalid UTF-8. Never save that back.
        val bytes = service.readBytes(path)
        require(bytes.size <= EDITOR_BYTE_LIMIT) { "超过 2 MiB，无法安全编辑" }
        require(0.toByte() !in bytes) { "不支持二进制文件" }
        return try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            throw IllegalArgumentException("仅支持 UTF-8 文本文件")
        }
    }

    fun save(snapshot: EditorSave) {
        val encoded = snapshot.text.encodeToByteArray(throwOnInvalidSequence = true)
        require(encoded.size <= EDITOR_BYTE_LIMIT) { "内容超过 2 MiB，请缩减后保存" }
        require(0.toByte() !in encoded) { "内容含有非文本字符" }
        val disk = read(snapshot.path)
        if (disk == snapshot.text) return
        require(disk == snapshot.original) { "文件已在外部修改。请复制草稿后重新打开，未覆盖原文件" }
        service.writeFile(snapshot.path, snapshot.text, "editor_${System.nanoTime()}")
    }
}

/** Literal, non-overlapping matches. Keep only the count and the current range, not one object per hit. */
internal data class EditorHits(val count: Int, val index: Int, val offset: Int)

internal fun editorHits(text: String, term: String, requested: Int): EditorHits {
    if (term.isEmpty()) return EditorHits(0, 0, -1)
    var count = 0
    var offset = text.indexOf(term)
    var selected = -1
    while (offset >= 0) {
        if (count <= requested || requested < 0) selected = offset
        count++
        offset = text.indexOf(term, offset + term.length)
    }
    val index = if (requested < 0) count - 1 else minOf(requested, count - 1)
    return EditorHits(count, index.coerceAtLeast(0), selected)
}

internal data class EditorPreview(val firstLine: Int, val rows: List<Pair<Char, String>>, val truncated: Boolean)

/** Focus the bounded LCS window on the actual edit, not the first 300 lines of the file. */
internal fun editorPreview(old: String, new: String): EditorPreview {
    if (old == new) return EditorPreview(1, emptyList(), false)
    var first = 0
    var line = 1
    var start = 0
    var previous = 0
    var beforePrevious = 0
    while (first < minOf(old.length, new.length) && old[first] == new[first]) {
        if (old[first] == '\n' || old[first] == '\r' && old.getOrNull(first + 1) != '\n') {
            line++
            beforePrevious = previous
            previous = start
            start = first + 1
        }
        first++
    }
    fun window(source: String): List<String> = when {
        source.isEmpty() -> emptyList()
        else -> source.substring(beforePrevious).lineSequence().take(301).toList()
    }
    val left = window(old)
    val right = window(new)
    val a = left.take(300)
    val b = right.take(300)
    val dp = Array(a.size + 1) { IntArray(b.size + 1) }
    for (i in a.indices.reversed()) for (j in b.indices.reversed()) {
        dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
    }
    val out = ArrayList<Pair<Char, String>>()
    var i = 0
    var j = 0
    while (i < a.size || j < b.size) {
        when {
            i == a.size -> out += '+' to b[j++]
            j == b.size -> out += '-' to a[i++]
            a[i] == b[j] -> { out += ' ' to a[i++]; j++ }
            dp[i + 1][j] >= dp[i][j + 1] -> out += '-' to a[i++]
            else -> out += '+' to b[j++]
        }
    }
    val lastChange = out.indexOfLast { it.first != ' ' }
    var truncated = left.size > 300 || right.size > 300 || lastChange >= 400
    // Bound each Text layout too: a minified file may be a single two-megabyte line.
    val rows = if (lastChange < 0) listOf(' ' to "换行符发生变化") else out.take(minOf(lastChange + 3, 400)).map { row ->
        val value = row.second
        if (value.length <= 1024) return@map row
        truncated = true
        val from = if (row.first == ' ') 0 else (first - start - 256).coerceIn(0, value.length - 1024)
        val to = from + 1024
        row.first to buildString {
            if (from > 0) append('…')
            append(value, from, to)
            if (to < value.length) append('…')
        }
    }
    return EditorPreview((line - 2).coerceAtLeast(1), rows, truncated)
}
