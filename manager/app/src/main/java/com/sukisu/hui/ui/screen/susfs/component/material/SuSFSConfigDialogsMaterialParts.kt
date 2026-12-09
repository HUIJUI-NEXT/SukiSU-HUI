package com.sukisu.hui.ui.screen.susfs.component.material

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R

/**
 * Holds the thirteen static-kstat inputs so the dialog body can stay a layout description.
 * The values, their reset semantics and the `default` substitution on confirm are unchanged.
 */
internal class KstatStaticFieldsMaterial {
    var path by mutableStateOf("")
    var ino by mutableStateOf("")
    var dev by mutableStateOf("")
    var nlink by mutableStateOf("")
    var size by mutableStateOf("")
    var atime by mutableStateOf("")
    var atimeNsec by mutableStateOf("")
    var mtime by mutableStateOf("")
    var mtimeNsec by mutableStateOf("")
    var ctime by mutableStateOf("")
    var ctimeNsec by mutableStateOf("")
    var blocks by mutableStateOf("")
    var blksize by mutableStateOf("")

    fun reset() {
        path = ""
        ino = ""
        dev = ""
        nlink = ""
        size = ""
        atime = ""
        atimeNsec = ""
        mtime = ""
        mtimeNsec = ""
        ctime = ""
        ctimeNsec = ""
        blocks = ""
        blksize = ""
    }

    /** Fills the fields from a stored `path|ino|...|blksize` row; short rows leave them untouched. */
    fun applyConfig(initialConfig: String) {
        val parts = initialConfig.split("|")
        if (parts.size < 13) return
        path = parts[0]
        ino = parts[1].takeUnless { it == "default" }.orEmpty()
        dev = parts[2].takeUnless { it == "default" }.orEmpty()
        nlink = parts[3].takeUnless { it == "default" }.orEmpty()
        size = parts[4].takeUnless { it == "default" }.orEmpty()
        atime = parts[5].takeUnless { it == "default" }.orEmpty()
        atimeNsec = parts[6].takeUnless { it == "default" }.orEmpty()
        mtime = parts[7].takeUnless { it == "default" }.orEmpty()
        mtimeNsec = parts[8].takeUnless { it == "default" }.orEmpty()
        ctime = parts[9].takeUnless { it == "default" }.orEmpty()
        ctimeNsec = parts[10].takeUnless { it == "default" }.orEmpty()
        blocks = parts[11].takeUnless { it == "default" }.orEmpty()
        blksize = parts[12].takeUnless { it == "default" }.orEmpty()
    }
}

