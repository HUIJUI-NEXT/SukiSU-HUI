package com.hui.agent.ui.screens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hui.agent.AppContainer
import com.hui.agent.core.agent.*
import com.hui.agent.core.model.protocol.Usage
import com.hui.agent.core.storage.ProjectMeta
import com.hui.agent.ui.components.*
import com.hui.agent.ui.state.OpenSessionBus
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.HuiMotion
import com.hui.agent.ui.theme.LocalReduceMotion
import com.hui.agent.ui.theme.LocalOrbitPalette
import com.hui.agent.ui.theme.OrbitPalette
import com.hui.agent.ui.theme.rememberHuiHaptics
import com.hui.agent.ui.viewmodel.AgentViewModel
import com.hui.agent.ui.viewmodel.ChatAttachment
import com.hui.agent.ui.viewmodel.HuiViewModelFactory
import kotlinx.coroutines.delay
import kotlin.math.abs

private const val PAGE_MESSAGES = 50

/** 头部不订阅流式正文。 */
@Immutable
internal data class AgentHeaderUi(
    val sessionId: String,
    val status: TurnStatus,
    val route: RouteInfo?,
    val lastUsage: Usage?,
    val error: String?,
    val canResume: Boolean,
    val turn: Int,
    val planIndex: Int,
    val messageCount: Int,
)

private enum class Panel { Details, History, Budget, Mode, Steps, Attach }
private data class SwitchChat(val id: String? = null, val draftId: String? = null)

