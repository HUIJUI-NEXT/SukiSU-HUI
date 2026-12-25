package com.hui.agent.ui.screens

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hui.agent.core.workspace.RootfsStatus
import com.hui.agent.ui.components.HuiScreenHeader
import com.hui.agent.ui.components.HuiBadge
import com.hui.agent.ui.theme.LocalHuiSemanticColors
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.HuiThemeMode
import com.hui.agent.ui.theme.LocalReduceMotion
import com.hui.agent.ui.viewmodel.SettingsUiState
import com.hui.agent.ui.viewmodel.SettingsViewModel
import kotlin.math.roundToInt

private enum class SettingSection(val title: String) {
    MODELS("模型与服务"), DISPLAY("外观与交互"), PRIVACY("网络与隐私"),
    SYSTEM("权限与系统"), AGENT("记忆与协作"), INFO("应用信息"),
}

/** Match static labels and synonyms only, never key values, paths or account details. */
private enum class Setting(val group: SettingSection, val title: String, val keywords: String) {
    MODELS(SettingSection.MODELS, "模型中心", "路由 策略 连接 API Key 密钥 供应商 默认 锁定 影子 观测 CSV 导出"),
    XIAOLI(SettingSection.MODELS, "小栎 API", "登录 账号 余额 导入 Key xiaoli"),
    LOCAL(SettingSection.MODELS, "本地模型", "离线 运行时 模型文件路径 GGUF MNN TFLite llamacpp litert"),
    THEME(SettingSection.DISPLAY, "主题", "浅色 深色 暗色 跟随系统 跟随壁纸 配色"),
    MOTION(SettingSection.DISPLAY, "减少动态效果", "动效 动画 过渡 reduce motion"),
    WALLPAPER(SettingSection.DISPLAY, "背景壁纸", "图片 视频 动态 模糊 透明度 暗化 遮罩"),
    NETWORK(SettingSection.PRIVACY, "允许联网", "仅使用离线模型 离线优先 本地"),
    PRIVACY(SettingSection.PRIVACY, "PrivacyGate 脱敏", "隐私 保护 敏感信息"),
    PERMISSIONS(SettingSection.SYSTEM, "权限管理", "应用权限 通知 照片 视频 音频"),
    SETUP(SettingSection.SYSTEM, "权限与初始化", "Shizuku 无障碍"),
    ENV(SettingSection.SYSTEM, "编码环境安装", "运行环境 rootfs Linux"),
    AUDIT(SettingSection.SYSTEM, "审计日志", "记录 操作 事件"),
    MEMORY(SettingSection.AGENT, "Hindsight 记忆", "记忆库 检索"),
    TEAM(SettingSection.AGENT, "指挥官与子智能体", "编排 分工 协作"),
    ABOUT(SettingSection.INFO, "关于 HUI Agent", "版本 赞助"),
}

