package com.sukisu.hui.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sukisu.hui.ai.api.AiHost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

data class AiChatMessage(
    val id: Long,
    val role: Role,
    val text: String,
    val attachments: List<AiAttachment> = emptyList(),
    val pendingAction: AiPendingAction? = null,
    val streaming: Boolean = false,
    val failed: Boolean = false,
) {
    enum class Role { User, Assistant }
}

data class AiChatState(
    val messages: List<AiChatMessage> = emptyList(),
    val input: String = "",
    val sending: Boolean = false,
    val access: AiAccess = AiAccess(AiAccessLevel.Chat, AiRootSource.None, false),
    val config: AiConfig = AiConfig("", "", "", 0.7),
    val pendingAttachments: List<AiAttachment> = emptyList(),
    val error: String? = null,
    val lastPromptTokens: Int = 0,
    val lastCompletionTokens: Int = 0,
    val ownerUnlocked: Boolean = false,
    /** 当前会话 id；为空表示还没落盘的新会话。 */
    val conversationId: String = "",
    /** 历史会话列表，按更新时间倒序。 */
    val conversations: List<StoredConversation> = emptyList(),
    /** 当前会话的分支数与活动分支，用于“上一版/下一版”切换。 */
    val branchCount: Int = 1,
    val activeBranch: Int = 0,
    /** 累计用量，用于展示 1 亿额度用了多少。 */
    val usage: TokenUsage = TokenUsage(),
    /** 正在编辑重发的消息 id，非空时输入框是“编辑并重发”模式。 */
    val editingMessageId: Long? = null,
)

/**
 * Drives one conversation.
 *
 * The loop is deliberately explicit rather than a generic agent framework: one user
 * turn may produce several tool calls, each of which is either executed immediately
 * (read-only) or turned into a pending action the user must confirm (writes). Only
 * after the tool results come back does the model get another turn.
 */
class AiChatViewModel(private val host: AiHost) : ViewModel() {

    private val _state = MutableStateFlow(AiChatState())
    val state: StateFlow<AiChatState> = _state.asStateFlow()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val executor = AiToolExecutor(host)
    private val history = mutableListOf<AiMessage>()
    private val store = AiConversationStore(host.context)
    private val usageStore = AiUsageStore(host.context)
    private var job: Job? = null
    private var nextId = 0L
    private var branchIndex = 0

    init {
        refreshConfig()
        _state.update {
            it.copy(
                ownerUnlocked = AiOwnerUnlock.isUnlocked(host.context),
                conversations = store.loadAll(),
                usage = usageStore.load(),
            )
        }
    }

    /** 新建一个空会话，不落盘直到第一轮结束。 */
    fun newConversation() {
        cancel()
        history.clear()
        branchIndex = 0
        _state.update {
            it.copy(
                messages = emptyList(),
                input = "",
                pendingAttachments = emptyList(),
                error = null,
                conversationId = "",
                branchCount = 1,
                activeBranch = 0,
                editingMessageId = null,
            )
        }
    }

    /** 打开一条历史会话。 */
    fun openConversation(id: String) {
        cancel()
        val conversation = store.load(id) ?: return
        applyConversation(conversation, conversation.activeBranch)
        _state.update { it.copy(conversations = store.loadAll()) }
    }

    fun deleteConversation(id: String) {
        val remaining = store.delete(id)
        val current = _state.value.conversationId
        _state.update { it.copy(conversations = remaining) }
        if (current == id) newConversation()
    }

    /** 在同一会话内切换到另一条分支。 */
    fun switchBranch(index: Int) {
        val conversation = store.load(_state.value.conversationId) ?: return
        if (index !in conversation.branches.indices) return
        applyConversation(conversation, index)
        store.upsert(conversation.copy(activeBranch = index, updatedAt = System.currentTimeMillis()))
    }

    /** 进入编辑模式：把那条用户消息填回输入框，发送时从该点分出分支。 */
    fun editMessage(messageId: Long) {
        val message = _state.value.messages.firstOrNull { it.id == messageId } ?: return
        if (message.role != AiChatMessage.Role.User) return
        _state.update {
            it.copy(
                input = message.text,
                editingMessageId = messageId,
            )
        }
    }

    fun cancelEditing() {
        _state.update { it.copy(editingMessageId = null, input = "") }
    }

    private fun applyConversation(conversation: StoredConversation, branch: Int) {
        branchIndex = branch
        val stored = conversation.branches.getOrElse(branch) { emptyList() }
        history.clear()
        stored.forEach { message ->
            history += AiMessage(message.role, message.text)
        }
        _state.update {
            it.copy(
                messages = stored.map { m ->
                    AiChatMessage(
                        id = nextId++,
                        role = if (m.role == "user") AiChatMessage.Role.User else AiChatMessage.Role.Assistant,
                        text = m.text,
                    )
                },
                conversationId = conversation.id,
                branchCount = conversation.branches.size,
                activeBranch = branch,
                editingMessageId = null,
            )
        }
    }