@Composable
fun AgentChatScreen(
    container: AppContainer,
    project: ProjectMeta?,
    onOpenEditor: () -> Unit,
    onOpenTerminal: () -> Unit,
    onGoPermissions: () -> Unit,
    onGoModels: () -> Unit,
    onOpenProjects: () -> Unit,
    titleModifier: Modifier = Modifier,
) {
    val drafts = rememberSaveable(saver = ChatDrafts.Saver) { ChatDrafts() }
    if (project == null) {
        HuiEmptyState(
            title = "先选择一个项目", description = "在项目页打开或创建项目，就可以开始对话。",
            kind = HuiIllustrationKind.CHAT, actionLabel = "选择项目", onAction = onOpenProjects,
        )
        return
    }
    val factory = remember(container) { HuiViewModelFactory(container) }
    val vm: AgentViewModel = viewModel(factory = factory)
    val state = vm.state.collectAsStateWithLifecycle()
    val ui by remember(state) {
        derivedStateOf {
            val s = state.value
            AgentHeaderUi(s.sessionId, s.status, s.route, s.lastUsage, s.error, s.canResume, s.turn, s.planIndex, s.messages.size)
        }
    }
    val currentSession by vm.currentSession.collectAsStateWithLifecycle()
    val sessionLoading by vm.sessionLoading.collectAsStateWithLifecycle()
    val banner by vm.banner.collectAsStateWithLifecycle()
    val confirmation by vm.confirmation.collectAsStateWithLifecycle()
    val haptics = rememberHuiHaptics()
    LifecycleResumeEffect(project.id, vm) {
        val requested = OpenSessionBus.consume(project.id)
        if (requested != null || vm.attachedProjectId != project.id) vm.attach(project, requested)
        onPauseOrDispose { }
    }
    LaunchedEffect(vm, haptics) { vm.haptics.collect { haptics(it) } }

    // 运行时和历史异步切换，不能把上一个项目的消息、附件或输入框挂到新项目。
    if (sessionLoading || vm.attachedProjectId != project.id || currentSession == null || ui.sessionId != currentSession) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val error = banner
            if (error == null || sessionLoading) HuiLoadingSkeleton(lines = 3)
            else Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(error, style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { vm.clearBanner(); vm.attach(project) }) { Text("重新打开项目") }
                TextButton(onClick = onOpenProjects) { Text("选择其他项目") }
            }
        }
        return
    }
    key(project.id, ui.sessionId) {
        ChatSession(
            container, vm, project, ui, state, drafts, banner,
            titleModifier, onOpenEditor, onOpenTerminal, onGoPermissions, onGoModels, onOpenProjects,
        )
    }
    confirmation?.let { request ->
        key(request.requestId) {
            HuiConfirmationSheet(
                request = request, onApprove = vm::approveConfirmation, onReject = vm::rejectConfirmation,
                onDryRun = vm::dryRunConfirmation, onDismiss = vm::dismissConfirmation,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ChatSession(
    container: AppContainer,
    vm: AgentViewModel,
    project: ProjectMeta,
    ui: AgentHeaderUi,
    turn: State<TurnState>,
    drafts: ChatDrafts,
    banner: String?,
    titleModifier: Modifier,
    onOpenEditor: () -> Unit,
    onOpenTerminal: () -> Unit,
    onGoPermissions: () -> Unit,
    onGoModels: () -> Unit,
    onOpenProjects: () -> Unit,
) {
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val mode by vm.sessionMode.collectAsStateWithLifecycle()
    val attachments by vm.attachments.collectAsStateWithLifecycle()
    val budget by vm.budgetSnapshot.collectAsStateWithLifecycle()
    val checkpoints by vm.checkpoints.collectAsStateWithLifecycle()
    val restoreNotice by vm.restoreNotice.collectAsStateWithLifecycle()
    val steps by remember(turn) { derivedStateOf { turn.value.steps } }
    val plan by remember(turn) { derivedStateOf { turn.value.plan } }
    val proposal by remember(turn) { derivedStateOf { turn.value.pendingProposal } }
    val compactions by remember(turn) { derivedStateOf { turn.value.compactions } }
    val shadowPlans by remember(turn) { derivedStateOf { turn.value.shadowPlans } }
    val focus = LocalFocusManager.current
    val inputFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val reduced = LocalReduceMotion.current
    val colors = MaterialTheme.colorScheme
    val sessionId = ui.sessionId
    val title = sessions.firstOrNull { it.id == sessionId }?.title?.takeIf { it.isNotBlank() } ?: "新对话"
    val checkpoint = checkpoints.lastOrNull { it.sessionId == sessionId }
    val busy = ui.status.inProgress()
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    var pendingSwitch by remember { mutableStateOf<SwitchChat?>(null) }
    var viewerAtt by remember { mutableStateOf<AttachmentUi?>(null) }
    var editStep by remember(ui.turn) { mutableStateOf<Int?>(null) }
    var checkpointDialog by remember { mutableStateOf<Checkpoint?>(null) }
    var branchDialog by remember { mutableStateOf<Checkpoint?>(null) }
    var pageSize by rememberSaveable { mutableIntStateOf(PAGE_MESSAGES) }
    var denseTimeline by rememberSaveable { mutableStateOf(false) }
    var timelineOpen by rememberSaveable(ui.turn) { mutableStateOf(false) }
    val showChatHome = ui.messageCount == 0 && steps.isEmpty() && proposal == null && plan.isEmpty() && !busy
    val scroll = rememberChatScroll(turn, enabled = !showChatHome)
    val input = remember {
        val saved = drafts[project.id, sessionId]
        mutableStateOf(TextFieldValue(saved, TextRange(saved.length)))
    }
    fun updateInput(value: TextFieldValue) {
        input.value = value
        drafts[project.id, sessionId] = value.text
    }
    fun fillIn(text: String) {
        val original = input.value.text
        val combined = if (original.isBlank()) text else original.trimEnd() + "\n" + text
        updateInput(TextFieldValue(combined, TextRange(combined.length)))
        inputFocus.requestFocus()
        keyboard?.show()
    }
    fun openPanel(next: Panel) {
        focus.clearFocus()
        panel = next
    }
    fun switchNow(target: SwitchChat) {
        if (target.id != null) vm.openConversation(target.id)
        else {
            vm.newConversation()
            val newId = vm.currentSession.value
            if (target.draftId != null && newId != null && newId != sessionId) {
                drafts[project.id, newId] = drafts[project.id, target.draftId]
                drafts[project.id, target.draftId] = ""
            }
        }
    }
    fun requestSwitch(target: SwitchChat) {
        panel = null
        focus.clearFocus()
        if (target.id == sessionId) return
        if (busy || attachments.isNotEmpty()) pendingSwitch = target else switchNow(target)
    }
    fun copy(text: String) {
        clipboard.setText(AnnotatedString(text))
        if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
    }
    fun acceptFiles(uris: List<Uri>) {
        if (uris.isNotEmpty() && vm.attachedProjectId == project.id && vm.currentSession.value == sessionId) vm.addAttachments(uris)
    }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { acceptFiles(it) }
    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val data = result.data ?: return@rememberLauncherForActivityResult
        val uris = buildList {
            data.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i)?.uri?.let { add(it) } }
            if (isEmpty()) data.data?.let { add(it) }
        }
        acceptFiles(uris)
    }
    fun pickDocuments(type: String) {
        runCatching { pickFiles.launch(arrayOf(type)) }.onFailure { Toast.makeText(context, "无法打开文件选择器", Toast.LENGTH_SHORT).show() }
    }
    LaunchedEffect(panel) { if (panel == Panel.History) vm.refreshSessions() }
    LaunchedEffect(banner) {
        if (banner == "已新开对话" || banner?.startsWith("已载入旧对话") == true) {
            delay(2400)
            if (vm.banner.value == banner) vm.clearBanner()
        }
    }

    // 使用真实的列表索引订阅每一项，流式追加正文时只重组最后一条。
    val lastId by remember(turn) { derivedStateOf { turn.value.messages.lastOrNull()?.id } }
    val messageKeys = remember(turn, ui.messageCount, lastId) { turn.value.messages.map { it.id to it.role } }
    val firstMessage = (messageKeys.size - pageSize).coerceAtLeast(0)
    val earlier = firstMessage > 0
    val initialCount = remember { ui.messageCount }
    val timelineIndex = (if (compactions.isEmpty()) 0 else 1) + (if (earlier) 1 else 0) + messageKeys.size - firstMessage
    val drawerOpen = panel == Panel.Steps
    val edgeSwipe = Modifier.pointerInput(Unit) {
        // 在父级只观察手势，不覆盖左右两侧的按钮和消息选择区域。
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.position.x > 24.dp.toPx()) return@awaitEachGesture
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pointer = event.changes.singleOrNull() ?: break
                if (!pointer.pressed) break
                val delta = pointer.position - down.position
                if (abs(delta.y) > 20.dp.toPx() || delta.x < 0) break
                if (delta.x > 42.dp.toPx()) { openPanel(Panel.Steps); break }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= 900.dp && LocalDensity.current.fontScale <= 1.25f
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center) {
        Column(Modifier.weight(1f).widthIn(min = if (wide) 520.dp else 0.dp, max = if (wide) 704.dp else 760.dp).fillMaxHeight()) {
            ChatHeader(
                project.name, title, titleModifier, budget,
                onDetails = { openPanel(Panel.Details) }, onBudget = { openPanel(Panel.Budget) },
                onNew = { requestSwitch(SwitchChat()) }, onHistory = { openPanel(Panel.History) },
            )
            HuiRouteSwitchToast(route = ui.route)
            when {
                restoreNotice != null -> ChatNotice(restoreNotice.orEmpty(), vm::clearRestoreNotice)
                banner != null -> ChatNotice(banner, vm::clearBanner)
            }
            HuiCardCurveAccent(Modifier.fillMaxWidth().padding(horizontal = 18.dp), active = busy)
            Box(Modifier.weight(1f).fillMaxWidth().then(edgeSwipe)) {
                LazyColumn(
                    state = scroll.list, modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = if (LocalDensity.current.fontScale > 1.4f) 12.dp else 18.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (showChatHome) item(key = "home", contentType = "chat-home") {
                        ChatHome(
                            projectId = project.id, onPick = ::fillIn,
                            recent = sessions.firstOrNull { it.id != sessionId && it.messageCount > 0 },
                            onOpenSession = { requestSwitch(SwitchChat(id = it)) },
                            modifier = Modifier.chatLiveEntrance(!busy && !reduced),
                        )
                    }
                    if (compactions.isNotEmpty()) item(key = "compactions", contentType = "compaction") {
                        HuiCompactionBar(compactions)
                    }
                    if (earlier) item(key = "earlier", contentType = "load-earlier") {
                        TextButton(onClick = { scroll.following = false; pageSize += PAGE_MESSAGES }, modifier = Modifier.fillMaxWidth()) {
                            Text("加载更早的 ${minOf(PAGE_MESSAGES, firstMessage)} 条消息")
                        }
                    }
                    items(
                        count = messageKeys.size - firstMessage,
                        key = { messageKeys[it + firstMessage].first },
                        contentType = { "message:${messageKeys[it + firstMessage].second}" },
                    ) { index ->
                        val position = index + firstMessage
                        val message by remember(turn, position) { derivedStateOf { turn.value.messages.getOrNull(position) } }
                        message?.let { m ->
                            MessageBubble(
                                m = m, onCopy = ::copy, onOpenAttachment = { viewerAtt = it },
                                onInsertCode = { copy(it); onOpenEditor() }, onQuote = ::fillIn,
                                onBranch = if (checkpoint == null) null else ({ branchDialog = checkpoint }),
                                    modifier = (if (reduced) Modifier else Modifier.huiItemPlacement(this))
                                        .chatLiveEntrance(busy && position >= initialCount && position == messageKeys.lastIndex),
                            )
                        }
                    }
                    if (steps.isNotEmpty()) {
                        item(key = "timeline-${ui.turn}", contentType = "timeline-node") {
                            Column(Modifier.fillMaxWidth().orbitSurface(if (timelineOpen) OrbitSurface.Raised else OrbitSurface.Soft, 19.dp).padding(vertical = 3.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Row(
                                        Modifier.weight(1f).clickable {
                                            if (!timelineOpen) scroll.following = false
                                            timelineOpen = !timelineOpen
                                        }.heightIn(min = 52.dp).padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        val p = LocalOrbitPalette.current
                                        Box(Modifier.size(29.dp).clip(RoundedCornerShape(9.dp)).background(p.indigoSoft), contentAlignment = Alignment.Center) {
                                            HuiGlyph(HuiGlyphKey.Steps, Modifier.size(17.dp), p.indigoOnSoft)
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Text("执行步骤 · ${steps.size}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        HuiGlyph(if (timelineOpen) HuiGlyphKey.Down else HuiGlyphKey.Chevron, Modifier.size(18.dp), colors.onSurfaceVariant)
                                    }
                                    if (timelineOpen) TextButton(onClick = { denseTimeline = !denseTimeline }) { Text(if (denseTimeline) "标准" else "紧凑") }
                                    TextButton(onClick = { openPanel(Panel.Steps) }) { Text("目录") }
                                }
                                AnimatedVisibility(timelineOpen) { OrbitActivityLine(active = busy, modifier = Modifier.padding(horizontal = 12.dp)) }
                            }
                        }
                        if (timelineOpen) items(steps, key = { "step:${ui.turn}:${it.index}" }, contentType = { "step" }) { step ->
                            Box(Modifier.fillMaxWidth().pointerInput(Unit) {
                                // 只处理双指缩放，避免 transformable 抢走单指列表滚动。
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    var zoom = 1f
                                    do {
                                        val event = awaitPointerEvent()
                                        if (event.changes.count { it.pressed } >= 2) {
                                            zoom *= event.calculateZoom()
                                            if (zoom > 1.08f || zoom < .94f) {
                                                denseTimeline = zoom > 1f
                                                break
                                            }
                                        }
                                    } while (event.changes.any { it.pressed })
                                }
                            }) {
                                HuiStepTimeline(
                                    steps = listOf(step), dense = denseTimeline, shadowPlans = shadowPlans,
                                    onToggleStep = { scroll.following = false; vm.toggleStep(it) },
                                    onToggleTool = { scroll.following = false; vm.toggleTool(it) },
                                    onRetryTool = { vm.retryLast() }, onStepLongPress = { editStep = it },
                                )
                            }
                        }
                    }
                    if (plan.isNotEmpty()) item(key = "plan-${ui.turn}", contentType = "plan") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("执行计划 ${ui.planIndex + 1}/${plan.size}", style = MaterialTheme.typography.titleSmall)
                            for (line in plan) Text("• $line", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        }
                    }
                    if (checkpoint != null) item(key = "checkpoint:${checkpoint.id}", contentType = "checkpoint") {
                        Row(
                            Modifier.fillMaxWidth().combinedClickable(
                                onClick = { checkpointDialog = checkpoint }, onLongClick = { branchDialog = checkpoint },
                                onLongClickLabel = "从此分支",
                            ).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                        ) {
                            HuiGlyph(HuiGlyphKey.Branch, Modifier.size(16.dp), colors.primary)
                            Spacer(Modifier.width(6.dp))
                            Text("第 ${checkpoint.turn} 轮检查点 · 恢复或分支", style = MaterialTheme.typography.labelMedium, color = colors.primary)
                        }
                    }
                    if (ui.error != null || (ui.canResume && !busy)) item(key = "error-${ui.turn}", contentType = "notice") {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            SelectionContainer { Text(ui.error ?: "上一轮已中断，可重试或发送新任务。", style = MaterialTheme.typography.bodyMedium, color = if (ui.error == null) colors.onSurfaceVariant else colors.error) }
                            if (!busy) TextButton(onClick = { vm.retryLast(); scroll.latest() }) { Text("重试上一轮") }
                        }
                    }
                    proposal?.let { p ->
                        item(key = "proposal:${p.proposalId}", contentType = "proposal") {
                            ChatProposal(p, onReject = { vm.rejectProposal() }, onReview = { vm.acceptProposal() }, modifier = Modifier.chatLiveEntrance(true))
                        }
                    }
                    if (!showChatHome) item(key = "end", contentType = "end") { Spacer(Modifier.height(1.dp)) }
                }
                if (!showChatHome) ChatJumpButton(scroll, proposal != null, Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp))
            }
            ChatComposer(
                input = input, onInput = ::updateInput, inputFocus = inputFocus, ui = ui,
                attachments = attachments, onAttachment = { viewerAtt = it }, onRemove = vm::removeAttachment,
                onAttach = { openPanel(Panel.Attach) }, onTools = { openPanel(Panel.Details) },
                onSteps = { openPanel(Panel.Steps) }, onProposal = scroll::latest,
                onPause = { vm.pause() }, onResume = { vm.resume() }, onStop = { vm.cancel() },
                onSend = {
                    if (vm.attachedProjectId == project.id && vm.currentSession.value == sessionId && vm.send(input.value.text.trim())) {
                        updateInput(TextFieldValue())
                        vm.clearAttachments()
                        focus.clearFocus()
                        scroll.latest()
                    }
                },
            )
        }
        }
        if (wide) {
            Box(Modifier.width(1.dp).fillMaxHeight().background(colors.outlineVariant.copy(alpha = .58f)))
            ChatCompanion(
                project = project, ui = ui, budget = budget, mode = mode, onMode = { openPanel(Panel.Mode) }, sessions = sessions, checkpoints = checkpoints,
                busy = busy, onOpenSession = { requestSwitch(SwitchChat(id = it)) }, onHistory = { openPanel(Panel.History) },
                onDetails = { openPanel(Panel.Details) }, onBudget = { openPanel(Panel.Budget) }, onModels = onGoModels,
                onEditor = onOpenEditor, onTerminal = onOpenTerminal, modifier = Modifier.width(324.dp).fillMaxHeight().padding(start = 18.dp, end = 18.dp),
            )
        }
        if (drawerOpen) {
            BackHandler { panel = null }
            Box(Modifier.fillMaxSize().background(colors.scrim.copy(alpha = .32f)).clickable { panel = null })
            HuiStepDrawer(
                visible = true, steps = steps, onDismiss = { panel = null },
                modifier = Modifier.align(Alignment.CenterStart).chatLiveEntrance(true),
                onJump = { stepIndex ->
                    panel = null
                    val offset = steps.indexOfFirst { it.index == stepIndex }
                    if (offset >= 0) {
                        timelineOpen = true
                        if (!steps[offset].expanded) vm.toggleStep(stepIndex)
                        scroll.jumpToStep(timelineIndex + 1 + offset)
                    }
                },
            )
        }
    }

    val closePanel = { panel = null }
    if (panel == Panel.Details) ChatDetails(
        project.name, title, ui, budget, mode, steps.size,
        onDismiss = closePanel, onMode = { panel = Panel.Mode }, onBudget = { panel = Panel.Budget },
        onModels = { closePanel(); onGoModels() }, onSteps = { panel = Panel.Steps },
        onEditor = { closePanel(); onOpenEditor() }, onTerminal = { closePanel(); onOpenTerminal() },
        onPermissions = { closePanel(); onGoPermissions() }, onProjects = { closePanel(); onOpenProjects() },
    )
    if (panel == Panel.Mode) ChatModeDialog(mode, onChange = { vm.setSessionMode(it); closePanel() }, onDismiss = closePanel)
    if (panel == Panel.Budget) HuiBudgetPanel(snapshot = budget, onClose = closePanel)
    if (panel == Panel.History) SessionListDialog(
        project, sessions, sessionId, drafts, onDismiss = closePanel,
        onNew = { requestSwitch(SwitchChat()) }, onPick = { requestSwitch(SwitchChat(id = it)) },
        onRecoverDraft = { requestSwitch(SwitchChat(draftId = it)) },
        onDelete = { id ->
            if (id == sessionId) closePanel()
            vm.deleteConversation(id)
            if (id == sessionId) updateInput(TextFieldValue()) else drafts[project.id, id] = ""
        },
        onRename = vm::renameConversation, onExport = { closePanel(); vm.exportConversation(it) },
    )
    pendingSwitch?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingSwitch = null },
            title = { Text(if (target.id == null) "新开对话？" else "切换对话？") },
            text = { Text(buildString {
                if (busy) append("这将中止当前任务。")
                if (attachments.isNotEmpty()) append("未发送的附件将从输入框移除。")
                append("文字草稿会保留在本项目中。")
            }) },
            confirmButton = { TextButton(onClick = { pendingSwitch = null; switchNow(target) }) { Text("继续切换") } },
            dismissButton = { TextButton(onClick = { pendingSwitch = null }) { Text("取消") } },
        )
    }
    editStep?.let { idx ->
        steps.firstOrNull { it.index == idx }?.let { step ->
            HuiStepEditSheet(
                step = step, onDismiss = { editStep = null },
                onRetryStep = { vm.retryStep(idx) }, onSkipStep = { vm.skipStep(idx) },
                onCopyParams = { container.auditStore.audit("StepParamsCopied", mapOf("step" to idx)) },
                onInsertIntervention = { text -> vm.insertIntervention(idx, text) },
            )
        }
    }
    checkpointDialog?.let { cp ->
        ChatCheckpointDialog(cp, !busy, onDismiss = { checkpointDialog = null },
            onRestore = { checkpointDialog = null; vm.restoreCheckpoint(cp.id) },
            onBranch = { checkpointDialog = null; branchDialog = cp })
    }
    branchDialog?.let { cp ->
        HuiBranchDialog(
            title = "从检查点分支？", detail = "将以第 ${cp.turn} 轮的检查点创建独立工作区和新会话，原会话和文件保持不变。",
            onConfirm = { vm.branchFromCheckpoint(cp.id); branchDialog = null }, onDismiss = { branchDialog = null },
        )
    }
    viewerAtt?.let { att -> AttachmentViewerDialog(att, onDismiss = { viewerAtt = null }) }
    val showAttachMenu = panel == Panel.Attach
    if (showAttachMenu) ChatActionsSheet("添加附件", closePanel) {
        Text("已选 ${attachments.size}/${AgentViewModel.MAX_ATTACHMENTS} · 单个文件最多 50 MB", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        ChatAction(HuiGlyphKey.Media, "图片", "从系统相册选择") {
            closePanel()
            val intent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI).apply {
                setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*")
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { pickImages.launch(intent) }.onFailure { pickDocuments("image/*") }
        }
        ChatAction(HuiGlyphKey.Folder, "文件", "支持多选和任意文件格式") { closePanel(); pickDocuments("*/*") }
    }
}

