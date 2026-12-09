package com.sukisu.hui.ui.component.uninstalldialog

import androidx.compose.runtime.Composable
import com.sukisu.hui.ui.LocalUiMode
import com.sukisu.hui.ui.UiMode

@Composable
fun UninstallDialog(
    show: Boolean,
    onDismissRequest: () -> Unit
) {
    when (LocalUiMode.current) {
        UiMode.Miuix -> UninstallDialogMiuix(show, onDismissRequest)
        UiMode.Material -> UninstallDialogMaterial(show, onDismissRequest)
    }
}
