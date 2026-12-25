package com.hui.agent.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hui.agent.core.permission.ShizukuStatus
import com.hui.agent.core.storage.ChatSessionMeta
import com.hui.agent.core.storage.ProjectMeta
import com.hui.agent.core.workspace.RootfsStatus
import com.hui.agent.HuiManagerBridge
import com.hui.agent.HuiManagerDestination
import com.hui.agent.HuiManagerSnapshot
import com.hui.agent.ui.components.*
import com.hui.agent.ui.theme.*
import com.hui.agent.ui.viewmodel.HuiViewModelFactory
import com.hui.agent.ui.viewmodel.ProjectUiState
import com.hui.agent.ui.viewmodel.ProjectViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProjectDashboardScreen(
    factory: HuiViewModelFactory,
    onOpenProject: (String) -> Unit,
    onGoPermissions: () -> Unit,
    onGoSettings: () -> Unit,
    onOpenEnv: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenSession: (projectId: String, sessionId: String) -> Unit,
    managerBridge: HuiManagerBridge? = null,
    sharedTitleModifier: @Composable (String) -> Modifier = { Modifier },
) {
    val vm: ProjectViewModel = viewModel(factory = factory)
    val state by vm.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose { }
    }
    DashboardContent(state, onOpenProject, onGoPermissions, onGoSettings, onOpenEnv, onOpenModels, onOpenSession,
        managerBridge = managerBridge,
        retry = vm::refresh, onSave = { id, title, done ->
            if (id == null) vm.create(title) { done(); onOpenProject(it) } else vm.rename(id, title) { done() }
        }, onRemove = { id, done -> vm.remove(id) { done() } }, onPin = vm::pin,
        clearError = vm::clearError, sharedTitleModifier = sharedTitleModifier)
}

