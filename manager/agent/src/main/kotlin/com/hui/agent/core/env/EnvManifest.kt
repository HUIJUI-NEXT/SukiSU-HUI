package com.hui.agent.core.env

import kotlinx.serialization.json.*

/** EnvForge · 三档安装档位（与 UI 一一对应）。 */
enum class EnvProfile(val label: String, val approxMb: Int, val description: String) {
    MINIMAL("MINIMAL", 150, "Alpine rootfs + bash + git + ripgrep + curl · 纯 shell / 读写 / 命令 / 搜索"),
    STANDARD("STANDARD", 450, "MINIMAL + python3 / pip + nodejs / npm · 测试运行、前后端项目（推荐）"),
    FULL("FULL", 900, "STANDARD + gcc / make / cmake + sqlite3 + jq + openssl + tar / gzip · 原生构建"),
}

/** rootfs 变体（按 CPU 架构，例如 x86_64 模拟器）。 */
data class RootfsVariant(
    val url: String,
    val sha256: String,
    val sizeBytes: Long,
    val sha256Url: String? = null,
)

data class RootfsSpec(
    val flavor: String,
    val url: String,
    val sha256: String,
    val sizeBytes: Long,
    val archiveName: String = "rootfs.tar.gz",
    val sha256Url: String? = null,
    val variants: Map<String, RootfsVariant> = emptyMap(),
)

/** termux-deb 模式下的单个 .deb 包（proot 本体 / libtalloc / libandroid-shmem）。 */
data class ProotPackage(val url: String, val sha256: String, val sizeBytes: Long, val name: String)

data class ProotSpec(
    val executableName: String = "proot",
    /** "binary"：单文件可执行；"termux-deb"：Termux .deb 包 + loader + 依赖库（aarch64） */
    val install: String = "binary",
    val url: String = "",
    val sha256: String = "",
    val sizeBytes: Long = 0L,
    val sha256Url: String? = null,
    val packages: List<ProotPackage> = emptyList(),
    val prefix: String = "data/data/com.termux/files/usr",
    val installDir: String = "proot-root",
    val variants: Map<String, ProotSpec> = emptyMap(),
) {
    val isDeb: Boolean get() = install == "termux-deb"
    fun downloadBytes(): Long = if (isDeb) packages.sumOf { it.sizeBytes } else sizeBytes
}

data class EnvToolSpec(
    val id: String,
    val required: Boolean = true,
    val install: String = "apk",
    val args: List<String>,
    val verify: String,
    val expectedPrefix: String = "",
    val sizeHintMb: Int = 0,
)

data class EnvMirrors(
    val apk: String,
    val community: String = deriveCommunity(apk),
) {
    companion object {
        fun deriveCommunity(apk: String): String =
            if (apk.endsWith("/main")) apk.removeSuffix("/main") + "/community" else apk
    }
}

data class EnvManifest(
    val profile: EnvProfile,
    val rootfs: RootfsSpec,
    val proot: ProotSpec?,
    val tools: List<EnvToolSpec>,
    val mirrors: EnvMirrors,
    val dns: List<String> = listOf("1.1.1.1", "8.8.8.8"),
    val estimatedInstallBytes: Long = 0L,
    /** default arch for this manifest ("aarch64") */
    val arch: String = "aarch64",
    val source: String = "builtin",
) {
    /**
     * 返回对应架构的 manifest 视图：
     *  - rootfs.variants[arch] 覆盖 url/sha256/sizeBytes（例如 x86_64 模拟器）
     *  - proot.variants[arch] 覆盖整个 proot 配置（aarch64 用 termux-deb，x86_64 用 proot-me 静态二进制）
     */
    fun forArch(targetArch: String): EnvManifest {
        val rv = rootfs.variants[targetArch]
        val newRootfs = if (rv != null) rootfs.copy(url = rv.url, sha256 = rv.sha256, sizeBytes = rv.sizeBytes, sha256Url = rv.sha256Url ?: rootfs.sha256Url, variants = emptyMap()) else rootfs
        val newProot = proot?.variants?.get(targetArch) ?: proot
        return copy(arch = targetArch, rootfs = newRootfs, proot = newProot)
    }
}

