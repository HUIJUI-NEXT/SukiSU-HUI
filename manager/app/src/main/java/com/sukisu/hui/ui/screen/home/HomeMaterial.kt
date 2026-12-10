package com.sukisu.hui.ui.screen.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp

/**
 * Material 模式的首页入口。
 *
 * 上游那套 status card / warning stack / stats / info list 已经整体被 [HuiHomeScreen]
 * 的四列网格取代。旧实现（[LegacyHomeLayout] 及其独占的十来个 composable）在这个文件里
 * 没有任何调用点，只把编译时间和阅读成本一起撑大，已经删除；需要找回历史版本时看
 * 提交记录里的 HomeMaterial.kt 即可。
 */
@Composable
fun HomePagerMaterial(
    state: HomeUiState,
    actions: HomeActions,
    bottomInnerPadding: Dp,
) {
    HuiHomeScreen(
        state = state,
        actions = actions,
        bottomInnerPadding = bottomInnerPadding,
    )
}
