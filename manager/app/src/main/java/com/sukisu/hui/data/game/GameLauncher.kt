package com.sukisu.hui.data.game

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * Minecraft 启动器（HCL-Pro）的接入点。
 *
 * 合并后 HCL 不再是外部应用：FCL 框架作为 library 编进同一个 APK，
 * 它的 Activity 全部声明 `android:process=":hcl"`，所以点击启动就是一次普通的
 * `startActivity`，系统自己拉起 :hcl 进程，退出后回到 HUI 的主任务栈——两套框架
 * 各自在自己的进程里初始化，互不共享静态状态。
 *
 * 启动不依赖 root：Intent 与 root 状态无关，未授权时同样可用。
 * 如果用户另外装了独立的 HCL（com.huijui.hcl），包内入口失败时回退到它。
 */
object GameLauncher {

    /** 独立发行版包名，仅作为回退。 */
    const val EXTERNAL_PACKAGE = "com.huijui.hcl"

    /** 包内 HCL 入口 Activity（在 :hcl 进程，见 FCL/src/main/AndroidManifest.xml）。 */
    private const val BUILTIN_ACTIVITY = "com.tungsten.fcl.activity.SplashActivity"

    /** 读不到 app_version 资源时的兜底值，与 FCL/build.gradle.kts 的 resValue 保持一致。 */
    private const val FALLBACK_LAUNCHER_VERSION = "1.28.4"

    const val DOWNLOAD_URL = "https://github.com/HUIJUI-NEXT/HCL-Pro/releases"

    data class State(
        val installed: Boolean = false,
        val version: String = "",
        val launchable: Boolean = false,
        /** true = 内置在管理器里；false = 命中的是外部独立安装。 */
        val builtin: Boolean = false,
    )

    private fun builtinComponent(context: Context): ComponentName =
        ComponentName(context.packageName, BUILTIN_ACTIVITY)

    fun probe(context: Context): State {
        val pm = context.packageManager
        val builtin = runCatching {
            pm.getActivityInfo(builtinComponent(context), 0)
        }.isSuccess
        if (builtin) {
            // 启动器版本来自 FCL 的 resValue（app_version），与 HUI 的管理器版本是两套编号。
            // library 的 resValue 不会出现在 :app 的 R 里，这里按资源名查一次。
            val launcherVersion = runCatching {
                val id = context.resources.getIdentifier("app_version", "string", context.packageName)
                if (id != 0) context.getString(id) else FALLBACK_LAUNCHER_VERSION
            }.getOrDefault(FALLBACK_LAUNCHER_VERSION)
            return State(
                installed = true,
                version = launcherVersion,
                launchable = true,
                builtin = true,
            )
        }
        return runCatching {
            @Suppress("DEPRECATION")
            val info = pm.getPackageInfo(EXTERNAL_PACKAGE, 0)
            State(
                installed = true,
                version = info.versionName.orEmpty(),
                launchable = pm.getLaunchIntentForPackage(EXTERNAL_PACKAGE) != null,
                builtin = false,
            )
        }.getOrDefault(State())
    }

    /** 启动 HCL；返回是否真的发出了 Intent。 */
    fun launch(context: Context): Boolean {
        // 1) 优先包内：同 APK、独立 :hcl 进程
        val builtinIntent = Intent().apply {
            component = builtinComponent(context)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // 让 HCL 的主任务栈与 HUI 分开，返回键回到管理器而不是复用同一个 Task
            addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        }
        if (runCatching { context.startActivity(builtinIntent) }.isSuccess) return true

        // 2) 回退到外部独立安装
        return runCatching {
            val intent = context.packageManager.getLaunchIntentForPackage(EXTERNAL_PACKAGE)
                ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openDownload(context: Context): Boolean = runCatching {
        if (DOWNLOAD_URL.isBlank()) return false
        val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(DOWNLOAD_URL))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
