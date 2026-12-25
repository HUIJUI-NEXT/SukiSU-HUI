package com.hui.agent.core.media

import kotlinx.serialization.json.*
import java.io.File

/** M4 · 自定义风格预设（prompt 模板 + 负向 + 参数），可导入导出 JSON。 */
data class StylePreset(
    val id: String,
    val name: String,
    val template: String,
    val negativePrompt: String = "",
    val params: Map<String, String> = emptyMap(),
    val builtIn: Boolean = false,
)

object MediaPresets {
    fun builtIns(): List<StylePreset> = listOf(
        StylePreset("builtin-realistic", "写实", "{prompt}, photorealistic, 35mm photo, natural light, sharp focus, high detail",
            "cartoon, illustration, painting, lowres, blurry"),
        StylePreset("builtin-anime", "动漫", "{prompt}, anime style, cel shading, vibrant colors, dynamic pose, clean lineart",
            "photorealistic, 3d render, blurry, extra fingers"),
        StylePreset("builtin-watercolor", "水彩", "{prompt}, watercolor painting, soft washes, paper texture, delicate edges",
            "photo, 3d render, harsh edges, noise"),
        StylePreset("builtin-cyberpunk", "赛博", "{prompt}, cyberpunk, neon lights, rain-soaked street, holographic signage, cinematic",
            "daylight, pastel, minimal"),
        StylePreset("builtin-film", "胶片", "{prompt}, analog film photo, kodak portra 400, grain, warm tones, shallow depth of field",
            "digital art, oversharpened"),
        StylePreset("builtin-guofeng", "国风", "{prompt}, chinese ink painting, gongbi style, rice paper, muted palette, poetic composition",
            "neon, cyberpunk, western cartoon"),
    )

    fun apply(preset: StylePreset, prompt: String): String =
        preset.template.replace("{prompt}", prompt.trim()).trim().ifEmpty { prompt.trim() }

    fun find(idOrName: String, presets: List<StylePreset>): StylePreset? =
        presets.firstOrNull { it.id == idOrName } ?: presets.firstOrNull { it.name == idOrName }
}

/**
 * M4 · 媒体存储：JSONL 资产/任务索引 + JSON 预设/引用；与 SessionStore 同风格（append-only + 内存索引）。
 * 文件布局：<dir>/assets.jsonl、<dir>/jobs.jsonl、<dir>/presets.json、<dir>/refs.json
 */
class MediaStore(private val dir: File, val quotaBytes: Long = 1L * 1024 * 1024 * 1024) {

    private val lock = Any()
    private val assets = LinkedHashMap<String, MediaAsset>()
    private val jobs = LinkedHashMap<String, MediaJob>()
    private val userPresets = LinkedHashMap<String, StylePreset>()
    private val refs = LinkedHashMap<String, MutableSet<String>>()

    init {
        dir.mkdirs()
        load()
    }

    private fun assetsFile() = File(dir, "assets.jsonl")
    private fun jobsFile() = File(dir, "jobs.jsonl")
    private fun presetsFile() = File(dir, "presets.json")
    private fun refsFile() = File(dir, "refs.json")

