package com.mio

import com.tungsten.fclcore.game.JavaVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class JavaRuntimeSelectionTest {
    private val bundled = listOf(
        JavaVersion.JAVA_AUTO,
        JavaVersion(false, "25.0.1", "jre25"),
        JavaVersion(false, "1.8.0_462", "jre8"),
        JavaVersion(false, "11.0.23", "jre11"),
        JavaVersion(false, "21.0.9+10", "jre21"),
        JavaVersion(false, "17.0.17", "jre17")
    )

    @Test
    fun officialMinimumVersionsSelectTheSmallestSufficientBundledRuntime() {
        // The 1.17 requirement is Java 16; the bundled fallback is Java 17.
        mapOf(6 to "jre8", 8 to "jre8", 11 to "jre11", 16 to "jre17", 17 to "jre17",
            21 to "jre21", 25 to "jre25").forEach { (required, expected) ->
            assertEquals(expected, JavaManager.selectJavaVersion(required, bundled).name)
        }
        assertSame(JavaManager.NO_JAVA_FOUND, JavaManager.selectJavaVersion(26, bundled))
    }

    @Test
    fun missingOrUnspecifiedLegacyMetadataNeverSelectsAutoAsAnInstalledRuntime() {
        listOf(null, 0, -1).forEach { required ->
            assertEquals("jre8", JavaManager.selectJavaVersion(required, bundled).name)
            assertEquals("jre11", JavaManager.selectJavaVersion(required,
                bundled.filterNot { it.name == "jre8" }).name)
            assertSame(JavaManager.NO_JAVA_FOUND,
                JavaManager.selectJavaVersion(required, listOf(JavaVersion.JAVA_AUTO)))
        }
    }

    @Test
    fun importedExactRuntimeTakesPrecedenceOverTheHigherBundledRuntime() {
        val imported = JavaVersion(false, "16.0.2+7", "custom16")
        assertSame(imported, JavaManager.selectJavaVersion(16, bundled + imported))
        val java11 = bundled.single { it.name == "jre11" }
        assertSame(java11, JavaManager.selectJavaVersion(11, bundled))
    }

    @Test
    fun earlyAccessAndLegacyVersionStringsRemainUsable() {
        mapOf("1.8.0_462-b08" to 8, "11.0.29+7" to 11, "17" to 17,
            "25-ea" to 25, "26-internal" to 26, "26+1" to 26).forEach { (text, expected) ->
            assertEquals(text, expected, JavaVersion(false, text, "imported").getVersion())
        }
        assertEquals("early-access", JavaManager.selectJavaVersion(26,
            bundled + JavaVersion(false, "26-ea", "early-access")).name)
    }

    @Test
    fun malformedImportedVersionsCannotCrashOrWinAutomaticSelection() {
        val malformed = listOf("", "broken", "17broken", "0", "1.0", "-1",
            "999999999999999999999999999999")
            .map { JavaVersion(false, it, "invalid-$it") }
        malformed.forEach { assertEquals(it.versionName, -1, it.getVersion()) }
        assertEquals("jre21", JavaManager.selectJavaVersion(21, malformed + bundled).name)
    }
}
