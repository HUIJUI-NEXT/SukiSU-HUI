package com.sukisu.hui.ai

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.sukisu.hui.ai.api.AiHost

/**
 * 对话界面。
 *
 * 三个层次：顶部是可切换的分支与用量，中间是会话，底部是输入与附件。
 * 权限只做展示——“能做什么”由 ViewModel 依据探测结果决定，界面不自行判断。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiChatScreen(
    host: AiHost,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val viewModel: AiChatViewModel = viewModel(
        factory = viewModelFactory { initializer { AiChatViewModel(host) } },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    var pathDialog by remember { mutableStateOf(false) }
    var browser by remember { mutableStateOf(false) }
    var historySheet by remember { mutableStateOf(false) }

    // 图片走系统相册（Android 13+ 是系统照片选择器，旧版本自动回退到相册），
    // 文件走文件选择器。两者分开，点“图片”不会再落到文件管理器里。
    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(AiAttachments.MAX_ATTACHMENTS),
    ) { uris -> viewModel.addAttachmentsFromUris(uris) }

    // 系统文件选择器：*/* 让 MT 管理器、系统文件、网盘客户端都能作为来源出现；
    // 多选由 OpenMultipleDocuments 提供，MP4 在导入阶段被拒。
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> viewModel.addAttachmentsFromUris(uris) }

    LaunchedEffect(Unit) { viewModel.refreshAccess() }
    LaunchedEffect(state.messages.size, state.messages.lastOrNull()?.text) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("H123", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = state.access.describe,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.newConversation() }) {
                        Icon(Icons.Filled.Add, contentDescription = "新建对话")
                    }
                    IconButton(onClick = { historySheet = true }) {
                        Icon(Icons.Filled.List, contentDescription = "历史对话")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "设置")
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (!state.config.isConfigured) {
                ConfigHint(onOpenSettings)
            }

            UsageBar(state.usage)

            if (state.branchCount > 1) {
                BranchBar(
                    branchCount = state.branchCount,
                    active = state.activeBranch,
                    onSwitch = viewModel::switchBranch,
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (state.messages.isEmpty()) {
                    item { EmptyHint(state.access) }
                }
                items(state.messages, key = { it.id }) { message ->
                    MessageBubble(
                        message = message,
                        onConfirm = { viewModel.confirmPending(message.id) },
                        onDismiss = { viewModel.dismissPending(message.id) },
                        onEdit = { viewModel.editMessage(message.id) },
                    )
                }
            }

            if (state.editingMessageId != null) {
                EditingBanner(onCancel = viewModel::cancelEditing)
            }

            if (state.pendingAttachments.isNotEmpty()) {
                PendingAttachments(
                    attachments = state.pendingAttachments,
                    onRemove = viewModel::removeAttachment,
                )
            }

            state.error?.let { error ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::clearError) { Text("知道了") }
                }
            }

            Composer(
                input = state.input,
                sending = state.sending,
                editing = state.editingMessageId != null,
                onInputChange = viewModel::setInput,
                onSend = viewModel::send,
                onCancel = viewModel::cancel,
                // 图片走系统相册（PickVisualMedia），文件走文件选择器（可含 MT 管理器）。
                onPickImage = {
                    imagePicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onPickFile = { filePicker.launch(arrayOf("*/*")) },
                onPath = { pathDialog = true },
            )
        }
    }

    if (pathDialog) {
        PathAttachmentDialog(
            onDismiss = { pathDialog = false },
            onConfirm = { raw ->
                viewModel.addAttachmentFromPath(raw)
                pathDialog = false
            },
            context = context,
        )
    }

    if (browser) {
        FileBrowserDialog(
            host = host,
            onDismiss = { browser = false },
            onPick = { path ->
                viewModel.addAttachmentFromPath(path)
                browser = false
            },
        )
    }

    if (historySheet) {
        ModalBottomSheet(onDismissRequest = { historySheet = false }) {
            HistorySheet(
                conversations = state.conversations,
                currentId = state.conversationId,
                onOpen = {
                    viewModel.openConversation(it)
                    historySheet = false
                },
                onDelete = viewModel::deleteConversation,
                onNew = {
                    viewModel.newConversation()
                    historySheet = false
                },
            )
        }
    }
}

/** 用量条：只显示“已用”，不猜剩余。 */
@Composable
private fun UsageBar(usage: TokenUsage) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "已用 " + usage.total.compactTokens() + " / 1 亿",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "%d%%".format((usage.fraction * 100).toInt()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(2.dp))
        LinearProgressIndicator(
            progress = { usage.fraction },
            modifier = Modifier.fillMaxWidth().height(3.dp),
        )
    }
}

private fun Long.compactTokens(): String = when {
    this >= 10_000_000L -> "%.2f 千万".format(this / 10_000_000.0)
    this >= 10_000L -> "%.1f 万".format(this / 10_000.0)
    else -> toString()
}

@Composable
private fun BranchBar(branchCount: Int, active: Int, onSwitch: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "分支",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        repeat(branchCount) { index ->
            val selected = index == active
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .background(
                        color = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = RoundedCornerShape(11.dp),
                    )
                    .clickable { onSwitch(index) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${index + 1}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun EditingBanner(onCancel: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "正在编辑较早的消息，发送会新建分支",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onCancel) { Text("取消") }
    }
}

@Composable
private fun HistorySheet(
    conversations: List<StoredConversation>,
    currentId: String,
    onOpen: (String) -> Unit,
    onDelete: (String) -> Unit,
    onNew: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("历史对话", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onNew) { Text("新建") }
        }
        if (conversations.isEmpty()) {
            Text(
                text = "还没有保存的对话",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        }
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(conversations, key = { it.id }) { conversation ->
                Surface(
                    onClick = { onOpen(conversation.id) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = if (conversation.id == currentId) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = conversation.title.ifBlank { "新对话" },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = conversation.messages.size.toString() + " 条消息" +
                                    if (conversation.branches.size > 1) " · " + conversation.branches.size + " 分支" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { onDelete(conversation.id) }) { Text("删除") }
                    }
                }
            }
        }
    }
}
