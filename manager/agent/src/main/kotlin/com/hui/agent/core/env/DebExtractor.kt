package com.hui.agent.core.env

import org.tukaani.xz.XZInputStream
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import java.util.zip.GZIPInputStream

/**
 * EnvForge · 纯 Kotlin 的 .deb（ar 归档 + data.tar.xz/.gz + tar）解包器。
 * 只提取 `prefix/`（例如 data/data/com.termux/files/usr/）下的条目到 destDir，保持可执行位与符号链接。
 * 归档名按 POSIX 路径解析；检查输出路径及两类链接，禁止通过已存在的符号链接写文件。
 */
object DebExtractor {

    data class Result(val extracted: List<String>, val skipped: Int, val rejected: Int = 0, val error: String? = null) {
        val ok: Boolean get() = error == null
    }

    private class ArEntry(val name: String, val data: ByteArray)

    fun extract(debFile: File, prefix: String, destDir: File): Result {
        return try {
            val entries = readAr(debFile.readBytes())
            val data = entries.firstOrNull { it.name.startsWith("data.tar") }
                ?: return Result(emptyList(), 0, error = "deb 缺少 data.tar 成员（${debFile.name}）")
            val raw: InputStream = when {
                data.name.endsWith(".xz") -> XZInputStream(ByteArrayInputStream(data.data))
                data.name.endsWith(".gz") -> GZIPInputStream(ByteArrayInputStream(data.data))
                data.name.endsWith(".tar") -> ByteArrayInputStream(data.data)
                else -> return Result(emptyList(), 0, error = "不支持的 data.tar 压缩格式：${data.name}")
            }
            raw.use { extractTar(it, prefix.trim('/') + "/", destDir) }
        } catch (e: Exception) {
            Result(emptyList(), 0, error = "deb 解包失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    // ---- ar -------------------------------------------------------------------------------

    private fun readAr(bytes: ByteArray): List<ArEntry> {
        if (bytes.size < 8) throw IllegalArgumentException("不是 ar 归档")
        val magic = String(bytes, 0, 8, Charsets.US_ASCII)
        if (magic != "!<arch>\n") throw IllegalArgumentException("不是 ar 归档（magic 不匹配）")
        val out = ArrayList<ArEntry>()
        var off = 8
        while (off + 60 <= bytes.size) {
            val name = String(bytes, off, 16, Charsets.US_ASCII).trim().trimEnd('/')
            val sizeStr = String(bytes, off + 48, 10, Charsets.US_ASCII).trim()
            val size = sizeStr.toIntOrNull() ?: break
            val dataStart = off + 60
            if (dataStart + size > bytes.size) break
            out += ArEntry(name.ifEmpty { "?" }, bytes.copyOfRange(dataStart, dataStart + size))
            off = dataStart + size + (size and 1)
        }
        return out
    }

    // ---- tar ------------------------------------------------------------------------------

    /** 不让宿主把归档名中的反斜线、盘符或 NTFS 流解释为不同的路径。 */
    private fun isRelativeName(name: String): Boolean = name.isNotEmpty() && !name.startsWith('/') &&
        '\\' !in name && ':' !in name && '\u0000' !in name

    /** 路径必须严格位于 root 内，已有的父目录也不能是链接（包括悬空链接）。 */
    private fun safePath(root: Path, rel: String): Path? {
        if (!isRelativeName(rel) || rel.split('/').any { it == ".." }) return null
        val target = root.resolve(rel).normalize()
        if (target == root || !target.startsWith(root)) return null
        var parent = target.parent
        while (parent != root) {
            if (Files.isSymbolicLink(parent) || (Files.exists(parent) && !parent.toRealPath().startsWith(root))) return null
            parent = parent.parent
        }
        return target
    }

    /** 符号链接相对于链接自身，硬链接相对于包内根目录。不得跨出解包范围。 */
    private fun safeSymlink(root: Path, target: Path, link: String): Boolean {
        if (!isRelativeName(link)) return false
        val path = target.parent.resolve(link).normalize()
        if (!path.startsWith(root) || path == root || path == target) return false
        // 只允许纯前导 ../，防止先经过链接目录再用 .. 改变解析结果。
        if (link.split('/').dropWhile { it == ".." || it == "." }.contains("..")) return false
        val checked = safePath(root, root.relativize(path).toFile().invariantSeparatorsPath) ?: return false
        return !Files.isSymbolicLink(checked)
    }

    private fun extractTar(input: InputStream, prefix: String, destDir: File): Result {
        require(!Files.isSymbolicLink(destDir.toPath())) { "解包目录不能是符号链接" }
        Files.createDirectories(destDir.toPath())
        val root = destDir.toPath().toRealPath()
        val extracted = ArrayList<String>()
        val regularFiles = HashSet<Path>()
        var skipped = 0
        var rejected = 0
        var nextLongName: String? = null
        var paxPath: String? = null
        var paxLink: String? = null
        val hdr = ByteArray(512)

        while (true) {
            if (!readFully(input, hdr, 512)) break
            if (hdr.all { it == 0.toByte() }) break // 归档结束块
            val rawName = cstr(hdr, 0, 100)
            val mode = cstr(hdr, 100, 8).trim().toIntOrNull(8) ?: 0
            val size = cstr(hdr, 124, 12).trim().toIntOrNull(8) ?: 0
            val type = hdr[156].toInt().toChar()
            val linkName = cstr(hdr, 157, 100)
            val ustarPrefix = cstr(hdr, 345, 155)

            val dataSize = size.coerceAtLeast(0)
            val padded = ((dataSize + 511) / 512) * 512

            when (type) {
                'L' -> { // GNU long name
                    val data = readData(input, dataSize, padded)
                    nextLongName = String(data, Charsets.UTF_8).trimEnd('\u0000')
                    continue
                }
                'K' -> { // GNU long link
                    paxLink = String(readData(input, dataSize, padded), Charsets.UTF_8).trimEnd('\u0000')
                    continue
                }
                'x' -> { // pax extended header
                    val data = String(readData(input, dataSize, padded), Charsets.UTF_8)
                    for (line in data.split('\n')) {
                        val sp = line.indexOf(' ')
                        if (sp < 0) continue
                        val kv = line.substring(sp + 1)
                        when {
                            kv.startsWith("path=") -> paxPath = kv.removePrefix("path=")
                            kv.startsWith("linkpath=") -> paxLink = kv.removePrefix("linkpath=")
                        }
                    }
                    continue
                }
                'g' -> { readData(input, dataSize, padded); continue } // pax global header
                else -> Unit
            }

            var name = nextLongName ?: paxPath ?: if (ustarPrefix.isNotEmpty()) "$ustarPrefix/$rawName" else rawName
            val link = paxLink ?: linkName
            nextLongName = null; paxPath = null; paxLink = null
            name = name.removePrefix("./")
            if (name == "." || name.isEmpty()) { skipData(input, dataSize, padded); continue }

            if (!isRelativeName(name) || name.split('/').contains("..")) {
                skipData(input, dataSize, padded); rejected++; continue
            }
            if (!name.startsWith(prefix)) { skipData(input, dataSize, padded); skipped++; continue }
            val rel = name.removePrefix(prefix).trimEnd('/')
            if (rel.isEmpty()) { skipData(input, dataSize, padded); skipped++; continue }

            val path = safePath(root, rel)
            if (path == null || (type != '2' && Files.isSymbolicLink(path)) ||
                (type != '5' && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))) {
                skipData(input, dataSize, padded); rejected++; continue
            }
            val target = path.toFile()

            when (type) {
                '5' -> { Files.createDirectories(path); skipData(input, dataSize, padded); extracted += rel }
                '0', '\u0000' -> {
                    Files.createDirectories(path.parent)
                    // 替换目录项而非截断已有 inode，禁止跟随链接或递归删除目录。
                    Files.deleteIfExists(path)
                    Files.newOutputStream(path, StandardOpenOption.CREATE_NEW).use { out ->
                        var remaining = dataSize
                        val buf = ByteArray(64 * 1024)
                        while (remaining > 0) {
                            val n = input.read(buf, 0, minOf(buf.size, remaining))
                            if (n < 0) throw EOFException("tar 文件数据不完整：$rel")
                            out.write(buf, 0, n); remaining -= n
                        }
                    }
                    skipBytes(input, padded - dataSize)
                    if (mode and 0b001_001_001 != 0) target.setExecutable(true, false) else target.setExecutable(false, false)
                    regularFiles.add(path)
                    extracted += rel
                }
                '2' -> { // symlink
                    skipData(input, dataSize, padded)
                    if (!safeSymlink(root, path, link)) { rejected++; continue }
                    Files.createDirectories(path.parent)
                    runCatching {
                        Files.deleteIfExists(path)
                        Files.createSymbolicLink(path, Paths.get(link))
                        regularFiles.remove(path)
                        extracted += rel
                    }.onFailure { skipped++ }
                }
                '1' -> { // hard link: 复制目标文件内容（同包内）
                    skipData(input, dataSize, padded)
                    val src = safePath(root, link.removePrefix("./").removePrefix(prefix))
                    if (src == null || src == path || Files.isSymbolicLink(src)) { rejected++; continue }
                    if (src in regularFiles && Files.isRegularFile(src, LinkOption.NOFOLLOW_LINKS)) {
                        Files.createDirectories(path.parent)
                        Files.deleteIfExists(path)
                        Files.copy(src, path)
                        regularFiles.add(path)
                        extracted += rel
                    } else skipped++
                }
                else -> { skipData(input, dataSize, padded); skipped++ }
            }
        }
        return Result(extracted, skipped, rejected, null)
    }

    private fun cstr(b: ByteArray, off: Int, len: Int): String {
        var end = off
        val max = minOf(off + len, b.size)
        while (end < max && b[end] != 0.toByte()) end++
        return String(b, off, end - off, Charsets.UTF_8)
    }

    private fun readFully(input: InputStream, buf: ByteArray, len: Int): Boolean {
        var off = 0
        while (off < len) {
            val n = input.read(buf, off, len - off)
            if (n < 0) return off > 0 && false // 不足一个 header → 结束
            off += n
        }
        return true
    }

    private fun readData(input: InputStream, size: Int, padded: Int): ByteArray {
        val data = ByteArray(size)
        var off = 0
        while (off < size) {
            val n = input.read(data, off, size - off)
            if (n < 0) break
            off += n
        }
        skipBytes(input, padded - size)
        return if (off == size) data else data.copyOf(off)
    }

    private fun skipData(input: InputStream, size: Int, padded: Int) {
        skipBytes(input, padded)
    }

    private fun skipBytes(input: InputStream, n: Int) {
        var left = n
        val junk = ByteArray(8 * 1024)
        while (left > 0) {
            val k = input.read(junk, 0, minOf(junk.size, left))
            if (k < 0) break
            left -= k
        }
    }
}
