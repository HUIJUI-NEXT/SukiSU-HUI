package com.sukisu.hui.rootx

import android.content.Context
import android.text.format.Formatter
import com.topjohnwu.superuser.Shell
import com.sukisu.hui.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** How much one finding matters for the overall verdict. */
enum class DoctorSeverity { OK, INFO, WARN, FAIL }

/** The single action that would clear a finding, if one exists. */
enum class DoctorFix {
    NONE,
    GRANT_SU,
    INSTALL_LKM,
    REBIND_MANAGER,
    ENABLE_ZYGISK,
    CLEAN_HOUSEKEEPING,
    OPEN_MODULES,
}

/**
 * One finding. [title] and [detail] are already localised: the doctor resolves every string
 * through the context it was handed, so the UI never maps an id back to a resource.
 */
data class DoctorCheck(
    val id: String,
    val title: String,
    val severity: DoctorSeverity,
    val detail: String,
    val fix: DoctorFix,
)

/**
 * The produced report.
 *
 * [header] and [footer] are localised by the caller because a data class has no context; they
 * exist so [markdown] can stay a pure formatter instead of embedding sentences in Kotlin.
 */
data class DoctorReport(
    val checks: List<DoctorCheck>,
    val header: String = "",
    val footer: String = "",
) {
    /** The worst severity present. INFO never masks a WARN, and a WARN never masks a FAIL. */
    val verdict: DoctorSeverity
        get() = when {
            failCount > 0 -> DoctorSeverity.FAIL
            warnCount > 0 -> DoctorSeverity.WARN
            checks.any { it.severity == DoctorSeverity.INFO } -> DoctorSeverity.INFO
            else -> DoctorSeverity.OK
        }

    val failCount: Int get() = checks.count { it.severity == DoctorSeverity.FAIL }

    val warnCount: Int get() = checks.count { it.severity == DoctorSeverity.WARN }

    /** Compact shareable form: header, one line per finding, footer naming package and version. */
    fun markdown(): String = buildString {
        if (header.isNotBlank()) append("## ").append(header).append("\n\n")
        checks.forEach { check ->
            append("- **").append(check.severity.name).append("** ")
            append(check.title).append(" — ").append(check.detail)
            append('\n')
        }
        if (footer.isNotBlank()) append("\n---\n").append(footer).append('\n')
    }
}

/**
 * Root environment doctor.
 *
 * Everything it reads is either the existing [RootProbe] report, a `ksud` subcommand, or a
 * stat call on `/data/adb`. It writes nothing that outlives the call (the single write probe
 * removes its own file), so it is safe to run on every screen visit.
 *
 * A probe that dies is never an exception: it becomes a WARN/FAIL whose detail carries the
 * stderr, which is exactly the information the user needs to fix the environment.
 */
object RootDoctor {

    private const val KSUD = "/data/adb/ksu/bin/ksud"
    private const val CHANNEL_ROOT = "ksu"
    private const val CHANNEL_NONE = "none"
    private const val MIN_UAPI = 4
    private const val SNAPSHOT_WARN_BYTES = 256L * 1024L * 1024L

