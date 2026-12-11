package com.sukisu.hui.ui.component.choosekmidialog

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.data.kernel.BundledKernels
import com.sukisu.hui.ui.component.material.SegmentedColumn
import com.sukisu.hui.ui.component.material.SegmentedRadioItem
import com.sukisu.hui.ui.util.getCurrentKmi
import com.sukisu.hui.ui.util.getSupportedKmis
import kotlin.collections.map

@Composable
fun ChooseKmiDialogMaterial(
    show: Boolean,
    onDismissRequest: () -> Unit,
    onSelected: (String?) -> Unit
) {
    if (!show) return

    val context = LocalContext.current

    val supportedKMIs by produceState(initialValue = emptyList()) {
        // ksud 在“内核还没装”的设备上根本答不出来，列表会是空的，
        // 对话框就成了一个点不动的空壳。这时退回到 APK 自带的 ko：
        // 这批 KMI 就是这台机器能装的集合。
        val fromKsud = runCatching { getSupportedKmis() }.getOrDefault(emptyList())
        value = if (fromKsud.isNotEmpty()) {
            fromKsud
        } else {
            BundledKernels.list(context).map { it.kmi }.distinct().sorted()
        }
    }

    val currentKmi by produceState(initialValue = "") {
        val fromKsud = runCatching { getCurrentKmi() }.getOrDefault("")
        value = fromKsud.ifBlank { BundledKernels.match(context)?.kmi.orEmpty() }
    }

    val selectedKmi = remember(currentKmi) { mutableStateOf(currentKmi) }

    AlertDialog(
        onDismissRequest = {
            onDismissRequest()
            selectedKmi.value = currentKmi
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSelected(selectedKmi.value)
                    onDismissRequest()
                },
                enabled = supportedKMIs.contains(selectedKmi.value)
            ) {
                Text(stringResource(id = R.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = {
                onDismissRequest()
                selectedKmi.value = currentKmi
            }) {
                Text(stringResource(id = android.R.string.cancel))
            }
        },
        title = {
            Text(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                text = stringResource(R.string.select_kmi),
                textAlign = TextAlign.Center
            )
        },
        text = {
            SegmentedColumn(
                content = supportedKMIs.map { kmi ->
                    {
                        SegmentedRadioItem(
                            title = kmi,
                            summary = if (kmi == currentKmi) stringResource(R.string.current_device_kmi) else null,
                            selected = selectedKmi.value == kmi,
                            onClick = { selectedKmi.value = kmi }
                        )
                    }
                }
            )
        }
    )
}
