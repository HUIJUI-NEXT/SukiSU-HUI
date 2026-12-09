package com.sukisu.hui.ui.screen.ai

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sukisu.hui.ai.host.ManagerAiTarget
import com.sukisu.hui.ui.component.bottombar.BottomBarDestination
import com.sukisu.hui.ui.LocalMainPagerState
import com.sukisu.hui.ai.api.AiFeatureBridge
import com.sukisu.hui.ui.navigation3.LocalNavigator
import com.sukisu.hui.ui.navigation3.Route
import com.sukisu.hui.ui.theme.AiAssistantMaterialTheme

/**
 * H123 作为导航栏的第四页。
 *
 * 这一页嵌在分页器里，所以“关闭”和独立路由的意义不同：关掉整页会把用户弹回首页，
 * 而导航栏页应该留在原处。这里把 onClose 映射为回到首页，设置与页面跳转仍然走导航。
 */
@Composable
fun AiAssistantPager(bottomInnerPadding: Dp, isCurrentPage: Boolean) {
    val navigator = LocalNavigator.current
    val mainPagerState = LocalMainPagerState.current

    if (!AiFeatureBridge.isAvailable) {
        Box(Modifier.fillMaxSize()) {
            androidx.compose.material3.Text(
                text = "助手模块未包含在此构建",
                modifier = Modifier.padding(24.dp),
                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            )
        }
        return
    }

    // 不在这里 return：分页器把相邻页也组合一次，而 settledPage 在动画结束前
    // 可能与 page 不相等，靠它决定“是否渲染”会让页面整块空白。内容始终组合，
    // 靠下面的 alpha/高度收敛开销。

    AiAssistantMaterialTheme {
        // Miuix 的 bottomBar 是浮层：Scaffold 给出的底部内边距可能是 0，直接用会把
        // 输入框和导航栏叠在一起。这里给一个下限，保证两者不重叠。
        val bottomInset = if (bottomInnerPadding > 0.dp) bottomInnerPadding else 96.dp
        Box(
            Modifier
                .fillMaxSize()
                .padding(bottom = bottomInset)
                .graphicsLayer { if (!isCurrentPage) alpha = 0f },
        ) {
            AiFeatureBridge.ChatScreen(
                onClose = { mainPagerState.animateToPage(BottomBarDestination.Home.ordinal) },
                onOpenSettings = { navigator.push(Route.AiSettings) },
                onNavigate = { target ->
                    when (target) {
                        is ManagerAiTarget.Tab -> {
                            mainPagerState.animateToPage(target.pageIndex)
                            navigator.popUntil { it is Route.Main }
                        }

                        is ManagerAiTarget.Push -> navigator.navigateTo(target.route)
                    }
                },
            )
        }
    }
}