    /** Result of one shell probe, flattened so every caller handles failure the same way. */
    private class Cmd(val ok: Boolean, val out: String, val err: String) {
        /** First non-empty line of stderr, falling back to stdout: the shortest useful reason. */
        val brief: String
            get() = (err + "\n" + out)
                .lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() }
                .orEmpty()
    }

    /** Filesystem facts, read in one shell round-trip because they never depend on each other. */
    private class FsFacts(
        val adbWritable: Boolean,
        val adbError: String,
        val moduleCount: Int,
        val snapshotBytes: Long,
        val snapshotPresent: Boolean,
        val magiskPath: String?,
    )

    /**
     * No `$` anywhere in this script: it is a Kotlin raw string, and interpolation would need
     * escaping that makes the shell unreadable. Every value is echoed directly instead.
     */
    private val FS_SCRIPT = """
        if : > /data/adb/.hui_doctor_write 2>/dev/null; then
          rm -f /data/adb/.hui_doctor_write
          echo adb_writable=1
        else
          echo adb_writable=0
        fi
        find /data/adb/modules -mindepth 2 -maxdepth 2 -name module.prop -type f 2>/dev/null | wc -l | sed 's/^/modules=/'
        if [ -d /data/adb/hui ]; then echo snap_present=1; else echo snap_present=0; fi
        du -sk /data/adb/hui 2>/dev/null | cut -f1 | sed 's/^/snap_kb=/'
        if [ -x /data/adb/magisk/magisk ]; then
          echo magisk=/data/adb/magisk/magisk
        elif [ -d /data/adb/magisk ]; then
          echo magisk=/data/adb/magisk
        elif command -v magisk >/dev/null 2>&1; then
          command -v magisk | sed 's/^/magisk=/'
        else
          echo magisk=
        fi
    """.trimIndent()

    suspend fun run(context: Context): DoctorReport = withContext(Dispatchers.IO) {
        val probe = runCatching { RootProbe.run() }.getOrNull()
        val ksud = shell("$KSUD -V")
        val modules = shell("$KSUD module list")
        val susfs = shell("$KSUD susfs --help")
        val kpm = shell("$KSUD kpm --help")
        val zygisk = shell("$KSUD zygisk status")
        val fs = readFs()

        val checks = buildList {
            addAll(capabilityChecks(context, probe, ksud))
            addAll(daemonChecks(context, modules, susfs, kpm, zygisk))
            addAll(storageChecks(context, fs))
        }

        DoctorReport(
            checks = checks,
            header = context.getString(R.string.hui_rootx_doctor_md_header),
            footer = context.getString(
                R.string.hui_rootx_doctor_md_footer,
                context.packageName,
                versionName(context),
                checks.size,
                checks.count { it.severity == DoctorSeverity.FAIL },
                checks.count { it.severity == DoctorSeverity.WARN },
            ),
        )
    }

    private fun versionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty()

    private fun shell(command: String): Cmd = runCatching {
        val result = Shell.cmd(command).exec()
        Cmd(
            ok = result.isSuccess,
            out = result.out.joinToString("\n"),
            err = result.err.joinToString("\n"),
        )
    }.getOrElse { error ->
        Cmd(false, "", error.message ?: error.javaClass.simpleName)
    }

    private fun readFs(): FsFacts {
        val result = shell(FS_SCRIPT)
        val map = result.out.lineSequence()
            .mapNotNull { line ->
                val i = line.indexOf('=')
                if (i <= 0) null else line.substring(0, i) to line.substring(i + 1).trim()
            }
            .toMap()
        return FsFacts(
            adbWritable = map["adb_writable"] == "1",
            adbError = result.brief,
            moduleCount = map["modules"]?.toIntOrNull() ?: 0,
            snapshotBytes = (map["snap_kb"]?.toLongOrNull() ?: 0L) * 1024L,
            snapshotPresent = map["snap_present"] == "1",
            magiskPath = map["magisk"]?.takeIf { it.isNotBlank() },
        )
    }

    private fun capabilityChecks(
        context: Context,
        probe: RootProbeReport?,
        ksud: Cmd,
    ): List<DoctorCheck> = listOf(
        channelCheck(context, probe),
        ksudCheck(context, probe, ksud),
        uapiCheck(context, probe),
        modeCheck(context, probe),
        bindingCheck(context, probe),
        selinuxCheck(context, probe),
        kernelCheck(context, probe),
        leaseCheck(context, probe),
    )

    private fun channelCheck(context: Context, probe: RootProbeReport?): DoctorCheck {
        val title = context.getString(R.string.hui_rootx_doctor_channel)
        if (probe == null) {
            return DoctorCheck(
                id = "root.channel",
                title = title,
                severity = DoctorSeverity.FAIL,
                detail = context.getString(R.string.hui_rootx_doctor_probe_failed),
                fix = DoctorFix.GRANT_SU,
            )
        }
        val severity = when (probe.channel) {
            CHANNEL_ROOT -> DoctorSeverity.OK
            CHANNEL_NONE -> DoctorSeverity.FAIL
            else -> DoctorSeverity.WARN
        }
        return DoctorCheck(
            id = "root.channel",
            title = title,
            severity = severity,
            detail = context.getString(R.string.hui_rootx_doctor_channel_detail, probe.channel),
            fix = if (severity == DoctorSeverity.OK) DoctorFix.NONE else DoctorFix.GRANT_SU,
        )
    }

    private fun ksudCheck(context: Context, probe: RootProbeReport?, cmd: Cmd): DoctorCheck {
        val title = context.getString(R.string.hui_rootx_doctor_ksud)
        val expected = probe?.channel == CHANNEL_ROOT
        if (cmd.ok) {
            val version = cmd.out.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() }
                .orEmpty()
            return DoctorCheck(
                id = "root.ksud",
                title = title,
                severity = DoctorSeverity.OK,
                detail = context.getString(R.string.hui_rootx_doctor_ksud_ok, version),
                fix = DoctorFix.NONE,
            )
        }
        return DoctorCheck(
            id = "root.ksud",
            title = title,
            severity = if (expected) DoctorSeverity.FAIL else DoctorSeverity.INFO,
            detail = context.getString(R.string.hui_rootx_doctor_ksud_missing, cmd.brief),
            fix = if (expected) DoctorFix.INSTALL_LKM else DoctorFix.NONE,
        )
    }

    private fun uapiCheck(context: Context, probe: RootProbeReport?): DoctorCheck {
        val uapi = probe?.uapiVersion
        val ok = uapi != null && uapi >= MIN_UAPI
        val detail = when {
            uapi == null -> context.getString(R.string.hui_rootx_doctor_uapi_unknown)
            uapi < MIN_UAPI -> context.getString(R.string.hui_rootx_doctor_uapi_low, uapi)
            else -> context.getString(R.string.hui_rootx_doctor_uapi_detail, uapi)
        }
        return DoctorCheck(
            id = "root.uapi",
            title = context.getString(R.string.hui_rootx_doctor_uapi),
            severity = if (ok) DoctorSeverity.OK else DoctorSeverity.WARN,
            detail = detail,
            fix = if (ok) DoctorFix.NONE else DoctorFix.INSTALL_LKM,
        )
    }

    private fun modeCheck(context: Context, probe: RootProbeReport?): DoctorCheck {
        val mode = probe?.runtimeMode
        val title = context.getString(R.string.hui_rootx_doctor_mode)
        if (!mode.isNullOrBlank()) {
            return DoctorCheck(
                id = "root.mode",
                title = title,
                severity = DoctorSeverity.OK,
                detail = context.getString(R.string.hui_rootx_doctor_mode_detail, mode),
                fix = DoctorFix.NONE,
            )
        }
        val failing = probe?.channel == CHANNEL_ROOT
        return DoctorCheck(
            id = "root.mode",
            title = title,
            severity = if (failing) DoctorSeverity.FAIL else DoctorSeverity.INFO,
            detail = context.getString(R.string.hui_rootx_doctor_mode_missing),
            fix = if (failing) DoctorFix.INSTALL_LKM else DoctorFix.NONE,
        )
    }

    private fun bindingCheck(context: Context, probe: RootProbeReport?): DoctorCheck {
        val bound = probe?.managerBound == true
        return DoctorCheck(
            id = "root.binding",
            title = context.getString(R.string.hui_rootx_doctor_binding),
            severity = if (bound) DoctorSeverity.OK else DoctorSeverity.FAIL,
            detail = if (bound) {
                context.getString(R.string.hui_rootx_doctor_binding_detail, context.packageName)
            } else {
                context.getString(R.string.hui_rootx_doctor_binding_missing)
            },
            fix = if (bound) DoctorFix.NONE else DoctorFix.REBIND_MANAGER,
        )
    }

    private fun selinuxCheck(context: Context, probe: RootProbeReport?): DoctorCheck {
        val state = probe?.selinux.orEmpty()
        val enforcing = state.equals("Enforcing", ignoreCase = true)
        val detail = when {
            enforcing -> context.getString(R.string.hui_rootx_doctor_selinux_enforcing)
            state.equals("Permissive", ignoreCase = true) ->
                context.getString(R.string.hui_rootx_doctor_selinux_permissive)
            else -> context.getString(R.string.hui_rootx_doctor_selinux_other, state.ifBlank { unknown(context) })
        }
        return DoctorCheck(
            id = "kernel.selinux",
            title = context.getString(R.string.hui_rootx_doctor_selinux),
            severity = if (enforcing) DoctorSeverity.OK else DoctorSeverity.WARN,
            detail = detail,
            fix = DoctorFix.NONE,
        )
    }

    private fun kernelCheck(context: Context, probe: RootProbeReport?): DoctorCheck = DoctorCheck(
        id = "kernel.release",
        title = context.getString(R.string.hui_rootx_doctor_kernel),
        severity = DoctorSeverity.INFO,
        detail = context.getString(
            R.string.hui_rootx_doctor_kernel_detail,
            probe?.kernelRelease ?: unknown(context),
        ),
        fix = DoctorFix.NONE,
    )

    private fun leaseCheck(context: Context, probe: RootProbeReport?): DoctorCheck {
        val tier = probe?.tempRootTier
        val severity = when (tier) {
            TempRootTier.NATIVE -> DoctorSeverity.OK
            TempRootTier.COMPAT_PROFILE -> DoctorSeverity.WARN
            TempRootTier.UNSUPPORTED -> DoctorSeverity.WARN
            null -> DoctorSeverity.WARN
        }
        val detail = when (tier) {
            TempRootTier.NATIVE -> context.getString(R.string.hui_rootx_doctor_lease_native)
            TempRootTier.COMPAT_PROFILE -> context.getString(R.string.hui_rootx_doctor_lease_compat)
            TempRootTier.UNSUPPORTED -> context.getString(R.string.hui_rootx_doctor_lease_unsupported)
            null -> context.getString(R.string.hui_rootx_doctor_lease_missing)
        }
        return DoctorCheck(
            id = "root.lease",
            title = context.getString(R.string.hui_rootx_doctor_lease),
            severity = severity,
            detail = detail,
            fix = DoctorFix.NONE,
        )
    }

    private fun daemonChecks(
        context: Context,
        modules: Cmd,
        susfs: Cmd,
        kpm: Cmd,
        zygisk: Cmd,
    ): List<DoctorCheck> = listOf(
        moduleListCheck(context, modules),
        capabilitySurfaceCheck(context, susfs, kpm),
        zygiskCheck(context, zygisk),
    )

    private fun moduleListCheck(context: Context, modules: Cmd): DoctorCheck {
        val title = context.getString(R.string.hui_rootx_doctor_modules)
        if (!modules.ok) {
            return DoctorCheck(
                id = "daemon.modules",
                title = title,
                severity = DoctorSeverity.WARN,
                detail = context.getString(R.string.hui_rootx_doctor_modules_failed, modules.brief),
                fix = DoctorFix.NONE,
            )
        }
        val count = modules.out.lineSequence().count { it.isNotBlank() }
        return DoctorCheck(
            id = "daemon.modules",
            title = title,
            severity = if (count > 0) DoctorSeverity.OK else DoctorSeverity.INFO,
            detail = if (count > 0) {
                context.getString(R.string.hui_rootx_doctor_modules_detail, count)
            } else {
                context.getString(R.string.hui_rootx_doctor_modules_none)
            },
            fix = if (count > 0) DoctorFix.NONE else DoctorFix.OPEN_MODULES,
        )
    }

    private fun capabilitySurfaceCheck(context: Context, susfs: Cmd, kpm: Cmd): DoctorCheck {
        val hasSusfs = susfs.ok
        val hasKpm = kpm.ok
        val any = hasSusfs || hasKpm
        return DoctorCheck(
            id = "daemon.capabilities",
            title = context.getString(R.string.hui_rootx_doctor_caps),
            severity = if (any) DoctorSeverity.OK else DoctorSeverity.INFO,
            detail = if (any) {
                context.getString(
                    R.string.hui_rootx_doctor_caps_detail,
                    stateLabel(context, hasSusfs),
                    stateLabel(context, hasKpm),
                )
            } else {
                context.getString(R.string.hui_rootx_doctor_caps_none)
            },
            fix = DoctorFix.NONE,
        )
    }

    private fun zygiskCheck(context: Context, zygisk: Cmd): DoctorCheck {
        val title = context.getString(R.string.hui_rootx_doctor_zygisk)
        if (!zygisk.ok) {
            return DoctorCheck(
                id = "daemon.zygisk",
                title = title,
                severity = DoctorSeverity.INFO,
                detail = context.getString(R.string.hui_rootx_doctor_zygisk_failed, zygisk.brief),
                fix = DoctorFix.NONE,
            )
        }
        val compact = zygisk.out.replace(" ", "")
        val enabled = compact.contains("\"enabled\":true") || compact.contains("enabled=true")
        return DoctorCheck(
            id = "daemon.zygisk",
            title = title,
            severity = if (enabled) DoctorSeverity.OK else DoctorSeverity.WARN,
            detail = context.getString(
                if (enabled) R.string.hui_rootx_doctor_zygisk_on
                else R.string.hui_rootx_doctor_zygisk_off,
            ),
            fix = if (enabled) DoctorFix.NONE else DoctorFix.ENABLE_ZYGISK,
        )
    }

    private fun storageChecks(context: Context, fs: FsFacts): List<DoctorCheck> = listOf(
        adbWritableCheck(context, fs),
        moduleStoreCheck(context, fs),
        snapshotCheck(context, fs),
        foreignRootCheck(context, fs),
    )

    private fun adbWritableCheck(context: Context, fs: FsFacts): DoctorCheck = DoctorCheck(
        id = "fs.adb",
        title = context.getString(R.string.hui_rootx_doctor_adb),
        severity = if (fs.adbWritable) DoctorSeverity.OK else DoctorSeverity.FAIL,
        detail = if (fs.adbWritable) {
            context.getString(R.string.hui_rootx_doctor_adb_ok)
        } else {
            context.getString(
                R.string.hui_rootx_doctor_adb_fail,
                fs.adbError.ifBlank { unknown(context) },
            )
        },
        fix = if (fs.adbWritable) DoctorFix.NONE else DoctorFix.GRANT_SU,
    )

    private fun moduleStoreCheck(context: Context, fs: FsFacts): DoctorCheck = DoctorCheck(
        id = "fs.module_store",
        title = context.getString(R.string.hui_rootx_doctor_module_store),
        severity = if (fs.moduleCount > 0) DoctorSeverity.OK else DoctorSeverity.INFO,
        detail = if (fs.moduleCount > 0) {
            context.getString(R.string.hui_rootx_doctor_store_detail, fs.moduleCount)
        } else {
            context.getString(R.string.hui_rootx_doctor_store_none)
        },
        fix = if (fs.moduleCount > 0) DoctorFix.NONE else DoctorFix.OPEN_MODULES,
    )

    private fun snapshotCheck(context: Context, fs: FsFacts): DoctorCheck {
        val size = Formatter.formatShortFileSize(context, fs.snapshotBytes)
        val heavy = fs.snapshotPresent && fs.snapshotBytes > SNAPSHOT_WARN_BYTES
        val detail = when {
            !fs.snapshotPresent -> context.getString(R.string.hui_rootx_doctor_snapshot_absent)
            heavy -> context.getString(R.string.hui_rootx_doctor_snapshot_heavy, size)
            else -> context.getString(R.string.hui_rootx_doctor_snapshot_detail, size)
        }
        val severity = when {
            !fs.snapshotPresent -> DoctorSeverity.INFO
            heavy -> DoctorSeverity.WARN
            else -> DoctorSeverity.OK
        }
        return DoctorCheck(
            id = "fs.snapshot",
            title = context.getString(R.string.hui_rootx_doctor_snapshot),
            severity = severity,
            detail = detail,
            fix = if (heavy) DoctorFix.CLEAN_HOUSEKEEPING else DoctorFix.NONE,
        )
    }

    private fun foreignRootCheck(context: Context, fs: FsFacts): DoctorCheck = DoctorCheck(
        id = "fs.foreign_root",
        title = context.getString(R.string.hui_rootx_doctor_magisk),
        severity = if (fs.magiskPath == null) DoctorSeverity.OK else DoctorSeverity.WARN,
        detail = if (fs.magiskPath == null) {
            context.getString(R.string.hui_rootx_doctor_magisk_absent)
        } else {
            context.getString(R.string.hui_rootx_doctor_magisk_present, fs.magiskPath)
        },
        fix = DoctorFix.NONE,
    )

    private fun stateLabel(context: Context, present: Boolean): String = context.getString(
        if (present) R.string.hui_rootx_doctor_caps_yes else R.string.hui_rootx_doctor_caps_no,
    )

    private fun unknown(context: Context): String = context.getString(R.string.hui_rootx_doctor_unknown)
}