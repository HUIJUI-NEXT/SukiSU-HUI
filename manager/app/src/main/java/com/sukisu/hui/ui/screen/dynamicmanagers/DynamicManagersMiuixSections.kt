package com.sukisu.hui.ui.screen.dynamicmanagers

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.AppIconImage
import com.sukisu.hui.ui.component.miuix.AppCard
import com.sukisu.hui.ui.theme.backgroundAwareColor
import com.sukisu.hui.ui.theme.isInDarkTheme
import com.sukisu.hui.ui.util.DynamicManagerState
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

/**
 * Extracted sections of the Miuix dynamic-manager screen.
 *
 * The add-manager dialog and its candidate row live here; the screen file keeps the scaffold and
 * the list shell. Cut points mirror `DynamicManagersMaterialSections`.
 */

/** Dialog-based app search used to authorize a new dynamic manager. */
@Composable
internal fun DynamicManagerAddSearchMiuix(
    state: DynamicManagerState?,
    apps: List<InstalledApp>,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    searchFocusRequester: FocusRequester,
    busy: Boolean,
    error: String?,
    actions: DynamicManagersActions,
    onDismiss: () -> Unit,
) {
    val entries = state?.entries.orEmpty()
    val availableApps = apps.filterNot { app -> entries.any { it.packageName == app.packageName } }
    val query = searchQuery.trim()
    val filteredApps = if (query.isEmpty()) availableApps else availableApps.filter { app ->
        app.uid.toString().contains(query, ignoreCase = true) ||
                app.packageName.contains(query, ignoreCase = true) ||
                app.label.contains(query, ignoreCase = true)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        LaunchedEffect(Unit) { searchFocusRequester.requestFocus() }
        AppCard(
            modifier = Modifier.fillMaxSize(),
            insideMargin = PaddingValues(0.dp),
            colors = CardDefaults.defaultColors(
                color = colorScheme.surface,
                contentColor = colorScheme.onSurface,
            ),
            onClick = null,
        ) {
            Column(modifier = Modifier.fillMaxSize().imePadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            tint = colorScheme.onSurface,
                            contentDescription = null,
                        )
                    }
                    TextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        label = stringResource(R.string.search_apps),
                        useLabelAsPlaceholder = true,
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(searchFocusRequester),
                        colors = TextFieldDefaults.textFieldColors(
                            backgroundColor = backgroundAwareColor(colorScheme.secondaryContainer),
                        ),
                    )
                }
                if (busy && apps.isEmpty()) {
                    top.yukonga.miuix.kmp.basic.LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                error?.let {
                    Text(
                        text = it,
                        fontSize = 12.sp,
                        color = colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
                ) {
                    items(
                        items = filteredApps,
                        key = { "search_app_${it.packageName}" },
                        contentType = { "app" },
                    ) { app ->
                        AppCandidateCard(
                            app = app,
                            onAdd = {
                                onDismiss()
                                actions.onAdd(app)
                            },
                        )
                    }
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
    val secondaryContainer = colorScheme.secondaryContainer.copy(alpha = 0.8f)
    val actionIconTint = colorScheme.onSurface.copy(alpha = if (isInDarkTheme()) 0.7f else 0.9f)

    AppCard(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
        insideMargin = PaddingValues(0.dp),
        onClick = null,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIconImage(Modifier.size(48.dp), app.packageInfo, app.label)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp, end = 4.dp)
            ) {
                Text(
                    text = app.label,
                    fontSize = 17.sp,
                    fontWeight = FontWeight(550),
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = app.packageName,
                    fontSize = 12.sp,
                    fontWeight = FontWeight(550),
                    color = colorScheme.onSurfaceVariantSummary,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Row(
                modifier = Modifier
                    .heightIn(min = 35.dp)
                    .widthIn(min = 35.dp)
                    .clip(CircleShape)
                    .background(secondaryContainer)
                    .clickable(onClick = onAdd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    modifier = Modifier.size(24.dp),
                    imageVector = Icons.Rounded.Add,
                    tint = actionIconTint,
                    contentDescription = stringResource(R.string.dynamic_manager_authorize, app.label),
                )
            }
        }
    }
}
