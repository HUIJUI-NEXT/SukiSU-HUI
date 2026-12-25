package com.hui.agent.core.memory

import kotlinx.serialization.json.*
import java.io.File
import java.util.UUID

/**
 * 本地 Hindsight 记忆库（默认引擎，纯 Kotlin，无 Android 依赖）。
 *
 * 存储：<dir>/bank-<bankId>.jsonl，一行一条 MemoryItem（append-only 风格，重写时 tmp+rename）。
 * 能力：retain（含 contentHash 去重）/ recall（BM25 + 时间衰减）/ reflect（离线抽取式）/
 *      stats / delete / purge。时间由 clock 注入，测试可复现。
 */
class LocalMemoryEngine(
    private val dir: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxItemsPerBank: Int = 5_000,
    private val maxContentChars: Int = 2_000,
    private val scorer: MemoryScorer = MemoryScorer(),
) {
    private val lock = Any()
    private val cache = HashMap<String, MutableList<MemoryItem>>()
    private val cacheStamp = HashMap<String, Long>()

    private fun safeBank(bankId: String): String =
        bankId.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "-").ifBlank { "default" }.take(64)

    private fun bankFile(bankId: String): File = File(dir, "bank-${safeBank(bankId)}.jsonl")

    fun banks(): List<String> = synchronized(lock) {
        dir.listFiles()?.filter { it.isFile && it.name.startsWith("bank-") && it.name.endsWith(".jsonl") }
            ?.map { it.name.removePrefix("bank-").removeSuffix(".jsonl") }?.sorted() ?: emptyList()
    }

    fun items(bankId: String): List<MemoryItem> = synchronized(lock) { load(bankId).toList() }

    fun retain(bankId: String, items: List<RetainItem>): RetainResult = synchronized(lock) {
        val list = load(bankId)
        var accepted = 0
        var deduped = 0
        val ids = ArrayList<String>()
        for (raw in items) {
            val content = raw.content.trim().take(maxContentChars)
            if (content.isEmpty()) continue
            val hash = MemoryTokenizer.sha256Short(content)
            val existing = list.firstOrNull { it.contentHash == hash }
            if (existing != null) {
                deduped++
                ids += existing.id
                val idx = list.indexOf(existing)
                list[idx] = existing.copy(
                    importance = maxOf(existing.importance, raw.importance),
                    tags = (existing.tags + raw.tags).distinct().take(24),
                    lastAccessMs = clock(),
                )
                continue
            }
            val now = clock()
            val item = MemoryItem(
                id = "m_" + UUID.randomUUID().toString().take(8),
                bankId = safeBank(bankId),
                type = raw.type,
                content = content,
                context = raw.context.take(500),
                documentId = raw.documentId,
                tags = raw.tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(24),
                timestampMs = raw.timestampMs ?: now,
                occurredStartMs = raw.timestampMs,
                importance = raw.importance.coerceIn(1, 5),
                contentHash = hash,
            )
            list += item
            ids += item.id
            accepted++
        }
        if (list.size > maxItemsPerBank) {
            val sorted = list.sortedByDescending { it.timestampMs }
            val keep = sorted.take(maxItemsPerBank).toMutableList()
            list.clear(); list.addAll(keep)
        }
        if (accepted > 0 || deduped > 0) persist(bankId, list)
        RetainResult(accepted, deduped, ids)
    }

    fun recall(q: RecallQuery): List<RecallHit> = synchronized(lock) {
        val all = load(q.bankId).filter { q.types.isEmpty() || it.type in q.types }
        val hits = scorer.score(q.query, all, clock()).filter { it.score >= q.minScore }
        val limited = hits.take(q.topK.coerceIn(1, 50))
        val packed = ArrayList<RecallHit>()
        var used = 0
        for (h in limited) {
            val est = h.item.content.length / 2 + 24
            if (packed.isNotEmpty() && used + est > q.maxTokens) break
            packed += h
            used += est
        }
        packed
    }

    fun reflect(bankId: String, query: String, topK: Int = 8): ReflectResult = synchronized(lock) {
        val hits = recall(RecallQuery(query = query, bankId = bankId, topK = topK))
        if (hits.isEmpty()) return ReflectResult("（Hindsight 记忆库中没有与「$query」相关的记忆）", emptyList(), emptyList())
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val sb = StringBuilder("Hindsight 记忆 · 离线抽取式回顾（未经模型归纳）\n")
        for ((i, h) in hits.withIndex()) {
            sb.append("${i + 1}. [${h.item.type.wire()}] ${fmt.format(java.util.Date(h.item.timestampMs))} · ")
                .append(h.item.content.replace('\n', ' ').take(300)).append('\n')
        }
        ReflectResult(sb.toString().trim(), hits.map { it.item.id }, hits)
    }

    fun stats(bankId: String): MemoryStats = synchronized(lock) {
        val list = load(bankId)
        MemoryStats(
            bankId = safeBank(bankId),
            items = list.size,
            bytes = bankFile(bankId).let { if (it.isFile) it.length() else 0L },
            byType = list.groupingBy { it.type }.eachCount(),
            lastAt = list.maxOfOrNull { it.timestampMs },
        )
    }

    fun delete(bankId: String, ids: Collection<String>): Int = synchronized(lock) {
        val list = load(bankId)
        val before = list.size
        list.removeAll { it.id in ids }
        val removed = before - list.size
        if (removed > 0) persist(bankId, list)
        removed
    }

    fun purgeBank(bankId: String): Boolean = synchronized(lock) {
        cache.remove(safeBank(bankId))
        cacheStamp.remove(safeBank(bankId))
        val f = bankFile(bankId)
        if (f.exists()) f.delete() else true
    }

    // ---- 持久化 ------------------------------------------------------------------------

    private fun load(bankId: String): MutableList<MemoryItem> {
        val key = safeBank(bankId)
        val f = bankFile(bankId)
        val stamp = if (f.isFile) f.lastModified() else 0L
        cache[key]?.let { if (cacheStamp[key] == stamp) return it }
        val list = ArrayList<MemoryItem>()
        if (f.isFile) {
            runCatching {
                f.forEachLine { line ->
                    if (line.isNotBlank()) parseItem(line)?.let { list += it }
                }
            }
        }
        cache[key] = list
        cacheStamp[key] = stamp
        return list
    }

    private fun persist(bankId: String, list: List<MemoryItem>) {
        runCatching {
            dir.mkdirs()
            val f = bankFile(bankId)
            val tmp = File(dir, f.name + ".tmp")
            tmp.writeText(list.joinToString("\n") { itemJson(it).toString() } + if (list.isNotEmpty()) "\n" else "")
            if (!tmp.renameTo(f)) {
                if (f.exists()) f.delete()
                tmp.renameTo(f)
            }
            cacheStamp[safeBank(bankId)] = f.lastModified()
        }
    }

    private fun itemJson(i: MemoryItem): JsonObject = buildJsonObject {
        put("id", i.id); put("bankId", i.bankId); put("type", i.type.wire()); put("content", i.content)
        put("context", i.context); put("documentId", i.documentId); put("tags", i.tags.joinToString("\u0001"))
        put("timestampMs", i.timestampMs); put("occurredStartMs", i.occurredStartMs); put("lastAccessMs", i.lastAccessMs)
        put("accessCount", i.accessCount); put("importance", i.importance); put("contentHash", i.contentHash)
    }

    private fun parseItem(line: String): MemoryItem? = runCatching {
        val o = Json.parseToJsonElement(line).jsonObject
        MemoryItem(
            id = o.str("id") ?: return null,
            bankId = o.str("bankId") ?: "default",
            type = MemoryType.parse(o.str("type")),
            content = o.str("content") ?: return null,
            context = o.str("context") ?: "",
            documentId = o.str("documentId"),
            tags = (o.str("tags") ?: "").split('\u0001').filter { it.isNotBlank() },
            timestampMs = o.long("timestampMs") ?: 0L,
            occurredStartMs = o.long("occurredStartMs"),
            lastAccessMs = o.long("lastAccessMs"),
            accessCount = o.long("accessCount")?.toInt() ?: 0,
            importance = o.long("importance")?.toInt() ?: 3,
            contentHash = o.str("contentHash") ?: "",
        )
    }.getOrNull()

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.long(k: String): Long? = (this[k] as? JsonPrimitive)?.longOrNull
}
