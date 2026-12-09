package com.sukisu.hui.ui.screen.themestore

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.data.model.ThemeComment

@Composable
internal fun ThemeStoreCommentsSection(
    state: ThemeStoreUiState,
    baseUrl: String,
    token: String,
    loggedIn: Boolean,
    onLogin: () -> Unit,
    onRefresh: () -> Unit,
    onSend: (String) -> Unit,
    onDelete: (ThemeComment) -> Unit,
    onReplyTargetChange: (ThemeComment?) -> Unit,
    onVisibilityChange: (String) -> Unit,
    onSearchMentions: (String) -> Unit,
    onClearMentionSearch: () -> Unit,
) {
    val retentionHint = when {
        state.commentsRetentionDays > 0 ->
            stringResource(R.string.theme_store_comments_retention, state.commentsRetentionDays)
        else -> stringResource(R.string.theme_store_comments_keep_forever)
    }
    var draft by rememberSaveable(
        state.commentsThemeKey,
        stateSaver = TextFieldValue.Saver,
    ) {
        mutableStateOf(TextFieldValue(""))
    }
    var showMentionDialog by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<ThemeComment?>(null) }
    var lastSentCount by remember { mutableLongStateOf(state.commentsSentCount) }
    LaunchedEffect(state.commentsSentCount) {
        if (state.commentsSentCount != lastSentCount) {
            draft = TextFieldValue("")
            lastSentCount = state.commentsSentCount
        }
    }

    ThemeStoreSectionCard(
        title = stringResource(R.string.theme_store_comments_title),
        icon = Icons.AutoMirrored.Rounded.Chat,
        subtitle = if (loggedIn) {
            "$retentionHint · ${stringResource(R.string.theme_store_comments_long_press_hint)}"
        } else {
            retentionHint
        },
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        CommentsHeaderRow(
            loading = state.commentsLoading,
            count = state.comments.sumOf { 1 + it.replies.size },
            onRefresh = onRefresh,
        )
        state.commentsError?.takeIf { it.isNotBlank() }?.let { error ->
            ThemeStoreInlineNotice(text = error, isError = true)
        }
        CommentsThreadList(
            comments = state.comments,
            loading = state.commentsLoading,
            baseUrl = baseUrl,
            token = token,
            loggedIn = loggedIn,
            onLogin = onLogin,
            onReplyTargetChange = onReplyTargetChange,
            onDelete = { deleteTarget = it },
        )
        if (!loggedIn) {
            ThemeStoreInlineNotice(text = stringResource(R.string.theme_store_comments_login_hint))
            Button(
                onClick = onLogin,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.theme_store_comments_login))
            }
        } else {
            CommentsComposer(
                state = state,
                draft = draft,
                onDraftChange = { draft = it },
                onReplyTargetChange = onReplyTargetChange,
                onVisibilityChange = onVisibilityChange,
                onSend = onSend,
                onMention = {
                    showMentionDialog = true
                    onClearMentionSearch()
                },
            )
        }
    }

    deleteTarget?.let { target ->
        CommentsDeleteDialog(
            onDismiss = { deleteTarget = null },
            onConfirm = {
                deleteTarget = null
                onDelete(target)
            },
        )
    }

    if (showMentionDialog) {
        ThemeStoreMentionPickerDialog(
            users = state.mentionUsers,
            loading = state.mentionLoading,
            error = state.mentionError,
            onQueryChange = onSearchMentions,
            onSelect = { mention ->
                draft = draft.insertAtSelection("$mention ")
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

/** Count / loading label plus the refresh chip. */
@Composable
private fun CommentsHeaderRow(
    loading: Boolean,
    count: Int,
    onRefresh: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularWavyProgressIndicator(
                modifier = Modifier.size(16.dp),
                stroke = Stroke(width = 2f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.theme_store_comments_loading),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                text = stringResource(R.string.theme_store_comments_count, count),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.weight(1f))
        AssistChip(
            onClick = onRefresh,
            label = { Text(stringResource(R.string.theme_store_comments_refresh)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
            shape = MaterialTheme.shapes.small,
        )
    }
}

/** One thread per top-level comment, replies indented under their parent. */
@Composable
private fun CommentsThreadList(
    comments: List<ThemeComment>,
    loading: Boolean,
    baseUrl: String,
    token: String,
    loggedIn: Boolean,
    onLogin: () -> Unit,
    onReplyTargetChange: (ThemeComment?) -> Unit,
    onDelete: (ThemeComment) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.s)) {
        if (comments.isEmpty() && !loading) {
            Text(
                text = stringResource(R.string.theme_store_comments_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        comments.forEach { thread ->
            ThemeStoreCommentRow(
                comment = thread,
                isReply = false,
                baseUrl = baseUrl,
                token = token,
                loggedIn = loggedIn,
                onLoginRequired = onLogin,
                onReply = onReplyTargetChange,
                onDelete = onDelete,
            )
            thread.replies.forEach { reply ->
                Box(modifier = Modifier.padding(start = 22.dp)) {
                    ThemeStoreCommentRow(
                        comment = reply,
                        isReply = true,
                        baseUrl = baseUrl,
                        token = token,
                        loggedIn = loggedIn,
                        onLoginRequired = onLogin,
                        onReply = onReplyTargetChange,
                        onDelete = onDelete,
                    )
                }
            }
        }
    }
}

/** Reply banner, draft field, markdown toolbar, visibility chips and the send button. */
@Composable
private fun CommentsComposer(
    state: ThemeStoreUiState,
    draft: TextFieldValue,
    onDraftChange: (TextFieldValue) -> Unit,
    onReplyTargetChange: (ThemeComment?) -> Unit,
    onVisibilityChange: (String) -> Unit,
    onSend: (String) -> Unit,
    onMention: () -> Unit,
) {
    AnimatedVisibility(
        visible = state.commentReplyTarget != null,
        enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
            expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()),
        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
            shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec()),
    ) {
        state.commentReplyTarget?.let { target ->
            val targetName = target.displayName.ifBlank { target.username }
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
                        text = stringResource(
                            R.string.theme_store_comments_replying,
                            targetName,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onReplyTargetChange(null) }) {
                        Text(stringResource(R.string.theme_store_comments_cancel_reply))
                    }
                }
            }
        }
    }

    OutlinedTextField(
        value = draft,
        onValueChange = { value -> if (value.text.length <= 2000) onDraftChange(value) },
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text(stringResource(R.string.theme_store_comments_placeholder)) },
        minLines = 2,
        maxLines = 5,
        shape = MaterialTheme.shapes.extraLarge,
    )
    ThemeStoreMarkdownToolbar(
        value = draft,
        onValueChange = onDraftChange,
        onMention = onMention,
    )
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
    ) {
        FilterChip(
            selected = state.commentVisibility == "public",
            onClick = { onVisibilityChange("public") },
            label = { Text(stringResource(R.string.theme_store_comments_public)) },
        )
        FilterChip(
            selected = state.commentVisibility == "author",
            onClick = { onVisibilityChange("author") },
            label = { Text(stringResource(R.string.theme_store_comments_private)) },
        )
    }
    Button(
        onClick = { if (draft.text.isNotBlank()) onSend(draft.text) },
        enabled = draft.text.isNotBlank() && !state.commentsSending,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp),
    ) {
        if (state.commentsSending) {
            CircularWavyProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = MaterialTheme.colorScheme.onPrimary,
                trackColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.24f),
                stroke = Stroke(width = 2f),
            )
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Send,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            stringResource(
                if (state.commentsSending) R.string.theme_store_comments_sending
                else R.string.theme_store_comments_send,
            ),
        )
    }
}

