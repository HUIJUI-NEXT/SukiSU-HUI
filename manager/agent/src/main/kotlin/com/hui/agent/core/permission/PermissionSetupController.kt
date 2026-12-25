package com.hui.agent.core.permission

import com.hui.agent.core.audit.AuditSink
import com.hui.agent.core.storage.InMemorySecretStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A single onboarding step shown by PermissionSetupScreen. */
data class SetupStep(
    val id: String,
    val title: String,
    val detail: String,
    val actionLabel: String,
    val done: Boolean,
    val blocked: Boolean = false,
    val blockReason: String? = null,
)

/**
 * Drives first-run and reconnect onboarding for Shizuku + accessibility.
 * Any automation step is declared world_mutating and must be confirmed before execution.
 * All steps record to the audit log. No Android types: the dev-options probe is injected.
 */
class PermissionSetupController(
    private val shizuku: ShizukuService,
    private val accessibility: AccessibilityAdapter,
    private val capability: PermissionCapability,
    private val audit: AuditSink? = null,
    private val secureStore: com.hui.agent.core.storage.SecretStore = InMemorySecretStore(),
    private val devOptionsProbe: () -> Boolean = { false },
) {
    private val _steps = MutableStateFlow<List<SetupStep>>(emptyList())
    val steps: StateFlow<List<SetupStep>> = _steps.asStateFlow()

    @Volatile var lastAutomationConfirmedFirstTime = false
        private set

    fun refresh(): List<SetupStep> {
        val status = shizuku.refresh()
        val acc = accessibility.isConnected()
        val devOptions = runCatching { devOptionsProbe() }.getOrDefault(false)
        val list = listOf(
            SetupStep(
                "dev_options",
                "开启开发者选项",
                "设置 → 关于手机 → 连续点击版本号 7 次",
                "打开开发者选项",
                done = devOptions,
            ),
            SetupStep(
                "wireless_debug",
                "无线调试配对",
                "开发者选项 → 无线调试 → 使用配对码配对设备。Shizuku 通过此通道以 UID 2000 启动服务。",
                "打开无线调试设置",
                done = status == ShizukuStatus.AUTHORIZED || status == ShizukuStatus.NOT_AUTHORIZED,
            ),
            SetupStep(
                "shizuku_install",
                "安装并启动 Shizuku",
                "首次安装后需通过 ADB 或无线调试激活；设备重启后需重新激活。",
                "打开 Shizuku",
                done = status != ShizukuStatus.NOT_INSTALLED,
                blocked = status == ShizukuStatus.NOT_INSTALLED,
                blockReason = if (status == ShizukuStatus.NOT_INSTALLED) "未检测到 Shizuku（moe.shizuku.privileged.api）" else null,
            ),
            SetupStep(
                "shizuku_auth",
                "授权 HUI Agent 使用 Shizuku",
                "授权后 HUI Agent 获得 ADB 级 shell 身份用于运行 Linux 环境与终端。",
                if (status == ShizukuStatus.NOT_AUTHORIZED) "立即授权" else "重新检测",
                done = status == ShizukuStatus.AUTHORIZED,
                blocked = status == ShizukuStatus.NOT_RUNNING || status == ShizukuStatus.UNAVAILABLE,
                blockReason = when (status) {
                    ShizukuStatus.NOT_RUNNING -> "Shizuku 服务未运行，请先重新激活"
                    ShizukuStatus.UNAVAILABLE -> "Shizuku 通道不可用"
                    ShizukuStatus.NOT_INSTALLED -> "未安装 Shizuku"
                    else -> null
                },
            ),
            SetupStep(
                "accessibility",
                "开启无障碍服务（薄适配，可选）",
                "仅用于初始化引导、读取 Android UI 上下文与 SAF 授权辅助；不承担 shell 与文件读写。",
                "打开无障碍设置",
                done = acc,
                blocked = false,
            ),
            SetupStep(
                "rootfs",
                "下载 Linux rootfs",
                "首次启动按需下载 Alpine/Debian rootfs（含 bash、git、python、node、ripgrep），下载后校验 SHA256。",
                "前往终端页下载",
                done = secureStore.get("rootfs_ready") == "1",
            ),
        )
        _steps.value = list
        return list
    }

    /**
     * Run an onboarding automation step (e.g. tapping through Shizuku authorization UI).
     * First execution requires an explicit world_mutating confirmation; later runs are audited too.
     */
    suspend fun runAutomation(stepId: String, confirm: suspend (String, String) -> Boolean): Boolean {
        val first = !lastAutomationConfirmedFirstTime
        val prompt = "自动化引导步骤 $stepId：将通过无障碍点击/输入完成 Shizuku 授权。首次执行需要确认。"
        val approved = confirm(stepId, prompt)
        audit?.audit("PermissionSetupAutomation", mapOf("step" to stepId, "first" to first, "approved" to approved))
        if (!approved) return false
        lastAutomationConfirmedFirstTime = true
        return true
    }

    /** Record that the user explicitly enabled or disabled root enhancement. */
    fun recordRootToggle(enabled: Boolean) {
        audit?.audit("RootEnhancementToggle", mapOf("enabled" to enabled))
    }

    fun capabilityMatrix(): CapabilityMatrix = capability.matrix()
}
