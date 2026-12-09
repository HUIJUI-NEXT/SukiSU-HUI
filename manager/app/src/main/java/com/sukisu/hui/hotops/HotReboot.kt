package com.sukisu.hui.hotops

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * How much of the system has to restart for a change to take effect.
 *
 * The ordering is meaningful: [rank] is used for "minimal sufficient level" maths, and the UI
 * must never offer a weaker level than the change actually needs.
 */
enum class RebootLevel(
    val rank: Int,
    val cliFlag: String,
) {
    /** One app process: `am force-stop`. 1–3 s. */
    App(1, "1"),

    /** SystemUI only: status bar, notification shade, launcher chrome. 2–5 s. */
    SystemUi(2, "2"),

    /** Framework: zygote restart, every app process is replaced. 12–25 s. */
    Framework(3, "3"),

    /** Kernel: full `reboot`, init re-runs post-fs-data. 30–60 s. */
    Full(4, "4"),
    ;

    companion object {
        fun of(rank: Int): RebootLevel = entries.firstOrNull { it.rank == rank } ?: Full
    }
}

/** What kind of change was made; drives the recommendation. */
enum class ChangeKind {
    /** Only WebUI assets, action.sh or bundled binaries changed. */
    UserspaceOnly,

    /** Files under the module's system/ tree were replaced. */
    SystemFiles,

    /** `resetprop` style property writes. */
    Properties,

    /** SELinux policy additions. */
    Sepolicy,

    /** insmod / KPM load. */
    KernelModule,

    /** Anything that must run before zygote: init.rc, post-fs-data hooks. */
    InitStage,

    /** framework.jar, system_server, Zygisk-class injection. */
    FrameworkClass,
}

/**
 * The capability matrix, in code so the UI cannot drift from it.
 *
 * This is the only place that decides which level a change needs. Every screen asks here.
 */
object RebootPolicy {

    fun minimalLevel(kind: ChangeKind): RebootLevel = when (kind) {
        ChangeKind.UserspaceOnly -> RebootLevel.App
        ChangeKind.SystemFiles -> RebootLevel.App
        ChangeKind.Properties -> RebootLevel.App
        ChangeKind.Sepolicy -> RebootLevel.App
        ChangeKind.KernelModule -> RebootLevel.App
        ChangeKind.InitStage -> RebootLevel.Full
        ChangeKind.FrameworkClass -> RebootLevel.Framework
    }

    /**
     * True when [level] is strictly stronger than needed. The UI greys these out and labels
     * them "beyond what is required" instead of hiding them — users still need an escape hatch.
     */
    fun isBeyond(level: RebootLevel, kind: ChangeKind): Boolean =
        level.rank > minimalLevel(kind).rank

    /** Levels that will actually apply [kind]. */
    fun sufficient(kind: ChangeKind): List<RebootLevel> {
        val min = minimalLevel(kind).rank
        return RebootLevel.entries.filter { it.rank >= min }
    }
}

/**
 * Restart orchestration with a watchdog.
 *
 * Every call writes a pending marker before touching the system, so a boot that never completes
 * can be attributed and the next launch can offer a rollback instead of a guessing game.
 */
