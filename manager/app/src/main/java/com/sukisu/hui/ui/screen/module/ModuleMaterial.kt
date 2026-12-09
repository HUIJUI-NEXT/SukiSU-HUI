package com.sukisu.hui.ui.screen.module

import com.sukisu.hui.design.tokens.HuiSpacing
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import com.sukisu.hui.R
import com.sukisu.hui.data.model.Module
import com.sukisu.hui.data.model.ModuleUpdateInfo
import com.sukisu.hui.ui.component.dialog.rememberLoadingDialog
import com.sukisu.hui.ui.component.material.ExpressiveScaffold
import com.sukisu.hui.ui.component.material.SnackBarHost
import com.sukisu.hui.ui.component.material.TonalCard
import com.sukisu.hui.ui.theme.LocalBackgroundImagePath
import com.sukisu.hui.ui.theme.LocalModuleDescriptionMaxLines
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import top.yukonga.miuix.kmp.nav.gesture.WindowNavigationEventBridge

@SuppressLint("StringFormatInvalid")
@Composable
fun ModulePagerMaterial(
    uiState: ModuleUiState,
    confirmDialogState: ModuleConfirmDialogState?,
    moduleEvent: Flow<ModuleEffect>,
    actions: ModuleActions,
    bottomInnerPadding: Dp,
) {
    val snackBarHost = remember { SnackbarHostState() }
    val haptic = LocalHapticFeedback.current

    val context = LocalContext.current

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    val pullToRefreshState = rememberPullToRefreshState()

    val listState = rememberLazyListState()
    val searchListState = rememberLazyListState()
    val refreshTick = remember { mutableIntStateOf(0) }
    val threshold = with(LocalDensity.current) { 100.dp.toPx() }
    val fabExpanded by rememberFabExpandedMaterial(listState, threshold)

    val shortcutState = rememberModuleShortcutState(context)
    val showShortcutDialog = remember { mutableStateOf(false) }
    var infoModuleId by rememberSaveable { mutableStateOf<String?>(null) }
    ModuleConfirmHostMaterial(confirmDialogState = confirmDialogState, actions = actions)

    fun openShortcutDialogForType(type: ShortcutType) {
        shortcutState.selectType(type)
        showShortcutDialog.value = true
    }

    val pickShortcutIconLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        shortcutState.updateIconUri(uri?.toString())
    }

    fun onModuleAddShortcut(module: Module, type: ShortcutType) {
        shortcutState.bindModule(module)
        openShortcutDialogForType(type)
    }

    ModuleEventEffectsMaterial(moduleEvent = moduleEvent, snackBarHost = snackBarHost)

    val hasCustomBackground = LocalBackgroundImagePath.current.isNotEmpty()
    ExpressiveScaffold(
        containerColor = if (hasCustomBackground) Color.Transparent else MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            ModuleTopBarMaterial(
                uiState = uiState,
                actions = actions,
                snackBarHost = snackBarHost,
                haptic = haptic,
                scrollBehavior = scrollBehavior,
                searchListState = searchListState,
                onModuleAddShortcut = { module, type -> onModuleAddShortcut(module, type) },
                onShowInfo = { infoModuleId = it.id },
            )
        },
        floatingActionButton = {
            ModuleInstallFabMaterial(
                visible = uiState.installButtonVisible,
                fabExpanded = fabExpanded,
                actions = actions,
                context = context,
                bottomInnerPadding = bottomInnerPadding,
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        snackbarHost = {
            SnackBarHost(hostState = snackBarHost, modifier = Modifier.let {
                if (!uiState.installButtonVisible) it.padding(
                    bottom =
                        bottomInnerPadding
                ) else it
            })
        }
    ) { innerPadding ->
        ModuleScreenContentMaterial(
            uiState = uiState,
            haptic = haptic,
            pullToRefreshState = pullToRefreshState,
            listState = listState,
            refreshTick = refreshTick,
            scrollBehavior = scrollBehavior,
            actions = actions,
            innerPadding = innerPadding,
            bottomInnerPadding = bottomInnerPadding,
            onModuleAddShortcut = { module, type -> onModuleAddShortcut(module, type) },
            onShowInfo = { infoModuleId = it.id },
        )
    }

    ModuleShortcutSheetHostMaterial(
        show = showShortcutDialog.value,
        onDismiss = { showShortcutDialog.value = false },
        shortcutState = shortcutState,
        onPickShortcutIcon = { pickShortcutIconLauncher.launch("image/*") },
        context = context,
    )

    val infoModule = infoModuleId?.let { id -> uiState.modules.firstOrNull { it.id == id } }
    if (infoModule != null) {
        ModuleInfoDialogMaterial(
            module = infoModule,
            updateInfo = uiState.updateInfo[infoModule.id],
            onDismiss = { infoModuleId = null },
            onBannerChanged = actions.onReloadModules,
        )
    }
}

