package com.hui.agent.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hui.agent.AppContainer
import com.hui.agent.core.media.*
import com.hui.agent.core.storage.ProjectMeta
import com.hui.agent.platform.MediaExporter
import com.hui.agent.ui.components.HuiScreenHeader
import com.hui.agent.ui.components.*
import com.hui.agent.ui.theme.*
import com.hui.agent.ui.viewmodel.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * MediaForge · MediaStudioScreen：
 *  模式切换 / prompt + negative / 后端选择（不可用置灰并给原因）/ 参数 / 风格预设 /
 *  参考图（上传前提示）/ 预估花费条 / 滑动或点击提交 / 进行中任务 / 画廊（长按菜单）/ 历史过滤 / 导出。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaStudioScreen(
    container: AppContainer,
    project: ProjectMeta?,
    onGoModels: () -> Unit,
    onOpenProjects: () -> Unit,
) {
    if (project == null) {
        HuiEmptyState(
            title = "还没有选择项目",
            description = "先在项目页打开一个项目，再使用 MediaForge 生成图片 / 视频（生成物落到工作区 media/）。",
            kind = HuiIllustrationKind.PROJECTS,
            actionLabel = "去项目页",
            onAction = onOpenProjects,
        )
        return
    }
    val factory = remember { HuiViewModelFactory(container) }
    val vm: MediaViewModel = viewModel(factory = factory)
    val state by vm.state.collectAsStateWithLifecycle()
    val sem = LocalHuiSemanticColors.current
    val context = LocalContext.current

    LaunchedEffect(project.id) { vm.attach(project) }

    var keyTarget by remember { mutableStateOf<MediaProviderRow?>(null) }
    var keyInput by remember { mutableStateOf("") }
    var showPresetDialog by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    var presetTemplate by remember { mutableStateOf("") }
    var presetNeg by remember { mutableStateOf("") }
    var showImport by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var showJobs by remember { mutableStateOf(false) }
    var viewAsset by remember { mutableStateOf<MediaAsset?>(null) }
    var actionAsset by remember { mutableStateOf<MediaAsset?>(null) }
    var kindFilter by remember { mutableStateOf<MediaAssetKind?>(null) }

    val chosenProvider = state.providers.firstOrNull { it.id == state.providerId }
    val chosenIsLocal = chosenProvider?.isLocal ?: true
    val needsUpload = state.mode == MediaMode.EDIT_IMAGE || state.mode == MediaMode.IMAGE_TO_VIDEO
    val needsRef = state.mode == MediaMode.EDIT_IMAGE || state.mode == MediaMode.IMAGE_TO_VIDEO || state.mode == MediaMode.UPSCALE
    val filteredAssets = state.assets.filter { kindFilter == null || it.kind == kindFilter }
    val activeJobs = state.jobs.filter { !it.status.isTerminal() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = HuiSpacing.md)) {
        // ---- 头部：标题 + 预算 + 配额 ------------------------------------------------------
        HuiScreenHeader(
            title = "MediaForge",
            subtitle = "文生图 · 图生图 · 视频 · 放大，预算与配额内本地/云端生成",
            trailing = {
                TextButton(onClick = { showJobs = true }, modifier = Modifier.heightIn(min = HuiSpacing.target)) {
                    Text("任务 ${activeJobs.size}/${state.jobs.size}")
                }
            },
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
            HuiBadge("预算 ${state.budget.money()} / $${state.budget.limits.maxMediaSpendCents / 100}",
                if (state.budget.spendRatio >= 0.9f) sem.failed else if (state.budget.spendRatio >= 0.7f) sem.worldMutating else sem.readOnly)
            HuiBadge("生成 ${state.budget.generations}/${state.budget.limits.maxMediaGenerations}", sem.readOnly)
            val over = state.quotaBytes > 0 && state.usedBytes > state.quotaBytes
            HuiBadge("占用 ${state.usedBytes / 1024 / 1024}MB / ${state.quotaBytes / 1024 / 1024}MB", if (over) sem.failed else sem.readOnly)
        }
        if (state.quotaBytes > 0 && state.usedBytes > state.quotaBytes) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("媒体配额已超限，建议清理未引用资产。", style = MaterialTheme.typography.labelMedium, color = sem.failed.content, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.cleanupUnreferenced() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("清理未引用") }
            }
        }
        state.message?.let { msg ->
            Row(Modifier.fillMaxWidth().padding(vertical = HuiSpacing.xxs), verticalAlignment = Alignment.CenterVertically) {
                Text(msg, style = MaterialTheme.typography.bodySmall, color = sem.blocked.content, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.clearMessage() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("知道了") }
            }
        }

        // ---- 模式切换 ---------------------------------------------------------------------
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = HuiSpacing.xs), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
            for (m in MediaMode.values()) {
                FilterChip(
                    selected = state.mode == m,
                    onClick = { vm.selectMode(m) },
                    label = { Text(if (m.irreversible) "${m.label} ⚠" else m.label) },
                    modifier = Modifier.heightIn(min = HuiSpacing.target),
                )
            }
        }

        // ---- 后端选择（不可用置灰并显示原因） ------------------------------------------------
        Text("模型后端", style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = HuiSpacing.xxs), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
            FilterChip(
                selected = state.providerId == null,
                onClick = { vm.setProvider(null) },
                label = { Text("自动（按策略）") },
                modifier = Modifier.heightIn(min = HuiSpacing.target),
            )
            for (p in state.providers) {
                FilterChip(
                    selected = state.providerId == p.id,
                    enabled = p.compatible,
                    onClick = { vm.setProvider(if (state.providerId == p.id) null else p.id) },
                    label = {
                        val suffix = when {
                            !p.compatible -> " · ${p.reason}"
                            !p.hasKey -> " · 缺Key"
                            else -> ""
                        }
                        Text(p.id + suffix, maxLines = 1)
                    },
                    modifier = Modifier.heightIn(min = HuiSpacing.target),
                )
            }
        }
        val rowsNeedingKey = state.providers.filter { !it.isLocal && it.compatible }
        if (rowsNeedingKey.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                for (p in rowsNeedingKey) {
                    TextButton(onClick = { keyTarget = p; keyInput = "" }, modifier = Modifier.heightIn(min = HuiSpacing.target)) {
                        Text((if (p.hasKey) "🔑 " else "🔑 设置 ") + p.id)
                    }
                }
                TextButton(onClick = onGoModels, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("模型页") }
            }
        }

        // ---- prompt / negative ------------------------------------------------------------
        OutlinedTextField(
            value = state.prompt,
            onValueChange = { vm.setPrompt(it) },
            modifier = Modifier.fillMaxWidth().padding(top = HuiSpacing.xs),
            label = { Text(if (state.mode == MediaMode.UPSCALE) "prompt（放大模式可留空）" else "prompt：描述你想生成的内容") },
            minLines = 2, maxLines = 5,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.toggleNegative() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) {
                Text(if (state.showNegative) "收起 negative prompt" else "negative prompt（可选）")
            }
        }
        if (state.showNegative) {
            OutlinedTextField(
                value = state.negative,
                onValueChange = { vm.setNegative(it) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("negative prompt（不想出现的内容）") },
                minLines = 1, maxLines = 3,
            )
        }

        // ---- 风格预设 ---------------------------------------------------------------------
        Text("风格预设", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = HuiSpacing.sm))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = HuiSpacing.xxs), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
            for (p in state.presets) {
                FilterChip(
                    selected = state.styleId == p.id,
                    onClick = { vm.setStyle(if (state.styleId == p.id) null else p.id) },
                    label = { Text((if (p.builtIn) p.name else "★ ${p.name}"), maxLines = 1) },
                    modifier = Modifier.heightIn(min = HuiSpacing.target),
                )
            }
            TextButton(onClick = { presetName = ""; presetTemplate = "{prompt}, "; presetNeg = ""; showPresetDialog = true }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("保存当前为预设") }
            state.styleId?.let { id ->
                if (state.presets.firstOrNull { it.id == id }?.builtIn == false) {
                    TextButton(onClick = { vm.deletePreset(id) }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("删除预设") }
                }
            }
            TextButton(onClick = { importText = vm.exportPresets(); showImport = true }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("导入/导出") }
        }

        // ---- 参考图（编辑 / 图生视频 / 放大） -------------------------------------------------
        if (needsRef) {
            Text(if (state.mode == MediaMode.UPSCALE) "要放大的图片" else "参考图（首帧）", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = HuiSpacing.xxs), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                val candidates = state.assets.filter { it.kind == MediaAssetKind.IMAGE }.take(20)
                if (candidates.isEmpty()) Text("还没有可用图片资产，先在「文生图」生成一张。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                for (a in candidates) {
                    FilterChip(
                        selected = state.referenceAssetId == a.id,
                        onClick = { vm.setReference(if (state.referenceAssetId == a.id) null else a.id) },
                        label = { Text(a.id + " · " + a.providerId, maxLines = 1) },
                        modifier = Modifier.heightIn(min = HuiSpacing.target),
                    )
                }
            }
            if (needsUpload && !chosenIsLocal) {
                HuiBadge("上传前确认：参考图将离开设备（发送到后端；提交时记录 MediaPrivacyNotice）", sem.blocked)
            }
        }

        // ---- 参数 -------------------------------------------------------------------------
        when (state.mode) {
            MediaMode.TEXT_TO_IMAGE, MediaMode.EDIT_IMAGE -> {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = HuiSpacing.xs), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    for (s in listOf("1024x1024", "1024x1536", "1536x1024", "512x512")) {
                        FilterChip(selected = state.size == s, onClick = { vm.setSize(s) }, label = { Text(s) }, modifier = Modifier.heightIn(min = HuiSpacing.target))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    OutlinedTextField(value = state.seed, onValueChange = { vm.setSeed(it) }, modifier = Modifier.weight(1f), label = { Text("seed（可空）") }, singleLine = true)
                    TextButton(onClick = { vm.randomizeSeed() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("随机") }
                    OutlinedTextField(value = state.steps, onValueChange = { vm.setSteps(it) }, modifier = Modifier.weight(1f), label = { Text("steps") }, singleLine = true)
                    OutlinedTextField(value = state.guidance, onValueChange = { vm.setGuidance(it) }, modifier = Modifier.weight(1f), label = { Text("guidance") }, singleLine = true)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    Text("张数", style = MaterialTheme.typography.labelMedium)
                    for (n in 1..4) {
                        FilterChip(selected = state.n == n, onClick = { vm.setN(n) }, label = { Text("$n") }, modifier = Modifier.heightIn(min = HuiSpacing.target))
                    }
                }
                if (state.mode == MediaMode.EDIT_IMAGE) {
                    OutlinedTextField(value = state.strength, onValueChange = { vm.setStrength(it) }, modifier = Modifier.fillMaxWidth(), label = { Text("strength 0–1（改图幅度，默认 0.55）") }, singleLine = true)
                    val masks = state.assets.filter { it.kind == MediaAssetKind.MASK }
                    if (masks.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                            for (mk in masks) {
                                FilterChip(selected = state.maskAssetId == mk.id, onClick = { vm.setMask(if (state.maskAssetId == mk.id) null else mk.id) },
                                    label = { Text("mask ${mk.id.take(8)}") }, modifier = Modifier.heightIn(min = HuiSpacing.target))
                            }
                        }
                    }
                }
            }
            MediaMode.TEXT_TO_VIDEO, MediaMode.IMAGE_TO_VIDEO -> {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = HuiSpacing.xs), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    for (d in listOf(3, 5, 8, 10)) {
                        FilterChip(selected = state.durationSeconds == d, onClick = { vm.setDuration(d) }, label = { Text("${d}s") }, modifier = Modifier.heightIn(min = HuiSpacing.target))
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    for (r in listOf("1280x720", "720x1280", "1024x1024")) {
                        FilterChip(selected = state.resolution == r, onClick = { vm.setResolution(r) }, label = { Text(r) }, modifier = Modifier.heightIn(min = HuiSpacing.target))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    OutlinedTextField(value = state.motion, onValueChange = { vm.setMotion(it) }, modifier = Modifier.weight(1f), label = { Text("motion 0–1") }, singleLine = true)
                    Text("fps ${state.fps}（固定 24）", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            MediaMode.UPSCALE -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    Text("放大倍数", style = MaterialTheme.typography.labelMedium)
                    for (s in listOf(2, 4)) {
                        FilterChip(selected = state.upscale == s, onClick = { vm.setUpscale(s) }, label = { Text("${s}×") }, modifier = Modifier.heightIn(min = HuiSpacing.target))
                    }
                }
            }
        }

        // ---- 预估花费条 --------------------------------------------------------------------
        val est = state.estimate
        Row(Modifier.fillMaxWidth().padding(vertical = HuiSpacing.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
            if (est == null) {
                Text("预计：填写 prompt / 选择参考图后显示", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val pair = when (state.verdict) {
                    MediaBudgetVerdict.ALLOW -> sem.readOnly
                    MediaBudgetVerdict.CONFIRM -> sem.worldMutating
                    MediaBudgetVerdict.DENY -> sem.failed
                }
                HuiBadge("预计 ~${est.money()} · ${est.units} ${est.unit} × ${est.unitPriceCents}c", pair)
                when (state.verdict) {
                    MediaBudgetVerdict.CONFIRM -> HuiBadge("超预估需确认", sem.blocked)
                    MediaBudgetVerdict.DENY -> HuiBadge("超硬上限，禁止提交", sem.failed)
                    else -> Unit
                }
            }
        }
        if (state.verdict == MediaBudgetVerdict.DENY && state.verdictReason.isNotBlank()) {
            Text(state.verdictReason, style = MaterialTheme.typography.bodySmall, color = sem.failed.content)
        }

        // ---- 提交 -------------------------------------------------------------------------
        val canSubmit = est != null && state.verdict != MediaBudgetVerdict.DENY && !state.busy
        val needsSlide = state.mode.irreversible || state.verdict == MediaBudgetVerdict.CONFIRM
        if (state.busy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        } else if (!canSubmit) {
            Button(onClick = { }, enabled = false, modifier = Modifier.fillMaxWidth().heightIn(min = HuiSpacing.target)) {
                Text(if (state.verdict == MediaBudgetVerdict.DENY) "已超预算，无法生成" else "请补全 prompt / 参考图")
            }
        } else if (needsSlide) {
            SlideToConfirm(
                label = "滑动${if (state.mode.irreversible) "确认生成视频（不可逆花费）" else "确认生成（超预估）"} ${est?.money() ?: ""}",
                onConfirmed = { vm.submit() },
            )
        } else {
            Button(onClick = { vm.submit() }, modifier = Modifier.fillMaxWidth().heightIn(min = HuiSpacing.target)) {
                Text("生成 ${est?.money() ?: ""}")
            }
        }

        // ---- 进行中任务 ---------------------------------------------------------------------
        if (activeJobs.isNotEmpty()) {
            Text("进行中", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = HuiSpacing.md))
            for (j in activeJobs.take(3)) {
                Row(Modifier.fillMaxWidth().padding(vertical = HuiSpacing.xxs), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${j.kind.name.lowercase()} · ${j.providerId} · ${j.status.name}", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        LinearProgressIndicator(progress = { j.progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    }
                    TextButton(onClick = { vm.cancelJob(j.id) }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("取消") }
                }
            }
        }

        // ---- 画廊（按日期/kind 过滤） ---------------------------------------------------------
        Row(Modifier.fillMaxWidth().padding(top = HuiSpacing.md), verticalAlignment = Alignment.CenterVertically) {
            Text("画廊（${filteredAssets.size}）", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.refreshAssets() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("刷新") }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
            FilterChip(selected = kindFilter == null, onClick = { kindFilter = null }, label = { Text("全部") }, modifier = Modifier.heightIn(min = HuiSpacing.target))
            FilterChip(selected = kindFilter == MediaAssetKind.IMAGE, onClick = { kindFilter = MediaAssetKind.IMAGE }, label = { Text("图片") }, modifier = Modifier.heightIn(min = HuiSpacing.target))
            FilterChip(selected = kindFilter == MediaAssetKind.VIDEO, onClick = { kindFilter = MediaAssetKind.VIDEO }, label = { Text("视频") }, modifier = Modifier.heightIn(min = HuiSpacing.target))
        }
        if (filteredAssets.isEmpty()) {
            HuiEmptyIllustration(HuiIllustrationKind.DIFF)
            Text("还没有生成物。提交一个任务后，结果会出现在这里并落到 workspace/media/。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            val shown = filteredAssets.take(30).chunked(3)
            for (row in shown) {
                Row(Modifier.fillMaxWidth().padding(vertical = HuiSpacing.xxs), horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    for (a in row) {
                        Box(Modifier.weight(1f)) {
                            MediaCell(
                                asset = a,
                                onClick = { viewAsset = a },
                                onLongClick = { actionAsset = a },
                                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                            )
                        }
                    }
                    if (row.size < 3) repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Spacer(Modifier.height(HuiSpacing.xl))
    }

    // ---- 确认弹窗（超预估 / 不可逆：slide 确认） -------------------------------------------
    state.pendingConfirm?.let { e ->
        val irreversible = state.pendingKind == MediaKind.VIDEO || state.pendingKind == MediaKind.IMAGE_TO_VIDEO
        AlertDialog(
            onDismissRequest = { vm.cancelPending() },
            shape = HuiShapes.dialog,
            title = { Text(if (irreversible) "确认生成视频" else "确认花费") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    Text("预计花费 ${e.money()}（${e.note}，${e.providerId}）", style = MaterialTheme.typography.bodyMedium)
                    Text("预算已用 ${state.budget.money()} / ${state.budget.limits.maxMediaSpendCents / 100}，生成 ${state.budget.generations}/${state.budget.limits.maxMediaGenerations} 次。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (irreversible) {
                        SlideToConfirm(label = "滑动确认生成视频（不可逆花费）", onConfirmed = { vm.confirmPending() })
                    } else {
                        Text("超过自动确认阈值，需手动确认。", style = MaterialTheme.typography.bodySmall, color = LocalHuiSemanticColors.current.blocked.content)
                    }
                }
            },
            confirmButton = {
                if (!irreversible) Button(onClick = { vm.confirmPending() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("确认生成") }
            },
            dismissButton = { TextButton(onClick = { vm.cancelPending() }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("取消") } },
        )
    }

    // ---- 任务抽屉（全部任务：进度 / 取消 / 重试 / 失败原因） ---------------------------------
    if (showJobs) {
        AlertDialog(
            onDismissRequest = { showJobs = false },
            shape = HuiShapes.dialog,
            title = { Text("媒体任务（${state.jobs.size}）") },
            text = {
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    if (state.jobs.isEmpty()) Text("还没有任务。", style = MaterialTheme.typography.bodySmall)
                    for (j in state.jobs.take(20)) {
                        Column(Modifier.fillMaxWidth()) {
                            Text("${j.id} · ${j.kind.name.lowercase()} · ${j.providerId}", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${j.status.name}${j.error?.let { " · $it" } ?: ""} · ${j.estimatedCostCents}c", style = MaterialTheme.typography.bodySmall, color = if (j.status == MediaJobStatus.FAILED || j.status == MediaJobStatus.EXPIRED) LocalHuiSemanticColors.current.failed.content else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                            if (!j.status.isTerminal()) {
                                LinearProgressIndicator(progress = { j.progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                                Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                                    TextButton(onClick = { vm.cancelJob(j.id) }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("取消") }
                                }
                            } else if (j.status == MediaJobStatus.FAILED || j.status == MediaJobStatus.EXPIRED) {
                                TextButton(onClick = { vm.retryJob(j); showJobs = false }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("重试") }
                            }
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = { showJobs = false }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("关闭") } },
        )
    }

    // ---- 查看资产 -------------------------------------------------------------------------
    viewAsset?.let { a ->
        AlertDialog(
            onDismissRequest = { viewAsset = null },
            shape = HuiShapes.dialog,
            title = { Text("${a.kind.name.lowercase()} · ${a.providerId}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    if (a.mime.startsWith("video/") && a.localPath != null && java.io.File(a.localPath).isFile) {
                        AndroidView(
                            modifier = Modifier.fillMaxWidth().height(180.dp).background(MaterialTheme.colorScheme.surfaceContainer, HuiShapes.card),
                            factory = { ctx ->
                                android.widget.VideoView(ctx).apply {
                                    setVideoPath(a.localPath)
                                    setOnPreparedListener { mp -> mp.isLooping = true; mp.setVolume(0f, 0f); start() }
                                }
                            },
                        )
                    } else if (a.localPath != null && java.io.File(a.localPath).isFile) {
                        HuiMediaThumb(a, Modifier.fillMaxWidth().height(180.dp))
                    }
                    SelectionContainer {
                        Text(
                            "id=${a.id}\n${a.width}x${a.height} · ${a.bytes}B · ${a.mime}\nsha=${a.sha256.take(16)}…\n${a.localPath ?: a.remoteUrl ?: "-"}\nprovider=${a.providerId} model=${a.model}",
                            style = HuiCodeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    TextButton(onClick = {
                        val err = MediaExporter.export(context, a)
                        viewAsset = null
                        if (err != null) android.widget.Toast.makeText(context, err, android.widget.Toast.LENGTH_SHORT).show()
                    }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("导出/分享") }
                    TextButton(onClick = { vm.upscaleFrom(a); viewAsset = null }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("放大") }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    if (a.kind == MediaAssetKind.IMAGE) TextButton(onClick = { vm.imageToVideoFrom(a); viewAsset = null }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("以此图生视频") }
                    TextButton(onClick = { vm.variantFrom(a); viewAsset = null }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("变体") }
                }
            },
        )
    }

    // ---- 长按菜单 -------------------------------------------------------------------------
    actionAsset?.let { a ->
        AlertDialog(
            onDismissRequest = { actionAsset = null },
            shape = HuiShapes.dialog,
            title = { Text("${a.id} 操作") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
                    Text("${a.width}x${a.height} · ${a.bytes}B · ${a.providerId}/${a.model} · ${a.meta["costCents"] ?: "?"}c", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val actions: List<Pair<String, () -> Unit>> = buildList {
                        add("重新生成（同参数）" to { vm.variantFrom(a); actionAsset = null })
                        add("变体（随机 seed）" to { vm.variantFrom(a); vm.randomizeSeed(); actionAsset = null })
                        add("放大" to { vm.upscaleFrom(a); actionAsset = null })
                        if (a.kind == MediaAssetKind.IMAGE) add("以此图生视频" to { vm.imageToVideoFrom(a); actionAsset = null })
                        add("查看参数" to { viewAsset = a; actionAsset = null })
                        add("导出 / 分享" to {
                            val err = MediaExporter.export(context, a)
                            actionAsset = null
                            if (err != null) android.widget.Toast.makeText(context, err, android.widget.Toast.LENGTH_SHORT).show()
                        })
                        add("删除" to { vm.deleteAsset(a.id); actionAsset = null })
                    }
                    for ((label, fn) in actions) {
                        TextButton(onClick = fn, modifier = Modifier.fillMaxWidth().heightIn(min = HuiSpacing.target)) { Text(label) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { actionAsset = null }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("关闭") } },
        )
    }

    // ---- 保存预设 -------------------------------------------------------------------------
    if (showPresetDialog) {
        AlertDialog(
            onDismissRequest = { showPresetDialog = false },
            shape = HuiShapes.dialog,
            title = { Text("保存风格预设") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    OutlinedTextField(value = presetName, onValueChange = { presetName = it }, label = { Text("名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = presetTemplate, onValueChange = { presetTemplate = it }, label = { Text("模板（用 {prompt} 占位）") }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
                    OutlinedTextField(value = presetNeg, onValueChange = { presetNeg = it }, label = { Text("negative（可选）") }, modifier = Modifier.fillMaxWidth(), maxLines = 2)
                }
            },
            confirmButton = {
                Button(enabled = presetName.isNotBlank() && presetTemplate.isNotBlank(), onClick = {
                    vm.savePreset(presetName.trim(), presetTemplate, presetNeg)
                    showPresetDialog = false
                }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showPresetDialog = false }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("取消") } },
        )
    }

    // ---- 导入/导出预设 ---------------------------------------------------------------------
    if (showImport) {
        AlertDialog(
            onDismissRequest = { showImport = false },
            shape = HuiShapes.dialog,
            title = { Text("风格预设 JSON") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    Text("复制导出内容，或粘贴别人的预设 JSON 数组后点导入（builtin 会被跳过）。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(value = importText, onValueChange = { importText = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp), maxLines = 8)
                }
            },
            confirmButton = { Button(onClick = { vm.importPresets(importText); showImport = false }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("导入") } },
            dismissButton = { TextButton(onClick = { showImport = false }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("关闭") } },
        )
    }

    // ---- 媒体 Key 设置 ---------------------------------------------------------------------
    keyTarget?.let { p ->
        AlertDialog(
            onDismissRequest = { keyTarget = null },
            shape = HuiShapes.dialog,
            title = { Text("设置 ${p.id} 的媒体 API Key") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    Text("Key 仅保存在 Android Keystore 加密存储（media_key_${p.id}），不写入日志。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(value = keyInput, onValueChange = { keyInput = it }, label = { Text("API Key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { Button(enabled = keyInput.isNotBlank(), onClick = { vm.setKey(p.id, keyInput); keyTarget = null }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("保存") } },
            dismissButton = { TextButton(onClick = { keyTarget = null }, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("取消") } },
        )
    }
}

/** 网格单元：缩略图（缩略图缺失时显示占位，不假装有图）+ 状态角标。 */
@Composable
private fun MediaCell(asset: MediaAsset, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    val sem = LocalHuiSemanticColors.current
    Box(
        modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, HuiShapes.card)
            .pointerInput(asset.id) { detectTapGestures(onTap = { onClick() }, onLongPress = { onLongClick() }) },
    ) {
        HuiMediaThumb(asset, Modifier.fillMaxSize())
        if (asset.kind == MediaAssetKind.VIDEO) {
            HuiBadge("▶ 视频", sem.readOnly, Modifier.align(Alignment.BottomStart).padding(HuiSpacing.xxs))
        }
        val cost = asset.meta["costCents"]
        if (!cost.isNullOrBlank()) {
            HuiBadge("${cost}c", sem.readOnly, Modifier.align(Alignment.TopEnd).padding(HuiSpacing.xxs))
        }
    }
}
