package com.sukisu.hui.ui.screen.rootx

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.sukisu.hui.R
import com.sukisu.hui.design.component.HuiCard
import com.sukisu.hui.design.component.HuiCardVariant
import com.sukisu.hui.design.component.HuiGroupDivider
import com.sukisu.hui.design.component.HuiListRow
import com.sukisu.hui.design.component.HuiPulseDot
import com.sukisu.hui.design.component.HuiSectionTitle
import com.sukisu.hui.design.component.HuiStatusPill
import com.sukisu.hui.design.component.HuiStatusTone
import com.sukisu.hui.design.tokens.HuiSpacing
import com.sukisu.hui.design.tokens.HuiState
import com.sukisu.hui.rootx.DoctorCheck
import com.sukisu.hui.rootx.DoctorFix
import com.sukisu.hui.rootx.DoctorReport
import com.sukisu.hui.rootx.DoctorSeverity
import com.sukisu.hui.rootx.RootDoctor

/**
 * Root environment doctor section.
 *
 * State is a [produceState] keyed by a refresh counter: no ViewModel, no repository, no
 * long-lived scope. The previous report stays on screen while a re-run is in flight, so the
 * card does not collapse to a skeleton on every tap.
 *
 * Colour is never the only signal: each row carries a dot, a severity word in the pill, and the
 * detail text, which is the part a screenshot or a shared report still conveys.
 */
@Composable
fun RootDoctorSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var token by remember { mutableIntStateOf(0) }
    var copied by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(true) }

    val report by produceState<DoctorReport?>(initialValue = null, key1 = token) {
        running = true
        copied = false
        value = runCatching { RootDoctor.run(context) }.getOrNull()
        running = false
    }

    val snapshot = report
    val verdict = snapshot?.verdict ?: DoctorSeverity.INFO

    Column(modifier) {
        HuiSectionTitle(text = stringResource(R.string.hui_rootx_doctor_section))
        HuiCard(
            title = if (snapshot == null) {
                stringResource(R.string.hui_rootx_doctor_running)
            } else {
                stringResource(verdictTitle(snapshot.verdict))
            },
            subtitle = if (snapshot == null) {
                stringResource(R.string.hui_rootx_doctor_running_sub)
            } else {
                stringResource(
                    R.string.hui_rootx_doctor_summary,
                    snapshot.checks.size,
                    snapshot.warnCount,
                    snapshot.failCount,
                )
            },
            icon = Icons.Rounded.BugReport,
            iconTint = severityColor(verdict),
            variant = HuiCardVariant.Raised,
            status = {
                HuiStatusPill(
                    text = if (snapshot == null) {
                        stringResource(R.string.hui_rootx_doctor_running)
                    } else {
                        stringResource(verdictTitle(snapshot.verdict))
                    },
                    tone = if (snapshot == null) HuiStatusTone.Pending else severityTone(verdict),
                )
            },
        ) {
            DoctorBody(
                report = snapshot,
                running = running,
                copied = copied,
                onRefresh = { token += 1 },
                onCopy = {
                    snapshot?.let { current -> copied = copyReport(context, current.markdown()) }
                },
                onShare = {
                    snapshot?.let { current -> shareReport(context, current.markdown()) }
                },
            )
        }
    }
}

/** Rows plus the action bar. Split out so the section itself stays a layout, not a list builder. */
@Composable
private fun DoctorBody(
    report: DoctorReport?,
    running: Boolean,
    copied: Boolean,
    onRefresh: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
) {
    if (report == null) {
        RootLoadingSkeleton(Modifier.fillMaxWidth())
    } else {
        report.checks.forEachIndexed { index, check ->
            if (index > 0) HuiGroupDivider()
            DoctorRow(check)
        }
    }

    Spacer(Modifier.height(HuiSpacing.m))
    HuiGroupDivider()
    DoctorActions(
        enabled = report != null && !running,
        onRefresh = onRefresh,
        onCopy = onCopy,
        onShare = onShare,
    )

    if (copied) {
        Spacer(Modifier.height(HuiSpacing.s))
        Text(
            text = stringResource(R.string.hui_rootx_doctor_copied),
            style = MaterialTheme.typography.labelSmall,
            color = HuiState.granted,
        )
    }
}

