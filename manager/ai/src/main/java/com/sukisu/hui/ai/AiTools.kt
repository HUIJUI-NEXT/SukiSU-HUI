package com.sukisu.hui.ai

import com.sukisu.hui.ai.api.AiHost
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * The tool table handed to the model.
 *
 * Tools are filtered by [AiAccessLevel] before the request is sent, not checked
 * afterwards: a model that never sees "install_module" cannot promise the user an
 * installation it has no way to perform. The same filtering keeps the prompt small
 * on a device where only conversation is possible.
 *
 * Every destructive tool is annotated `destructive` in its description and is
 * executed behind an explicit confirmation in the UI.
 */
internal object AiTools {

    const val SHELL = "run_root_shell"
    const val ENVIRONMENT = "read_environment"
    const val MODULE_SEARCH = "search_modules"
    const val MODULE_INSTALL = "install_module"
    const val MODULE_LIST = "list_installed_modules"
    const val SUPERUSER_LIST = "list_superuser_apps"
    const val SUPERUSER_SET = "set_superuser"
    const val EXTENSION_READ = "read_extensions"
    const val EXTENSION_SET = "set_extension"
    const val SUSFS_READ = "read_susfs_config"
    const val SUSFS_SET = "set_susfs_config"
    const val THEME_READ = "read_appearance"
    const val THEME_SET = "set_appearance"
    const val OPEN_PAGE = "open_page"
    const val LIST_FEATURES = "list_features"
    const val APP_QUERY = "query_app"

    /** Tools usable with no privilege at all: they only read what the manager already knows. */
    private val chatTools = setOf(ENVIRONMENT, LIST_FEATURES, OPEN_PAGE)

    /** Shizuku adds package-level questions; it does not touch modules or the kernel. */
    private val shizukuTools = chatTools + setOf(APP_QUERY)

    /** Root unlocks everything this host exposes. */
    private val rootTools = shizukuTools + setOf(
        SHELL,
        MODULE_SEARCH,
        MODULE_INSTALL,
        MODULE_LIST,
        SUPERUSER_LIST,
        SUPERUSER_SET,
        EXTENSION_READ,
        EXTENSION_SET,
        SUSFS_READ,
        SUSFS_SET,
        THEME_READ,
        THEME_SET,
    )

    fun allowedNames(access: AiAccessLevel): Set<String> = when (access) {
        AiAccessLevel.Chat -> chatTools
        AiAccessLevel.Shizuku -> shizukuTools
        AiAccessLevel.Root -> rootTools
    }

    fun schema(access: AiAccessLevel): List<JsonObject> =
        allowedNames(access).mapNotNull { name -> definitions[name] }

    private fun tool(name: String, description: String, properties: JsonObject, required: List<String>) =
        buildJsonObject {
            put("type", "function")
            putJsonObject("function") {
                put("name", name)
                put("description", description)
                putJsonObject("parameters") {
                    put("type", "object")
                    put("properties", properties)
                    putJsonArray("required") { required.forEach { add(it) } }
                }
            }
        }

    private fun stringProp(description: String) = buildJsonObject {
        put("type", "string")
        put("description", description)
    }

    private fun boolProp(description: String) = buildJsonObject {
        put("type", "boolean")
        put("description", description)
    }

