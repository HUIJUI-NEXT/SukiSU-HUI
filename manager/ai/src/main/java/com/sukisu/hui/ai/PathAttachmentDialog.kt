package com.sukisu.hui.ai

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Attach a file by path.
 *
 * A system picker cannot reach /data/adb or /data/media paths below the app's own
 * sandbox, so the manager's root access is what makes this dialog useful: paste any
 * readable path and it becomes an attachment.
 */
@Composable
internal fun PathAttachmentDialog(
    context: android.content.Context,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var path by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("按路径添加") },
        text = {
            Column {
                Text(
                    text = "可以填 /sdcard 下的路径，也可以填 /data/adb 等需要 root 才能读的位置。",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    label = { Text("文件路径") },
                    singleLine = true,
                    placeholder = { Text("/sdcard/Download/example.zip") },
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = path.isNotBlank(),
                onClick = { onConfirm(path.trim()) },
            ) { Text("添加") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
