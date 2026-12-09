package com.sukisu.hui.xposed

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.callbacks.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.io.File

/**
 * HUI 的 LSPosed 模块入口。
 *
 * 两件事合在一起就是“双合并”：
 *
 *  1. **状态上报**：系统框架与安全服务里挂只读观察点，把注入事实写进
 *     `/data/adb/hui/xposed_state`，管理器据此确认模块真生效；
 *  2. **应用列表隐藏**：对配置里点名的“观察者应用”，在其进程内把 HUI 自身
 *     从包列表里摘掉，做法与 HMA 同类，但代码是这里自己写的——
 *     Hide-My-Applist 仓库没有 LICENSE，属于保留所有权利，不能整段搬。
 *
 * 隐藏为什么只摘自己：hook 运行在目标进程里，天然知道“我是谁”，
 * 因此不需要去猜调用方 uid，也不会误伤其它包。配置为空时整段逻辑不生效。
 */
class HuiXposedEntry : IXposedHookLoadPackage {

    companion object {
        /** 被隐藏的包：就是 HUI 自己。 */
        private const val SELF_PACKAGE = "com.sukisu.hui"

        /** 观察者名单：每行一个包名，表示“这些应用不该看见 HUI”。 */
        private const val TARGETS_FILE = "/data/adb/hui/hide_targets.txt"
        private const val STATE_FILE = "/data/adb/hui/xposed_state"
    }

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        val pkg = lpparam.packageName ?: return
        val process = lpparam.processName ?: pkg

        when (pkg) {
            "android" -> onSystemFramework(lpparam, process)
            "com.android.se" -> onSecureElement(lpparam, process)
        }

        // 只有被点名的观察者进程才装过滤器。
        if (loadTargets().contains(pkg)) {
            installApplistFilter(lpparam, pkg)
        }

