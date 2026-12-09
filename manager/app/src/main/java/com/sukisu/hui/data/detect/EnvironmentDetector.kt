package com.sukisu.hui.data.detect

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.sukisu.hui.ui.util.getRootShell

/**
 * 环境自检。
 *
 * 春秋检测器本体不开源（GitHub 上只有空壳仓库和若干“问题解决方案”文档），
 * 所以这里按其检测面自行实现一套：内核应答、SELinux、验证启动、调试开关、
 * root 痕迹、挂载痕迹、Zygisk/LSPosed 注入、模块与隐藏配置。
 *
 * 一次 shell 往返批量采集，避免 20 个检测项变成 20 次调用。所有命令都是只读的：
 * 检测本身不该改变被检测的环境，否则第二次跑出来的结果就不可信。
 */
object EnvironmentDetector {

    enum class Level { Pass, Warn, Risk, Unknown }

    data class Item(
        val id: String,
        val title: String,
        val level: Level,
        val detail: String,
        val advice: String = "",
    )

    /** 四档评价。危险会拦在最前面，因为它是“现在就可能被判定”的状态。 */
    enum class Grade {
        Perfect, Good, Normal, Dangerous;

        val label: String
            get() = when (this) {
                Perfect -> "完美"
                Good -> "优良"
                Normal -> "一般"
                Dangerous -> "危险"
            }

        val headline: String
            get() = when (this) {
                Perfect -> "环境干净得挑不出毛病"
                Good -> "整体不错，个别项还能再收一收"
                Normal -> "能用，但痕迹偏多，建议按提示处理"
                Dangerous -> "有高危项，先处理再使用"
            }
    }

    data class Report(
        val items: List<Item> = emptyList(),
        val error: String? = null,
    ) {
        val passCount: Int get() = items.count { it.level == Level.Pass }
        val warnCount: Int get() = items.count { it.level == Level.Warn }
        val riskCount: Int get() = items.count { it.level == Level.Risk }
        val total: Int get() = items.size
        val score: Int get() = if (total == 0) 0 else passCount * 100 / total

        /**
         * 评级规则，按严格程度从上往下取第一个命中的：
         *  - 任何 risk → 危险（已经不是“优化”问题，而是“现在就可能被判定”）
         *  - 0 个 warn 且全部通过 → 完美
         *  - warn ≤ 3 → 优良
         *  - 其余 → 一般
         */
        val grade: Grade
            get() = when {
                total == 0 -> Grade.Normal
                riskCount > 0 -> Grade.Dangerous
                warnCount == 0 -> Grade.Perfect
                warnCount <= 3 -> Grade.Good
                else -> Grade.Normal
            }
    }