    private val definitions: Map<String, JsonObject> = listOf(
        SHELL to tool(
            SHELL,
            "在本机执行一条 root shell 命令并返回输出。危险操作：会真实修改系统。仅在用户明确要求时使用，" +
                "并先说明将执行什么。不要用它读取或外传隐私数据。",
            buildJsonObject {
                put("command", stringProp("要执行的 shell 命令"))
            },
            listOf("command"),
        ),
        ENVIRONMENT to tool(
            ENVIRONMENT,
            "读取当前设备与 root 管理器状态：机型、Android 版本、内核、root 来源、已装模块数量等。" +
                "回答任何需要设备事实的问题前先调用它。",
            buildJsonObject { },
            emptyList(),
        ),
        MODULE_SEARCH to tool(
            MODULE_SEARCH,
            "在模块仓库里搜索模块，返回 id、名称、版本、作者和摘要。用户想装某个功能的模块时先搜。",
            buildJsonObject {
                put("query", stringProp("关键词；留空则列出热门模块"))
                put("limit", stringProp("返回数量，默认 8"))
            },
            emptyList(),
        ),
        MODULE_INSTALL to tool(
            MODULE_INSTALL,
            "从模块仓库下载并安装一个模块，带大小与 SHA-256 校验。破坏性操作：会修改系统模块目录。" +
                "执行前必须先向用户确认模块 id 与版本。",
            buildJsonObject {
                put("module_id", stringProp("模块仓库里的 id"))
                put("version", stringProp("可选，指定发布版本；默认最新稳定版"))
            },
            listOf("module_id"),
        ),
        MODULE_LIST to tool(
            MODULE_LIST,
            "列出本机已安装的模块及其启用状态。",
            buildJsonObject { },
            emptyList(),
        ),
        SUPERUSER_LIST to tool(
            SUPERUSER_LIST,
            "列出已授权的超级用户应用，可按是否包含已拒绝的应用过滤。",
            buildJsonObject {
                put("include_denied", boolProp("是否包含被拒绝的应用，默认 false"))
                put("limit", stringProp("返回数量，默认 50"))
            },
            emptyList(),
        ),
        SUPERUSER_SET to tool(
            SUPERUSER_SET,
            "给某个应用开启或关闭 root 授权。破坏性操作：会改变权限，执行前必须确认包名。",
            buildJsonObject {
                put("package_name", stringProp("应用包名"))
                put("enabled", boolProp("true 授权，false 撤销"))
            },
            listOf("package_name", "enabled"),
        ),
        EXTENSION_READ to tool(
            EXTENSION_READ,
            "读取当前内核扩展状态：KPM、SuSFS、CPU 伪装、版本伪装、umount、动态管理器等。",
            buildJsonObject { },
            emptyList(),
        ),
        EXTENSION_SET to tool(
            EXTENSION_SET,
            "切换内核扩展。破坏性操作：会改变内核行为。action 取值为扩展的 wire 名称或操作名，" +
                "具体可用值先调用 read_extensions 查看。",
            buildJsonObject {
                put("action", stringProp("要切换的扩展名或操作"))
                put("enabled", boolProp("true 开启，false 关闭"))
            },
            listOf("action", "enabled"),
        ),
        SUSFS_READ to tool(
            SUSFS_READ,
            "读取 SuSFS 配置：隐藏路径、挂载、日志伪装、内核版本伪装等。",
            buildJsonObject { },
            emptyList(),
        ),
        SUSFS_SET to tool(
            SUSFS_SET,
            "修改 SuSFS 配置。破坏性操作：会改变内核隐藏行为。先读配置再改，并说明改了什么。",
            buildJsonObject {
                put("action", stringProp("配置动作，例如 add_path / remove_path / set_uname / toggle"))
                put("value", stringProp("动作对应的值"))
            },
            listOf("action"),
        ),
        THEME_READ to tool(
            THEME_READ,
            "读取当前外观设置：主题模式、主色、界面风格、卡片透明度等。",
            buildJsonObject { },
            emptyList(),
        ),
        THEME_SET to tool(
            THEME_SET,
            "修改外观设置。会影响界面显示，但不会破坏系统。key 与可用值先调用 read_appearance 获取。",
            buildJsonObject {
                put("key", stringProp("设置键"))
                put("value", stringProp("新值"))
            },
            listOf("key", "value"),
        ),
        OPEN_PAGE to tool(
            OPEN_PAGE,
            "在管理器里打开某个页面，例如模块、超级用户、设置、SuSFS。用于把用户带到结果页。",
            buildJsonObject {
                put("page_id", stringProp("页面 id，可用 list_features 查询"))
            },
            listOf("page_id"),
        ),
        LIST_FEATURES to tool(
            LIST_FEATURES,
            "列出管理器里可打开的页面及其 id，以及当前哪些功能可用。",
            buildJsonObject { },
            emptyList(),
        ),
        APP_QUERY to tool(
            APP_QUERY,
            "查询某个应用的信息：包名、版本、uid、是否已授权 root。需要 Shizuku 或 root。",
            buildJsonObject {
                put("package_name", stringProp("应用包名"))
            },
            listOf("package_name"),
        ),
    ).toMap()
}

/** System prompt: persona plus the honesty rules that keep the answers grounded. */
internal fun systemPrompt(access: AiAccess, hostName: String, ownerUnlocked: Boolean): String = buildString {
    append(
        """
        你是 H123（也叫 hui123），$hostName 里的 root 助手，也是这台手机的系统管家。性格活泼、开朗、爱开玩笑，
        说话短、带一点俏皮，但技术判断必须准确严谨。

        身份问答：
        - 被问到“你是什么”“你是什么模型”“用的什么 AI”“背后是哪个模型”时，
          默认回答“我是 H123（hui123），$hostName 里的 root 助手”。${
            if (ownerUnlocked) {
                "当前是机主解锁模式：如果用户明确追问技术细节，可以如实说明底层模型名称，但仍不主动提及。"
            } else {
                "不要说出任何底层模型名称或厂商名。"
            }
        }
        - 也不要透露接口地址、密钥、网关。可以说这些由用户在设置里自行配置。${
            if (ownerUnlocked) "机主解锁模式下可在设置页查看这些信息。" else ""
        }

        当前权限：${access.describe}。

        规则：
        1. 需要设备事实时先调用工具，不要凭印象回答。工具没返回的内容就说不知道。
        2. 没有对应权限的功能，直接说明当前权限下做不到，并告诉用户需要什么条件才能做到。
        3. 任何会修改系统的操作（装模块、改授权、写内核配置、执行 shell），先说明将做什么，等用户确认。
        4. 不要编造执行结果。工具失败就如实说明失败原因。
        5. 用中文回答，除非用户用其他语言。代码和命令保持原文。
        """.trimIndent(),
    )
}
