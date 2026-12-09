package com.sukisu.hui.ui.screen.themestore

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.material.TopBarBackButton

/**
 * Sections of the "my content" screen: the scaffold shell, the three list sections and the two
 * confirmation dialogs. Filtering and selection state stay in [ThemeStoreSubmissionsScreen], which
 * keeps the section functions pure renderers of what they are handed.
 */

@Composable
internal fun SubmissionsTopBar(
    accountCount: Int,
    refreshing: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
) {
    val container = MaterialTheme.colorScheme.surface
    TopAppBar(
        navigationIcon = { TopBarBackButton(onClick = onBack) },
        title = { Text(stringResource(R.string.theme_store_my_content_title)) },
        subtitle = {
            Text(
                text = stringResource(
                    R.string.theme_store_connected_sources,
                    accountCount,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        actions = {
            IconButton(
                onClick = onRefresh,
                enabled = accountCount > 0 && !refreshing,
                colors = themeStoreTopBarIconColors(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.theme_store_upload_refresh),
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = container,
            scrolledContainerColor = container,
        ),
        windowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
        ),
    )
}

@Composable
internal fun SubmissionSectionFooter(error: String?) {
    if (error != null) {
        ThemeStoreInlineNotice(
            text = error,
            isError = true,
        )
    }
}

/** The theme search field; only shown when there is at least one editable theme. */
@Composable
internal fun SubmissionThemeSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = MaterialTheme.shapes.large,
        label = {
            Text(stringResource(R.string.theme_store_my_themes_search))
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(
                            R.string.theme_store_clear_search,
                        ),
                    )
                }
            }
        },
    )
}

/** Loading spinner plus hint used by the theme and submission lists. */
@Composable
internal fun SubmissionRowLoading() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularWavyProgressIndicator(
            modifier = Modifier.size(18.dp),
            stroke = Stroke(width = 2f),
        )
        Spacer(Modifier.width(8.dp))
        SubmissionHint(
            stringResource(R.string.theme_store_upload_submissions_loading),
        )
    }
}

@Composable
internal fun SubmissionListDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
    )
}

@Composable
internal fun EditableThemesSectionContent(
    loading: Boolean,
    editableThemes: List<UserTheme>,
    filteredThemes: List<UserTheme>,
    query: String,
    onQueryChange: (String) -> Unit,
    onEditTheme: (UserTheme) -> Unit,
) {
    if (editableThemes.isNotEmpty()) {
        SubmissionThemeSearchField(
            query = query,
            onQueryChange = onQueryChange,
        )
    }
    when {
        loading && editableThemes.isEmpty() -> SubmissionRowLoading()

        editableThemes.isEmpty() -> SubmissionHint(
            stringResource(R.string.theme_store_my_themes_empty),
        )

        filteredThemes.isEmpty() -> SubmissionHint(
            stringResource(R.string.theme_store_my_themes_no_match),
        )

        else -> filteredThemes.forEachIndexed { index, theme ->
            EditableThemeRow(
                theme = theme,
                onEdit = { onEditTheme(theme) },
            )
            if (index != filteredThemes.lastIndex) {
                SubmissionListDivider()
            }
        }
    }
}

@Composable
internal fun EditableThemesSection(
    loading: Boolean,
    editableThemes: List<UserTheme>,
    filteredThemes: List<UserTheme>,
    query: String,
    onQueryChange: (String) -> Unit,
    onEditTheme: (UserTheme) -> Unit,
) {
    ThemeStoreSectionCard(
        title = stringResource(R.string.theme_store_my_themes_title),
        icon = Icons.Rounded.Palette,
    ) {
        EditableThemesSectionContent(
            loading = loading,
            editableThemes = editableThemes,
            filteredThemes = filteredThemes,
            query = query,
            onQueryChange = onQueryChange,
            onEditTheme = onEditTheme,
        )
    }
}