@Composable
fun AddKstatStaticallyDialogMaterial(
    showDialog: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String, String, String, String, String, String, String, String, String, String, String) -> Unit,
    isLoading: Boolean,
    initialConfig: String = ""
) {
    val fields = remember { KstatStaticFieldsMaterial() }

    LaunchedEffect(showDialog, initialConfig) {
        if (showDialog && initialConfig.isNotEmpty()) {
            fields.applyConfig(initialConfig)
        } else if (showDialog) {
            fields.reset()
        }
    }

    if (!showDialog) return

    com.sukisu.hui.ui.component.material.ExpressiveDialog(
        onDismissRequest = {
            onDismiss()
            fields.reset()
        },
        title = {
            Text(
                stringResource(
                    if (initialConfig.isNotEmpty()) R.string.edit_kstat_statically_title else R.string.add_kstat_statically_title
                )
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap)
            ) {
                OutlinedTextField(
                    value = fields.path,
                    onValueChange = { fields.path = it },
                    label = { Text(stringResource(R.string.file_or_directory_path_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isLoading,
                    singleLine = true,
                    shape = MaterialTheme.shapes.large
                )

                KstatIdentitySectionMaterial(fields, isLoading)
                KstatTimestampSectionMaterial(fields, isLoading)
                KstatStorageSectionMaterial(fields, isLoading)
                KstatDefaultHintMaterial()
            }
        },
        confirmButton = {
            TextButton(
                onClick = { confirmKstatStaticallyMaterial(fields, onConfirm) },
                enabled = fields.path.isNotBlank() && !isLoading
            ) {
                Text(stringResource(if (initialConfig.isNotEmpty()) R.string.susfs_save else R.string.add))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    fields.reset()
                }
            ) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
internal fun KstatIdentitySectionMaterial(fields: KstatStaticFieldsMaterial, isLoading: Boolean) {
    KstatSectionMaterial(stringResource(R.string.kstat_section_identity)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KstatNumberFieldMaterial("ino", fields.ino, { fields.ino = it }, !isLoading, Modifier.weight(1f))
            KstatNumberFieldMaterial("dev", fields.dev, { fields.dev = it }, !isLoading, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KstatNumberFieldMaterial("nlink", fields.nlink, { fields.nlink = it }, !isLoading, Modifier.weight(1f))
            KstatNumberFieldMaterial("size", fields.size, { fields.size = it }, !isLoading, Modifier.weight(1f))
        }
    }
}

@Composable
internal fun KstatTimestampSectionMaterial(fields: KstatStaticFieldsMaterial, isLoading: Boolean) {
    KstatSectionMaterial(stringResource(R.string.kstat_section_timestamps)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KstatNumberFieldMaterial("atime", fields.atime, { fields.atime = it }, !isLoading, Modifier.weight(1f))
            KstatNumberFieldMaterial("atime_nsec", fields.atimeNsec, { fields.atimeNsec = it }, !isLoading, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KstatNumberFieldMaterial("mtime", fields.mtime, { fields.mtime = it }, !isLoading, Modifier.weight(1f))
            KstatNumberFieldMaterial("mtime_nsec", fields.mtimeNsec, { fields.mtimeNsec = it }, !isLoading, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KstatNumberFieldMaterial("ctime", fields.ctime, { fields.ctime = it }, !isLoading, Modifier.weight(1f))
            KstatNumberFieldMaterial("ctime_nsec", fields.ctimeNsec, { fields.ctimeNsec = it }, !isLoading, Modifier.weight(1f))
        }
    }
}

@Composable
internal fun KstatStorageSectionMaterial(fields: KstatStaticFieldsMaterial, isLoading: Boolean) {
    KstatSectionMaterial(stringResource(R.string.kstat_section_storage)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KstatNumberFieldMaterial("blocks", fields.blocks, { fields.blocks = it }, !isLoading, Modifier.weight(1f))
            KstatNumberFieldMaterial("blksize", fields.blksize, { fields.blksize = it }, !isLoading, Modifier.weight(1f))
        }
    }
}

@Composable
internal fun KstatDefaultHintMaterial() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Text(
            text = stringResource(R.string.hint_use_default_value),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer
        )
    }
}

/** Submits the trimmed fields, substituting `default` for empty ones, then clears the dialog. */
internal fun confirmKstatStaticallyMaterial(
    fields: KstatStaticFieldsMaterial,
    onConfirm: (String, String, String, String, String, String, String, String, String, String, String, String, String) -> Unit
) {
    if (fields.path.isBlank()) return
    onConfirm(
        fields.path.trim(),
        fields.ino.trim().ifBlank { "default" },
        fields.dev.trim().ifBlank { "default" },
        fields.nlink.trim().ifBlank { "default" },
        fields.size.trim().ifBlank { "default" },
        fields.atime.trim().ifBlank { "default" },
        fields.atimeNsec.trim().ifBlank { "default" },
        fields.mtime.trim().ifBlank { "default" },
        fields.mtimeNsec.trim().ifBlank { "default" },
        fields.ctime.trim().ifBlank { "default" },
        fields.ctimeNsec.trim().ifBlank { "default" },
        fields.blocks.trim().ifBlank { "default" },
        fields.blksize.trim().ifBlank { "default" }
    )
    fields.reset()
}

@Composable
internal fun KstatSectionMaterial(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.s),
            content = {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                content()
            }
        )
    }
}

@Composable
internal fun KstatNumberFieldMaterial(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = modifier,
        enabled = enabled,
        singleLine = true,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberSigned
        ),
        shape = MaterialTheme.shapes.large
    )
}
