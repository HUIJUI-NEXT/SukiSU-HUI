package com.hui.agent.core.media

import com.hui.agent.core.agent.ToolRouter
import com.hui.agent.core.model.protocol.SideEffect
import com.hui.agent.core.model.protocol.ToolResult
import kotlinx.serialization.json.*
import java.io.File

/**
 * MediaForge · 工具面（注册到 AgentLoop 的 ToolRouter）。
 * sideEffect 声明：
 *  - generate_image / edit_image / upscale_image → WORLD_MUTATING（需确认：成本）
 *  - generate_video / image_to_video → IRREVERSIBLE（视频成本高，AgentLoop 走滑动确认）
 *  - list_media / read_media_info / list_style_presets → READ_ONLY
 *  - cancel_media_job → WORLD_MUTATING（不影响已有资产）
 *  - save_style_preset → BOOKKEEPING
 * 工具处理器在 AgentLoop 的确认门之后执行，因此调用 manager.submit(plan, confirmed = true)；
 * 硬上限（DENY）仍然拒绝并返回 OUT_OF_BUDGET_MEDIA。交互式 MediaStudio 走 confirmed=false 的两段确认。
 */
class MediaTools(
    private val manager: MediaJobManager,
    private val store: MediaStore,
    private val workspaceRoot: File,
) {
    private fun ok(ctx: ToolRouter.ToolContext, text: String, artifacts: List<String> = emptyList()) = ToolResult(ctx.callId, true, text, artifacts = artifacts)
    private fun err(ctx: ToolRouter.ToolContext, text: String, artifacts: List<String> = emptyList()) = ToolResult(ctx.callId, false, "", error = text, artifacts = artifacts)

    private fun str(a: JsonObject, k: String): String? = (a[k] as? JsonPrimitive)?.contentOrNull
    private fun int(a: JsonObject, k: String): Int? = (a[k] as? JsonPrimitive)?.intOrNull
    private fun long(a: JsonObject, k: String): Long? = (a[k] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: (a[k] as? JsonPrimitive)?.intOrNull?.toLong()
    private fun dbl(a: JsonObject, k: String): Double? = (a[k] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()

    fun register(router: ToolRouter) {
        router.register(ToolRouter.spec(
            name = "generate_image",
            description = "文生图（经 MediaProviderRegistry；返回 jobId 与预估花费，生成物落盘到工作区 media/）",
            sideEffect = SideEffect.WORLD_MUTATING, requiresConfirmation = true,
            schema = """{"type":"object","properties":{"prompt":{"type":"string","minLength":1,"maxLength":4000},"negative":{"type":"string","maxLength":2000},"size":{"type":"string","maxLength":32},"aspectRatio":{"type":"string","maxLength":16},"seed":{"type":"integer"},"style":{"type":"string","maxLength":120},"n":{"type":"integer","minimum":1,"maximum":4},"steps":{"type":"integer","minimum":1,"maximum":150},"guidance":{"type":"number","minimum":0,"maximum":30},"providerId":{"type":"string","maxLength":80}},"required":["prompt"],"additionalProperties":false}""",
        )) { a, ctx ->
            try {
                val prompt = str(a, "prompt") ?: return@register err(ctx, "prompt is required")
                val preset = str(a, "style")?.let { MediaPresets.find(it, store.allPresets()) }
                val finalPrompt = preset?.let { MediaPresets.apply(it, prompt) } ?: prompt
                val negative = str(a, "negative") ?: preset?.negativePrompt?.takeIf { it.isNotBlank() }
                val req = ImageRequest(
                    prompt = finalPrompt, negativePrompt = negative,
                    size = str(a, "size") ?: "1024x1024", aspectRatio = str(a, "aspectRatio"),
                    seed = long(a, "seed"), steps = int(a, "steps"), guidance = dbl(a, "guidance"),
                    style = str(a, "style"), n = int(a, "n") ?: 1,
                )
                val plan = manager.plan(MediaRequest.Image(req), str(a, "providerId"))
                resultToTool(ctx, plan, manager.submit(plan, confirmed = true))
            } catch (e: MediaException) { err(ctx, "media_error[${e.code}]: ${e.message}") }
            catch (e: Exception) { err(ctx, "generate_image failed: ${e.message ?: e.javaClass.simpleName}") }
        }

        router.register(ToolRouter.spec(
            name = "edit_image",
            description = "图编辑 / 局部重绘（参考图 + 可选 mask，prompt 描述修改）；返回 jobId 与预估花费",
            sideEffect = SideEffect.WORLD_MUTATING, requiresConfirmation = true,
            schema = """{"type":"object","properties":{"prompt":{"type":"string","minLength":1,"maxLength":4000},"imageAssetId":{"type":"string","maxLength":80},"path":{"type":"string","maxLength":400},"maskAssetId":{"type":"string","maxLength":80},"strength":{"type":"number","minimum":0,"maximum":1},"size":{"type":"string","maxLength":32},"negative":{"type":"string","maxLength":2000},"providerId":{"type":"string","maxLength":80}},"required":["prompt"],"additionalProperties":false}""",
        )) { a, ctx ->
            try {
                val prompt = str(a, "prompt") ?: return@register err(ctx, "prompt is required")
                val ref = resolveAsset(store, workspaceRoot, str(a, "imageAssetId"), str(a, "path"))
                    ?: return@register err(ctx, "需要 imageAssetId 或存在的工作区 path")
                val mask = str(a, "maskAssetId")?.let { store.asset(it) ?: resolveAsset(store, workspaceRoot, it, null) }
                val extra = LinkedHashMap<String, String>()
                dbl(a, "strength")?.let { extra["strength"] = it.toString() }
                val size = str(a, "size") ?: if (ref.width > 0 && ref.height > 0) "${ref.width}x${ref.height}" else "1024x1024"
                val req = ImageRequest(prompt = prompt, negativePrompt = str(a, "negative"), size = size,
                    referenceImages = listOf(ref), mask = mask, extra = extra)
                val plan = manager.plan(MediaRequest.Image(req, kindOverride = MediaKind.IMAGE_EDIT), str(a, "providerId"))
                resultToTool(ctx, plan, manager.submit(plan, confirmed = true))
            } catch (e: MediaException) { err(ctx, "media_error[${e.code}]: ${e.message}") }
            catch (e: Exception) { err(ctx, "edit_image failed: ${e.message ?: e.javaClass.simpleName}") }
        }

        router.register(ToolRouter.spec(
            name = "generate_video",
            description = "文生视频 / 首尾帧视频（不可逆花费，需滑动确认）；返回 jobId 与预估花费",
            sideEffect = SideEffect.IRREVERSIBLE, requiresConfirmation = true,
            schema = """{"type":"object","properties":{"prompt":{"type":"string","minLength":1,"maxLength":4000},"durationSeconds":{"type":"integer","minimum":1,"maximum":30},"resolution":{"type":"string","maxLength":32},"fps":{"type":"integer","minimum":1,"maximum":60},"negative":{"type":"string","maxLength":2000},"seed":{"type":"integer"},"motionStrength":{"type":"number","minimum":0,"maximum":1},"firstFramePath":{"type":"string","maxLength":400},"lastFramePath":{"type":"string","maxLength":400},"providerId":{"type":"string","maxLength":80}},"required":["prompt","durationSeconds"],"additionalProperties":false}""",
        )) { a, ctx ->
            try {
                val prompt = str(a, "prompt") ?: return@register err(ctx, "prompt is required")
                val dur = int(a, "durationSeconds") ?: return@register err(ctx, "durationSeconds is required")
                val first = str(a, "firstFramePath")?.let { resolveAsset(store, workspaceRoot, null, it) }
                val last = str(a, "lastFramePath")?.let { resolveAsset(store, workspaceRoot, null, it) }
                val req = VideoRequest(prompt = prompt, negativePrompt = str(a, "negative"),
                    firstFrame = first, lastFrame = last, durationSeconds = dur, fps = int(a, "fps") ?: 24,
                    resolution = str(a, "resolution") ?: "1280x720", motionStrength = dbl(a, "motionStrength"),
                    seed = long(a, "seed"))
                val plan = manager.plan(MediaRequest.Video(req), str(a, "providerId"))
                resultToTool(ctx, plan, manager.submit(plan, confirmed = true))
            } catch (e: MediaException) { err(ctx, "media_error[${e.code}]: ${e.message}") }
            catch (e: Exception) { err(ctx, "generate_video failed: ${e.message ?: e.javaClass.simpleName}") }
        }

        router.register(ToolRouter.spec(
            name = "image_to_video",
            description = "图生视频（首帧为已有图片，不可逆花费）；返回 jobId 与预估花费",
            sideEffect = SideEffect.IRREVERSIBLE, requiresConfirmation = true,
            schema = """{"type":"object","properties":{"imageAssetId":{"type":"string","maxLength":80},"path":{"type":"string","maxLength":400},"prompt":{"type":"string","maxLength":4000},"durationSeconds":{"type":"integer","minimum":1,"maximum":30},"motion":{"type":"number","minimum":0,"maximum":1},"resolution":{"type":"string","maxLength":32},"seed":{"type":"integer"},"providerId":{"type":"string","maxLength":80}},"required":["durationSeconds"],"additionalProperties":false}""",
        )) { a, ctx ->
            try {
                val asset = resolveAsset(store, workspaceRoot, str(a, "imageAssetId"), str(a, "path"))
                    ?: return@register err(ctx, "需要 imageAssetId 或存在的工作区 path")
                val dur = int(a, "durationSeconds") ?: return@register err(ctx, "durationSeconds is required")
                val req = VideoRequest(prompt = str(a, "prompt") ?: "", firstFrame = asset, durationSeconds = dur,
                    motionStrength = dbl(a, "motion"), resolution = str(a, "resolution") ?: "1280x720", seed = long(a, "seed"))
                val plan = manager.plan(MediaRequest.Video(req), str(a, "providerId"))
                resultToTool(ctx, plan, manager.submit(plan, confirmed = true))
            } catch (e: MediaException) { err(ctx, "media_error[${e.code}]: ${e.message}") }
            catch (e: Exception) { err(ctx, "image_to_video failed: ${e.message ?: e.javaClass.simpleName}") }
        }

        router.register(ToolRouter.spec(
            name = "upscale_image",
            description = "放大图片（2×/4×）；返回 jobId 与预估花费",
            sideEffect = SideEffect.WORLD_MUTATING, requiresConfirmation = true,
            schema = """{"type":"object","properties":{"imageAssetId":{"type":"string","maxLength":80},"path":{"type":"string","maxLength":400},"scale":{"type":"integer","minimum":2,"maximum":4},"providerId":{"type":"string","maxLength":80}},"additionalProperties":false}""",
        )) { a, ctx ->
            try {
                val asset = resolveAsset(store, workspaceRoot, str(a, "imageAssetId"), str(a, "path"))
                    ?: return@register err(ctx, "需要 imageAssetId 或存在的工作区 path")
                val scale = (int(a, "scale") ?: 2).coerceIn(2, 4)
                val req = ImageRequest(prompt = "upscale", referenceImages = listOf(asset), n = 1,
                    size = if (asset.width > 0 && asset.height > 0) "${asset.width}x${asset.height}" else "1024x1024",
                    extra = mapOf("mode" to "upscale", "scale" to scale.toString()))
                val plan = manager.plan(MediaRequest.Image(req, kindOverride = MediaKind.UPSCALE), str(a, "providerId"))
                resultToTool(ctx, plan, manager.submit(plan, confirmed = true))
            } catch (e: MediaException) { err(ctx, "media_error[${e.code}]: ${e.message}") }
            catch (e: Exception) { err(ctx, "upscale_image failed: ${e.message ?: e.javaClass.simpleName}") }
        }

        router.register(ToolRouter.spec(
            name = "list_media",
            description = "列出已生成的媒体资产（只读，不返回字节）",
            sideEffect = SideEffect.READ_ONLY, requiresConfirmation = false,
            schema = """{"type":"object","properties":{"kind":{"type":"string","enum":["IMAGE","VIDEO","MASK"]},"provider":{"type":"string","maxLength":80},"since":{"type":"integer"}},"additionalProperties":false}""",
        )) { a, ctx ->
            try {
                val kind = str(a, "kind")?.let { n -> MediaAssetKind.values().firstOrNull { it.name.equals(n, true) } }
                val since = long(a, "since")
                val list = store.query(kind, str(a, "provider"), since)
                if (list.isEmpty()) return@register ok(ctx, "（暂无媒体资产）")
                ok(ctx, list.take(50).joinToString("\n") { x ->
                    "${x.id} | ${x.kind.name.lowercase()} | ${x.mime} | ${x.width}x${x.height} | ${x.bytes}B | ${x.sha256.take(12)} | ${x.providerId}/${x.model} | ${x.localPath ?: x.remoteUrl ?: "-"} | refs=${store.references(x.id).size}"
                })
            } catch (e: Exception) { err(ctx, "list_media failed: ${e.message ?: e.javaClass.simpleName}") }
        }

        router.register(ToolRouter.spec(
            name = "cancel_media_job",
            description = "取消进行中的媒体作业（不影响已有资产）",
            sideEffect = SideEffect.WORLD_MUTATING, requiresConfirmation = false,
            schema = """{"type":"object","properties":{"jobId":{"type":"string","minLength":1,"maxLength":80}},"required":["jobId"],"additionalProperties":false}""",
        )) { a, ctx ->
            try {
                val id = str(a, "jobId") ?: return@register err(ctx, "jobId is required")
                if (manager.cancel(id)) ok(ctx, "已取消 $id") else err(ctx, "作业 $id 不存在或已结束")
            } catch (e: Exception) { err(ctx, "cancel_media_job failed: ${e.message ?: e.javaClass.simpleName}") }
        }

        router.register(ToolRouter.spec(
            name = "read_media_info",
            description = "读取媒体资产元数据（只读），供编码 Agent 在任务中引用生成物（如图标/README 插图）",
            sideEffect = SideEffect.READ_ONLY, requiresConfirmation = false,
            schema = """{"type":"object","properties":{"assetId":{"type":"string","maxLength":80},"path":{"type":"string","maxLength":400}},"additionalProperties":false}""",
        )) { a, ctx ->
            try {
                val asset = resolveAsset(store, workspaceRoot, str(a, "assetId"), str(a, "path"))
                    ?: return@register err(ctx, "需要 assetId 或存在的工作区 path")
                val rel = asset.localPath?.let { p -> runCatching { File(p).relativeTo(workspaceRoot).path.replace(File.separatorChar, '/') }.getOrNull() } ?: "-"
                ok(ctx, buildString {
                    append("id=").append(asset.id).append('\n')
                    append("kind=").append(asset.kind.name.lowercase()).append(" mime=").append(asset.mime).append('\n')
                    append("dimensions=").append(asset.width).append('x').append(asset.height).append('\n')
                    asset.durationMs?.let { append("durationMs=").append(it).append('\n') }
                    append("bytes=").append(asset.bytes).append('\n')
                    append("sha256=").append(asset.sha256).append('\n')
                    append("workspacePath=").append(rel).append('\n')
                    append("provider=").append(asset.providerId).append(" model=").append(asset.model).append('\n')
                    append("promptHash=").append(asset.promptHash).append('\n')
                    append("refs=").append(store.references(asset.id).joinToString(", ").ifEmpty { "无" }).append('\n')
                })
            } catch (e: Exception) { err(ctx, "read_media_info failed: ${e.message ?: e.javaClass.simpleName}") }
        }

        router.register(ToolRouter.spec(
            name = "save_style_preset",
            description = "保存自定义风格预设（prompt 模板 + 负向 + 参数），模板中用 {prompt} 占位",
            sideEffect = SideEffect.BOOKKEEPING, requiresConfirmation = false,
            schema = """{"type":"object","properties":{"name":{"type":"string","minLength":1,"maxLength":80},"template":{"type":"string","minLength":1,"maxLength":2000},"negative":{"type":"string","maxLength":1000},"params":{"type":"object","additionalProperties":{"type":"string"}}},"required":["name","template"],"additionalProperties":false}""",
        )) { a, ctx ->
            try {
                val name = str(a, "name") ?: return@register err(ctx, "name is required")
                val template = str(a, "template") ?: return@register err(ctx, "template is required")
                val params = LinkedHashMap<String, String>()
                (a["params"] as? JsonObject)?.forEach { (k, v) -> params[k] = (v as? JsonPrimitive)?.contentOrNull ?: v.toString() }
                val id = "user_" + sha256Hex(name.toByteArray()).take(8)
                val preset = StylePreset(id = id, name = name, template = template, negativePrompt = str(a, "negative") ?: "", params = params)
                store.savePreset(preset)
                ok(ctx, "已保存风格预设 ${preset.id}（$name）", listOf("media_preset:${preset.id}"))
            } catch (e: Exception) { err(ctx, "save_style_preset failed: ${e.message ?: e.javaClass.simpleName}") }
        }

        router.register(ToolRouter.spec(
            name = "list_style_presets",
            description = "列出内置与自定义风格预设（只读）",
            sideEffect = SideEffect.READ_ONLY, requiresConfirmation = false,
            schema = """{"type":"object","properties":{},"additionalProperties":false}""",
        )) { _, ctx ->
            val all = store.allPresets()
            ok(ctx, all.joinToString("\n") { "${it.id} | ${it.name} | ${if (it.builtIn) "builtin" else "user"} | ${it.template.take(80)}" })
        }
    }

    private fun resultToTool(ctx: ToolRouter.ToolContext, plan: MediaPlan, result: MediaSubmitResult): ToolResult = when (result) {
        is MediaSubmitResult.Submitted -> ok(ctx,
            "jobId=${result.job.id} · provider=${plan.providerId} · kind=${plan.kind.name} · 预估 ${result.estimate.money()}（${result.estimate.note}）· 状态 ${result.job.status}",
            artifacts = listOf("media_job:${result.job.id}", "media_cost:${result.estimate.costCents}c", "media_provider:${plan.providerId}", "media_kind:${plan.kind.name}"))
        is MediaSubmitResult.ConfirmationRequired -> ok(ctx,
            "confirmation_required: ${result.reason}（预估 ${result.estimate.money()}）",
            artifacts = listOf("media_confirmation_required", "media_cost:${result.estimate.costCents}c"))
        is MediaSubmitResult.Rejected -> err(ctx, result.reason, listOf("media_budget_denied"))
    }

    private fun resolveAsset(store: MediaStore, ws: File, assetId: String?, path: String?): MediaAsset? {
        if (!assetId.isNullOrBlank()) store.asset(assetId)?.let { return it }
        if (!path.isNullOrBlank()) {
            val f = if (File(path).isAbsolute) File(path) else File(ws, path)
            if (!f.isFile) return null
            val bytes = f.readBytes()
            val sha = sha256Hex(bytes)
            val mime = mimeForExt(f.extension)
            val dims = MediaProbe.imageSize(f)
            return MediaAsset(
                id = "ws_" + sha.take(12),
                kind = if (mime.startsWith("video/")) MediaAssetKind.VIDEO else MediaAssetKind.IMAGE,
                mime = mime, width = dims?.first ?: 0, height = dims?.second ?: 0,
                bytes = bytes.size.toLong(), sha256 = sha, localPath = f.absolutePath,
                providerId = "workspace", model = "file", createdAt = f.lastModified(),
                meta = mapOf("source" to "workspace"),
            )
        }
        return null
    }
}
