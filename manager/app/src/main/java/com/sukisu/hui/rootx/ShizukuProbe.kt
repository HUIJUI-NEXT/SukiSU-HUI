package com.sukisu.hui.rootx

import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Shizuku presence, permission, and authorization.
 *
 * Three separate facts, and conflating them makes the integration feel broken:
 *
 *   1. present   — the package is installed;
 *   2. running   — the privileged service is up;
 *   3. authorized — this app holds `API_V23` and the service accepted the binder.
 *
 * The local probe deliberately does **not** poke `ServiceManager` through reflection. That path
 * trips the hidden-API policy (`Accessing hidden method … allowed` in logcat today, blocked on
 * some ROMs and API levels tomorrow) and would turn a status indicator into a crash source. All
 * binder-level questions go through the real Shizuku API, which is a compile-time dependency and
 * therefore does not need reflection at all.
 */
object ShizukuProbe {

    const val PACKAGE = "moe.shizuku.privileged.api"
    const val PERMISSION = "moe.shizuku.manager.permission.API_V23"

    /** Permission request code passed to `Shizuku.requestPermission`. Any value works. */
    const val REQUEST_CODE = 0x5A1

    enum class State {
        Absent,
        Stopped,
        Unauthorized,
        Authorized,
    }

    data class Result(
        val state: State,
        val version: String?,
        /** Non-null only when the bound service answered with its uid. */
        val binderUid: Int? = null,
    ) {
        /** Root through Shizuku only if the service itself runs as uid 0. */
        val canProvideRoot: Boolean
            get() = state == State.Authorized && binderUid == 0

        val label: String
            get() = when (state) {
                State.Absent -> "未安装 Shizuku"
                State.Stopped -> "Shizuku 未运行"
                State.Unauthorized -> "点击授权 Shizuku"
                State.Authorized -> when (binderUid) {
                    0 -> "Shizuku（root）"
                    2000 -> "Shizuku（shell）"
                    else -> "Shizuku 已授权"
                }
            }
    }

    /**
     * Local facts only: installed, permission held, binder reachable.
     *
     * `isPreV11` / service liveness come from the Shizuku API, which returns false when the
     * service is not running rather than throwing.
     */
    suspend fun probe(pm: PackageManager): Result = withContext(Dispatchers.IO) {
        val info = runCatching {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(PACKAGE, PackageManager.GET_PERMISSIONS)
        }.getOrNull() ?: return@withContext Result(State.Absent, null)

        val granted = runCatching {
            pm.checkPermission(PERMISSION, "com.sukisu.hui") == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

        // Shizuku.pingBinder() is documented to be cheap and to return false, not throw, when
        // the service is down.
        val alive = runCatching { rikka.shizuku.Shizuku.pingBinder() }.getOrDefault(false)

        val state = when {
            !alive -> State.Stopped
            !granted -> State.Unauthorized
            else -> State.Authorized
        }

        val uid = if (state == State.Authorized) {
            runCatching { rikka.shizuku.Shizuku.getUid() }.getOrNull()
        } else {
            null
        }

        Result(state, info.versionName, uid)
    }

    /**
     * Show Shizuku's own confirmation dialog.
     *
     * Returns immediately; the answer arrives as an activity result. The caller should re-probe
     * on resume rather than assume either outcome.
     */
    fun requestPermission(): Boolean = runCatching {
        rikka.shizuku.Shizuku.requestPermission(REQUEST_CODE)
        true
    }.getOrDefault(false)
}