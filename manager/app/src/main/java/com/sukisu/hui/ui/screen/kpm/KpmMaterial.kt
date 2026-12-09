package com.sukisu.hui.ui.screen.kpm
import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.material.icons.rounded.Extension

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.ConfigResults
import com.sukisu.hui.ui.component.material.ExpressiveScaffold
import com.sukisu.hui.ui.component.material.TonalCard
import com.sukisu.hui.ui.component.material.TopBarBackButton
import com.sukisu.hui.ui.component.material.expressiveTopAppBarColors
import com.sukisu.hui.ui.navigation3.LocalNavigator
import com.sukisu.hui.ui.theme.backgroundAwareColor
import com.sukisu.hui.ui.util.CustomTextKey
import com.sukisu.hui.ui.util.customText
import com.sukisu.hui.ui.viewmodel.KpmViewModel

@Composable
fun KpmMaterial(viewModel: KpmViewModel, actions: KpmActions, bottomInnerPadding: Dp = 0.dp) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val listState = rememberLazyListState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var expandInstallFab by remember { mutableStateOf(true) }
    val fabScrollThreshold = with(LocalDensity.current) { 100.dp.toPx() }
    val fabScrollConnection = rememberFabScrollConnection(
        listState = listState,
        threshold = fabScrollThreshold,
        onExpandChange = { expandInstallFab = it },
    )
    val fabExpanded by remember { derivedStateOf { !listState.canScrollBackward || expandInstallFab } }
    val preferences = LocalContext.current.getSharedPreferences("app_preferences", Context.MODE_PRIVATE)
    var noticeClosed by remember { mutableStateOf(preferences.getBoolean("is_notice_closed", false)) }
    val modules = remember(state.moduleList, state.searchQuery) { state.visibleModules }

    ExpressiveScaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(customText(CustomTextKey.EXTENSION_KPM)) },
                navigationIcon = {
                    TopBarBackButton(onClick = { navigator.pop() })
                },
                actions = {
                    IconButton(onClick = actions.onRefresh, enabled = !state.isRefreshing && !state.isBusy) {
                        Icon(Icons.Rounded.Refresh, stringResource(R.string.refresh))
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = expressiveTopAppBarColors()
            )
        },
        floatingActionButton = {
            KpmInstallFab(
                busy = state.isBusy,
                expanded = fabExpanded,
                bottomInnerPadding = bottomInnerPadding,
                onClick = { if (!state.isBusy) actions.onRequestInstall() },
            )
        },
        contentWindowInsets = WindowInsets.systemBars.add(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal)
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = actions.onRefresh,
            modifier = Modifier.fillMaxSize().padding(padding)
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().nestedScroll(fabScrollConnection),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomInnerPadding + 104.dp),
                verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap)
            ) {
                item(key = "overview") {
                    KpmOverviewCard(state)
                }
                item(key = "search") {
                    KpmSearchField(state, actions)
                }
                if (state.isBusy) item(key = "busy") {
                    KpmWorkingRow()
                }
                if (state.operationResults.isNotEmpty()) item(key = "results") {
                    TonalCard { ConfigResults(state.operationResults) }
                }
                state.error?.let { error ->
                    item(key = "error") {
                        KpmErrorCard(
                            message = error,
                            retryEnabled = !state.isRefreshing && !state.isBusy,
                            onRetry = actions.onRefresh,
                        )
                    }
                }
                if (!noticeClosed) item(key = "notice") {
                    KpmNoticeCard(
                        onClose = {
                            noticeClosed = true
                            preferences.edit { putBoolean("is_notice_closed", true) }
                        }
                    )
                }
                if (modules.isEmpty()) item(key = "empty") {
                    KpmEmptyState(state, actions)
                }
                items(modules, key = { "module:${it.id}" }, contentType = { "module" }) { module ->
                    KpmMaterialModule(module, state.isBusy, actions, Modifier.animateItem())
                }
            }
        }
    }
    KpmMaterialDialogs(state, actions)
}

@Composable
private fun KpmMaterialModule(module: KpmViewModel.ModuleInfo, busy: Boolean, actions: KpmActions, modifier: Modifier) {
    TonalCard(modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap)) {
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Icon(Icons.Rounded.Extension, null, Modifier.padding(12.dp).size(24.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    Text(module.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    val metadata = listOf(module.version, module.author).filter { it.isNotBlank() }.joinToString(" · ")
                    if (metadata.isNotBlank()) Text(metadata, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (module.description.isNotBlank()) Text(module.description, maxLines = 4, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (module.args.isNotBlank()) Surface(
                shape = MaterialTheme.shapes.medium,
                color = backgroundAwareColor(MaterialTheme.colorScheme.surfaceContainer),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    Text(stringResource(R.string.kpm_args), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(module.args, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            // A flow layout keeps translated actions usable with large fonts and narrow windows.
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s), verticalArrangement = Arrangement.spacedBy(HuiSpacing.s)) {
                if (module.hasAction) FilledTonalButton(onClick = { actions.onShowInputDialog(module.id) }, enabled = !busy) {
                    Icon(Icons.Rounded.Terminal, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.kpm_control))
                }
                OutlinedButton(onClick = { actions.onRequestUninstall(module.id) }, enabled = !busy,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.kpm_uninstall))
                }
            }
        }
    }
}

@Composable
private fun KpmMaterialDialogs(state: KpmUiState, actions: KpmActions) {
    if (state.showInstallModeDialog) AlertDialog(
        onDismissRequest = actions.onDismissInstallDialog,
        icon = { Icon(Icons.Rounded.Extension, null) },
        title = { Text(stringResource(R.string.kpm_install_mode)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap)) {
                Text(state.tempModuleName.orEmpty(), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.kpm_load_description))
                FilledTonalButton(onClick = { actions.onConfirmInstall(false) }, enabled = !state.isBusy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.kpm_install_mode_load))
                }
                Text(stringResource(R.string.kpm_embed_description))
                Button(onClick = { actions.onConfirmInstall(true) }, enabled = !state.isBusy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.kpm_install_mode_embed))
                }
                if (state.isBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = actions.onDismissInstallDialog, enabled = !state.isBusy) { Text(stringResource(R.string.cancel)) } }
    )
    val input = state.inputDialogState
    if (input.visible) {
        // Keep IME composition local; commit to the ViewModel only when executing.
        var args by rememberSaveable(input.moduleId) { mutableStateOf(input.args) }
        AlertDialog(
            onDismissRequest = actions.onHideInputDialog,
            title = { Text(stringResource(R.string.kpm_control)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap)) {
                    Text(input.moduleId.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(value = args, onValueChange = { args = it }, enabled = !state.isBusy,
                        label = { Text(stringResource(R.string.kpm_args)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    if (state.isBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(enabled = !state.isBusy, onClick = { actions.onInputArgsChange(args); actions.onExecuteControl() }) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = { TextButton(onClick = actions.onHideInputDialog, enabled = !state.isBusy) { Text(stringResource(R.string.cancel)) } }
        )
    }
}
