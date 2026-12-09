package com.sukisu.hui.ui.screen.template

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sukisu.hui.R
import top.yukonga.miuix.kmp.basic.FloatingActionButton
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

/**
 * Hides the create FAB when the list scrolls forward and brings it back on reverse scroll.
 * The visibility value is read through [fabVisible] so the remembered connection never observes
 * a stale snapshot value.
 */
@Composable
internal fun rememberTemplateFabScrollConnection(
    listState: LazyListState,
    fabVisible: () -> Boolean,
    onFabVisibleChange: (Boolean) -> Unit,
): NestedScrollConnection {
    var scrollDistance by remember { mutableFloatStateOf(0f) }
    return remember(listState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val isScrolledToEnd =
                    (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index == listState.layoutInfo.totalItemsCount - 1
                            && (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.size
                        ?: 0) < listState.layoutInfo.viewportEndOffset)
                val delta = available.y
                if (!isScrolledToEnd) {
                    scrollDistance += delta
                    if (scrollDistance < -50f) {
                        if (fabVisible()) onFabVisibleChange(false)
                        scrollDistance = 0f
                    } else if (scrollDistance > 50f) {
                        if (!fabVisible()) onFabVisibleChange(true)
                        scrollDistance = 0f
                    }
                }
                return Offset.Zero
            }
        }
    }
}

/** Create-template FAB that slides out of the way while the list is being scrolled down. */
@Composable
internal fun TemplateCreateFab(
    verticalOffset: Dp,
    onClick: () -> Unit,
) {
    FloatingActionButton(
        containerColor = colorScheme.primary,
        shadowElevation = 0.dp,
        onClick = onClick,
        modifier = Modifier
            .offset {
                IntOffset(x = 0, y = verticalOffset.roundToPx())
            }
            .padding(
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
                        WindowInsets.captionBar.asPaddingValues().calculateBottomPadding() + 20.dp,
                end = 20.dp
            )
            .border(0.05.dp, colorScheme.outline.copy(alpha = 0.5f), CircleShape),
        content = {
            Icon(
                Icons.Rounded.Add,
                null,
                Modifier.size(40.dp),
                tint = colorScheme.onPrimary
            )
        },
    )
}

/** Empty / offline placeholder shown while the template list has no rows. */
@Composable
internal fun TemplateEmptyState(
    offline: Boolean,
    onRetry: () -> Unit,
    innerPadding: PaddingValues,
) {
    val layoutDirection = LocalLayoutDirection.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                start = innerPadding.calculateStartPadding(layoutDirection),
                end = innerPadding.calculateEndPadding(layoutDirection),
                bottom = innerPadding.calculateBottomPadding(),
            ),
        contentAlignment = Alignment.Center
    ) {
        if (offline) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(text = stringResource(R.string.network_offline), color = colorScheme.onSurfaceVariantSummary, fontSize = 16.sp)
                Spacer(Modifier.height(12.dp))
                TextButton(
                    modifier = Modifier
                        .padding(horizontal = 24.dp)
                        .fillMaxWidth(),
                    text = stringResource(R.string.network_retry),
                    onClick = onRetry,
                )
            }
        } else {
            InfiniteProgressIndicator()
        }
    }
}