package com.sukisu.hui.ui.screen.rootx

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import com.sukisu.hui.core.capability.CapabilityItem
import com.sukisu.hui.core.capability.CapabilityState
import com.sukisu.hui.core.capability.DeviceCapabilityCenter
import com.sukisu.hui.core.capability.DeviceCapabilitySnapshot
import com.sukisu.hui.design.component.HuiCard
import com.sukisu.hui.design.component.HuiCardVariant
import com.sukisu.hui.design.component.HuiGroupDivider
import com.sukisu.hui.design.component.HuiListRow
import com.sukisu.hui.design.component.HuiPulseDot
import com.sukisu.hui.design.component.HuiSectionTitle
import com.sukisu.hui.design.component.HuiStatusPill
import com.sukisu.hui.design.component.HuiStatusTone
import com.sukisu.hui.design.tokens.HuiSpacing

@Composable
internal fun CapabilityCenterSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var refreshToken by remember { mutableIntStateOf(0) }
    val snapshot by produceState<DeviceCapabilitySnapshot?>(null, refreshToken) {
        value = runCatching { DeviceCapabilityCenter.collect(context) }.getOrNull()
    }
    val current = snapshot
    val tone = current?.let { capabilityTone(it) } ?: HuiStatusTone.Pending
    val summary = current?.let {
        "${it.availableCount} 可用 · ${it.degradedCount} 降级 · ${it.unavailableCount} 不可用 · ${it.unknownCount} 未知"
    } ?: "正在读取设备能力"

    Column(modifier) {
        HuiSectionTitle(
            text = "统一设备能力",
            trailing = {
                Text(
            text = current?.let { "就绪度 ${it.healthScore}" } ?: "检测中",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
        HuiCard(
            title = "Root / Kernel / Agent",
            subtitle = summary,
            icon = Icons.Rounded.Memory,
            iconTint = MaterialTheme.colorScheme.primary,
            variant = HuiCardVariant.Tinted,
            status = {
                HuiStatusPill(
                    text = current?.let { "${it.healthScore}/100" } ?: "检测中",
                    tone = tone,
                )
            },
        ) {
            if (current == null) {
                HuiListRow(title = "正在读取证据", subtitle = "不会执行任何写操作")
            } else {
                current.items.forEachIndexed { index, item ->
                    if (index > 0) HuiGroupDivider()
                    CapabilityRow(item)
                }
            }
            HuiGroupDivider()
            HuiListRow(
                title = "重新检测",
                subtitle = "刷新 Root、KMI、扩展、模块和 Agent 状态",
                onClick = { refreshToken++ },
            )
        }
    }
}

@Composable
private fun CapabilityRow(item: CapabilityItem) {
    HuiListRow(
        title = item.title,
        subtitle = buildString {
            append(item.value)
            item.remediation?.let { append(" · ").append(it) }
        },
        leading = { HuiPulseDot(capabilityColor(item.state)) },
        trailing = {
            HuiStatusPill(
                text = capabilityLabel(item.state),
                tone = capabilityTone(item.state),
            )
        },
    )
}

private fun capabilityLabel(state: CapabilityState): String = when (state) {
    CapabilityState.AVAILABLE -> "可用"
    CapabilityState.DEGRADED -> "降级"
    CapabilityState.UNAVAILABLE -> "不可用"
    CapabilityState.UNKNOWN -> "未知"
}

private fun capabilityTone(state: CapabilityState): HuiStatusTone = when (state) {
    CapabilityState.AVAILABLE -> HuiStatusTone.Granted
    CapabilityState.DEGRADED -> HuiStatusTone.Pending
    CapabilityState.UNAVAILABLE -> HuiStatusTone.Denied
    CapabilityState.UNKNOWN -> HuiStatusTone.Info
}

private fun capabilityTone(snapshot: DeviceCapabilitySnapshot): HuiStatusTone = when {
    snapshot.unavailableCount > 0 -> HuiStatusTone.Denied
    snapshot.degradedCount > 0 || snapshot.unknownCount > 0 -> HuiStatusTone.Pending
    else -> HuiStatusTone.Granted
}

private fun capabilityColor(state: CapabilityState) = when (state) {
    CapabilityState.AVAILABLE -> com.sukisu.hui.design.tokens.HuiState.granted
    CapabilityState.DEGRADED -> com.sukisu.hui.design.tokens.HuiState.pending
    CapabilityState.UNAVAILABLE -> com.sukisu.hui.design.tokens.HuiState.denied
    CapabilityState.UNKNOWN -> com.sukisu.hui.design.tokens.HuiState.info
}
