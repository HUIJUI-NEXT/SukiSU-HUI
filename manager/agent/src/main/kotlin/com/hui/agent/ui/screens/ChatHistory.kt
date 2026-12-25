package com.hui.agent.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hui.agent.core.storage.ChatSessionMeta
import com.hui.agent.core.storage.ChatSessionStore
import com.hui.agent.core.storage.ProjectMeta
import com.hui.agent.ui.components.HuiGlyph
import com.hui.agent.ui.components.HuiGlyphKey
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 不把草稿写入会话日志或用户偏好；限制保存到 Android 状态包中的总量。 */
@Stable
internal class ChatDrafts {
    private val entries = mutableStateMapOf<Pair<String, String>, String>()

    operator fun get(projectId: String, sessionId: String): String = entries[projectId to sessionId].orEmpty()
    operator fun set(projectId: String, sessionId: String, text: String) {
        val key = projectId to sessionId
        if (text.isEmpty()) entries.remove(key) else entries[key] = text
    }

    fun inProject(projectId: String) = entries.filterKeys { it.first == projectId }.mapKeys { it.key.second }

    companion object {
        val Saver = listSaver<ChatDrafts, String>(
            save = { drafts ->
                var remaining = 64_000
                buildList {
                    for ((key, text) in drafts.entries) {
                        val size = text.length + key.first.length + key.second.length
                        if (size > remaining) continue
                        add(key.first); add(key.second); add(text)
                        remaining -= size
                    }
                }
            },
            restore = { values -> ChatDrafts().apply {
                for (i in values.indices step 3) this[values[i], values[i + 1]] = values[i + 2]
            } },
        )
    }
}

