package com.sukisu.hui.ui.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HuiImageInstallerTest {
    @Test
    fun requiresPositiveUnlockEvidenceWithoutConflicts() {
        assertTrue(isHuiBootloaderConfirmedUnlocked("0", "unlocked"))
        assertTrue(isHuiBootloaderConfirmedUnlocked("", "unlocked"))
        assertTrue(isHuiBootloaderConfirmedUnlocked("0", ""))
        assertFalse(isHuiBootloaderConfirmedUnlocked("0", "locked"))
        assertFalse(isHuiBootloaderConfirmedUnlocked("1", "unlocked"))
        assertFalse(isHuiBootloaderConfirmedUnlocked("1", "locked"))
        assertFalse(isHuiBootloaderConfirmedUnlocked("", ""))
        assertFalse(isHuiBootloaderConfirmedUnlocked("unknown", "unlocked"))
    }

    @Test
    fun allowsOnlyExplicitActiveSlotsOrNonAbDevices() {
        assertTrue(isHuiActiveSlotConfirmed("_a", "a", "true"))
        assertTrue(isHuiActiveSlotConfirmed("_b", "", "true"))
        assertTrue(isHuiActiveSlotConfirmed("", "", "false"))
        assertFalse(isHuiActiveSlotConfirmed("_b", "a", "true"))
        assertFalse(isHuiActiveSlotConfirmed("_c", "c", "true"))
        assertFalse(isHuiActiveSlotConfirmed("", "a", "true"))
        assertFalse(isHuiActiveSlotConfirmed("", "", "true"))
    }
}
