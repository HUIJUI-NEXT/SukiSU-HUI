package com.sukisu.hui.ui.screen.themestore

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.data.model.AccountUserSummary
import com.sukisu.hui.data.model.ThemeComment
import com.sukisu.hui.ui.component.material.TopBarBackButton
import com.sukisu.hui.ui.component.material.expressiveTopAppBarColors

/**
 * Sections of the messages screen. Drafts, reply targets and the mention dialog stay where the
 * caller can see them; everything here renders one conversation.
 */

@Composable
internal fun MessagesTopBar(
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    LargeFlexibleTopAppBar(
        title = { Text(stringResource(R.string.theme_store_messages_title)) },
        navigationIcon = { TopBarBackButton(onClick = onBack) },
        actions = {
            IconButton(
                onClick = onRefresh,
                colors = themeStoreTopBarIconColors(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.theme_store_messages_refresh),
                )
            }
        },
        colors = expressiveTopAppBarColors(),
        windowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
        ),
        scrollBehavior = scrollBehavior,
    )
}

@Composable
internal fun MessagesHintRow(retentionHint: String, loading: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "$retentionHint · ${stringResource(R.string.theme_store_messages_long_press_hint)}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (loading) {
            CircularWavyProgressIndicator(
                modifier = Modifier.size(18.dp),
                stroke = Stroke(width = 2f),
            )
        }
    }
}

@Composable
internal fun MessagesLoginNotice(onLogin: () -> Unit) {
    ThemeStoreInlineNotice(
        text = stringResource(R.string.theme_store_messages_login_required),
    )
    Button(
        onClick = onLogin,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
    ) {
        Text(stringResource(R.string.theme_store_messages_sign_in))
    }
}

@Composable
internal fun MessagesEmptyNotice() {
    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp)) {
        Text(
            text = stringResource(R.string.theme_store_messages_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun MessageConversationCard(
    conversation: UserMessageConversation,
    replyTarget: ThemeComment?,
    draft: TextFieldValue,
    sending: Boolean,
    onDraftChange: (TextFieldValue) -> Unit,
    onReplyTarget: (ThemeComment) -> Unit,
    onClearReplyTarget: () -> Unit,
    onDelete: (ThemeComment) -> Unit,
    onLoginRequired: () -> Unit,
    mentionUsers: List<AccountUserSummary>,
    mentionLoading: Boolean,
    mentionError: String?,
    onSearchMentions: (String) -> Unit,
    onClearMentionSearch: () -> Unit,
    onSend: () -> Unit,
) {
    var showMentionDialog by remember { mutableStateOf(false) }
    val themeName = conversation.conversation.themeName
        .ifBlank { conversation.conversation.themeId }
    val subtitle = messageConversationSubtitle(conversation)
    ThemeStoreSectionCard(
        title = themeName,
        icon = Icons.AutoMirrored.Rounded.Chat,
        subtitle = subtitle.ifBlank { null },
        modifier = Modifier.fillMaxWidth(),
    ) {
        MessageThreadColumn(
            conversation = conversation,
            onLoginRequired = onLoginRequired,
            onReplyTarget = onReplyTarget,
            onDelete = onDelete,
        )
        MessageReplyTargetBanner(
            replyTarget = replyTarget,
            onClearReplyTarget = onClearReplyTarget,
        )
        MessageComposer(
            draft = draft,
            replyTarget = replyTarget,
            sending = sending,
            onDraftChange = onDraftChange,
            onSend = onSend,
            onMention = {
                showMentionDialog = true
                onClearMentionSearch()
            },
        )
    }

    if (showMentionDialog) {
        ThemeStoreMentionPickerDialog(
            users = mentionUsers,
            loading = mentionLoading,
            error = mentionError,
            onQueryChange = onSearchMentions,
            onSelect = { token ->
                onDraftChange(draft.insertAtSelection("$token "))
                showMentionDialog = false
                onClearMentionSearch()
            },
            onDismiss = {
                showMentionDialog = false
                onClearMentionSearch()
            },
        )
    }
}

@Composable
private fun messageConversationSubtitle(conversation: UserMessageConversation): String {
    val author = conversation.conversation.themeAuthor
    return buildString {
        if (author.isNotBlank()) append(author)
        if (conversation.conversation.isThemeAuthor) {
            if (isNotEmpty()) append(" · ")
            append(stringResource(R.string.theme_store_messages_my_theme))
        }
        if (conversation.conversation.mentioned) {
            if (isNotEmpty()) append(" · ")
            append(stringResource(R.string.theme_store_comments_mentioned_you))
        }
        val accountName = conversation.account.session.user.displayName
            .ifBlank { conversation.account.session.user.username }
        if (accountName.isNotBlank()) {
            if (isNotEmpty()) append(" · ")
            append(accountName)
        }
    }
}

@Composable
private fun MessageThreadColumn(
    conversation: UserMessageConversation,
    onLoginRequired: () -> Unit,
    onReplyTarget: (ThemeComment) -> Unit,
    onDelete: (ThemeComment) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.s)) {
        conversation.conversation.comments.forEach { thread ->
            ThemeStoreCommentRow(
                comment = thread,
                isReply = false,
                baseUrl = conversation.account.source.baseUrl,
                token = conversation.account.source.token,
                loggedIn = true,
                onLoginRequired = onLoginRequired,
                onReply = onReplyTarget,
                onDelete = onDelete,
            )
            thread.replies.forEach { reply ->
                Box(modifier = Modifier.padding(start = 22.dp)) {
                    ThemeStoreCommentRow(
                        comment = reply,
                        isReply = true,
                        baseUrl = conversation.account.source.baseUrl,
                        token = conversation.account.source.token,
                        loggedIn = true,
                        onLoginRequired = onLoginRequired,
                        onReply = onReplyTarget,
                        onDelete = onDelete,
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageReplyTargetBanner(
    replyTarget: ThemeComment?,
    onClearReplyTarget: () -> Unit,
) {
    AnimatedVisibility(
        visible = replyTarget != null,
        enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
            expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()),
        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
            shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec()),
    ) {
        replyTarget?.let { target ->
            val name = target.displayName.ifBlank { target.username }
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.theme_store_comments_replying, name),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onClearReplyTarget) {
                        Text(stringResource(R.string.theme_store_comments_cancel_reply))
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageComposer(
    draft: TextFieldValue,
    replyTarget: ThemeComment?,
    sending: Boolean,
    onDraftChange: (TextFieldValue) -> Unit,
    onMention: () -> Unit,
    onSend: () -> Unit,
) {
    OutlinedTextField(
        value = draft,
        onValueChange = onDraftChange,
        modifier = Modifier.fillMaxWidth(),
        placeholder = {
            Text(
                stringResource(
                    if (replyTarget == null) R.string.theme_store_messages_select_reply
                    else R.string.theme_store_messages_reply_placeholder,
                ),
            )
        },
        enabled = replyTarget != null,
        minLines = 2,
        maxLines = 4,
        shape = MaterialTheme.shapes.extraLarge,
    )
    if (replyTarget != null) {
        ThemeStoreMarkdownToolbar(
            value = draft,
            onValueChange = onDraftChange,
            onMention = onMention,
        )
    }

    Button(
        onClick = onSend,
        enabled = replyTarget != null && draft.text.isNotBlank() && !sending,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp),
    ) {
        if (sending) {
            CircularWavyProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = MaterialTheme.colorScheme.onPrimary,
                trackColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.24f),
                stroke = Stroke(width = 2f),
            )
            Spacer(Modifier.width(6.dp))
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Send,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(stringResource(R.string.theme_store_comments_send))
    }
}