    /**
     * 批量采集脚本。每条输出 `id=value` 一行，缺失即为空。
     * 用 `|| true` 兜住单条命令失败，避免整段中断导致报告全空。
     */
    private const val PROBE = """
        KSUD=/data/adb/ksu/bin/ksud
        [ -x "${'$'}KSUD" ] || KSUD=/data/adb/ksud
        echo "ksu_version=${'$'}(${'\$'}KSUD --version 2>/dev/null | head -1)"
        echo "ksu_status=${'$'}(${'\$'}KSUD susfs status 2>/dev/null | head -1)"
        echo "kernel=${'$'}(uname -r 2>/dev/null)"
        echo "selinux=${'$'}(getenforce 2>/dev/null)"
        echo "vb_state=${'$'}(getprop ro.boot.verifiedbootstate 2>/dev/null)"
        echo "boot_locked=${'$'}(getprop ro.boot.flash.locked 2>/dev/null)"
        echo "debuggable=${'$'}(getprop ro.debuggable 2>/dev/null)"
        echo "tags=${'$'}(getprop ro.build.tags 2>/dev/null)"
        echo "build_type=${'$'}(getprop ro.build.type 2>/dev/null)"
        echo "adb_enabled=${'$'}(settings get global adb_enabled 2>/dev/null)"
        echo "dev_options=${'$'}(settings get global development_settings_enabled 2>/dev/null)"
        echo "su_paths=${'$'}(for p in /system/bin/su /system/xbin/su /sbin/su /su/bin/su /debug_ramdisk/su; do [ -e "${'$'}p" ] && echo -n "${'$'}p "; done)"
        echo "magisk_dir=${'$'}([ -d /data/adb/magisk ] && echo yes || echo no)"
        echo "ksu_dir=${'$'}([ -d /data/adb/ksu ] && echo yes || echo no)"
        echo "adb_dir_perm=${'$'}(stat -c %a /data/adb 2>/dev/null)"
        echo "modules=${'$'}(ls /data/adb/modules 2>/dev/null | wc -l)"
        echo "zygisk_mods=${'$'}(ls /data/adb/modules 2>/dev/null | grep -ic zygisk)"
        echo "lspd=${'$'}([ -d /data/adb/lspd ] && echo yes || echo no)"
        echo "lsp_modules=${'$'}(ls -d /data/adb/lspd/modules/*/*/ 2>/dev/null | wc -l)"
        echo "lsp_scope=${'$'}(cat /data/adb/lspd/modules/*/*/scope 2>/dev/null | sed '/^${'$'}/d' | wc -l)"
        echo "lsp_disabled=${'$'}(ls /data/adb/lspd/modules/*/*/disabled 2>/dev/null | wc -l)"
        echo "hma=${'$'}(ls /data/adb/modules 2>/dev/null | grep -ic hma)"
        echo "mount_overlay=${'$'}(grep -c " overlay " /proc/mounts 2>/dev/null)"
        echo "mount_worker=${'$'}(grep -cE "worker|magisk|ksu" /proc/mounts 2>/dev/null)"
        echo "mountinfo_ksu=${'$'}(grep -c ksu /proc/self/mountinfo 2>/dev/null)"
        echo "su_procs=${'$'}(ps -A 2>/dev/null | grep -cE "magiskd|ksud")"
        echo "unix_sock=${'$'}(grep -c magisk /proc/net/unix 2>/dev/null)"
        echo "sus_paths=${'$'}(${'\$'}KSUD susfs config get sus_paths 2>/dev/null | sed '/^${'$'}/d' | wc -l)"
        echo "sus_maps=${'$'}(${'\$'}KSUD susfs config get sus_maps 2>/dev/null | sed '/^${'$'}/d' | wc -l)"
        echo "sus_loop=${'$'}(${'\$'}KSUD susfs config get sus_loop_paths 2>/dev/null | sed '/^${'$'}/d' | wc -l)"
        echo "hide_mounts=${'$'}(${'\$'}KSUD susfs config get hide_sus_mounts_for_all_procs 2>/dev/null | head -1)"
        echo "hide_bl=${'$'}(${'\$'}KSUD susfs config get enable_hide_bl 2>/dev/null | head -1)"
        echo "avc_spoof=${'$'}(${'\$'}KSUD susfs config get enable_avc_log_spoofing 2>/dev/null | head -1)"
        echo "cleanup=${'$'}(${'\$'}KSUD susfs config get enable_cleanup_residue 2>/dev/null | head -1)"
        echo "uname_spoof=${'$'}(${'\$'}KSUD susfs config get uname_value 2>/dev/null | head -1)"
        echo "umount_paths=${'$'}(${'\$'}KSUD umount list 2>/dev/null | tail -n +3 | grep -c / )"
        echo "dyn_mgr=${'$'}(${'\$'}KSUD dynamic-manager list 2>/dev/null | grep -c ':')"
        echo "kernel_taint=${'$'}(cat /proc/sys/kernel/tainted 2>/dev/null)"
        echo "boot_id=${'$'}(cat /proc/sys/kernel/random/boot_id 2>/dev/null | cut -c1-8)"
    """

