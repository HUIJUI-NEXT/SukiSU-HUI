package com.hui.agent.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hui.agent.AppContainer
import com.hui.agent.core.storage.ProjectMeta
import com.hui.agent.ui.components.HuiGlyph
import com.hui.agent.ui.components.HuiGlyphKey
import com.hui.agent.ui.components.HuiWebPreview
import com.hui.agent.ui.state.FileHeatBus
import com.hui.agent.ui.theme.HuiCodeTextStyle
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.LocalHuiSemanticColors
import com.hui.agent.ui.theme.LocalReduceMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun CodeEditorScreen(container: AppContainer, project: ProjectMeta?, onBack: () -> Unit, onOpenDiff: () -> Unit) {
    if (project == null) {
        EditorEmpty("没有打开的项目", "请先选择项目，再打开编辑器。", "返回", onBack)
        return
    }
    val workspace: EditorWorkspace = viewModel(key = "editor:${project.id}:${project.rootPath}") {
        EditorWorkspace(container, project)
    }
    key(workspace) { EditorPage(workspace, project.name, onBack, onOpenDiff) }
}

@Composable
private fun EditorPage(workspace: EditorWorkspace, projectName: String, onBack: () -> Unit, onOpenDiff: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tabs = workspace.tabs
    val active = tabs.active
    val binding = remember(active) { active?.let(::EditorBinding) }
    val changed by FileHeatBus.changed.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var tool by remember(active) { mutableStateOf<EditorTool?>(null) }
    var browser by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf<EditorDocument?>(null) }
    var leaving by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf<EditorSave?>(null) }

    fun cancelReview() {
        leaving = false
        closing = null
        reviewing = false
        saving = null
    }
    fun back() {
        when {
            tool != null -> tool = null
            workspace.busy -> workspace.notice = "操作进行中，请稍候"
            tabs.documents.any { it.dirty } -> leaving = true
            else -> onBack()
        }
    }
    fun browse() {
        browser = true
        workspace.refresh()
    }
    BackHandler(onBack = ::back)
    // Each dirty file needs its own explicit confirmation. A failure or cancellation stops
    // the sequence; edits arriving during IO are still dirty and must be reviewed again.
    LaunchedEffect(reviewing, workspace.busy, saving) {
        if (!reviewing || workspace.busy || saving != null) return@LaunchedEffect
        if (workspace.error != null) {
            cancelReview()
            return@LaunchedEffect
        }
        val target = closing
        val next = if (target == null) tabs.documents.firstOrNull { it.dirty } else target.takeIf { it.dirty }
        if (next != null) {
            tabs.select(next.path)
            saving = next.snapshot()
        } else {
            cancelReview()
            if (target == null) onBack() else tabs.close(target)
        }
    }
    LaunchedEffect(workspace.notice) {
        val notice = workspace.notice ?: return@LaunchedEffect
        snackbar.showSnackbar(notice)
        workspace.notice = null
    }
    Box(Modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp).padding(bottom = 10.dp)) {
            EditorHeader(
                projectName, workspace, binding, tool,
                onBack = ::back,
                onTool = { tool = if (tool == it) null else it },
                onSave = { saving = active?.snapshot() },
                onDiff = onOpenDiff,
                onCreate = { creating = true },
            )
            if (workspace.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (workspace.ready) {
                EditorTabStrip(workspace, changed, onBrowse = ::browse, onCreate = { creating = true }) { document ->
                    if (document.dirty) closing = document else tabs.close(document)
                }
                Spacer(Modifier.height(8.dp))
            }
            Surface(
                modifier = Modifier.fillMaxWidth().weight(1f), color = colors.surface,
                shape = HuiShapes.card, border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .55f)),
            ) {
                when {
                    !workspace.ready && workspace.busy -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("正在打开工作区…", color = colors.onSurfaceVariant)
                    }
                    !workspace.ready -> EditorEmpty("无法打开工作区", "检查项目目录是否可用，然后重试。", "重试") {
                        workspace.refresh(openRecent = true)
                    }
                    binding == null && workspace.nodes.isEmpty() -> EditorEmpty(
                        "从第一个文件开始", "工作区暂无文件。新建一个 UTF-8 文本文件，或打开文件列表刷新。", "新建文件",
                    ) { creating = true }
                    binding == null -> EditorEmpty("没有打开的文件", "从项目中选择一个 UTF-8 文本文件。", "选择文件", ::browse)
                    else -> Column(Modifier.fillMaxSize()) {
                        if (tool != null) {
                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                Column(Modifier.heightIn(max = maxOf(64.dp, maxHeight * .62f)).verticalScroll(rememberScrollState())) {
                                    when (tool) {
                                        EditorTool.Search -> EditorSearch(binding, { tool = null }) { workspace.notice = it }
                                        EditorTool.Line -> EditorLineJump(binding) { tool = null }
                                        null -> Unit
                                    }
                                }
                            }
                            HorizontalDivider(color = colors.outlineVariant)
                        }
                        EditorSurface(binding, workspace.wrap, Modifier.fillMaxWidth().weight(1f))
                        HorizontalDivider(color = colors.outlineVariant)
                        EditorStatus(binding.document)
                    }
                }
            }
        }
        SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter))
    }
    if (browser) EditorBrowser(workspace, changed, onDismiss = { browser = false }, onNew = {
        browser = false
        creating = true
    })
    if (creating) EditorNewFile(onDismiss = { creating = false }, onCreate = {
        creating = false
        workspace.create(it)
    })
    saving?.let { snapshot ->
        EditorSaveDialog(snapshot, onCancel = ::cancelReview) {
            workspace.save(snapshot)
            saving = null
        }
    }
    if (!reviewing && (leaving || closing != null)) {
        val target = closing
        val dirty = if (target == null) tabs.documents.filter { it.dirty } else listOf(target)
        AlertDialog(
            onDismissRequest = ::cancelReview, shape = HuiShapes.dialog,
            title = { Text(if (target == null) "有 ${dirty.size} 个文件未保存" else "关闭未保存的标签？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("放弃后，以下文件的未保存内容将无法恢复。")
                    dirty.forEach { Text(it.path, style = HuiCodeTextStyle) }
                }
            },
            confirmButton = {
                Button(onClick = { reviewing = true }) { Text(if (dirty.size > 1) "逐个检查" else "检查并保存") }
            },
            dismissButton = {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton(onClick = {
                        cancelReview()
                        if (target == null) onBack() else tabs.close(target)
                    }) { Text(if (target == null) "放弃并返回" else "放弃并关闭", color = colors.error) }
                    TextButton(onClick = ::cancelReview) { Text("继续编辑") }
                }
            },
        )
    }
    workspace.previewUrl?.let { url -> EditorHtmlPreview(workspace, url) }
    workspace.error?.let { message ->
        AlertDialog(
            onDismissRequest = { workspace.error = null }, shape = HuiShapes.dialog,
            icon = { HuiGlyph(HuiGlyphKey.Alert, tint = colors.error) },
            title = { Text("工作区提示") }, text = { Text(message, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { workspace.error = null }) { Text("知道了") } },
        )
    }
}

