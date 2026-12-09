package com.sukisu.hui.ui.screen.install

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import com.sukisu.hui.getKernelVersion
import com.sukisu.hui.ui.component.material.ExpressiveScaffold
import com.sukisu.hui.ui.component.material.SnackBarHost
import com.sukisu.hui.ui.util.isAbDevice

/**
 * @author weishu
 * @date 2024/3/12.
 */
@Composable
internal fun InstallScreenMaterial(
    uiState: InstallUiState,
    actions: InstallScreenActions,
    snackBarHost: SnackbarHostState,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    val isAb by produceState(initialValue = false) {
        value = isAbDevice()
    }
    val isGki by produceState(initialValue = false) {
        value = getKernelVersion().isGKI()
    }

    LaunchedEffect(Unit) {
        scrollBehavior.state.heightOffset = scrollBehavior.state.heightOffsetLimit
    }

    ExpressiveScaffold(
        topBar = {
            MaterialTopBar(
                onBack = actions.onBack,
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { SnackBarHost(hostState = snackBarHost, modifier = Modifier.safeDrawingPadding()) },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    ) { innerPadding ->
        InstallMaterialContent(
            state = uiState,
            actions = actions,
            scrollBehavior = scrollBehavior,
            innerPadding = innerPadding,
            isAb = isAb,
            isGki = isGki,
        )
    }
}