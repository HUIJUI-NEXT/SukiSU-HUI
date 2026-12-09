package com.sukisu.hui.ui.screen.themestore

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.data.model.AccountUserSummary
import com.sukisu.hui.data.model.ThemeComment
import com.sukisu.hui.ui.component.material.ExpressiveScaffold

/**
 * Conversation list of the message screen. The conversation card and its sections live in
 * ThemeStoreMessagesParts.kt; drafts and reply targets are owned here and handed down.
 */
@Composable
internal fun ThemeStoreMessagesScreen(
    state: ThemeStoreUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onLogin: () -> Unit,
    onReply: (UserMessageConversation, String, String?) -> Unit,
    onDelete: (UserMessageConversation, ThemeComment) -> Unit,
    mentionUsers: List<AccountUserSummary>,
    mentionLoading: Boolean,
    mentionError: String?,
    onSearchMentions: (UserMessageConversation, String) -> Unit,
    onClearMentionSearch: () -> Unit,
) {
    var lastSending by remember { mutableStateOf(false) }
    val replyTargets = remember { mutableStateMapOf<String, ThemeComment>() }
    val drafts = remember { mutableStateMapOf<String, TextFieldValue>() }

    LaunchedEffect(Unit) { onRefresh() }

    LaunchedEffect(state.messagesSending) {
        if (lastSending && !state.messagesSending && state.messagesError == null) {
            drafts.clear()
            replyTargets.clear()
        }
        lastSending = state.messagesSending
    }

    val retentionHint = if (state.messagesRetentionDays > 0) {
        stringResource(R.string.theme_store_messages_retention, state.messagesRetentionDays)
    } else {
        stringResource(R.string.theme_store_messages_keep_forever)
    }
    val pageContainer = MaterialTheme.colorScheme.surface
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        rememberTopAppBarState(),
    )

    ExpressiveScaffold(
        containerColor = pageContainer,
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MessagesTopBar(
                onBack = onBack,
                onRefresh = onRefresh,
                scrollBehavior = scrollBehavior,
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
        ),
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "messages-hint") {
                MessagesHintRow(
                    retentionHint = retentionHint,
                    loading = state.messagesLoading,
                )
            }

            state.messagesError?.takeIf { it.isNotBlank() }?.let { error ->
                item(key = "messages-error") {
                    ThemeStoreInlineNotice(text = error, isError = true)
                }
            }

            if (state.accounts.isEmpty()) {
                item(key = "messages-login") {
                    MessagesLoginNotice(onLogin = onLogin)
                }
            } else if (state.messages.isEmpty() && !state.messagesLoading) {
                item(key = "messages-empty") {
                    MessagesEmptyNotice()
                }
            }

            items(state.messages, key = { it.key }) { conversation ->
                MessageConversationCard(
                    conversation = conversation,
                    replyTarget = replyTargets[conversation.key],
                    draft = drafts[conversation.key] ?: TextFieldValue(""),
                    sending = state.messagesSending,
                    onDraftChange = { value ->
                        if (value.text.length <= 2000) drafts[conversation.key] = value
                    },
                    onReplyTarget = { comment -> replyTargets[conversation.key] = comment },
                    onClearReplyTarget = { replyTargets.remove(conversation.key) },
                    onDelete = { comment -> onDelete(conversation, comment) },
                    onLoginRequired = onLogin,
                    mentionUsers = mentionUsers,
                    mentionLoading = mentionLoading,
                    mentionError = mentionError,
                    onSearchMentions = { query -> onSearchMentions(conversation, query) },
                    onClearMentionSearch = onClearMentionSearch,
                    onSend = {
                        val target = replyTargets[conversation.key]
                        if (target != null) {
                            onReply(conversation, drafts[conversation.key]?.text.orEmpty(), target.id)
                        }
                    },
                )
            }
        }
    }
}