/** 标题、ID、草稿即时匹配；正文只读检索当前项目，输入变化即取消上一轮。 */
@Composable
private fun historyMatches(project: ProjectMeta, items: List<ChatSessionMeta>, query: String): Map<String, String>? {
    var matches by remember(query, items) { mutableStateOf<Map<String, String>?>(null) }
    LaunchedEffect(project.id, items, query) {
        if (query.isBlank()) return@LaunchedEffect
        delay(300)
        matches = withContext(Dispatchers.IO) {
            val store = ChatSessionStore(File(project.rootPath, ".hui-agent/sessions"))
            val results = mutableMapOf<String, String>()
            for (meta in items) {
                ensureActive()
                if (meta.title.contains(query, true) || meta.id.contains(query, true)) continue
                val history = runCatching { store.history(meta.id) }.getOrNull() ?: continue
                for (message in history.messages) {
                    val index = message.text.indexOf(query, ignoreCase = true)
                    if (index < 0) continue
                    val start = (index - 12).coerceAtLeast(0)
                    results[meta.id] = (if (start == 0) "" else "…") + message.text.substring(start, minOf(start + 75, message.text.length)).replace('\n', ' ')
                    break
                }
            }
            results
        }
    }
    return matches
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SessionListDialog(
    project: ProjectMeta,
    sessions: List<ChatSessionMeta>,
    currentSessionId: String,
    drafts: ChatDrafts,
    onDismiss: () -> Unit,
    onNew: () -> Unit,
    onPick: (String) -> Unit,
    onRecoverDraft: (String) -> Unit,
    onDelete: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onExport: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    var query by rememberSaveable { mutableStateOf("") }
    var onlyAttachments by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<ChatSessionMeta?>(null) }
    var deleting by remember { mutableStateOf<ChatSessionMeta?>(null) }
    var discardingDraft by remember { mutableStateOf<String?>(null) }
    val search = query.trim()
    val focus = LocalFocusManager.current
    val projectDrafts = drafts.inProject(project.id)
    val found = historyMatches(project, sessions, search)
    val searching = search.isNotEmpty() && found == null
    val shown = sessions.filter { meta ->
        (!onlyAttachments || meta.hasAttachments) && (search.isEmpty() ||
            meta.title.contains(search, true) || meta.id.contains(search, true) ||
            projectDrafts[meta.id]?.contains(search, true) == true || found?.containsKey(meta.id) == true)
    }
    // 从未发送的新会话没有 JSONL 记录，仍要能在离开后找回它的文字草稿。
    val unsent = if (onlyAttachments) emptyMap() else projectDrafts.filter { (id, text) ->
        id != currentSessionId && sessions.none { it.id == id } && text.contains(search, true)
    }
    val list = rememberLazyListState()
    LaunchedEffect(search, onlyAttachments) { list.scrollToItem(0) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.9f).imePadding().padding(horizontal = HuiSpacing.md)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("对话记录", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onNew) {
                    HuiGlyph(HuiGlyphKey.Plus, Modifier.size(18.dp))
                    Text("新开对话")
                }
                IconButton(onClick = onDismiss, modifier = Modifier.semantics { contentDescription = "关闭对话记录" }) { HuiGlyph(HuiGlyphKey.Close) }
            }
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = if (query.isEmpty()) null else ({
                    IconButton(onClick = { query = "" }, modifier = Modifier.semantics { contentDescription = "清空搜索" }) { HuiGlyph(HuiGlyphKey.Close) }
                }),
                placeholder = { Text("搜索标题、正文或 ID", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                shape = HuiShapes.card, modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (searching) "正在搜索正文…" else "${shown.size} 个对话" + if (unsent.isNotEmpty()) " · ${unsent.size} 份草稿" else "",
                    Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                )
                FilterChip(selected = onlyAttachments, onClick = { onlyAttachments = !onlyAttachments }, label = { Text("含附件") })
            }
            LazyColumn(state = list, modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (shown.isEmpty() && unsent.isEmpty() && !searching) {
                    item {
                        Text(
                            if (sessions.isEmpty() && search.isEmpty() && !onlyAttachments) "还没有已发送的对话。" else "没有匹配的记录。",
                            Modifier.padding(vertical = 20.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                        )
                    }
                }
                for ((id, text) in unsent) {
                    item(key = "draft:$id", contentType = "draft") {
                        Row(Modifier.fillMaxWidth().clickable { onRecoverDraft(id) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("未发送 · 恢复到新对话", style = MaterialTheme.typography.labelMedium, color = colors.primary)
                                Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { discardingDraft = id }, modifier = Modifier.semantics { contentDescription = "丢弃这份草稿" }) {
                                HuiGlyph(HuiGlyphKey.Close, Modifier.size(18.dp))
                            }
                        }
                    }
                }
                items(shown, key = { it.id }, contentType = { "session" }) { meta ->
                    val active = meta.id == currentSessionId
                    Surface(
                        onClick = { focus.clearFocus(); onPick(meta.id) },
                        color = if (active) colors.primaryContainer else colors.surface,
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(meta.title.ifBlank { "未命名对话" }, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                val excerpt = found?.get(meta.id) ?: projectDrafts[meta.id]?.let { "草稿：$it" }
                                if (!excerpt.isNullOrBlank()) Text(excerpt, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    (if (active) "当前 · " else "") + "${fmt.format(Date(meta.updatedAtMs))} · ${meta.turns} 轮 · ${meta.messageCount} 条" + if (meta.hasAttachments) " · 含附件" else "",
                                    style = MaterialTheme.typography.labelMedium, color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                )
                            }
                            var menu by remember(meta.id) { mutableStateOf(false) }
                            Box {
                                IconButton(onClick = { menu = true }, modifier = Modifier.semantics { contentDescription = "对话操作：${meta.title}" }) { HuiGlyph(HuiGlyphKey.More) }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(text = { Text("重命名") }, onClick = { menu = false; renaming = meta })
                                    DropdownMenuItem(text = { Text("导出 Markdown") }, onClick = { menu = false; onExport(meta.id) })
                                    DropdownMenuItem(text = { Text("删除", color = colors.error) }, onClick = { menu = false; deleting = meta })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    discardingDraft?.let { draftId ->
        AlertDialog(
            onDismissRequest = { discardingDraft = null }, title = { Text("丢弃这份未发送的草稿？") },
            text = { Text(drafts[project.id, draftId], maxLines = 3, overflow = TextOverflow.Ellipsis) },
            confirmButton = { TextButton(onClick = { drafts[project.id, draftId] = ""; discardingDraft = null }) { Text("丢弃", color = colors.error) } },
            dismissButton = { TextButton(onClick = { discardingDraft = null }) { Text("取消") } },
        )
    }
    renaming?.let { meta ->
        var name by rememberSaveable(meta.id) { mutableStateOf(meta.title) }
        AlertDialog(
            onDismissRequest = { renaming = null }, title = { Text("重命名对话") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), label = { Text("对话标题") }, supportingText = { Text("留空可恢复自动标题") })
            },
            confirmButton = { TextButton(onClick = { onRename(meta.id, name); renaming = null }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("取消") } },
        )
    }
    deleting?.let { meta ->
        AlertDialog(
            onDismissRequest = { deleting = null }, title = { Text("删除这段对话？") },
            text = { Text("将删除「${meta.title}」的对话记录和文字草稿。此操作无法撤销。") },
            confirmButton = { TextButton(onClick = { deleting = null; onDelete(meta.id) }) { Text("确认删除", color = colors.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } },
        )
    }
}
