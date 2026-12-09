package com.sukisu.hui.ui.screen.kpm

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.material.TonalCard

/** Section bodies for [KpmMaterial]; composition order lives in the screen file. */

/** Collapses the install FAB once the list has been dragged past [threshold]. */
@Composable
internal fun rememberFabScrollConnection(
    listState: LazyListState,
    threshold: Float,
    onExpandChange: (Boolean) -> Unit
): NestedScrollConnection {
    val expand = rememberUpdatedState(onExpandChange)
    return remember(listState, threshold) {
        object : NestedScrollConnection {
            private var scrollDistance = 0f

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!listState.canScrollBackward) {
                    expand.value(true)
                    scrollDistance = 0f
                } else if (consumed.y != 0f) {
                    // Keep the current size when scrolling stops; ignore small direction changes.
                    val delta = -consumed.y
                    if ((delta > 0 && scrollDistance < 0) || (delta < 0 && scrollDistance > 0)) {
                        scrollDistance = 0f
                    }
                    scrollDistance = (scrollDistance + delta).coerceIn(-threshold, threshold)
                    if (scrollDistance >= threshold) {
                        expand.value(false)
                        scrollDistance = 0f
                    } else if (scrollDistance <= -threshold) {
                        expand.value(true)
                        scrollDistance = 0f
                    }
                }
                // Observe list movement without consuming it or interfering with the app bar.
                return Offset.Zero
            }
        }
    }
}

@Composable
internal fun KpmInstallFab(
    busy: Boolean,
    expanded: Boolean,
    bottomInnerPadding: Dp,
    onClick: () -> Unit
) {
    SmallExtendedFloatingActionButton(
        onClick = onClick,
        modifier = Modifier.padding(bottom = bottomInnerPadding)
            .semantics { if (busy) disabled() },
        expanded = expanded,
        icon = { Icon(Icons.Rounded.Add, stringResource(R.string.kpm_install_mode)) },
        text = { Text(stringResource(R.string.kpm_install_mode)) },
        containerColor = if (busy) MaterialTheme.colorScheme.surfaceContainerHighest
            else MaterialTheme.colorScheme.primaryContainer,
        contentColor = if (busy) MaterialTheme.colorScheme.onSurfaceVariant
            else MaterialTheme.colorScheme.onPrimaryContainer
    )
}

@Composable
internal fun KpmOverviewCard(state: KpmUiState) {
    TonalCard(containerColor = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.extraLarge) {
        Row(Modifier.fillMaxWidth().padding(24.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primary) {
                Icon(Icons.Rounded.Extension, null, Modifier.padding(16.dp).size(28.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                Text(stringResource(R.string.kpm_modules_title), style = MaterialTheme.typography.titleLarge)
                Text(if (state.hasLoaded) stringResource(R.string.kpm_loaded_count, state.moduleList.size)
                    else stringResource(R.string.kpm_overview_description), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
internal fun KpmSearchField(state: KpmUiState, actions: KpmActions) {
    OutlinedTextField(
        value = state.searchQuery, onValueChange = actions.onSearchTextChange,
        modifier = Modifier.fillMaxWidth(), singleLine = true,
        shape = MaterialTheme.shapes.extraLarge,
        label = { Text(stringResource(R.string.kpm_search)) },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = {
            if (state.searchQuery.isNotEmpty()) IconButton(onClick = { actions.onSearchTextChange("") }) {
                Icon(Icons.Rounded.Close, stringResource(R.string.kpm_clear_search))
            }
        }
    )
}

@Composable
internal fun KpmWorkingRow() {
    Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.s)) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(stringResource(R.string.kpm_working), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun KpmErrorCard(
    message: Throwable,
    retryEnabled: Boolean,
    onRetry: () -> Unit
) {
    TonalCard(containerColor = MaterialTheme.colorScheme.errorContainer) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(HuiSpacing.s)) {
            Text(stringResource(R.string.kpm_refresh_failed), style = MaterialTheme.typography.titleMedium)
            Text(message.localizedMessage.orEmpty(), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onRetry, enabled = retryEnabled) {
                Text(stringResource(R.string.kpm_retry))
            }
        }
    }
}

@Composable
internal fun KpmNoticeCard(onClose: () -> Unit) {
    TonalCard {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap)) {
            Icon(Icons.Rounded.Info, null, tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.kernel_module_notice), Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, stringResource(R.string.close_notice)) }
        }
    }
}

@Composable
internal fun KpmEmptyState(state: KpmUiState, actions: KpmActions) {
    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(HuiSpacing.l)) {
        if (!state.hasLoaded && state.error == null) {
            LoadingIndicator()
            Text(stringResource(R.string.refresh_refresh))
        } else if (state.error == null || state.hasLoaded) {
            Icon(if (state.searchQuery.isBlank()) Icons.Rounded.Extension else Icons.Rounded.SearchOff, null,
                Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(if (state.searchQuery.isBlank()) R.string.kpm_empty else R.string.kpm_search_empty),
                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
            if (state.searchQuery.isNotBlank()) {
                FilledTonalButton(onClick = { actions.onSearchTextChange("") }) {
                    Text(stringResource(R.string.kpm_clear_search))
                }
            }
        }
    }
}
