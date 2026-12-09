package com.mio.device

import com.tungsten.fclcore.util.versioning.GameVersionNumber
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Version recognition tests only. These do not claim GPU or device launch coverage. */
class VulkanVersionPolicyTest {
    @Test
    fun historicalAndCurrentVersionsRemainOrdered() {
        val versions = listOf("1.0", "1.1", "1.2.5", "1.6.4", "1.7.2", "1.8.9", "1.12.2",
            "1.16.5", "1.17.1", "1.18", "1.20.6", "1.21.11", "26.1", "26.2", "26.3", "26.4")
        versions.forEach { assertTrue("version must be recognized: $it", GameVersionNumber.isKnown(it)) }
        versions.zipWithNext().forEach { (before, after) ->
            assertTrue("$before must precede $after", GameVersionNumber.compare(before, after) < 0)
        }
    }

    @Test
    fun olderVersionsNeverReceiveNativeVulkanOptions() {
        listOf("1.0", "1.2.5", "1.6.4", "1.7.2", "1.12.2", "1.16.5", "1.21.11",
            "26.1", "26.1-snapshot-1", "26.1-pre-1", "26.1-rc-1").forEach {
            assertFalse("no vanilla native Vulkan backend in $it", VulkanCheckManager.hasVulkanBackend(it))
        }
    }

    @Test
    fun legacyOptionsBoundaryUsesTheIntroducingSnapshot() {
        listOf("1.0", "1.6.4", "13w37b").forEach {
            assertFalse("legacy options schema in $it",
                GameVersionNumber.asGameVersion(it).isAtLeast("1.7.2", "13w38a"))
        }
        listOf("13w38a", "1.7.2", "1.8.9", "1.18", "26.4-pre-2").forEach {
            assertTrue("modern FPS/chunk-distance schema in $it",
                GameVersionNumber.asGameVersion(it).isAtLeast("1.7.2", "13w38a"))
        }
    }

    @Test
    fun nativeVersionsIncludeTheirOwnSnapshotsAndPrereleases() {
        listOf("26.2-snapshot-1", "26.2-pre-1", "26.2-rc-1", "26.2", "26.3-snapshot-1",
            "26.3", "26.4-snapshot-1", "26.4-pre-2", "26.4").forEach {
            assertTrue("native backend is recognized in $it", VulkanCheckManager.hasVulkanBackend(it))
        }
    }

    @Test
    fun unrecognizedCustomVersionsNeverInventNativeSupport() {
        listOf(null, "", "my-modpack", "26.4-custom", "latest-release", "not-a-version").forEach {
            assertFalse("unknown version must not invent native Vulkan: $it", VulkanCheckManager.hasVulkanBackend(it))
        }
    }

    @Test
    fun apiAndRequiredFeaturesAreBothNecessary() {
        val extensions = VulkanRequirements.EXTENSIONS.map { it.name }
        val features = VulkanRequirements.FEATURES.associate { it.name to true }
        val capable = VulkanCapabilities(1, 2, 0, extensions, features)
        assertTrue(capable.supportFor("26.2").isSupported)
        assertFalse(capable.copy(apiVersionMinor = 1).supportFor("26.2").isSupported)
        assertFalse(capable.copy(features = features + ("multiDrawIndirect" to false)).supportFor("26.2").isSupported)
        assertFalse(capable.copy(features = features + ("fillModeNonSolid" to false)).supportFor("26.2").isSupported)
        assertTrue(capable.copy(features = features + ("fillModeNonSolid" to false)).supportFor("26.3").isSupported)
    }
}
