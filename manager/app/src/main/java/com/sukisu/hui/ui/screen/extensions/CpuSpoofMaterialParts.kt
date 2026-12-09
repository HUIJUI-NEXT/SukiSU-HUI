package com.sukisu.hui.ui.screen.extensions

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.screen.settings.tools.CpuPreset

/** Preset dropdown plus the free-form MIDR field of the CPU spoof params section. */
@Composable
internal fun CpuSpoofPresetFields(
    presetList: List<CpuPreset>,
    presetLabels: List<String>,
    selectedPreset: String,
    onPresetSelected: (CpuPreset) -> Unit,
    midr: String,
    onMidrChange: (String) -> Unit,
    enabled: Boolean,
) {
    var presetExpanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = presetExpanded,
        onExpandedChange = { if (enabled) presetExpanded = it },
    ) {
        OutlinedTextField(
            value = presetLabels.getOrElse(presetList.indexOfFirst { it.id == selectedPreset }) { "" },
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(stringResource(R.string.spoof_cpu_midr_preset_label)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = presetExpanded) },
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(
            expanded = presetExpanded,
            onDismissRequest = { presetExpanded = false },
        ) {
            presetList.forEachIndexed { index, preset ->
                DropdownMenuItem(
                    text = { Text(presetLabels[index]) },
                    onClick = {
                        onPresetSelected(preset)
                        presetExpanded = false
                    },
                )
            }
        }
    }

    OutlinedTextField(
        value = midr,
        onValueChange = onMidrChange,
        label = { Text(stringResource(R.string.spoof_cpu_field_midr)) },
        singleLine = true,
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Core accounting header and the per-core filter chips. */
@Composable
internal fun CpuSpoofCorePicker(
    coreCount: Int,
    selectedCores: List<Int>,
    onToggleAll: () -> Unit,
    onToggleCore: (Int) -> Unit,
    enabled: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.spoof_cpu_field_cores),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = onToggleAll,
            enabled = enabled,
        ) {
            Text(stringResource(R.string.spoof_cpu_cores_all))
        }
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
    ) {
        repeat(coreCount) { index ->
            FilterChip(
                selected = index in selectedCores,
                onClick = { if (enabled) onToggleCore(index) },
                label = { Text(stringResource(R.string.spoof_cpu_cores_format, index)) },
                enabled = enabled,
            )
        }
    }
}

/** The advanced (bogomips / hwcap / hwcap2) text fields. */
@Composable
internal fun CpuSpoofAdvancedFields(
    bogomips: String,
    onBogomipsChange: (String) -> Unit,
    hwcap: String,
    onHwcapChange: (String) -> Unit,
    hwcap2: String,
    onHwcap2Change: (String) -> Unit,
    enabled: Boolean,
) {
    OutlinedTextField(
        value = bogomips,
        onValueChange = onBogomipsChange,
        label = { Text(stringResource(R.string.spoof_cpu_field_bogomips)) },
        singleLine = true,
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = hwcap,
        onValueChange = onHwcapChange,
        label = { Text(stringResource(R.string.spoof_cpu_field_hwcap)) },
        singleLine = true,
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = hwcap2,
        onValueChange = onHwcap2Change,
        label = { Text(stringResource(R.string.spoof_cpu_field_hwcap2)) },
        singleLine = true,
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    )
}
