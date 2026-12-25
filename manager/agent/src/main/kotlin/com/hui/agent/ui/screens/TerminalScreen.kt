package com.hui.agent.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hui.agent.AppContainer
import com.hui.agent.core.storage.ProjectMeta
import com.hui.agent.core.workspace.RootfsStatus
import com.hui.agent.ui.components.HuiBadge
import com.hui.agent.ui.components.HuiGlyph
import com.hui.agent.ui.components.HuiGlyphKey
import com.hui.agent.ui.components.HuiRegressionBadge
import com.hui.agent.ui.state.RegressionStatusBus
import com.hui.agent.ui.components.HuiEmptyState
import com.hui.agent.ui.components.HuiIllustrationKind
import com.hui.agent.ui.components.TerminalOutputView
import com.hui.agent.ui.components.TerminalShortcutBar
import com.hui.agent.ui.theme.HuiCodeTextStyle
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.LocalHuiSemanticColors
import com.hui.agent.ui.viewmodel.HuiViewModelFactory
import com.hui.agent.ui.viewmodel.TerminalViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun TerminalScreen(container: AppContainer, project: ProjectMeta?, onOpenProjects: () -> Unit) {
    if (project == null) {
        HuiEmptyState("还没有选择项目", "先在项目页打开一个项目，再使用内置终端。", HuiIllustrationKind.TERMINAL, "去项目页", onOpenProjects)
        return
    }
    val factory = remember { HuiViewModelFactory(container) }
    val vm: TerminalViewModel = viewModel(factory = factory)
    val state by vm.state.collectAsStateWithLifecycle()
    // F5 / A8 · 回归状态徽章（终端页顶部）
    val regression by RegressionStatusBus.state.collectAsStateWithLifecycle()
    val sem = LocalHuiSemanticColors.current
    var input by remember { mutableStateOf(TextFieldValue("")) }
    var rootfsUrl by remember { mutableStateOf("") }
    var rootfsSha by remember { mutableStateOf("") }
    var showRootfs by remember { mutableStateOf(false) }
    var showShortcuts by remember { mutableStateOf(false) }
    var showTabActions by remember { mutableStateOf(false) }
    val activeRunning = state.activeTabId?.let { it in state.runningTabIds } == true

    LaunchedEffect(project.id) { vm.attach(project) }
    LaunchedEffect(state.rootfs.status) { if (state.rootfs.status == RootfsStatus.READY) showRootfs = false }

    Column(
        Modifier.fillMaxSize().padding(horizontal = HuiSpacing.xs, vertical = HuiSpacing.xxs),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
    ) {
        // Compact header: the tab strip remains discoverable while destructive actions live in the overflow menu.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = HuiSpacing.xxs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HuiGlyph(HuiGlyphKey.Terminal, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(HuiSpacing.xs))
            Column(Modifier.weight(1f)) {
                Text("终端", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${state.tabs.size} 个标签 · ${if (activeRunning) "运行中" else "就绪"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (activeRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HuiRegressionBadge(regression)
            Box {
                IconButton(
                    onClick = { showTabActions = true },
                    modifier = Modifier.semantics { contentDescription = "终端操作" },
                ) { HuiGlyph(HuiGlyphKey.More, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                DropdownMenu(expanded = showTabActions, onDismissRequest = { showTabActions = false }) {
                    DropdownMenuItem(
                        text = { Text("新建标签") },
                        leadingIcon = { HuiGlyph(HuiGlyphKey.Plus) },
                        onClick = { showTabActions = false; vm.openTab() },
                    )
                    DropdownMenuItem(
                        text = { Text("关闭当前标签") },
                        leadingIcon = { HuiGlyph(HuiGlyphKey.Close) },
                        enabled = state.activeTabId != null,
                        onClick = {
                            showTabActions = false
                            state.activeTabId?.let(vm::closeTab)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("停止当前命令") },
                        leadingIcon = { HuiGlyph(HuiGlyphKey.Stop) },
                        enabled = activeRunning,
                        onClick = { showTabActions = false; vm.killActive() },
                    )
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = HuiShapes.card,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(HuiSpacing.xxs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xxs),
            ) {
                if (state.tabs.isEmpty()) {
                    Text("还没有终端标签", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(HuiSpacing.sm))
                } else {
                    for (t in state.tabs) {
                        FilterChip(
                            selected = t.id == state.activeTabId,
                            onClick = { vm.selectTab(t.id) },
                            label = { Text(if (t.agentFollow) "★ ${t.title}" else t.title, maxLines = 1) },
                            leadingIcon = if (t.id in state.runningTabIds) {
                                { HuiGlyph(HuiGlyphKey.Resume, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary) }
                            } else null,
                            modifier = Modifier.heightIn(min = HuiSpacing.target),
                        )
                    }
                }
                IconButton(
                    onClick = { vm.openTab() },
                    modifier = Modifier.semantics { contentDescription = "新建终端标签" },
                ) { HuiGlyph(HuiGlyphKey.Plus, tint = MaterialTheme.colorScheme.primary) }
            }
        }

        if (state.rootfs.status != RootfsStatus.READY) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = HuiShapes.card,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = HuiSpacing.sm, vertical = HuiSpacing.xxs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
                ) {
                    val label = when (state.rootfs.status) {
                        RootfsStatus.DOWNLOADING -> "rootfs 下载中 ${(state.rootfs.fraction * 100).toInt()}%"
                        RootfsStatus.VERIFYING -> "校验 SHA256 中"
                        RootfsStatus.EXTRACTING -> "解压中"
                        RootfsStatus.FAILED -> "rootfs 安装失败"
                        else -> "rootfs 未安装"
                    }
                    HuiBadge(label, if (state.rootfs.status == RootfsStatus.FAILED) sem.failed else sem.blocked)
                    TextButton(onClick = { showRootfs = true }, modifier = Modifier.heightIn(min = HuiSpacing.target)) {
                        Text(if (state.rootfs.status == RootfsStatus.NOT_INSTALLED) "下载 Linux 环境" else "查看")
                    }
                }
            }
        }

        state.message?.let { msg ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = HuiShapes.card,
                colors = CardDefaults.cardColors(containerColor = sem.blocked.container),
            ) {
                Row(Modifier.fillMaxWidth().padding(start = HuiSpacing.sm, end = HuiSpacing.xxs), verticalAlignment = Alignment.CenterVertically) {
                    HuiGlyph(HuiGlyphKey.Alert, Modifier.size(18.dp), tint = sem.blocked.content)
                    Spacer(Modifier.width(HuiSpacing.xs))
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = sem.blocked.content, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.clearMessage() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("知道了") }
                }
            }
        }

        Box(
            Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surface, HuiShapes.card)
                .padding(HuiSpacing.xxs),
        ) {
            TerminalOutputView(state.lines, Modifier.fillMaxSize())
        }

        if (showShortcuts) {
            TerminalShortcutBar(ctrlActive = state.ctrlActive, onKey = { key ->
                when (key) {
                    "Ctrl" -> vm.toggleCtrl()
                    "Esc" -> input = TextFieldValue(input.text + "\u001B", selection = androidx.compose.ui.text.TextRange((input.text + "\u001B").length))
                    "Tab" -> input = TextFieldValue(input.text + "\t", selection = androidx.compose.ui.text.TextRange((input.text + "\t").length))
                    "↑" -> input = TextFieldValue(input.text + "\u001B[A", selection = androidx.compose.ui.text.TextRange((input.text + "\u001B[A").length))
                    "↓" -> input = TextFieldValue(input.text + "\u001B[B", selection = androidx.compose.ui.text.TextRange((input.text + "\u001B[B").length))
                    "←" -> input = TextFieldValue(input.text + "\u001B[D", selection = androidx.compose.ui.text.TextRange((input.text + "\u001B[D").length))
                    "→" -> input = TextFieldValue(input.text + "\u001B[C", selection = androidx.compose.ui.text.TextRange((input.text + "\u001B[C").length))
                }
            }
            )
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = { showShortcuts = !showShortcuts },
                modifier = Modifier.heightIn(min = HuiSpacing.target),
            ) {
                HuiGlyph(HuiGlyphKey.Terminal, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(HuiSpacing.xxs))
                Text("快捷键")
            }
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(if (state.ctrlActive) "Ctrl 已激活：下一条单字符命令将转为 Ctrl-X" else "输入命令…") },
                singleLine = true,
                textStyle = HuiCodeTextStyle,
            )
            Spacer(Modifier.width(HuiSpacing.xs))
            FilledIconButton(
                onClick = {
                    val raw = input.text.trim()
                    if (raw.isNotEmpty()) {
                        val cmd = if (vm.consumeCtrl() && raw.length == 1) "\u0003" else raw
                        vm.run(cmd)
                        input = TextFieldValue("")
                    }
                },
                enabled = !activeRunning && input.text.isNotBlank(),
                modifier = Modifier.heightIn(min = HuiSpacing.target),
            ) {
                HuiGlyph(if (activeRunning) HuiGlyphKey.Clock else HuiGlyphKey.Send, tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }

    state.pendingConfirmation?.let { pending ->
        AlertDialog(
            onDismissRequest = { vm.cancelPending() },
            shape = HuiShapes.dialog,
            icon = { HuiGlyph(HuiGlyphKey.Shield, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("确认执行此命令？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    Text("该命令需要额外确认，只有当前项目、当前标签中的这条命令会被放行。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SelectionContainer {
                        Text(
                            pending.command,
                            style = HuiCodeTextStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, HuiShapes.card).padding(HuiSpacing.sm),
                        )
                    }
                    pending.reason?.takeIf { it.isNotBlank() }?.let {
                        Text("原因：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = {
                Button(onClick = { vm.confirmPending() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("确认执行") }
            },
            dismissButton = {
                TextButton(onClick = { vm.cancelPending() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("取消") }
            },
        )
    }

    if (showRootfs) {
        AlertDialog(
            onDismissRequest = { showRootfs = false },
            shape = HuiShapes.dialog,
            title = { Text("下载 Linux rootfs") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    Text(
                        "按需下载 Alpine/Debian rootfs（tar.gz），下载后校验 SHA256 并解压到应用私有目录；失败会清理 staging 并保留错误提示。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val busy = state.installing || state.rootfs.status == RootfsStatus.DOWNLOADING ||
                        state.rootfs.status == RootfsStatus.VERIFYING || state.rootfs.status == RootfsStatus.EXTRACTING
                    if (busy) {
                        LinearProgressIndicator(progress = { state.rootfs.fraction }, modifier = Modifier.fillMaxWidth())
                        Text(
                            "${state.rootfs.bytes}/${if (state.rootfs.total > 0) state.rootfs.total else "?"} 字节 · ${state.rootfs.message ?: ""}",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    } else {
                        OutlinedTextField(value = rootfsUrl, onValueChange = { rootfsUrl = it }, label = { Text("rootfs tar.gz URL（https）") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        OutlinedTextField(value = rootfsSha, onValueChange = { rootfsSha = it }, label = { Text("SHA256") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        state.rootfs.message?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = if (state.rootfs.status == RootfsStatus.FAILED) sem.failed.content else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            },
            confirmButton = {
                if (!state.installing) {
                    Button(
                        onClick = { vm.installRootfs(rootfsUrl, rootfsSha) },
                        enabled = rootfsUrl.isNotBlank() && rootfsSha.isNotBlank(),
                        modifier = Modifier.heightIn(min = HuiSpacing.target),
                    ) { Text("下载并安装") }
                }
            },
            dismissButton = { TextButton(onClick = { showRootfs = false }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("关闭") } },
        )
    }
}
