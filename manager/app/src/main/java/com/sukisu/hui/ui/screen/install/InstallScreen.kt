package com.sukisu.hui.ui.screen.install

import android.net.Uri
import androidx.compose.runtime.Composable
import com.sukisu.hui.ui.LocalUiMode
import com.sukisu.hui.ui.UiMode

/**
 * Entry point of the install flow.
 *
 * The wiring lives in [rememberInstallScreenBinding]; the layout lives in the two twins. This
 * composable only picks the twin that matches the current UI mode.
 */
@Composable
fun InstallScreen(
    preselectedKernelUri: Uri? = null
) {
    val screen = rememberInstallScreenBinding(preselectedKernelUri)

    when (LocalUiMode.current) {
        UiMode.Miuix -> InstallScreenMiuix(screen.state, screen.actions, screen.miuixSnackbarHost)
        UiMode.Material -> InstallScreenMaterial(screen.state, screen.actions, screen.snackbarHost)
    }
}