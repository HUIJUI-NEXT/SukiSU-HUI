package com.sukisu.hui.ui.screen.susfs.content.miuix

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.screen.susfs.component.miuix.BottomActionButtonsMiuix
import com.sukisu.hui.ui.screen.susfs.component.miuix.EmptyStateCardMiuix
import com.sukisu.hui.ui.screen.susfs.component.miuix.ResetButtonMiuix
import com.sukisu.hui.ui.viewmodel.SuperUserViewModel

@Composable
fun SusPathsContentMiuix(
    susPaths: Set<String>,
    isLoading: Boolean,
    onAddPath: () -> Unit,
    onAddAppPath: () -> Unit,
    onRemovePath: (String) -> Unit,
    onEditPath: ((String) -> Unit)? = null,
    forceRefreshApps: Boolean = false,
    onReset: (() -> Unit)? = null
) {
    var superUserApps by remember { mutableStateOf(SuperUserViewModel.getAppsSafely()) }

    SusPathsCacheEffects(
        forceRefreshApps = forceRefreshApps,
        onAppsChanged = { superUserApps = it }
    )

    val (appPathGroups, otherPaths) = remember(susPaths, superUserApps) {
        buildSusPathGroups(susPaths, superUserApps)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap)
    ) {
        // 应用路径分组
        SusPathAppGroupsMiuix(
            groups = appPathGroups,
            isLoading = isLoading,
            onRemovePath = onRemovePath,
            onEditPath = onEditPath
        )

        // 其他路径
        SusPathOtherPathsMiuix(
            paths = otherPaths,
            isLoading = isLoading,
            onRemovePath = onRemovePath,
            onEditPath = onEditPath
        )

        if (susPaths.isEmpty()) {
            EmptyStateCardMiuix(
                message = stringResource(R.string.susfs_no_paths_configured)
            )
        }
    }

    BottomActionButtonsMiuix(
        primaryButtonText = stringResource(R.string.add_custom_path),
        onPrimaryClick = onAddPath,
        secondaryButtonText = stringResource(R.string.susfs_apply),
        onSecondaryClick = onAddAppPath,
        isLoading = isLoading
    )

    if (onReset != null && susPaths.isNotEmpty()) {
        ResetButtonMiuix(
            title = stringResource(R.string.susfs_reset_paths_title),
            onClick = onReset,
            enabled = !isLoading
        )
    }
}
