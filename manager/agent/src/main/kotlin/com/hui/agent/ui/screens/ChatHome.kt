package com.hui.agent.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hui.agent.core.storage.ChatSessionMeta
import com.hui.agent.ui.components.*
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.LocalOrbitPalette

private data class QuickTask(val name: String, val prompt: String, val icon: HuiGlyphKey)

private val chatHomeSuggestions = listOf(
    QuickTask("熟悉项目", "梳理项目结构，找出入口文件，给我一条从入口到核心逻辑的阅读路线。", HuiGlyphKey.Projects),
    QuickTask("审查改动", "检查当前 Git 改动，按影响大小列出潜在问题、对应文件和修改建议。", HuiGlyphKey.Diff),
    QuickTask("排查测试", "运行项目现有的测试，解释失败原因，并给出最小修复方案。", HuiGlyphKey.Check),
    QuickTask("补充文档", "根据项目现状起草 README，包含安装、启动、测试和常见问题。", HuiGlyphKey.Details),
)

/** Empty-chat studio: an orbital welcome, editable starting points, and a quiet way back into work. */
@Composable
internal fun ChatHome(
    projectId: String,
    onPick: (String) -> Unit,
    recent: ChatSessionMeta?,
    onOpenSession: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalOrbitPalette.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val fontScale = density.fontScale
    val large = LocalDensity.current.fontScale > 1.35f
    val prefs = remember(context) { context.getSharedPreferences("chat_quick_tasks", Context.MODE_PRIVATE) }
    fun slot(i: Int) = "$projectId.$i"
    val tasks = remember(projectId, prefs) {
        chatHomeSuggestions.mapIndexed { i, t ->
            t.copy(
                name = prefs.getString("${slot(i)}.name", t.name) ?: t.name,
                prompt = prefs.getString("${slot(i)}.prompt", t.prompt) ?: t.prompt,
            )
        }.toMutableStateList()
    }
    var editing by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    Column(modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().orbitSurface(OrbitSurface.Hero, 26.dp)) {
            val withArt = maxWidth >= 310.dp && !large
            OrbitHeroBackdrop(Modifier.matchParentSize(), showMascot = withArt)
            Column(
                Modifier.fillMaxWidth(if (withArt) .62f else 1f).padding(horizontal = 19.dp, vertical = 18.dp)
                    .then(if (withArt) Modifier.heightIn(min = 188.dp) else Modifier),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.size(6.dp).background(p.aqua, CircleShape))
                Text("新的对话  ·  HUI AGENT", style = MaterialTheme.typography.labelSmall.copy(letterSpacing = .65.sp), color = p.heroMuted, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                Spacer(Modifier.height(11.dp))
                Text("今天想做点什么？", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold, lineHeight = MaterialTheme.typography.headlineSmall.lineHeight), color = p.heroText, maxLines = 2)
                Spacer(Modifier.height(6.dp))
                Text("读代码、改实现、跑测试，\n从一个小目标开始。", style = MaterialTheme.typography.bodyMedium, color = p.heroMuted, maxLines = 3)
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                OrbitEyebrow("STARTING POINTS", color = p.indigoOnSoft)
                Spacer(Modifier.height(2.dp))
                Text(if (editing) "选择要编辑的任务" else "从一个起点开始", style = MaterialTheme.typography.titleMedium, color = p.ink, modifier = Modifier.semantics { contentDescription = if (editing) "选择要编辑的任务" else "快捷任务" })
            }
            TextButton(onClick = { editing = !editing }, modifier = Modifier.heightIn(min = 46.dp)) {
                if (editing) HuiGlyph(HuiGlyphKey.Check, Modifier.size(16.dp), p.indigo)
                else Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp), tint = p.indigo)
                Spacer(Modifier.width(5.dp))
                Text(if (editing) "完成" else "编辑", style = MaterialTheme.typography.labelLarge, color = p.indigo)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth >= 300.dp && !large) 2 else 1
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (start in tasks.indices step columns) {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (i in start until start + columns) {
                            val task = tasks[i]
                            val tone = when (i % 4) { 0 -> OrbitTone.Indigo; 1 -> OrbitTone.Aqua; 2 -> OrbitTone.Violet; else -> OrbitTone.Peach }
                            val cardShape = RoundedCornerShape(21.dp)
                            Column(
                                Modifier.weight(1f).fillMaxHeight().orbitSurface(OrbitSurface.Raised, 21.dp)
                                    .then(if (editing) Modifier.border(1.2.dp, p.indigo.copy(alpha = .68f), cardShape) else Modifier)
                    .clickable(role = Role.Button, onClickLabel = if (editing) "编辑快捷任务" else "填入快捷任务") {
                                        if (editing) selected = i else onPick(task.prompt)
                                    }.padding(horizontal = 13.dp, vertical = 13.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    OrbitTile(task.icon, tone, size = 36.dp)
                                    Spacer(Modifier.weight(1f))
                                    if (editing) {
                                        Box(Modifier.size(27.dp).clip(CircleShape).background(p.indigoSoft), contentAlignment = Alignment.Center) {
                                            Icon(Icons.Outlined.Edit, "编辑 ${task.name}", Modifier.size(14.dp), tint = p.indigoOnSoft)
                                        }
                                    } else {
                                        HuiGlyph(HuiGlyphKey.Chevron, Modifier.size(17.dp), p.faint)
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(task.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = p.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (!large) Text(task.prompt, style = MaterialTheme.typography.bodySmall, color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    else if (editing) Text("点按修改名称与填入内容", style = MaterialTheme.typography.bodySmall, color = p.muted)
                                }
                            }
                        }
                        if (columns == 2 && start + 1 >= tasks.size) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        if (recent != null && !editing) {
            val shape = RoundedCornerShape(21.dp)
            Row(
                Modifier.fillMaxWidth().orbitSurface(OrbitSurface.Soft, 21.dp).border(.7.dp, p.hairline.copy(alpha = .75f), shape)
                    .clickable(role = Role.Button, onClick = { onOpenSession(recent.id) }).padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                OrbitTile(HuiGlyphKey.Chat, OrbitTone.Violet, size = 36.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("继续上次对话", style = MaterialTheme.typography.labelSmall.copy(letterSpacing = .4.sp), color = p.indigoOnSoft)
                    Text(recent.title, style = MaterialTheme.typography.titleSmall, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${recent.turns} 轮 · ${recent.messageCount} 条消息", style = MaterialTheme.typography.bodySmall, color = p.muted)
                }
                Box(Modifier.size(29.dp).clip(CircleShape).background(p.raisedTop).border(.7.dp, p.hairline, CircleShape), contentAlignment = Alignment.Center) {
                    HuiGlyph(HuiGlyphKey.Chevron, Modifier.size(16.dp), p.indigo)
                }
            }
        }
        if (!editing) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                HuiGlyph(HuiGlyphKey.Shield, Modifier.size(14.dp), p.aquaDeep)
                Text("快捷任务只会填入输入框，确认后再发送。", style = MaterialTheme.typography.bodySmall, color = p.muted)
            }
        }
    }

    selected?.let { i ->
        val task = tasks[i]
        var name by rememberSaveable(i) { mutableStateOf(task.name) }
        var prompt by rememberSaveable(i) { mutableStateOf(task.prompt) }
        AlertDialog(
            onDismissRequest = { selected = null },
            shape = HuiShapes.dialog,
            title = { Text("编辑快捷任务") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it.take(12) }, singleLine = true,
                        label = { Text("名称") }, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = prompt, onValueChange = { prompt = it }, minLines = 3, maxLines = 7,
                        label = { Text("填入输入框的内容") }, modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = { name = chatHomeSuggestions[i].name; prompt = chatHomeSuggestions[i].prompt }) {
                        Text("恢复默认内容")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank() && prompt.isNotBlank(),
                    onClick = {
                        val updated = task.copy(name = name.trim(), prompt = prompt.trim())
                        tasks[i] = updated
                        prefs.edit().putString("${slot(i)}.name", updated.name).putString("${slot(i)}.prompt", updated.prompt).apply()
                        selected = null
                    },
                ) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { selected = null }) { Text("取消") } },
        )
    }
}
