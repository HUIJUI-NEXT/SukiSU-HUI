package com.hui.agent.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 降级路径（仅当 HuiSharedTransition.kt 的实验 API 在当前 Compose 版本编译失败时启用）。
 *
 * 启用步骤：
 *  1. 在 MainActivity 中把 `HuiSharedLayout { shared -> … }` 改为 `run { … }`（去掉 shared 参数）。
 *  2. 两处 `titleModifier = with(shared) { huiTitleElement(vis, id) }` 改为
 *     `titleModifier = HuiTitleFallback.title(id)`。
 *  3. NavHost 上补 AnimatedContent 级淡入淡出（Compose 1.7 的 NavHost 支持 enter/exitTransition）：
 *
 * ```kotlin
 * NavHost(
 *     navController = nav, startDestination = "dashboard",
 *     enterTransition = { fadeIn(tween(HuiMotion.FadeMs, easing = HuiMotion.Standard)) },
 *     exitTransition = { fadeOut(tween(HuiMotion.FadeMs, easing = HuiMotion.Standard)) },
 *     popEnterTransition = { fadeIn(tween(HuiMotion.FadeMs, easing = HuiMotion.Standard)) },
 *     popExitTransition = { fadeOut(tween(HuiMotion.FadeMs, easing = HuiMotion.Standard)) },
 * )
 * ```
 *
 * 该文件不引用任何实验 API，可在任何 Compose 1.7+ 版本编译。
 */
object HuiTitleFallback {
    /** 与 SharedTransitionScope.huiTitleElement 等价的“无共享元素”实现：恒等 Modifier。 */
    @Composable
    fun title(id: String): Modifier = Modifier
}
