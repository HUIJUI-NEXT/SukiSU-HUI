package com.hui.agent

import com.hui.agent.core.agent.ConfirmationDecision
import com.hui.agent.core.model.protocol.SideEffect
import kotlinx.coroutines.flow.StateFlow

/** Narrow, read-mostly bridge exposed by HUI when Agent is embedded. */
data class HuiManagerSnapshot(
    val rootAvailable: Boolean = false,
    val kernelVersion: String? = null,
    val moduleCount: Int = 0,
    val superuserCount: Int = 0,
    val susfsAvailable: Boolean = false,
    val kpmAvailable: Boolean = false,
    val agentEmbedded: Boolean = true,
    val refreshedAtMs: Long = 0L,
)

enum class HuiManagerDestination {
    HOME, SUPERUSER, MODULES, SETTINGS, AI, AGENT,
    ROOT_ACQUISITION, HOT_OPS, KPM, SUSFS, ENVIRONMENT_DETECT, HIDDEN_SURFACE,
}

/** Deliberately excludes raw tool arguments; only a bounded summary reaches the host UI. */
data class HuiManagerConfirmation(
    val requestId: String,
    val toolName: String,
    val sideEffect: SideEffect,
    val reason: String,
    val reversible: Boolean,
    val parameterSummary: String,
)

/**
 * Agent never receives a root-mutating callback here. Writes remain behind HUI's
 * confirmation, audit and rollback pipeline.
 */
interface HuiManagerBridge {
    val snapshot: StateFlow<HuiManagerSnapshot>
    val pendingConfirmation: StateFlow<HuiManagerConfirmation?>
    fun open(destination: HuiManagerDestination)
    fun audit(event: String, fields: Map<String, String> = emptyMap())
    suspend fun requestConfirmation(request: HuiManagerConfirmation): ConfirmationDecision
    fun resolveConfirmation(requestId: String, decision: ConfirmationDecision)
}
