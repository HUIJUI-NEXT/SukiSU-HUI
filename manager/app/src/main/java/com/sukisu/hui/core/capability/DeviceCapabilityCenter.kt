package com.sukisu.hui.core.capability

import android.content.Context
import android.os.Build
import com.sukisu.hui.rootx.RootProbe
import com.sukisu.hui.rootx.RootProbeReport
import com.sukisu.hui.rootx.ShizukuProbe
import com.sukisu.hui.ui.util.getKsuDaemonPath
import com.sukisu.hui.ui.util.listModules
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

/**
 * Single read-only capability snapshot for all HUI surfaces.
 *
 * This deliberately returns evidence and remediation text together with a state. Consumers
 * should render the snapshot instead of re-probing individual features and showing conflicting
 * answers in different pages.
 */
object DeviceCapabilityCenter {
    const val ROOT = "root"
    const val KMI = "kernel.kmi"
    const val ABI = "kernel.abi"
    const val SUSFS = "kernel.susfs"
    const val KPM = "kernel.kpm"
    const val MODULES = "manager.modules"
    const val AGENT = "manager.agent"
    const val SHIZUKU = "manager.shizuku"
    const val UAPI = "kernel.uapi"
    const val ZYGISK = "kernel.zygisk"

    suspend fun collect(context: Context): DeviceCapabilitySnapshot = withContext(Dispatchers.IO) {
        val rootReport = runCatching { RootProbe.run() }.getOrNull()
        val rootAvailable = runCatching { RootProbe.hasRootNow() }.getOrDefault(false)
        val rootReady = rootAvailable && rootReport?.channel == "ksu" && !rootReport.runtimeMode.isNullOrBlank()

        val items = buildList {
            add(rootItem(rootReport, rootAvailable, rootReady))
            add(abiItem(rootReport))
            add(uapiItem(rootReport))
            add(kmiItem(rootReport, rootAvailable))
            add(selinuxItem(rootReport))
            add(shizukuItem(context))
            add(commandItem(
                id = ZYGISK,
                title = "Zygisk",
                command = "${getKsuDaemonPath()} zygisk info",
                rootAvailable = rootAvailable,
                unavailableValue = "未检测到",
            ))
            add(commandItem(
                id = SUSFS,
                title = "SUSFS",
                command = "${getKsuDaemonPath()} susfs status",
                rootAvailable = rootAvailable,
                unavailableValue = "未检测到",
            ))
            add(commandItem(
                id = KPM,
                title = "KPM",
                command = "${getKsuDaemonPath()} kpm version",
                rootAvailable = rootAvailable,
                unavailableValue = "未检测到",
            ))
            add(moduleItem(rootAvailable))
            add(agentItem(context))
        }

        DeviceCapabilitySnapshot(System.currentTimeMillis(), items)
    }

    private fun rootItem(report: RootProbeReport?, rootAvailable: Boolean, rootReady: Boolean): CapabilityItem {
        val channel = report?.channel ?: if (rootAvailable) "ksu" else "none"
        val state = when {
            rootReady -> CapabilityState.AVAILABLE
            report == null -> CapabilityState.UNKNOWN
            rootAvailable -> CapabilityState.DEGRADED
            report.channel != "none" -> CapabilityState.DEGRADED
            else -> CapabilityState.UNAVAILABLE
        }
        return CapabilityItem(
            id = ROOT,
            title = "Root 能力",
            state = state,
            value = channel,
            evidence = listOfNotNull(
                report?.ksudVersion?.let { CapabilityEvidence("ksud", it) },
                report?.runtimeMode?.let { CapabilityEvidence("runtime", it) },
                report?.uapiVersion?.let { CapabilityEvidence("uapi", it.toString()) },
            ),
            remediation = when {
                state == CapabilityState.UNAVAILABLE -> "检查 ksud、内核模块和管理器授权"
                state == CapabilityState.DEGRADED && !rootAvailable -> "内核 Root 通道存在，但 HUI 尚未获得可用授权"
                else -> null
            },
        )
    }

    private fun selinuxItem(report: RootProbeReport?): CapabilityItem {
        val status = report?.selinux?.takeIf { it.isNotBlank() && it != "unknown" }
            ?: return CapabilityItem("system.selinux", "SELinux", CapabilityState.UNKNOWN, "未检测到")
        val enforcing = status.equals("Enforcing", ignoreCase = true)
        return CapabilityItem(
            id = "system.selinux",
            title = "SELinux",
            state = if (enforcing) CapabilityState.AVAILABLE else CapabilityState.DEGRADED,
            value = status,
            evidence = listOf(CapabilityEvidence("getenforce", status)),
            remediation = if (enforcing) null else "SELinux 当前不是 Enforcing；确认是否为预期的开发配置",
        )
    }

    private suspend fun shizukuItem(context: Context): CapabilityItem {
        val result = runCatching { ShizukuProbe.probe(context.packageManager) }.getOrNull()
            ?: return CapabilityItem(SHIZUKU, "Shizuku", CapabilityState.UNKNOWN, "检测失败")
        val state = when (result.state) {
            ShizukuProbe.State.Authorized -> CapabilityState.AVAILABLE
            ShizukuProbe.State.Unauthorized, ShizukuProbe.State.Stopped -> CapabilityState.DEGRADED
            ShizukuProbe.State.Absent -> CapabilityState.UNAVAILABLE
        }
        return CapabilityItem(
            id = SHIZUKU,
            title = "Shizuku",
            state = state,
            value = result.label,
            evidence = listOfNotNull(
                result.version?.let { CapabilityEvidence("package", it) },
                result.binderUid?.let { CapabilityEvidence("binder uid", it.toString()) },
            ),
            remediation = when (result.state) {
                ShizukuProbe.State.Absent -> "安装 Shizuku 后可启用非 Root 辅助能力"
                ShizukuProbe.State.Stopped -> "启动 Shizuku 服务后重新检测"
                ShizukuProbe.State.Unauthorized -> "在 Shizuku 中授权 HUI"
                ShizukuProbe.State.Authorized -> null
            },
        )
    }

