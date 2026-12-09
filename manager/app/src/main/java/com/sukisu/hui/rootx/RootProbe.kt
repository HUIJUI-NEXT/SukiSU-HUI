package com.sukisu.hui.rootx

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * How this image can grant root that expires.
 *
 * The tier is decided by the *installed CLI surface + kernel UAPI*, never by the
 * device model. That is why "more supported models" is a client-side problem:
 * every device already running a ksud with `temporary-root` is supported, and
 * every device without it is not — regardless of SoC.
 */
enum class TempRootTier {
    /** `ksud temporary-root` present: encrypted leases, boot-scoped deadline, watcher. */
    NATIVE,

    /** Only App Profile IOCTL present: lease can be written but no kernel sweep. */
    COMPAT_PROFILE,

    /** No expiring grant path; only permanent allow/deny. */
    UNSUPPORTED,
}

/** Ordered acquisition strategies. First applicable wins. */
enum class RootPath {
    /** Root already works; nothing to acquire, only bind the manager appid. */
    ALREADY_ROOTED,

    /** Kernel-side root present but this UID is not granted: ask the su channel. */
    GRANT_SU,

    /** KernelSU ships as a loadable module; `ksud late-load` installs it. */
    INSTALL_LKM,

    /** No kernel root: only an unlocked bootloader with `fastboot boot` can help. */
    FASTBOOT_BOOT,

    /** No path exists on this image. */
    UNAVAILABLE,
}

data class RootProbeReport(
    val model: String,
    val codename: String,
    val soc: String,
    val androidRelease: String,
    val sdk: Int,
    val securityPatch: String,
    val buildType: String,
    val buildTags: String,
    val abi: String,
    val selinux: String,
    val kernelRelease: String,
    val verifiedBoot: String,
    val flashLocked: Boolean,
    val channel: String,
    val ksudVersion: String?,
    val kernelVersionHex: String?,
    val uapiVersion: Int?,
    val runtimeMode: String?,
    val featuresMask: String?,
    val tempRootTier: TempRootTier,
    val leaseDirExists: Boolean,
    val watcherRunning: Boolean,
    val applySupported: Boolean,
    val maxLeaseSeconds: Long,
    val managerBound: Boolean,
) {
    val bootloaderLocked: Boolean get() = flashLocked || verifiedBoot.equals("green", true)

    /** Strategies in the order the wizard should try them. */
    val plan: List<RootPath> = buildList {
        if (channel != "none") {
            add(RootPath.ALREADY_ROOTED)
            // ksud present but no loaded kernel module: late-load is the meaningful step.
            if (channel == "ksu" && runtimeMode.isNullOrBlank()) add(RootPath.INSTALL_LKM)
            add(RootPath.GRANT_SU)
        } else if (!flashLocked) {
            add(RootPath.FASTBOOT_BOOT)
        }
        if (isEmpty()) add(RootPath.UNAVAILABLE)
    }

    /** True when an expiring grant is possible at all. */
    val supportsExpiringGrant: Boolean get() = tempRootTier != TempRootTier.UNSUPPORTED
}

/**
 * Runs the read-only probe. Mutates nothing: no lease writes, no profile writes,
 * no property changes. Safe to call on every app start.
 */
object RootProbe {

    /**
     * The probe script lives in res/raw so it stays a plain shell file: written as a Kotlin
     * literal it would need every `$` escaped as `${'$'}`, which is how the first version of
     * this file failed to compile (`const val` with interpolation is not a constant).
     */
    private fun script(): String = com.sukisu.hui.ksuApp.resources
        .openRawResource(com.sukisu.hui.R.raw.hui_root_probe)
        .bufferedReader()
        .use { it.readText() }

    suspend fun run(): RootProbeReport = withContext(Dispatchers.IO) {
        val result = com.topjohnwu.superuser.Shell.cmd(script()).exec()
        val map = result.out
            .mapNotNull { line ->
                val i = line.indexOf('=')
                if (i <= 0) null else line.substring(0, i) to line.substring(i + 1).trim()
            }
            .toMap()

        fun str(key: String) = map[key]?.takeIf { it.isNotBlank() && it != "null" }
        fun int(key: String) = str(key)?.toIntOrNull()

        val channel = str("channel") ?: "none"
        val hasNative = str("tr") == "1"
        val hasApply = str("trapply") == "1"
        val uapi = int("uapi")

        val tier = when {
            channel != "ksu" -> TempRootTier.UNSUPPORTED
            hasNative && hasApply -> TempRootTier.NATIVE
            uapi != null && uapi >= 4 -> TempRootTier.COMPAT_PROFILE
            else -> TempRootTier.UNSUPPORTED
        }

        RootProbeReport(
            model = str("model") ?: "unknown",
            codename = str("codename") ?: "unknown",
            soc = str("soc") ?: "unknown",
            androidRelease = str("android") ?: "unknown",
            sdk = int("sdk") ?: 0,
            securityPatch = str("patch") ?: "unknown",
            buildType = str("build_type") ?: "unknown",
            buildTags = str("tags") ?: "unknown",
            abi = str("abi") ?: "unknown",
            selinux = str("selinux") ?: "unknown",
            kernelRelease = str("kernel") ?: "unknown",
            verifiedBoot = str("vb") ?: "unknown",
            flashLocked = str("flash_locked") == "1",
            channel = channel,
            ksudVersion = str("ksud"),
            kernelVersionHex = str("kver"),
            uapiVersion = uapi,
            runtimeMode = str("mode"),
            featuresMask = str("feat"),
            tempRootTier = tier,
            leaseDirExists = str("leasedir") == "1",
            watcherRunning = str("watcher") == "1",
            applySupported = hasApply,
            maxLeaseSeconds = 604_800L,
            managerBound = !str("manager").isNullOrBlank(),
        )
    }

    /** Root available in the current process right now. */
    suspend fun hasRootNow(): Boolean = withContext(Dispatchers.IO) {
        com.topjohnwu.superuser.Shell.cmd("id -u").exec().let { it.isSuccess && it.out.any { l -> l.trim() == "0" } }
    }
}
