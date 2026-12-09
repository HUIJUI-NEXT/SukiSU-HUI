package com.sukisu.hui.ui.screen.harden

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.design.component.HuiCard
import com.sukisu.hui.design.component.HuiCardVariant
import com.sukisu.hui.design.component.HuiMeter
import com.sukisu.hui.design.tokens.HuiRadius
import com.sukisu.hui.design.tokens.HuiSpacing
import com.sukisu.hui.ui.navigation3.LocalNavigator
import com.sukisu.hui.ui.navigation3.Route
import kotlinx.coroutines.launch

/**
 * One page that answers a single question: which parts of the hiding surface are
 * actually on in this kernel right now.
 *
 * It does not re-implement anything. Paths, mounts, flags and spoof live in the
 * SusFS page; the boot patch lives in Kernel modules. This screen reads the kernel
 * state, offers a one-tap preset, and sends the user to the page that owns whichever
 * part still needs a decision.
 */
@Composable
fun HiddenSurfaceScreen(bottomInnerPadding: Dp = 0.dp) {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf(HardenStatus()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        status = HardenRepository.load()
        loading = false
    }

    val accent = MaterialTheme.colorScheme.primary

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = HuiSpacing.page,
            end = HuiSpacing.page,
            top = HuiSpacing.s,
            bottom = bottomInnerPadding + HuiSpacing.xxl,
        ),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
    ) {
        item {
            HardenSummaryCard(
                status = status,
                enabled = !loading && !busy,
                onReload = {
                    loading = true
                    scope.launch {
                        status = HardenRepository.load()
                        loading = false
                    }
                },
            )
        }

        HardenRows(status)
        item {
            HardenActions(
                status = status,
                busy = busy || loading,
                onApply = {
                    busy = true
                    scope.launch {
                        status = HardenRepository.enableRecommended(context)
                        busy = false
                    }
                },
                onOpenSusfs = { navigator.push(Route.SuSFS("features")) },
                onOpenKpm = { navigator.push(Route.Kpm) },
                onOpenLsposed = { navigator.push(Route.Lsposed) },
                onDetect = { navigator.push(Route.EnvironmentDetect) },
            )
        }
    }
}

private fun LazyListScope.HardenRows(status: HardenStatus) {
    item {
        HardenRow(
            title = stringResource(R.string.hui_harden_paths),
            value = status.susPaths.toString(),
            ok = status.susPaths > 0,
        )
    }
    item {
        HardenRow(
            title = stringResource(R.string.hui_harden_mounts),
            value = "",
            ok = status.hideMounts,
        )
    }
    item {
        HardenRow(
            title = stringResource(R.string.hui_harden_flags),
            value = "",
            ok = status.hideBl && status.avcSpoof && status.cleanupResidue,
        )
    }
    item {
        HardenRow(
            title = stringResource(R.string.hui_harden_spoof),
            value = "",
            ok = status.unameSpoofed,
        )
    }
    item {
        HardenRow(
            title = stringResource(R.string.hui_harden_boot_patch),
            value = status.kernelVersion,
            ok = status.bootHidden,
        )
    }
}

@Composable
private fun HardenSummaryCard(status: HardenStatus, enabled: Boolean, onReload: () -> Unit) {
    HuiCard(
        title = stringResource(R.string.hui_harden_title),
        subtitle = status.error ?: stringResource(R.string.hui_harden_summary),
        icon = Icons.Rounded.Security,
        iconTint = MaterialTheme.colorScheme.primary,
        variant = HuiCardVariant.Raised,
        onClick = { if (enabled) onReload() },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${status.done} / ${status.total}",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (status.susfsSupported) {
                    "SuSFS ${status.susfsVersion}".trim()
                } else {
                    stringResource(R.string.hui_harden_no_susfs)
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(HuiSpacing.s))
        HuiMeter(fraction = status.fraction, accent = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun HardenActions(
    status: HardenStatus,
    busy: Boolean,
    onApply: () -> Unit,
    onOpenSusfs: () -> Unit,
    onOpenKpm: () -> Unit,
    onOpenLsposed: () -> Unit,
    onDetect: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = HuiSpacing.xs),
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
    ) {
        TextButton(enabled = !busy && status.susfsSupported, onClick = onApply) {
            Text(stringResource(R.string.hui_harden_apply))
        }
        TextButton(onClick = onOpenSusfs) {
            Text(stringResource(R.string.hui_harden_open_susfs))
        }
        TextButton(enabled = status.susfsSupported, onClick = onOpenKpm) {
            Text(stringResource(R.string.hui_harden_open_kpm))
        }
        TextButton(onClick = onOpenLsposed) { Text("LSPosed") }
        TextButton(onClick = onDetect) { Text("自检") }
    }
}

/** A single read-only line: name, the raw value it reports, and its state. */
@Composable
private fun HardenRow(title: String, value: String, ok: Boolean) {
    val accent = if (ok) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(HuiRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = HuiSpacing.l, vertical = HuiSpacing.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        ) {
            Box(
                Modifier
                    .size(HuiSpacing.s)
                    .clip(CircleShape)
                    .background(accent),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (value.isNotBlank()) {
                    Text(
                        text = value,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = stringResource(if (ok) R.string.hui_harden_state_on else R.string.hui_harden_state_off),
                style = MaterialTheme.typography.labelMedium,
                color = if (ok) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
