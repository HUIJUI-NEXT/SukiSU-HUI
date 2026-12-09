package com.sukisu.hui.ui.screen.module

import android.annotation.SuppressLint
import android.app.Activity.RESULT_OK
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CheckableDropdownMenuItem
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.layout.FixedScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.data.model.Module
import com.sukisu.hui.data.repository.isSoftRebootPreferred
import com.sukisu.hui.ui.component.ObserveAsEvents
import com.sukisu.hui.ui.component.ScrollToTopOnChange
import com.sukisu.hui.ui.component.dialog.rememberConfirmDialog
import com.sukisu.hui.ui.component.material.SearchAppBar
import com.sukisu.hui.ui.util.CustomTextKey
import com.sukisu.hui.ui.util.customText
import com.sukisu.hui.ui.util.reboot
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * Screen-level chrome of the Material module screen: effects and confirm hosts, the search top bar
 * with its sort menu and results, the install action, and the shortcut flow.
 *
 * The list container and the row itself live in ModulePartsMaterialList; this file owns everything
 * around them, mirroring the Miuix twin.
 */

@SuppressLint("LocalContextGetResourceValueCall")
@Composable
internal fun ModuleEventEffectsMaterial(
    moduleEvent: Flow<ModuleEffect>,
    snackBarHost: SnackbarHostState,
) {
    val context = LocalContext.current
    val resource = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbarJob = remember { mutableStateOf<Job?>(null) }
    ObserveAsEvents(moduleEvent) { event ->
        when (event) {
            is ModuleEffect.Toast -> {
                Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
            }

            is ModuleEffect.SnackBar -> {
                // Cancel the previous reboot snackbar so a new one replaces it instead of queueing
                snackbarJob.value?.cancel()
                snackBarHost.currentSnackbarData?.dismiss()
                // Soft reboot keeps the jailbreak and still applies module changes
                val softReboot = isSoftRebootPreferred()
                snackbarJob.value = scope.launch {
                    val result = snackBarHost.showSnackbar(
                        message = event.message,
                        actionLabel = resource.getString(if (softReboot) R.string.reboot_soft else R.string.reboot),
                        duration = SnackbarDuration.Long
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        reboot(if (softReboot) "soft_reboot" else "")
                    }
                }
            }
        }
    }
}

@Composable
internal fun ModuleConfirmHostMaterial(
    confirmDialogState: ModuleConfirmDialogState?,
    actions: ModuleActions,
) {
    val confirmDialog = rememberConfirmDialog(
        onConfirm = {
            when (val request = confirmDialogState?.request) {
                is ModuleConfirmRequest.Uninstall -> actions.onUninstallModule(request.module)
                is ModuleConfirmRequest.Update -> actions.onConfirmUpdate(request)
                null -> Unit
            }
        },
        onDismiss = actions.onDismissConfirmRequest,
    )

    LaunchedEffect(confirmDialogState) {
        confirmDialogState?.let {
            confirmDialog.showConfirm(
                title = it.title,
                content = it.content,
                markdown = it.markdown,
                html = it.html,
                confirm = it.confirm,
                dismiss = it.dismiss,
                restricted = it.restricted,
            )
        }
    }
}

@Composable
internal fun rememberFabExpandedMaterial(
    listState: LazyListState,
    threshold: Float,
): State<Boolean> {
    return remember {
        var lastIndex = 0
        var lastOffset = 0
        var scrollDelta = 0f
        var expanded = true
        derivedStateOf {
            val currentIndex = listState.firstVisibleItemIndex
            val currentOffset = listState.firstVisibleItemScrollOffset
            val delta = if (currentIndex == lastIndex) {
                (currentOffset - lastOffset).toFloat()
            } else if (currentIndex > lastIndex) {
                100f
            } else {
                -100f
            }
            scrollDelta = (scrollDelta + delta).coerceIn(-threshold, threshold)
            lastIndex = currentIndex
            lastOffset = currentOffset
            if (currentIndex == 0) {
                expanded = true
                scrollDelta = 0f
            } else if (expanded && scrollDelta >= threshold) {
                expanded = false
                scrollDelta = 0f
            } else if (!expanded && scrollDelta <= -threshold) {
                expanded = true
                scrollDelta = 0f
            }
            expanded
        }
    }
}