@Composable
private fun ChatHeader(
    projectName: String,
    sessionTitle: String,
    titleModifier: Modifier,
    budget: BudgetSnapshot?,
    onDetails: () -> Unit,
    onBudget: () -> Unit,
    onNew: () -> Unit,
    onHistory: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val p = LocalOrbitPalette.current
    val compact = LocalDensity.current.fontScale > 1.35f
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 7.dp, bottom = 7.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        HuiMonogram(Modifier.size(36.dp))
        Spacer(Modifier.width(10.dp))
        Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(HuiShapes.card).clickable(onClickLabel = "对话与工具", onClick = onDetails).padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(projectName, modifier = titleModifier, style = MaterialTheme.typography.titleMedium, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(sessionTitle, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    HuiGlyph(HuiGlyphKey.Down, Modifier.size(14.dp), p.muted)
                }
            }
            HuiGlyph(HuiGlyphKey.More, Modifier.size(17.dp), p.faint)
        }
        if (budget != null && !compact) Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onBudget, role = androidx.compose.ui.semantics.Role.Button).semantics { contentDescription = "用量与预算" }, contentAlignment = Alignment.Center) {
            HuiBudgetRing(budget, Modifier.size(31.dp))
        }
        IconButton(onClick = onHistory) { Icon(Icons.Outlined.History, "选择旧对话 · 搜索历史", tint = p.muted) }
        FilledTonalIconButton(onClick = onNew) { Icon(Icons.Outlined.AddComment, "新开对话", tint = p.indigo, modifier = Modifier.size(21.dp)) }
    }
}

