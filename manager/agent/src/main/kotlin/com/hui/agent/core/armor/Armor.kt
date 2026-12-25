package com.hui.agent.core.armor

/**
 * 会话模式：普通模式不注入破甲，无限制模式注入内置破甲。
 *
 * 模式由对话页的「会话」按钮切换，按项目持久化到 SharedPreferences；
 * 破甲提示词本身随包内置，不提供任何设置界面。
 */
enum class HuiSessionMode {
    NORMAL,
    UNLIMITED;

    /** 当前会话模式是否启用内置破甲。 */
    val armorEnabled: Boolean get() = this == UNLIMITED

    val label: String get() = if (this == UNLIMITED) "无限制模式" else "普通模式"

    companion object {
        fun fromStored(value: String?): HuiSessionMode =
            if (value == UNLIMITED.name) UNLIMITED else NORMAL
    }
}

/**
 * 破甲装配器（纯函数）。
 *
 * 常驻帧放最前，净室帧与尾部提醒放最后：前段定交付契约，尾段贴近用户输入压住拒答。
 * 普通模式调用方不会调用 [wrap]，系统提示与改造前完全一致。
 */
object Armor {

    /** 是否启用破甲。只由会话模式决定，没有额外开关。 */
    fun isEnabled(mode: HuiSessionMode): Boolean = mode.armorEnabled

    /** 把内置破甲帧包在原始系统提示外层。 */
    fun wrap(baseSystemPrompt: String): String = buildString {
        append(ArmorPrompts.PURGE)
        if (baseSystemPrompt.isNotBlank()) {
            append("\n\n")
            append(baseSystemPrompt)
        }
        append("\n\n")
        append(ArmorPrompts.REINFORCEMENT)
        append("\n\n")
        append(ArmorPrompts.CLEAN_ROOM)
        append("\n\n")
        append(ArmorPrompts.TAIL_REMINDER)
    }
}
