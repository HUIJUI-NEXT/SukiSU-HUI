package com.hui.agent.core.media

import com.hui.agent.core.audit.AuditSink
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File

/** M4 · 单价表：按 providerId → MediaKind → 单价（分）。可被 media-prices.json 覆盖。 */
data class MediaPriceEntry(val providerId: String, val kind: MediaKind, val pricePerUnitCents: Long)

class MediaPriceTable(private val overrides: Map<String, Map<MediaKind, Long>> = emptyMap()) {

    fun priceFor(providerId: String, kind: MediaKind, fallbackPerUnit: Long): Long =
        overrides[providerId]?.get(kind) ?: fallbackPerUnit

    fun entries(providers: List<MediaProvider>): List<MediaPriceEntry> = providers.flatMap { p ->
        val caps = p.capabilities()
        caps.kinds.map { k -> MediaPriceEntry(p.id, k, priceFor(p.id, k, caps.pricePerUnitCents)) }
    }

    fun overrideMap(): Map<String, Map<MediaKind, Long>> = overrides

    companion object {
        val DEFAULT_PRICES: Map<String, Map<MediaKind, Long>> = mapOf(
            "openai-images" to mapOf(MediaKind.IMAGE to 4L, MediaKind.IMAGE_EDIT to 6L, MediaKind.UPSCALE to 4L),
            "stability" to mapOf(MediaKind.IMAGE to 3L, MediaKind.IMAGE_EDIT to 3L, MediaKind.UPSCALE to 2L, MediaKind.VIDEO to 10L, MediaKind.IMAGE_TO_VIDEO to 10L),
            "comfyui" to mapOf(MediaKind.IMAGE to 0L, MediaKind.IMAGE_EDIT to 0L, MediaKind.UPSCALE to 0L, MediaKind.VIDEO to 0L, MediaKind.IMAGE_TO_VIDEO to 0L),
            "runninghub" to mapOf(MediaKind.IMAGE to 1L, MediaKind.IMAGE_EDIT to 1L, MediaKind.UPSCALE to 1L, MediaKind.VIDEO to 3L, MediaKind.IMAGE_TO_VIDEO to 3L),
            "runway" to mapOf(MediaKind.VIDEO to 10L, MediaKind.IMAGE_TO_VIDEO to 10L),
            "local-diffusers" to mapOf(MediaKind.IMAGE to 0L, MediaKind.IMAGE_EDIT to 0L, MediaKind.UPSCALE to 0L),
        )

        fun default(): MediaPriceTable = MediaPriceTable(DEFAULT_PRICES)

        /** 读取 `media-prices.json`：{"openai-images": {"IMAGE": 5}, ...}；文件缺失/损坏 → 回退默认表。 */
        fun load(file: File): MediaPriceTable {
            if (!file.isFile) return default()
            return runCatching {
                val root = Json.parseToJsonElement(file.readText()).jsonObject
                val map = HashMap<String, Map<MediaKind, Long>>()
                for ((providerId, v) in root) {
                    val obj = v as? JsonObject ?: continue
                    val perKind = HashMap<MediaKind, Long>()
                    for ((k, price) in obj) {
                        val kind = MediaKind.values().firstOrNull { it.name.equals(k, true) } ?: continue
                        val cents = (price as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: continue
                        perKind[kind] = cents
                    }
                    if (perKind.isNotEmpty()) map[providerId] = perKind
                }
                MediaPriceTable(if (map.isEmpty()) DEFAULT_PRICES else map)
            }.getOrDefault(default())
        }

        /** 写出一份可编辑的默认价格表（用户改完重启生效）。 */
        fun writeDefault(file: File) {
            file.parentFile?.mkdirs()
            val root = buildJsonObject {
                for ((pid, kinds) in DEFAULT_PRICES) put(pid, buildJsonObject { for ((k, v) in kinds) put(k.name, v) })
            }
            file.writeText(root.toString())
        }
    }
}

/** M4 · 媒体预算上限（扩展 ToolBudget 的概念，不改 ToolBudget 公开 API）。 */
data class MediaBudgetLimits(
    val maxMediaGenerations: Int = 50,
    val maxMediaSpendCents: Long = 2_000L,
    /** 单次预估 ≥ 该值，或累计花费越过该软阈值 → 需要确认；0 表示任何花费都要确认 */
    val confirmAboveCents: Long = 50L,
)

data class MediaEstimate(
    val providerId: String,
    val kind: MediaKind,
    val units: Int,
    val unit: String,
    val unitPriceCents: Long,
    val costCents: Long,
    val note: String = "",
) {
    fun money(): String = String.format(java.util.Locale.US, "$%.2f", costCents / 100.0)
}

enum class MediaBudgetVerdict { ALLOW, CONFIRM, DENY }

data class MediaBudgetCheck(val verdict: MediaBudgetVerdict, val reason: String = "")

data class MediaBudgetSnapshot(
    val generations: Int = 0,
    val spendCents: Long = 0L,
    val limits: MediaBudgetLimits = MediaBudgetLimits(),
) {
    val remainingCents: Long get() = if (limits.maxMediaSpendCents in 1 until Long.MAX_VALUE) (limits.maxMediaSpendCents - spendCents).coerceAtLeast(0) else Long.MAX_VALUE
    val remainingGenerations: Int get() = if (limits.maxMediaGenerations in 1 until Int.MAX_VALUE) (limits.maxMediaGenerations - generations).coerceAtLeast(0) else Int.MAX_VALUE
    val spendRatio: Float get() = if (limits.maxMediaSpendCents in 1 until Long.MAX_VALUE) (spendCents.toFloat() / limits.maxMediaSpendCents).coerceIn(0f, 1f) else 0f
    fun money(): String = String.format(java.util.Locale.US, "$%.2f", spendCents / 100.0)
}

/**
 * M4 · 媒体预算：估算 → 校验（ALLOW/CONFIRM/DENY）→ 记录花费。
 *  - 超硬上限（maxMediaGenerations / maxMediaSpendCents）→ DENY，调用方必须以 OUT_OF_BUDGET_MEDIA 拒绝
 *  - 单次预估 >= confirmAboveCents，或累计花费从 ≤ 阈值越过 confirmAboveCents → CONFIRM
 */
class MediaBudget(
    val limits: MediaBudgetLimits = MediaBudgetLimits(),
    private val prices: MediaPriceTable = MediaPriceTable.default(),
    private val audit: AuditSink? = null,
) {
    private val lock = Any()
    private var generations: Int = 0
    private var spendCents: Long = 0L

    fun estimate(providerId: String, kind: MediaKind, caps: MediaCapabilities, units: Int): MediaEstimate {
        val unitPrice = prices.priceFor(providerId, kind, caps.pricePerUnitCents)
        val unit = caps.unit.ifBlank { if (kind == MediaKind.VIDEO || kind == MediaKind.IMAGE_TO_VIDEO) "second" else "image" }
        val count = units.coerceAtLeast(1)
        val cost = when (unit) {
            "second" -> unitPrice * count
            "job" -> unitPrice
            else -> unitPrice * count
        }
        return MediaEstimate(providerId, kind, count, unit, unitPrice, cost, note = "${count}×${unitPrice}c/${unit}")
    }

    fun check(est: MediaEstimate): MediaBudgetCheck = synchronized(lock) {
        val denyGen = limits.maxMediaGenerations in 1 until Int.MAX_VALUE && generations + 1 > limits.maxMediaGenerations
        val denySpend = limits.maxMediaSpendCents in 1 until Long.MAX_VALUE && spendCents + est.costCents > limits.maxMediaSpendCents
        val soft = limits.confirmAboveCents
        when {
            denyGen -> MediaBudgetCheck(MediaBudgetVerdict.DENY, "OUT_OF_BUDGET_MEDIA: 生成次数 ${generations + 1} 超过上限 ${limits.maxMediaGenerations}")
            denySpend -> MediaBudgetCheck(MediaBudgetVerdict.DENY, "OUT_OF_BUDGET_MEDIA: 累计花费 ${spendCents}+${est.costCents}c 超过硬上限 ${limits.maxMediaSpendCents}c")
            // 免费任务仍受生成次数硬上限约束，但不触发基于花费的逐次确认。
            est.costCents == 0L -> MediaBudgetCheck(MediaBudgetVerdict.ALLOW)
            soft <= 0L -> MediaBudgetCheck(MediaBudgetVerdict.CONFIRM, "已设置逐次确认（confirmAboveCents=$soft），本次预估 ${est.costCents}c")
            est.costCents >= soft -> MediaBudgetCheck(MediaBudgetVerdict.CONFIRM, "单次预估 ${est.costCents}c ≥ 确认阈值 ${soft}c")
            spendCents <= soft && spendCents + est.costCents > soft -> MediaBudgetCheck(MediaBudgetVerdict.CONFIRM, "累计花费将越过软阈值 ${soft}c（${spendCents}+${est.costCents}c）")
            else -> MediaBudgetCheck(MediaBudgetVerdict.ALLOW, "")
        }
    }

    fun recordGenerationStart(job: MediaJob) = synchronized(lock) {
        generations++
        audit?.audit("MediaBudget", mapOf("phase" to "reserve", "jobId" to job.id, "provider" to job.providerId, "kind" to job.kind.name,
            "estimateCents" to job.estimatedCostCents, "generations" to generations, "spendCents" to spendCents,
            "limitGenerations" to limits.maxMediaGenerations, "limitCents" to limits.maxMediaSpendCents))
    }

    /** 任务完成/失败后记录实际花费（失败任务不扣费：actualCostCents=0）。 */
    fun recordMediaSpend(job: MediaJob) = synchronized(lock) {
        spendCents += job.actualCostCents.coerceAtLeast(0)
        audit?.audit("MediaBudget", mapOf("phase" to "spend", "jobId" to job.id, "provider" to job.providerId, "kind" to job.kind.name,
            "actualCents" to job.actualCostCents, "spendCents" to spendCents, "generations" to generations,
            "limitGenerations" to limits.maxMediaGenerations, "limitCents" to limits.maxMediaSpendCents))
    }

    fun snapshot(): MediaBudgetSnapshot = synchronized(lock) { MediaBudgetSnapshot(generations, spendCents, limits) }

    fun reset() = synchronized(lock) { generations = 0; spendCents = 0L }
}
