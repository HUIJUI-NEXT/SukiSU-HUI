package com.hui.agent.core.permission

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ShizukuStatus { NOT_INSTALLED, NOT_RUNNING, NOT_AUTHORIZED, AUTHORIZED, UNAVAILABLE }

/**
 * Core-side contract for the Shizuku (ADB-level UID 2000) channel.
 * The Android implementation lives in the app module (AndroidShizukuService) so that :core
 * has no Android/Shizuku compile dependency. Everything here degrades to readable errors.
 */
interface ShizukuService {
    val statusFlow: StateFlow<ShizukuStatus>
    val executor: ShellExecutor
    /** Re-probes installation / binder / authorization; returns and publishes the new status. */
    fun refresh(): ShizukuStatus
    /** Shizuku must be re-activated after each reboot; true when reconnect guidance is needed. */
    fun needsReconnect(): Boolean
    /** Requests authorization from an Activity context (requestCode is caller-owned). */
    fun requestPermission(requestCode: Int)
    fun isAuthorized(): Boolean
    fun version(): String
}

/** Always-unavailable implementation: used in unit tests and as a safe default before init. */
class UnavailableShizukuService(
    private val reason: ShizukuStatus = ShizukuStatus.UNAVAILABLE,
) : ShizukuService {
    private val _status = MutableStateFlow(reason)
    override val statusFlow: StateFlow<ShizukuStatus> = _status

    override val executor: ShellExecutor = object : ShellExecutor {
        override val available: Boolean = false
        override val unavailableReason: String
            get() = when (_status.value) {
                ShizukuStatus.NOT_INSTALLED -> "Shizuku 未安装（moe.shizuku.privileged.api）"
                ShizukuStatus.NOT_RUNNING -> "Shizuku 服务未运行，请通过 ADB 或无线调试重新激活"
                ShizukuStatus.NOT_AUTHORIZED -> "Shizuku 未授权，请在 Shizuku 应用中授权 HUI Agent"
                else -> "Shizuku 通道不可用"
            }
        override suspend fun exec(command: String, timeoutMs: Long, cwd: String?) =
            ShellOutput(-1, "", unavailableReason)
        override fun openProcess(argv: Array<String>, cwd: String?, env: Map<String, String>): Process? = null
    }

    override fun refresh(): ShizukuStatus = _status.value
    override fun needsReconnect(): Boolean = _status.value == ShizukuStatus.NOT_RUNNING || _status.value == ShizukuStatus.NOT_AUTHORIZED
    override fun requestPermission(requestCode: Int) { /* no binder: nothing to request */ }
    override fun isAuthorized(): Boolean = _status.value == ShizukuStatus.AUTHORIZED
    override fun version(): String = "n/a"
}
