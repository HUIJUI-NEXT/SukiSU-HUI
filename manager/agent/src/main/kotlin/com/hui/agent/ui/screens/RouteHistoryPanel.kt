package com.hui.agent.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.hui.agent.core.model.provider.XiaoliApi
import com.hui.agent.core.model.router.RouteRecord
import com.hui.agent.core.model.router.TaskType
import com.hui.agent.ui.components.HuiBadge
import com.hui.agent.ui.components.HuiEmptyState
import com.hui.agent.ui.components.HuiIllustrationKind
import com.hui.agent.ui.components.HuiLoadingSkeleton
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.LocalHuiSemanticColors
import com.hui.agent.ui.viewmodel.ModelRouterUiState

@Composable
internal fun RouteHistoryPanel(state: ModelRouterUiState, onRefresh: () -> Unit, onExport: () -> Unit) {
    val records = state.history
    LazyColumn(
        modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(top = HuiSpacing.xs, bottom = HuiSpacing.xl),
    ) {
        when {
            state.loadingHistory -> item { HuiLoadingSkeleton(6) }
            state.historyError -> item {
                HuiEmptyState("无法读取路由记录", "请稍后重试。", HuiIllustrationKind.AUDIT, "重新加载", onRefresh)
            }
            records.isEmpty() -> item {
                HuiEmptyState(
                    "还没有路由记录", "模型调用后，可在这里查看服务商、耗时与 Token 用量，并导出 CSV。",
                    HuiIllustrationKind.MODEL, "刷新记录", onRefresh,
                )
            }
            else -> {
                item {
                    val degraded = remember(records) { records.count { it.degraded == true } }
                    val tokens = remember(records) { records.sumOf { (it.inputTokens ?: 0L) + (it.outputTokens ?: 0L) } }
                    Column(
                        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer, HuiShapes.card).padding(HuiSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
                    ) {
                        Text("${records.size} 条路由记录", style = MaterialTheme.typography.titleMedium)
                        Text("已记录 $tokens Token · $degraded 次能力降级", style = MaterialTheme.typography.bodyMedium)
                        Button(enabled = !state.exporting, onClick = onExport) {
                            Icon(Icons.Outlined.FileDownload, contentDescription = null)
                            Spacer(Modifier.width(HuiSpacing.xs))
                            Text(if (state.exporting) "正在保存…" else "导出 CSV")
                        }
                        Text("导出下方全部记录。仅含路由和用量信息，不含密钥、对话或错误原文。", style = MaterialTheme.typography.bodySmall)
                    }
                    PreferenceHint(
                        "按时间倒序排列。失败的尝试和最终结果会分别记录。",
                        Modifier.padding(vertical = HuiSpacing.sm),
                    )
                }
                items(records, contentType = { "route-record" }) { record -> RouteHistoryRow(record) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RouteHistoryRow(record: RouteRecord) {
    val sem = LocalHuiSemanticColors.current
    val task = when (record.task) {
        TaskType.PLANNING -> "规划"
        TaskType.CODE_GENERATION -> "代码生成"
        TaskType.DIFF_REVIEW -> "变更审阅"
        TaskType.TERMINAL_DEBUG -> "终端调试"
        TaskType.SUMMARIZE -> "总结"
        null -> "路由"
    }
    val status = when (record.status) {
        "success" -> "成功" to sem.success
        "no_candidate" -> "无候选" to sem.blocked
        "all_failed" -> "全部失败" to sem.failed
        "locked_failed" -> "锁定失败" to sem.failed
        "failed" -> "尝试失败" to sem.failed
        else -> "状态未知" to sem.readOnly
    }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(horizontal = HuiSpacing.md, vertical = HuiSpacing.sm), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
                HuiBadge(status.first, status.second)
                if (record.degraded == true) HuiBadge("能力降级", sem.blocked)
                if (record.locked == true) HuiBadge("锁定", sem.readOnly)
                Text(record.timestamp.take(19).replace('T', ' '), style = MaterialTheme.typography.bodySmall)
            }
            Text(
                listOf(XiaoliApi.displayName(record.provider), record.model).filter { it.isNotBlank() }.joinToString(" / ").ifBlank { task },
                style = MaterialTheme.typography.titleSmall,
            )
            val detail = listOfNotNull(
                task.takeIf { record.provider.isNotBlank() || record.model.isNotBlank() }, record.strategy?.label(),
                record.attempt?.let { "第 $it 次尝试" }, record.latencyMs?.let { "$it ms" },
            ).joinToString(" · ")
            if (detail.isNotBlank()) PreferenceHint(detail)
            if (record.inputTokens != null || record.outputTokens != null) {
                PreferenceHint("输入 ${record.inputTokens ?: "—"} · 输出 ${record.outputTokens ?: "—"} Token")
            }
            if (record.downgrades.isNotEmpty()) {
                PreferenceHint(record.downgrades.joinToString(" · ") { reason ->
                    when (reason) {
                        "no_vision:image_placeholder" -> "图片改为占位文字"
                        "no_streaming:non_stream" -> "非流式响应"
                        "no_parallel_tools:serial" -> "串行工具"
                        else -> "JSON 工具协议"
                    }
                })
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = HuiSpacing.md), color = MaterialTheme.colorScheme.outlineVariant)
    }
}
