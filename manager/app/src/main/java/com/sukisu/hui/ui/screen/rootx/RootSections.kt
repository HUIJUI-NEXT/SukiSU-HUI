package com.sukisu.hui.ui.screen.rootx

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.design.component.HuiCard
import com.sukisu.hui.design.component.HuiCardVariant
import com.sukisu.hui.design.component.HuiGroupDivider
import com.sukisu.hui.design.component.HuiListRow
import com.sukisu.hui.design.component.HuiMeter
import com.sukisu.hui.design.component.HuiSectionTitle
import com.sukisu.hui.design.component.HuiSkeletonBlock
import com.sukisu.hui.design.component.HuiStatTile
import com.sukisu.hui.design.component.HuiStatusPill
import com.sukisu.hui.design.component.HuiStatusTone
import com.sukisu.hui.design.component.huiGridEntrance
import com.sukisu.hui.design.motion.HuiTransitions
import com.sukisu.hui.design.motion.huiPressFeedback
import com.sukisu.hui.design.motion.huiStaggeredEntrance
import com.sukisu.hui.design.tokens.HuiSpacing
import com.sukisu.hui.design.tokens.HuiState
import com.sukisu.hui.rootx.OneClickRoot
import com.sukisu.hui.rootx.RootPath
import com.sukisu.hui.rootx.RootProbeReport
import com.sukisu.hui.rootx.TempRootTier
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.ui.graphics.Color

/**
 * Extracted sections of the root screen.
 *
 * Each section is a pure function of the probe report: it renders, it never decides. Keeping
 * every decision in [RootAcquisitionScreen] is what stops these from growing back into a single
 * 250-line composable.
 */

@Composable
internal fun TempRootSection(report: RootProbeReport, modifier: Modifier = Modifier) {
    val tier = report.tempRootTier
    val accent = when (tier) {
        TempRootTier.NATIVE -> HuiState.granted
        TempRootTier.COMPAT_PROFILE -> HuiState.pending
        TempRootTier.UNSUPPORTED -> HuiState.denied
    }

    Column(modifier) {
        HuiSectionTitle(text = stringResource(R.string.hui_rootx_section_temp))
        HuiCard(
            title = stringResource(R.string.hui_rootx_tier_label),
            subtitle = stringResource(tierDescription(tier)),
            icon = Icons.Rounded.FlashOn,
            iconTint = accent,
            variant = HuiCardVariant.Tinted,
            status = { HuiStatusPill(text = tier.name, tone = tierTone(tier)) },
            modifier = Modifier.huiGridEntrance(0),
        ) {
            HuiListRow(
                title = stringResource(R.string.hui_rootx_lease_cap),
                subtitle = stringResource(R.string.hui_rootx_lease_cap_desc),
            )
            // The ceiling is 7 days; showing how much of it the app is willing to use makes the
            // limit concrete instead of a number nobody can picture.
            HuiMeter(
                fraction = 1f,
                accent = accent,
                modifier = Modifier.padding(horizontal = HuiSpacing.l),
            )
            Spacer(Modifier.height(HuiSpacing.s))
            HuiGroupDivider()
            HuiListRow(
                title = stringResource(R.string.hui_rootx_watcher),
                subtitle = stringResource(
                    if (report.watcherRunning) R.string.hui_rootx_watcher_on
                    else R.string.hui_rootx_watcher_off,
                ),
            )
            HuiGroupDivider()
            HuiListRow(
                title = stringResource(R.string.hui_rootx_binding),
                subtitle = stringResource(
                    if (report.managerBound) R.string.hui_rootx_binding_on
                    else R.string.hui_rootx_binding_off,
                ),
            )
        }
    }
}

private fun tierDescription(tier: TempRootTier): Int = when (tier) {
    TempRootTier.NATIVE -> R.string.hui_rootx_tier_native
    TempRootTier.COMPAT_PROFILE -> R.string.hui_rootx_tier_compat
    TempRootTier.UNSUPPORTED -> R.string.hui_rootx_tier_unsupported
}

private fun tierTone(tier: TempRootTier): HuiStatusTone = when (tier) {
    TempRootTier.NATIVE -> HuiStatusTone.Granted
    TempRootTier.COMPAT_PROFILE -> HuiStatusTone.Pending
    TempRootTier.UNSUPPORTED -> HuiStatusTone.Denied
}

@Composable
internal fun BootChainSection(report: RootProbeReport, modifier: Modifier = Modifier) {
    val locked = report.bootloaderLocked
    val accent = if (locked) HuiState.denied else HuiState.granted

    Column(modifier) {
        HuiSectionTitle(text = stringResource(R.string.hui_rootx_section_boot))
        HuiCard(
            title = stringResource(R.string.hui_rootx_bootloader),
            subtitle = if (locked) {
                stringResource(R.string.hui_rootx_bootloader_locked, report.verifiedBoot)
            } else {
                stringResource(R.string.hui_rootx_bootloader_unlocked)
            },
            icon = Icons.Rounded.Lock,
            iconTint = accent,
            variant = HuiCardVariant.Outlined,
            modifier = Modifier.huiGridEntrance(1),
        ) {
            HuiListRow(
                title = stringResource(R.string.hui_rootx_fastboot_boot),
                subtitle = stringResource(
                    if (locked) R.string.hui_rootx_fastboot_blocked
                    else R.string.hui_rootx_fastboot_ok,
                ),
            )
            HuiGroupDivider()
            HuiListRow(
                title = stringResource(R.string.hui_rootx_build),
                subtitle = "${report.buildType} / ${report.buildTags} · ${report.abi}",
            )
            HuiGroupDivider()
            HuiListRow(
                title = stringResource(R.string.hui_rootx_selinux),
                subtitle = report.selinux,
            )
        }
    }
}

