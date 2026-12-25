package com.hui.agent.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.hui.agent.ui.theme.LocalOrbitPalette
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hui.agent.core.agent.TurnState
import com.hui.agent.core.agent.TurnStatus
import com.hui.agent.ui.components.HuiGlyph
import com.hui.agent.ui.components.HuiGlyphKey
import com.hui.agent.ui.theme.HuiMotion
import com.hui.agent.ui.theme.LocalHuiSemanticColors
import com.hui.agent.ui.theme.LocalReduceMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 不以消息数驱动滚动：流式段落、键盘和附件预览都会改变末尾的布局位置。 */
@Stable
internal class ChatScroll(
    val list: LazyListState,
    private val scope: CoroutineScope,
    private val follow: MutableState<Boolean>,
    private val reduced: State<Boolean>,
) {
    var following by follow
    var unread by mutableStateOf(false)
    private var jumping by mutableStateOf(false)

    fun latest() {
        scope.launch {
            jumping = true
            following = false
            try {
                val last = list.layoutInfo.totalItemsCount - 1
                if (last >= 0) {
                    if (reduced.value || last - list.firstVisibleItemIndex > 12) list.scrollToItem(last)
                    else list.animateScrollToItem(last)
                }
                following = true
                unread = false
            } finally {
                jumping = false
            }
        }
    }

    fun jumpToStep(index: Int) {
        jumping = true
        following = false
        scope.launch {
            try {
                // 等到折叠的步骤真正进入列表后再定位，否则索引会被夹到旧列表末端。
                withFrameNanos { }
                if (reduced.value) list.scrollToItem(index) else list.animateScrollToItem(index)
            } finally {
                jumping = false
            }
        }
    }

    suspend fun observeLayout(enabled: State<Boolean>, dragging: State<Boolean>) {
        // 等用户拖动/惯性滚动停止再重新贴底；布局导致 canScrollForward 变化并不意味着主动离开。
        snapshotFlow {
            val layout = list.layoutInfo
            val scrollable = list.canScrollForward
            when {
                !enabled.value || jumping -> null
                dragging.value -> ScrollAction.Detach
                list.isScrollInProgress -> null
                layout.totalItemsCount == 0 || layout.viewportSize.height == 0 -> null
                !scrollable -> ScrollAction.Attach
                following -> ScrollAction.Follow
                else -> null
            }
        }.collect { action ->
            when (action) {
                ScrollAction.Detach -> following = false
                ScrollAction.Attach -> { following = true; unread = false }
                ScrollAction.Follow -> {
                    // 末尾固定为一个很短的锚点，即使最后一条消息比整个视口还高也能完整滚到底。
                    val last = list.layoutInfo.totalItemsCount - 1
                    // 独立子任务：手势可中断本次定位而不会取消整个布局观察器。
                    if (last >= 0) scope.launch {
                        if (following && !jumping && !dragging.value && !list.isScrollInProgress) list.scrollToItem(last)
                    }
                }
                null -> Unit
            }
        }
    }

    private enum class ScrollAction { Attach, Detach, Follow }
}

@Composable
internal fun rememberChatScroll(turn: State<TurnState>, enabled: Boolean): ChatScroll {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val follow = rememberSaveable { mutableStateOf(true) }
    val reduced = rememberUpdatedState(LocalReduceMotion.current)
    val chat = remember(list) { ChatScroll(list, scope, follow, reduced) }
    val dragging = list.interactionSource.collectIsDraggedAsState()
    val active = rememberUpdatedState(enabled)
    LaunchedEffect(chat) { chat.observeLayout(active, dragging) }
    LaunchedEffect(chat, turn) {
        // 同一个 assistant 消息继续流式输出也算更新；不能只监听列表长度。
        var previous = turn.value.messages.lastOrNull()
        snapshotFlow { turn.value.messages.lastOrNull() }.collect { latest ->
            if (!chat.following && latest != null && latest != previous && latest.role != "user") chat.unread = true
            previous = latest
        }
    }
    return chat
}

