package com.sukisu.hui.ui.screen.dynamicmanagers

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExpandedFullScreenContainedSearchBar
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberContainedSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.AppIconImage
import com.sukisu.hui.ui.component.material.TonalCard
import com.sukisu.hui.ui.util.DynamicManagerState
import kotlinx.coroutines.flow.drop
import top.yukonga.miuix.kmp.nav.gesture.WindowNavigationEventBridge

/**
 * Extracted sections of the Material dynamic-manager screen.
 *
 * The add-manager search overlay and its candidate row live here; the screen file keeps the
 * scaffold and the list shell. Cut points follow `RootSections` / `HotOpSections`.
 */

/** Full-screen app search used to authorize a new dynamic manager. */
@Composable
internal fun DynamicManagerAddSearchMaterial(
    state: DynamicManagerState?,
    apps: List<InstalledApp>,
    busy: Boolean,
    error: String?,
    actions: DynamicManagersActions,
    onDismiss: () -> Unit,
) {
    val searchState = rememberContainedSearchBarState()
    val textFieldState = rememberTextFieldState()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val closeSearch: () -> Unit = {
        keyboardController?.hide()
        focusManager.clearFocus()
        onDismiss()
    }

    LaunchedEffect(searchState) {
        searchState.animateToExpanded()
    }
    LaunchedEffect(searchState) {
        snapshotFlow { searchState.currentValue }
            .drop(1)
            .collect { value ->
                if (value == SearchBarValue.Collapsed) closeSearch()
            }
    }
    BackHandler { closeSearch() }

    val entries = state?.entries.orEmpty()
    val query = textFieldState.text.toString().trim()
    val filteredApps = apps.filter { app ->
        entries.none { it.packageName == app.packageName } &&
                (query.isEmpty() ||
                        app.uid.toString().contains(query) ||
                        app.packageName.contains(query, ignoreCase = true) ||
                        app.label.contains(query, ignoreCase = true))
    }

    ExpandedFullScreenContainedSearchBar(
        state = searchState,
        inputField = {
            SearchBarDefaults.InputField(
                textFieldState = textFieldState,
                searchBarState = searchState,
                onSearch = {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                },
                placeholder = { Text(stringResource(R.string.search_apps)) },
                leadingIcon = {
                    IconButton(onClick = closeSearch) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                    }
                },
                trailingIcon = {
                    if (textFieldState.text.isNotEmpty()) {
                        IconButton(onClick = { textFieldState.setTextAndPlaceCursorAtEnd("") }) {
                            Icon(Icons.Outlined.Close, stringResource(android.R.string.cancel))
                        }
                    }
                },
            )
        },
    ) {
        WindowNavigationEventBridge()
        Column(modifier = Modifier.fillMaxSize()) {
            if (busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            error?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
            ) {
                items(
                    filteredApps,
                    key = { it.packageName },
                    contentType = { "app" },
                ) { app ->
                    AppCandidateCard(
                        app = app,
                        onAdd = {
                            closeSearch()
                            actions.onAdd(app)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AppCandidateCard(
    app: InstalledApp,
    onAdd: () -> Unit,
) {
    TonalCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = { },
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIconImage(Modifier.size(48.dp), app.packageInfo, app.label)

            Spacer(modifier = Modifier.width(14.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = app.label,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = app.packageName,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            FilledTonalButton(
                onClick = onAdd,
                modifier = Modifier.defaultMinSize(52.dp, 32.dp),
                contentPadding = ButtonDefaults.TextButtonContentPadding,
            ) {
                Icon(
                    modifier = Modifier.size(20.dp),
                    imageVector = Icons.Outlined.Add,
                    contentDescription = stringResource(R.string.dynamic_manager_authorize, app.label),
                )
            }
        }
    }
}
