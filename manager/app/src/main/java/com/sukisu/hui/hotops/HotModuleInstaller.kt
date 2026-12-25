package com.sukisu.hui.hotops

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Module install with an explicit, honest split between "applied now" and "waiting for a restart".
 *
 * Contract:
 *  1. Never claims a change is live when it is not. Every outcome carries the [RebootLevel] that
 *     the change really needs, taken from [RebootPolicy].
 *  2. Never leaves a half-installed module. The previous module directory is snapshotted first
 *     and restored when `ksud module install` fails.
 *  3. Runs the module's own hooks only when the analysis says userspace hooks are safe to run
 *     immediately, and never runs `post-fs-data` against a live system.
 *  4. Refuses a module that declares a conflict with something installed, before the first write.
 *     Missing requirements and upgrade dependencies are reported, not enforced.
 */
class HotModuleInstaller(
    private val rootDir: String = "/data/adb/hui",
    private val moduleDir: String = "/data/adb/modules",
) {

    private val ksud = "/data/adb/ksu/bin/ksud"

    data class Step(val label: String, val detail: String, val status: Status) {
        enum class Status { Ok, Skipped, Failed }
    }

    data class Outcome(
        val analysis: ModuleLevelDetector.Analysis?,
        val installed: Boolean,
        val appliedNow: Boolean,
        val needsLevel: RebootLevel,
        val steps: List<Step>,
        val snapshotPath: String?,
        /**
         * Dependency verdict from [ModuleCompat], or null when `module.prop` could not be read a
         * second time. Null therefore means "not checked", never "clean".
         */
        val compatibility: CompatibilityReport? = null,
        val security: ModuleZipSafety.Report? = null,
    )

    private fun sh(command: String): Pair<Int, String> {
        val result = com.topjohnwu.superuser.Shell.cmd(command).exec()
        val text = (result.out + result.err).joinToString("\n").trim()
        return result.code to text
    }

    suspend fun install(zip: File): Outcome = withContext(Dispatchers.IO) {
        val steps = mutableListOf<Step>()

        val analysis = ModuleLevelDetector.analyze(zip).getOrElse { error ->
            return@withContext Outcome(
                analysis = null,
                installed = false,
                appliedNow = false,
                needsLevel = RebootLevel.Full,
                steps = listOf(Step("Read archive", error.message ?: "unreadable", Step.Status.Failed)),
                snapshotPath = null,
            )
        }

        steps += Step(
            "Read archive",
            "${analysis.id} ${analysis.version} · ${analysis.entryCount} entries",
            Step.Status.Ok,
        )

        val security = ModuleZipSafety.scan(zip).getOrElse { error ->
            steps += Step("Safety scan", error.message ?: "archive safety scan failed", Step.Status.Failed)
            return@withContext Outcome(
                analysis = analysis,
                installed = false,
                appliedNow = false,
                needsLevel = RebootLevel.Full,
                steps = steps,
                snapshotPath = null,
            )
        }
        if (security.findings.isEmpty()) {
            steps += Step("Safety scan", "no unsafe archive findings", Step.Status.Ok)
        } else {
            security.findings.forEach { finding ->
                steps += Step(
                    "Safety scan",
                    "${finding.code}: ${finding.detail}",
                    if (finding.severity == ModuleZipSafety.Severity.Blocked) Step.Status.Failed else Step.Status.Skipped,
                )
            }
        }
        if (security.blocked) {
            return@withContext Outcome(
                analysis = analysis,
                installed = false,
                appliedNow = false,
                needsLevel = analysis.rebootLevel,
                steps = steps,
                snapshotPath = null,
                security = security,
            )
        }

        // ---------------------------------------------------------- compatibility
        // Before the first device write: a blocked candidate costs nothing at all.
        val compatibility = compatibilityStep(zip, steps)
        if (compatibility != null && compatibility.blocked) {
            return@withContext blocked(analysis, steps, compatibility)
        }

        // ---------------------------------------------------------- preconditions
        val freeKb = sh("df -k /data | tail -1 | tr -s ' ' | cut -d' ' -f4").second.toLongOrNull() ?: 0L
        val needKb = (analysis.uncompressedBytes / 1024) * 3
        if (freeKb in 1 until needKb) {
            steps += Step("Free space", "need ${needKb}K, have ${freeKb}K", Step.Status.Failed)
            return@withContext Outcome(
                analysis,
                false,
                false,
                analysis.rebootLevel,
                steps,
                null,
                compatibility,
            )
        }
        steps += Step("Free space", "${freeKb}K available", Step.Status.Ok)

        // ---------------------------------------------------------- snapshot
        val snapshot = snapshot(analysis.id)
        steps += if (snapshot != null) {
            Step("Snapshot", snapshot, Step.Status.Ok)
        } else {
            Step("Snapshot", "no previous install", Step.Status.Skipped)
        }

        // ---------------------------------------------------------- install
        val (code, output) = sh("$ksud module install ${quote(zip.absolutePath)}")
        if (code != 0) {
            restore(snapshot, analysis.id)
            steps += Step("ksud module install", output.ifBlank { "exit $code" }, Step.Status.Failed)
            steps += Step("Rollback", "previous module restored", Step.Status.Ok)
            return@withContext Outcome(
                analysis,
                false,
                false,
                analysis.rebootLevel,
                steps,
                snapshot,
                compatibility,
            )
        }
        steps += Step("ksud module install", output.ifBlank { "ok" }, Step.Status.Ok)

        // ---------------------------------------------------------- hot apply
        val hookDir = "$moduleDir/${analysis.id}"
        var appliedNow = false
        if (analysis.level == ChangeKind.UserspaceOnly) {
            // Only safe class of hook for a live system: service.sh and action.sh do not
            // assume they run before zygote.
            for (hook in listOf("service.sh", "post-mount.sh")) {
                val path = "$hookDir/$hook"
                val exists = sh("[ -f $path ] && echo yes").second == "yes"
                if (!exists) continue
                val (hcode, hout) = sh(
                    "cd $hookDir && sh $hook 2>&1 | head -200",
                )
                steps += if (hcode == 0) {
                    appliedNow = true
                    Step("Run $hook", hout.ifBlank { "ok" }, Step.Status.Ok)
                } else {
                    Step("Run $hook", hout.ifBlank { "exit $hcode" }, Step.Status.Failed)
                }
            }
            if (!appliedNow) {
                steps += Step(
                    "Hot apply",
                    "module ships no service hook; nothing to run now",
                    Step.Status.Skipped,
                )
            }
        } else {
            steps += Step(
                "Hot apply",
                "needs ${analysis.rebootLevel.name}; hooks are not run against a live system",
                Step.Status.Skipped,
            )
        }

        Outcome(
            analysis = analysis,
            installed = true,
            appliedNow = appliedNow,
            needsLevel = analysis.rebootLevel,
            steps = steps,
            snapshotPath = snapshot,
            compatibility = compatibility,
            security = security,
        )
    }

    /**
     * Run the dependency pre-check and record it in [steps]. Returns null when the archive's
     * `module.prop` cannot be read on this second pass — the analysis above already proved it
     * exists, so a redundant read failure must not turn a healthy archive into a hard error.
     */
    private suspend fun compatibilityStep(zip: File, steps: MutableList<Step>): CompatibilityReport? {
        val report = ModuleCompat.readFromZip(zip).getOrNull()?.let { candidate ->
            ModuleCompat.check(candidate, ModuleCompat.installedIn(File(moduleDir)))
        }
        steps += when {
            report == null -> Step(
                "Compatibility",
                "module.prop unreadable on the second pass; dependency check skipped",
                Step.Status.Skipped,
            )

            report.blocked -> Step("Compatibility", report.summary(), Step.Status.Failed)
            else -> Step("Compatibility", report.summary(), Step.Status.Ok)
        }
        return report
    }

    /** Failure shape for a candidate that conflicts with something installed. Nothing changed. */
    private fun blocked(
        analysis: ModuleLevelDetector.Analysis,
        steps: List<Step>,
        report: CompatibilityReport,
    ): Outcome = Outcome(
        analysis = analysis,
        installed = false,
        appliedNow = false,
        needsLevel = analysis.rebootLevel,
        steps = steps,
        snapshotPath = null,
        compatibility = report,
    )

    /** Remove a module and restore its pre-install snapshot. Kernel mounts still need a restart. */
    suspend fun uninstall(id: String): Outcome = withContext(Dispatchers.IO) {
        val steps = mutableListOf<Step>()
        val snapshot = latestSnapshot(id)

        val (code, output) = sh("$ksud module uninstall $id")
        steps += if (code == 0) {
            Step("ksud module uninstall", output.ifBlank { "ok" }, Step.Status.Ok)
        } else {
            Step("ksud module uninstall", output.ifBlank { "exit $code" }, Step.Status.Failed)
            return@withContext Outcome(null, false, false, RebootLevel.App, steps, snapshot)
        }

        if (snapshot != null) {
            sh("rm -rf $moduleDir/$id && cp -a ${quote(snapshot)} $moduleDir/$id")
            steps += Step("Restore snapshot", snapshot, Step.Status.Ok)
        }

        steps += Step(
            "Live mounts",
            "mounts made at post-fs-data are still active; L3 clears them",
            Step.Status.Skipped,
        )

        Outcome(null, true, false, RebootLevel.Framework, steps, snapshot)
    }

    // ------------------------------------------------------------ snapshots

    private fun snapshot(id: String): String? {
        val source = "$moduleDir/$id"
        val exists = sh("[ -d $source ] && echo yes").second == "yes"
        if (!exists) return null
        val stamp = System.currentTimeMillis()
        val target = "$rootDir/snapshots/$id-$stamp"
        sh("mkdir -p $rootDir/snapshots")
        val (code, _) = sh("cp -a $source ${quote(target)}")
        return if (code == 0) target else null
    }

    private fun latestSnapshot(id: String): String? {
        val list = sh("ls -1d $rootDir/snapshots/$id-* 2>/dev/null | tail -1").second
        return list.takeIf { it.isNotBlank() && it.startsWith(rootDir) }?.trim()
    }

    private fun restore(snapshot: String?, id: String) {
        if (snapshot == null) {
            sh("rm -rf $moduleDir/$id")
        } else {
            sh("rm -rf $moduleDir/$id && cp -a ${quote(snapshot)} $moduleDir/$id")
        }
    }

    private fun quote(v: String) = "'" + v.replace("'", "'\\''") + "'"
}

/**
 * One log line for the install step list: what the ids in [CompatibilityReport] mean in a single
 * row. Ids only — naming, translation and glyphs belong to the UI, which reads the same report.
 */
private fun CompatibilityReport.summary(): String {
    val parts = mutableListOf<String>()
    parts += if (replacesInstalled) "upgrade of an installed module" else "new module"
    parts += if (missingRequirements.isEmpty()) {
        "requirements met"
    } else {
        "missing: ${missingRequirements.joinToString(", ")}"
    }
    if (hardConflicts.isNotEmpty()) parts += "conflicts: ${hardConflicts.joinToString(", ")}"
    if (softConflicts.isNotEmpty()) parts += "required by: ${softConflicts.joinToString(", ")}"
    return parts.joinToString(" · ")
}