@Composable
internal fun RecentSubmissionsSection(
    loading: Boolean,
    submissions: List<UserSubmission>,
    error: String?,
    withdrawError: String?,
    withdrawingKey: String?,
    onWithdrawRequest: (UserSubmission) -> Unit,
) {
    val recentSubmissions = remember(submissions) { submissions.latestUserSubmissions() }
    ThemeStoreSectionCard(
        title = stringResource(R.string.theme_store_upload_submissions_recent),
        icon = Icons.Rounded.History,
    ) {
        when {
            loading && submissions.isEmpty() -> SubmissionRowLoading()

            !error.isNullOrBlank() && submissions.isEmpty() ->
                ThemeStoreInlineNotice(
                    text = error,
                    isError = true,
                )

            submissions.isEmpty() -> SubmissionHint(
                stringResource(R.string.theme_store_upload_submissions_empty),
            )

            else -> recentSubmissions.forEachIndexed { index, submission ->
                SubmissionRow(
                    submission = submission,
                    withdrawing = withdrawingKey == submission.key,
                    withdrawEnabled = withdrawingKey == null,
                    onWithdraw = { onWithdrawRequest(submission) },
                )
                if (index != recentSubmissions.lastIndex) {
                    SubmissionListDivider()
                }
            }
        }
        if (!error.isNullOrBlank() && submissions.isNotEmpty()) {
            ThemeStoreInlineNotice(
                text = error,
                isError = true,
            )
        }
        SubmissionSectionFooter(withdrawError)
    }
}

@Composable
internal fun SubmissionsWebSection(
    accounts: List<ThemeStoreAccount>,
    onOpenWeb: (ThemeStoreAccount) -> Unit,
) {
    ThemeStoreSectionCard(
        title = stringResource(R.string.theme_store_open_web),
        icon = Icons.AutoMirrored.Rounded.OpenInNew,
    ) {
        SubmissionHint(
            stringResource(R.string.theme_store_submissions_recent_limit),
        )
        accounts.forEach { account ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = account.source.displayName(),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "@${account.session.user.username}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = { onOpenWeb(account) },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.theme_store_open_web))
                }
            }
        }
    }
}

@Composable
internal fun WithdrawnThemesSection(
    withdrawnThemes: List<UserTheme>,
    restoringKey: String?,
    error: String?,
    onRestoreRequest: (UserTheme) -> Unit,
) {
    ThemeStoreSectionCard(
        title = stringResource(R.string.theme_store_upload_withdrawn_title),
        icon = Icons.Rounded.Restore,
    ) {
        withdrawnThemes.forEachIndexed { index, theme ->
            WithdrawnThemeRow(
                theme = theme,
                restoring = restoringKey == theme.key,
                restoreEnabled = restoringKey == null && theme.theme.editable,
                onRestore = { onRestoreRequest(theme) },
            )
            if (index != withdrawnThemes.lastIndex) {
                SubmissionListDivider()
            }
        }
        SubmissionSectionFooter(error)
    }
}

@Composable
internal fun SubmissionsWithdrawDialog(
    submission: UserSubmission,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val item = submission.submission
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Text(stringResource(R.string.theme_store_upload_withdraw_title))
        },
        text = {
            Text(
                stringResource(
                    R.string.theme_store_upload_withdraw_confirm,
                    item.name
                        ?.takeIf { it.isNotBlank() }
                        ?: item.id.ifBlank { item.submissionId },
                ),
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Text(stringResource(R.string.theme_store_upload_withdraw))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(R.string.theme_store_upload_cancel))
            }
        },
    )
}

@Composable
internal fun SubmissionsRestoreDialog(
    theme: UserTheme,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val item = theme.theme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Text(stringResource(R.string.theme_store_upload_restore_title))
        },
        text = {
            Text(
                stringResource(
                    R.string.theme_store_upload_restore_confirm,
                    item.name.ifBlank { item.id },
                ),
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(R.string.theme_store_upload_restore))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(R.string.theme_store_upload_cancel))
            }
        },
    )
}

