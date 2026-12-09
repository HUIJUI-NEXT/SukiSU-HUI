package com.sukisu.hui.ui.screen.themestore

import com.sukisu.hui.design.tokens.HuiSpacing
import android.annotation.SuppressLint
import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.sukisu.hui.R
import com.sukisu.hui.data.model.AccountUserSummary
import com.sukisu.hui.data.model.ThemeComment
import com.sukisu.hui.data.repository.ThemeStoreRepository
import com.sukisu.hui.ui.component.material.TonalCard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

/**
 * Building blocks of the comment section: the per-comment card with its action menu, and the
 * @mention picker. Both are stateless apart from the menu/dialog visibility they own, so the
 * section in `ThemeStoreComments.kt` keeps every decision and these only render.
 */

@Composable
internal fun ThemeStoreCommentRow(
    comment: ThemeComment,
    isReply: Boolean,
    baseUrl: String,
    token: String,
    loggedIn: Boolean,
    onLoginRequired: () -> Unit,
    onReply: (ThemeComment) -> Unit,
    onDelete: (ThemeComment) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val avatarUrl = remember(comment.avatarUrl, baseUrl) {
        if (comment.avatarUrl.isBlank()) {
            null
        } else {
            ThemeStoreRepository.assetUrl(baseUrl, comment.avatarUrl)
        }
    }
    val avatarModel = remember(context, avatarUrl, token) {
        avatarUrl?.let { themeImageRequest(context, it, token) }
    }
    val name = comment.displayName.ifBlank { comment.username }.ifBlank {
        stringResource(R.string.theme_store_comments_anonymous)
    }
    val initial = name.trim().take(1).uppercase(LocalLocale.current.platformLocale).ifBlank { "?" }

    Box(modifier = Modifier.fillMaxWidth()) {
        TonalCard(
            modifier = Modifier.fillMaxWidth(),
            containerColor = if (isReply) {
                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            shape = if (isReply) MaterialTheme.shapes.medium else MaterialTheme.shapes.large,
            onClick = { menuExpanded = true },
            onLongClick = { menuExpanded = true },
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CommentAvatar(
                    initial = initial,
                    model = avatarModel,
                    contentDescription = name,
                    size = if (isReply) 28.dp else 34.dp,
                    style = MaterialTheme.typography.labelMedium,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
                ) {
                    CommentRowHeader(
                        comment = comment,
                        name = name,
                        onOpenMenu = { menuExpanded = true },
                    )
                    Text(
                        text = themeStoreMarkdown(comment.content),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        CommentRowMenu(
            expanded = menuExpanded,
            onDismiss = { menuExpanded = false },
            comment = comment,
            loggedIn = loggedIn,
            onLoginRequired = onLoginRequired,
            onReply = onReply,
            onDelete = onDelete,
        )
    }
}

/** Author badges, timestamp and the overflow button of one comment. */
@Composable
private fun CommentRowHeader(
    comment: ThemeComment,
    name: String,
    onOpenMenu: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (comment.isThemeAuthor) {
            CommentBadge(
                text = stringResource(R.string.theme_store_comments_author_badge),
                highlighted = true,
            )
        }
        if (comment.isAdmin) {
            CommentBadge(
                text = stringResource(R.string.theme_store_comments_admin_badge),
                highlighted = true,
            )
        }
        if (comment.visibility == "author") {
            CommentBadge(
                text = stringResource(R.string.theme_store_comments_private_badge),
                highlighted = false,
            )
        }
        if (comment.mentionsMe) {
            CommentBadge(
                text = stringResource(R.string.theme_store_comments_mentioned_you),
                highlighted = true,
            )
        }
        Spacer(Modifier.weight(1f))
        Text(
            text = formatCommentTime(comment.createdAt),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(2.dp))
        IconButton(
            onClick = onOpenMenu,
            modifier = Modifier.size(28.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = stringResource(R.string.theme_store_more),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** Copy / reply / delete for one comment. */
@Composable
private fun CommentRowMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    comment: ThemeComment,
    loggedIn: Boolean,
    onLoginRequired: () -> Unit,
    onReply: (ThemeComment) -> Unit,
    onDelete: (ThemeComment) -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 0.dp,
        shadowElevation = 3.dp,
    ) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.theme_store_comments_copy)) },
            leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
            onClick = {
                onDismiss()
                val text = comment.content
                scope.launch {
                    clipboard.setClipEntry(
                        ClipEntry(ClipData.newPlainText("theme comment", text)),
                    )
                }
            },
        )
        if (comment.canReply || (!loggedIn && comment.visibility == "public")) {
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(
                            if (loggedIn) {
                                R.string.theme_store_comments_reply
                            } else {
                                R.string.theme_store_comments_login_to_reply
                            },
                        ),
                    )
                },
                leadingIcon = { Icon(Icons.Rounded.AddComment, contentDescription = null) },
                onClick = {
                    onDismiss()
                    if (loggedIn) {
                        onReply(comment)
                    } else {
                        onLoginRequired()
                    }
                },
            )
        }
        if (comment.canDelete) {
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(R.string.theme_store_comments_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                },
                onClick = {
                    onDismiss()
                    onDelete(comment)
                },
            )
        }
    }
}

