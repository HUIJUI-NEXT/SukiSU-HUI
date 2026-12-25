package com.sukisu.hui.ui.screen.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sukisu.hui.hotops.OperationTask
import com.sukisu.hui.hotops.TaskCenterRegistry
import com.sukisu.hui.hotops.TaskKind
import com.sukisu.hui.hotops.TaskRisk
import com.sukisu.hui.hotops.TaskStatus
import com.sukisu.hui.design.component.HuiScreenTitle
import com.sukisu.hui.design.tokens.HuiRadius
import com.sukisu.hui.design.tokens.HuiSpacing
import java.text.DateFormat
import java.util.Date

@Composable
fun OperationTasksScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val center = remember(context) {
        TaskCenterRegistry.forFile(java.io.File(context.filesDir, "tasks/operations.json"))
    }
    val tasks by center.tasks.collectAsStateWithLifecycle()
    val visible = tasks.asReversed()

    Column(modifier = modifier.fillMaxSize()) {
        HuiScreenTitle(text = "任务中心")
        if (visible.isEmpty()) {
            Surface(
                modifier = Modifier.padding(HuiSpacing.page).fillMaxWidth(),
                shape = RoundedCornerShape(HuiRadius.card),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Text(
                    "还没有可显示的操作记录。模块管理、刷写、分级重启和 Agent 操作会自动出现在这里。",
                    modifier = Modifier.padding(HuiSpacing.l),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(HuiSpacing.page, bottom = HuiSpacing.xxl),
                verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
            ) {
                items(visible, key = { it.id }) { task -> TaskRow(task) }
            }
        }
    }
}

@Composable
private fun TaskRow(task: OperationTask) {
    val statusColor = when (task.status) {
        TaskStatus.SUCCEEDED, TaskStatus.ROLLED_BACK -> Color(0xFF2E7D32)
        TaskStatus.FAILED -> MaterialTheme.colorScheme.error
        TaskStatus.RUNNING, TaskStatus.QUEUED -> Color(0xFFB26A00)
        TaskStatus.CANCELLED -> MaterialTheme.colorScheme.outline
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(HuiRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(HuiSpacing.l), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
            Row(Modifier.fillMaxWidth()) {
                Text(task.title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text(statusLabel(task.status), color = statusColor, style = MaterialTheme.typography.labelMedium)
            }
            Text(
                "${kindLabel(task.kind)} · 风险 ${riskLabel(task.risk)} · ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(task.createdAt))}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            task.stage?.let { Text("阶段：$it", style = MaterialTheme.typography.bodySmall) }
            task.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            if (task.error == null) task.detail?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (task.rollbackAvailable) {
                Text(
                    task.rollbackReference?.let { "存在回滚点：$it" } ?: "存在回滚点",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

private fun statusLabel(status: TaskStatus): String = when (status) {
    TaskStatus.QUEUED -> "排队中"
    TaskStatus.RUNNING -> "执行中"
    TaskStatus.SUCCEEDED -> "已完成"
    TaskStatus.FAILED -> "失败"
    TaskStatus.CANCELLED -> "已取消"
    TaskStatus.ROLLED_BACK -> "已回滚"
}

private fun riskLabel(risk: TaskRisk): String = when (risk) {
    TaskRisk.LOW -> "低"
    TaskRisk.MEDIUM -> "中"
    TaskRisk.HIGH -> "高"
    TaskRisk.CRITICAL -> "严重"
}

private fun kindLabel(kind: TaskKind): String = when (kind) {
    TaskKind.INSTALL_MODULE -> "模块安装/恢复"
    TaskKind.UNINSTALL_MODULE -> "模块卸载"
    TaskKind.REBOOT -> "重启"
    TaskKind.DIAGNOSTIC -> "诊断"
    TaskKind.AGENT_ACTION -> "Agent 操作"
    TaskKind.FLASH_BOOT -> "启动镜像刷写"
    TaskKind.PATCH_KPM -> "KPM 补丁"
    TaskKind.RESTORE_BOOT -> "镜像恢复"
    TaskKind.REMOVE_ROOT -> "卸载 Root"
    TaskKind.INSTALL_KPM -> "安装 KPM 模块"
    TaskKind.UNINSTALL_KPM -> "卸载 KPM 模块"
    TaskKind.OTHER -> "其他操作"
}
