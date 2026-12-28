package com.sukisu.hui.data.kernel

import org.junit.Assert.assertEquals
import org.junit.Test

class BundledKernelsTest {
    @Test
    fun usesGkiBranchFromKernelInsteadOfAndroidSdk() {
        assertEquals(
            "android16-6.12",
            BundledKernels.kmiFromRelease("6.12.69-android16-6-g123456-4k"),
        )
        assertEquals("android14-6.1", BundledKernels.kmiFromRelease("6.1.99-android14-11"))
    }

    @Test
    fun unknownGkiBranchDoesNotSelectAModule() {
        assertEquals("", BundledKernels.kmiFromRelease("6.12.69-vendor-4k"))
        assertEquals("", BundledKernels.kmiFromRelease(""))
    }
}
