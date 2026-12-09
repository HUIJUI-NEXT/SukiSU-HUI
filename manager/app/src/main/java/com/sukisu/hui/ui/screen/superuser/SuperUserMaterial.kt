package com.sukisu.hui.ui.screen.superuser

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.material.ExpressiveScaffold
import com.sukisu.hui.ui.component.material.SearchAppBar
import com.sukisu.hui.ui.theme.LocalBackgroundImagePath
import com.sukisu.hui.ui.util.CustomTextKey
import com.sukisu.hui.ui.util.customText

/**
 * Superuser pager, Material skin.
 *
 * Orchestrator only: the search bar, the two menus and the list live in `SuperUserParts`, which is
 * what keeps this composable under the size budget instead of drifting back past 340 lines.
 */
@Composable
fun SuperUserPagerMaterial(
    uiState: SuperUserUiState,
    actions: SuperUserActions,
    bottomInnerPadding: Dp,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val searchListState = rememberLazyListState()
    var localSearchText by remember { mutableStateOf(uiState.searchStatus.searchText) }
    LaunchedEffect(uiState.searchStatus.searchText) {
        localSearchText = uiState.searchStatus.searchText
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val hasCustomBackground = LocalBackgroundImagePath.current.isNotEmpty()

    ExpressiveScaffold(
        containerColor = if (hasCustomBackground) Color.Transparent else MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            SearchAppBar(
                snackbarHostState = snackbarHostState,
                title = { Text(customText(CustomTextKey.PAGE_SUPERUSER)) },
                searchText = localSearchText,
                onSearchTextChange = {
                    localSearchText = it
                    actions.onSearchTextChange(it)
                },
                onClearClick = {
                    localSearchText = ""
                    actions.onClearSearch()
                },
                navigationIcon = {
                    IconButton(onClick = actions.onOpenSulog) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Article,
                            contentDescription = stringResource(R.string.settings_sulog)
                        )
                    }
                },
                actions = {
                    SuperUserSortMenuMaterial(uiState = uiState, actions = actions)
                    SuperUserFilterMenuMaterial(uiState = uiState, actions = actions)
                },
                scrollBehavior = scrollBehavior,
                defaultContent = { bottomPadding, closeSearch ->
                    SuperUserSearchDefaultsMaterial(
                        uiState = uiState,
                        searchListState = searchListState,
                        scrollBehavior = scrollBehavior,
                        localSearchText = localSearchText,
                        bottomPadding = bottomPadding,
                        closeSearch = closeSearch,
                        onOpenProfile = actions.onOpenProfile,
                    )
                },
                searchContent = { bottomPadding, closeSearch ->
                    SuperUserSearchResultsMaterial(
                        uiState = uiState,
                        searchListState = searchListState,
                        scrollBehavior = scrollBehavior,
                        localSearchText = localSearchText,
                        bottomPadding = bottomPadding,
                        closeSearch = closeSearch,
                        onOpenProfile = actions.onOpenProfile,
                    )
                }
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing
            .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    ) { innerPadding ->
        SuperUserAppListMaterial(
            uiState = uiState,
            actions = actions,
            scrollBehavior = scrollBehavior,
            innerPadding = innerPadding,
            bottomInnerPadding = bottomInnerPadding,
        )
    }
}