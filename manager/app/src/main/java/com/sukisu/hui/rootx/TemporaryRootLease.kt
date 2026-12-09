package com.sukisu.hui.rootx

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Client for KernelSU's expiring-root leases.
 *
 * Semantics recovered from `userspace/ksud/src/temporary_root.rs` (ksud 4.3.0-r2):
 *
 *  - `set <UID> <KEY> <MANAGER> <SECONDS>` rejects `uid < 2000`, `uid == manager`
 *    and `seconds > 604800`. It then forks and `setresuid(manager, 0, 0)` before
 *    touching the App Profile IOCTL, so the kernel sees the *manager* as caller.
 *  - `KEY` must equal the app_profile's `key` field (the package identity the
 *    kernel stored), otherwise `profile identity changed`.
 *  - Deadlines are `CLOCK_BOOTTIME + seconds` paired with `/proc/sys/kernel/random/boot_id`,
 *    so a lease never survives a reboot even if the file does.
 *  - Enforcement is `temporary-root watch`: a 1 Hz sweep that flips `allow_su=false`
 *    on expiry. It is userspace-only, therefore best-effort by construction.
 *
 * Consequence for "supported models": there is no per-SoC gate. Any image running a
 * ksud that carries this subcommand supports it; nothing else does.
 */
object TemporaryRootLease {

    enum class State { PERMANENT, TIMED, BOOT, UNKNOWN }

    const val MAX_SECONDS = 604_800L
    private const val KSUD = "/data/adb/ksu/bin/ksud"

    /** Lease status as reported by the daemon, not as cached locally. */
    suspend fun status(uid: Int): State = withContext(Dispatchers.IO) {
        val r = com.topjohnwu.superuser.Shell.cmd("$KSUD temporary-root status $uid").exec()
        if (!r.isSuccess) return@withContext State.UNKNOWN
        when (r.out.lastOrNull()?.trim()) {
            "permanent" -> State.PERMANENT
            "timed" -> State.TIMED
            "boot" -> State.BOOT
            else -> State.UNKNOWN
        }
    }

    sealed interface Outcome {
        data object Ok : Outcome
        data class Rejected(val reason: String) : Outcome
        data class Unsupported(val tier: TempRootTier) : Outcome
    }

    /**
     * Grant an expiring lease. [seconds] = 0 means "until reboot" (the daemon maps
     * that to a null deadline), anything in 1..604800 is a wall-clock lease.
     */
    suspend fun grant(
        uid: Int,
        key: String,
        managerUid: Int,
        seconds: Long,
        tier: TempRootTier,
    ): Outcome = withContext(Dispatchers.IO) {
        val local = validate(uid, managerUid, seconds)
        if (local != null) return@withContext Outcome.Rejected(local)
        if (tier == TempRootTier.UNSUPPORTED) return@withContext Outcome.Unsupported(tier)

        val r = com.topjohnwu.superuser.Shell.cmd(
            "$KSUD temporary-root set $uid ${q(key)} $managerUid $seconds",
        ).exec()

        if (r.isSuccess) Outcome.Ok
        else Outcome.Rejected(r.err.firstOrNull()?.takeIf { it.isNotBlank() } ?: "set failed")
    }

    suspend fun revoke(uid: Int): Outcome = withContext(Dispatchers.IO) {
        val r = com.topjohnwu.superuser.Shell.cmd("$KSUD temporary-root clear $uid").exec()
        if (r.isSuccess) Outcome.Ok
        else Outcome.Rejected(r.err.firstOrNull()?.takeIf { it.isNotBlank() } ?: "clear failed")
    }

    /** Client-side mirror of the daemon's guard, so the UI never issues a doomed call. */
    fun validate(uid: Int, managerUid: Int, seconds: Long): String? = when {
        uid < 2000 -> "uid $uid is below 2000; system uids do not accept leases"
        uid == managerUid -> "the manager cannot lease to itself"
        seconds > MAX_SECONDS -> "ceiling is ${MAX_SECONDS / 86_400} days"
        seconds < 0 -> "negative duration"
        else -> null
    }

    private fun q(v: String) = "'" + v.replace("'", "'\\''") + "'"
}
