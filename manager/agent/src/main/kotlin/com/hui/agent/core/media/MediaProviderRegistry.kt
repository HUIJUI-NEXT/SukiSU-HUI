package com.hui.agent.core.media

import com.hui.agent.core.media.provider.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File

/**
 * M2 · MediaProvider 注册表（与 ProviderRegistry 同风格）：内置 6 个后端 + manifest 目录热注册。
 * 每个 provider 的 API Key 通过 keyResolver（通常落到 Android Keystore 的 secretStore）解析。
 */
class MediaProviderRegistry(private val keyResolver: (String) -> String? = { null }) {

    private val providers = LinkedHashMap<String, MediaProvider>()

    fun register(provider: MediaProvider) { providers[provider.id] = provider }
    fun get(id: String): MediaProvider? = providers[id]
    fun all(): List<MediaProvider> = providers.values.toList()
    fun ids(): Set<String> = providers.keys

    /** 从 manifest JsonObject 注册一个 ManifestMediaProvider。 */
    fun registerFromManifest(manifest: JsonObject): MediaProvider {
        val spec = ManifestMediaProvider.parse(manifest)
        val p = ManifestMediaProvider(spec, keyResolver)
        register(p)
        return p
    }

    /** 扫描 `<dir>/<id>/manifest.json`，逐个注册；返回成功注册数。坏 manifest 跳过（不抛异常）。 */
    fun registerManifests(dir: File): Int {
        if (!dir.isDirectory) return 0
        var n = 0
        val dirs = dir.listFiles { f -> f.isDirectory }?.sortedBy { it.name } ?: emptyList()
        for (d in dirs) {
            val mf = File(d, "manifest.json")
            if (!mf.isFile) continue
            val ok = runCatching {
                val obj = Json.parseToJsonElement(mf.readText()).jsonObject
                registerFromManifest(obj)
                true
            }.getOrDefault(false)
            if (ok) n++
        }
        return n
    }

    companion object {
        /** 默认 ComfyUI 工作流（SD1.5 txt2img，API 格式）；用户可用自己的 workflow JSON 覆盖。 */
        val DEFAULT_COMFY_WORKFLOW: String = """
        {
          "3": {"class_type": "KSampler", "inputs": {"seed": "{{seed}}", "steps": "{{steps}}", "cfg": "{{cfg}}", "sampler_name": "euler", "scheduler": "normal", "denoise": "{{denoise}}", "model": ["4", 0], "positive": ["6", 0], "negative": ["7", 0], "latent_image": ["5", 0]}},
          "4": {"class_type": "CheckpointLoaderSimple", "inputs": {"ckpt_name": "v1-5-pruned-emaonly.ckpt"}},
          "5": {"class_type": "EmptyLatentImage", "inputs": {"width": "{{width}}", "height": "{{height}}", "batch_size": "{{batch}}"}},
          "6": {"class_type": "CLIPTextEncode", "inputs": {"text": "{{prompt}}", "clip": ["4", 1]}},
          "7": {"class_type": "CLIPTextEncode", "inputs": {"text": "{{negative}}", "clip": ["4", 1]}},
          "8": {"class_type": "VAEDecode", "inputs": {"samples": ["3", 0], "vae": ["4", 2]}},
          "9": {"class_type": "SaveImage", "inputs": {"filename_prefix": "hui", "images": ["8", 0]}}
        }
        """.trimIndent()

        fun defaultSet(
            keyResolver: (String) -> String?,
            openaiBaseUrl: String = "https://api.openai.com/v1",
            comfyWorkflowJson: String = DEFAULT_COMFY_WORKFLOW,
            runningHubWorkflowId: String = "",
            manifestsDir: File? = null,
        ): MediaProviderRegistry {
            val r = MediaProviderRegistry(keyResolver)
            r.register(OpenAIImagesProvider(id = "openai-images", baseUrl = openaiBaseUrl, apiKey = { keyResolver("openai-images") }))
            r.register(StabilityProvider(id = "stability", apiKey = { keyResolver("stability") }))
            r.register(ComfyUIProvider(id = "comfyui", workflowJson = comfyWorkflowJson, apiKey = { keyResolver("comfyui") }))
            r.register(RunningHubProvider(id = "runninghub", apiKey = { keyResolver("runninghub") }, workflowId = runningHubWorkflowId))
            r.register(RunwayProvider(id = "runway", apiKey = { keyResolver("runway") }))
            r.register(LocalDiffusersProvider(id = "local-diffusers"))
            if (manifestsDir != null) r.registerManifests(manifestsDir)
            return r
        }
    }
}
