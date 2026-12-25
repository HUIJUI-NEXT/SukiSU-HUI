package com.sukisu.hui.core.capability

/** A normalized state shared by the manager, diagnostics and the embedded agent. */
enum class CapabilityState {
    AVAILABLE,
    DEGRADED,
    UNAVAILABLE,
    UNKNOWN,
}

data class CapabilityEvidence(
    val source: String,
    val value: String,
    val detail: String? = null,
)

data class CapabilityItem(
    val id: String,
    val title: String,
    val state: CapabilityState,
    val value: String,
    val evidence: List<CapabilityEvidence> = emptyList(),
    val remediation: String? = null,
)

data class DeviceCapabilitySnapshot(
    val capturedAt: Long,
    val items: List<CapabilityItem>,
) {
    val availableCount: Int
        get() = items.count { it.state == CapabilityState.AVAILABLE }

    val degradedCount: Int
        get() = items.count { it.state == CapabilityState.DEGRADED }

    val unavailableCount: Int
        get() = items.count { it.state == CapabilityState.UNAVAILABLE }

    val unknownCount: Int
        get() = items.count { it.state == CapabilityState.UNKNOWN }

    /** A compact health score for dashboards; unknown capabilities do not penalize a device. */
    val healthScore: Int
        get() = healthScore(items)

    fun item(id: String): CapabilityItem? = items.firstOrNull { it.id == id }

    companion object {
        fun healthScore(items: List<CapabilityItem>): Int {
            val observed = items.filter { it.state != CapabilityState.UNKNOWN }
            if (observed.isEmpty()) return 0
            val points = observed.sumOf {
                when (it.state) {
                    CapabilityState.AVAILABLE -> 100
                    CapabilityState.DEGRADED -> 60
                    CapabilityState.UNKNOWN -> 0
                    CapabilityState.UNAVAILABLE -> 0
                }
            }
            return (points / observed.size).coerceIn(0, 100)
        }
    }
}
