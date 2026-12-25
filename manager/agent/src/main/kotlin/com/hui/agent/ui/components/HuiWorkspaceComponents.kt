package com.hui.agent.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.hui.agent.core.workspace.FileNode
import com.hui.agent.core.workspace.GitChange
import com.hui.agent.core.workspace.GitStatus
import com.hui.agent.ui.theme.HuiMotion
import com.hui.agent.ui.theme.HuiCodeTextStyle
import com.hui.agent.ui.theme.HuiSemanticColors
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.LocalReduceMotion
import com.hui.agent.ui.theme.LocalHuiSemanticColors
import kotlinx.coroutines.launch

/** Esc / Ctrl / Tab / arrows row above the keyboard. Each key is at least 48x48dp. */
@Composable
fun TerminalShortcutBar(
    ctrlActive: Boolean,
    onKey: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val keys = listOf("ESC" to "Esc", "CTRL" to "Ctrl", "TAB" to "Tab", "↑" to "↑", "↓" to "↓", "←" to "←", "→" to "→")
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = HuiSpacing.xs, vertical = HuiSpacing.xxs),
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
    ) {
        for ((label, key) in keys) {
            val active = label == "CTRL" && ctrlActive
            val bg = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
            val fg = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            Box(
                Modifier.size(48.dp).background(bg, HuiShapes.badge)
                    .clickable { onKey(key) }
                    .semantics { contentDescription = "快捷键 $label" },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = fg, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * 工作区文件树。
 * @param recentlyChanged A3 · Agent 刚修改过的文件路径集合：对应节点播放一次 300ms 脉冲（alpha 0.4→1.0→0.6）
 */
@Composable
fun HuiFileTree(
    nodes: List<FileNode>,
    selectedPath: String?,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
    recentlyChanged: Set<String> = emptySet(),
) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        for (n in nodes.filter { !it.isDir }) {
            val selected = n.path == selectedPath
            val changed = n.path in recentlyChanged
            val heat = remember(n.path) { Animatable(0f) }
            LaunchedEffect(changed) {
                if (changed) {
                    val seg = HuiMotion.FileHeatMs / 3
                    heat.snapTo(0.4f)
                    heat.animateTo(1.0f, tween(seg * 2, easing = HuiMotion.Standard))
                    heat.animateTo(0.6f, tween(seg, easing = HuiMotion.Standard))
                } else {
                    heat.snapTo(0f)
                }
            }
            Row(
                Modifier.fillMaxWidth()
                    .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                    .graphicsLayer { if (changed) alpha = heat.value }
                    .clickable { onOpen(n.path) }
                    .padding(horizontal = HuiSpacing.sm, vertical = HuiSpacing.xs)
                    .semantics { contentDescription = "文件 ${n.path}，${n.size} 字节${if (changed) "，刚刚被修改" else ""}" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("📄", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.width(HuiSpacing.xs))
                Text(n.path, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
                if (changed) {
                    Spacer(Modifier.width(HuiSpacing.xs))
                    Text("· 已修改", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
fun HuiGitStatusPanel(status: GitStatus, onRefresh: () -> Unit, onSelect: (GitChange) -> Unit = {}) {
    val sem = LocalHuiSemanticColors.current
    Column(Modifier.fillMaxWidth().padding(HuiSpacing.sm), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Git · ${status.branch.ifBlank { "未初始化" }}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onRefresh, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("刷新") }
        }
        if (!status.available) {
            Text(status.error ?: "git 不可用", style = MaterialTheme.typography.bodySmall, color = sem.blocked.content)
            return@Column
        }
        if (status.changes.isEmpty()) {
            Text("工作区干净", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        for (c in status.changes) {
            val pair = when (c.label) {
                "删除" -> sem.failed
                "新增" -> sem.success
                "未跟踪" -> sem.readOnly
                else -> sem.worldMutating
            }
            Row(
                Modifier.fillMaxWidth().clickable { onSelect(c) }.padding(vertical = HuiSpacing.xxs)
                    .semantics { contentDescription = "变更 ${c.path}，${c.label}" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HuiBadge(c.label, pair)
                Spacer(Modifier.width(HuiSpacing.xs))
                Text(c.path, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
    }
}

/** Colored ANSI-to-Compose helper: strips SGR sequences for terminal buffer display. */
fun stripAnsi(s: String): String = s.replace(Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]"), "").replace(Regex("\u001B\\][^\u0007]*\u0007"), "")

@Composable
fun TerminalOutputView(lines: List<String>, modifier: Modifier = Modifier) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val clipboard = LocalClipboardManager.current
    val reduceMotion = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    var followOutput by remember { mutableStateOf(true) }
    val isAtBottom by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= lines.lastIndex.coerceAtLeast(0)
        }
    }
    LaunchedEffect(lines.size, followOutput, reduceMotion) {
        if (followOutput && lines.isNotEmpty()) {
            if (reduceMotion) listState.scrollToItem(lines.lastIndex)
            else listState.animateScrollToItem(lines.lastIndex)
        }
    }
    Column(
        modifier.fillMaxWidth().orbitSurface(OrbitSurface.Soft, 18.dp)
            .semantics { contentDescription = "终端输出，共 ${lines.size} 行${if (followOutput) "，跟随最新输出" else "，已暂停跟随"}" },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = HuiSpacing.sm, end = HuiSpacing.xs, top = HuiSpacing.xxs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("输出", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(
                onClick = {
                    clipboard.setText(AnnotatedString(lines.joinToString("\n") { stripAnsi(it) }))
                },
                enabled = lines.isNotEmpty(),
                modifier = Modifier.heightIn(min = HuiSpacing.target),
            ) {
                HuiGlyph(HuiGlyphKey.Copy, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(HuiSpacing.xxs))
                Text("复制")
            }
            TextButton(
                onClick = { followOutput = !followOutput },
                modifier = Modifier.heightIn(min = HuiSpacing.target),
            ) {
                HuiGlyph(if (followOutput) HuiGlyphKey.Down else HuiGlyphKey.Wrap, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(HuiSpacing.xxs))
                Text(if (followOutput) "跟随" else "暂停")
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))
        Box(Modifier.fillMaxWidth().weight(1f)) {
            if (lines.isEmpty()) {
                Text(
                    "等待输出…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(HuiSpacing.md),
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = HuiSpacing.sm, vertical = HuiSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    itemsIndexed(lines, key = { index, _ -> index }) { _, line ->
                        SelectionContainer {
                            Text(
                                stripAnsi(line),
                                style = HuiCodeTextStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
            if (lines.isNotEmpty() && !isAtBottom && !followOutput) {
                FilledTonalButton(
                    onClick = {
                        followOutput = true
                        scope.launch {
                            if (reduceMotion) listState.scrollToItem(lines.lastIndex)
                            else listState.animateScrollToItem(lines.lastIndex)
                        }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = HuiSpacing.xs),
                ) {
                    HuiGlyph(HuiGlyphKey.Down, Modifier.size(18.dp))
                    Spacer(Modifier.width(HuiSpacing.xxs))
                    Text("回到最新")
                }
            }
        }
    }
}