@Composable
internal fun ModuleList(
    bottomInnerPadding: Dp,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    displayModules: List<Module>,
    updateInfoMap: Map<String, ModuleUpdateInfo>,
    actions: ModuleActions,
    onModuleAddShortcut: (Module, ShortcutType) -> Unit,
    onShowInfo: (Module) -> Unit,
    reorderEnabled: Boolean = false,
    closeSearch: () -> Unit? = {},
    header: (@Composable () -> Unit)? = null,
) {
    val loadingDialog = rememberLoadingDialog()
    val haptic = LocalHapticFeedback.current
    val reorderableState = rememberReorderableLazyListState(listState) { from, to ->
        val fromModule = displayModules.firstOrNull { it.id == from.key }
        val toModule = displayModules.firstOrNull { it.id == to.key }
        if (fromModule != null && toModule != null) {
            actions.onMoveModule(fromModule, toModule)
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            bottom = 16.dp + bottomInnerPadding + 56.dp + 16.dp
        ),
    ) {
        if (header != null) {
            item(key = "header", contentType = "header") { header() }
        }
        items(displayModules, key = { it.id }, contentType = { "module" }) { module ->
            val scope = rememberCoroutineScope()
            val moduleUpdateInfo = updateInfoMap[module.id] ?: ModuleUpdateInfo.Empty

            ReorderableItem(
                state = reorderableState,
                key = module.id,
                enabled = reorderEnabled,
            ) { _ ->
                ModuleItem(
                    module = module,
                    updateUrl = moduleUpdateInfo.downloadUrl,
                    onUninstallClicked = {
                        if (module.remove) {
                            actions.onUndoUninstallModule(module)
                        } else {
                            actions.onRequestUninstallConfirmation(module)
                        }
                    },
                    onCheckChanged = {
                        actions.onToggleModule(module)
                    },
                    onUpdate = {
                        scope.launch {
                            loadingDialog.withLoading {
                                actions.onRequestUpdateConfirmation(module, moduleUpdateInfo)
                            }
                        }
                    },
                    onAddShortcut = { type -> onModuleAddShortcut(module, type) },
                    onOpenWebUi = {
                        if (module.hasWebUi) {
                            actions.onOpenWebUi(module)
                        }
                    },
                    onExecuteAction = { actions.onExecuteModuleAction(module) },
                    onShowInfo = { onShowInfo(module) },
                    closeSearch = { closeSearch() },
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

@Composable
internal fun ModuleShortcutSheet(
    show: Boolean,
    shortcutState: ModuleShortcutState,
    onDismiss: () -> Unit,
    onPickShortcutIcon: () -> Unit,
    onDeleteShortcut: () -> Unit,
    onConfirmShortcut: () -> Unit,
) {
    if (!show) return
    val context = LocalContext.current
    val resources = LocalResources.current

    @Suppress("UsePropertyAccessSyntax")
    fun copyShortcutUrl() {
        val url = shortcutState.buildShortcutUrl() ?: return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("SukiSU deep link", url))
        Toast.makeText(context, resources.getString(R.string.module_shortcut_scheme_copied), Toast.LENGTH_SHORT).show()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    ) {
        WindowNavigationEventBridge()
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = stringResource(R.string.module_shortcut_title),
                style = MaterialTheme.typography.titleLarge
            )
            ModuleShortcutIconPickerMaterial(
                shortcutState = shortcutState,
                onPickShortcutIcon = onPickShortcutIcon,
            )
            OutlinedTextField(
                value = shortcutState.name,
                onValueChange = shortcutState::updateName,
                label = { Text(stringResource(id = R.string.module_shortcut_name_label)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 3.dp)
            )
            if (shortcutState.hasExistingShortcut) {
                TextButton(
                    onClick = onDeleteShortcut,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.error,
                    )
                ) {
                    Text(stringResource(id = R.string.module_shortcut_delete))
                }
            }
            TextButton(
                onClick = ::copyShortcutUrl,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                )
            ) {
                Text(stringResource(id = R.string.module_shortcut_copy_scheme))
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(id = android.R.string.cancel))
                }
                Button(
                    onClick = onConfirmShortcut,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        if (shortcutState.hasExistingShortcut) {
                            stringResource(id = R.string.module_update)
                        } else {
                            stringResource(id = android.R.string.ok)
                        }
                    )
                }
            }
        }
    }
}

