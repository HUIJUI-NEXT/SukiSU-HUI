package com.hui.agent.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.hui.agent.core.agent.*
import com.hui.agent.core.armor.HuiSessionMode
import com.hui.agent.core.model.protocol.SideEffect
import com.hui.agent.core.model.protocol.Usage
import com.hui.agent.core.storage.ChatSessionMeta
import com.hui.agent.core.storage.ProjectMeta
import com.hui.agent.ui.components.*
import com.hui.agent.ui.theme.*

/**
 * Deterministic previews of real Orbit composables. These exist so screenshot
 * tests do not call providers, change projects, issue permissions, or touch a workspace.
 * They are not an alternate production chat implementation.
 */
@Composable
internal fun ChatDraftPreview() {
    HuiTheme(mode = HuiThemeMode.LIGHT, reduceMotion = true) {
        Box(Modifier.fillMaxSize().background(Color(0xFFEDF2FB)).padding(18.dp), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 690.dp).fillMaxWidth().verticalScroll(rememberScrollState())) {
                Box(Modifier.orbitReveal(1)) {
                    ChatHome("preview-project", {}, ChatSessionMeta("s_87654321", "优化编辑器的深色主题", 1784370240000L, 8, 4), {}, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
internal fun ChatPreviewTurn(
    chroma: HuiThemeMode = HuiThemeMode.LIGHT,
    wide: Boolean = false,
    animate: Boolean = false,
    scale: Float = 1f,
) {
    val message = ChatMessageUi("u_preview", "user", "把这个问题修好", streaming = false)
    val agent = ChatMessageUi("a_preview", "assistant", "## 已定位原因\n\n检查结果显示，编辑器的输入事件**没有回写到草稿**。\n\n- 切换标签会丢失未保存内容\n- 保存按钮一直处于禁用状态\n\n```kotlin\nbindEditor(document)\n```", streaming = false, model = "preview-model")
    val running = ToolCardUi("t2", "run_tests", "gradlew test", SideEffect.READ_ONLY, StepPhase.ACTING, durationMs = 800)
    val fixed = ToolCardUi("t1", "apply_patch", "src/Editor.kt · +12 −3", SideEffect.WORLD_MUTATING, StepPhase.DONE, durationMs = 38, ok = true, resultSummary = "已更新 1 个文件")
    val steps = listOf(StepUi(2, StepPhase.ACTING, "执行中", listOf(running), expanded = true), StepUi(1, StepPhase.DONE, "已完成", listOf(fixed), expanded = true))
    val turn = TurnState(sessionId = "s_12345678", turn = 3, status = TurnStatus.ACTING,
        messages = listOf(message, agent, ChatMessageUi("a_preview2", "assistant", "正在验证修复后的输入与保存流程，完成后会告诉你结果。", streaming = true, model = "preview-model")), steps = steps)
    val ui = AgentHeaderUi("s_12345678", TurnStatus.ACTING, RouteInfo("local", "preview-model", false, emptyList(), 842), Usage(1240, 396), null, false, 3, -1, 3)
    val project = ProjectMeta("p_preview", "HUI Studio", "preview", recentFiles = listOf("README.md"))
    val sessions = listOf(ChatSessionMeta("s_12345678", "修复编辑器输入丢稿", 1784370240000L, 8, 4), ChatSessionMeta("s_87654321", "优化编辑器的深色主题", 1784345040000L, 6, 3), ChatSessionMeta("s_11223344", "梳理工作台的信息层级", 1784319840000L, 4, 2))
    HuiTheme(mode = chroma, reduceMotion = !animate) {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, LocalDensity.current.fontScale * scale)) {
            Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.TopCenter) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    Column(Modifier.weight(1f).widthIn(min = if (wide) 520.dp else 0.dp, max = 704.dp).fillMaxHeight()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 7.dp).heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
                            HuiMonogram(Modifier.size(36.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("HUI Studio", style = MaterialTheme.typography.titleMedium, color = LocalOrbitPalette.current.ink)
                                Text("修复编辑器输入丢稿", style = MaterialTheme.typography.bodySmall, color = LocalOrbitPalette.current.muted)
                            }
                            HuiBadge("执行中", LocalHuiSemanticColors.current.blocked, Modifier.padding(end = 8.dp))
                        }
                        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 6.dp).verticalScroll(rememberScrollState()).orbitReveal(0),
                            verticalArrangement = Arrangement.spacedBy(13.dp)) {
                            MessageBubble(message, {}, {}, {}, {}, null, Modifier.fillMaxWidth())
                            MessageBubble(agent, {}, {}, {}, {}, null, Modifier.fillMaxWidth())
                            Column(Modifier.fillMaxWidth().orbitSurface(OrbitSurface.Soft, 19.dp).padding(vertical = 3.dp)) {
                                Row(Modifier.fillMaxWidth().heightIn(min = 49.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OrbitTile(HuiGlyphKey.Steps, OrbitTone.Indigo, size = 29.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text("执行步骤 · ${steps.size}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                                    Text("2 个进行中 · 5 次工具", style = MaterialTheme.typography.labelSmall, color = LocalOrbitPalette.current.muted)
                                }
                                OrbitActivityLine(true, Modifier.padding(horizontal = 12.dp))
                            }
                            HuiStepTimeline(steps, {}, {}, {}, dense = false)
                            MessageBubble(turn.messages.last(), {}, {}, {}, {}, null, Modifier.fillMaxWidth())
                            Spacer(Modifier.height(1.dp))
                        }
                        Column(Modifier.fillMaxWidth().orbitSurface(OrbitSurface.Raised, 26.dp, glow = true).padding(horizontal = 12.dp, vertical = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("补充要求，或安排下一步…", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = LocalOrbitPalette.current.muted)
                                Box(Modifier.size(42.dp).background(LocalOrbitPalette.current.roseSoft, HuiShapes.badge), contentAlignment = Alignment.Center) { HuiGlyph(HuiGlyphKey.Stop, Modifier.size(18.dp), MaterialTheme.colorScheme.onErrorContainer) }
                            }
                        }
                    }
                    if (wide) {
                        Box(Modifier.width(1.dp).fillMaxHeight().background(LocalOrbitPalette.current.hairline.copy(alpha = .58f)))
                        ChatCompanion(project, ui, BudgetSnapshot(78000, 19, 182000, com.hui.agent.core.agent.BudgetLimits(200000, 200, 1800000), listOf(ToolUsageStat("run_command", 6, 0, 0, 3800), ToolUsageStat("apply_patch", 4, 0, 0, 460))), HuiSessionMode.NORMAL, {}, sessions, emptyList(), true, {}, {}, {}, {}, {}, {}, {}, Modifier.width(315.dp).fillMaxHeight().padding(start = 18.dp))
                    }
                }
            }
        }
    }
}
