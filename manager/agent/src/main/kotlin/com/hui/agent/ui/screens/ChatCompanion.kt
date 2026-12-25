package com.hui.agent.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hui.agent.core.agent.*
import com.hui.agent.core.armor.HuiSessionMode
import com.hui.agent.core.storage.ChatSessionMeta
import com.hui.agent.core.storage.ProjectMeta
import com.hui.agent.ui.components.*
import com.hui.agent.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Wide-window only: the transcript stays uncluttered; trailing companion surfaces
 * context, recent threads and the next deliberate action. The sheet remains the phone equivalent.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ChatCompanion(
    project: ProjectMeta,
    ui: AgentHeaderUi,
    budget: BudgetSnapshot?,
    mode: HuiSessionMode,
    onMode: () -> Unit,
    sessions: List<ChatSessionMeta>,
    checkpoints: List<Checkpoint>,
    busy: Boolean,
    onOpenSession: (String) -> Unit,
    onHistory: () -> Unit,
    onDetails: () -> Unit,
    onBudget: () -> Unit,
    onModels: () -> Unit,
    onEditor: () -> Unit,
    onTerminal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalOrbitPalette.current
    val colors = MaterialTheme.colorScheme
    val sem = LocalHuiSemanticColors.current
    val date = rememberDateFormatter()
    LazyColumn(modifier, contentPadding = PaddingValues(top = 16.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item("heading") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    OrbitEyebrow("WORKSPACE  /  本机工作空间")
                    Spacer(Modifier.height(5.dp))
                    Text(project.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                HuiMonogram(Modifier.size(36.dp))
            }
        }
        item("flight") {
            Column(Modifier.fillMaxWidth().orbitSurface(OrbitSurface.Raised, 23.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        OrbitEyebrow(if (busy) "IN FLIGHT" else "CURRENT THREAD", color = p.indigoOnSoft)
                        WorkIndicator(ui.status)
                    }
                    Box(Modifier.size(41.dp).clip(RoundedCornerShape(14.dp)).background(p.indigoSoft), contentAlignment = Alignment.Center) {
                        HuiGlyph(HuiGlyphKey.Agent, Modifier.size(24.dp), p.indigoOnSoft)
                    }
                }
                Text(
                    sessions.firstOrNull { it.id == ui.sessionId }?.title?.takeIf { it.isNotBlank() } ?: "等待你的第一条指令",
                    style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, color = p.ink,
                )
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(p.softTop).border(.7.dp, p.hairline, RoundedCornerShape(15.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    val route = ui.route
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Box(Modifier.size(6.dp).background(if (route == null) p.indigo else if (route.degraded) sem.blocked.content else p.aquaDeep, CircleShape)) 
                        Text(if (route == null) "尚未调用模型" else "${route.provider} / ${route.model}", style = MaterialTheme.typography.labelMedium, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    }
                    Text(
                        if (route == null) "在输入框下方选择模型即可开始" else buildString {
                            append("${route.latencyMs} ms")
                            if (route.degraded) append(" · 已降级")
                            ui.lastUsage?.let { append(" · ${it.inputTokens + it.outputTokens} tokens") }
                        },
                        style = MaterialTheme.typography.bodySmall, color = p.muted,
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlightStat(ui.turn.toString(), "轮次", Modifier.weight(1f))
                    FlightStat(ui.planIndex.takeIf { it >= 0 }?.plus(1)?.toString() ?: "—", "计划", Modifier.weight(1f))
                    FlightStat(budget?.let { "${(it.ratio * 100).toInt().coerceAtMost(999)}%" } ?: "—", "用量", Modifier.weight(1f))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = onDetails, modifier = Modifier.heightIn(min = 44.dp)) {
                        Text("会话详情", style = MaterialTheme.typography.labelLarge, color = p.indigo)
                    }
                    TextButton(onClick = onMode, modifier = Modifier.heightIn(min = 44.dp)) {
                        Text("模式 · ${mode.label}", style = MaterialTheme.typography.labelLarge, color = p.indigo)
                    }
                    TextButton(onClick = onBudget, enabled = budget != null, modifier = Modifier.heightIn(min = 44.dp)) {
                        Text("用量明细", style = MaterialTheme.typography.labelLarge, color = p.indigo)
                    }
                }
            }
        }
        item("tools-label") {
            OrbitSectionTitle("接下来可以做")
        }
        item("quick") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompanionShortcut("编辑器", Icons.Outlined.Code, OrbitTone.Indigo, onEditor, Modifier.weight(1f))
                CompanionShortcut("终端", Icons.Outlined.Terminal, OrbitTone.Aqua, onTerminal, Modifier.weight(1f))
                CompanionShortcut("模型", Icons.Outlined.Hub, OrbitTone.Violet, onModels, Modifier.weight(1f))
            }
        }
        item("recap-label") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OrbitSectionTitle("最近对话", Modifier.weight(1f))
                TextButton(onClick = onHistory, modifier = Modifier.heightIn(min = 44.dp)) { Text("全部", color = p.indigo) }
            }
        }
        if (sessions.isEmpty()) {
            item("no-recap") { Text("对话保存后会出现在这里。", style = MaterialTheme.typography.bodySmall, color = p.muted) }
        } else {
            items(sessions.take(3), key = { "side:${it.id}" }) { item ->
                val selected = item.id == ui.sessionId
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (selected) p.indigoSoft else p.softTop)
                        .border(.7.dp, if (selected) p.indigo.copy(alpha = .32f) else p.hairline, RoundedCornerShape(16.dp))
                        .clickable(enabled = !selected, onClick = { onOpenSession(item.id) }).padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(6.dp).background(if (selected) p.indigo else p.hairlineStrong, CircleShape))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleSmall, color = if (selected) p.indigoOnSoft else p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text((if (selected) "当前 · " else "") + "${item.turns} 轮 · ${date.format(Date(item.updatedAtMs))}", style = MaterialTheme.typography.bodySmall, color = p.muted, maxLines = 1)
                    }
                    if (selected) Text("在此", style = MaterialTheme.typography.labelSmall, color = p.indigoOnSoft)
                }
            }
        }
        if (checkpoints.isNotEmpty()) {
            item("snapshot") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    HuiGlyph(HuiGlyphKey.Shield, Modifier.size(15.dp), p.aquaDeep)
                    Spacer(Modifier.width(6.dp))
                    Text("${checkpoints.size} 个本机检查点 · 可用 ${budget?.toolCalls ?: 0} 次工具调用", style = MaterialTheme.typography.bodySmall, color = p.muted)
                }
            }
        }
    }
}

@Composable
private fun FlightStat(value: String, label: String, modifier: Modifier = Modifier) {
    val p = LocalOrbitPalette.current
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(p.softTop).padding(horizontal = 11.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = p.ink)
        Text(label, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = .3.sp), color = p.muted)
    }
}

@Composable
private fun CompanionShortcut(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tone: OrbitTone, onClick: () -> Unit, modifier: Modifier) {
    val p = LocalOrbitPalette.current
    Column(modifier.clip(RoundedCornerShape(17.dp)).orbitSurface(OrbitSurface.Raised, 17.dp).clickable(onClick = onClick).padding(vertical = 13.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        val (bg, fg) = OrbitToneColors(tone)
        Box(Modifier.size(33.dp).clip(RoundedCornerShape(11.dp)).background(bg), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(18.dp), tint = fg)
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = p.ink, maxLines = 1)
    }
}

@Composable
private fun rememberDateFormatter(): SimpleDateFormat = androidx.compose.runtime.remember { SimpleDateFormat("MM/dd", Locale.getDefault()) }
