package com.sukisu.hui.ui.screen.hotops

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.design.component.HuiGroupCard
import com.sukisu.hui.design.component.HuiGroupDivider
import com.sukisu.hui.design.component.HuiListRow
import com.sukisu.hui.design.component.HuiSectionTitle
import com.sukisu.hui.design.component.HuiStatusPill
import com.sukisu.hui.design.component.HuiStatusTone
import com.sukisu.hui.design.motion.huiCoordinated
import com.sukisu.hui.design.motion.huiPressFeedback
import com.sukisu.hui.design.tokens.HuiSpacing
import com.sukisu.hui.hotops.ChangeKind
import com.sukisu.hui.hotops.HotModuleInstaller
import com.sukisu.hui.hotops.ModuleLevelDetector
import com.sukisu.hui.hotops.RebootLevel
import com.sukisu.hui.hotops.RebootPolicy

/** Section bodies for the hot-ops screen; layout order lives in [HotOpsScreen]. */

@Composable
internal fun InstallSection(
    busy: Boolean,
    onPick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(modifier) {
        HuiSectionTitle(text = stringResource(R.string.hui_hotops_section_install))
        HuiGroupCard {
            HuiListRow(
                title = stringResource(R.string.hui_hotops_install_title),
                subtitle = stringResource(R.string.hui_hotops_install_sub),
            )
            HuiGroupDivider()
            Button(
                enabled = !busy,
                interactionSource = interaction,
                modifier = Modifier
                    .fillMaxWidth()
                    .huiPressFeedback(interaction),
                onClick = onPick,
            ) {
                Text(stringResource(R.string.hui_hotops_pick))
            }
        }
    }
}

@Composable
internal fun AnalysisSection(
    analysis: ModuleLevelDetector.Analysis,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        HuiSectionTitle(text = stringResource(R.string.hui_hotops_section_analysis))
        HuiGroupCard {
            HuiListRow(
                title = analysis.name,
                subtitle = "${analysis.id} · ${analysis.version}",
                trailing = { LevelPill(analysis.rebootLevel) },
            )
            analysis.reasons.forEach {
                HuiGroupDivider()
                HuiListRow(title = it)
            }
        }
    }
}

@Composable
internal fun InstallResultSection(
    outcome: HotModuleInstaller.Outcome,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        HuiSectionTitle(text = stringResource(R.string.hui_hotops_section_result))
        HuiGroupCard {
            outcome.steps.forEachIndexed { index, step ->
                if (index > 0) HuiGroupDivider()
                HuiListRow(
                    title = step.label,
                    subtitle = step.detail,
                    trailing = {
                        Text(step.status.name, style = MaterialTheme.typography.labelSmall)
                    },
                )
            }
            HuiGroupDivider()
            HuiListRow(
                title = stringResource(R.string.hui_hotops_applied_now),
                subtitle = if (outcome.appliedNow) {
                    stringResource(R.string.hui_hotops_applied_yes)
                } else {
                    stringResource(R.string.hui_hotops_applied_no, outcome.needsLevel.name)
                },
            )
        }
    }
}

/**
 * The four restart levels as a 2×2 grid rather than a list.
 *
 * Four items in a row of two reads as "pick one of four equivalent options"; a vertical list of
 * four rows reads as a settings page, which this is not.
 */
@Composable
internal fun RebootSection(
    busy: Boolean,
    onRestart: (RebootLevel) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        HuiSectionTitle(text = stringResource(R.string.hui_hotops_section_reboot))
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier
                .fillMaxWidth()
                // A grid inside a LazyColumn needs a bounded height; two rows of ~148dp tiles.
                .height(148.dp * 2 + HuiSpacing.cardGap),
            horizontalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
            userScrollEnabled = false,
        ) {
            RebootLevel.entries.forEach { level ->
                item(key = level.name) {
                    RebootTile(level = level, busy = busy, onRestart = onRestart)
                }
            }
        }
    }
}

@Composable
private fun RebootTile(
    level: RebootLevel,
    busy: Boolean,
    onRestart: (RebootLevel) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    // One transition drives scale, alpha and lift together while the call is in flight, so the
    // tile reads as a single busy object rather than three properties drifting apart.
    HuiGroupCard(modifier = Modifier.huiCoordinated(active = busy)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(HuiSpacing.m),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
        ) {
            Text(
                text = stringResource(rebootLabel(level)),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(rebootSubtitle(level)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                enabled = !busy,
                interactionSource = interaction,
                modifier = Modifier
                    .fillMaxWidth()
                    .huiPressFeedback(interaction),
                onClick = { onRestart(level) },
            ) {
                Text("L${level.rank}")
            }
        }
    }
}

@Composable
internal fun MatrixSection(modifier: Modifier = Modifier) {
    Column(modifier) {
        HuiSectionTitle(text = stringResource(R.string.hui_hotops_section_matrix))
        HuiGroupCard {
            ChangeKind.entries.forEachIndexed { index, kind ->
                if (index > 0) HuiGroupDivider()
                HuiListRow(
                    title = kind.name,
                    subtitle = stringResource(R.string.hui_hotops_matrix_line),
                    trailing = {
                        Text(
                            text = "L${RebootPolicy.minimalLevel(kind).rank}",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                )
            }
        }
    }
}

@Composable
internal fun DispatchSection(message: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        HuiGroupCard {
            HuiListRow(
                title = stringResource(R.string.hui_hotops_last_dispatch),
                subtitle = message,
            )
        }
    }
}

@Composable
private fun LevelPill(level: RebootLevel) {
    HuiStatusPill(
        text = level.name,
        tone = when (level) {
            RebootLevel.App -> HuiStatusTone.Granted
            RebootLevel.Framework -> HuiStatusTone.Pending
            else -> HuiStatusTone.Denied
        },
    )
}

internal fun rebootLabel(level: RebootLevel): Int = when (level) {
    RebootLevel.App -> R.string.hui_hotops_level_app
    RebootLevel.SystemUi -> R.string.hui_hotops_level_ui
    RebootLevel.Framework -> R.string.hui_hotops_level_framework
    RebootLevel.Full -> R.string.hui_hotops_level_full
}

internal fun rebootSubtitle(level: RebootLevel): Int = when (level) {
    RebootLevel.App -> R.string.hui_hotops_level_app_sub
    RebootLevel.SystemUi -> R.string.hui_hotops_level_ui_sub
    RebootLevel.Framework -> R.string.hui_hotops_level_framework_sub
    RebootLevel.Full -> R.string.hui_hotops_level_full_sub
}
