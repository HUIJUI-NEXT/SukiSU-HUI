package com.sukisu.hui.ui.screen.themestore

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import com.sukisu.hui.R
import com.sukisu.hui.data.repository.ThemeStoreHistoryEntry
import com.sukisu.hui.data.repository.ThemeStoreHistoryKind
import com.sukisu.hui.ui.component.material.ExpressiveScaffold
import com.sukisu.hui.ui.component.material.ExpressiveTabRow

@Composable
internal fun ThemeStoreHistoryScreen(
    viewedHistory: List<ThemeStoreHistoryEntry>,
    downloadedHistory: List<ThemeStoreHistoryEntry>,
    sources: List<ThemeStoreSource>,
    loading: Boolean,
    error: String?,
    loginRequired: Boolean,
    onBack: () -> Unit,
    onOpen: (ThemeStoreHistoryEntry) -> Unit,
    onClear: (ThemeStoreHistoryKind) -> Unit,
    onDelete: (ThemeStoreHistoryKind, Set<String>) -> Unit,
    onLogin: () -> Unit,
    onRefresh: () -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable(
        stateSaver = listSaver(
            save = { it.toList() },
            restore = { it.toSet() },
        ),
    ) { mutableStateOf(emptySet<String>()) }
    var confirmClear by remember { mutableStateOf(false) }
    val kind = if (tab == 0) ThemeStoreHistoryKind.VIEWED else ThemeStoreHistoryKind.DOWNLOADED
    val current = if (tab == 0) viewedHistory else downloadedHistory
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    LaunchedEffect(tab) {
        selecting = false
        selected = emptySet()
    }
    LaunchedEffect(current) {
        val available = current.map { it.key }.toSet()
        if (!available.containsAll(selected)) selected = selected.intersect(available)
    }

    ExpressiveScaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            HistoryTopBar(
                selecting = selecting,
                loading = loading,
                loginRequired = loginRequired,
                hasEntries = current.isNotEmpty(),
                onBack = onBack,
                onRefresh = onRefresh,
                onToggleSelection = {
                    selecting = !selecting
                    if (!selecting) selected = emptySet()
                },
                onClearRequest = { confirmClear = true },
                scrollBehavior = scrollBehavior,
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
        ),
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            ExpressiveTabRow(
                selectedTabIndex = tab,
                tabs = listOf(
                    stringResource(R.string.theme_store_history_viewed),
                    stringResource(R.string.theme_store_history_downloaded),
                ),
                onTabClick = { tab = it },
            )
            if (selecting && !loginRequired) {
                HistorySelectionBar(
                    allSelected = current.isNotEmpty() && selected.size == current.size,
                    selectedCount = selected.size,
                    onToggleAll = {
                        selected = if (selected.size == current.size) {
                            emptySet()
                        } else {
                            current.map { it.key }.toSet()
                        }
                    },
                    onDeleteSelected = {
                        onDelete(kind, selected)
                        selected = emptySet()
                        selecting = false
                    },
                )
            }
            HistoryBody(
                loginRequired = loginRequired,
                loading = loading,
                current = current,
                error = error,
                kind = kind,
                selecting = selecting,
                selected = selected,
                sources = sources,
                onLogin = onLogin,
                onOpen = onOpen,
                onToggleEntry = { key ->
                    selected = if (key in selected) selected - key else selected + key
                },
            )
        }
    }

    if (confirmClear) {
        HistoryClearDialog(
            kind = kind,
            onConfirm = {
                confirmClear = false
                onClear(kind)
                selected = emptySet()
                selecting = false
            },
            onDismiss = { confirmClear = false },
        )
    }
}