        if (lpparam.isFirstApplication) {
            XposedBridge.log("[HUI] loaded: $process")
        }
    }

    /**
     * 在观察者进程里摘掉 HUI。
     *
     * 覆盖读取包列表的四条主路径；少一条就会从另一个入口漏出来：
     * getInstalledPackages / getInstalledApplications / getPackageInfo / queryIntentActivities。
     */
    /**
     * 在观察者进程里摘掉 HUI。
     *
     * 覆盖应用进程侧访问包信息的全部主入口——少一条就会从另一个入口漏出来。
     * 这份清单参照 HMA-OSS 的 hook 面整理（它的 PMS 层版本按 Android 29/30/33/34
     * 分了五个文件，本质是同一批查询）；区别是这里跑在应用进程里，
     * 不需要 Zygisk 与 native 注入，因此没有 system_server 崩溃的风险。
     *
     * 每个 hook 都只改返回值、不动参数，且失败被 runCatching 兜住：
     * 某个 API 在特定版本上签名不符时，其余入口仍然工作。
     */
    private fun installApplistFilter(lpparam: XC_LoadPackage.LoadPackageParam, pkg: String) {
        runCatching {
            val pmClass = lpparam.classLoader.loadClass("android.app.ApplicationPackageManager")

            // 列表类：从结果里剔除自身。
            val listHooks = listOf(
                "getInstalledPackages" to { item: PackageInfo -> item.packageName },
                "getInstalledApplications" to { item: ApplicationInfo -> item.packageName },
            )
            listHooks.forEach { (method, key) ->
                XposedBridge.hookAllMethods(pmClass, method, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        @Suppress("UNCHECKED_CAST")
                        val list = param.result as? List<Any> ?: return
                        param.result = list.filterNot { item ->
                            when (item) {
                                is PackageInfo -> item.packageName == SELF_PACKAGE
                                is ApplicationInfo -> item.packageName == SELF_PACKAGE
                                else -> false
                            }
                        }
                    }
                })
            }

            // 单查询：命中自身时抛 NameNotFoundException，与“没装”一致。
            listOf("getPackageInfo", "getApplicationInfo").forEach { method ->
                XposedBridge.hookAllMethods(pmClass, method, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val name = param.args?.firstOrNull() as? String ?: return
                        if (name == SELF_PACKAGE) {
                            param.result = null
                            param.setThrowable(PackageManager.NameNotFoundException(name))
                        }
                    }
                })
            }

            // Intent 解析：活动、服务、接收器、广播四处都要过滤。
            listOf(
                "queryIntentActivities",
                "queryIntentServices",
                "queryIntentReceivers",
                "queryBroadcastReceivers",
            ).forEach { method ->
                XposedBridge.hookAllMethods(pmClass, method, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        @Suppress("UNCHECKED_CAST")
                        val list = param.result as? List<ResolveInfo> ?: return
                        param.result = list.filterNot { resolveSelf(it) }
                    }
                })
            }

            // 单结果解析：命中自身返回 null。
            listOf("resolveActivity", "resolveService").forEach { method ->
                XposedBridge.hookAllMethods(pmClass, method, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val info = param.result as? ResolveInfo ?: return
                        if (resolveSelf(info)) param.result = null
                    }
                })
            }

            // 安装来源：暴露“谁装的它”等于暴露管理器存在。
            XposedBridge.hookAllMethods(pmClass, "getInstallerPackageName", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val name = param.args?.firstOrNull() as? String ?: return
                    if (name == SELF_PACKAGE) param.result = null
                }
            })

            writeState("applist_filter=active", "applist_target=$pkg")
            XposedBridge.log("[HUI] applist filter installed in $pkg")
        }.onFailure {
            XposedBridge.log("[HUI] applist filter failed in $pkg: $it")
            writeState("applist_filter=failed", "applist_error=" + (it.message ?: "unknown"))
        }
    }

    /** 一条 ResolveInfo 是否指向 HUI；activityInfo/serviceInfo 两条路都要看。 */
    private fun resolveSelf(info: ResolveInfo): Boolean =
        info.activityInfo?.packageName == SELF_PACKAGE ||
            info.serviceInfo?.packageName == SELF_PACKAGE

    /** 观察者名单；文件不存在即视为“不需要隐藏”，不额外付出任何 hook 成本。 */
    private fun loadTargets(): Set<String> = runCatching {
        val file = File(TARGETS_FILE)
        if (!file.isFile) return emptySet()
        file.readLines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }.getOrDefault(emptySet())

    private fun onSystemFramework(lpparam: XC_LoadPackage.LoadPackageParam, process: String) {
        runCatching {
            val activityThread = lpparam.classLoader.loadClass("android.app.ActivityThread")
            XposedBridge.hookAllMethods(
                activityThread,
                "handleBindApplication",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val count = readInt("app_launches") + 1
                        writeState("app_launches=$count")
                    }
                },
            )
            writeState(
                "framework=active",
                "framework_pid=" + android.os.Process.myPid(),
                "framework_process=" + process,
                "framework_at=" + System.currentTimeMillis(),
            )
        }.onFailure {
            XposedBridge.log("[HUI] framework hook failed: $it")
            writeState("framework=failed", "framework_error=" + (it.message ?: "unknown"))
        }
    }

    private fun onSecureElement(lpparam: XC_LoadPackage.LoadPackageParam, process: String) {
        val uid = lpparam.appInfo?.uid ?: -1
        XposedBridge.log("[HUI] secure element hooked: $process (uid=$uid)")
        writeState("secure_element=active", "secure_element_uid=$uid")
    }

    private fun readInt(key: String): Int = runCatching {
        val file = File(STATE_FILE)
        if (!file.isFile) return 0
        file.readLines().firstOrNull { it.startsWith("$key=") }?.substringAfter('=')?.toIntOrNull() ?: 0
    }.getOrDefault(0)

    /** 按键覆盖写，避免状态文件无限增长。 */
    private fun writeState(vararg entries: String) {
        runCatching {
            val file = File(STATE_FILE)
            file.parentFile?.mkdirs()
            val existing = if (file.isFile) {
                file.readLines().filter { it.contains('=') }
                    .associate { it.substringBefore('=') to it.substringAfter('=') }
                    .toMutableMap()
            } else {
                mutableMapOf()
            }
            entries.forEach { entry ->
                if (entry.contains('=')) {
                    existing[entry.substringBefore('=')] = entry.substringAfter('=')
                }
            }
            file.writeText(existing.entries.joinToString("\n") { it.key + "=" + it.value })
        }
    }
}
