package com.sukisu.hui.rootx

import android.content.Context
import android.widget.Toast
import com.sukisu.hui.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Which component actually provides root on this device.
 *
 * Three outcomes are enough for every decision the UI makes: the HUI kernel answers (full
 * surface), a foreign manager grants su but there is no HUI kernel (read-only surface plus an
 * install prompt), or nothing grants root.
 */
enum class RootSource {
    HUI_KERNEL,
    OTHER_MANAGER,
    NONE,
}

/**
 * Classifies the root source from two facts only: the probe channel, and whether a plain su
 * session returns uid 0.
 *
 * It writes nothing and never throws. A probe that cannot answer and a su session that is not
 * granted both degrade to [RootSource.NONE], so a composable never receives an exception from
 * this path.
 */
object RootSourceDetector {

    /** Channel value the probe prints when the HUI kernel answers its supercall. */
    private const val HUI_CHANNEL = "ksu"

    suspend fun detect(context: Context): RootSource {
        val channel = runCatching { RootProbe.run().channel }.getOrNull()
        if (channel == HUI_CHANNEL) return RootSource.HUI_KERNEL
        return if (rootSessionAvailable()) RootSource.OTHER_MANAGER else RootSource.NONE
    }

    /**
     * `id -u` through libsu.
     *
     * Outside a granted session libsu runs the command as this app, so the output is the app uid
     * instead of 0 — which is exactly the distinction the caller needs, and why a false answer
     * here is not an error.
     */
    private suspend fun rootSessionAvailable(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val result = com.topjohnwu.superuser.Shell.cmd("id -u").exec()
            result.isSuccess && result.out.any { line -> line.trim() == "0" }
        }.getOrDefault(false)
    }
}

/**
 * Process-wide holder of the detected source.
 *
 * Defaults to [RootSource.HUI_KERNEL] on purpose: on a SukiSU device the first probe has not
 * answered yet when the module list draws, and starting from [RootSource.OTHER_MANAGER] would
 * flash read-only UI on every launch of a normal install.
 */
object RootSourceState {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _source = MutableStateFlow(RootSource.HUI_KERNEL)

    val source: StateFlow<RootSource> = _source.asStateFlow()

    /** Last detected value, read at call time by the mutation gate. */
    val current: RootSource get() = _source.value

    /** True only while a foreign manager provides root. */
    val isReadOnly: Boolean get() = _source.value == RootSource.OTHER_MANAGER

    /** Publishes an already computed value, for callers that ran the detector themselves. */
    fun publish(value: RootSource) {
        _source.value = value
    }

    /** Re-probes. A failed probe keeps the previous value instead of locking the UI on a guess. */
    suspend fun refresh(context: Context) {
        val detected = runCatching { RootSourceDetector.detect(context) }.getOrNull() ?: return
        _source.value = detected
    }

    /** Runs [refresh] off the caller's thread, for app startup. */
    fun refreshAsync(context: Context) {
        scope.launch { refresh(context) }
    }
}

/**
 * Mutation gate for every write action in the superuser and module screens.
 *
 * Returns true when the action must be dropped, after telling the user why. It reads
 * [RootSourceState] at call time rather than at composition time: the action graphs are rebuilt
 * only when their view models change, so a flag captured when the graph was built would keep
 * executing writes for as long as that instance lives.
 */
fun blockMutation(context: Context): Boolean {
    if (!RootSourceState.isReadOnly) return false
    Toast.makeText(
        context.applicationContext,
        R.string.hui_rootx_source_readonly,
        Toast.LENGTH_SHORT,
    ).show()
    return true
}