// Deliberately not called "modifier": it targets the drag handle, not the card root.
@Suppress("ModifierParameter")
@Composable
private fun ModuleItem(
    module: Module,
    updateUrl: String,
    onUninstallClicked: () -> Unit,
    onCheckChanged: (Boolean) -> Unit,
    onUpdate: () -> Unit,
    onAddShortcut: (ShortcutType) -> Unit,
    onOpenWebUi: () -> Unit,
    onExecuteAction: () -> Unit,
    onShowInfo: () -> Unit,
    closeSearch: () -> Unit,
    dragHandleModifier: Modifier? = null,
) {
    val hasDescription = module.description.isNotBlank()
    val maxLinesLimit = LocalModuleDescriptionMaxLines.current
    var expanded by rememberSaveable(module.id) { mutableStateOf(false) }
    var descriptionCanExpand by rememberSaveable(module.id) { mutableStateOf(true) }
    val canOpenWebUi = module.hasWebUi && !module.remove && module.enabled
    val cardInteractionSource = remember { MutableInteractionSource() }
    val descriptionInteractionSource = remember { MutableInteractionSource() }
    val dragHandleInteractionSource = remember { MutableInteractionSource() }
    val banner = rememberModuleBanner(module.id, module.bannerPath)

    TonalCard(
        modifier = Modifier.fillMaxWidth(),
        interactionSource = cardInteractionSource,
        onClick = {
            if (canOpenWebUi) {
                onOpenWebUi()
                closeSearch()
            } else if (hasDescription) {
                expanded = !expanded
            }
        },
        onLongClick = onShowInfo,
    ) {
        val haptic = LocalHapticFeedback.current
        val textDecoration = if (!module.remove) null else TextDecoration.LineThrough

        Column(
            modifier = Modifier
                .alpha(if (module.enabled || module.remove) 1f else 0.6f)
                .moduleBanner(banner, MaterialTheme.colorScheme.surfaceBright)
                .padding(18.dp, 16.dp, 16.dp, 12.dp)
        ) {
            ModuleItemHeaderMaterial(
                module = module,
                updateUrl = updateUrl,
                textDecoration = textDecoration,
                haptic = haptic,
                onCheckChanged = onCheckChanged,
                dragHandleModifier = dragHandleModifier,
                dragHandleInteractionSource = dragHandleInteractionSource,
            )

            ModuleItemDescriptionMaterial(
                module = module,
                expanded = expanded,
                maxLinesLimit = maxLinesLimit,
                canOpenWebUi = canOpenWebUi,
                descriptionCanExpand = descriptionCanExpand,
                descriptionInteractionSource = descriptionInteractionSource,
                textDecoration = textDecoration,
                onToggleExpanded = { expanded = !expanded },
                onOpenWebUi = onOpenWebUi,
                closeSearch = closeSearch,
                onShowInfo = onShowInfo,
                onCanExpandChange = { descriptionCanExpand = it },
            )

            ModuleItemTagsMaterial(module)

            Spacer(modifier = Modifier.height(8.dp))

            ModuleItemFooterMaterial(
                module = module,
                updateUrl = updateUrl,
                onExecuteAction = onExecuteAction,
                onAddShortcut = onAddShortcut,
                onOpenWebUi = onOpenWebUi,
                closeSearch = closeSearch,
                onUpdate = onUpdate,
                onUninstallClicked = onUninstallClicked,
            )
        }
    }
}

@Composable
fun CombinedClickableButton(
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val interactionSource = interactionSource ?: remember { MutableInteractionSource() }

    Surface(
        modifier = modifier
            .semantics { role = Role.Button }
            .clip(shape)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                enabled = enabled,
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = shape,
        color = if (enabled) colors.containerColor else colors.disabledContainerColor,
        contentColor = if (enabled) colors.contentColor else colors.disabledContentColor,
        border = border,
    ) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge) {
            Row(
                Modifier
                    .defaultMinSize(
                        minWidth = ButtonDefaults.MinWidth,
                        minHeight = ButtonDefaults.MinHeight,
                    )
                    .padding(contentPadding),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                content = content,
            )
        }
    }
}