@Composable
private fun ChatComposer(
    input: State<TextFieldValue>,
    onInput: (TextFieldValue) -> Unit,
    inputFocus: FocusRequester,
    ui: AgentHeaderUi,
    attachments: List<ChatAttachment>,
    onAttachment: (AttachmentUi) -> Unit,
    onRemove: (String) -> Unit,
    onAttach: () -> Unit,
    onTools: () -> Unit,
    onSteps: () -> Unit,
    onProposal: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onSend: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val p = LocalOrbitPalette.current
    var active by remember { mutableStateOf(false) }
    val focusAnim = animateColorAsState(if (active) p.indigo.copy(alpha = .74f) else p.hairline, tween(if (LocalReduceMotion.current) 0 else HuiMotion.FadeMs), label = "composer-edge")
    val busy = ui.status.inProgress()
    val value = input.value
    val route = ui.route
    val canSend = value.text.isNotBlank() || attachments.isNotEmpty()
    Column(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 5.dp, bottom = 8.dp)
            .orbitSurface(OrbitSurface.Raised, 26.dp, glow = busy)
            .border(1.dp, focusAnim.value, RoundedCornerShape(26.dp)),
    ) {
        Column(Modifier.padding(start = 7.dp, end = 7.dp, top = 5.dp, bottom = 6.dp)) {
            if (attachments.isNotEmpty()) LazyRow(
                Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(attachments, key = { it.id }) { a ->
                    AttachmentThumbCard(a.toUi(), onRemove = { onRemove(a.id) }, onClick = { onAttachment(a.toUi()) }, size = 58.dp)
                }
            }
            BasicTextField(
                value = value, onValueChange = onInput, maxLines = if (attachments.isNotEmpty() || LocalDensity.current.fontScale > 1.35f) 3 else 5,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface), cursorBrush = SolidColor(colors.primary),
                modifier = Modifier.weight(1f, fill = false).fillMaxWidth().focusRequester(inputFocus).onFocusChanged { active = it.isFocused }
                    .semantics { contentDescription = "对话输入框" },
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(horizontal = 12.dp, vertical = 11.dp), contentAlignment = Alignment.CenterStart) {
                        if (value.text.isEmpty()) Text(
                            if (busy) "记下下一步，或等这一轮结束…" else if (attachments.isNotEmpty()) "补充关于这些文件的要求…" else "描述任务，粘贴错误，或输入 / 查看快捷任务…",
                            style = MaterialTheme.typography.bodyLarge, color = p.faint, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        inner()
                    }
                },
            )
            HorizontalDivider(color = p.hairline.copy(alpha = if (active) .75f else .44f), modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
            if (LocalDensity.current.fontScale > 1.4f) {
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onAttach, enabled = attachments.size < AgentViewModel.MAX_ATTACHMENTS, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.AttachFile, "添加附件（${attachments.size}/${AgentViewModel.MAX_ATTACHMENTS}）", tint = if (attachments.isEmpty()) p.muted else p.indigo)
                        }
                        Row(
                            Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(p.softTop)
                                .clickable(onClickLabel = "对话与工具", onClick = onTools).padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) { ComposerModeLabel(busy, ui, route, p); HuiGlyph(HuiGlyphKey.Down, Modifier.size(14.dp), p.muted) }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        ComposerActionRow(busy, ui, canSend, onProposal, onPause, onResume, onStop, onSteps, onSend, p, colors)
                    }
                }
            } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onAttach, enabled = attachments.size < AgentViewModel.MAX_ATTACHMENTS, modifier = Modifier.size(45.dp)) {
                    Icon(Icons.Outlined.AttachFile, "添加附件（${attachments.size}/${AgentViewModel.MAX_ATTACHMENTS}）", tint = if (attachments.isEmpty()) p.muted else p.indigo)
                }
                Row(
                    Modifier.weight(1f).heightIn(min = 45.dp).clip(RoundedCornerShape(13.dp)).background(p.softTop)
                        .clickable(onClickLabel = "对话与工具", onClick = onTools).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ComposerModeLabel(busy, ui, route, p)
                    Spacer(Modifier.width(3.dp))
                    HuiGlyph(HuiGlyphKey.Down, Modifier.size(14.dp), p.muted)
                }
                    Row(Modifier.fillMaxWidth()) {
                        ComposerActionRow(busy, ui, canSend, onProposal, onPause, onResume, onStop, onSteps, onSend, p, colors)
                    }
            }
            }
    }
    }
}

