package com.sukisu.hui.ui.screen.themestore

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sukisu.hui.ui.component.material.ExpressiveScaffold

/**
 * Aggregated user content across every logged-in mirror source: editable themes, the newest
 * submissions and withdrawn themes that can still be restored.
 *
 * The sections live in ThemeStoreSubmissionsParts.kt; this file owns the filter query and the two
 * confirmations so the section functions stay stateless.
 */
@Composable
internal fun ThemeStoreSubmissionsScreen(
    accounts: List<ThemeStoreAccount>,
    themes: List<UserTheme>,
    submissions: List<UserSubmission>,
    submissionsLoading: Boolean,
    submissionsError: String?,
    withdrawnThemes: List<UserTheme>,
    withdrawingThemeKey: String?,
    withdrawError: String?,
    restoringThemeKey: String?,
    restoreError: String?,
    onRefresh: () -> Unit,
    onEditTheme: (UserTheme) -> Unit,
    onWithdrawTheme: (UserSubmission) -> Unit,
    onRestoreTheme: (UserTheme) -> Unit,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    onOpenWeb: (ThemeStoreAccount) -> Unit,
) {
    var confirmWithdraw by remember { mutableStateOf<UserSubmission?>(null) }
    var confirmRestore by remember { mutableStateOf<UserTheme?>(null) }
    var themeQuery by rememberSaveable { mutableStateOf("") }
    val editableThemes = remember(themes) {
        themes.sortedWith(compareByDescending { it.theme.updatedAt.orEmpty() })
    }
    val filteredThemes = remember(editableThemes, themeQuery) {
        filterUserThemes(editableThemes, themeQuery)
    }

    ExpressiveScaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            SubmissionsTopBar(
                accountCount = accounts.size,
                refreshing = submissionsLoading,
                onBack = onBack,
                onRefresh = onRefresh,
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
        ),
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(
                start = 18.dp,
                end = 18.dp,
                top = 10.dp,
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
        ) {
            if (accounts.isEmpty()) {
                item(key = "login") {
                    SubmissionsLoginCard(onLogin = onLogin)
                }
            } else {
                item(key = "themes") {
                    EditableThemesSection(
                        loading = submissionsLoading,
                        editableThemes = editableThemes,
                        filteredThemes = filteredThemes,
                        query = themeQuery,
                        onQueryChange = { themeQuery = it },
                        onEditTheme = onEditTheme,
                    )
                }
                item(key = "recent") {
                    RecentSubmissionsSection(
                        loading = submissionsLoading,
                        submissions = submissions,
                        error = submissionsError,
                        withdrawError = withdrawError,
                        withdrawingKey = withdrawingThemeKey,
                        onWithdrawRequest = { confirmWithdraw = it },
                    )
                }
                item(key = "web") {
                    SubmissionsWebSection(
                        accounts = accounts,
                        onOpenWeb = onOpenWeb,
                    )
                }
                if (withdrawnThemes.isNotEmpty()) {
                    item(key = "withdrawn") {
                        WithdrawnThemesSection(
                            withdrawnThemes = withdrawnThemes,
                            restoringKey = restoringThemeKey,
                            error = restoreError,
                            onRestoreRequest = { confirmRestore = it },
                        )
                    }
                }
            }
        }
    }

    confirmWithdraw?.let { submission ->
        SubmissionsWithdrawDialog(
            submission = submission,
            onConfirm = {
                confirmWithdraw = null
                onWithdrawTheme(submission)
            },
            onDismiss = { confirmWithdraw = null },
        )
    }
    confirmRestore?.let { theme ->
        SubmissionsRestoreDialog(
            theme = theme,
            onConfirm = {
                confirmRestore = null
                onRestoreTheme(theme)
            },
            onDismiss = { confirmRestore = null },
        )
    }
}

/** Case-insensitive match of the theme query against the theme id and name. */
private fun filterUserThemes(themes: List<UserTheme>, query: String): List<UserTheme> {
    val normalized = query.trim()
    if (normalized.isEmpty()) return themes
    return themes.filter { userTheme ->
        userTheme.theme.id.contains(normalized, ignoreCase = true) ||
            userTheme.theme.name.contains(normalized, ignoreCase = true)
    }
}