@Composable
fun SettingsScreen(
    vm: SettingsViewModel,
    onGoPermissions: () -> Unit,
    onGoAudit: () -> Unit,
    onGoModels: () -> Unit,
    onGoEnv: () -> Unit = {},
    onGoXiaoli: () -> Unit = {},
    onGoOrchestration: () -> Unit = {},
    onGoHindsight: () -> Unit = {},
    onGoAbout: () -> Unit = {},
    onGoAppPerms: () -> Unit = {},
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var modelPath by rememberSaveable(state.localModelPath) { mutableStateOf(state.localModelPath.orEmpty()) }
    val sections = remember(query) {
        val term = query.trim()
        Setting.entries.filter { "${it.group.title} ${it.title} ${it.keywords}".contains(term, ignoreCase = true) }
            .groupBy { it.group }
    }
    // Keep the launchers registered even when the wallpaper section is collapsed or filtered out.
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) result.data?.data?.let { vm.setWallpaper(it.toString()) }
    }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) result.data?.data?.let { vm.setWallpaper(it.toString(), true) }
    }
    fun launchGallery(video: Boolean) {
        val launcher = if (video) pickVideo else pickImage
        val mimeType = if (video) "video/*" else "image/*"
        val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val gallery = Intent(Intent.ACTION_PICK).setDataAndType(collection, mimeType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { launcher.launch(gallery) }.recoverCatching {
            launcher.launch(Intent(Intent.ACTION_GET_CONTENT).setType(mimeType).addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.onFailure { vm.wallpaperPickerUnavailable() }
    }

    LaunchedEffect(vm) { vm.refresh() }
    PreferencePage(state.message, vm::clearMessage) {
        LazyColumn(
            Modifier.fillMaxSize(), contentPadding = PaddingValues(top = HuiSpacing.md, bottom = HuiSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.md),
        ) {
            item(key = "heading") { HuiScreenHeader(title = "设置") }
            item(key = "search") { PreferenceSearch(query, "搜索设置，如权限、壁纸或离线") { query = it } }
            if (state.secretStoreError != null) {
                item(key = "keystore") {
                    Surface(shape = HuiShapes.card, color = MaterialTheme.colorScheme.errorContainer) {
                        Column(Modifier.fillMaxWidth().padding(HuiSpacing.md), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                            Text("密钥存储已降级", style = MaterialTheme.typography.titleSmall)
                            Text("加密存储暂不可用，新密钥只保留到应用进程结束。", style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = vm::retrySecretStore) { Text("重试初始化") }
                        }
                    }
                }
            }
            if (sections.isEmpty()) {
                item(key = "none") {
                    PreferenceHint("没有匹配的设置。请换个关键词，或清空搜索查看全部。")
                    TextButton(onClick = { query = "" }) { Text("查看全部设置") }
                }
            }
            items(sections.keys.toList(), key = { it.name }) { section ->
                PreferenceLabel(section.title)
                PreferenceGroup {
                    sections.getValue(section).forEachIndexed { index, setting ->
                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = HuiSpacing.md), color = MaterialTheme.colorScheme.outlineVariant)
                        key(setting) {
                            val title = setting.title
                            when (setting) {
                                Setting.MODELS -> PreferenceLink(Icons.Outlined.Hub, title, "默认模型、服务连接与路由记录", onGoModels)
                                Setting.XIAOLI -> PreferenceLink(Icons.Outlined.AccountCircle, title, "登录账号、查看余额或导入模型与密钥", onGoXiaoli)
                                Setting.LOCAL -> SettingsDisclosure(
                                    Icons.Outlined.Memory, title,
                                    "${state.localRuntime} · " + if (state.localModelPath.isNullOrBlank()) "未指定模型路径" else "已配置路径",
                                    query.isNotBlank(),
                                ) {
                                    LocalModelPreferences(state, modelPath, { modelPath = it }, vm::setLocalRuntime)
                                }
                                Setting.THEME -> ThemePreferences(state.themeMode, vm::setThemeMode)
                                Setting.MOTION -> PreferenceSwitch(title, "减少页面过渡和展开动画，并暂停视频壁纸。", state.reduceMotion, vm::setReduceMotion)
                                Setting.WALLPAPER -> SettingsDisclosure(
                                    Icons.Outlined.Wallpaper, title,
                                    when {
                                        state.wallpaperPath == null -> "使用默认背景"
                                        state.wallpaperIsVideo && LocalReduceMotion.current -> "视频壁纸 · 已因减少动态效果暂停"
                                        state.wallpaperIsVideo -> "视频壁纸 · 静音循环"
                                        else -> "图片壁纸"
                                    }, query.isNotBlank(),
                                ) { WallpaperPreferences(state, vm, ::launchGallery) }
                                Setting.NETWORK -> NetworkPreferences(state.networkEnabled, state.offlineOnly, vm::setNetworkEnabled, vm::setOfflineOnly)
                                Setting.PRIVACY -> PreferenceSwitch(title, "记录脱敏偏好。关闭此项不会停用内置隐私保护。", state.privacyGateEnabled, vm::setPrivacyGate)
                                Setting.PERMISSIONS -> PreferenceLink(Icons.Outlined.AdminPanelSettings, title, "通知、照片、视频和音频访问权限", onGoAppPerms)
                                Setting.SETUP -> PreferenceLink(Icons.Outlined.Tune, title, "检查 Shizuku 与系统服务状态", onGoPermissions)
                                Setting.ENV -> PreferenceLink(Icons.Outlined.Terminal, title, state.rootfs.message ?: when (state.rootfs.status) {
                                    RootfsStatus.NOT_INSTALLED -> "rootfs 未安装 · 按需下载"
                                    RootfsStatus.DOWNLOADING -> "正在下载 rootfs · ${(state.rootfs.fraction * 100).roundToInt()}%"
                                    RootfsStatus.VERIFYING -> "正在校验 rootfs"
                                    RootfsStatus.EXTRACTING -> "正在解压 rootfs"
                                    RootfsStatus.READY -> "rootfs 已就绪"
                                    RootfsStatus.FAILED -> "rootfs 安装失败"
                                }, onGoEnv)
                                Setting.AUDIT -> PreferenceLink(Icons.Outlined.History, title, "查看本机操作记录与执行结果", onGoAudit)
                                Setting.MEMORY -> PreferenceLink(Icons.Outlined.Bookmarks, title, "查看与检索本地记忆库", onGoHindsight)
                                Setting.TEAM -> PreferenceLink(Icons.Outlined.Groups, title, "查看角色分工与协作设置", onGoOrchestration)
                                Setting.ABOUT -> PreferenceLink(Icons.Outlined.Info, title, "版本 ${state.appVersion} · 项目信息与赞助", onGoAbout)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsDisclosure(
    icon: ImageVector, title: String, subtitle: String, searching: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable(searching) { mutableStateOf(searching) }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded }
            .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
            .padding(horizontal = HuiSpacing.md, vertical = HuiSpacing.sm),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HuiSpacing.sm),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            PreferenceHint(subtitle)
        }
        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
    }
    PreferenceDetails(expanded) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = HuiSpacing.md).padding(bottom = HuiSpacing.md),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs), content = content,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemePreferences(selected: HuiThemeMode, onChoose: (HuiThemeMode) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = HuiSpacing.md, vertical = HuiSpacing.sm)) {
        Text("主题", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
            listOf(
                HuiThemeMode.LIGHT to "浅色", HuiThemeMode.DARK to "深色",
                HuiThemeMode.FOLLOW_SYSTEM to "跟随系统", HuiThemeMode.FOLLOW_WALLPAPER to "跟随壁纸",
            ).forEach { (mode, label) ->
                FilterChip(selected = selected == mode, onClick = { onChoose(mode) }, label = { Text(label) })
            }
        }
        if (selected == HuiThemeMode.FOLLOW_WALLPAPER) {
            PreferenceHint(if (Build.VERSION.SDK_INT >= 31) "配色来自系统壁纸，与下方的应用背景分开设置。" else "当前系统不支持动态配色，使用默认主题色。")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WallpaperPreferences(state: SettingsUiState, vm: SettingsViewModel, onPick: (Boolean) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
        FilledTonalButton(enabled = !state.wallpaperBusy, onClick = { onPick(false) }) { Text("选择图片") }
        FilledTonalButton(enabled = !state.wallpaperBusy, onClick = { onPick(true) }) { Text("选择视频") }
        if (state.wallpaperPath != null) TextButton(enabled = !state.wallpaperBusy, onClick = { vm.setWallpaper(null) }) { Text("清除壁纸") }
    }
    PreferenceHint(if (state.wallpaperBusy) "正在更新背景…" else "图片最多 32 MiB，视频最多 256 MiB。")
    if (state.wallpaperPath != null) {
        Text("模糊 · ${state.wallpaperBlur} dp", style = MaterialTheme.typography.bodyMedium)
        Slider(value = state.wallpaperBlur.toFloat(), onValueChange = { vm.setWallpaperBlur(it.roundToInt()) }, valueRange = 0f..40f, steps = 7)
        Text("透明度 · ${(state.wallpaperAlpha * 100).roundToInt()}%", style = MaterialTheme.typography.bodyMedium)
        Slider(value = state.wallpaperAlpha, onValueChange = vm::setWallpaperAlpha)
        Text("暗化遮罩 · ${(state.wallpaperDim * 100).roundToInt()}%", style = MaterialTheme.typography.bodyMedium)
        Slider(value = state.wallpaperDim, onValueChange = vm::setWallpaperDim, valueRange = 0f..0.8f)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalModelPreferences(
    state: SettingsUiState, path: String, onEdit: (String) -> Unit, onSave: (String, String?) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
        listOf("llamacpp", "mnn", "litert").forEach { runtime ->
            FilterChip(selected = state.localRuntime == runtime, onClick = { onSave(runtime, path) }, label = { Text(runtime) })
        }
    }
    OutlinedTextField(value = path, onValueChange = onEdit, label = { Text("模型文件路径") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    PreferenceHint("使用已下载的 GGUF、MNN 或 TFLite 文件。离线模式下缺少模型时，不会改为联网调用。")
    Button(onClick = { onSave(state.localRuntime, path) }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("保存路径") }
}
