package com.sukisu.hui.ui.screen.rootx

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sukisu.hui.R
import com.sukisu.hui.design.component.HuiCard
import com.sukisu.hui.design.component.HuiCardVariant
import com.sukisu.hui.design.tokens.HuiSpacing
import com.sukisu.hui.design.tokens.HuiState
import com.sukisu.hui.rootx.OneClickRoot
import com.sukisu.hui.rootx.RootSource
import com.sukisu.hui.rootx.RootSourceState
import kotlinx.coroutines.launch

/**
 * Banner shown only while a foreign manager provides root.
 *
 * It is mounted unconditionally by the home and root screens and gates itself on
 * [RootSourceState], so neither caller needs a new parameter and a SukiSU device never draws it.
 * Dismissal is per composition (a plain `remember`), which is what the requirement asks for:
 * the notice comes back on the next cold start, but not on every tab switch.
 *
 * The install action runs [OneClickRoot.switchKernel] — the kernel-install half of the existing
 * controller — and prints the step results under the buttons, because the outcome differs per
 * image: a locked boot chain ends in a failed step with the reason, an unlocked one hands the
 * flash to the host.
 */
@Composable
fun RootSourceBanner(modifier: Modifier = Modifier) {
    val source by RootSourceState.source.collectAsStateWithLifecycle()
    var dismissed by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<OneClickRoot.Result?>(null) }
    val scope = rememberCoroutineScope()

    if (dismissed || source != RootSource.OTHER_MANAGER) return

    HuiCard(
        title = stringResource(R.string.hui_rootx_source_title),
        subtitle = stringResource(R.string.hui_rootx_source_body),
        icon = Icons.Rounded.Lock,
        iconTint = HuiState.pending,
        variant = HuiCardVariant.Raised,
        modifier = modifier,
        status = {
            TextButton(onClick = { dismissed = true }) {
                Text(stringResource(R.string.hui_rootx_source_dismiss))
            }
        },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        ) {
            Button(
                enabled = !running,
                onClick = {
                    running = true
                    scope.launch {
                        result = runCatching { OneClickRoot().switchKernel() }.getOrNull()
                        running = false
                    }
                },
            ) {
                Text(stringResource(R.string.hui_rootx_source_install))
            }
            BusyIndicator(visible = running)
        }

        val executed = result
        if (executed != null) {
            Spacer(Modifier.height(HuiSpacing.s))
            executed.steps.forEach { step ->
                Text(
                    text = stringResource(step.labelRes) + " · " +
                        stringResource(statusLabel(step.status)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