class HotReboot(
    private val rootDir: String = "/data/adb/hui",
) {

    sealed interface Outcome {
        data object Ok : Outcome
        data class Rejected(val reason: String) : Outcome
        data class Failed(val code: Int, val message: String) : Outcome
    }

    private fun sh(command: String): Triple<Int, String, String> {
        val result = com.topjohnwu.superuser.Shell.cmd(command).exec()
        return Triple(
            result.code,
            result.out.joinToString("\n"),
            result.err.joinToString("\n"),
        )
    }

    /**
     * Execute a restart at [level]. [target] is only used by [RebootLevel.App].
     */
    suspend fun restart(level: RebootLevel, target: String? = null, reason: String = ""): Outcome =
        withContext(Dispatchers.IO) {
            val guard = guard(level)
            if (guard != null) return@withContext Outcome.Rejected(guard)

            writePending(level, reason)

            val (code, out, err) = when (level) {
                RebootLevel.App -> {
                    val pkg = target
                    if (pkg.isNullOrBlank()) {
                        return@withContext Outcome.Rejected("no package given")
                    }
                    sh("am force-stop $pkg")
                }

                RebootLevel.SystemUi -> sh("pkill -f com.android.systemui")

                RebootLevel.Framework -> {
                    // ksud soft-reboot is the supported path; setprop is the fallback that
                    // exists on every GKI image even when ksud is absent.
                    val ksud = "/data/adb/ksu/bin/ksud"
                    val hasKsud = sh("[ -x $ksud ] && echo yes").second.trim() == "yes"
                    if (hasKsud) sh("$ksud soft-reboot") else sh("setprop ctl.restart zygote")
                }

                RebootLevel.Full -> sh("svc power reboot || reboot")
            }

            if (code == 0) {
                Outcome.Ok
            } else {
                clearPending()
                Outcome.Failed(code, err.ifBlank { out }.trim().ifBlank { "exit $code" })
            }
        }

    /** Read back whether the last restart completed, by comparing boot identity. */
    suspend fun lastRestartSucceeded(): Boolean = withContext(Dispatchers.IO) {
        val pending = readPending() ?: return@withContext true
        val nowBoot = sh("cat /proc/sys/kernel/random/boot_id").second.trim()
        val nowUptime = sh("cat /proc/uptime").second.trim().substringBefore(' ').toFloatOrNull() ?: 0f

        val restarted = pending.bootId != nowBoot || nowUptime < pending.maxUptime + 5f
        if (restarted) clearPending()
        restarted
    }

    /**
     * Level-specific preconditions, checked before anything is written.
     * Returns a human reason when the level cannot be used on this image.
     */
    private fun guard(level: RebootLevel): String? {
        if (level.rank < RebootLevel.Full.rank) {
            val sdk = Build.VERSION.SDK_INT
            if (sdk < 26) return "Android ${Build.VERSION.RELEASE} is below the supported floor"
        }
        return when (level) {
            RebootLevel.Framework -> {
                val init = sh("getprop init.svc.zygote").second.trim()
                if (init.isEmpty()) "init is not reachable; use a full reboot" else null
            }

            RebootLevel.Full -> null
            else -> null
        }
    }

    // ------------------------------------------------------------ pending marker

    private data class Pending(
        val level: Int,
        val reason: String,
        val bootId: String,
        val maxUptime: Float,
        val at: Long,
    )

    private fun writePending(level: RebootLevel, reason: String) {
        val bootId = sh("cat /proc/sys/kernel/random/boot_id").second.trim()
        val uptime = sh("cat /proc/uptime").second.trim().substringBefore(' ').toFloatOrNull() ?: 0f
        val safeReason = reason.replace('\n', ' ').replace('\'', ' ').take(200)
        sh(
            "mkdir -p $rootDir && printf 'level=%d\\nreason=%s\\nboot=%s\\nuptime=%s\\nat=%d\\n' " +
                "${level.rank} '$safeReason' '$bootId' '$uptime' ${System.currentTimeMillis()} " +
                "> $rootDir/reboot.pending",
        )
    }

    private fun readPending(): Pending? {
        val text = sh("cat $rootDir/reboot.pending 2>/dev/null").second
        if (text.isBlank()) return null
        val map = text.lineSequence()
            .mapNotNull { line ->
                val i = line.indexOf('=')
                if (i <= 0) null else line.substring(0, i) to line.substring(i + 1)
            }
            .toMap()
        return Pending(
            level = map["level"]?.toIntOrNull() ?: return null,
            reason = map["reason"].orEmpty(),
            bootId = map["boot"] ?: return null,
            maxUptime = map["uptime"]?.toFloatOrNull() ?: 0f,
            at = map["at"]?.toLongOrNull() ?: 0L,
        )
    }

    private fun clearPending() {
        sh("rm -f $rootDir/reboot.pending")
    }

    /** Attribution of the previous restart, for the first screen. */
    suspend fun lastRestartSummary(): String? = withContext(Dispatchers.IO) {
        val p = readPending() ?: return@withContext null
        "L${p.level} · ${p.reason.ifBlank { "no reason recorded" }}"
    }
}