@Composable
internal fun DashboardContent(
    state: ProjectUiState,
    onOpenProject: (String) -> Unit,
    onGoPermissions: () -> Unit,
    onGoSettings: () -> Unit,
    onOpenEnv: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenSession: (String, String) -> Unit,
    managerBridge: HuiManagerBridge? = null,
    retry: () -> Unit,
    onSave: (String?, String, () -> Unit) -> Unit,
    onRemove: (String, () -> Unit) -> Unit,
    onPin: (ProjectMeta) -> Unit,
    clearError: () -> Unit,
    sharedTitleModifier: @Composable (String) -> Modifier = { Modifier },
) {
    val c = MaterialTheme.colorScheme
    val orbit = LocalOrbitPalette.current
    val large = LocalDensity.current.fontScale >= 1.4f
    val reduced = LocalReduceMotion.current
    val focus = state.focus
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var showName by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var showAll by rememberSaveable(focus?.id) { mutableStateOf(false) }
    val projects = remember(state.projects, query) {
        val needle = query.trim()
        state.projects.filter { p -> p.name.contains(needle, true) || p.branch.contains(needle, true) ||
            p.recentFiles.any { it.contains(needle, true) } }.sortedByDescending { it.pinned }
    }
    fun edit(p: ProjectMeta?) {
        clearError(); editing = p?.id; name = p?.name.orEmpty(); showName = true
    }
    fun closeSearch() { searching = false; query = "" }
    val recent = state.recentSessions
    val start = {
        if (focus == null) edit(null)
        else if (recent.isNotEmpty()) onOpenSession(focus.id, recent.first().id)
        else onOpenProject(focus.id)
    }
    val time = remember { SimpleDateFormat("MM/dd  HH:mm", Locale.getDefault()) }
    val sem = LocalHuiSemanticColors.current
    // A nullable bridge cannot be used directly as a delegated Compose state. Keep the
    // nullable State separate so the standalone Agent build and the embedded HUI build both
    // compile without inventing a second manager implementation.
    val managerSnapshotState = managerBridge?.snapshot?.collectAsStateWithLifecycle()
    val managerSnapshot = managerSnapshotState?.value
    LaunchedEffect(managerBridge) {
        managerBridge?.audit("AgentManagerBridgeViewed", mapOf("surface" to "project_dashboard"))
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= 716.dp && !large
        val margin = if (maxWidth >= 600.dp) 28.dp else 18.dp
        val intro: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (managerBridge != null) {
                    HuiManagerBridgeCard(
                        snapshot = managerSnapshot ?: HuiManagerSnapshot(),
                        onOpen = managerBridge::open,
                    )
                }
                if (state.loading && focus == null) {
                    Surface(shape = HuiShapes.card, color = c.surface) { HuiLoadingSkeleton(5) }
                } else {
                    ResumeCard(focus, recent.firstOrNull(), state.saving, start)
                }
                SetupStrip(state, onOpenModels, onOpenEnv, onGoPermissions)
            }
        }
        val latest: @Composable () -> Unit = {
            if (focus != null && recent.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("最近对话", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                        Spacer(Modifier.width(10.dp))
                        Text(focus.name, Modifier.weight(1f), color = c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (recent.size > 3) TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "收起" else "展开") }
                    }
                    Surface(color = c.surface, shape = HuiShapes.card, border = BorderStroke(1.dp, c.outlineVariant.copy(alpha = .52f))) {
                        Column {
                            recent.take(if (showAll) 8 else 3).forEachIndexed { i, session ->
                                if (i > 0) HorizontalDivider(Modifier.padding(start = 48.dp), color = c.outlineVariant.copy(alpha = .55f))
                                SessionRow(session, time.format(Date(session.updatedAtMs))) { onOpenSession(focus.id, session.id) }
                            }
                        }
                    }
                }
            }
        }
        Column(Modifier.widthIn(max = 1140.dp).fillMaxSize().padding(horizontal = margin)) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                HuiMonogram(Modifier.size(38.dp))
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text("HUI Agent", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, letterSpacing = (-.55).sp, maxLines = if (large) 2 else 1, color = orbit.ink)
                    if (!large) Text("本机编码工作台  /  ORBIT", Modifier.padding(top = 1.dp), style = MaterialTheme.typography.labelSmall.copy(letterSpacing = .55.sp), color = orbit.muted, maxLines = 1)
                }
                IconButton(onClick = retry, enabled = !state.loading) { Icon(Icons.Outlined.Refresh, "刷新工作台", Modifier.size(22.dp), tint = c.onSurfaceVariant) }
                IconButton(onClick = onGoSettings) { Icon(Icons.Outlined.Settings, "设置", Modifier.size(23.dp)) }
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                if (wide) {
                    Column(Modifier.weight(.95f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp).orbitReveal(0),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Box(Modifier.orbitReveal(1)) { intro() }
                        Box(Modifier.orbitReveal(2)) { latest() }
                    }
                }
                LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!wide) item("intro") { Column(Modifier.orbitReveal(0)) { intro() } }
                    state.error?.let { msg -> item("error") { HuiErrorState(msg, onRetry = retry) } }
                    if (state.mutationError != null && !showName && removing == null) item("mutationError") {
                        Text(state.mutationError, color = sem.failed.content, modifier = Modifier.clickable(onClick = clearError))
                    }
                    if (state.projects.isNotEmpty()) {
                        item("library") {
                            Column {
                                Column(Modifier.fillMaxWidth().padding(top = if (wide) 0.dp else 4.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text("我的项目", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
                                        if (!large) {
                                        Text("${state.projects.size}", color = c.primary, style = MaterialTheme.typography.labelLarge,
                                            modifier = Modifier.background(c.primaryContainer, CircleShape).padding(horizontal = 9.dp, vertical = 3.dp))
                                        }
                                        IconButton(onClick = { if (searching) closeSearch() else searching = true }) {
                                            Icon(if (searching) Icons.Outlined.Close else Icons.Outlined.Search, if (searching) "关闭搜索" else "搜索项目")
                                        }
                                        if (!large) FilledTonalButton(onClick = { edit(null) }, enabled = !state.saving,
                                            contentPadding = PaddingValues(horizontal = 14.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                                            Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Text("新建")
                                        }
                                    }
                                    if (large) FilledTonalButton(onClick = { edit(null) }, enabled = !state.saving,
                                        modifier = Modifier.fillMaxWidth()) { Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Text("新建项目") }
                                }
                                val duration = if (reduced) 0 else HuiMotion.ExpandMs
                                AnimatedVisibility(searching, enter = expandVertically(tween(duration)) + fadeIn(tween(duration)),
                                    exit = shrinkVertically(tween(duration)) + fadeOut(tween(duration))) {
                                    val request = remember { FocusRequester() }
                                    OutlinedTextField(query, { query = it }, singleLine = true, shape = HuiShapes.card,
                                        label = { Text("搜索项目、分支或最近文件") }, trailingIcon = {
                                            if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Outlined.Close, "清空搜索") }
                                        }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp).focusRequester(request))
                                    LaunchedEffect(Unit) { request.requestFocus() }
                                }
                            }
                        }
                        if (projects.isEmpty()) item("noMatch") {
                            HuiEmptyState("没有匹配的项目", "试试项目名称、分支名或文件名。", HuiIllustrationKind.PROJECTS, "清除筛选", ::closeSearch)
                        }
                        if (projects.isNotEmpty() && state.active != null && projects.none { it.id == state.active.id }) {
                            item("otherProject") { Text("当前对话项目为「${focus?.name.orEmpty()}」，清除搜索可切换。", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant) }
                        }
                        items(projects, key = { "project:${it.id}" }, contentType = { "workspace" }) { project ->
                            val item = (if (reduced) Modifier else Modifier.animateItem())
                                .then(if (query.isBlank() && projects.size <= 5) Modifier.orbitReveal(1 + projects.indexOf(project).coerceIn(0, 4)) else Modifier)
                            ProjectRow(project, state.active?.id == project.id, sharedTitleModifier(project.id), item,
                                onOpen = { onOpenProject(project.id) }, onPin = { onPin(project) }, onRename = { edit(project) },
                                onRemove = { clearError(); removing = project.id })
                        }
                    } else if (!state.loading && state.error == null) {
                        item("guide") { FirstProjectGuide(onOpenModels, onOpenEnv) }
                    }
                    if (!wide && recent.isNotEmpty() && query.isBlank()) item("recent") { Box(Modifier.orbitReveal(3)) { latest() } }
                }
            }
        }
    }
    if (showName) {
        val valid = name.trim().length in 1..80 && name.none(Char::isISOControl)
        AlertDialog(onDismissRequest = { if (!state.saving) showName = false }, shape = HuiShapes.dialog,
            title = { Text(if (editing == null) "新建项目" else "重命名项目") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (editing == null) "项目保存在本机，创建后直接进入对话。" else "只修改显示名称，不移动项目文件。")
                    val request = remember { FocusRequester() }
                    OutlinedTextField(name, { name = it }, enabled = !state.saving, singleLine = true,
                        isError = name.isNotEmpty() && !valid, label = { Text("项目名称") },
                        supportingText = { Text("${name.trim().length} / 80") }, modifier = Modifier.fillMaxWidth().focusRequester(request))
                    LaunchedEffect(Unit) { request.requestFocus() }
                    state.mutationError?.let { Text(it, color = c.error) }
                }
            }, confirmButton = {
                Button(onClick = { onSave(editing, name.trim()) { showName = false; closeSearch() } }, enabled = valid && !state.saving) {
                    Text(if (state.saving) "正在保存…" else if (editing == null) "创建并打开" else "保存")
                }
            }, dismissButton = { TextButton(onClick = { showName = false; clearError() }, enabled = !state.saving) { Text("取消") } })
    }
    state.projects.firstOrNull { it.id == removing }?.let { project ->
        AlertDialog(onDismissRequest = { if (!state.saving) removing = null }, title = { Text("从列表移除？") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("「${project.name}」的本机文件会保留，但从列表移除后，无法再通过此入口访问。")
                state.mutationError?.let { Text(it, color = c.error) }
            } }, confirmButton = {
                Button(onClick = { onRemove(project.id) { removing = null; closeSearch() } }, enabled = !state.saving,
                    colors = ButtonDefaults.buttonColors(containerColor = c.error)) { Text("移除项目") }
            }, dismissButton = { TextButton({ removing = null; clearError() }, enabled = !state.saving) { Text("取消") } })
    }
}

