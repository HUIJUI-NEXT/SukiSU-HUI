package com.sukisu.hui.ui.screen.modulerepo

import androidx.compose.runtime.Immutable
import com.sukisu.hui.data.model.RepoModule

/**
 * 模块仓库顶部的"圈子热门"精选。
 *
 * 不在代码里写死全表：按星标降序取前若干条，再剔除几个不适合放进精选的
 * （演示模块、脚本、元模块里的挂载实现）。数据全部来自内置 registry，
 * 不额外请求网络——离线也能看到。
 */
@Immutable
data class RepoFeatured(
    val modules: List<RepoModule> = emptyList(),
)

object RepoFeaturedBuilder {

    /** 精选数量上限。太长了就不是"精选"，是换了个排法。 */
    private const val LIMIT = 8

    /**
     * 精选里不想出现的：
     * - ksuwebui_demo：演示用的模块，装了没意义
     * - 脚本类：不是可安装模块
     */
    private val excludedIds = setOf(
        "ksuwebui_demo",
    )

    fun build(all: List<RepoModule>): RepoFeatured {
        val picked = all.asSequence()
            .filter { !it.isScript }
            .filter { it.moduleId !in excludedIds }
            .filter { (it.stars ?: 0) > 0 }
            .sortedWith(
                compareByDescending<RepoModule> { it.stars ?: 0 }
                    .thenByDescending { it.latestReleaseEpoch }
            )
            .take(LIMIT)
            .toList()
        return RepoFeatured(picked)
    }
}