@Composable
private fun EditorHeader(
    projectName: String,
    workspace: EditorWorkspace,
    binding: EditorBinding?,
    tool: EditorTool?,
    onBack: () -> Unit,
    onTool: (EditorTool) -> Unit,
    onSave: () -> Unit,
    onDiff: () -> Unit,
    onCreate: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val document = binding?.document
    val view = binding?.editor
    var more by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = colors.onBackground) }
        Column(Modifier.weight(1f)) {
            Text("代码编辑器", color = colors.onBackground, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(document?.path ?: projectName, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { onTool(EditorTool.Search) }, enabled = view != null) {
            Icon(Icons.Rounded.Search, "查找与替换", tint = when {
                tool == EditorTool.Search -> colors.primary
                view == null -> colors.onBackground.copy(alpha = .38f)
                else -> colors.onBackground
            })
        }
        Box {
            IconButton(onClick = { more = true }) { Icon(Icons.Rounded.MoreHoriz, "更多编辑操作", tint = colors.onBackground) }
            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                fun action(block: () -> Unit) { more = false; block() }
                EditorMenuItem("定位到行", Icons.Rounded.Pin, view != null) { action { onTool(EditorTool.Line) } }
                EditorMenuItem(if (workspace.wrap) "关闭自动换行" else "自动换行", Icons.AutoMirrored.Rounded.WrapText, view != null) {
                    action { workspace.wrap = !workspace.wrap }
                }
                EditorMenuItem("撤销", Icons.AutoMirrored.Rounded.Undo, view?.canUndo() == true) { action { view?.undo() } }
                EditorMenuItem("重做", Icons.AutoMirrored.Rounded.Redo, view?.canRedo() == true) { action { view?.redo() } }
                HorizontalDivider()
                EditorMenuItem("新建文件", Icons.AutoMirrored.Rounded.NoteAdd, workspace.ready && !workspace.busy) { action(onCreate) }
                EditorMenuItem("工作区差异", Icons.Rounded.Difference, !workspace.busy) { action(onDiff) }
                if (document != null && document.path.substringAfterLast('.').lowercase() in setOf("html", "htm")) {
                    EditorMenuItem("本地预览已保存的 HTML", Icons.Rounded.Visibility, !workspace.busy) {
                        action { workspace.preview(document) }
                    }
                }
            }
        }
        Button(
            onClick = onSave, enabled = document?.dirty == true && !workspace.busy,
            contentPadding = PaddingValues(horizontal = 16.dp), modifier = Modifier.heightIn(min = HuiSpacing.target),
        ) { Text("保存") }
    }
}

