package com.sukisu.hui.ai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sukisu.hui.ai.api.AiHost
import kotlinx.coroutines.launch

/**
 * A small directory browser driven by the root shell.
 *
 * The system document picker cannot reach /data/adb, and on this build its
 * activity-result plumbing would drag in a navigation-event dependency that is not
 * in the offline cache. Listing through the shell solves both: anything root can
 * read is reachable, and no extra dependency is needed.
 */
@Composable
internal fun FileBrowserDialog(
    host: AiHost,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var path by remember { mutableStateOf("/sdcard") }
    var entries by remember { mutableStateOf<List<Entry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun load(target: String) {
        loading = true
        error = null
        val escaped = target.replace("'", "'\\''")
        val out = host.executeRootShell("ls -1Ap '$escaped' 2>/dev/null | head -300")
        if (out.exitCode != 0 || out.output.isBlank()) {
            entries = emptyList()
            error = if (out.exitCode != 0) "无法读取该目录" else null
        } else {
            entries = out.output.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { name ->
                    val isDir = name.endsWith("/")
                    Entry(
                        name = name.trimEnd('/'),
                        isDirectory = isDir,
                        fullPath = (if (target.endsWith("/")) target else "$target/") + name.trimEnd('/'),
                    )
                }
                .sortedWith(compareByDescending<Entry> { it.isDirectory }.thenBy { it.name.lowercase() })
                .toList()
        }
        loading = false
    }

    LaunchedEffect(path) { load(path) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择文件") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = path,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                    )
                    TextButton(onClick = { path = path.substringBeforeLast('/', "") .ifBlank { "/" } }) {
                        Text("上级")
                    }
                }
                if (loading) {
                    Text("读取中…", style = MaterialTheme.typography.bodySmall)
                }
                error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(entries, key = { it.fullPath }) { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (entry.isDirectory) {
                                        path = entry.fullPath
                                    } else {
                                        onPick(entry.fullPath)
                                    }
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(if (entry.isDirectory) "📁" else "📄")
                            Text(
                                text = entry.name,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("/sdcard", "/sdcard/Download", "/data/adb").forEach { quick ->
                        TextButton(onClick = { path = quick }) { Text(quick.removePrefix("/")) }
                    }
                }
                Text(
                    text = "也可以直接在输入框里粘贴路径。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

private data class Entry(val name: String, val isDirectory: Boolean, val fullPath: String)
