package com.sukisu.hui.ui.screen.agent

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hui.agent.HuiManagerConfirmation
import com.hui.agent.HuiManagerBridge
import com.hui.agent.HuiManagerDestination
import com.hui.agent.HuiManagerSnapshot
import com.hui.agent.HuiAgentEmbedded
import com.hui.agent.core.agent.ConfirmationDecision
import com.hui.agent.core.model.protocol.SideEffect
import com.sukisu.hui.Natives
import com.sukisu.hui.core.capability.CapabilityState
import com.sukisu.hui.core.capability.DeviceCapabilityCenter
import com.sukisu.hui.hotops.TaskCenterRegistry
import com.sukisu.hui.hotops.TaskKind
import com.sukisu.hui.hotops.TaskRisk
import com.sukisu.hui.ui.component.bottombar.BottomBarDestination
import com.sukisu.hui.ui.LocalMainPagerState
import com.sukisu.hui.ui.navigation3.LocalNavigator
import com.sukisu.hui.ui.navigation3.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Full Orbit agent workbench embedded as a manager navigation page. */
@Composable
fun AgentWorkbenchPager(bottomInnerPadding: Dp, isCurrentPage: Boolean) {
    val navigator = LocalNavigator.current
    val pager = LocalMainPagerState.current
    val context = LocalContext.current
    val bridge = remember(navigator, pager, context) {
        HuiManagerBridgeImpl(
            context = context,
            auditFile = File(context.filesDir, "hui-manager-audit.jsonl"),
            openPage = { destination ->
                when (destination) {
                    HuiManagerDestination.HOME -> pager.animateToPage(BottomBarDestination.Home.ordinal)
                    HuiManagerDestination.SUPERUSER -> pager.animateToPage(BottomBarDestination.SuperUser.ordinal)
                    HuiManagerDestination.MODULES -> pager.animateToPage(BottomBarDestination.Module.ordinal)
                    HuiManagerDestination.SETTINGS -> pager.animateToPage(BottomBarDestination.Setting.ordinal)
                    HuiManagerDestination.AI -> pager.animateToPage(BottomBarDestination.Assistant.ordinal)
                    HuiManagerDestination.AGENT -> pager.animateToPage(BottomBarDestination.Agent.ordinal)
                    HuiManagerDestination.ROOT_ACQUISITION -> navigator.push(Route.RootAcquisition)
                    HuiManagerDestination.HOT_OPS -> navigator.push(Route.HotOps)
                    HuiManagerDestination.KPM -> navigator.push(Route.Kpm)
                    HuiManagerDestination.SUSFS -> navigator.push(Route.SuSFS())
                    HuiManagerDestination.ENVIRONMENT_DETECT -> navigator.push(Route.EnvironmentDetect)
                    HuiManagerDestination.HIDDEN_SURFACE -> navigator.push(Route.HiddenSurface)
                }
            },
        )
    }
    LaunchedEffect(bridge, isCurrentPage) {
        if (isCurrentPage) bridge.refresh()
    }
    val pendingConfirmation = bridge.pendingConfirmation.collectAsStateWithLifecycle().value
    HuiAgentEmbedded(managerBridge = bridge)
    pendingConfirmation?.let { request ->
        ManagerConfirmationDialog(
            request = request,
            onDecision = { decision -> bridge.resolveConfirmation(request.requestId, decision) },
        )
    }
}

@Composable
private fun ManagerConfirmationDialog(
    request: HuiManagerConfirmation,
    onDecision: (ConfirmationDecision) -> Unit,
) {
    val riskLabel = when (request.sideEffect) {
        SideEffect.IRREVERSIBLE -> "不可逆操作"
        SideEffect.WORLD_MUTATING -> "会修改数据"
        SideEffect.PLANNING -> "计划操作"
        SideEffect.BOOKKEEPING -> "管理操作"
        SideEffect.READ_ONLY -> "只读操作"
    }
    AlertDialog(
        onDismissRequest = { onDecision(ConfirmationDecision.REJECT) },
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text("HUI 安全确认") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Agent 请求执行一次工具操作。未批准前不会执行。")
                Text("工具：${request.toolName}")
                Text("风险：$riskLabel")
                Text(request.reason.ifBlank { "该工具需要用户确认。" })
                Text(request.parameterSummary)
                Text("Agent 声明可逆：${if (request.reversible) "是" else "否"}；这不代表 HUI 已创建回滚备份。")
            }
        },
        dismissButton = {
            TextButton(onClick = { onDecision(ConfirmationDecision.REJECT) }) { Text("拒绝") }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(start = 8.dp)) {
                TextButton(onClick = { onDecision(ConfirmationDecision.DRY_RUN) }) { Text("模拟") }
                Button(onClick = { onDecision(ConfirmationDecision.APPROVE) }) {
                    Text(if (request.sideEffect == SideEffect.IRREVERSIBLE) "批准不可逆" else "批准")
                }
            }
        },
    )
}

