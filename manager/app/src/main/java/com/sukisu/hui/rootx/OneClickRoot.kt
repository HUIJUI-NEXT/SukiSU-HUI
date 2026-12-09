package com.sukisu.hui.rootx

import androidx.annotation.StringRes
import com.sukisu.hui.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One-tap root acquisition.
 *
 * It never invents a privilege-escalation primitive. On an image with no kernel root and a
 * locked bootloader there is no path, and the controller reports that with the reason attached
 * instead of pretending to try. What it does collapse is the *real* multi-step work: detect the
 * channel, request su, wait for the grant, then bind the manager appid so later calls are
 * attributed to this package.
 */
class OneClickRoot(private val probe: RootProbe = RootProbe) {

    /**
     * A single executed step. Text is resolved by the UI from resources so the screen stays
     * localisable; [arg] carries the one dynamic value a step needs.
     */
    data class Step(
        @StringRes val labelRes: Int,
        @StringRes val detailRes: Int,
        val arg: String? = null,
        val status: Status,
    ) {
        enum class Status { Ok, Skipped, Failed }
    }

    data class Result(
        val report: RootProbeReport,
        val appliedPath: RootPath?,
        val rooted: Boolean,
        val steps: List<Step>,
    )

    suspend fun acquire(): Result {
        val report = probe.run()
        val steps = mutableListOf<Step>()

        val path = when {
            probe.hasRootNow() -> RootPath.ALREADY_ROOTED
            // ksud present but the kernel module is not loaded: LKM can be late-loaded,
            // but that still needs one already-authorized root session.
            report.channel == "ksu" && report.runtimeMode.isNullOrBlank() -> RootPath.INSTALL_LKM
            report.channel != "none" -> RootPath.GRANT_SU
            !report.bootloaderLocked -> RootPath.FASTBOOT_BOOT
            else -> RootPath.UNAVAILABLE
        }

        when (path) {
            RootPath.ALREADY_ROOTED -> {
                steps += Step(
                    R.string.hui_rootx_step_check_root,
                    R.string.hui_rootx_step_channel_ok,
                    report.channel,
                    Step.Status.Ok,
                )
                steps += bindManager(report)
            }

            RootPath.GRANT_SU -> {
                steps += Step(
                    R.string.hui_rootx_step_check_channel,
                    R.string.hui_rootx_step_channel_present,
                    report.channel,
                    Step.Status.Ok,
                )
                val granted = probe.hasRootNow()
                steps += if (granted) {
                    Step(
                        R.string.hui_rootx_step_request_su,
                        R.string.hui_rootx_step_granted,
                        null,
                        Step.Status.Ok,
                    )
                } else {
                    Step(
                        R.string.hui_rootx_step_request_su,
                        R.string.hui_rootx_step_denied,
                        null,
                        Step.Status.Failed,
                    )
                }
                if (granted) steps += bindManager(report)
            }

            RootPath.INSTALL_LKM -> {
                steps += Step(
                    R.string.hui_rootx_step_check_channel,
                    R.string.hui_rootx_step_lkm_mode,
                    null,
                    Step.Status.Ok,
                )
                steps += Step(
                    R.string.hui_rootx_step_load_module,
                    R.string.hui_rootx_step_lkm_needs_root,
                    null,
                    Step.Status.Failed,
                )
            }

            RootPath.FASTBOOT_BOOT -> {
                steps += Step(
                    R.string.hui_rootx_step_temp_root,
                    R.string.hui_rootx_step_no_kernel_root,
                    null,
                    Step.Status.Failed,
                )
                steps += Step(
                    R.string.hui_rootx_step_automation,
                    R.string.hui_rootx_step_host_only,
                    null,
                    Step.Status.Skipped,
                )
            }

            RootPath.UNAVAILABLE -> {
                steps += Step(
                    R.string.hui_rootx_step_temp_root,
                    R.string.hui_rootx_step_no_path,
                    "${report.kernelRelease}|${report.securityPatch}",
                    Step.Status.Failed,
                )
                steps += Step(
                    R.string.hui_rootx_step_boot_chain,
                    R.string.hui_rootx_step_boot_locked,
                    report.verifiedBoot,
                    Step.Status.Failed,
                )
            }
        }

        return Result(
            report = report,
            appliedPath = path,
            rooted = probe.hasRootNow(),
            steps = steps,
        )
    }

    /**
     * Runs only the strategies that install the HUI kernel.
     *
     * [acquire] answers "can this device have root at all", and stops at ALREADY_ROOTED as soon as
     * a manager grants su — which is the wrong answer when root is present but the HUI kernel is
     * not. This entry point answers the second question: a kernel-side channel answers, so
     * late-load applies (INSTALL_LKM); or the boot chain is open, so a patched image can be booted
     * from the host (FASTBOOT_BOOT); or there is no path at all.
     */
    suspend fun switchKernel(): Result {
        val report = probe.run()
        val path = when {
            report.channel == "ksu" -> RootPath.ALREADY_ROOTED
            report.channel != "none" -> RootPath.INSTALL_LKM
            !report.bootloaderLocked -> RootPath.FASTBOOT_BOOT
            else -> RootPath.UNAVAILABLE
        }

        val steps = mutableListOf<Step>()
        steps += Step(
            R.string.hui_rootx_source_step_probe,
            R.string.hui_rootx_source_step_probe_detail,
            report.channel,
            Step.Status.Ok,
        )
        steps += when (path) {
            RootPath.ALREADY_ROOTED -> Step(
                R.string.hui_rootx_source_step_switch,
                R.string.hui_rootx_source_step_already,
                null,
                Step.Status.Ok,
            )

            RootPath.INSTALL_LKM -> Step(
                R.string.hui_rootx_source_step_switch,
                R.string.hui_rootx_source_step_switch_lkm,
                null,
                Step.Status.Skipped,
            )

            RootPath.FASTBOOT_BOOT -> Step(
                R.string.hui_rootx_source_step_switch,
                R.string.hui_rootx_source_step_switch_fastboot,
                null,
                Step.Status.Skipped,
            )

            RootPath.GRANT_SU -> Step(
                R.string.hui_rootx_source_step_switch,
                R.string.hui_rootx_source_step_already,
                null,
                Step.Status.Ok,
            )

            RootPath.UNAVAILABLE -> Step(
                R.string.hui_rootx_source_step_switch,
                R.string.hui_rootx_source_step_switch_locked,
                report.verifiedBoot,
                Step.Status.Failed,
            )
        }

        return Result(
            report = report,
            appliedPath = path,
            rooted = probe.hasRootNow(),
            steps = steps,
        )
    }

    private suspend fun bindManager(report: RootProbeReport): Step {
        if (report.managerBound) {
            return Step(
                R.string.hui_rootx_step_bind_manager,
                R.string.hui_rootx_step_bound,
                null,
                Step.Status.Ok,
            )
        }
        return withContext(Dispatchers.IO) {
            val pkg = "com.sukisu.hui"
            val result = com.topjohnwu.superuser.Shell
                .cmd("/data/adb/ksu/bin/ksud debug set-manager $pkg")
                .exec()
            if (result.isSuccess) {
                Step(
                    R.string.hui_rootx_step_bind_manager,
                    R.string.hui_rootx_step_bound_ok,
                    pkg,
                    Step.Status.Ok,
                )
            } else {
                Step(
                    R.string.hui_rootx_step_bind_manager,
                    R.string.hui_rootx_step_bind_failed,
                    result.err.firstOrNull { it.isNotBlank() }?.trim() ?: "CONFIG_KSU_DEBUG disabled",
                    Step.Status.Failed,
                )
            }
        }
    }
}
