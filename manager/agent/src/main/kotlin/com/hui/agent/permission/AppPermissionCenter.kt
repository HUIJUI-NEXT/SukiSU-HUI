package com.hui.agent.permission

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat

/** 一条应用权限（运行时权限 / 特殊权限 / 安装时权限）的状态。 */
enum class AppPermState { GRANTED, NOT_GRANTED, MANUAL_ONLY }

data class AppPermissionItem(
    val key: String,
    val title: String,
    val description: String,
    val state: AppPermState,
    /** 可运行时申请的权限（RequestMultiplePermissions 用） */
    val runtime: List<String> = emptyList(),
    /** 特殊权限：需要跳系统设置页，值为 Settings.ACTION_* */
    val settingsAction: String? = null,
    /** 特殊权限：带包名的 data uri（如包专用设置页） */
    val settingsData: String? = null,
    /** 状态说明（如"已授予 / 未授予 / 可在系统设置里开启"） */
    val statusText: String = "",
)

/** 应用权限中心：检测「哪些还没开」+ 给出申请方式。 */
object AppPermissionCenter {

    private fun granted(ctx: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED

    private fun allGranted(ctx: Context, perms: List<String>): Boolean = perms.all { granted(ctx, it) }

    /** 当前版本需要运行时申请的权限（未授予的）。 */
    fun runtimeRequests(ctx: Context): List<String> = list(ctx)
        .filter { it.runtime.isNotEmpty() && it.state != AppPermState.GRANTED }
        .flatMap { it.runtime }
        .distinct()

    private fun hasUsageStats(ctx: Context): Boolean = runCatching {
        val appOps = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        }
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    private fun isExternalManager(ctx: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else false
    }.getOrDefault(false)

    private fun isIgnoringBattery(ctx: Context): Boolean = runCatching {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(ctx.packageName)
    }.getOrDefault(false)

    private fun accessibilityEnabled(ctx: Context): Boolean = runCatching {
        val am = ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager
        val enabled = am.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        enabled.any { it.resolveInfo?.serviceInfo?.packageName == ctx.packageName }
    }.getOrDefault(false)

    /** 全部权限项（顺序固定：运行时权限在前，特殊权限在后）。 */
    fun list(ctx: Context): List<AppPermissionItem> {
        val sdk = Build.VERSION.SDK_INT
        val items = ArrayList<AppPermissionItem>()

        // 1) 通知
        if (sdk >= 33) {
            val ok = granted(ctx, Manifest.permission.POST_NOTIFICATIONS)
            items += AppPermissionItem(
                key = "notify", title = "通知权限",
                description = "任务完成 / 失败时发送通知（POST_NOTIFICATIONS）",
                state = if (ok) AppPermState.GRANTED else AppPermState.NOT_GRANTED,
                runtime = listOf(Manifest.permission.POST_NOTIFICATIONS),
                statusText = if (ok) "已开启" else "未开启",
            )
        } else {
            items += AppPermissionItem(
                key = "notify", title = "通知权限",
                description = "Android 12 及以下安装即授予（POST_NOTIFICATIONS 为 13+ 权限）",
                state = AppPermState.GRANTED, statusText = "已开启",
            )
        }

        // 2) 照片与视频
        val mediaPerms = if (sdk >= 33)
            listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        else listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        val mediaOk = allGranted(ctx, mediaPerms)
        items += AppPermissionItem(
            key = "media", title = "照片与视频",
            description = "相册选壁纸、聊天附件选图（READ_MEDIA_IMAGES / READ_MEDIA_VIDEO）",
            state = if (mediaOk) AppPermState.GRANTED else AppPermState.NOT_GRANTED,
            runtime = mediaPerms,
            statusText = if (mediaOk) "已开启" else "未开启",
        )

        // 3) 音频
        val audioPerms = if (sdk >= 33) listOf(Manifest.permission.READ_MEDIA_AUDIO) else listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        val audioOk = allGranted(ctx, audioPerms)
        items += AppPermissionItem(
            key = "audio", title = "音频文件",
            description = "读取本机录音 / 音频附件（READ_MEDIA_AUDIO）",
            state = if (audioOk) AppPermState.GRANTED else AppPermState.NOT_GRANTED,
            runtime = audioPerms,
            statusText = if (audioOk) "已开启" else "未开启",
        )

        // 4) 读取已安装应用列表（安装时权限，manifest 声明即授予）
        items += AppPermissionItem(
            key = "applist", title = "读取应用列表",
            description = "读取已安装应用（QUERY_ALL_PACKAGES），用于打开应用 / 读取包信息",
            state = AppPermState.GRANTED,
            statusText = "已开启（安装时授予）",
        )

        // 5) 所有文件访问（特殊权限）
        val allFiles = isExternalManager(ctx)
        items += AppPermissionItem(
            key = "allfiles", title = "所有文件访问权限",
            description = "访问共享存储里的任意文件（MANAGE_EXTERNAL_STORAGE，需在系统设置里手动开启）",
            state = if (allFiles) AppPermState.GRANTED else AppPermState.MANUAL_ONLY,
            settingsAction = Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            settingsData = "package:${ctx.packageName}",
            statusText = if (allFiles) "已开启" else "未开启（需手动）",
        )

        // 6) 使用情况访问（特殊权限）
        val usage = hasUsageStats(ctx)
        items += AppPermissionItem(
            key = "usage", title = "使用情况访问",
            description = "读取应用使用时长 / 最近打开（PACKAGE_USAGE_STATS，需在系统设置里手动开启）",
            state = if (usage) AppPermState.GRANTED else AppPermState.MANUAL_ONLY,
            settingsAction = Settings.ACTION_USAGE_ACCESS_SETTINGS,
            statusText = if (usage) "已开启" else "未开启（需手动）",
        )

        // 7) 忽略电池优化（特殊权限）
        val battery = isIgnoringBattery(ctx)
        items += AppPermissionItem(
            key = "battery", title = "忽略电池优化",
            description = "后台长任务不被系统省电策略杀掉（REQUEST_IGNORE_BATTERY_OPTIMIZATIONS）",
            state = if (battery) AppPermState.GRANTED else AppPermState.MANUAL_ONLY,
            settingsAction = Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            settingsData = "package:${ctx.packageName}",
            statusText = if (battery) "已开启" else "未开启（需手动）",
        )

        // 8) 无障碍服务
        val a11y = accessibilityEnabled(ctx)
        items += AppPermissionItem(
            key = "accessibility", title = "无障碍服务",
            description = "初始化引导 / 读取 Android UI 上下文（HUI Agent 无障碍适配，薄适配层）",
            state = if (a11y) AppPermState.GRANTED else AppPermState.MANUAL_ONLY,
            settingsAction = Settings.ACTION_ACCESSIBILITY_SETTINGS,
            statusText = if (a11y) "已开启" else "未开启（需手动）",
        )

        return items
    }
}