    suspend fun run(): Report = withContext(Dispatchers.IO) {
        runCatching {
            val out = getRootShell().newJob().add(PROBE).to(ArrayList(), null).exec().out
            val map = out.mapNotNull { line ->
                val index = line.indexOf('=')
                if (index <= 0) null else line.substring(0, index).trim() to line.substring(index + 1).trim()
            }.toMap()
            Report(items = evaluate(map))
        }.getOrElse { error ->
            Report(error = error.message ?: error.javaClass.simpleName)
        }
    }

    /**
     * 把采集结果翻译成条目。
     *
     * 分组顺序即“由外到内”：内核 → 系统 → root 痕迹 → LSP 痕迹 → 隐藏配置。
     * 越靠后的项越依赖 SuSFS/KPM 这些可选能力，未启用时只降级为“注意”，
     * 不会因为没装某个模块就判成危险。
     */
    private fun evaluate(m: Map<String, String>): List<Item> {
        fun v(key: String) = m[key].orEmpty()
        fun n(key: String) = v(key).toIntOrNull() ?: 0
        fun on(key: String) = v(key).contains("1") || v(key).equals("true", true)

        // 内核没启用 SuSFS 时，路径/挂载/日志这些项根本无从谈起。
        // 把它们判成“注意”会让一份本来干净的环境显示成要整改，
        // 所以统一标为未知，并写明原因。
        val susfsReady = v("ksu_status").equals("true", true)
        fun susfsLevel(pass: Boolean): Level = when {
            !susfsReady -> Level.Unknown
            pass -> Level.Pass
            else -> Level.Warn
        }
        fun susfsDetail(configured: Boolean, value: String): String = when {
            !susfsReady -> "内核未启用 SuSFS"
            configured -> value
            else -> "未配置"
        }

        return listOf(
            // ---------------------------------------------------------- 内核
            item(
                "ksu", "内核应答",
                if (v("ksu_version").isNotBlank()) Level.Pass else Level.Risk,
                if (v("ksu_version").isNotBlank()) "已应答：${v("ksu_version")}" else "未获得内核版本应答",
                "内核驱动未加载时管理器只能读界面，所有内核功能不可用",
            ),
            item(
                "selinux", "SELinux",
                if (v("selinux").equals("Enforcing", true)) Level.Pass else Level.Risk,
                v("selinux").ifBlank { "未知" },
                "Permissive 是最容易被直接判定的信号，先把它切回 Enforcing",
            ),
            item(
                "vbmeta", "验证启动",
                when (v("vb_state")) {
                    "green" -> Level.Pass
                    "orange", "yellow" -> Level.Warn
                    else -> Level.Unknown
                },
                v("vb_state").ifBlank { "读取不到" },
                "orange/yellow 表示引导链已解锁，属硬件状态，软件无法伪装",
            ),
            item(
                "boot_lock", "引导锁",
                when (v("boot_locked")) { "1" -> Level.Pass; "0" -> Level.Warn; else -> Level.Unknown },
                when (v("boot_locked")) { "1" -> "已锁定"; "0" -> "已解锁"; else -> "未知" },
                "已解锁无法通过软件伪装，注意会读该属性的应用",
            ),
            item(
                "debuggable", "ro.debuggable",
                if (v("debuggable") == "0") Level.Pass else Level.Warn,
                v("debuggable").ifBlank { "未知" },
                "debuggable=1 常见于调试镜像，检测器会优先看它",
            ),
            item(
                "build_tags", "构建标签",
                if (v("tags").contains("release-keys")) Level.Pass else Level.Warn,
                v("tags").ifBlank { "未知" },
                "test-keys 表示系统由非官方密钥签名",
            ),
            item(
                "build_type", "构建类型",
                if (v("build_type") == "user") Level.Pass else Level.Warn,
                v("build_type").ifBlank { "未知" },
                "userdebug/eng 会暴露更多调试能力",
            ),
            item(
                "taint", "内核污染标记",
                if (v("kernel_taint") == "0" || v("kernel_taint").isBlank()) Level.Pass else Level.Warn,
                v("kernel_taint").ifBlank { "读取不到" },
                "非 0 表示内核被外部代码污染，部分检测直接读该值",
            ),

            // ---------------------------------------------------------- 系统
            item(
                "adb", "USB 调试",
                if (v("adb_enabled") == "1") Level.Warn else Level.Pass,
                if (v("adb_enabled") == "1") "已开启" else "已关闭",
                "长期开启调试会扩大攻击面，也更容易被读取环境",
            ),
            item(
                "dev_options", "开发者选项",
                if (v("dev_options") == "1") Level.Warn else Level.Pass,
                if (v("dev_options") == "1") "已开启" else "已关闭",
                "与调试同源，非调试期建议关闭",
            ),

            // ------------------------------------------------------ root 痕迹
            item(
                "su_binary", "su 可执行文件",
                if (v("su_paths").isBlank()) Level.Pass else Level.Risk,
                v("su_paths").ifBlank { "未发现" },
                "传统路径下的 su 会被静态扫描直接命中，必须隐藏或改名",
            ),
            item(
                "magisk", "Magisk 残留",
                if (v("magisk_dir") == "yes") Level.Risk else Level.Pass,
                if (v("magisk_dir") == "yes") "/data/adb/magisk 存在" else "未发现",
                "与 KernelSU 并存时两套痕迹都要处理，建议彻底清除",
            ),
            item(
                "boot_unlock_prop", "解锁属性",
                if (v("boot_locked") == "1" && v("vb_state") == "green") Level.Pass else Level.Warn,
                "boot_locked=" + v("boot_locked").ifBlank { "?" } + "，vb=" + v("vb_state").ifBlank { "?" },
                "两者同时为 green/1 时最不容易被判定",
            ),
            item(
                "mount_worker", "挂载残留",
                if (n("mount_worker") == 0) Level.Pass else Level.Risk,
                "worker/ksu 相关挂载 " + n("mount_worker") + " 条",
                "模块挂载暴露在 /proc/mounts 里，需用 SuSFS 隐藏挂载",
            ),
            item(
                "mountinfo_ksu", "mountinfo 中的 ksu",
                if (n("mountinfo_ksu") == 0) Level.Pass else Level.Warn,
                n("mountinfo_ksu").toString() + " 条",
                "mountinfo 是比 /proc/mounts 更细的一层，隐藏要覆盖到它",
            ),
            item(
                "su_procs", "root 进程",
                when {
                    n("su_procs") == 0 -> Level.Pass
                    n("su_procs") <= 2 -> Level.Warn
                    else -> Level.Warn
                },
                n("su_procs").toString() + " 个相关进程",
                "进程名可见性是隐藏的一环，必要时用随机进程名",
            ),
            item(
                "unix_sock", "/proc/net/unix 套接字",
                if (n("unix_sock") == 0) Level.Pass else Level.Warn,
                n("unix_sock").toString() + " 条 magisk 相关",
                "socket 名会暴露注入框架，隐藏需在文件层处理",
            ),
            item(
                "adb_dir_perm", "/data/adb 权限",
                when (v("adb_dir_perm")) {
                    "700", "710" -> Level.Pass
                    "" -> Level.Unknown
                    else -> Level.Warn
                },
                v("adb_dir_perm").ifBlank { "读取不到" },
                "过宽的权限会让其他应用有机会探测该目录",
            ),

            // -------------------------------------------------------- LSP 痕迹
            item(
                "lspd", "LSPosed 安装",
                if (v("lspd") == "yes") Level.Warn else Level.Pass,
                if (v("lspd") == "yes") "/data/adb/lspd 存在" else "未安装",
                "安装了就会有痕迹；不用时建议整体移除而不是只停用模块",
            ),
            item(
                "lsp_scope", "LSPosed 作用域",
                when {
                    v("lspd") != "yes" -> Level.Pass
                    n("lsp_scope") == 0 -> Level.Warn
                    else -> Level.Pass
                },
                n("lsp_scope").toString() + " 个授权应用",
                "作用域越小暴露面越小：只勾选真正需要注入的应用",
            ),
            item(
                "lsp_modules", "LSPosed 模块",
                when {
                    v("lspd") != "yes" -> Level.Pass
                    n("lsp_modules") > 6 -> Level.Warn
                    else -> Level.Pass
                },
                n("lsp_modules").toString() + " 个模块",
                "模块越多，注入的库与线程特征越容易被枚举",
            ),
            item(
                "hma", "隐藏应用列表（HMA）",
                when {
                    n("hma") > 0 -> Level.Pass
                    v("lspd") == "yes" -> Level.Warn
                    else -> Level.Unknown
                },
                if (n("hma") > 0) "已安装" else "未检测到",
                "装了 LSPosed 但没装应用列表隐藏时，模块可见性本身就是破绽",
            ),

            // ------------------------------------------------------ 隐藏配置
            item(
                "sus_paths", "SuSFS 隐藏路径",
                susfsLevel(n("sus_paths") > 0),
                susfsDetail(n("sus_paths") > 0, "已配置 " + n("sus_paths") + " 条"),
                "把 /data/adb、模块目录、magisk 残留一起放进去",
            ),
            item(
                "sus_maps", "SuSFS 隐藏映射",
                susfsLevel(n("sus_maps") > 0),
                susfsDetail(n("sus_maps") > 0, "已配置 " + n("sus_maps") + " 条"),
                "maps 隐藏针对内存映射，和路径隐藏不是一回事",
            ),
            item(
                "sus_loop", "SuSFS 循环设备",
                susfsLevel(n("sus_loop") > 0),
                susfsDetail(n("sus_loop") > 0, "已配置 " + n("sus_loop") + " 条"),
                "模块镜像挂载会经过 loop 设备，需要单独隐藏",
            ),
            item(
                "hide_mounts", "挂载隐藏",
                susfsLevel(on("hide_mounts")),
                susfsDetail(on("hide_mounts"), v("hide_mounts")),
                "对非 su 进程隐藏挂载，是减少“环境异常”判定的关键一层",
            ),
            item(
                "hide_bl", "BL 隐藏",
                susfsLevel(on("hide_bl")),
                susfsDetail(on("hide_bl"), v("hide_bl")),
                "引导链状态是硬件信号，只能靠这一层遮蔽",
            ),
            item(
                "avc_spoof", "AVC 日志伪装",
                susfsLevel(on("avc_spoof")),
                susfsDetail(on("avc_spoof"), v("avc_spoof")),
                "AVC 拒绝日志会暴露越权尝试",
            ),
            item(
                "cleanup", "残留清理",
                susfsLevel(on("cleanup")),
                susfsDetail(on("cleanup"), v("cleanup")),
                "启动后清理残留文件，避免退出后留下可枚举的痕迹",
            ),
            item(
                "uname_spoof", "内核版本伪装",
                if (v("uname_spoof").isNotBlank() && v("uname_spoof") != "default") {
                    Level.Pass
                } else {
                    Level.Warn
                },
                v("uname_spoof").ifBlank { "未配置" },
                "自定义内核版本会与机型指纹冲突，建议伪装成官方值",
            ),
            item(
                "umount_paths", "卸载路径",
                if (n("umount_paths") > 0) Level.Pass else Level.Unknown,
                n("umount_paths").toString() + " 条",
                "对指定应用卸载模块路径，比全局隐藏更精准",
            ),
            item(
                "dyn_mgr", "动态管理器",
                if (n("dyn_mgr") > 0) Level.Pass else Level.Unknown,
                n("dyn_mgr").toString() + " 个",
                "用于替代被检测的管理器包名，按需启用",
            ),
        )
    }


    private fun item(
        id: String,
        title: String,
        level: Level,
        detail: String,
        advice: String,
    ) = Item(id, title, level, detail, advice)
}