@Composable
private fun HuiManagerBridgeCard(
    snapshot: HuiManagerSnapshot,
    onOpen: (HuiManagerDestination) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val status = if (snapshot.rootAvailable) "Root 已就绪" else "Root 未就绪"
    val detail = buildList {
        add(status)
        snapshot.kernelVersion?.takeIf { it.isNotBlank() }?.let { add("内核 $it") }
        add("模块 ${snapshot.moduleCount}")
        add("超级用户 ${snapshot.superuserCount}")
    }.joinToString("  ·  ")
    Surface(
        color = c.primaryContainer.copy(alpha = .52f),
        shape = HuiShapes.card,
        border = BorderStroke(1.dp, c.primary.copy(alpha = .25f)),
    ) {
        Column(Modifier.padding(horizontal = 15.dp, vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.Hub, null, tint = c.primary)
                Column(Modifier.weight(1f)) {
                    Text("HUI 管理器状态", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = { onOpen(HuiManagerDestination.ENVIRONMENT_DETECT) }) { Text("诊断") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ManagerBridgeAction("Root", HuiManagerDestination.ROOT_ACQUISITION, onOpen, Modifier.weight(1f))
                ManagerBridgeAction("模块", HuiManagerDestination.MODULES, onOpen, Modifier.weight(1f))
                ManagerBridgeAction("扩展", HuiManagerDestination.SUSFS, onOpen, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ManagerBridgeAction(
    label: String,
    destination: HuiManagerDestination,
    onOpen: (HuiManagerDestination) -> Unit,
    modifier: Modifier,
) {
    OutlinedButton(onClick = { onOpen(destination) }, modifier = modifier, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ResumeCard(project: ProjectMeta?, last: ChatSessionMeta?, saving: Boolean, start: () -> Unit) {
    val white = Color.White
    BoxWithConstraints(Modifier.fillMaxWidth().orbitSurface(OrbitSurface.Hero, 27.dp)) {
        val artwork = maxWidth >= 276.dp && LocalDensity.current.fontScale <= 1.45f
        OrbitHeroBackdrop(Modifier.matchParentSize(), showMascot = artwork)
        Column(Modifier.fillMaxWidth(if (artwork) .635f else 1f).heightIn(min = if (artwork) 216.dp else 0.dp).padding(start = 22.dp, end = 12.dp, top = 22.dp, bottom = 20.dp), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.size(7.dp).background(Color(0xFF88F1DC), CircleShape))
                Text(if (project == null) "本机工作台" else if (last != null) "继续上次对话" else "最近打开",
                    color = LocalOrbitPalette.current.heroMuted, style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(10.dp))
            Text(project?.name ?: "开始新项目", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                color = white, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(last?.title ?: if (project == null) "让 HUI 和你一起写代码" else "在项目中开始对话", style = MaterialTheme.typography.bodySmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis, color = LocalOrbitPalette.current.heroMuted)
            Spacer(Modifier.height(18.dp))
            Button(start, enabled = !saving, colors = ButtonDefaults.buttonColors(containerColor = white, contentColor = Color(0xFF263696)),
                modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                Text(if (project == null) "新建项目" else if (last != null) "继续对话" else "打开项目", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(8.dp)); Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun SetupStrip(state: ProjectUiState, models: () -> Unit, env: () -> Unit, permissions: () -> Unit) {
    val envText = when {
        state.shizukuStatus == null -> "检测中"
        state.envReady -> "已就绪"
        else -> when (state.rootfs.status) {
            RootfsStatus.READY -> "待验证"
            RootfsStatus.DOWNLOADING -> "下载中"
            RootfsStatus.EXTRACTING -> "解包中"
            RootfsStatus.VERIFYING -> "校验中"
            RootfsStatus.FAILED -> "安装失败"
            else -> "未安装"
        }
    }
    val access = when (state.shizukuStatus) {
        null -> "检测中"
        ShizukuStatus.AUTHORIZED -> "已授权"
        ShizukuStatus.NOT_AUTHORIZED -> "未授权"
        ShizukuStatus.NOT_INSTALLED -> "未安装"
        ShizukuStatus.NOT_RUNNING -> "未启动"
        ShizukuStatus.UNAVAILABLE -> "不可用"
    }
    val c = MaterialTheme.colorScheme
    val large = LocalDensity.current.fontScale > 1.35f
    @Composable fun tile(modifier: Modifier, icon: HuiGlyphKey, title: String, sub: String, ink: Color, action: () -> Unit) {
        val tone = when (icon) { HuiGlyphKey.Models -> OrbitTone.Indigo; HuiGlyphKey.Terminal -> OrbitTone.Aqua; else -> OrbitTone.Violet }
        val orbit = LocalOrbitPalette.current
        Box(modifier.heightIn(min = 58.dp).orbitSurface(OrbitSurface.Raised, 19.dp).clickable(onClick = action)) {
            if (large) Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                OrbitTile(icon, tone, size = 36.dp); Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = orbit.ink)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = orbit.muted)
            } else Row(Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                OrbitTile(icon, tone, size = 34.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, color = orbit.ink, maxLines = 1)
                    Text(sub, style = MaterialTheme.typography.labelSmall, color = orbit.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    @Composable fun tiles(modifier: Modifier) {
        tile(modifier, HuiGlyphKey.Models, "模型", "路由配置", c.primary, models)
        tile(modifier, HuiGlyphKey.Terminal, "环境", envText, c.tertiary, env)
        tile(modifier, HuiGlyphKey.Shield, "Shizuku", access, c.secondary, permissions)
    }
    if (large) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { tiles(Modifier.fillMaxWidth()) }
    else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { tiles(Modifier.weight(1f)) }
}

@Composable
private fun FirstProjectGuide(onOpenModels: () -> Unit, onOpenEnv: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.padding(top = 15.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("首次使用", style = MaterialTheme.typography.titleMedium)
        Surface(color = c.surface, shape = HuiShapes.card, border = BorderStroke(1.dp, c.outlineVariant.copy(alpha = .55f))) {
            Column {
                GuideRow("01", "连接模型", "选择提供商，配置对话模型", onOpenModels)
                HorizontalDivider(Modifier.padding(start = 60.dp), color = c.outlineVariant.copy(alpha = .55f))
                GuideRow("02", "准备编码环境", "需要终端或运行测试时再安装", onOpenEnv)
            }
        }
    }
}

@Composable
private fun GuideRow(index: String, title: String, detail: String, click: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        Text(index, color = c.primary, style = HuiCodeTextStyle, modifier = Modifier.background(c.primaryContainer, RoundedCornerShape(11.dp)).padding(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        HuiGlyph(HuiGlyphKey.Chevron, Modifier.size(18.dp), c.onSurfaceVariant)
    }
}

@Composable
private fun ProjectRow(project: ProjectMeta, active: Boolean, titleModifier: Modifier, modifier: Modifier,
                       onOpen: () -> Unit, onPin: () -> Unit, onRename: () -> Unit, onRemove: () -> Unit) {
    val c = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    val file = project.recentFiles.firstOrNull()?.substringAfterLast('/')?.substringAfterLast('\\')
    val orbit = LocalOrbitPalette.current
    val tones = listOf(OrbitTone.Indigo, OrbitTone.Violet, OrbitTone.Aqua, OrbitTone.Peach)
    val tone = tones[((project.id.hashCode().toLong() and 0x7fffffffL) % tones.size.toLong()).toInt()]
    Box(modifier.fillMaxWidth().orbitSurface(if (active) OrbitSurface.Soft else OrbitSurface.Raised, 21.dp)
        .border(if (active) 1.1.dp else .7.dp, if (active) orbit.indigo.copy(alpha = .55f) else orbit.hairline.copy(alpha = .66f), RoundedCornerShape(21.dp))
        .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "打开项目", onClick = onOpen)) {
        Row(Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OrbitTile(HuiGlyphKey.Folder, tone, size = 44.dp)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (project.pinned) { Icon(Icons.Rounded.PushPin, "已置顶", Modifier.size(15.dp), tint = c.primary); Spacer(Modifier.width(5.dp)) }
                    Text(project.name, modifier = Modifier.weight(1f, fill = false).then(titleModifier), style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    HuiGlyph(HuiGlyphKey.Branch, Modifier.size(15.dp), c.onSurfaceVariant)
                    Text(listOfNotNull(project.branch.ifBlank { "未指定" }, file).joinToString("  ·  "), style = MaterialTheme.typography.bodySmall,
                        color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val detail = listOfNotNull(if (active) "当前项目" else null, if (project.offlineOnly == true) "仅离线" else null, project.modelOverride)
                if (detail.isNotEmpty()) Text(detail.joinToString(" · "), color = orbit.indigoOnSoft, style = MaterialTheme.typography.labelMedium)
            }
            Box {
                IconButton({ expanded = true }) { Icon(Icons.Outlined.MoreVert, "管理项目 ${project.name}", tint = c.onSurfaceVariant) }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem({ Text(if (project.pinned) "取消置顶" else "置顶项目") }, { expanded = false; onPin() }, leadingIcon = { Icon(Icons.Outlined.PushPin, null) })
                    DropdownMenuItem({ Text("重命名") }, { expanded = false; onRename() }, leadingIcon = { Icon(Icons.Outlined.Edit, null) })
                    DropdownMenuItem({ Text("从列表移除", color = c.error) }, { expanded = false; onRemove() }, leadingIcon = { Icon(Icons.Outlined.RemoveCircleOutline, null, tint = c.error) })
                }
            }
        }
    }
}

@Composable
private fun SessionRow(session: ChatSessionMeta, time: String, click: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OrbitTile(HuiGlyphKey.Chat, OrbitTone.Indigo, size = 35.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(session.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("$time  ·  ${session.turns} 轮" + if (session.hasAttachments) "  ·  含附件" else "", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        Box(Modifier.size(29.dp).clip(CircleShape).background(LocalOrbitPalette.current.softTop), contentAlignment = Alignment.Center) {
            HuiGlyph(HuiGlyphKey.Chevron, Modifier.size(16.dp), c.primary)
        }
    }
}
