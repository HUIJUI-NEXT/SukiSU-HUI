package com.sukisu.hui.ui.screen.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.data.game.GameLauncher
import com.sukisu.hui.design.style.LocalHuiVisualStyle
import com.sukisu.hui.design.style.cornerSize
import com.sukisu.hui.design.style.tokens
import com.sukisu.hui.design.tokens.HuiRadius
import com.sukisu.hui.design.tokens.HuiSpacing

/**
 * Minecraft 启动器入口卡。
 *
 * 视觉上和管理器其它卡片同一套语言（同圆角、同节奏、同渐变处理），
 * 但内容只说明一件事：启动器在不在、点一下进不进得去。
 * 已安装时点卡片直接拉起；未安装时变成“去下载”，不做静默失败。
 */
@Composable
internal fun GameLauncherCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var state by remember { mutableStateOf(GameLauncher.State()) }
    var switching by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { state = GameLauncher.probe(context) }

    // 从启动器返回时重置切换态，并重新探测版本（用户可能在那边更新过）。
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && switching) {
                switching = false
                state = GameLauncher.probe(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val accent = Color(0xFF7BE495)
    val accentAlt = Color(0xFF4C8DFF)
    val shape = RoundedCornerShape(
        LocalHuiVisualStyle.current.tokens().cornerSize(HuiRadius.card),
    )

    Surface(
        onClick = {
            if (switching) return@Surface
            if (state.installed) {
                // 两套框架各自独立进程：HUI 是启动方，HCL 以自己的任务栈打开，
                // 从 HCL 按返回会直接回到这里，不需要额外做“返回”逻辑。
                switching = true
                val ok = GameLauncher.launch(context)
                if (!ok) switching = false
            } else {
                GameLauncher.openDownload(context)
            }
        },
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .drawWithCache {
                    val glow = Brush.linearGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.18f),
                            Color.Transparent,
                            accentAlt.copy(alpha = 0.12f),
                        ),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height),
                    )
                    onDrawBehind { drawRect(brush = glow) }
                }
                .padding(HuiSpacing.l),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 方块图标：用两层旋转方块暗示“游戏”，不依赖额外资源。
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(HuiRadius.small))
                        .background(accent.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("⛏", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.size(HuiSpacing.m))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Minecraft",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = when {
                            switching -> stringResource(R.string.game_launcher_switching)
                            !state.installed -> stringResource(R.string.game_launcher_not_installed)
                            state.launchable ->
                                stringResource(R.string.game_launcher_ready, state.version)
                            else -> stringResource(R.string.game_launcher_unlaunchable)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = if (state.installed) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
