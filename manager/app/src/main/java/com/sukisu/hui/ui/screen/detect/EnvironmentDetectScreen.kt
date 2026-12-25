package com.sukisu.hui.ui.screen.detect

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sukisu.hui.data.detect.EnvironmentDetector
import com.sukisu.hui.core.capability.CapabilityState
import com.sukisu.hui.core.capability.DeviceCapabilityCenter
import com.sukisu.hui.design.component.HuiMeter
import com.sukisu.hui.design.tokens.HuiRadius
import com.sukisu.hui.design.tokens.HuiSpacing
import kotlinx.coroutines.launch

/**
 * 环境自检页。
 *
 * 一屏回答三个问题：现在几项通过、哪几项有风险、每项该怎么处理。
 * 检测项按“内核 / 系统 / 痕迹 / 隐藏”分组呈现，避免二十条平铺成一堵墙。
 */
@Composable
fun EnvironmentDetectScreen(bottomInnerPadding: Dp = 0.dp) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf(EnvironmentDetector.Report()) }
    var running by remember { mutableStateOf(false) }
    val capability by produceState<com.sukisu.hui.core.capability.DeviceCapabilitySnapshot?>(null, context) {
        value = runCatching { DeviceCapabilityCenter.collect(context) }.getOrNull()
    }

    fun start() {
        if (running) return
        running = true
        scope.launch {
            report = EnvironmentDetector.run()
            running = false
        }
    }

    val animatedScore by animateFloatAsState(
        targetValue = report.score / 100f,
        animationSpec = tween(600),
        label = "score",
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = HuiSpacing.page,
            end = HuiSpacing.page,
            top = HuiSpacing.s,
            bottom = bottomInnerPadding + HuiSpacing.xxl,
        ),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
    ) {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(HuiRadius.header),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(Modifier.padding(HuiSpacing.xl), verticalArrangement = Arrangement.spacedBy(HuiSpacing.m)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (report.total == 0) "环境自检" else report.grade.label,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (report.total == 0) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    gradeColor(report.grade)
                                },
                            )
                            Text(
                                text = if (report.total == 0) {
                                    "33 项：内核、系统、root 痕迹、LSP 痕迹与隐藏配置"
                                } else {
                                    report.grade.headline + " · " + report.score + " 分"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (report.total > 0) {
                            Box(contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(
                                    progress = { animatedScore },
                                    modifier = Modifier.size(64.dp),
                                    strokeWidth = 6.dp,
                                    color = gradeColor(report.grade),
                                )
                                Text(
                                    text = report.score.toString(),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = gradeColor(report.grade),
                                )
                            }
                        }
                    }
                    report.error?.let {
                        Text(
                            text = "读取失败：" + it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Button(onClick = { start() }, enabled = !running) {
                        Text(if (running) "检测中…" else if (report.total == 0) "开始检测" else "重新检测")
                    }
                }
            }
        }

        capability?.let { snapshot ->
            item {
                CapabilitySummaryCard(snapshot)
            }
        }

        if (report.total > 0) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.m)) {
                    Summary("通过", report.passCount, Color(0xFF2E7D32))
                    Summary("注意", report.warnCount, Color(0xFFB26A00))
                    Summary("风险", report.riskCount, MaterialTheme.colorScheme.error)
                }
            }
        }

        items(report.items, key = { it.id }) { item ->
            DetectRow(item)
        }
    }
}

/** 四档评价各自的颜色：完美绿、优良蓝、一般橙、危险红。 */
private fun gradeColor(grade: EnvironmentDetector.Grade): Color = when (grade) {
    EnvironmentDetector.Grade.Perfect -> Color(0xFF2E7D32)
    EnvironmentDetector.Grade.Good -> Color(0xFF1565C0)
    EnvironmentDetector.Grade.Normal -> Color(0xFFB26A00)
    EnvironmentDetector.Grade.Dangerous -> Color(0xFFC62828)
}

@Composable
private fun Summary(label: String, count: Int, color: Color) {
    Surface(
        shape = RoundedCornerShape(HuiRadius.card),
        color = color.copy(alpha = 0.12f),
        modifier = Modifier.fillMaxWidth(0.32f),
    ) {
        Column(Modifier.padding(HuiSpacing.m)) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleLarge,
                color = color,
                fontWeight = FontWeight.Bold,
            )
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CapabilitySummaryCard(snapshot: com.sukisu.hui.core.capability.DeviceCapabilitySnapshot) {
    val tone = when {
        snapshot.unavailableCount > 0 -> MaterialTheme.colorScheme.error
        snapshot.degradedCount > 0 -> Color(0xFFB26A00)
        else -> Color(0xFF2E7D32)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(HuiRadius.card),
        color = tone.copy(alpha = 0.10f),
    ) {
        Column(Modifier.padding(HuiSpacing.l), verticalArrangement = Arrangement.spacedBy(HuiSpacing.s)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("设备能力中心", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "能力就绪度 ${snapshot.healthScore} · 可用 ${snapshot.availableCount} · 降级 ${snapshot.degradedCount} · 不可用 ${snapshot.unavailableCount} · 未知 ${snapshot.unknownCount}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text("${snapshot.healthScore}", style = MaterialTheme.typography.headlineSmall, color = tone, fontWeight = FontWeight.Bold)
            }
            snapshot.items.take(8).forEach { item ->
                val itemColor = when (item.state) {
                    CapabilityState.AVAILABLE -> Color(0xFF2E7D32)
                    CapabilityState.DEGRADED -> Color(0xFFB26A00)
                    CapabilityState.UNAVAILABLE -> MaterialTheme.colorScheme.error
                    CapabilityState.UNKNOWN -> MaterialTheme.colorScheme.outline
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(itemColor))
                    Spacer(Modifier.size(HuiSpacing.s))
                    Text(item.title, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    Text(item.value, style = MaterialTheme.typography.labelSmall, color = itemColor)
                }
            }
        }
    }
}

@Composable
private fun DetectRow(item: EnvironmentDetector.Item) {
    val color = when (item.level) {
        EnvironmentDetector.Level.Pass -> Color(0xFF2E7D32)
        EnvironmentDetector.Level.Warn -> Color(0xFFB26A00)
        EnvironmentDetector.Level.Risk -> MaterialTheme.colorScheme.error
        EnvironmentDetector.Level.Unknown -> MaterialTheme.colorScheme.outline
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(HuiRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(Modifier.padding(HuiSpacing.l), verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .padding(top = 6.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Spacer(Modifier.size(HuiSpacing.m))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = when (item.level) {
                            EnvironmentDetector.Level.Pass -> "通过"
                            EnvironmentDetector.Level.Warn -> "注意"
                            EnvironmentDetector.Level.Risk -> "风险"
                            EnvironmentDetector.Level.Unknown -> "未知"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = color,
                    )
                }
                if (item.detail.isNotBlank()) {
                    Text(
                        text = item.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (item.advice.isNotBlank() && item.level != EnvironmentDetector.Level.Pass) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "建议：" + item.advice,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
