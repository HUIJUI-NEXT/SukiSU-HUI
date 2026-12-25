package com.hui.agent.ui.navigation

import androidx.compose.runtime.Immutable
import com.hui.agent.ui.components.HuiGlyphKey

/** 「更多」页的入口条目（独立界面卡片列表）。 */
@Immutable
data class MoreEntry(
    val route: String,
    val label: String,
    val glyph: HuiGlyphKey,
    val detail: String,
    /** true = 顶层标签页（走 onSelect 切换标签），false = 子页面（走 onNavigate 入栈）。 */
    val isTopLevel: Boolean = false,
)

data class MoreSection(val title: String, val entries: List<MoreEntry>)

/** 工具箱入口；显示名称与路由分离，避免改版覆盖旧收藏。 */
val MoreCatalog: List<MoreSection> = listOf(
    MoreSection(
        "模型与记忆", listOf(
            MoreEntry("models", "模型中心", HuiGlyphKey.Models, "服务连接、模型路由与用量记录", isTopLevel = true),
            MoreEntry("hindsight", "Hindsight 记忆", HuiGlyphKey.Agent, "查看、检索和整理项目记忆"),
            MoreEntry("orchestration", "智能体协作", HuiGlyphKey.Steps, "配置指挥官与子智能体"),
            MoreEntry("xiaoli", "小栎 API", HuiGlyphKey.Models, "账号、余额和模型导入"),
        ),
    ),
    MoreSection(
        "工作区工具", listOf(
            MoreEntry("media", "媒体工作室", HuiGlyphKey.Media, "图片、视频和本地素材", isTopLevel = true),
            MoreEntry("editor", "代码编辑器", HuiGlyphKey.Code, "编辑文件 · 语法高亮 · Diff 预览"),
            MoreEntry("diff", "变更对比", HuiGlyphKey.Diff, "逐块接受 / 拒绝 Agent 的补丁"),
            MoreEntry("env", "编码环境", HuiGlyphKey.Terminal, "rootfs · proot · 工具链安装"),
        ),
    ),
    MoreSection(
        "设置与权限", listOf(
            MoreEntry("settings", "设置", HuiGlyphKey.Settings, "外观、权限与运行环境", isTopLevel = true),
            MoreEntry("permissions", "权限与初始化", HuiGlyphKey.Shield, "Shizuku · 无障碍 · 无 Root 依赖"),
            MoreEntry("appperms", "权限管理", HuiGlyphKey.Shield, "哪些权限还没开 · 一键申请"),
            MoreEntry("audit", "审计日志", HuiGlyphKey.Details, "模型路由、工具调用与确认记录"),
            MoreEntry("about", "关于", HuiGlyphKey.Details, "HUI Agent 简介 · 赞助入口"),
        ),
    ),
)

/** 「更多」标签页下，仍算在「更多」分组的顶层路由（导航栏显示为选中）。 */
internal val moreGroupRoutes: Set<String> =
    setOf("more", "media", "models", "settings")
