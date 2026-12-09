package com.sukisu.hui.ui.screen.module

import com.sukisu.hui.design.tokens.HuiSpacing
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import com.sukisu.hui.R
import com.sukisu.hui.data.model.Module
import com.sukisu.hui.data.model.ModuleUpdateInfo
import com.sukisu.hui.ui.component.dialog.rememberLoadingDialog
import com.sukisu.hui.ui.component.miuix.AppCard
import com.sukisu.hui.ui.component.miuix.AppScaffold
import com.sukisu.hui.ui.theme.LocalBackgroundImagePath
import com.sukisu.hui.ui.theme.LocalEnableBlur
import com.sukisu.hui.ui.theme.LocalModuleDescriptionMaxLines
import com.sukisu.hui.ui.theme.backgroundAwareCardColors
import com.sukisu.hui.ui.theme.isInDarkTheme
import com.sukisu.hui.ui.util.rememberBlurBackdrop
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

@SuppressLint("StringFormatInvalid", "LocalContextGetResourceValueCall")
@Composable
fun ModulePagerMiuix(
    uiState: ModuleUiState,
    confirmDialogState: ModuleConfirmDialogState?,
    moduleEvent: Flow<ModuleEffect>,
    actions: ModuleActions,
    bottomInnerPadding: Dp,
) {
    val searchStatus = uiState.searchStatus

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    ModuleConfirmHostMiuix(confirmDialogState = confirmDialogState, actions = actions)

    val scrollBehavior = MiuixScrollBehavior()
    val dynamicTopPadding by remember {
        derivedStateOf { 12.dp * (1f - scrollBehavior.state.collapsedFraction) }
    }

    val shortcutState = rememberModuleShortcutState(context)
    val showShortcutDialog = remember { mutableStateOf(false) }
    var infoModuleId by rememberSaveable { mutableStateOf<String?>(null) }

    val pickShortcutIconLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        shortcutState.updateIconUri(uri?.toString())
    }

    ModuleEventEffectsMiuix(moduleEvent = moduleEvent, snackbarHostState = snackbarHostState)

    fun onModuleAddShortcut(module: Module, type: ShortcutType) {
        shortcutState.bindModule(module)
        shortcutState.selectType(type)
        showShortcutDialog.value = true
    }

    val listState = rememberLazyListState()
    val refreshTick = remember { mutableIntStateOf(0) }

    val backdrop = rememberBlurBackdrop(LocalEnableBlur.current)

    AppScaffold(
        containerColor = if (LocalBackgroundImagePath.current.isNotEmpty()) Color.Transparent else colorScheme.surface,
        topBar = {
            ModuleTopBarMiuix(
                uiState = uiState,
                searchStatus = searchStatus,
                actions = actions,
                scrollBehavior = scrollBehavior,
                backdrop = backdrop,
                dynamicTopPadding = dynamicTopPadding,
            )
        },
        floatingActionButton = {
            ModuleInstallFabMiuix(
                visible = uiState.installButtonVisible,
                actions = actions,
                context = context,
                bottomInnerPadding = bottomInnerPadding,
            )
        },
        popupHost = {
            ModuleSearchResultsMiuix(
                uiState = uiState,
                searchStatus = searchStatus,
                actions = actions,
                bottomInnerPadding = bottomInnerPadding,
                dynamicTopPadding = dynamicTopPadding,
                onModuleAddShortcut = ::onModuleAddShortcut,
                onShowInfo = { infoModuleId = it.id },
            )
        },
        snackbarHost = {
            SnackbarHost(
                state = snackbarHostState,
                modifier = if (uiState.installButtonVisible) {
                    Modifier
                } else {
                    // No FAB slot to stack above: keep the snackbar clear of the main bottom bar.
                    Modifier.padding(bottom = bottomInnerPadding + 20.dp)
                },
            )
        },
        contentWindowInsets = WindowInsets.systemBars.add(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal)
    ) { innerPadding ->
        ModuleScreenContentMiuix(
            uiState = uiState,
            searchStatus = searchStatus,
            modules = uiState.moduleList,
            actions = actions,
            bottomInnerPadding = bottomInnerPadding,
            innerPadding = innerPadding,
            listState = listState,
            refreshTick = refreshTick,
            backdrop = backdrop,
            scrollBehavior = scrollBehavior,
            onModuleAddShortcut = ::onModuleAddShortcut,
            onShowInfo = { infoModuleId = it.id },
        )
    }
    ModuleShortcutDialogHostMiuix(
        show = showShortcutDialog.value,
        onDismiss = { showShortcutDialog.value = false },
        shortcutState = shortcutState,
        onPickShortcutIcon = { pickShortcutIconLauncher.launch("image/*") },
        context = context,
    )

    val infoModule = infoModuleId?.let { id -> uiState.modules.firstOrNull { it.id == id } }
    if (infoModule != null) {
        ModuleInfoDialogMiuix(
            module = infoModule,
            updateInfo = uiState.updateInfo[infoModule.id],
            onDismiss = { infoModuleId = null },
            onBannerChanged = actions.onReloadModules,
        )
    }
}

