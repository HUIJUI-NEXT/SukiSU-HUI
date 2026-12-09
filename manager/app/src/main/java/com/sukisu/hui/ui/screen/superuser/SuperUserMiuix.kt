package com.sukisu.hui.ui.screen.superuser

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.SearchStatus
import com.sukisu.hui.ui.component.miuix.AppScaffold
import com.sukisu.hui.ui.component.miuix.SearchBox
import com.sukisu.hui.ui.theme.LocalBackgroundImagePath
import com.sukisu.hui.ui.theme.LocalEnableBlur
import com.sukisu.hui.ui.util.BlurredBar
import com.sukisu.hui.ui.util.CustomTextKey
import com.sukisu.hui.ui.util.customText
import com.sukisu.hui.ui.util.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Notes
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

/**
 * Superuser pager, Miuix skin.
 *
 * The twin of `SuperUserPagerMaterial`: same sections, same order, same callbacks. The search bar,
 * the two popups, the search host and the list all live in `SuperUserParts`.
 */
@Composable
fun SuperUserPagerMiuix(
    uiState: SuperUserUiState,
    actions: SuperUserActions,
    bottomInnerPadding: Dp,
) {
    val searchStatus: SearchStatus = uiState.searchStatus
    val enableBlur = LocalEnableBlur.current
    val scrollBehavior = MiuixScrollBehavior()
    val dynamicTopPadding by remember {
        derivedStateOf { 12.dp * (1f - scrollBehavior.state.collapsedFraction) }
    }
    val backdrop = rememberBlurBackdrop(enableBlur)
    val hasCustomBackground = LocalBackgroundImagePath.current.isNotEmpty()

    AppScaffold(
        containerColor = if (hasCustomBackground) Color.Transparent else colorScheme.surface,
        topBar = {
            BlurredBar(backdrop = backdrop, scrollBehavior = scrollBehavior) {
                searchStatus.TopAppBarAnim(backgroundColor = Color.Transparent) {
                    TopAppBar(
                        color = Color.Transparent,
                        title = customText(CustomTextKey.PAGE_SUPERUSER),
                        navigationIcon = {
                            IconButton(onClick = actions.onOpenSulog) {
                                Icon(
                                    imageVector = MiuixIcons.Notes,
                                    tint = colorScheme.onSurface,
                                    contentDescription = stringResource(R.string.settings_sulog)
                                )
                            }
                        },
                        actions = {
                            SuperUserSortPopupMiuix(uiState = uiState, actions = actions)
                            SuperUserVisibilityPopupMiuix(uiState = uiState, actions = actions)
                        },
                        scrollBehavior = scrollBehavior,
                        bottomContent = {
                            SuperUserSearchBarMiuix(
                                searchStatus = searchStatus,
                                actions = actions,
                                dynamicTopPadding = dynamicTopPadding,
                            )
                        }
                    )
                }
            }
        },
        popupHost = {
            SuperUserSearchHostMiuix(
                uiState = uiState,
                actions = actions,
                searchStatus = searchStatus,
                dynamicTopPadding = dynamicTopPadding,
                bottomInnerPadding = bottomInnerPadding,
            )
        },
        contentWindowInsets = WindowInsets.systemBars
            .add(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Horizontal)
    ) { innerPadding ->
        searchStatus.SearchBox {
            SuperUserAppListMiuix(
                uiState = uiState,
                actions = actions,
                scrollBehavior = scrollBehavior,
                innerPadding = innerPadding,
                bottomInnerPadding = bottomInnerPadding,
                backdrop = backdrop,
            )
        }
    }
}