/** Round avatar: the initial is always drawn, the remote image covers it once it loads. */
@Composable
private fun CommentAvatar(
    initial: String,
    model: Any?,
    contentDescription: String?,
    size: Dp,
    style: TextStyle,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            style = style,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimary,
        )
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
internal fun ThemeStoreMentionPickerDialog(
    users: List<AccountUserSummary>,
    loading: Boolean,
    error: String?,
    onQueryChange: (String) -> Unit,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    LaunchedEffect(query) {
        if (query.isBlank()) {
            onQueryChange("")
            return@LaunchedEffect
        }
        delay(250.milliseconds)
        onQueryChange(query)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        title = { Text(stringResource(R.string.theme_store_comments_mention_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.s)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { value -> query = value.take(32) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = {
                        Text(stringResource(R.string.theme_store_comments_mention_search))
                    },
                    shape = MaterialTheme.shapes.extraLarge,
                )
                if (loading) {
                    CircularWavyProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        stroke = Stroke(width = 2f),
                    )
                }
                error?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                MentionUserList(
                    users = users,
                    loading = loading,
                    query = query,
                    onSelect = onSelect,
                )
                Text(
                    text = stringResource(R.string.theme_store_comments_mention_platforms),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MentionPlatformChips(onSelect = onSelect)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

/** Scrollable result list of the mention search, with its empty and hint states. */
@Composable
private fun MentionUserList(
    users: List<AccountUserSummary>,
    loading: Boolean,
    query: String,
    onSelect: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 220.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
    ) {
        users.forEach { user ->
            MentionUserRow(user = user, onSelect = onSelect)
        }
        if (query.isBlank()) {
            Text(
                text = stringResource(R.string.theme_store_comments_mention_hint),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (users.isEmpty() && !loading) {
            Text(
                text = stringResource(R.string.theme_store_comments_mention_empty),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MentionUserRow(user: AccountUserSummary, onSelect: (String) -> Unit) {
    val name = user.displayName.ifBlank { user.username }
    val initial = name.trim().take(1).uppercase(LocalLocale.current.platformLocale)
        .ifBlank { "?" }
    TonalCard(
        onClick = { onSelect("@" + user.username) },
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        ) {
            CommentAvatar(
                initial = initial,
                model = user.avatarUrl.takeIf { it.isNotBlank() },
                contentDescription = null,
                size = 26.dp,
                style = MaterialTheme.typography.labelSmall,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = "@" + user.username,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (user.isAuthor) {
                CommentBadge(
                    text = stringResource(R.string.theme_store_comments_author_badge),
                    highlighted = true,
                )
            }
        }
    }
}

private val MENTION_PLATFORMS = listOf(
    "github",
    "gitee",
    "bilibili",
    "coolapk",
    "telegram",
    "weibo",
    "xiaohongshu",
    "xda",
    "youtube",
    "afdian",
    "twitter",
    "x",
    "zhihu",
    "threads",
    "douyin",
)

/** Every platform handle is selectable even when the search returns no account. */
@Composable
private fun MentionPlatformChips(onSelect: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MENTION_PLATFORMS.forEach { platform ->
            AssistChip(
                onClick = { onSelect("@$platform") },
                label = {
                    Text(
                        text = "@$platform",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                    )
                },
                shape = MaterialTheme.shapes.small,
            )
        }
    }
}

@Composable
internal fun CommentBadge(text: String, highlighted: Boolean) {
    Surface(
        shape = CircleShape,
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.tertiaryContainer
        },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlighted) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onTertiaryContainer
            },
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

@SuppressLint("ConstantLocale")
private val COMMENT_TIME_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.getDefault())

private fun formatCommentTime(value: String): String {
    if (value.isBlank()) return ""
    return runCatching {
        Instant.parse(value)
            .atZone(ZoneId.systemDefault())
            .format(COMMENT_TIME_FORMAT)
    }.getOrDefault(value)
}