    private fun abiItem(report: RootProbeReport?): CapabilityItem {
        val abi = report?.abi?.takeIf { it.isNotBlank() } ?: Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
        return CapabilityItem(
            id = ABI,
            title = "ABI",
            state = if (abi.isBlank()) CapabilityState.UNKNOWN else CapabilityState.AVAILABLE,
            value = abi.ifBlank { "unknown" },
            evidence = listOf(CapabilityEvidence("Build.SUPPORTED_ABIS", abi.ifBlank { "unknown" })),
        )
    }

    private fun uapiItem(report: RootProbeReport?): CapabilityItem {
        val version = report?.uapiVersion
        return CapabilityItem(
            id = UAPI,
            title = "UAPI",
            state = if (version != null) CapabilityState.AVAILABLE else CapabilityState.UNKNOWN,
            value = version?.toString() ?: "未检测到",
            evidence = listOfNotNull(version?.let { CapabilityEvidence("ksud debug info", it.toString()) }),
        )
    }

    private fun kmiItem(report: RootProbeReport?, rootAvailable: Boolean): CapabilityItem {
        if (!rootAvailable) {
            return CapabilityItem(KMI, "KMI", CapabilityState.UNKNOWN, report?.kernelRelease ?: "未检测到")
        }
        val result = command("${getKsuDaemonPath()} boot-info current-kmi")
        val kmi = result.first?.trim().orEmpty()
        return CapabilityItem(
            id = KMI,
            title = "KMI",
            state = if (result.second) CapabilityState.AVAILABLE else CapabilityState.DEGRADED,
            value = kmi.ifBlank { report?.kernelRelease ?: "unknown" },
            evidence = listOf(CapabilityEvidence("boot-info current-kmi", kmi.ifBlank { result.third })),
            remediation = if (result.second) null else "确认当前 ksud 支持 boot-info 接口",
        )
    }

    private fun commandItem(
        id: String,
        title: String,
        command: String,
        rootAvailable: Boolean,
        unavailableValue: String,
    ): CapabilityItem {
        if (!rootAvailable) return CapabilityItem(id, title, CapabilityState.UNKNOWN, unavailableValue)
        val result = command(command)
        val output = result.first?.trim().orEmpty()
        val state = when {
            result.second && output.isNotBlank() -> CapabilityState.AVAILABLE
            result.second -> CapabilityState.DEGRADED
            else -> CapabilityState.UNAVAILABLE
        }
        return CapabilityItem(
            id = id,
            title = title,
            state = state,
            value = output.ifBlank { result.third.ifBlank { unavailableValue } },
            evidence = listOf(CapabilityEvidence(command, output.ifBlank { result.third })),
            remediation = if (state == CapabilityState.UNAVAILABLE) "检查当前内核和 ksud 是否编译了 $title" else null,
        )
    }

    private fun moduleItem(rootAvailable: Boolean): CapabilityItem {
        if (!rootAvailable) return CapabilityItem(MODULES, "模块系统", CapabilityState.UNKNOWN, "未检测到")
        val raw = runCatching { listModules() }.getOrNull().orEmpty()
        val count = runCatching { JSONArray(raw).length() }.getOrNull()
        return if (count != null) {
            CapabilityItem(
                id = MODULES,
                title = "模块系统",
                state = CapabilityState.AVAILABLE,
                value = "$count 个模块",
                evidence = listOf(CapabilityEvidence("ksud module list", "count=$count")),
            )
        } else {
            CapabilityItem(
                id = MODULES,
                title = "模块系统",
                state = CapabilityState.DEGRADED,
                value = "响应不可解析",
                evidence = listOf(CapabilityEvidence("ksud module list", raw.take(160))),
                remediation = "刷新模块列表或检查 ksud 输出版本",
            )
        }
    }

    private fun agentItem(context: Context): CapabilityItem {
        val embedded = runCatching { Class.forName("com.hui.agent.EmbeddedAgent") }.isSuccess
        val dataReady = File(context.filesDir, "hui").isDirectory
        return CapabilityItem(
            id = AGENT,
            title = "HUI Agent",
            state = if (embedded) CapabilityState.AVAILABLE else CapabilityState.UNAVAILABLE,
            value = if (embedded) "内置工作台" else "未集成",
            evidence = listOf(
                CapabilityEvidence("embedded library", embedded.toString()),
                CapabilityEvidence("agent data", dataReady.toString()),
            ),
            remediation = if (embedded) null else "重新安装包含 Agent 模块的 HUI 构建",
        )
    }

    private fun command(command: String): Triple<String?, Boolean, String> = runCatching {
        val result = Shell.cmd(command).exec()
        Triple(result.out.firstOrNull(), result.isSuccess, result.err.joinToString(" ").trim())
    }.getOrElse { error -> Triple(null, false, error.message.orEmpty()) }
}
