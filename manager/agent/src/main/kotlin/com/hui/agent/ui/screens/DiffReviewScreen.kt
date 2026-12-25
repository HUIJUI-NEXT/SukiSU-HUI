package com.hui.agent.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.hui.agent.AppContainer
import com.hui.agent.core.storage.ProjectMeta
import com.hui.agent.core.workspace.DiffFile
import com.hui.agent.ui.components.DiffChunkCard
import com.hui.agent.ui.components.HuiBadge
import com.hui.agent.ui.components.HuiScreenHeader
import com.hui.agent.ui.components.HuiEmptyState
import com.hui.agent.ui.components.HuiErrorState
import com.hui.agent.ui.components.HuiIllustrationKind
import com.hui.agent.ui.components.HuiLoadingSkeleton
import com.hui.agent.ui.components.HuiMediaDiffCard
import com.hui.agent.ui.components.HuiRegressionBadge
import com.hui.agent.ui.components.huiItemPlacement
import com.hui.agent.ui.state.RegressionStatusBus
import com.hui.agent.ui.theme.HuiMotion
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.LocalHuiSemanticColors
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun DiffReviewScreen(container: AppContainer, project: ProjectMeta?, onBack: () -> Unit, onOpenEditor: () -> Unit) {
    if (project == null) { HuiErrorState("没有打开的项目", onRetry = onBack); return }
    val runtime = remember(project.id) { runCatching { container.openSession(project) }.getOrNull() }
    if (runtime == null) { HuiErrorState("无法打开工作区", onRetry = onBack); return }
    val scope = rememberCoroutineScope()
    val sem = LocalHuiSemanticColors.current

    var files by remember { mutableStateOf<List<DiffFile>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var appliedKeys by remember { mutableStateOf<List<String>>(emptyList()) }
    // MediaForge · 新增媒体引用审查（保留=写引用，丢弃=移除引用，不删原文件）
    var mediaTick by remember { mutableStateOf(0) }
    // A9 · 撤销上一 Step 的倒带反馈（卡片滑出 200ms，随后消失）
    var rewindVisible by remember { mutableStateOf(false) }
    var rewindText by remember { mutableStateOf("") }
    val regression by RegressionStatusBus.state.collectAsStateWithLifecycle()
    LaunchedEffect(rewindVisible) {
        if (rewindVisible) {
            delay(HuiMotion.UndoRewindMs.toLong() + 300L)
            rewindVisible = false
        }
    }

    suspend fun reload() {
        loading = true
        runCatching {
            withContext(Dispatchers.IO) {
                val tracked = runtime.gitService.diff(false)
                val untracked = runtime.gitService.diffForNewFiles()
                tracked + untracked
            }
        }.onSuccess { files = it; error = null }.onFailure { error = it.message ?: "diff 失败" }
        loading = false
    }

    LaunchedEffect(project.id) { reload() }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = HuiSpacing.sm)) {
            HuiScreenHeader(
                title = "Diff 审查",
                subtitle = "逐块接受 / 拒绝 Agent 的补丁 · 可回滚到任意 Step",
                onBack = onBack,
                trailing = {
                    // F5 / A8 · 回归状态徽章（通过 / 新失败 N / 修复中 / 修复成功 / 修复失败）
                    HuiRegressionBadge(regression)
                    Spacer(Modifier.width(HuiSpacing.xs))
                    TextButton(onClick = { scope.launch { reload() } }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("刷新") }
                    TextButton(onClick = onOpenEditor, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("编辑器") }
                },
            )
        }
        // A9 · 倒带提示：反向滑出 + 淡出（200ms）
        AnimatedVisibility(
            visible = rewindVisible,
            enter = fadeIn(tween(HuiMotion.FadeMs, easing = HuiMotion.Standard)),
            exit = slideOutHorizontally(tween(HuiMotion.UndoRewindMs, easing = HuiMotion.Standard)) { it } +
                fadeOut(tween(HuiMotion.UndoRewindMs, easing = HuiMotion.Standard)),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = HuiSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
                HuiBadge("↩ $rewindText", sem.readOnly)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = HuiSpacing.sm), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = {
                scope.launch {
                    val key = appliedKeys.lastOrNull() ?: run {
                        message = "没有可回滚的审查步骤"; return@launch
                    }
                    val restored = withContext(Dispatchers.IO) { runtime.fileService.rollbackStep(key) }
                    appliedKeys = appliedKeys.dropLast(1)
                    message = "已回滚 ${restored.size} 个文件"
                    rewindText = "已撤销上一 Step（回滚 ${restored.size} 个文件）"
                    rewindVisible = true
                    reload()
                }
            }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("撤销上一 Step") }
            TextButton(onClick = {
                scope.launch {
                    val restored = withContext(Dispatchers.IO) { runtime.fileService.rollbackToSessionStart() }
                    appliedKeys = emptyList()
                    message = "已回滚到会话起点（${restored.size} 个文件）"
                    rewindText = "已回滚到会话起点（${restored.size} 个文件）"
                    rewindVisible = true
                    reload()
                }
            }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("回滚到会话起点") }
            message?.let { HuiBadge(it, sem.readOnly) }
        }

        // MediaForge · “新增媒体”卡（workspace/media/ 下已落盘的生成物）
        val mediaPrefix = File(runtime.project.rootPath).absolutePath + File.separator + "media" + File.separator
        val mediaAssets = remember(mediaTick, files) {
            container.mediaStore.assets().filter { it.localPath?.startsWith(mediaPrefix) == true }.take(12)
        }

        when {
            loading && files.isEmpty() -> HuiLoadingSkeleton(6)
            error != null && files.isEmpty() -> HuiErrorState(error ?: "", { scope.launch { reload() } })
            files.isEmpty() -> HuiEmptyState("暂无待审改动", "Agent 生成的 patch 与工作区变更会进入这里，逐块接受或拒绝。", HuiIllustrationKind.DIFF, "刷新差异", { scope.launch { reload() } })
            else -> LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = HuiSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
                contentPadding = PaddingValues(bottom = HuiSpacing.lg),
            ) {
                // MediaForge · “新增媒体”卡（workspace/media/ 下已落盘的生成物）
                items(mediaAssets, key = { "media:${it.id}" }, contentType = { "media-card" }) { a ->
                    HuiMediaDiffCard(
                        asset = a,
                        accepted = container.mediaStore.references(a.id).contains("media"),
                        onAccept = { container.mediaStore.addReference(a.id, "media"); mediaTick++; message = "已保留媒体引用 ${a.id}" },
                        onDiscard = { container.mediaStore.removeReference(a.id, "media"); mediaTick++; message = "已移除媒体引用 ${a.id}（原文件不删除）" },
                    )
                }
                for (f in files) {
                    items(f.hunks.size, key = { i -> "${f.path}#$i" }) { i ->
                        val hunk = f.hunks[i]
                        if (hunk.lines.isEmpty()) return@items
                        val stepKey = "review_${System.nanoTime()}"
                        Box(Modifier.huiItemPlacement(this)) {
                        DiffChunkCard(
                            filePath = f.path,
                            hunk = hunk,
                            hunkIndex = i,
                            hunkCount = f.hunks.size,
                            onAccept = {
                                scope.launch {
                                    val r = withContext(Dispatchers.IO) { runtime.gitService.applyHunk(f, hunk, true, stepKey) }
                                    if (r.ok) { appliedKeys = appliedKeys + stepKey; message = "已接受 ${f.path} 块 ${i + 1}"; reload() }
                                    else message = "接受失败：${r.errors.joinToString("; ")}"
                                }
                            },
                            onReject = {
                                scope.launch {
                                    val r = withContext(Dispatchers.IO) { runtime.gitService.applyHunk(f, hunk, false, stepKey) }
                                    if (r.ok) { appliedKeys = appliedKeys + stepKey; message = "已拒绝 ${f.path} 块 ${i + 1}"; reload() }
                                    else message = "拒绝失败：${r.errors.joinToString("; ")}"
                                }
                            },
                        )
                        }
                    }
                }
            }
        }
    }
}