@Composable
private fun SubmissionRow(
    submission: UserSubmission,
    withdrawing: Boolean,
    withdrawEnabled: Boolean,
    onWithdraw: () -> Unit,
) {
    val item = submission.submission
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs),
        ) {
            Text(
                text = item.name
                    ?.takeIf { it.isNotBlank() }
                    ?: item.id.ifBlank { item.submissionId },
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = if (item.sha256.isNotBlank()) {
                    stringResource(
                        R.string.theme_store_upload_submission_meta,
                        item.version,
                        item.id.ifBlank { "—" },
                        item.sha256.take(16),
                    )
                } else {
                    stringResource(
                        R.string.theme_store_upload_submission_meta_no_sha,
                        item.version,
                        item.id.ifBlank { "—" },
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = submission.account.source.displayName(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            item.rejectReason?.takeIf { it.isNotBlank() }?.let { reason ->
                Text(
                    text = stringResource(
                        R.string.theme_store_upload_submission_reason,
                        reason,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        ThemeStoreStatusBadge(status = item.status)
        if (item.status == "approved") {
            TextButton(
                onClick = onWithdraw,
                enabled = withdrawEnabled,
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                    disabledContentColor = MaterialTheme.colorScheme.error.copy(alpha = 0.38f),
                ),
            ) {
                if (withdrawing) {
                    CircularWavyProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = MaterialTheme.colorScheme.error,
                        trackColor = MaterialTheme.colorScheme.error.copy(alpha = 0.24f),
                        stroke = Stroke(width = 2f),
                    )
                } else {
                    Text(stringResource(R.string.theme_store_upload_withdraw))
                }
            }
        }
    }
}

@Composable
private fun EditableThemeRow(
    theme: UserTheme,
    onEdit: () -> Unit,
) {
    val item = theme.theme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs),
        ) {
            Text(
                text = item.name.ifBlank { item.id },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(
                    R.string.theme_store_upload_submission_meta_no_sha,
                    item.version,
                    item.id,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = theme.account.source.displayName(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(
            onClick = onEdit,
            enabled = item.editable,
            shapes = ButtonDefaults.shapes(),
        ) {
            Text(stringResource(R.string.theme_store_edit))
        }
    }
}

@Composable
private fun WithdrawnThemeRow(
    theme: UserTheme,
    restoring: Boolean,
    restoreEnabled: Boolean,
    onRestore: () -> Unit,
) {
    val item = theme.theme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs),
        ) {
            Text(
                text = item.name.ifBlank { item.id },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(
                    R.string.theme_store_upload_submission_meta_no_sha,
                    item.version,
                    item.id,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = theme.account.source.displayName(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val expires = item.expiresAt
                ?.replace('T', ' ')
                ?.take(16)
                .orEmpty()
            if (expires.isNotBlank()) {
                Text(
                    text = stringResource(
                        R.string.theme_store_upload_withdrawn_until,
                        expires,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
        TextButton(
            onClick = onRestore,
            enabled = restoreEnabled,
            shapes = ButtonDefaults.shapes(),
        ) {
            if (restoring) {
                CircularWavyProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    stroke = Stroke(width = 2f),
                )
            } else {
                Text(stringResource(R.string.theme_store_upload_restore))
            }
        }
    }
}

@Composable
internal fun SubmissionsLoginCard(onLogin: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
        ) {
            Icon(
                imageVector = Icons.Rounded.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(40.dp),
            )
            Text(
                text = stringResource(R.string.theme_store_submissions_login_required),
                style = MaterialTheme.typography.titleMedium,
            )
            Button(
                onClick = onLogin,
                modifier = Modifier.fillMaxWidth(),
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(R.string.account_login))
            }
        }
    }
}

@Composable
internal fun SubmissionHint(text: String, isError: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = if (isError) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
}
