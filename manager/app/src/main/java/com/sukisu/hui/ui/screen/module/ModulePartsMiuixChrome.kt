package com.sukisu.hui.ui.screen.module

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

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
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.FixedScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.data.model.Module
import com.sukisu.hui.data.repository.isSoftRebootPreferred
import com.sukisu.hui.ui.component.ListPopupDefaults
import com.sukisu.hui.ui.component.ObserveAsEvents
import com.sukisu.hui.ui.component.SearchStatus
import com.sukisu.hui.ui.component.dialog.rememberConfirmDialog
import com.sukisu.hui.ui.component.miuix.SearchBarFake
import com.sukisu.hui.ui.component.miuix.SearchPager
import com.sukisu.hui.ui.util.BlurredBar
import com.sukisu.hui.ui.util.CustomTextKey
import com.sukisu.hui.ui.util.customText
import com.sukisu.hui.ui.util.getFileName
import com.sukisu.hui.ui.util.reboot
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.FloatingActionButton
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SnackbarDuration
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.SnackbarResult
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Download
import top.yukonga.miuix.kmp.icon.extended.Sort
import top.yukonga.miuix.kmp.icon.extended.Undo
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

/**
 * Chrome of the Miuix module screen: top bar, sort menu, search surfaces, install fab and dialogs.
 *
 * The list body this chrome frames lives in ModulePartsMiuixList.kt; the screen file wires the two
 * together and keeps the state.
 */

