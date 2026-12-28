package com.sukisu.hui.data.kernel

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.system.Os
import java.io.File
import java.security.MessageDigest

/**
 * APK 内置的内核模块（LKM）。
 *
 * assets/kernel/ 下是 CI 按 KMI 编出来的 kernelsu.ko，
 * 命名形如 `android14-6.1_arm64_kernelsu.ko`。
 *
 * 列出、精确匹配并校验 APK 内置模块。能否加载仍由目标设备决定。
 */
object BundledKernels {

    private const val ASSET_DIR = "kernel"
    private const val CACHE_DIR = "bundled-kernel"
    private const val MAX_MODULE_BYTES = 16 * 1024 * 1024

    data class Entry(
        val assetPath: String,
        val kmi: String,
        val androidSegment: String,
        val kernelSegment: String,
        val arch: String,
        val sizeBytes: Long,
    )

    private val abiSegment: String
        get() = when {
            Build.SUPPORTED_ABIS.contains("arm64-v8a") -> "arm64"
            Build.SUPPORTED_ABIS.contains("x86_64") -> "x86_64"
            Build.SUPPORTED_ABIS.contains("armeabi-v7a") -> "arm"
            Build.SUPPORTED_ABIS.contains("x86") -> "x86"
            else -> ""
        }

    /** assets 里所有内置模块。 */
    fun list(context: Context): List<Entry> = runCatching {
        val names = context.assets.list(ASSET_DIR) ?: return emptyList()
        names.filter { it.endsWith(".ko", ignoreCase = true) }
            .mapNotNull { name -> parse(context, name) }
            .sortedBy { it.kmi }
    }.getOrDefault(emptyList())

    private fun parse(context: Context, name: String): Entry? {
        // android14-6.1_arm64_kernelsu.ko
        val base = name.removeSuffix(".ko")
        val parts = base.split('_')
        if (parts.size < 2) return null
        val kmi = parts[0]
        val arch = parts[1]
        val dash = kmi.indexOf('-')
        if (dash <= 0) return null
        val size = runCatching {
            context.assets.open("$ASSET_DIR/$name").use { it.available().toLong() }
        }.getOrDefault(0L)
        return Entry(
            assetPath = "$ASSET_DIR/$name",
            kmi = kmi,
            androidSegment = kmi.substring(0, dash),
            kernelSegment = kmi.substring(dash + 1),
            arch = arch,
            sizeBytes = size,
        )
    }

    /** 本机内核主次版本，例如 "6.1"、"6.12"。读不到时返回空串。 */
    fun runningKernelVersion(): String = runCatching {
        val release = System.getProperty("os.version").orEmpty()
        val m = Regex("^\\d+\\.\\d+").find(release)
        m?.value.orEmpty()
    }.getOrDefault("")

    fun runningKmi(): String = runCatching { kmiFromRelease(Os.uname().release) }.getOrDefault("")

    internal fun kmiFromRelease(release: String): String {
        val fields = Regex("""^(\d+\.\d+)(?:\.\d+)?-(android\d+)(?:-|$)""")
            .find(release)?.groupValues ?: return ""
        return "${fields[2]}-${fields[1]}"
    }

    fun match(context: Context): Entry? = matchExact(context, runningKmi())

    fun matchExact(context: Context, kmi: String): Entry? =
        list(context).firstOrNull { it.kmi == kmi && trustedAsset(context, it) != null }

    fun isTrustedExtractedModule(context: Context, uri: Uri): Boolean =
        trustedExtractedEntry(context, uri) != null

    fun isCompatibleExtractedModule(context: Context, uri: Uri, kmi: String): Boolean =
        trustedExtractedEntry(context, uri)?.kmi == kmi

    fun trustedExtractedEntry(context: Context, uri: Uri): Entry? = runCatching {
        if (uri.scheme != "file") return null
        val file = File(uri.path ?: return null).canonicalFile
        val cache = File(context.cacheDir, CACHE_DIR).canonicalFile
        if (file.parentFile != cache || !file.isFile || file.length() !in 1L..MAX_MODULE_BYTES.toLong()) return null
        val entry = list(context).firstOrNull { it.assetPath == "$ASSET_DIR/${file.name}" } ?: return null
        val asset = trustedAsset(context, entry) ?: return null
        entry.takeIf { asset.contentEquals(file.readBytes()) }
    }.getOrNull()

    private fun trustedAsset(context: Context, entry: Entry): ByteArray? = runCatching {
        if (entry.arch != abiSegment || entry.sizeBytes !in 1L..MAX_MODULE_BYTES.toLong()) return null
        val packageName = context.packageName
        val signer = currentSigner(context) ?: return null
        val certHash = MessageDigest.getInstance("SHA-256").digest(signer).joinToString("") { "%02x".format(it) }
        val bytes = context.assets.open(entry.assetPath).use { it.readBytes() }
        if (bytes.size < 20 || bytes[0] != 0x7f.toByte() || bytes.decodeToString(1, 4) != "ELF") return null
        val text = bytes.toString(Charsets.ISO_8859_1)
        bytes.takeIf { text.contains("$packageName\u0000") && text.contains("$certHash\u0000") }
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun currentSigner(context: Context): ByteArray? {
        val packages = context.packageManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo?.apkContentsSigners?.singleOrNull()?.toByteArray()
        } else {
            packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                .signatures?.singleOrNull()?.toByteArray()
        }
    }

    /** 把内置模块释放到 cacheDir，返回可直接交给安装流程的文件。 */
    fun extract(context: Context, entry: Entry): File? = runCatching {
        val currentEntry = list(context).firstOrNull { it == entry } ?: return null
        val bytes = trustedAsset(context, currentEntry) ?: return null
        val dir = File(context.cacheDir, CACHE_DIR)
        if (!dir.isDirectory && !dir.mkdirs()) return null
        val out = File(dir, entry.assetPath.substringAfterLast('/'))
        out.writeBytes(bytes)
        // 内核模块必须以 644 落在可读路径上，安装器会用 su 去 insmod / 刷入
        out.setReadable(true, false)
        out
    }.getOrNull()
}
