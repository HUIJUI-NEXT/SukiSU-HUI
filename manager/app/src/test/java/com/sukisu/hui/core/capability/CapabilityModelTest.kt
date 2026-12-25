package com.sukisu.hui.core.capability

import org.junit.Assert.assertEquals
import org.junit.Test

class CapabilityModelTest {
    @Test
    fun healthScoreWeightsStatesWithoutPenalizingUnknown() {
        val items = listOf(
            CapabilityItem("a", "A", CapabilityState.AVAILABLE, "ok"),
            CapabilityItem("b", "B", CapabilityState.DEGRADED, "warn"),
            CapabilityItem("c", "C", CapabilityState.UNKNOWN, "unknown"),
            CapabilityItem("d", "D", CapabilityState.UNAVAILABLE, "off"),
        )

        assertEquals(53, DeviceCapabilitySnapshot.healthScore(items))
        assertEquals(
            DeviceCapabilitySnapshot.healthScore(items.filter { it.state != CapabilityState.UNKNOWN }),
            DeviceCapabilitySnapshot.healthScore(items),
        )
    }

    @Test
    fun itemLookupReturnsStableCapabilityById() {
        val snapshot = DeviceCapabilitySnapshot(
            capturedAt = 1L,
            items = listOf(CapabilityItem("root", "Root", CapabilityState.AVAILABLE, "ksu")),
        )

        assertEquals("ksu", snapshot.item("root")?.value)
        assertEquals(null, snapshot.item("missing"))
    }
}
