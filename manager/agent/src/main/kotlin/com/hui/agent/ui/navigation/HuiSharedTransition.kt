package com.hui.agent.ui.navigation

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.hui.agent.ui.theme.LocalReduceMotion

/**
 * SharedTransitionLayout 的单一入口（唯一引用实验 API 的文件）。
 *
 * 版本基线：Compose BOM 2024.09.03（compose-animation 1.7.x）+ navigation-compose 2.8.1。
 * `SharedTransitionLayout` / `sharedElement` / `rememberSharedContentState` 在 1.7.x 标记为
 * `@ExperimentalSharedTransitionApi`，统一在此 `@OptIn`。
 *
 * 降级方案（若未来 Compose 版本改动 experimental 签名导致本文件编译失败）：
 *   1) 删除本文件的两个函数，MainActivity 中把 `HuiSharedLayout { shared -> … }` 改为
 *      直接 `run { … }`（去掉 shared 参数），并删掉 `with(shared) { huiTitleElement(...) }`；
 *   2) 把两处 `titleModifier = with(shared) { huiTitleElement(this, id) }` 改成 `Modifier`；
 *   3) 在 NavHost 上用 `enterTransition = { fadeIn(tween(HuiMotion.FadeMs)) }`、
 *      `exitTransition = { fadeOut(tween(HuiMotion.FadeMs)) }` 提供 AnimatedContent 级淡入淡出。
 * 见 `HuiSharedTransitionFallback.kt` 内可直接替换的代码。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun HuiSharedLayout(content: @Composable (SharedTransitionScope) -> Unit) {
    SharedTransitionLayout {
        // `this` is SharedTransitionScope; capture as value so inner lambdas can use it without label ambiguity
        val scope: SharedTransitionScope = this
        content(scope)
    }
}

/**
 * 项目标题共享元素：dashboard 卡片标题 ↔ chat 顶栏标题。
 * `visibility` 必须是 NavHost `composable { }` 提供的 AnimatedContentScope（它实现 AnimatedVisibilityScope）。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun SharedTransitionScope.huiTitleElement(visibility: AnimatedVisibilityScope, id: String): Modifier =
    if (LocalReduceMotion.current) Modifier else with(this) {
        Modifier.sharedElement(
            rememberSharedContentState(key = "project-title-$id"),
            animatedVisibilityScope = visibility,
        )
    }
