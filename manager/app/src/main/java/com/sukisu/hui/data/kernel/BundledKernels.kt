package com.sukisu.hui.data.kernel

import android.content.Context
import android.os.Build
import java.io.File

/**
 * APK 内置的内核模块（LKM）。
 *
 * assets/kernel/ 下是 CI 按 8 个 KMI × 2 架构编出来的 kernelsu.ko，
 * 命名形如 `android14-6.1_arm64_kernelsu.ko`。
 *
 * 这里只负责三件事：列出、按当前设备匹配、释放到 cacheDir 交给安装流程。
 * 是否可加载、加载后能否拿到 root，仍由内核侧决定，本类不做任何保证。
 */
object BundledKernels {

    private const val ASSET_DIR = "kernel"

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
            else -> "arm64"
        }

    /** 当前进程所在架构下，assets 里所有内置模块。 */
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

    private fun androidSegment(): String = when {
        Build.VERSION.SDK_INT >= 37 -> "android17"
        Build.VERSION.SDK_INT >= 36 -> "android16"
        Build.VERSION.SDK_INT >= 35 -> "android15"
        Build.VERSION.SDK_INT >= 34 -> "android14"
        Build.VERSION.SDK_INT >= 33 -> "android13"
        Build.VERSION.SDK_INT >= 31 -> "android12"
        else -> ""
    }

    /**
     * 匹配本机：先按 Android 版本 + 内核主次版本精确命中；
     * 命中不了但内核主次版本一致的，退一步取同内核的最近一档。
     */
    fun match(context: Context): Entry? {
        val all = list(context).filter { it.arch == abiSegment }
        if (all.isEmpty()) return null
        val android = androidSegment()
        val kernel = runningKernelVersion()

        all.firstOrNull { it.androidSegment == android && it.kernelSegment == kernel }?.let { return it }
        if (kernel.isNotEmpty()) {
            all.firstOrNull { it.kernelSegment == kernel }?.let { return it }
        }
        return null
    }

    /** 把内置模块释放到 cacheDir，返回可直接交给安装流程的文件。 */
    fun extract(context: Context, entry: Entry): File? = runCatching {
        val dir = File(context.cacheDir, "bundled-kernel")
        if (!dir.isDirectory && !dir.mkdirs()) return null
        val out = File(dir, entry.assetPath.substringAfterLast('/'))
        context.assets.open(entry.assetPath).use { input ->
            out.outputStream().use { output -> input.copyTo(output) }
        }
        // 内核模块必须以 644 落在可读路径上，安装器会用 su 去 insmod / 刷入
        out.setReadable(true, false)
        out
    }.getOrNull()
}