    /**
     * 把当前分支写回仓库。
     *
     * 标题取第一条用户消息的前半段：会话列表需要能认出来的名字，
     * 全用"新对话"会让人无法区分。
     */
    private fun persist() {
        val state = _state.value
        val id = state.conversationId.ifBlank { "c" + System.currentTimeMillis() }
        val existing = store.load(id)
        val stored = history.map { StoredMessage(it.role, it.content, time = System.currentTimeMillis()) }
        val branches = (existing?.branches ?: listOf(emptyList())).toMutableList()
        while (branches.size <= branchIndex) branches.add(emptyList())
        branches[branchIndex] = stored
        val title = stored.firstOrNull { it.role == "user" }?.text?.take(24)?.replace('\n', ' ')
            ?.ifBlank { "新对话" } ?: "新对话"
        val conversation = StoredConversation(
            id = id,
            title = title,
            branches = branches,
            activeBranch = branchIndex,
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
        )
        val all = store.upsert(conversation)
        if (state.conversationId != id) {
            _state.update { it.copy(conversationId = id) }
        }
        _state.update { it.copy(conversations = all, branchCount = branches.size, activeBranch = branchIndex) }
    }

    fun refreshConfig() {
        _state.update { it.copy(config = AiConfig.load(host.context)) }
    }

    fun refreshAccess() {
        viewModelScope.launch {
            val access = AiAccessProbe.probe(host)
            _state.update { it.copy(access = access) }
        }
    }

    fun setInput(text: String) {
        _state.update { it.copy(input = text) }
    }

    fun addAttachment(attachment: AiAttachment) {
        _state.update { it.copy(pendingAttachments = it.pendingAttachments + attachment) }
    }

    /** Picked from the system picker: the resolver read happens on IO. */
    fun addAttachmentFromUri(uri: android.net.Uri) {
        viewModelScope.launch {
            AiAttachments.fromUri(host.context, uri)
                .onSuccess { addAttachment(it) }
                .onFailure { error ->
                    _state.update { it.copy(error = error.message ?: "无法读取所选文件") }
                }
        }
    }