@Composable
private fun RowScope.ComposerModeLabel(busy: Boolean, ui: AgentHeaderUi, route: RouteInfo?, p: OrbitPalette) {
    if (busy) WorkIndicator(ui.status, Modifier.weight(1f, fill = false))
    else {
        Box(Modifier.size(6.dp).background(if (route == null) p.faint else p.aquaDeep, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(
            when { route == null -> "模型与工具"; route.degraded -> "已降级 · ${route.model}"; else -> route.model },
            Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge,
            color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RowScope.ComposerActionRow(
    busy: Boolean, ui: AgentHeaderUi, canSend: Boolean, onProposal: () -> Unit, onPause: () -> Unit,
    onResume: () -> Unit, onStop: () -> Unit, onSteps: () -> Unit, onSend: () -> Unit, p: OrbitPalette, colors: ColorScheme,
) {
    if (busy) {
        if (ui.status == TurnStatus.AWAITING_PROPOSAL) {
            TextButton(onClick = onProposal, modifier = Modifier.heightIn(min = 44.dp)) { Text("查看提案", color = p.indigo) }
        } else {
            val paused = ui.status == TurnStatus.PAUSED
            IconButton(onClick = if (paused) onResume else onPause, modifier = Modifier.size(46.dp).semantics { contentDescription = if (paused) "继续任务" else "在下一步前暂停" }) {
                HuiGlyph(if (paused) HuiGlyphKey.Resume else HuiGlyphKey.Pause)
            }
            FilledIconButton(onClick = onStop, colors = IconButtonDefaults.filledIconButtonColors(containerColor = colors.errorContainer, contentColor = colors.onErrorContainer),
                modifier = Modifier.size(46.dp).semantics { contentDescription = "停止任务" }) { HuiGlyph(HuiGlyphKey.Stop, Modifier.size(21.dp)) }
        }
    } else {
        IconButton(onClick = onSteps, modifier = Modifier.size(46.dp).semantics { contentDescription = "查看执行步骤" }) { HuiGlyph(HuiGlyphKey.Steps, Modifier.size(21.dp), p.muted) }
        Spacer(Modifier.width(2.dp))
        val sendBg = if (canSend) Brush.linearGradient(listOf(p.actionStart, p.actionEnd)) else androidx.compose.ui.graphics.SolidColor(p.softBottom)
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).background(sendBg)
            .clickable(enabled = canSend, role = androidx.compose.ui.semantics.Role.Button, onClick = onSend)
                        .semantics { contentDescription = "发送" },
            contentAlignment = Alignment.Center) {
            HuiGlyph(HuiGlyphKey.Send, Modifier.size(21.dp), if (canSend) p.onAction else p.faint)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MessageBubble(
    m: ChatMessageUi,
    onCopy: (String) -> Unit,
    onInsertCode: (String) -> Unit,
    onQuote: (String) -> Unit,
    onOpenAttachment: (AttachmentUi) -> Unit,
    onBranch: (() -> Unit)?,
    modifier: Modifier,
) {
    val user = m.role == "user"
    val colors = MaterialTheme.colorScheme
    val p = LocalOrbitPalette.current
    val large = LocalDensity.current.fontScale >= 1.4f
    var menu by remember(m.id) { mutableStateOf(false) }
    val copyText = m.text.ifBlank { m.attachments.joinToString("\n") { it.name } }
    if (user) {
        Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                val bubbleShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 22.dp, bottomEnd = 7.dp)
                Column(
                    Modifier.widthIn(max = if (large) maxWidth else maxWidth * .88f).clip(bubbleShape)
                        .background(Brush.linearGradient(listOf(p.bubbleStart, p.bubbleEnd)))
                        .border(.75.dp, Color.White.copy(alpha = .16f), bubbleShape)
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (m.attachments.isNotEmpty()) MessageAttachmentRow(m.attachments, onOpen = onOpenAttachment)
                    if (m.text.isNotBlank()) SelectionContainer {
                        Text(m.text, style = MaterialTheme.typography.bodyLarge, color = p.bubbleText)
                    }
                }
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                MessageQuickAction(HuiGlyphKey.Copy, "复制", large) { onCopy(copyText) }
                if (m.text.isNotBlank()) MessageQuickAction(HuiGlyphKey.Chat, "编辑", large) { onQuote(copyText) }
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(46.dp).semantics { contentDescription = "我的消息操作" }) {
                        HuiGlyph(HuiGlyphKey.More, Modifier.size(18.dp), p.muted)
                    }
                    MessageActions(menu, m, onCopy, onQuote, onBranch) { menu = false }
                }
            }
        }
    } else {
        Column(modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OrbitTile(if (m.role == "system") HuiGlyphKey.Settings else HuiGlyphKey.Agent,
                    if (m.role == "system") OrbitTone.Violet else OrbitTone.Indigo, size = 31.dp)
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(if (m.role == "system") "系统" else "HUI Agent", style = MaterialTheme.typography.titleSmall, color = p.ink)
                    if (!m.model.isNullOrBlank() && !large) {
                        Text(m.model ?: "", style = MaterialTheme.typography.labelSmall, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (m.streaming) {
                    Row(Modifier.clip(CircleShape).background(p.indigoSoft).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(5.dp).background(p.indigo, CircleShape))
                        Spacer(Modifier.width(5.dp))
                        Text("生成中", style = MaterialTheme.typography.labelSmall, color = p.indigoOnSoft, maxLines = 1)
                    }
                    Spacer(Modifier.width(3.dp))
                }
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(44.dp).semantics { contentDescription = "回复操作" }) {
                        HuiGlyph(HuiGlyphKey.More, Modifier.size(19.dp), p.muted)
                    }
                    MessageActions(menu, m, onCopy, onQuote, onBranch) { menu = false }
                }
            }
            Spacer(Modifier.height(7.dp))
            Column(
                Modifier.fillMaxWidth().orbitSurface(OrbitSurface.Raised, 21.dp, glow = m.streaming)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (m.attachments.isNotEmpty()) MessageAttachmentRow(m.attachments, onOpen = onOpenAttachment)
                if (m.text.isBlank() && m.streaming) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WorkIndicator(TurnStatus.THINKING)
                        Text("正在整理思路…", style = MaterialTheme.typography.bodyMedium, color = p.muted)
                    }
                } else {
                    HuiStreamingMarkdown(m.text, m.streaming, onInsertCode = onInsertCode, onCopy = onCopy)
                }
            }
            FlowRow(Modifier.fillMaxWidth()) {
                if (!m.streaming) {
                    MessageQuickAction(HuiGlyphKey.Copy, "复制回复", large) { onCopy(copyText) }
                    MessageQuickAction(HuiGlyphKey.Chat, "引用回复", large) { onQuote(copyText.trimEnd().prependIndent("> ") + "\n") }
                    if (onBranch != null) MessageQuickAction(HuiGlyphKey.Branch, "从此分支", large) { onBranch() }
                }
            }
        }
    }
}