@Composable
internal fun ChatJumpButton(scroll: ChatScroll, pendingProposal: Boolean, modifier: Modifier = Modifier) {
    val visible by remember(scroll) { derivedStateOf { !scroll.following && scroll.list.canScrollForward } }
    AnimatedVisibility(
        visible = visible, modifier = modifier,
        enter = if (LocalReduceMotion.current) androidx.compose.animation.EnterTransition.None else fadeIn(tween(HuiMotion.FadeMs)) + slideInVertically(tween(HuiMotion.FadeMs, easing = HuiMotion.Standard)) { it / 2 },
        exit = if (LocalReduceMotion.current) androidx.compose.animation.ExitTransition.None else fadeOut(tween(HuiMotion.FadeMs)) + slideOutVertically(tween(HuiMotion.FadeMs, easing = HuiMotion.Exit)) { it / 2 },
    ) {
        ChatJumpContent(scroll, pendingProposal)
    }
}

@Composable
private fun ChatJumpContent(scroll: ChatScroll, pendingProposal: Boolean) {
    val highlighted = pendingProposal || scroll.unread
    val p = LocalOrbitPalette.current
    Surface(
        onClick = scroll::latest,
        modifier = Modifier,
        shape = CircleShape,
        color = if (highlighted) p.indigoSoft else p.raisedTop,
        contentColor = if (highlighted) p.indigoOnSoft else p.indigo,
        border = BorderStroke(1.dp, if (highlighted) p.indigo.copy(alpha = .55f) else p.hairlineStrong),
        shadowElevation = if (LocalReduceMotion.current) 0.dp else 5.dp,
    ) {
        Row(Modifier.semantics { contentDescription = "回到底部" }.heightIn(min = 46.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            HuiGlyph(HuiGlyphKey.Down, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(when { pendingProposal -> "查看待确认提案"; scroll.unread -> "有新消息"; else -> "回到底部" }, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** 仅入场时播放，不随 token 更新反复改变内容高度。 */
@Composable
internal fun Modifier.chatEntrance(active: Boolean): Modifier {
    if (!active || LocalReduceMotion.current) return this
    val progress = remember { Animatable(0f) }
    LaunchedEffect(progress) { progress.animateTo(1f, tween(HuiMotion.EnterMs, easing = HuiMotion.Expressive)) }
    return graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * HuiMotion.RevealOffsetDp.dp.toPx()
    }
}

/** Entry motion is only for live work; loaded history should be immediately readable. */
@Composable
internal fun Modifier.chatLiveEntrance(active: Boolean): Modifier =
    if (active && !LocalReduceMotion.current) chatEntrance(true) else this

internal fun TurnStatus.inProgress(): Boolean = when (this) {
    TurnStatus.THINKING, TurnStatus.ACTING, TurnStatus.AWAITING_CONFIRMATION,
    TurnStatus.AWAITING_PROPOSAL, TurnStatus.PAUSED -> true
    else -> false
}

internal fun TurnStatus.chatLabel(): String = when (this) {
    TurnStatus.IDLE -> "就绪"
    TurnStatus.THINKING -> "思考中"
    TurnStatus.ACTING -> "执行中"
    TurnStatus.AWAITING_CONFIRMATION -> "等待确认"
    TurnStatus.AWAITING_PROPOSAL -> "待确认提案"
    TurnStatus.PAUSED -> "已暂停"
    TurnStatus.DONE -> "已完成"
    TurnStatus.FAILED -> "执行失败"
    TurnStatus.CANCELLED -> "已停止"
}

@Composable
internal fun WorkIndicator(status: TurnStatus, modifier: Modifier = Modifier) {
    val running = status == TurnStatus.ACTING || status == TurnStatus.THINKING
    val colors = MaterialTheme.colorScheme
    val color = when {
        running -> colors.primary
        status == TurnStatus.FAILED -> colors.error
        status.inProgress() -> LocalHuiSemanticColors.current.blocked.content
        else -> colors.tertiary
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (running && !LocalReduceMotion.current) {
            val loop = rememberInfiniteTransition(label = "chatWork")
            val phase = loop.animateFloat(
                initialValue = 0f, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(HuiMotion.ToolSpinMs, easing = LinearEasing), RepeatMode.Restart),
                label = "workPhase",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(3) { i ->
                    Box(Modifier.size(4.dp).graphicsLayer {
                        val wave = kotlin.math.sin(2 * Math.PI * (phase.value - i * .15f)).toFloat()
                        alpha = .7f + .3f * wave
                        translationY = -2.dp.toPx() * wave
                    }.background(color, CircleShape))
                }
            }
        } else Box(Modifier.size(6.dp).background(color, CircleShape))
        Text(status.chatLabel(), color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
