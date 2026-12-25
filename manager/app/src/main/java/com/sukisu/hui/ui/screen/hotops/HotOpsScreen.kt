package com.sukisu.hui.ui.screen.hotops

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.sukisu.hui.R
import com.sukisu.hui.design.component.HuiScreenTitle
import com.sukisu.hui.design.motion.huiStaggeredEntrance
import com.sukisu.hui.design.tokens.HuiSpacing
import com.sukisu.hui.hotops.HotModuleInstaller
import com.sukisu.hui.hotops.HotReboot
import com.sukisu.hui.hotops.ModuleLevelDetector
import com.sukisu.hui.hotops.TaskCenter
import com.sukisu.hui.hotops.TaskCenterRegistry
import com.sukisu.hui.hotops.TaskKind
import com.sukisu.hui.hotops.TaskRisk
import com.sukisu.hui.hotops.RebootLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Hot install plus tiered restart.
 *
 * Orchestrator only: state and layout order here, rendering in [HotOpSections], decisions in
 * `hotops/`. Splitting it this way is what keeps each file inside the size budget.
 */
@Composable
fun HotOpsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val installer = remember { HotModuleInstaller() }
    val reboot = remember { HotReboot() }
    val taskCenter = remember(context) {
        TaskCenterRegistry.forFile(File(context.filesDir, "tasks/operations.json"))
    }

    var busy by remember { mutableStateOf(false) }
    var analysis by remember { mutableStateOf<ModuleLevelDetector.Analysis?>(null) }
    var outcome by remember { mutableStateOf<HotModuleInstaller.Outcome?>(null) }
    var dispatch by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val zip = withContext(Dispatchers.IO) { copyToCache(context, uri) }
            if (zip == null) {
                busy = false
                return@launch
            }
            analysis = ModuleLevelDetector.analyze(zip).getOrNull()
            val task = taskCenter.start(
                kind = TaskKind.INSTALL_MODULE,
                title = "安装模块 ${analysis?.id ?: zip.name}",
                risk = TaskRisk.HIGH,
            )
            taskCenter.update(task.id, stage = "安全预检", detail = "正在扫描模块归档和兼容性")
            outcome = installer.install(zip)
            val result = outcome
            if (result?.installed == true) {
                taskCenter.update(
                    task.id,
                    stage = "已安装",
                    detail = result.steps.lastOrNull()?.detail,
                    rollbackAvailable = result.snapshotPath != null,
                    rollbackReference = result.snapshotPath,
                )
                taskCenter.succeed(task.id, "模块已安装，${result.needsLevel.name} 生效")
            } else {
                val error = result?.steps?.lastOrNull { it.status == HotModuleInstaller.Step.Status.Failed }?.detail
                    ?: "安装未完成"
                taskCenter.fail(task.id, error, rollbackAvailable = result?.snapshotPath != null)
            }
            busy = false
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        HuiScreenTitle(text = stringResource(R.string.hui_hotops_title))

        LazyColumn(
            contentPadding = PaddingValues(
                start = HuiSpacing.page,
                end = HuiSpacing.page,
                bottom = HuiSpacing.xxl,
            ),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
        ) {
            item {
                InstallSection(
                    busy = busy,
                    onPick = {
                        picker.launch(arrayOf("application/zip", "application/octet-stream"))
                    },
                    modifier = Modifier.huiStaggeredEntrance(0),
                )
            }

            analysis?.let { snapshot ->
                item {
                    AnalysisSection(snapshot, Modifier.huiStaggeredEntrance(1))
                }
            }

            outcome?.let { result ->
                item {
                    InstallResultSection(result, Modifier.huiStaggeredEntrance(2))
                }
            }

            item {
                RebootSection(
                    busy = busy,
                    onRestart = { level ->
                        busy = true
                        scope.launch {
                            val task = taskCenter.start(
                                kind = TaskKind.REBOOT,
                                title = "执行 ${level.name} 重启",
                                risk = if (level == RebootLevel.Full) TaskRisk.CRITICAL else TaskRisk.HIGH,
                            )
                            taskCenter.update(task.id, stage = "准备重启", detail = "正在写入重启看门狗标记")
                            val rebootOutcome = reboot.restart(level, reason = "manual from hot-ops")
                            dispatch = describe(rebootOutcome, level)
                            when (rebootOutcome) {
                                is HotReboot.Outcome.Ok -> taskCenter.succeed(task.id, "重启已派发")
                                is HotReboot.Outcome.Rejected -> taskCenter.fail(task.id, rebootOutcome.reason)
                                is HotReboot.Outcome.Failed -> taskCenter.fail(task.id, rebootOutcome.message)
                            }
                            busy = false
                        }
                    },
                    modifier = Modifier.huiStaggeredEntrance(3),
                )
            }

            dispatch?.let { message ->
                item { DispatchSection(message, Modifier.huiStaggeredEntrance(4)) }
            }

            item {
                MatrixSection(Modifier.huiStaggeredEntrance(5))
            }
        }
    }
}

private fun describe(result: HotReboot.Outcome, level: RebootLevel): String = when (result) {
    is HotReboot.Outcome.Ok -> "L${level.rank} dispatched"
    is HotReboot.Outcome.Rejected -> result.reason
    is HotReboot.Outcome.Failed -> "exit ${result.code}: ${result.message}"
}

/** ksud needs a real path, so the SAF document is copied into the app cache first. */
private fun copyToCache(context: android.content.Context, uri: Uri): File? = runCatching {
    val target = File(context.cacheDir, "hui-hot-${System.currentTimeMillis()}.zip")
    val stream = context.contentResolver.openInputStream(uri) ?: return null
    stream.use { input ->
        target.outputStream().use { output -> input.copyTo(output) }
    }
    target.takeIf { it.length() > 0 }
}.getOrNull()