    private fun load() {
        runCatching {
            if (assetsFile().isFile) assetsFile().forEachLine { line ->
                if (line.isNotBlank()) assetFromJson(Json.parseToJsonElement(line).jsonObject)?.let { assets[it.id] = it }
            }
        }
        runCatching {
            if (jobsFile().isFile) jobsFile().forEachLine { line ->
                if (line.isNotBlank()) jobFromJson(Json.parseToJsonElement(line).jsonObject)?.let { jobs[it.id] = it }
            }
        }
        runCatching {
            if (presetsFile().isFile) {
                Json.parseToJsonElement(presetsFile().readText()).jsonArray.forEach { el ->
                    presetFromJson(el.jsonObject)?.let { userPresets[it.id] = it }
                }
            }
        }
        runCatching {
            if (refsFile().isFile) {
                val o = Json.parseToJsonElement(refsFile().readText()).jsonObject
                for ((aid, arr) in o) refs[aid] = (arr as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toMutableSet() ?: linkedSetOf()
            }
        }
    }

    // ---- assets -----------------------------------------------------------------------------

    fun upsertAsset(a: MediaAsset): MediaAsset {
        synchronized(lock) {
            assets[a.id] = a
            assetsFile().appendText(assetToJson(a).toString() + "\n")
        }
        return a
    }

    fun assets(): List<MediaAsset> = synchronized(lock) { assets.values.sortedByDescending { it.createdAt } }

    fun asset(id: String): MediaAsset? = synchronized(lock) { assets[id] }

    fun query(kind: MediaAssetKind? = null, providerId: String? = null, sinceMs: Long? = null): List<MediaAsset> =
        assets().filter { a ->
            (kind == null || a.kind == kind) && (providerId == null || a.providerId == providerId) && (sinceMs == null || a.createdAt >= sinceMs)
        }

    fun removeAsset(id: String, deleteFile: Boolean = false): Boolean {
        val a: MediaAsset?
        synchronized(lock) {
            a = assets.remove(id) ?: return false
            refs.remove(id)
            rewriteAssets()
            writeRefs()
        }
        if (deleteFile) {
            a?.localPath?.let { runCatching { File(it).delete() } }
            a?.thumbnailPath?.let { runCatching { File(it).delete() } }
        }
        return true
    }

    private fun rewriteAssets() {
        val sb = StringBuilder()
        for (a in assets.values) sb.append(assetToJson(a)).append('\n')
        assetsFile().writeText(sb.toString())
    }

    // ---- jobs -------------------------------------------------------------------------------

    fun upsertJob(job: MediaJob) {
        synchronized(lock) {
            jobs[job.id] = job
            jobsFile().appendText(jobToJson(job).toString() + "\n")
        }
    }

    fun jobs(): List<MediaJob> = synchronized(lock) { jobs.values.sortedByDescending { it.createdAt } }

    fun job(id: String): MediaJob? = synchronized(lock) { jobs[id] }

    // ---- references（工作区引用；DiffReview 的“保留/丢弃”只改引用，不删原文件） ----------------

    fun addReference(assetId: String, ref: String) {
        synchronized(lock) { refs.getOrPut(assetId) { linkedSetOf() }.add(ref); writeRefs() }
    }

    fun removeReference(assetId: String, ref: String) {
        synchronized(lock) { refs[assetId]?.remove(ref); writeRefs() }
    }

    fun references(assetId: String): Set<String> = synchronized(lock) { refs[assetId]?.toSet() ?: emptySet() }

    private fun writeRefs() {
        val root = buildJsonObject { for ((aid, set) in refs) put(aid, buildJsonArray { for (r in set) add(JsonPrimitive(r)) }) }
        refsFile().writeText(root.toString())
    }

    // ---- presets ----------------------------------------------------------------------------

    fun savePreset(p: StylePreset) {
        synchronized(lock) { userPresets[p.id] = p.copy(builtIn = false); writePresets() }
    }

    fun presets(): List<StylePreset> = synchronized(lock) { userPresets.values.sortedBy { it.name } }

    fun allPresets(): List<StylePreset> = MediaPresets.builtIns() + presets()

    fun deletePreset(id: String): Boolean {
        synchronized(lock) { val ok = userPresets.remove(id) != null; if (ok) writePresets(); return ok }
    }

    private fun writePresets() {
        presetsFile().writeText(JsonArray(userPresets.values.map { presetToJson(it) }).toString())
    }

    fun exportPresets(): String = JsonArray(presets().map { presetToJson(it) }).toString()

    /** 导入用户预设 JSON 数组；返回导入条数（builtin 前缀 id 会被跳过）。 */
    fun importPresets(jsonText: String): Int {
        var n = 0
        runCatching {
            val arr = Json.parseToJsonElement(jsonText).jsonArray
            synchronized(lock) {
                for (el in arr) {
                    val p = presetFromJson(el.jsonObject) ?: continue
                    if (p.builtIn || p.id.startsWith("builtin-")) continue
                    userPresets[p.id] = p.copy(builtIn = false); n++
                }
                if (n > 0) writePresets()
            }
        }
        return n
    }

    // ---- quota / cleanup --------------------------------------------------------------------

    fun totalBytes(): Long = synchronized(lock) { assets.values.sumOf { it.bytes } }

    fun overQuota(): Boolean = totalBytes() > quotaBytes

    /** 删除“没有任何引用”的资产索引（可选同时删文件）。返回被移除的 assetId。 */
    fun cleanupUnreferenced(deleteFiles: Boolean = false): List<String> {
        val removed = ArrayList<String>()
        synchronized(lock) {
            val ids = assets.values.filter { (refs[it.id]?.isEmpty() ?: true) }.map { it.id }
            for (id in ids) {
                val a = assets.remove(id) ?: continue
                refs.remove(id)
                removed += id
                if (deleteFiles) {
                    a.localPath?.let { runCatching { File(it).delete() } }
                    a.thumbnailPath?.let { runCatching { File(it).delete() } }
                }
            }
            if (removed.isNotEmpty()) { rewriteAssets(); writeRefs() }
        }
        return removed
    }

    /** 清理工作区 media/ 下未被索引引用的孤儿文件（不含 .tmp 子目录）。返回删除数量。 */
    fun cleanupOrphans(workspaceRoot: File): Int {
        val mediaDir = File(workspaceRoot, "media")
        if (!mediaDir.isDirectory) return 0
        val indexed = synchronized(lock) { assets.values.mapNotNull { it.localPath?.let { p -> File(p).absolutePath } }.toSet() }
        var n = 0
        mediaDir.walkTopDown().onEnter { it.name != ".tmp" }.filter { it.isFile }.forEach { f ->
            if (f.absolutePath !in indexed && !f.name.endsWith(".json")) {
                if (runCatching { f.delete() }.getOrDefault(false)) n++
            }
        }
        return n
    }

    fun dir(): File = dir

    companion object {
        fun assetToJson(a: MediaAsset): JsonObject = buildJsonObject {
            put("id", a.id); put("kind", a.kind.name); put("mime", a.mime)
            put("width", a.width); put("height", a.height); a.durationMs?.let { put("durationMs", it) }
            put("bytes", a.bytes); put("sha256", a.sha256)
            a.localPath?.let { put("localPath", it) }; a.remoteUrl?.let { put("remoteUrl", it) }
            a.thumbnailPath?.let { put("thumbnailPath", it) }
            put("providerId", a.providerId); put("model", a.model); put("promptHash", a.promptHash)
            put("createdAt", a.createdAt)
            put("meta", buildJsonObject { for ((k, v) in a.meta) put(k, v) })
        }

        fun assetFromJson(o: JsonObject): MediaAsset? = runCatching {
            val metaObj = o["meta"] as? JsonObject
            val meta = LinkedHashMap<String, String>()
            if (metaObj != null) for ((k, v) in metaObj) meta[k] = (v as? JsonPrimitive)?.contentOrNull ?: ""
            MediaAsset(
                id = o["id"]?.jsonPrimitive?.contentOrNull ?: error("asset missing id"),
                kind = MediaAssetKind.valueOf(o["kind"]?.jsonPrimitive?.contentOrNull ?: "IMAGE"),
                mime = o["mime"]?.jsonPrimitive?.contentOrNull ?: "image/png",
                width = o["width"]?.jsonPrimitive?.intOrNull ?: 0,
                height = o["height"]?.jsonPrimitive?.intOrNull ?: 0,
                durationMs = o["durationMs"]?.jsonPrimitive?.contentOrNull?.toLongOrNull(),
                bytes = o["bytes"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
                sha256 = o["sha256"]?.jsonPrimitive?.contentOrNull ?: "",
                localPath = o["localPath"]?.jsonPrimitive?.contentOrNull,
                remoteUrl = o["remoteUrl"]?.jsonPrimitive?.contentOrNull,
                thumbnailPath = o["thumbnailPath"]?.jsonPrimitive?.contentOrNull,
                providerId = o["providerId"]?.jsonPrimitive?.contentOrNull ?: "",
                model = o["model"]?.jsonPrimitive?.contentOrNull ?: "",
                promptHash = o["promptHash"]?.jsonPrimitive?.contentOrNull ?: "",
                createdAt = o["createdAt"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
                meta = meta,
            )
        }.getOrNull()

        fun jobToJson(j: MediaJob): JsonObject = buildJsonObject {
            put("id", j.id); put("providerId", j.providerId); put("model", j.model); put("kind", j.kind.name); put("status", j.status.name)
            put("progress", j.progress); put("error", j.error)
            put("estimatedCostCents", j.estimatedCostCents); put("actualCostCents", j.actualCostCents)
            put("createdAt", j.createdAt); j.startedAt?.let { put("startedAt", it) }; j.completedAt?.let { put("completedAt", it) }
            j.pollUrl?.let { put("pollUrl", it) }; j.cancelHandle?.let { put("cancelHandle", it) }
            j.workspace?.let { put("workspace", it) }; j.requestKind?.let { put("requestKind", it) }; j.promptHash?.let { put("promptHash", it) }
            put("outputs", JsonArray(j.outputs.map { assetToJson(it) }))
        }

        fun jobFromJson(o: JsonObject): MediaJob? = runCatching {
            val outs = (o["outputs"] as? JsonArray)?.mapNotNull { el -> (el as? JsonObject)?.let { assetFromJson(it) } } ?: emptyList()
            MediaJob(
                id = o["id"]?.jsonPrimitive?.contentOrNull ?: error("job missing id"),
                providerId = o["providerId"]?.jsonPrimitive?.contentOrNull ?: "",
                model = o["model"]?.jsonPrimitive?.contentOrNull ?: "",
                kind = MediaKind.valueOf(o["kind"]?.jsonPrimitive?.contentOrNull ?: "IMAGE"),
                status = MediaJobStatus.valueOf(o["status"]?.jsonPrimitive?.contentOrNull ?: "QUEUED"),
                progress = o["progress"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull() ?: 0f,
                outputs = outs,
                error = o["error"]?.jsonPrimitive?.contentOrNull,
                estimatedCostCents = o["estimatedCostCents"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
                actualCostCents = o["actualCostCents"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
                createdAt = o["createdAt"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
                startedAt = o["startedAt"]?.jsonPrimitive?.contentOrNull?.toLongOrNull(),
                completedAt = o["completedAt"]?.jsonPrimitive?.contentOrNull?.toLongOrNull(),
                pollUrl = o["pollUrl"]?.jsonPrimitive?.contentOrNull,
                cancelHandle = o["cancelHandle"]?.jsonPrimitive?.contentOrNull,
                workspace = o["workspace"]?.jsonPrimitive?.contentOrNull,
                requestKind = o["requestKind"]?.jsonPrimitive?.contentOrNull,
                promptHash = o["promptHash"]?.jsonPrimitive?.contentOrNull,
            )
        }.getOrNull()

        fun presetToJson(p: StylePreset): JsonObject = buildJsonObject {
            put("id", p.id); put("name", p.name); put("template", p.template); put("negativePrompt", p.negativePrompt)
            put("builtIn", p.builtIn)
            put("params", buildJsonObject { for ((k, v) in p.params) put(k, v) })
        }

        fun presetFromJson(o: JsonObject): StylePreset? = runCatching {
            val paramsObj = o["params"] as? JsonObject
            val params = LinkedHashMap<String, String>()
            if (paramsObj != null) for ((k, v) in paramsObj) params[k] = (v as? JsonPrimitive)?.contentOrNull ?: ""
            StylePreset(
                id = o["id"]?.jsonPrimitive?.contentOrNull ?: return null,
                name = o["name"]?.jsonPrimitive?.contentOrNull ?: "preset",
                template = o["template"]?.jsonPrimitive?.contentOrNull ?: "{prompt}",
                negativePrompt = o["negativePrompt"]?.jsonPrimitive?.contentOrNull ?: "",
                params = params,
                builtIn = o["builtIn"]?.jsonPrimitive?.booleanOrNull ?: false,
            )
        }.getOrNull()
    }
}