@Composable
internal fun ModuleTopBarMaterial(
    uiState: ModuleUiState,
    actions: ModuleActions,
    snackBarHost: SnackbarHostState,
    haptic: HapticFeedback,
    scrollBehavior: TopAppBarScrollBehavior,
    searchListState: LazyListState,
    onModuleAddShortcut: (Module, ShortcutType) -> Unit,
    onShowInfo: (Module) -> Unit,
) {
    SearchAppBar(
        title = { Text(customText(CustomTextKey.PAGE_MODULES)) },
        searchText = uiState.searchStatus.searchText,
        onSearchTextChange = actions.onSearchTextChange,
        onClearClick = actions.onClearSearch,
        snackbarHostState = snackBarHost,
        navigationIcon = {
            IconButton(
                onClick = { actions.onOpenRepo() }
            ) {
                Icon(
                    imageVector = Icons.Outlined.Cloud,
                    contentDescription = stringResource(id = R.string.module_repos)
                )
            }
        },
        actions = {
            var showDropdown by remember { mutableStateOf(false) }
            IconButton(
                onClick = { showDropdown = true }
            ) {
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = stringResource(id = R.string.settings)
                )
                ModuleSortMenuMaterial(
                    show = showDropdown,
                    uiState = uiState,
                    actions = actions,
                    haptic = haptic,
                    onDismiss = { showDropdown = false },
                )
            }
        },
        scrollBehavior = scrollBehavior,
        searchContent = { bottomPadding, closeSearch ->
            ModuleSearchResultsMaterial(
                uiState = uiState,
                searchListState = searchListState,
                actions = actions,
                bottomPadding = bottomPadding,
                closeSearch = closeSearch,
                onModuleAddShortcut = onModuleAddShortcut,
                onShowInfo = onShowInfo,
            )
        }
    )
}

@Composable
internal fun ModuleSortMenuMaterial(
    show: Boolean,
    uiState: ModuleUiState,
    actions: ModuleActions,
    haptic: HapticFeedback,
    onDismiss: () -> Unit,
) {
    DropdownMenuPopup(
        expanded = show,
        onDismissRequest = onDismiss
    ) {
        DropdownMenuGroup(shapes = MenuDefaults.groupShapes()) {
            CheckableDropdownMenuItem(
                text = { Text(stringResource(R.string.module_sort_enabled_first)) },
                checked = uiState.sortEnabledFirst,
                checkedLeadingIcon = {
                    Icon(Icons.Filled.Check, null, Modifier.size(MenuDefaults.LeadingIconSize))
                },
                onCheckedChange = {
                    haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    actions.onToggleSortEnabledFirst()
                },
                shapes = MenuDefaults.itemShape(index = 0, count = 8),
            )
            CheckableDropdownMenuItem(
                text = { Text(stringResource(R.string.module_sort_metamodule_first)) },
                checked = uiState.sortMetamoduleFirst,
                checkedLeadingIcon = {
                    Icon(Icons.Filled.Check, null, Modifier.size(MenuDefaults.LeadingIconSize))
                },
                onCheckedChange = {
                    haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    actions.onToggleSortMetamoduleFirst()
                },
                shapes = MenuDefaults.itemShape(index = 1, count = 8),
            )
            CheckableDropdownMenuItem(
                text = { Text(stringResource(R.string.module_sort_zygisk_first)) },
                checked = uiState.sortZygiskFirst,
                checkedLeadingIcon = {
                    Icon(Icons.Filled.Check, null, Modifier.size(MenuDefaults.LeadingIconSize))
                },
                onCheckedChange = {
                    haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    actions.onToggleSortZygiskFirst()
                },
                shapes = MenuDefaults.itemShape(index = 2, count = 8),
            )
            CheckableDropdownMenuItem(
                text = { Text(stringResource(R.string.module_sort_webui_first)) },
                checked = uiState.sortWebUiFirst,
                checkedLeadingIcon = {
                    Icon(Icons.Filled.Check, null, Modifier.size(MenuDefaults.LeadingIconSize))
                },
                onCheckedChange = {
                    haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    actions.onToggleSortWebUiFirst()
                },
                shapes = MenuDefaults.itemShape(index = 3, count = 8),
            )
            CheckableDropdownMenuItem(
                text = { Text(stringResource(R.string.module_sort_action_first)) },
                checked = uiState.sortActionFirst,
                checkedLeadingIcon = {
                    Icon(Icons.Filled.Check, null, Modifier.size(MenuDefaults.LeadingIconSize))
                },
                onCheckedChange = {
                    haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    actions.onToggleSortActionFirst()
                },
                shapes = MenuDefaults.itemShape(index = 4, count = 8),
            )
            CheckableDropdownMenuItem(
                text = { Text(stringResource(R.string.module_sort_name_asc)) },
                checked = uiState.sortNameOrder == ModuleNameSort.ASCENDING,
                checkedLeadingIcon = {
                    Icon(Icons.Filled.Check, null, Modifier.size(MenuDefaults.LeadingIconSize))
                },
                onCheckedChange = {
                    haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    actions.onSetSortNameOrder(ModuleNameSort.ASCENDING)
                },
                shapes = MenuDefaults.itemShape(index = 5, count = 8),
            )
            CheckableDropdownMenuItem(
                text = { Text(stringResource(R.string.module_sort_name_desc)) },
                checked = uiState.sortNameOrder == ModuleNameSort.DESCENDING,
                checkedLeadingIcon = {
                    Icon(Icons.Filled.Check, null, Modifier.size(MenuDefaults.LeadingIconSize))
                },
                onCheckedChange = {
                    haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    actions.onSetSortNameOrder(ModuleNameSort.DESCENDING)
                },
                shapes = MenuDefaults.itemShape(index = 6, count = 8),
            )
            CheckableDropdownMenuItem(
                text = { Text(stringResource(R.string.module_sort_manual)) },
                checked = uiState.sortManual,
                checkedLeadingIcon = {
                    Icon(Icons.Filled.Check, null, Modifier.size(MenuDefaults.LeadingIconSize))
                },
                onCheckedChange = {
                    haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    actions.onToggleSortManual()
                },
                shapes = MenuDefaults.itemShape(index = 7, count = 8),
            )
        }
    }
}