@SuppressLint("LocalContextGetResourceValueCall")
@Composable
internal fun ModuleEventEffectsMiuix(
    moduleEvent: Flow<ModuleEffect>,
    snackbarHostState: SnackbarHostState,
) {
    val context = LocalContext.current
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
                snackbarHostState.newestSnackbarData()?.dismiss()
                // Soft reboot keeps the jailbreak and still applies module changes
                val softReboot = isSoftRebootPreferred()
                snackbarJob.value = scope.launch {
                    val result = snackbarHostState.showSnackbar(
                        message = event.message,
                        actionLabel = context.getString(if (softReboot) R.string.reboot_soft else R.string.reboot),
                        duration = SnackbarDuration.Long,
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
internal fun ModuleConfirmHostMiuix(
    confirmDialogState: ModuleConfirmDialogState?,
    actions: ModuleActions,
) {
    val confirmDialog = rememberConfirmDialog(
        onConfirm = {
            when (val request = confirmDialogState?.request) {
                is ModuleConfirmRequest.Uninstall -> {
                    actions.onUninstallModule(request.module)
                }

                is ModuleConfirmRequest.Update -> {
                    actions.onConfirmUpdate(request)
                }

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
internal fun ModuleTopBarMiuix(
    uiState: ModuleUiState,
    searchStatus: SearchStatus,
    actions: ModuleActions,
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop?,
    dynamicTopPadding: Dp,
) {
    BlurredBar(backdrop = backdrop, scrollBehavior = scrollBehavior) {
        searchStatus.TopAppBarAnim(backgroundColor = Color.Transparent) {
            TopAppBar(
                color = Color.Transparent,
                title = customText(CustomTextKey.PAGE_MODULES),
                actions = {
                    Box {
                        val showTopPopup = remember { mutableStateOf(false) }
                        IconButton(
                            onClick = { showTopPopup.value = true },
                            holdDownState = showTopPopup.value
                        ) {
                            Icon(
                                imageVector = MiuixIcons.Sort,
                                tint = colorScheme.onSurface,
                                contentDescription = null
                            )
                        }
                        OverlayListPopup(
                            show = showTopPopup.value,
                            popupPositionProvider = ListPopupDefaults.MenuPositionProvider,
                            alignment = PopupPositionProvider.Align.TopEnd,
                            onDismissRequest = {
                                showTopPopup.value = false
                            },
                            content = {
                                ModuleSortMenuMiuix(
                                    uiState = uiState,
                                    actions = actions,
                                    onDismiss = { showTopPopup.value = false },
                                )
                            }
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = actions.onOpenRepo,
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Download,
                            tint = colorScheme.onSurface,
                            contentDescription = null
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
                bottomContent = {
                    ModuleSearchAnchorMiuix(
                        searchStatus = searchStatus,
                        actions = actions,
                        dynamicTopPadding = dynamicTopPadding,
                    )
                }
            )
        }
    }
}

@Composable
internal fun ModuleSortMenuMiuix(
    uiState: ModuleUiState,
    actions: ModuleActions,
    onDismiss: () -> Unit,
) {
    ListPopupColumn {
        DropdownImpl(
            text = stringResource(R.string.module_sort_enabled_first),
            optionSize = 8,
            isSelected = uiState.sortEnabledFirst,
            onSelectedIndexChange = {
                actions.onToggleSortEnabledFirst()
                onDismiss()
            },
            index = 0
        )
        DropdownImpl(
            text = stringResource(R.string.module_sort_metamodule_first),
            optionSize = 8,
            isSelected = uiState.sortMetamoduleFirst,
            onSelectedIndexChange = {
                actions.onToggleSortMetamoduleFirst()
                onDismiss()
            },
            index = 1
        )
        DropdownImpl(
            text = stringResource(R.string.module_sort_zygisk_first),
            optionSize = 8,
            isSelected = uiState.sortZygiskFirst,
            onSelectedIndexChange = {
                actions.onToggleSortZygiskFirst()
                onDismiss()
            },
            index = 2
        )
        DropdownImpl(
            text = stringResource(R.string.module_sort_webui_first),
            optionSize = 8,
            isSelected = uiState.sortWebUiFirst,
            onSelectedIndexChange = {
                actions.onToggleSortWebUiFirst()
                onDismiss()
            },
            index = 3
        )
        DropdownImpl(
            text = stringResource(R.string.module_sort_action_first),
            optionSize = 8,
            isSelected = uiState.sortActionFirst,
            onSelectedIndexChange = {
                actions.onToggleSortActionFirst()
                onDismiss()
            },
            index = 4
        )
        DropdownImpl(
            text = stringResource(R.string.module_sort_name_asc),
            optionSize = 8,
            isSelected = uiState.sortNameOrder == ModuleNameSort.ASCENDING,
            onSelectedIndexChange = {
                actions.onSetSortNameOrder(ModuleNameSort.ASCENDING)
                onDismiss()
            },
            index = 5
        )
        DropdownImpl(
            text = stringResource(R.string.module_sort_name_desc),
            optionSize = 8,
            isSelected = uiState.sortNameOrder == ModuleNameSort.DESCENDING,
            onSelectedIndexChange = {
                actions.onSetSortNameOrder(ModuleNameSort.DESCENDING)
                onDismiss()
            },
            index = 6
        )
        DropdownImpl(
            text = stringResource(R.string.module_sort_manual),
            optionSize = 8,
            isSelected = uiState.sortManual,
            onSelectedIndexChange = {
                actions.onToggleSortManual()
                onDismiss()
            },
            index = 7
        )
    }
}

@Composable
internal fun ModuleSearchAnchorMiuix(
    searchStatus: SearchStatus,
    actions: ModuleActions,
    dynamicTopPadding: Dp,
) {
    val density = LocalDensity.current
    Box(
        modifier = Modifier
            .alpha(if (searchStatus.isCollapsed()) 1f else 0f)
            .onGloballyPositioned { coordinates ->
                with(density) {
                    val newOffsetY = coordinates.positionInWindow().y.toDp()
                    if (searchStatus.offsetY != newOffsetY) {
                        actions.onSearchStatusChange(searchStatus.copy(offsetY = newOffsetY))
                    }
                }
            }
            .then(
                if (searchStatus.isCollapsed()) {
                    Modifier.pointerInput(Unit) {
                        detectTapGestures {
                            actions.onSearchStatusChange(searchStatus.copy(current = SearchStatus.Status.EXPANDING))
                        }
                    }
                } else Modifier,
            ),
    ) {
        SearchBarFake(searchStatus.label, dynamicTopPadding)
    }
}

@SuppressLint("StringFormatInvalid")
@Composable
internal fun ModuleInstallFabMiuix(
    visible: Boolean,
    actions: ModuleActions,
    context: Context,
    bottomInnerPadding: Dp,
) {
    if (visible) {
        val moduleInstall = stringResource(id = R.string.module_install)
        val confirmTitle = stringResource(R.string.module)
        val installPromptWithName = stringResource(R.string.module_install_prompt_with_name, "%s")
        var zipUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
        val confirmDialog = rememberConfirmDialog(
            onConfirm = {
                actions.onOpenFlash(zipUris)
            }
        )
        val selectZipLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult()
        ) { activityResult ->
            val uris = mutableListOf<Uri>()
            if (activityResult.resultCode != RESULT_OK) {
                return@rememberLauncherForActivityResult
            }
            val data = activityResult.data ?: return@rememberLauncherForActivityResult
            val clipData = data.clipData

            if (clipData != null) {
                for (i in 0 until clipData.itemCount) {
                    clipData.getItemAt(i)?.uri?.let { uris.add(it) }
                }
            } else {
                data.data?.let { uris.add(it) }
            }

            if (uris.size == 1) {
                actions.onOpenFlash(listOf(uris.first()))
            } else if (uris.size > 1) {
                // multiple files selected
                zipUris = uris
                val moduleNames = uris.mapIndexed { index, uri -> "\n${index + 1}. ${uri.getFileName(context)}" }.joinToString("")
                val confirmContent = installPromptWithName.format(moduleNames)
                confirmDialog.showConfirm(
                    title = confirmTitle,
                    content = confirmContent
                )
            }
        }
        FloatingActionButton(
            modifier = Modifier
                .padding(bottom = bottomInnerPadding + 20.dp, end = 20.dp)
                .border(0.05.dp, colorScheme.outline.copy(alpha = 0.5f), CircleShape),
            shadowElevation = 0.dp,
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
            content = {
                Icon(
                    Icons.Rounded.Add,
                    moduleInstall,
                    modifier = Modifier.size(40.dp),
                    tint = colorScheme.onPrimary
                )
            },
        )
    }
}

@Composable
internal fun ModuleSearchResultsMiuix(
    uiState: ModuleUiState,
    searchStatus: SearchStatus,
    actions: ModuleActions,
    bottomInnerPadding: Dp,
    dynamicTopPadding: Dp,
    onModuleAddShortcut: (Module, ShortcutType) -> Unit,
    onShowInfo: (Module) -> Unit,
) {
    searchStatus.SearchPager(
        onSearchStatusChange = actions.onSearchStatusChange,
        defaultResult = {},
        searchBarTopPadding = dynamicTopPadding,
    ) {
        val imeBottomPadding = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
        ModuleList(
            modifier = Modifier
                .fillMaxSize()
                .overScrollVertical(),
            modules = uiState.searchResults,
            updateInfoMap = uiState.updateInfo,
            actions = actions,
            onModuleAddShortcut = onModuleAddShortcut,
            onShowInfo = onShowInfo,
            contentPadding = PaddingValues(
                top = 6.dp,
                start = 0.dp,
                end = 0.dp,
                bottom = maxOf(bottomInnerPadding, imeBottomPadding),
            ),
        )
    }
}

@Composable
internal fun ModuleShortcutDialogHostMiuix(
    show: Boolean,
    onDismiss: () -> Unit,
    shortcutState: ModuleShortcutState,
    onPickShortcutIcon: () -> Unit,
    context: Context,
) {
    ModuleShortcutDialog(
        show = show,
        onDismissRequest = onDismiss,
        shortcutState = shortcutState,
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
internal fun ModuleShortcutIconPickerMiuix(
    shortcutState: ModuleShortcutState,
    onPickShortcutIcon: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(vertical = 16.dp)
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
    Row {
        TextButton(
            modifier = Modifier.weight(1f),
            text = stringResource(id = R.string.module_shortcut_icon_pick),
            onClick = onPickShortcutIcon,
        )
        AnimatedVisibility(
            visible = shortcutState.iconUri != shortcutState.defaultShortcutIconUri,
            enter = expandHorizontally() + slideInHorizontally(initialOffsetX = { it }),
            exit = shrinkHorizontally() + slideOutHorizontally(targetOffsetX = { it }),
            modifier = Modifier.align(Alignment.CenterVertically),
        ) {
            IconButton(
                onClick = shortcutState::resetIconToDefault,
                modifier = Modifier.padding(start = 12.dp)
            ) {
                Icon(
                    imageVector = MiuixIcons.Undo,
                    contentDescription = null,
                    tint = colorScheme.onSurface,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
    }
}
