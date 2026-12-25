package com.sukisu.hui.ui.screen.settings.tools

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.design.tokens.HuiRadius

/**
 * The HUI entries on the Tools page. Rendered with plain Material 3 so it looks the same in both
 * the Material and the Miuix shell — the design-system card there would force one look.
 */
@Composable
fun HuiHotToolsSection(
    onOpenRootAcquisition: () -> Unit,
    onOpenHotOps: () -> Unit,
    onOpenOperationTasks: () -> Unit = {},
    onOpenThemeGallery: () -> Unit = {},
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        shape = RoundedCornerShape(HuiRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            ToolRow(
                title = stringResource(R.string.hui_tools_root_title),
                subtitle = stringResource(R.string.hui_tools_root_sub),
                onClick = onOpenRootAcquisition,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ToolRow(
                title = stringResource(R.string.hui_tools_hotops_title),
                subtitle = stringResource(R.string.hui_tools_hotops_sub),
                onClick = onOpenHotOps,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ToolRow(
                title = "任务中心",
                subtitle = "查看安装、重启、诊断和 Agent 操作记录",
                onClick = onOpenOperationTasks,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ToolRow(
                title = "主题",
                subtitle = "内置配色：初音未来、樱、赛博、冰川 等 8 套",
                onClick = onOpenThemeGallery,
            )
        }
    }
}

@Composable
private fun ToolRow(
    title: String,
    subtitle: String,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .defaultMinSize(minHeight = 64.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
