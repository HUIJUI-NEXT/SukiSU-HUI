package com.sukisu.hui.ai

import com.sukisu.hui.ai.api.AiEnvironmentScopes
import com.sukisu.hui.ai.api.AiHost
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * How much the assistant is allowed to do right now.
 *
 * The level is not a preference: it is derived from what the host reports, so the
 * tool table the model sees always matches what the device can actually execute.
 * Offering root tools while there is no root produces confident "已完成" messages
 * for changes that never happened, which is worse than saying nothing.
 */
enum class AiAccessLevel {
    /** No root, no Shizuku: conversation and reasoning only. */
    Chat,

    /** Shizuku authorized (uid 1000 or above): app queries, package and activity control. */
    Shizuku,

    /** Root through this manager or another manager's supersu: everything, including modules and kernel work. */
    Root,
    ;

    val label: String
        get() = when (this) {
            Chat -> "仅对话"
            Shizuku -> "Shizuku 权限"
            Root -> "Root 权限"
        }

    val canTouchSystem: Boolean get() = this == Root
}

/** Where root, if any, comes from. Reported so the assistant can explain itself honestly. */
enum class AiRootSource {
    None,
    /** This manager's own kernel driver answers. */
    OwnKernel,
    /** A foreign manager granted su; kernel features are not available. */
    ForeignManager,
    ;

    val label: String
        get() = when (this) {
            None -> "未获得 Root"
            OwnKernel -> "本机内核已加载"
            ForeignManager -> "由其他管理器授予 su"
        }
}

data class AiAccess(
    val level: AiAccessLevel,
    val rootSource: AiRootSource,
    val shizukuAuthorized: Boolean,
) {
    val describe: String
        get() = buildString {
            append(level.label)
            when (rootSource) {
                AiRootSource.OwnKernel -> append("（本机内核）")
                AiRootSource.ForeignManager -> append("（其他管理器授予 su，内核功能不可用）")
                AiRootSource.None -> Unit
            }
        }
}

internal object AiAccessProbe {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val rootOnlyScopes = AiEnvironmentScopes(
        root = true,
        superuser = false,
        superuserRootControl = false,
        superuserTemporaryRoot = false,
        superuserSwitch = false,
        modules = false,
        extensions = false,
        web = false,
        theme = false,
        includeContext = false,
    )

    suspend fun probe(host: AiHost): AiAccess {
        val snapshot = runCatching { host.environment.snapshot(rootOnlyScopes, force = true) }
            .getOrNull()
            ?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }
        val access = snapshot?.get("access")?.jsonObject
        val manager = snapshot?.get("manager")?.jsonObject

        val rootReachable = access?.get("root")?.jsonPrimitive?.content == "true"
        val ownKernel = manager?.get("manager_available")?.jsonPrimitive?.content == "true"
        val ksuVersion = manager?.get("ksu_version")?.jsonPrimitive?.content.orEmpty()

        val rootSource = when {
            !rootReachable -> AiRootSource.None
            ownKernel && ksuVersion.isNotBlank() -> AiRootSource.OwnKernel
            ownKernel -> AiRootSource.ForeignManager
            else -> AiRootSource.ForeignManager
        }

        val shizuku = runCatching { host.shizukuAuthorized() }.getOrDefault(false)

        val level = when {
            rootSource != AiRootSource.None -> AiAccessLevel.Root
            shizuku -> AiAccessLevel.Shizuku
            else -> AiAccessLevel.Chat
        }
        return AiAccess(level, rootSource, shizuku)
    }
}
