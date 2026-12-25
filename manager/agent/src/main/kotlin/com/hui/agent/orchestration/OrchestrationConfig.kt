package com.hui.agent.orchestration

import android.content.Context
import com.hui.agent.core.orchestration.CommanderDirective

/**
 * 指挥官编排 + 子智能体配置（同一个设置页）。
 *
 * 键都落在 hui_prefs：
 *  - orch_enabled：指挥官总开关
 *  - orch_subagent_enabled：子智能体工具开关（指挥官派活依赖它）
 *  - orch_commander_model：指挥官模型，空 = 跟随对话模型
 *  - orch_worker_model：子智能体默认模型，空 = 跟随对话模型；可填 provider/model（如 xiaoli/gpt-6.1-sol）
 *  - orch_max_subtasks：单轮子任务上限
 */
class OrchestrationConfig(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("hui_prefs", Context.MODE_PRIVATE)

    fun enabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)
    fun setEnabled(value: Boolean) { prefs.edit().putBoolean(KEY_ENABLED, value).apply() }

    fun subagentEnabled(): Boolean = prefs.getBoolean(KEY_SUBAGENT, true)
    fun setSubagentEnabled(value: Boolean) { prefs.edit().putBoolean(KEY_SUBAGENT, value).apply() }

    fun commanderModel(): String? = prefs.getString(KEY_COMMANDER_MODEL, null)?.takeIf { it.isNotBlank() }
    fun setCommanderModel(value: String?) {
        prefs.edit().apply { if (value.isNullOrBlank()) remove(KEY_COMMANDER_MODEL) else putString(KEY_COMMANDER_MODEL, value.trim()) }.apply()
    }

    fun workerModel(): String? = prefs.getString(KEY_WORKER_MODEL, null)?.takeIf { it.isNotBlank() }
    fun setWorkerModel(value: String?) {
        prefs.edit().apply { if (value.isNullOrBlank()) remove(KEY_WORKER_MODEL) else putString(KEY_WORKER_MODEL, value.trim()) }.apply()
    }

    fun maxSubtasks(): Int = prefs.getInt(KEY_MAX_SUBTASKS, CommanderDirective.DEFAULT_MAX_SUBTASKS)
        .coerceIn(CommanderDirective.MIN_SUBTASKS, CommanderDirective.MAX_SUBTASKS)
    fun setMaxSubtasks(value: Int) {
        prefs.edit().putInt(KEY_MAX_SUBTASKS, value.coerceIn(CommanderDirective.MIN_SUBTASKS, CommanderDirective.MAX_SUBTASKS)).apply()
    }

    /** 破甲开启时，指挥官指令块是否应该注入。 */
    fun shouldInjectCommander(armorEnabled: Boolean): Boolean =
        armorEnabled && enabled() && subagentEnabled()

    data class ModelRef(val providerId: String, val model: String) {
        val label: String get() = "$providerId/$model"
    }

    companion object {
        private const val KEY_ENABLED = "orch_enabled"
        private const val KEY_SUBAGENT = "orch_subagent_enabled"
        private const val KEY_COMMANDER_MODEL = "orch_commander_model"
        private const val KEY_WORKER_MODEL = "orch_worker_model"
        private const val KEY_MAX_SUBTASKS = "orch_max_subtasks"

        val SUBTASK_CHOICES: List<Int> = listOf(4, 5, 6, 7, 8)

        /** 解析 "provider/model"；模型名里允许再带 "/"。 */
        fun parseModelRef(raw: String?): ModelRef? {
            val s = raw?.trim().orEmpty()
            val slash = s.indexOf('/')
            if (slash <= 0 || slash >= s.length - 1) return null
            return ModelRef(s.substring(0, slash), s.substring(slash + 1))
        }
    }
}