@Composable
internal fun ModuleSearchResultsMaterial(
    uiState: ModuleUiState,
    searchListState: LazyListState,
    actions: ModuleActions,
    bottomPadding: Dp,
    closeSearch: () -> Unit,
    onModuleAddShortcut: (Module, ShortcutType) -> Unit,
    onShowInfo: (Module) -> Unit,
) {
    val latestSearchResults = rememberUpdatedState(uiState.searchResults)
    ScrollToTopOnChange(
        searchListState,
        uiState.searchStatus.searchText,
    ) { latestSearchResults.value }
    ModuleList(
        bottomInnerPadding = bottomPadding,
        modifier = Modifier.fillMaxSize(),
        listState = searchListState,
        displayModules = uiState.searchResults,
        updateInfoMap = uiState.updateInfo,
        actions = actions,
        onModuleAddShortcut = onModuleAddShortcut,
        onShowInfo = onShowInfo,
        closeSearch = closeSearch,
    )
}

@Composable
internal fun ModuleInstallFabMaterial(
    visible: Boolean,
    fabExpanded: Boolean,
    actions: ModuleActions,
    context: Context,
    bottomInnerPadding: Dp,
) {
    if (visible) {
        val moduleInstall = stringResource(id = R.string.module_install)
        val selectZipLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult()
        ) { activityResult ->
            if (activityResult.resultCode != RESULT_OK) {
                return@rememberLauncherForActivityResult
            }
            val data = activityResult.data ?: return@rememberLauncherForActivityResult
            val clipData = data.clipData

            val uris = mutableListOf<Uri>()
            if (clipData != null) {
                for (i in 0 until clipData.itemCount) {
                    clipData.getItemAt(i)?.uri?.let { uris.add(it) }
                }
            } else {
                data.data?.let { uris.add(it) }
            }

            actions.onOpenFlash(uris)
        }

        SmallExtendedFloatingActionButton(
            modifier = Modifier.padding(bottom = bottomInnerPadding),
            expanded = fabExpanded,
            onClick = {
                // Write access lets the manager delete the picked ZIP after a successful install
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/zip"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
                selectZipLauncher.launch(intent)
            },
            icon = { Icon(Icons.Filled.Add, moduleInstall) },
            text = { Text(text = moduleInstall) },
        )
    }
}

@Composable
internal fun ModuleShortcutSheetHostMaterial(
    show: Boolean,
    onDismiss: () -> Unit,
    shortcutState: ModuleShortcutState,
    onPickShortcutIcon: () -> Unit,
    context: Context,
) {
    ModuleShortcutSheet(
        show = show,
        shortcutState = shortcutState,
        onDismiss = onDismiss,
        onPickShortcutIcon = onPickShortcutIcon,
        onDeleteShortcut = {
            shortcutState.deleteShortcut(context)
            onDismiss()
        },
        onConfirmShortcut = {
            shortcutState.createShortcut(context)
            onDismiss()
        },
    )
}

@Composable
internal fun ModuleShortcutIconPickerMaterial(
    shortcutState: ModuleShortcutState,
    onPickShortcutIcon: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(vertical = 13.dp)
            .size(100.dp)
            .clip(RoundedCornerShape(25.dp))
    ) {
        val preview = shortcutState.previewIcon
        if (preview != null) {
            Image(
                bitmap = preview,
                modifier = Modifier.size(100.dp),
                contentDescription = null,
            )
        } else {
            Box(
                modifier = Modifier
                    .size(100.dp)
                    .background(Color.White)
            )
            Image(
                painter = painterResource(id = R.drawable.ic_launcher_foreground),
                contentDescription = null,
                contentScale = FixedScale(1.5f)
            )
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(
            onClick = onPickShortcutIcon,
            colors = ButtonDefaults.textButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            )
        ) {
            Text(
                modifier = Modifier.padding(horizontal = 4.dp),
                text = stringResource(id = R.string.module_shortcut_icon_pick)
            )
        }
        AnimatedVisibility(
            visible = shortcutState.iconUri != shortcutState.defaultShortcutIconUri,
            enter = expandHorizontally() + slideInHorizontally(initialOffsetX = { it }),
            exit = shrinkHorizontally() + slideOutHorizontally(targetOffsetX = { it }),
        ) {
            IconButton(
                onClick = shortcutState::resetIconToDefault,
                modifier = Modifier.padding(start = 12.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}