/** JSON 解析/校验（手写解析以便给出可读中文错误）。 */
object EnvManifestJson {
    fun parseText(text: String): EnvManifest = parse(Json.parseToJsonElement(text).jsonObject)

    fun parse(o: JsonObject): EnvManifest {
        val profileName = o["profile"]?.jsonPrimitive?.contentOrNull?.uppercase()
            ?: throw IllegalArgumentException("manifest 缺少 profile")
        val profile = EnvProfile.values().firstOrNull { it.name == profileName }
            ?: throw IllegalArgumentException("未知 profile：$profileName（应为 MINIMAL / STANDARD / FULL）")
        val rootfsObj = o["rootfs"] as? JsonObject ?: throw IllegalArgumentException("manifest 缺少 rootfs")
        val rootfs = parseRootfs(rootfsObj, null)
        val proot = (o["proot"] as? JsonObject)?.let { parseProot(it) }
        val toolsArr = o["tools"] as? JsonArray ?: JsonArray(emptyList())
        val tools = toolsArr.map { parseTool(it.jsonObject) }
        val mir = o["mirrors"] as? JsonObject
        val apkMirror = mir?.get("apk")?.jsonPrimitive?.contentOrNull
            ?: "https://dl-cdn.alpinelinux.org/alpine/v3.20/main"
        val community = mir?.get("community")?.jsonPrimitive?.contentOrNull ?: EnvMirrors.deriveCommunity(apkMirror)
        val dns = (o["dns"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: listOf("1.1.1.1", "8.8.8.8")
        val est = o["estimatedInstallBytes"]?.jsonPrimitive?.longOrNull ?: (profile.approxMb * 1024L * 1024L)
        val arch = o["arch"]?.jsonPrimitive?.contentOrNull ?: "aarch64"
        val m = EnvManifest(profile, rootfs, proot, tools, EnvMirrors(apkMirror, community), dns, est, arch)
        val errs = validate(m)
        if (errs.isNotEmpty()) throw IllegalArgumentException("manifest 校验失败：" + errs.joinToString("; "))
        return m
    }

    fun parseRootfs(o: JsonObject, base: RootfsSpec?): RootfsSpec {
        val variants = (o["variants"] as? JsonObject)?.mapNotNull { (k, v) ->
            val vo = v as? JsonObject ?: return@mapNotNull null
            val url = vo["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            k to RootfsVariant(
                url = url,
                sha256 = vo["sha256"]?.jsonPrimitive?.contentOrNull ?: "",
                sizeBytes = vo["sizeBytes"]?.jsonPrimitive?.longOrNull ?: 0L,
                sha256Url = vo["sha256Url"]?.jsonPrimitive?.contentOrNull,
            )
        }?.toMap() ?: base?.variants ?: emptyMap()
        return RootfsSpec(
            flavor = o["flavor"]?.jsonPrimitive?.contentOrNull ?: base?.flavor ?: "linux",
            url = o["url"]?.jsonPrimitive?.contentOrNull ?: base?.url ?: "",
            sha256 = o["sha256"]?.jsonPrimitive?.contentOrNull ?: base?.sha256 ?: "",
            sizeBytes = o["sizeBytes"]?.jsonPrimitive?.longOrNull ?: base?.sizeBytes ?: 0L,
            archiveName = o["archiveName"]?.jsonPrimitive?.contentOrNull ?: base?.archiveName ?: "rootfs.tar.gz",
            sha256Url = o["sha256Url"]?.jsonPrimitive?.contentOrNull ?: base?.sha256Url,
            variants = variants,
        )
    }

    fun parseProot(o: JsonObject): ProotSpec {
        val packages = (o["packages"] as? JsonArray)?.mapNotNull { el ->
            val po = el as? JsonObject ?: return@mapNotNull null
            val url = po["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            ProotPackage(
                url = url,
                sha256 = po["sha256"]?.jsonPrimitive?.contentOrNull ?: "",
                sizeBytes = po["sizeBytes"]?.jsonPrimitive?.longOrNull ?: 0L,
                name = po["name"]?.jsonPrimitive?.contentOrNull ?: url.substringAfterLast('/'),
            )
        } ?: emptyList()
        val variants = (o["variants"] as? JsonObject)?.mapNotNull { (k, v) ->
            val vo = v as? JsonObject ?: return@mapNotNull null
            k to parseProot(JsonObject(vo.filterKeys { it != "variants" }))
        }?.toMap() ?: emptyMap()
        return ProotSpec(
            executableName = o["executableName"]?.jsonPrimitive?.contentOrNull ?: "proot",
            install = o["install"]?.jsonPrimitive?.contentOrNull ?: "binary",
            url = o["url"]?.jsonPrimitive?.contentOrNull ?: "",
            sha256 = o["sha256"]?.jsonPrimitive?.contentOrNull ?: "",
            sizeBytes = o["sizeBytes"]?.jsonPrimitive?.longOrNull ?: 0L,
            sha256Url = o["sha256Url"]?.jsonPrimitive?.contentOrNull,
            packages = packages,
            prefix = o["prefix"]?.jsonPrimitive?.contentOrNull ?: "data/data/com.termux/files/usr",
            installDir = o["installDir"]?.jsonPrimitive?.contentOrNull ?: "proot-root",
            variants = variants,
        )
    }

    fun parseTool(o: JsonObject): EnvToolSpec = EnvToolSpec(
        id = o["id"]?.jsonPrimitive?.contentOrNull ?: throw IllegalArgumentException("tool 缺少 id"),
        required = o["required"]?.jsonPrimitive?.booleanOrNull ?: true,
        install = o["install"]?.jsonPrimitive?.contentOrNull ?: "apk",
        args = (o["args"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList(),
        verify = o["verify"]?.jsonPrimitive?.contentOrNull ?: "",
        expectedPrefix = o["expectedPrefix"]?.jsonPrimitive?.contentOrNull ?: "",
        sizeHintMb = o["sizeHintMb"]?.jsonPrimitive?.intOrNull ?: 0,
    )

    /** 返回问题列表（空 = 合法）。 */
    fun validate(m: EnvManifest): List<String> {
        val errs = ArrayList<String>()
        if (m.rootfs.url.isBlank()) errs += "rootfs.url 为空"
        if (m.rootfs.sha256.isBlank() && m.rootfs.sha256Url.isNullOrBlank()) errs += "rootfs 需要 sha256 或 sha256Url"
        if (m.rootfs.sizeBytes < 0) errs += "rootfs.sizeBytes 非法"
        val ids = HashSet<String>()
        for (t in m.tools) {
            if (t.id.isBlank()) errs += "工具 id 为空"
            if (!ids.add(t.id)) errs += "工具 id 重复：${t.id}"
            if (t.install != "apk") errs += "工具 ${t.id} 的 install 仅支持 apk（当前 ${t.install}）"
            if (t.args.isEmpty()) errs += "工具 ${t.id} 缺少 args"
            if (t.verify.isBlank()) errs += "工具 ${t.id} 缺少 verify 命令"
        }
        m.proot?.let { p ->
            if (p.executableName.isBlank() || p.executableName.contains('/')) errs += "proot.executableName 非法"
            if (p.isDeb) {
                if (p.packages.isEmpty()) errs += "proot termux-deb 模式缺少 packages"
                if (p.packages.any { it.sha256.isBlank() }) errs += "proot packages 需要 sha256"
            } else {
                if (p.url.isBlank()) errs += "proot.url 为空"
                if (p.sha256.isBlank() && p.sha256Url.isNullOrBlank()) errs += "proot 需要 sha256 或 sha256Url"
            }
        }
        if (m.mirrors.apk.isBlank()) errs += "mirrors.apk 为空"
        return errs
    }
}

/** manifest 解析结果 + 来源说明（内置 / 用户覆写 / 覆写失败回退）。 */
data class ManifestResolution(val manifest: EnvManifest, val source: String, val warning: String?)

/**
 * 内置 manifest 文本（core/.../env/ 内置资产）与解析：
 *  - builtin(profile) → 解析内置 JSON
 *  - resolve(profile, arch, overrideJson) → 若有用户覆写（env-override-<PROFILE>.json 内容）则优先用，解析失败回退内置并给出 warning
 */
object EnvManifests {

    val MINIMAL_JSON: String = """
{
  "profile": "MINIMAL",
  "arch": "aarch64",
  "estimatedInstallBytes": 157286400,
  "rootfs": {
    "flavor": "alpine-3.20",
    "url": "https://dl-cdn.alpinelinux.org/alpine/v3.20/releases/aarch64/alpine-minirootfs-3.20.3-aarch64.tar.gz",
    "sha256": "041fa34a81788242df9e78fa69b97ab45b8ec47ddbf88864755610414a7bf3de",
    "sizeBytes": 3947906,
    "archiveName": "rootfs.tar.gz",
    "variants": {
      "x86_64": {
        "url": "https://dl-cdn.alpinelinux.org/alpine/v3.20/releases/x86_64/alpine-minirootfs-3.20.3-x86_64.tar.gz",
        "sha256": "d4e6fd67dcf75e40c451560ac7265166c2b72a0f38ddc9aae756a7de3d1efa0c",
        "sizeBytes": 3490290
      }
    }
  },
  "proot": {
    "executableName": "proot",
    "install": "termux-deb",
    "prefix": "data/data/com.termux/files/usr",
    "installDir": "proot-root",
    "packages": [
      {"name": "proot_5.1.107.105_aarch64.deb", "url": "https://packages.termux.dev/apt/termux-main/pool/main/p/proot/proot_5.1.107.105_aarch64.deb", "sha256": "da329490a50b9708d3be17357013cb3cd1c20b84c1849b51d437cb19ea2b1439", "sizeBytes": 116476},
      {"name": "libandroid-shmem_0.7_aarch64.deb", "url": "https://packages.termux.dev/apt/termux-main/pool/main/liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb", "sha256": "0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6", "sizeBytes": 7216},
      {"name": "libtalloc_2.6.0_aarch64.deb", "url": "https://packages.termux.dev/apt/termux-main/pool/main/libt/libtalloc/libtalloc_2.6.0_aarch64.deb", "sha256": "9e1a28ccd53d96cf3f45ee51275f006f642cada4ee551dc38a1a96d4978d753d", "sizeBytes": 34444}
    ],
    "variants": {
      "x86_64": {
        "executableName": "proot",
        "install": "binary",
        "url": "https://github.com/proot-me/proot/releases/download/v5.5.0/proot",
        "sha256": "db185300a9daabbce86aca7632d8c7fdc4249f6f153171954013b70c5f491ec0",
        "sizeBytes": 1841504
      }
    }
  },
  "mirrors": {
    "apk": "https://dl-cdn.alpinelinux.org/alpine/v3.20/main",
    "community": "https://dl-cdn.alpinelinux.org/alpine/v3.20/community"
  },
  "dns": ["1.1.1.1", "8.8.8.8"],
  "tools": [
    {"id": "bash", "required": true, "install": "apk", "args": ["add", "--no-cache", "bash"], "verify": "bash --version", "expectedPrefix": "GNU bash"},
    {"id": "git", "required": true, "install": "apk", "args": ["add", "--no-cache", "git"], "verify": "git --version", "expectedPrefix": "git version"},
    {"id": "ripgrep", "required": true, "install": "apk", "args": ["add", "--no-cache", "ripgrep"], "verify": "rg --version", "expectedPrefix": "ripgrep"},
    {"id": "curl", "required": true, "install": "apk", "args": ["add", "--no-cache", "curl"], "verify": "curl --version", "expectedPrefix": "curl"}
  ]
}
""".trimIndent()

    val STANDARD_JSON: String = """
{
  "profile": "STANDARD",
  "arch": "aarch64",
  "estimatedInstallBytes": 471859200,
  "rootfs": {
    "flavor": "alpine-3.20",
    "url": "https://dl-cdn.alpinelinux.org/alpine/v3.20/releases/aarch64/alpine-minirootfs-3.20.3-aarch64.tar.gz",
    "sha256": "041fa34a81788242df9e78fa69b97ab45b8ec47ddbf88864755610414a7bf3de",
    "sizeBytes": 3947906,
    "archiveName": "rootfs.tar.gz",
    "variants": {
      "x86_64": {
        "url": "https://dl-cdn.alpinelinux.org/alpine/v3.20/releases/x86_64/alpine-minirootfs-3.20.3-x86_64.tar.gz",
        "sha256": "d4e6fd67dcf75e40c451560ac7265166c2b72a0f38ddc9aae756a7de3d1efa0c",
        "sizeBytes": 3490290
      }
    }
  },
  "proot": {
    "executableName": "proot",
    "install": "termux-deb",
    "prefix": "data/data/com.termux/files/usr",
    "installDir": "proot-root",
    "packages": [
      {"name": "proot_5.1.107.105_aarch64.deb", "url": "https://packages.termux.dev/apt/termux-main/pool/main/p/proot/proot_5.1.107.105_aarch64.deb", "sha256": "da329490a50b9708d3be17357013cb3cd1c20b84c1849b51d437cb19ea2b1439", "sizeBytes": 116476},
      {"name": "libandroid-shmem_0.7_aarch64.deb", "url": "https://packages.termux.dev/apt/termux-main/pool/main/liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb", "sha256": "0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6", "sizeBytes": 7216},
      {"name": "libtalloc_2.6.0_aarch64.deb", "url": "https://packages.termux.dev/apt/termux-main/pool/main/libt/libtalloc/libtalloc_2.6.0_aarch64.deb", "sha256": "9e1a28ccd53d96cf3f45ee51275f006f642cada4ee551dc38a1a96d4978d753d", "sizeBytes": 34444}
    ],
    "variants": {
      "x86_64": {
        "executableName": "proot",
        "install": "binary",
        "url": "https://github.com/proot-me/proot/releases/download/v5.5.0/proot",
        "sha256": "db185300a9daabbce86aca7632d8c7fdc4249f6f153171954013b70c5f491ec0",
        "sizeBytes": 1841504
      }
    }
  },
  "mirrors": {
    "apk": "https://dl-cdn.alpinelinux.org/alpine/v3.20/main",
    "community": "https://dl-cdn.alpinelinux.org/alpine/v3.20/community"
  },
  "dns": ["1.1.1.1", "8.8.8.8"],
  "tools": [
    {"id": "bash", "required": true, "install": "apk", "args": ["add", "--no-cache", "bash"], "verify": "bash --version", "expectedPrefix": "GNU bash"},
    {"id": "git", "required": true, "install": "apk", "args": ["add", "--no-cache", "git"], "verify": "git --version", "expectedPrefix": "git version"},
    {"id": "ripgrep", "required": true, "install": "apk", "args": ["add", "--no-cache", "ripgrep"], "verify": "rg --version", "expectedPrefix": "ripgrep"},
    {"id": "curl", "required": true, "install": "apk", "args": ["add", "--no-cache", "curl"], "verify": "curl --version", "expectedPrefix": "curl"},
    {"id": "python3", "required": true, "install": "apk", "args": ["add", "--no-cache", "python3"], "verify": "python3 --version", "expectedPrefix": "Python 3."},
    {"id": "pip", "required": true, "install": "apk", "args": ["add", "--no-cache", "py3-pip"], "verify": "pip3 --version", "expectedPrefix": "pip"},
    {"id": "node", "required": true, "install": "apk", "args": ["add", "--no-cache", "nodejs"], "verify": "node --version", "expectedPrefix": "v"},
    {"id": "npm", "required": true, "install": "apk", "args": ["add", "--no-cache", "npm"], "verify": "npm --version", "expectedPrefix": ""}
  ]
}
""".trimIndent()

    val FULL_JSON: String = """
{
  "profile": "FULL",
  "arch": "aarch64",
  "estimatedInstallBytes": 943718400,
  "rootfs": {
    "flavor": "alpine-3.20",
    "url": "https://dl-cdn.alpinelinux.org/alpine/v3.20/releases/aarch64/alpine-minirootfs-3.20.3-aarch64.tar.gz",
    "sha256": "041fa34a81788242df9e78fa69b97ab45b8ec47ddbf88864755610414a7bf3de",
    "sizeBytes": 3947906,
    "archiveName": "rootfs.tar.gz",
    "variants": {
      "x86_64": {
        "url": "https://dl-cdn.alpinelinux.org/alpine/v3.20/releases/x86_64/alpine-minirootfs-3.20.3-x86_64.tar.gz",
        "sha256": "d4e6fd67dcf75e40c451560ac7265166c2b72a0f38ddc9aae756a7de3d1efa0c",
        "sizeBytes": 3490290
      }
    }
  },
  "proot": {
    "executableName": "proot",
    "install": "termux-deb",
    "prefix": "data/data/com.termux/files/usr",
    "installDir": "proot-root",
    "packages": [
      {"name": "proot_5.1.107.105_aarch64.deb", "url": "https://packages.termux.dev/apt/termux-main/pool/main/p/proot/proot_5.1.107.105_aarch64.deb", "sha256": "da329490a50b9708d3be17357013cb3cd1c20b84c1849b51d437cb19ea2b1439", "sizeBytes": 116476},
      {"name": "libandroid-shmem_0.7_aarch64.deb", "url": "https://packages.termux.dev/apt/termux-main/pool/main/liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb", "sha256": "0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6", "sizeBytes": 7216},
      {"name": "libtalloc_2.6.0_aarch64.deb", "url": "https://packages.termux.dev/apt/termux-main/pool/main/libt/libtalloc/libtalloc_2.6.0_aarch64.deb", "sha256": "9e1a28ccd53d96cf3f45ee51275f006f642cada4ee551dc38a1a96d4978d753d", "sizeBytes": 34444}
    ],
    "variants": {
      "x86_64": {
        "executableName": "proot",
        "install": "binary",
        "url": "https://github.com/proot-me/proot/releases/download/v5.5.0/proot",
        "sha256": "db185300a9daabbce86aca7632d8c7fdc4249f6f153171954013b70c5f491ec0",
        "sizeBytes": 1841504
      }
    }
  },
  "mirrors": {
    "apk": "https://dl-cdn.alpinelinux.org/alpine/v3.20/main",
    "community": "https://dl-cdn.alpinelinux.org/alpine/v3.20/community"
  },
  "dns": ["1.1.1.1", "8.8.8.8"],
  "tools": [
    {"id": "bash", "required": true, "install": "apk", "args": ["add", "--no-cache", "bash"], "verify": "bash --version", "expectedPrefix": "GNU bash"},
    {"id": "git", "required": true, "install": "apk", "args": ["add", "--no-cache", "git"], "verify": "git --version", "expectedPrefix": "git version"},
    {"id": "ripgrep", "required": true, "install": "apk", "args": ["add", "--no-cache", "ripgrep"], "verify": "rg --version", "expectedPrefix": "ripgrep"},
    {"id": "curl", "required": true, "install": "apk", "args": ["add", "--no-cache", "curl"], "verify": "curl --version", "expectedPrefix": "curl"},
    {"id": "python3", "required": true, "install": "apk", "args": ["add", "--no-cache", "python3"], "verify": "python3 --version", "expectedPrefix": "Python 3."},
    {"id": "pip", "required": true, "install": "apk", "args": ["add", "--no-cache", "py3-pip"], "verify": "pip3 --version", "expectedPrefix": "pip"},
    {"id": "node", "required": true, "install": "apk", "args": ["add", "--no-cache", "nodejs"], "verify": "node --version", "expectedPrefix": "v"},
    {"id": "npm", "required": true, "install": "apk", "args": ["add", "--no-cache", "npm"], "verify": "npm --version", "expectedPrefix": ""},
    {"id": "gcc", "required": true, "install": "apk", "args": ["add", "--no-cache", "gcc"], "verify": "gcc --version", "expectedPrefix": "gcc"},
    {"id": "make", "required": true, "install": "apk", "args": ["add", "--no-cache", "make"], "verify": "make --version", "expectedPrefix": "GNU Make"},
    {"id": "cmake", "required": true, "install": "apk", "args": ["add", "--no-cache", "cmake"], "verify": "cmake --version", "expectedPrefix": "cmake version"},
    {"id": "sqlite3", "required": true, "install": "apk", "args": ["add", "--no-cache", "sqlite"], "verify": "sqlite3 --version", "expectedPrefix": ""},
    {"id": "jq", "required": true, "install": "apk", "args": ["add", "--no-cache", "jq"], "verify": "jq --version", "expectedPrefix": "jq-"},
    {"id": "openssl", "required": true, "install": "apk", "args": ["add", "--no-cache", "openssl"], "verify": "openssl version", "expectedPrefix": "OpenSSL"},
    {"id": "tar", "required": true, "install": "apk", "args": ["add", "--no-cache", "tar"], "verify": "tar --version", "expectedPrefix": "tar"},
    {"id": "gzip", "required": true, "install": "apk", "args": ["add", "--no-cache", "gzip"], "verify": "gzip --version", "expectedPrefix": "gzip"}
  ]
}
""".trimIndent()

    fun builtinJson(profile: EnvProfile): String = when (profile) {
        EnvProfile.MINIMAL -> MINIMAL_JSON
        EnvProfile.STANDARD -> STANDARD_JSON
        EnvProfile.FULL -> FULL_JSON
    }

    fun builtin(profile: EnvProfile): EnvManifest = EnvManifestJson.parseText(builtinJson(profile)).copy(source = "builtin")

    /**
     * 解析最终 manifest：
     *  - overrideJson 非空（用户 env-override-<PROFILE>.json / 自定义 URL 内容）→ 优先解析；
     *    解析失败或 profile 不匹配 → 回退内置并给出 warning（不静默）
     *  - 返回前按 arch 展开 variants
     */
    fun resolve(profile: EnvProfile, arch: String = "aarch64", overrideJson: String? = null): ManifestResolution {
        if (overrideJson.isNullOrBlank()) {
            return ManifestResolution(builtin(profile).forArch(arch), "builtin", null)
        }
        return try {
            val parsed = EnvManifestJson.parseText(overrideJson)
            if (parsed.profile != profile) {
                ManifestResolution(builtin(profile).forArch(arch), "builtin",
                    "覆写 manifest 的 profile=${parsed.profile.name} 与请求的 ${profile.name} 不一致，已回退内置")
            } else {
                ManifestResolution(parsed.copy(source = "override").forArch(arch), "override", null)
            }
        } catch (e: Exception) {
            ManifestResolution(builtin(profile).forArch(arch), "builtin", "覆写 manifest 无效（${e.message ?: "解析失败"}），已回退内置")
        }
    }
}