@Composable
internal fun ModuleShortcutDialog(
    show: Boolean,
    onDismissRequest: () -> Unit,
    shortcutState: ModuleShortcutState,
    onPickShortcutIcon: () -> Unit,
    onDeleteShortcut: () -> Unit,
    onConfirmShortcut: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current

    @Suppress("UsePropertyAccessSyntax")
    fun copyShortcutUrl() {
        val url = shortcutState.buildShortcutUrl() ?: return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("SukiSU deep link", url))
        Toast.makeText(context, resources.getString(R.string.module_shortcut_scheme_copied), Toast.LENGTH_SHORT).show()
    }

    OverlayDialog(
        show = show,
        title = stringResource(R.string.module_shortcut_title),
        onDismissRequest = onDismissRequest,
        content = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ModuleShortcutIconPickerMiuix(
                    shortcutState = shortcutState,
                    onPickShortcutIcon = onPickShortcutIcon,
                )
                TextField(
                    value = shortcutState.name,
                    onValueChange = shortcutState::updateName,
                    label = stringResource(id = R.string.module_shortcut_name_label)
                )
                if (shortcutState.hasExistingShortcut) {
                    TextButton(
                        text = stringResource(id = R.string.module_shortcut_delete),
                        onClick = onDeleteShortcut,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                TextButton(
                    text = stringResource(id = R.string.module_shortcut_copy_scheme),
                    onClick = ::copyShortcutUrl,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap)
                ) {
                    TextButton(
                        text = stringResource(id = android.R.string.cancel),
                        onClick = onDismissRequest,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = if (shortcutState.hasExistingShortcut) {
                            stringResource(id = R.string.module_update)
                        } else {
                            stringResource(id = android.R.string.ok)
                        },
                        onClick = onConfirmShortcut,
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    )
}

@Composable
internal fun ModuleList(
    modifier: Modifier = Modifier,
    modules: List<Module>,
    updateInfoMap: Map<String, ModuleUpdateInfo>,
    actions: ModuleActions,
    onModuleAddShortcut: (Module, ShortcutType) -> Unit,
    onShowInfo: (Module) -> Unit,
    contentPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(),
    reorderEnabled: Boolean = false,
    summary: String? = null,
) {
    val loadingDialog = rememberLoadingDialog()
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val reorderableState = rememberReorderableLazyListState(listState) { from, to ->
        val fromModule = modules.firstOrNull { it.id == from.key }
        val toModule = modules.firstOrNull { it.id == to.key }
        if (fromModule != null && toModule != null) {
            actions.onMoveModule(fromModule, toModule)
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxHeight(),
        contentPadding = contentPadding,
        overscrollEffect = null,
    ) {
        if (summary != null) {
            item(key = "summary", contentType = "summary") {
                Text(
                    text = summary,
                    modifier = Modifier.padding(start = 28.dp, end = 16.dp, bottom = 10.dp),
                    fontSize = 14.sp,
                    color = colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        items(
            items = modules,
            key = { it.id },
            contentType = { "module" }
        ) { module ->
            val currentModuleState = rememberUpdatedState(module)
            val moduleUpdateInfo = updateInfoMap[module.id] ?: ModuleUpdateInfo.Empty

            ReorderableItem(
                state = reorderableState,
                key = module.id,
                enabled = reorderEnabled,
            ) { _ ->
                ModuleItem(
                    module = module,
                    updateUrl = moduleUpdateInfo.downloadUrl,
                    onUninstall = {
                        actions.onRequestUninstallConfirmation(currentModuleState.value)
                    },
                    onUndoUninstall = {
                        scope.launch {
                            loadingDialog.withLoading { actions.onUndoUninstallModule(module) }
                        }
                    },
                    onCheckChanged = { _: Boolean ->
                        scope.launch {
                            loadingDialog.withLoading {
                                actions.onToggleModule(module)
                            }
                        }
                    },
                    onUpdate = {
                        scope.launch {
                            loadingDialog.withLoading {
                                actions.onRequestUpdateConfirmation(currentModuleState.value, moduleUpdateInfo)
                            }
                        }
                    },
                    onExecuteAction = {
                        actions.onExecuteModuleAction(currentModuleState.value)
                    },
                    onAddActionShortcut = { type: ShortcutType ->
                        onModuleAddShortcut(currentModuleState.value, type)
                    },
                    onShowInfo = {
                        onShowInfo(currentModuleState.value)
                    },
                    onOpenWebUi = {
                        if (module.hasWebUi) {
                            actions.onOpenWebUi(module)
                        }
                    },
                    dragHandleModifier = if (reorderEnabled) {
                        Modifier.draggableHandle(
                            onDragStarted = {
                                haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                            },
                            onDragStopped = {
                                actions.onCommitManualOrder()
                            },
                        )
                    } else {
                        null
                    },
                )
            }
        }
    }
}

// Deliberately not called "modifier": it targets the drag handle, not the card root.
@Suppress("ModifierParameter")
@Composable
fun ModuleItem(
    module: Module,
    updateUrl: String,
    onUndoUninstall: () -> Unit,
    onUninstall: () -> Unit,
    onCheckChanged: (Boolean) -> Unit,
    onUpdate: () -> Unit,
    onExecuteAction: () -> Unit,
    onAddActionShortcut: (ShortcutType) -> Unit,
    onOpenWebUi: () -> Unit,
    onShowInfo: () -> Unit,
    dragHandleModifier: Modifier? = null,
) {
    val secondaryContainer = colorScheme.secondaryContainer.copy(alpha = 0.8f)
    val actionIconTint = colorScheme.onSurface.copy(alpha = if (isInDarkTheme()) 0.7f else 0.9f)
    val updateBg = colorScheme.tertiaryContainer.copy(alpha = 0.6f)
    val updateTint = colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
    val hasUpdate = updateUrl.isNotEmpty()
    val textDecoration = if (module.remove) TextDecoration.LineThrough else null
    val hasDescription = module.description.isNotBlank()
    val maxLinesLimit = LocalModuleDescriptionMaxLines.current
    var expanded by rememberSaveable(module.id) { mutableStateOf(false) }
    val dragHandleInteractionSource = remember { MutableInteractionSource() }
    val banner = rememberModuleBanner(module.id, module.bannerPath)

    AppCard(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
        insideMargin = PaddingValues(0.dp),
        colors = backgroundAwareCardColors(),
        onClick = {
            if (hasDescription) expanded = !expanded
        },
        onLongPress = onShowInfo,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (module.enabled || module.remove) 1f else 0.6f)
                .moduleBanner(banner, colorScheme.surfaceContainer)
                .padding(16.dp)
        ) {
            ModuleItemHeaderMiuix(
                module = module,
                textDecoration = textDecoration,
                updateBg = updateBg,
                updateTint = updateTint,
                onCheckChanged = onCheckChanged,
                dragHandleModifier = dragHandleModifier,
                dragHandleInteractionSource = dragHandleInteractionSource,
            )

            if (hasDescription) {
                ExpandableDescriptionText(
                    text = module.description,
                    expanded = expanded,
                    maxLinesLimit = maxLinesLimit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    fontSize = 14.sp,
                    color = colorScheme.onSurfaceVariantSummary,
                    textDecoration = textDecoration
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                thickness = 0.5.dp,
                color = colorScheme.outline.copy(alpha = 0.5f)
            )

            ModuleItemFooterMiuix(
                module = module,
                hasUpdate = hasUpdate,
                updateBg = updateBg,
                updateTint = updateTint,
                secondaryContainer = secondaryContainer,
                tint = actionIconTint,
                onExecuteAction = onExecuteAction,
                onAddActionShortcut = onAddActionShortcut,
                onOpenWebUi = onOpenWebUi,
                onUpdate = onUpdate,
                onUndoUninstall = onUndoUninstall,
                onUninstall = onUninstall,
            )
        }
    }
}