@Composable
internal fun PlanChainSection(report: RootProbeReport, modifier: Modifier = Modifier) {
    Column(modifier) {
        HuiSectionTitle(text = stringResource(R.string.hui_rootx_section_plan))
        HuiCard(
            title = stringResource(R.string.hui_rootx_section_plan),
            subtitle = stringResource(R.string.hui_rootx_plan_order_hint),
            icon = Icons.Rounded.Tune,
            iconTint = MaterialTheme.colorScheme.primary,
            variant = HuiCardVariant.Tinted,
            modifier = Modifier.huiGridEntrance(2),
        ) {
            report.plan.forEachIndexed { index, path ->
                if (index > 0) HuiGroupDivider()
                HuiListRow(
                    title = path.name,
                    subtitle = stringResource(planDescription(path)),
                )
            }
        }
    }
}

private fun planDescription(path: RootPath): Int = when (path) {
    RootPath.ALREADY_ROOTED -> R.string.hui_rootx_plan_already
    RootPath.GRANT_SU -> R.string.hui_rootx_plan_grant
    RootPath.INSTALL_LKM -> R.string.hui_rootx_plan_lkm
    RootPath.FASTBOOT_BOOT -> R.string.hui_rootx_plan_fastboot
    RootPath.UNAVAILABLE -> R.string.hui_rootx_plan_unavailable
}

@Composable
internal fun ResultSection(result: OneClickRoot.Result, modifier: Modifier = Modifier) {
    Column(modifier) {
        HuiSectionTitle(text = stringResource(R.string.hui_rootx_section_result))
        HuiCard(
            title = stringResource(R.string.hui_rootx_section_result),
            subtitle = result.appliedPath?.name,
            variant = HuiCardVariant.Raised,
            modifier = Modifier.huiGridEntrance(3),
        ) {
            result.steps.forEachIndexed { index, step ->
                if (index > 0) HuiGroupDivider()
                HuiListRow(
                    title = stringResource(step.labelRes),
                    subtitle = stepDetail(step),
                    trailing = {
                        Text(
                            text = stringResource(statusLabel(step.status)),
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor(step.status),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun stepDetail(step: OneClickRoot.Step): String {
    val arg = step.arg ?: return stringResource(step.detailRes)
    val parts = arg.split('|')
    return if (parts.size > 1) {
        stringResource(step.detailRes, parts[0], parts[1])
    } else {
        stringResource(step.detailRes, parts[0])
    }
}

internal fun statusLabel(status: OneClickRoot.Step.Status): Int = when (status) {
    OneClickRoot.Step.Status.Ok -> R.string.hui_rootx_step_ok
    OneClickRoot.Step.Status.Skipped -> R.string.hui_rootx_step_skipped
    OneClickRoot.Step.Status.Failed -> R.string.hui_rootx_step_failed
}

@Composable
private fun statusColor(status: OneClickRoot.Step.Status): Color = when (status) {
    OneClickRoot.Step.Status.Ok -> HuiState.granted
    OneClickRoot.Step.Status.Skipped -> MaterialTheme.colorScheme.onSurfaceVariant
    OneClickRoot.Step.Status.Failed -> HuiState.denied
}

/** Action row: two buttons plus the busy spinner, all with draw-phase press feedback. */
@Composable
internal fun RootActionRow(
    busy: Boolean,
    hasResult: Boolean,
    onAcquire: () -> Unit,
    onProbe: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val acquireInteraction = remember { MutableInteractionSource() }
    val probeInteraction = remember { MutableInteractionSource() }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            enabled = !busy,
            interactionSource = acquireInteraction,
            modifier = Modifier.huiPressFeedback(acquireInteraction),
            onClick = onAcquire,
        ) {
            Text(
                stringResource(
                    if (hasResult) R.string.hui_rootx_action_recheck
                    else R.string.hui_rootx_action_acquire,
                ),
            )
        }

        Button(
            enabled = !busy,
            interactionSource = probeInteraction,
            modifier = Modifier.huiPressFeedback(probeInteraction),
            onClick = onProbe,
        ) {
            Text(stringResource(R.string.hui_rootx_action_probe))
        }

        BusyIndicator(busy)
    }
}

/** Spinner that fades in only once a probe actually takes longer than one frame. */
@Composable
internal fun BusyIndicator(visible: Boolean) {
    Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(HuiTransitions.fast()) + scaleIn(HuiTransitions.fast(), initialScale = 0.8f),
            exit = fadeOut(HuiTransitions.fast()),
        ) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        }
    }
}

/**
 * Placeholder shown while the first probe runs.
 *
 * It reuses the real card geometry, so the layout does not jump when data arrives — the whole
 * point of a skeleton is that the swap is geometry-neutral.
 */
@Composable
internal fun RootLoadingSkeleton(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
    ) {
        HuiSkeletonBlock(Modifier.fillMaxWidth().height(148.dp))
        Spacer(Modifier.height(HuiSpacing.xs))
        repeat(3) { index ->
            HuiSkeletonBlock(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .huiStaggeredEntrance(index),
            )
        }
    }
}

/** Header metric tiles, split out so the orchestrator stays a layout. */
@Composable
internal fun RootMetricTiles(report: RootProbeReport?, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
    ) {
        Box(Modifier.weight(1f)) {
            HuiStatTile(
                value = report?.androidRelease ?: "—",
                label = "Android",
                footnote = report?.securityPatch,
                accent = MaterialTheme.colorScheme.primary,
            )
        }
        Box(Modifier.weight(1f)) {
            HuiStatTile(
                value = report?.uapiVersion?.toString() ?: "—",
                label = "UAPI",
                footnote = report?.channel?.uppercase(),
                accent = HuiState.info,
            )
        }
    }
}