@Composable
private fun EditorMenuItem(label: String, icon: ImageVector, enabled: Boolean, action: () -> Unit) {
    DropdownMenuItem(text = { Text(label) }, leadingIcon = { Icon(icon, null) }, enabled = enabled, onClick = action)
}

@Composable
private fun EditorTabStrip(
    workspace: EditorWorkspace,
    changed: Set<String>,
    onBrowse: () -> Unit,
    onCreate: () -> Unit,
    onClose: (EditorDocument) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tabs = workspace.tabs
    val state = rememberLazyListState()
    val reduced = LocalReduceMotion.current
    val enabled = !workspace.busy
    val selected = tabs.documents.indexOfFirst { it === tabs.active }
    LaunchedEffect(selected, tabs.active) {
        if (selected >= 0) {
            if (reduced) state.scrollToItem(selected) else state.animateScrollToItem(selected)
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(onClick = onBrowse, enabled = enabled) { Icon(Icons.Rounded.FolderOpen, "工作区文件") }
        LazyRow(
            Modifier.weight(1f).selectableGroup(), state = state,
            horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(horizontal = 4.dp),
        ) {
            items(tabs.documents, key = { it.path }) { document ->
                val active = document === tabs.active
                val name = document.path.substringAfterLast('/')
                val tint = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant
                val dirty = document.dirty
                Row(
                    Modifier.clip(HuiShapes.card).background(if (active) colors.primaryContainer else colors.surface),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.selectable(active, enabled = enabled, role = Role.Tab, onClick = { workspace.open(document.path) })
                            .heightIn(min = HuiSpacing.target).padding(start = 14.dp, end = 4.dp)
                            .semantics { contentDescription = document.path + if (dirty) "，未保存" else "，已保存" },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (dirty) Box(Modifier.size(8.dp).background(colors.primary, HuiShapes.full))
                        else if (document.path in changed) HuiGlyph(HuiGlyphKey.Agent, Modifier.size(16.dp), tint)
                        Text(name, Modifier.widthIn(max = 160.dp), color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelLarge, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                    }
                    IconButton(onClick = { onClose(document) }, enabled = enabled) {
                        Icon(Icons.Rounded.Close, "关闭 ${document.path}", Modifier.size(17.dp), tint = tint)
                    }
                }
            }
        }
        IconButton(onClick = onCreate, enabled = enabled) { Icon(Icons.Rounded.Add, "新建文件", tint = colors.primary) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorBrowser(workspace: EditorWorkspace, changed: Set<String>, onDismiss: () -> Unit, onNew: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, workspace.nodes) { workspace.nodes.filter { it.path.contains(query.trim(), ignoreCase = true) } }
    ModalBottomSheet(onDismissRequest = onDismiss, shape = HuiShapes.dialog, containerColor = colors.surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.83f).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("工作区文件", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = { workspace.refresh() }, enabled = !workspace.busy) { Icon(Icons.Rounded.Refresh, "刷新列表") }
                TextButton(onClick = onNew, enabled = !workspace.busy) { Text("新建") }
            }
            OutlinedTextField(
                value = query, onValueChange = { query = it }, shape = HuiShapes.card,
                leadingIcon = { Icon(Icons.Rounded.Search, null) }, singleLine = true,
                placeholder = { Text("按文件名或路径筛选") }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            if (workspace.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (filtered.isEmpty() && !workspace.busy) Text(
                if (query.isEmpty()) "没有可选文件" else "没有匹配的文件", color = colors.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp),
            )
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(filtered, key = { it.path }) { node ->
                    val active = node.path == workspace.tabs.active?.path
                    val dirty = workspace.tabs.documents.any { it.path == node.path && it.dirty }
                    Row(
                        Modifier.fillMaxWidth().clip(HuiShapes.card)
                            .background(if (active) colors.primaryContainer else colors.surface)
                            .clickable(enabled = !workspace.busy) { onDismiss(); workspace.open(node.path) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        HuiGlyph(HuiGlyphKey.Code, tint = colors.primary)
                        Column(Modifier.weight(1f)) {
                            Text(node.name, style = MaterialTheme.typography.titleSmall)
                            Text(node.path.substringBeforeLast('/', "项目根目录"), color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        when {
                            dirty -> Text("未保存", color = colors.primary, style = MaterialTheme.typography.labelMedium)
                            node.path in changed -> Text("近期改动", color = colors.primary, style = MaterialTheme.typography.labelMedium)
                            active -> Icon(Icons.Rounded.Check, "当前文件", tint = colors.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorNewFile(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    val problem = editorFileNameError(name)
    AlertDialog(
        onDismissRequest = onDismiss, shape = HuiShapes.dialog, title = { Text("新建文件") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("在项目根目录创建空文本文件。同名文件不会被覆盖。")
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true, shape = HuiShapes.card,
                    label = { Text("文件名") }, placeholder = { Text("例如 README.md") },
                    isError = problem != null && name.isNotEmpty(),
                    supportingText = { if (problem != null && name.isNotEmpty()) Text(problem) },
                )
            }
        },
        confirmButton = { Button(onClick = { onCreate(name) }, enabled = problem == null) { Text("创建并打开") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditorEmpty(title: String, detail: String, action: String, onAction: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(72.dp).background(colors.primaryContainer, HuiShapes.card), contentAlignment = Alignment.Center) {
            HuiGlyph(HuiGlyphKey.Code, Modifier.size(36.dp), colors.primary)
        }
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        Button(onClick = onAction, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text(action) }
    }
}

@Composable
private fun EditorSaveDialog(snapshot: EditorSave, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val semantic = LocalHuiSemanticColors.current
    val colors = MaterialTheme.colorScheme
    val preview by produceState<EditorPreview?>(null, snapshot) {
        value = withContext(Dispatchers.Default) { editorPreview(snapshot.original, snapshot.text) }
    }
    AlertDialog(
        onDismissRequest = onCancel, shape = HuiShapes.dialog, title = { Text("保存前检查") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                item { Text(snapshot.path, style = MaterialTheme.typography.titleSmall) }
                val diff = preview
                if (diff == null) {
                    item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp)) }
                } else {
                    item {
                        val added = diff.rows.count { it.first == '+' }
                        val removed = diff.rows.count { it.first == '-' }
                        Text("从第 ${diff.firstLine} 行开始 · 预览 +$added / −$removed", color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(vertical = 8.dp))
                        if (diff.truncated) Text("差异较长，仅展示部分内容。确认后将保存整个文件。", color = semantic.blocked.content,
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp))
                    }
                    items(diff.rows) { (kind, line) ->
                        val fg = when (kind) {
                            '+' -> semantic.diffAddedContent
                            '-' -> semantic.diffRemovedContent
                            else -> colors.onSurface
                        }
                        val bg = when (kind) {
                            '+' -> semantic.diffAddedContainer
                            '-' -> semantic.diffRemovedContainer
                            else -> colors.surface
                        }
                        Text("$kind $line", style = HuiCodeTextStyle, color = fg,
                            modifier = Modifier.fillMaxWidth().background(bg).padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onConfirm, enabled = preview != null) { Text("确认保存") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("继续编辑") } },
    )
}

@Composable
private fun EditorHtmlPreview(workspace: EditorWorkspace, url: String) {
    var capture by remember(url) { mutableIntStateOf(0) }
    fun close() { workspace.previewUrl = null }
    AlertDialog(
        onDismissRequest = ::close, shape = HuiShapes.dialog, title = { Text("本地预览 · 已阻止联网") },
        text = {
            Box(Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 400.dp)) {
                HuiWebPreview(url, onCaptured = workspace::capture, captureRequest = capture)
            }
        },
        confirmButton = { Button(onClick = { capture++ }, enabled = !workspace.busy) { Text("截图") } },
        dismissButton = { TextButton(onClick = ::close) { Text("关闭") } },
    )
}

/** Kept for callers of the previous editor preview API. */
fun diffPreview(old: String, new: String): List<Pair<Char, String>> = editorPreview(old, new).rows