@Composable
private fun CommentsDeleteDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        title = { Text(stringResource(R.string.theme_store_comments_delete)) },
        text = { Text(stringResource(R.string.theme_store_comments_delete_confirm)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.theme_store_comments_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

internal fun TextFieldValue.insertAtSelection(insert: String): TextFieldValue {
    val start = selection.min
    val end = selection.max
    val newText = text.substring(0, start) + insert + text.substring(end)
    return TextFieldValue(newText, selection = TextRange(start + insert.length))
}

internal fun TextFieldValue.applyMarkdown(
    prefix: String,
    suffix: String = prefix,
    placeholder: String = "",
): TextFieldValue {
    val start = selection.min
    val end = selection.max
    val selected = text.substring(start, end)
    val body = selected.ifEmpty { placeholder }
    val inserted = prefix + body + suffix
    val newText = text.substring(0, start) + inserted + text.substring(end)
    val newSelection = if (selected.isEmpty()) {
        TextRange(start + prefix.length, start + prefix.length + body.length)
    } else {
        TextRange(start + inserted.length)
    }
    return TextFieldValue(newText, selection = newSelection)
}

@Composable
internal fun ThemeStoreMarkdownToolbar(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onMention: (() -> Unit)? = null,
    mentionEnabled: Boolean = true,
) {
    val boldPlaceholder = stringResource(R.string.theme_store_comments_format_bold_text)
    val italicPlaceholder = stringResource(R.string.theme_store_comments_format_italic_text)
    val codePlaceholder = stringResource(R.string.theme_store_comments_format_code_text)
    val linkPlaceholder = stringResource(R.string.theme_store_comments_format_link_text)
    val newline = System.lineSeparator()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            onClick = { onValueChange(value.applyMarkdown("**", "**", boldPlaceholder)) },
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = Modifier.height(32.dp),
        ) {
            Text("B", fontWeight = FontWeight.Bold)
        }
        TextButton(
            onClick = { onValueChange(value.applyMarkdown("*", "*", italicPlaceholder)) },
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = Modifier.height(32.dp),
        ) {
            Text("I", fontStyle = FontStyle.Italic)
        }
        TextButton(
            onClick = { onValueChange(value.applyMarkdown("`", "`", codePlaceholder)) },
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = Modifier.height(32.dp),
        ) {
            Text("</>", fontFamily = FontFamily.Monospace)
        }
        TextButton(
            onClick = {
                onValueChange(
                    value.applyMarkdown(
                        prefix = "${newline}```${newline}",
                        suffix = "${newline}```${newline}",
                        placeholder = codePlaceholder,
                    ),
                )
            },
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = Modifier.height(32.dp),
        ) {
            Text("```", fontFamily = FontFamily.Monospace)
        }
        TextButton(
            onClick = {
                onValueChange(value.applyMarkdown("[", "](https://)", linkPlaceholder))
            },
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = Modifier.height(32.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Link,
                contentDescription = stringResource(R.string.theme_store_comments_format_link),
                modifier = Modifier.size(18.dp),
            )
        }
        if (onMention != null) {
            AssistChip(
                onClick = onMention,
                enabled = mentionEnabled,
                label = { Text(stringResource(R.string.theme_store_comments_mention_button)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.AddComment,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                shape = MaterialTheme.shapes.small,
            )
        }
    }
}