@Composable
private fun MessageQuickAction(glyph: HuiGlyphKey, label: String, iconOnly: Boolean, onClick: () -> Unit) {
    val p = LocalOrbitPalette.current
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        modifier = Modifier.heightIn(min = 46.dp).semantics { contentDescription = label }) {
        HuiGlyph(glyph, Modifier.size(15.dp), p.muted)
        if (!iconOnly) {
            Spacer(Modifier.width(4.dp))
            Text(label.removeSuffix("回复").let { if (label == "从此分支") "分支" else it }, style = MaterialTheme.typography.labelSmall, color = p.muted)
        }
    }
}

@Composable
private fun MessageActions(
    open: Boolean,
    message: ChatMessageUi,
    onCopy: (String) -> Unit,
    onQuote: (String) -> Unit,
    onBranch: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    if (!open) return
    DropdownMenu(expanded = true, onDismissRequest = onDismiss) {
        val text = message.text.ifBlank { message.attachments.joinToString("\n") { it.name } }
        DropdownMenuItem(text = { Text("复制全文") }, onClick = { onDismiss(); onCopy(text) })
        DropdownMenuItem(text = { Text(if (message.role == "user") "再次编辑" else "引用回复") }, onClick = {
            onDismiss()
            onQuote(if (message.role == "user") text else text.prependIndent("> ") + "\n")
        })
        if (onBranch != null) DropdownMenuItem(text = { Text("从最近检查点分支") }, onClick = { onDismiss(); onBranch() })
    }
}