    /**
     * 系统选择器一次返回多个 URI。
     *
     * 数量上限在 [AiAttachments.fromUris] 里执行；这里只把被拒绝的原因汇总成一条提示，
     * 不让用户以为文件静默消失了。
     */
    fun addAttachmentsFromUris(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val (accepted, rejected) = withContext(Dispatchers.IO) {
                AiAttachments.fromUris(host.context, uris)
            }
            _state.update { current ->
                val room = (AiAttachments.MAX_ATTACHMENTS - current.pendingAttachments.size).coerceAtLeast(0)
                current.copy(
                    pendingAttachments = current.pendingAttachments + accepted.take(room),
                    error = rejected.firstOrNull(),
                )
            }
        }
    }

    /** Typed or pasted path: root can read anywhere, so this is the fallback for /data paths. */
    fun addAttachmentFromPath(raw: String) {
        viewModelScope.launch {
            AiAttachments.fromPath(host.context, raw)
                .onSuccess { addAttachment(it) }
                .onFailure { error ->
                    _state.update { it.copy(error = error.message ?: "无法读取该路径") }
                }
        }
    }

    fun removeAttachment(index: Int) {
        _state.update { current ->
            if (index !in current.pendingAttachments.indices) current
            else current.copy(pendingAttachments = current.pendingAttachments.filterIndexed { i, _ -> i != index })
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.update { current ->
            current.copy(sending = false, messages = current.messages.map { it.copy(streaming = false) })
        }
    }

    /** Sends the composer content as one user turn. */
    /** 发送输入框内容。编辑模式下从被编辑的那条消息开始分叉。 */
    fun send() {
        val current = _state.value
        if (current.sending) return
        val text = current.input.trim()
        val attachments = current.pendingAttachments
        if (text.isEmpty() && attachments.isEmpty()) return
        if (!current.config.isConfigured) {
            _state.update { it.copy(error = "请先在设置里填入你自己的接口地址、密钥和模型名") }
            return
        }

        val editingId = current.editingMessageId
        if (editingId != null) {
            // 分支：截断到被编辑消息之前，把新内容作为新分支的起点。
            val cut = current.messages.indexOfFirst { it.id == editingId }
            if (cut >= 0) {
                truncateToBranchPoint(cut)
            }
        }

        val userText = buildUserContent(text, attachments)
        history += AiMessage("user", userText)
        val userMessage = AiChatMessage(
            id = nextId++,
            role = AiChatMessage.Role.User,
            text = text.ifBlank { "（附件）" },
            attachments = attachments,
        )
        _state.update {
            it.copy(
                messages = it.messages + userMessage,
                input = "",
                pendingAttachments = emptyList(),
                sending = true,
                error = null,
                editingMessageId = null,
            )
        }
        runTurn()
    }

    /** Runs the model until it stops asking for tools. */
    private fun runTurn() {
        job = viewModelScope.launch {
            try {
                var toolRounds = 0
                while (true) {
                    val assistantId = nextId++
                    val placeholder = AiChatMessage(
                        id = assistantId,
                        role = AiChatMessage.Role.Assistant,
                        text = "",
                        streaming = true,
                    )
                    _state.update { it.copy(messages = it.messages + placeholder) }

                    val result = streamOnce(assistantId)
                    when (result) {
                        is TurnResult.Text -> {
                            history += AiMessage("assistant", result.text)
                            finish(assistantId, result.text)
                            break
                        }

                        is TurnResult.ToolCall -> {
                            val toolName = result.name
                            val args = result.arguments
                            if (!AiTools.allowedNames(_state.value.access.level).contains(toolName)) {
                                history += AiMessage(
                                    "tool",
                                    "工具 $toolName 在当前权限（${_state.value.access.level.label}）下不可用。",
                                )
                                finish(assistantId, "当前权限下我做不到这件事：$toolName 需要更高权限。")
                                break
                            }
                            if (executor.isDestructive(toolName)) {
                                val pending = AiPendingAction(
                                    tool = toolName,
                                    arguments = args,
                                    title = describeTool(toolName),
                                    detail = describeArguments(args),
                                )
                                history += AiMessage("assistant", "（等待用户确认：$toolName）")
                                _state.update { current ->
                                    current.copy(
                                        messages = current.messages.map {
                                            if (it.id == assistantId) {
                                                it.copy(
                                                    text = "我需要你确认一下再动手。",
                                                    pendingAction = pending,
                                                    streaming = false,
                                                )
                                            } else {
                                                it
                                            }
                                        },
                                        sending = false,
                                    )
                                }
                                return@launch
                            }
                            val outcome = executor.execute(toolName, args)
                            history += AiMessage("tool", outcomeText(toolName, outcome))
                            _state.update { current ->
                                current.copy(
                                    messages = current.messages.map {
                                        if (it.id == assistantId) it.copy(text = "", streaming = false) else it
                                    },
                                )
                            }
                            toolRounds++
                            if (toolRounds > MAX_TOOL_ROUNDS) {
                                finish(assistantId, "工具调用次数过多，先停在这里。")
                                break
                            }
                        }

                        is TurnResult.Failure -> {
                            _state.update { current ->
                                current.copy(
                                    messages = current.messages.map {
                                        if (it.id == assistantId) it.copy(text = result.message, failed = true, streaming = false) else it
                                    },
                                    sending = false,
                                    error = result.message,
                                )
                            }
                            return@launch
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _state.update { it.copy(sending = false) }
            }
        }
    }

    private sealed interface TurnResult {
        data class Text(val text: String) : TurnResult
        data class ToolCall(val name: String, val arguments: String) : TurnResult
        data class Failure(val message: String) : TurnResult
    }

    private suspend fun streamOnce(assistantId: Long): TurnResult {
        val config = _state.value.config
        val client = AiClient(config)
        val tools = AiTools.schema(_state.value.access.level)
        val messages = buildList {
            add(
                AiMessage(
                    "system",
                    systemPrompt(_state.value.access, hostName(), _state.value.ownerUnlocked),
                ),
            )
            addAll(history)
        }
        val collected = StringBuilder()
        var toolCall: AiStreamEvent.ToolCall? = null

        try {
            client.chat(messages, tools).collect { event ->
                when (event) {
                    is AiStreamEvent.Text -> {
                        collected.append(event.delta)
                        _state.update { current ->
                            current.copy(
                                messages = current.messages.map {
                                    if (it.id == assistantId) it.copy(text = collected.toString()) else it
                                },
                            )
                        }
                    }

                    is AiStreamEvent.ToolCall -> toolCall = event
                    is AiStreamEvent.Finished -> {
                        val usage = usageStore.add(event.promptTokens, event.completionTokens)
                        _state.update {
                            it.copy(
                                lastPromptTokens = event.promptTokens,
                                lastCompletionTokens = event.completionTokens,
                                usage = usage,
                            )
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AiClient.logFailure("chat", e)
            return TurnResult.Failure(humanError(e))
        }

        toolCall?.let { call ->
            if (call.name.isNotBlank()) return TurnResult.ToolCall(call.name, call.arguments)
        }
        val text = collected.toString().trim()
        return if (text.isEmpty()) {
            TurnResult.Failure("模型没有返回内容")
        } else {
            TurnResult.Text(text)
        }
    }

    /** HTTP and transport errors, phrased so the user knows which side failed. */
    private fun humanError(error: Throwable): String = when (error) {
        is AiHttpException -> when (error.status) {
            401, 403 -> "密钥无效或无权限（HTTP ${error.status}），请在设置里检查密钥。"
            404 -> "接口地址不对（HTTP 404），请确认地址以 /v1 结尾。"
            429 -> "请求太频繁或额度用尽（HTTP 429）。"
            in 500..599 -> "中转站暂时不可用（HTTP ${error.status}）。"
            else -> "请求失败（HTTP ${error.status}）。"
        }

        is java.net.UnknownHostException -> "找不到接口地址对应的主机，请检查地址或网络。"
        is java.net.SocketTimeoutException -> "请求超时，网络可能不稳定。"
        is java.io.IOException -> "网络错误：${error.javaClass.simpleName}"
        else -> "出错：${error.message ?: error.javaClass.simpleName}"
    }

    private fun finish(assistantId: Long, text: String) {
        _state.update { current ->
            current.copy(
                messages = current.messages.map {
                    if (it.id == assistantId) it.copy(text = text, streaming = false) else it
                },
                sending = false,
            )
        }
        persist()
    }

    /**
     * 从被编辑的那条用户消息处开一条新分支。
     *
     * 旧分支原样保留：用户改了一句话又反悔时，还能切回去看原来那轮的回答，
     * 不需要重新请求一次（那会再花一次 token）。
     */
    private fun truncateToBranchPoint(cut: Int) {
        val state = _state.value
        val id = state.conversationId
        val keptMessages = state.messages.take(cut)
        val keptHistory = history.take(cut)
        history.clear()
        history.addAll(keptHistory)
        // 先把旧分支落盘，再切到新分支，避免覆盖掉原来的对话。
        if (id.isNotBlank()) persist()
        branchIndex = (store.load(id)?.branches?.size ?: 1)
        _state.update { it.copy(messages = keptMessages, branchCount = branchIndex + 1, activeBranch = branchIndex) }
    }

    /** The user accepted a destructive action; run it and let the model narrate the result. */
    fun confirmPending(messageId: Long) {
        val message = _state.value.messages.firstOrNull { it.id == messageId } ?: return
        val pending = message.pendingAction ?: return
        _state.update { current ->
            current.copy(
                messages = current.messages.map {
                    if (it.id == messageId) it.copy(pendingAction = null, text = "已确认，正在执行…", streaming = false) else it
                },
                sending = true,
            )
        }
        job = viewModelScope.launch {
            val outcome = executor.execute(pending.tool, pending.arguments)
            history += AiMessage("tool", outcomeText(pending.tool, outcome))
            _state.update { current ->
                current.copy(
                    messages = current.messages.map {
                        if (it.id == messageId) it.copy(text = outcomeText(pending.tool, outcome)) else it
                    },
                )
            }
            // Give the model a chance to explain what happened.
            runTurn()
        }
    }

    fun dismissPending(messageId: Long) {
        val message = _state.value.messages.firstOrNull { it.id == messageId } ?: return
        val pending = message.pendingAction ?: return
        history += AiMessage("tool", "用户取消了 $pending.tool 的执行。")
        _state.update { current ->
            current.copy(
                messages = current.messages.map {
                    if (it.id == messageId) it.copy(pendingAction = null, text = "已取消，没有做任何修改。") else it
                },
            )
        }
    }

    private fun outcomeText(tool: String, result: AiToolResult): String = when (result) {
        is AiToolResult.Ok -> "工具 $tool 返回：\n${result.text.take(MAX_TOOL_TEXT)}"
        is AiToolResult.Denied -> "工具 $tool 被拒绝：${result.reason}"
        is AiToolResult.Failed -> "工具 $tool 失败：${result.reason}"
    }

    private fun describeTool(tool: String): String = when (tool) {
        AiTools.SHELL -> "执行 shell 命令"
        AiTools.MODULE_INSTALL -> "安装模块"
        AiTools.SUPERUSER_SET -> "修改 root 授权"
        AiTools.EXTENSION_SET -> "修改内核扩展"
        AiTools.SUSFS_SET -> "修改 SuSFS 配置"
        AiTools.THEME_SET -> "修改外观设置"
        else -> tool
    }

    private fun describeArguments(raw: String): String = runCatching {
        json.parseToJsonElement(raw).jsonObject.entries.joinToString("\n") { (key, value) ->
            "$key: ${value.toString().trim('"')}"
        }
    }.getOrDefault(raw)

    private fun hostName(): String =
        runCatching { host.context.applicationInfo.loadLabel(host.context.packageManager).toString() }
            .getOrDefault("root 管理器")

    private companion object {
        const val MAX_TOOL_ROUNDS = 6
        const val MAX_TOOL_TEXT = 4000
    }
}
