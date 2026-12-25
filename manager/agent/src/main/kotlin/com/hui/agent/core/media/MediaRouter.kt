package com.hui.agent.core.media

/** 媒体路由策略（与 ModelRouter 的四策略同名不同层：这里匹配的是 MediaKind 能力）。 */
enum class MediaRoutingStrategy { QUALITY_FIRST, COST_FIRST, FASTEST_FIRST, OFFLINE_FIRST }

data class MediaRouterConfig(
    val strategy: MediaRoutingStrategy = MediaRoutingStrategy.COST_FIRST,
    val offlineOnly: Boolean = false,
    /** 质量优先时的偏好顺序（未列出的 provider 排在最后） */
    val qualityOrder: List<String> = listOf("stability", "openai-images", "runninghub", "comfyui", "local-diffusers", "runway"),
    /** 各 provider 的粗略延迟提示（秒），只用于 FASTEST_FIRST 排序 */
    val latencyHintSeconds: Map<String, Int> = mapOf(
        "local-diffusers" to 20, "openai-images" to 15, "stability" to 25, "comfyui" to 30, "runninghub" to 60, "runway" to 120,
    ),
    val offlineProviders: Set<String> = setOf("local-diffusers", "comfyui"),
)

/**
 * MediaRouter：按 MediaKind 能力过滤 + 策略排序，选择一个 MediaProvider。
 * 用户可显式指定 providerId（等价于锁定）：指定后不回落、不静默切换；若该 provider 不支持该 kind → 抛 MediaException。
 */
class MediaRouter(
    private val registry: MediaProviderRegistry,
    @Volatile private var config: MediaRouterConfig = MediaRouterConfig(),
    private val priceOf: (String, MediaKind) -> Long = { id, kind ->
        registry.get(id)?.capabilities()?.pricePerUnitCents ?: 0L
    },
) {
    fun updateConfig(c: MediaRouterConfig) { config = c }
    fun config(): MediaRouterConfig = config

    fun candidates(kind: MediaKind, offlineOnly: Boolean = config.offlineOnly): List<MediaProvider> {
        val pool = registry.all().filter { it.capabilities().supports(kind) }
        val filtered = if (offlineOnly) pool.filter { it.id in config.offlineProviders } else pool
        if (filtered.isEmpty()) return emptyList()
        return when (config.strategy) {
            MediaRoutingStrategy.COST_FIRST -> filtered.sortedBy { priceOf(it.id, kind) }
            MediaRoutingStrategy.FASTEST_FIRST -> filtered.sortedBy { config.latencyHintSeconds[it.id] ?: 999 }
            MediaRoutingStrategy.OFFLINE_FIRST -> filtered.sortedBy { if (it.id in config.offlineProviders) 0 else 1 }
            MediaRoutingStrategy.QUALITY_FIRST -> filtered.sortedBy { p ->
                config.qualityOrder.indexOf(p.id).let { if (it < 0) 999 else it }
            }
        }
    }

    /** 选择 provider；providerId 非空表示用户显式指定（锁定，不回落）。失败抛 MediaException（带可读原因）。 */
    fun pick(kind: MediaKind, providerId: String? = null): MediaProvider {
        if (providerId != null && providerId.isNotBlank()) {
            val p = registry.get(providerId) ?: throw MediaException("未找到媒体后端：$providerId（可用：${registry.ids().joinToString(", ")}）", "provider_not_found")
            if (!p.capabilities().supports(kind)) {
                throw MediaException("媒体后端 $providerId 不支持 ${kind.name}（支持：${p.capabilities().kinds.joinToString(", ") { it.name }}）", "kind_not_supported")
            }
            if (config.offlineOnly && providerId !in config.offlineProviders) {
                throw MediaException("离线模式已开启：$providerId 是云端后端（离线可用：${config.offlineProviders.joinToString(", ")}）", "offline_only")
            }
            return p
        }
        val list = candidates(kind)
        if (list.isEmpty()) {
            val providers = registry.all()
            if (providers.isEmpty()) throw MediaException("没有可用的媒体后端（未注册，所需能力：${kind.name}）", "no_provider")
            if (config.offlineOnly && providers.any { it.capabilities().supports(kind) }) {
                throw MediaException("离线模式已开启，没有可用的离线媒体后端支持 ${kind.name}", "offline_only")
            }
            throw MediaException("已注册的媒体后端均不支持 ${kind.name}（${registry.ids().joinToString(", ")}）", "kind_not_supported")
        }
        return list.first()
    }
}
