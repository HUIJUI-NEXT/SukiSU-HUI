package com.sukisu.hui.ui.screen.extensions

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.screen.settings.tools.CpuPreset
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.textStyles

/** Preset dropdown plus the free-form MIDR field, miuix flavour. */
@Composable
internal fun CpuSpoofPresetFieldsMiuix(
    presetList: List<CpuPreset>,
    presetLabels: List<String>,
    selectedPreset: String,
    onPresetSelected: (CpuPreset) -> Unit,
    midr: String,
    onMidrChange: (String) -> Unit,
    enabled: Boolean,
) {
    OverlayDropdownPreference(
        title = stringResource(R.string.spoof_cpu_midr_preset_label),
        summary = presetLabels.getOrElse(presetList.indexOfFirst { it.id == selectedPreset }) { "" },
        items = presetLabels,
        selectedIndex = presetList.indexOfFirst { it.id == selectedPreset }.coerceAtLeast(0),
        onSelectedIndexChange = { index -> onPresetSelected(presetList[index]) },
        enabled = enabled,
    )

    TextField(
        value = midr,
        onValueChange = onMidrChange,
        label = stringResource(R.string.spoof_cpu_field_midr),
        useLabelAsPlaceholder = true,
        singleLine = true,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Core accounting header and the per-core chips, miuix flavour. */
@Composable
internal fun CpuSpoofCorePickerMiuix(
    coreCount: Int,
    selectedCores: List<Int>,
    onToggleAll: () -> Unit,
    onToggleCore: (Int) -> Unit,
    enabled: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(stringResource(R.string.spoof_cpu_field_cores), style = textStyles.body1)
        TextButton(
            text = stringResource(R.string.spoof_cpu_cores_all),
            colors = if (selectedCores.size == coreCount) {
                ButtonDefaults.textButtonColorsPrimary()
            } else {
                ButtonDefaults.textButtonColors()
            },
            onClick = onToggleAll,
            enabled = enabled,
        )
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
    ) {
        repeat(coreCount) { index ->
            val isSelected = index in selectedCores
            TextButton(
                text = stringResource(R.string.spoof_cpu_cores_format, index),
                colors = if (isSelected) {
                    ButtonDefaults.textButtonColorsPrimary()
                } else {
                    ButtonDefaults.textButtonColors()
                },
                onClick = { onToggleCore(index) },
                enabled = enabled,
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .semantics { this.selected = isSelected },
                cornerRadius = 20.dp,
            )
        }
    }
}

/** The advanced (bogomips / hwcap / hwcap2) text fields, miuix flavour. */
@Composable
internal fun CpuSpoofAdvancedFieldsMiuix(
    bogomips: String,
    onBogomipsChange: (String) -> Unit,
    hwcap: String,
    onHwcapChange: (String) -> Unit,
    hwcap2: String,
    onHwcap2Change: (String) -> Unit,
    enabled: Boolean,
) {
    TextField(
        value = bogomips,
        onValueChange = onBogomipsChange,
        label = stringResource(R.string.spoof_cpu_field_bogomips),
        useLabelAsPlaceholder = true,
        singleLine = true,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    )
    TextField(
        value = hwcap,
        onValueChange = onHwcapChange,
        label = stringResource(R.string.spoof_cpu_field_hwcap),
        useLabelAsPlaceholder = true,
        singleLine = true,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    )
    TextField(
        value = hwcap2,
        onValueChange = onHwcap2Change,
        label = stringResource(R.string.spoof_cpu_field_hwcap2),
        useLabelAsPlaceholder = true,
        singleLine = true,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    )
}
