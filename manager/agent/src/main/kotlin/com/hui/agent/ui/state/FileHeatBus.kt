package com.hui.agent.ui.state

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A3 · 文件变更热力总线：Agent 每次成功写入/打补丁后发布被修改的相对路径；
 * 编辑器文件树订阅它并播放一次 300ms 脉冲（HuiFileTree.recentlyChanged）。
 */
object FileHeatBus {
    private val _changed = MutableStateFlow<Set<String>>(emptySet())
    val changed: StateFlow<Set<String>> = _changed.asStateFlow()

    /** 合并/替换最近变更集合（保留最近 20 个路径）。 */
    fun publish(paths: Collection<String>) {
        if (paths.isEmpty()) return
        val merged = (paths + _changed.value).toList().take(20).toSet()
        _changed.value = merged
    }

    fun clear() { _changed.value = emptySet() }
}