/** One finding: severity dot on the left, title plus detail, the suggested fix on the right. */
@Composable
private fun DoctorRow(check: DoctorCheck) {
    val fixRes = fixLabel(check.fix)
    val trailing: (@Composable () -> Unit)? = if (fixRes == null) {
        null
    } else {
        { FixLabel(fixRes) }
    }

    HuiListRow(
        title = check.title,
        subtitle = check.detail,
        leading = { HuiPulseDot(color = severityColor(check.severity)) },
        trailing = trailing,
    )
}

@Composable
private fun FixLabel(res: Int) {
    Text(
        text = stringResource(res),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun DoctorActions(
    enabled: Boolean,
    onRefresh: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
) {
    val padding = PaddingValues(horizontal = HuiSpacing.s, vertical = HuiSpacing.xs)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
    ) {
        Button(
            onClick = onRefresh,
            enabled = enabled,
            contentPadding = padding,
            modifier = Modifier.weight(1f),
        ) {
            ActionLabel(R.string.hui_rootx_doctor_action_refresh)
        }
        OutlinedButton(
            onClick = onCopy,
            enabled = enabled,
            contentPadding = padding,
            modifier = Modifier.weight(1f),
        ) {
            ActionLabel(R.string.hui_rootx_doctor_action_copy)
        }
        OutlinedButton(
            onClick = onShare,
            enabled = enabled,
            contentPadding = padding,
            modifier = Modifier.weight(1f),
        ) {
            ActionLabel(R.string.hui_rootx_doctor_action_share)
        }
    }
}

@Composable
private fun ActionLabel(res: Int) {
    Text(
        text = stringResource(res),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private fun copyReport(context: Context, text: String): Boolean {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return false
    val label = context.getString(R.string.hui_rootx_doctor_share_title)
    manager.setPrimaryClip(ClipData.newPlainText(label, text))
    return true
}

private fun shareReport(context: Context, text: String) {
    val subject = context.getString(R.string.hui_rootx_doctor_share_title)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    val chooser = Intent.createChooser(send, subject)
    if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(chooser) }
}

private fun severityColor(severity: DoctorSeverity): Color = when (severity) {
    DoctorSeverity.OK -> HuiState.granted
    DoctorSeverity.INFO -> HuiState.info
    DoctorSeverity.WARN -> HuiState.pending
    DoctorSeverity.FAIL -> HuiState.denied
}

private fun severityTone(severity: DoctorSeverity): HuiStatusTone = when (severity) {
    DoctorSeverity.OK -> HuiStatusTone.Granted
    DoctorSeverity.INFO -> HuiStatusTone.Info
    DoctorSeverity.WARN -> HuiStatusTone.Pending
    DoctorSeverity.FAIL -> HuiStatusTone.Denied
}

private fun verdictTitle(severity: DoctorSeverity): Int = when (severity) {
    DoctorSeverity.OK -> R.string.hui_rootx_doctor_verdict_ok
    DoctorSeverity.INFO -> R.string.hui_rootx_doctor_verdict_info
    DoctorSeverity.WARN -> R.string.hui_rootx_doctor_verdict_warn
    DoctorSeverity.FAIL -> R.string.hui_rootx_doctor_verdict_fail
}

private fun fixLabel(fix: DoctorFix): Int? = when (fix) {
    DoctorFix.NONE -> null
    DoctorFix.GRANT_SU -> R.string.hui_rootx_doctor_fix_grant
    DoctorFix.INSTALL_LKM -> R.string.hui_rootx_doctor_fix_lkm
    DoctorFix.REBIND_MANAGER -> R.string.hui_rootx_doctor_fix_rebind
    DoctorFix.ENABLE_ZYGISK -> R.string.hui_rootx_doctor_fix_zygisk
    DoctorFix.CLEAN_HOUSEKEEPING -> R.string.hui_rootx_doctor_fix_clean
    DoctorFix.OPEN_MODULES -> R.string.hui_rootx_doctor_fix_modules
}