private class HuiManagerBridgeImpl(
    private val context: android.content.Context,
    private val auditFile: File,
    private val openPage: (HuiManagerDestination) -> Unit,
) : HuiManagerBridge {
    private val state = MutableStateFlow(HuiManagerSnapshot())
    private val confirmationState = MutableStateFlow<HuiManagerConfirmation?>(null)
    private val confirmationMutex = Mutex()
    private val confirmationLock = Any()
    private data class PendingConfirmation(
        val request: HuiManagerConfirmation,
        val result: CompletableDeferred<ConfirmationDecision>,
    )
    private var pending: PendingConfirmation? = null
    private val pendingToolTasks = ConcurrentHashMap<String, String>()
    override val snapshot: StateFlow<HuiManagerSnapshot> = state
    override val pendingConfirmation: StateFlow<HuiManagerConfirmation?> = confirmationState

    override suspend fun requestConfirmation(request: HuiManagerConfirmation): ConfirmationDecision {
        confirmationMutex.lock()
        try {
            val result = CompletableDeferred<ConfirmationDecision>()
            synchronized(confirmationLock) {
                pending = PendingConfirmation(request, result)
                confirmationState.value = request
            }
            return try {
                result.await()
            } finally {
                synchronized(confirmationLock) {
                    if (pending?.result === result) {
                        pending = null
                        confirmationState.value = null
                    }
                }
            }
        } finally {
            confirmationMutex.unlock()
        }
    }

    override fun resolveConfirmation(requestId: String, decision: ConfirmationDecision) {
        synchronized(confirmationLock) {
            val active = pending ?: return
            if (active.request.requestId != requestId) return
            active.result.complete(decision)
        }
    }

    suspend fun refresh() {
        val next = withContext(Dispatchers.IO) {
            val capabilities = DeviceCapabilityCenter.collect(context)
            fun ready(id: String): Boolean = capabilities.item(id)?.state.let {
                it == CapabilityState.AVAILABLE || it == CapabilityState.DEGRADED
            }
            val moduleValue = capabilities.item(DeviceCapabilityCenter.MODULES)?.value.orEmpty()
            val moduleCount = Regex("\\d+").find(moduleValue)?.value?.toIntOrNull() ?: 0
            HuiManagerSnapshot(
                rootAvailable = capabilities.item(DeviceCapabilityCenter.ROOT)?.state == CapabilityState.AVAILABLE,
                kernelVersion = capabilities.item(DeviceCapabilityCenter.KMI)?.value,
                moduleCount = moduleCount,
                superuserCount = runCatching { Natives.getSuperuserCount() }.getOrDefault(0),
                susfsAvailable = ready(DeviceCapabilityCenter.SUSFS),
                kpmAvailable = ready(DeviceCapabilityCenter.KPM),
                refreshedAtMs = System.currentTimeMillis(),
            )
        }
        state.value = next
        audit("AgentManagerSnapshotRefreshed", mapOf("root" to next.rootAvailable.toString()))
    }

    override fun open(destination: HuiManagerDestination) {
        audit("AgentManagerRouteOpened", mapOf("destination" to destination.name))
        runCatching {
            val center = TaskCenterRegistry.forFile(File(context.filesDir, "tasks/operations.json"))
            val task = center.start(
                kind = TaskKind.AGENT_ACTION,
                title = "Agent 打开 HUI 页面",
                risk = TaskRisk.LOW,
            )
            center.succeed(task.id, destination.name)
        }.onFailure { Log.w("HuiManagerBridge", "task record failed", it) }
        openPage(destination)
    }

    override fun audit(event: String, fields: Map<String, String>) {
        runCatching {
            auditFile.parentFile?.mkdirs()
            val record = JSONObject().apply {
                put("time", System.currentTimeMillis())
                put("event", event)
                put("source", "embedded_agent")
                fields.forEach { (key, value) -> put(key, value) }
            }
            synchronized(auditFile.absolutePath.intern()) {
                auditFile.appendText(record.toString() + "\n")
            }
            recordAgentOperation(event, fields)
        }.onFailure { Log.w("HuiManagerBridge", "audit write failed", it) }
    }

    private fun recordAgentOperation(event: String, fields: Map<String, String>) {
        val center = TaskCenterRegistry.forFile(File(context.filesDir, "tasks/operations.json"))
        when (event) {
            "Confirmation" -> {
                val sideEffect = fields["sideEffect"].orEmpty()
                if (sideEffect == "READ_ONLY") return
                val callId = fields["callId"]?.takeIf { it.isNotBlank() } ?: return
                val tool = fields["tool"]?.take(80) ?: "未知工具"
                val task = center.start(
                    kind = TaskKind.AGENT_ACTION,
                    title = "Agent 工具：$tool",
                    risk = when (sideEffect) {
                        "IRREVERSIBLE" -> TaskRisk.CRITICAL
                        else -> TaskRisk.HIGH
                    },
                )
                when (fields["decision"]) {
                    "APPROVE" -> pendingToolTasks[callId] = task.id
                    "DRY_RUN" -> center.succeed(task.id, "用户选择模拟；没有执行写操作")
                    else -> center.cancel(task.id, "用户拒绝了确认请求")
                }
            }
            "ToolExecutionResult" -> {
                val callId = fields["callId"] ?: return
                val taskId = pendingToolTasks.remove(callId) ?: return
                if (fields["ok"].toBoolean()) {
                    center.succeed(taskId, fields["summary"]?.take(240).orEmpty().ifBlank { "Agent 工具执行完成" })
                } else {
                    center.fail(taskId, fields["summary"]?.take(240).orEmpty().ifBlank { "Agent 工具执行失败" })
                }
            }
        }
    }
}
