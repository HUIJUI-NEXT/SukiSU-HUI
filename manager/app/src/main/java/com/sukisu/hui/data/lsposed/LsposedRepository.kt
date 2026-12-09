package com.sukisu.hui.data.lsposed

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.sukisu.hui.ui.util.getRootShell

/**
 * LSPosed 状态与模块清单。
 *
 * 数据都来自 root shell：应用自身的 uid 读不到 `/data/adb`（目录 600），
 * 用 File 直接读只会拿到空列表，看起来像“没有模块”。
 *
 * 只读实现：不写任何 LSPosed 配置。配置的唯一写入方是 LSPosed 管理器自己，
 * 这里动它会和它自己的状态机打架。
 */
object LsposedRepository {

    const val MANAGER_PACKAGE = "org.lsposed.manager"

    data class Module(
        val packageName: String,
        val label: String,
        val enabled: Boolean,
        val scopeCount: Int,
        /** 已授权的作用域包名。 */
        val scopes: List<String> = emptyList(),
    ) {
        fun covers(pkg: String): Boolean = scopes.any { it.equals(pkg, ignoreCase = true) }
    }

    /**
     * 推荐作用域：只收录“缺了会明显变弱”的几个。
     *
     * android 是系统框架，隐藏类模块（改系统属性、拦 PackageManager、hook ActivityThread）
     * 几乎都要挂在这里；com.android.se 是安全元件服务，涉及 NFC/安全存储的模块同样在此。
     * 其余条目按模块类型补充，不做无脑全选——作用域越大，暴露面越大。
     */
    val RECOMMENDED_SCOPES: List<Pair<String, String>> = listOf(
        "android" to "系统框架",
        "com.android.se" to "安全服务",
        "com.android.phone" to "电话服务",
        "com.android.systemui" to "状态栏",
        "com.google.android.gms" to "Play 服务",
    )

    data class Status(
        val managerInstalled: Boolean = false,
        val managerVersion: String = "",
        val daemonPresent: Boolean = false,
        val active: Boolean = false,
        val modules: List<Module> = emptyList(),
        /** 内置 hook 模块的实际注入状态；empty 表示还没生效过。 */
        val hookState: Map<String, String> = emptyMap(),
        val error: String? = null,
    ) {
        val moduleCount: Int get() = modules.size
        val enabledCount: Int get() = modules.count { it.enabled }
        val scopeTotal: Int get() = modules.sumOf { it.scopeCount }

        /** 内置模块是否已在系统框架里挂上观察点。 */
        val hookActive: Boolean get() = hookState["framework"] == "active"
        val hookLaunches: Int get() = hookState["app_launches"]?.toIntOrNull() ?: 0
        val secureElementActive: Boolean get() = hookState["secure_element"] == "active"
    }

    /**
     * 一次 shell 往返取回全部数据：
     *
     *  `MOD|包名|是否停用|作用域包名（逗号分隔）`
     *
     * 逐模块调用 ls/cat 会在二十个模块时变成四十次往返，在手机上肉眼可见地慢。
     */
    private const val DUMP_MODULES = """
        for d in /data/adb/lspd/modules/*/*; do
          [ -d "${'$'}d" ] || continue
          pkg=${'$'}(basename "${'$'}d")
          dis=0; [ -e "${'$'}d/disabled" ] && dis=1
          sc=${'$'}(cat "${'$'}d/scope" 2>/dev/null | grep -v '^${'$'}' | tr '\n' ',')
          echo "MOD|${'$'}pkg|${'$'}dis|${'$'}sc"
        done
    """

    suspend fun load(context: Context): Status = withContext(Dispatchers.IO) {
        runCatching {
            val pm = context.packageManager
            val managerInfo = runCatching {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(MANAGER_PACKAGE, 0)
            }.getOrNull()

            val shell = getRootShell()
            val daemon = runCatching {
                shell.newJob().add("[ -d /data/adb/lspd ] && echo yes").to(ArrayList(), null)
                    .exec().out.joinToString("").trim() == "yes"
            }.getOrDefault(false)

            val raw = runCatching {
                shell.newJob().add(DUMP_MODULES).to(ArrayList(), null).exec().out
            }.getOrDefault(emptyList())

            val hookState = runCatching {
                shell.newJob()
                    .add("cat /data/adb/hui/xposed_state 2>/dev/null")
                    .to(ArrayList(), null).exec().out
                    .mapNotNull { line ->
                        val index = line.indexOf('=')
                        if (index <= 0) null
                        else line.substring(0, index).trim() to line.substring(index + 1).trim()
                    }.toMap()
            }.getOrDefault(emptyMap())

            val modules = raw.mapNotNull { line ->
                val parts = line.trim().split('|')
                // 新格式：MOD|包名|是否停用|作用域列表
                if (parts.size < 4 || parts[0] != "MOD") return@mapNotNull null
                val pkg = parts[1].trim()
                if (pkg.isBlank()) return@mapNotNull null
                val scopes = parts[3].split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                Module(
                    packageName = pkg,
                    label = runCatching {
                        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                    }.getOrDefault(pkg),
                    enabled = parts[2].trim() != "1",
                    scopeCount = scopes.size,
                    scopes = scopes,
                )
            }.sortedBy { it.label.lowercase() }

            Status(
                managerInstalled = managerInfo != null,
                managerVersion = managerInfo?.versionName.orEmpty(),
                daemonPresent = daemon,
                active = daemon && modules.isNotEmpty(),
                modules = modules,
                hookState = hookState,
            )
        }.getOrElse { error ->
            Status(error = error.message ?: error.javaClass.simpleName)
        }
    }
}
