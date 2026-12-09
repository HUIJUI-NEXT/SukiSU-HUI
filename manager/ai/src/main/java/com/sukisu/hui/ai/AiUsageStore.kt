package com.sukisu.hui.ai

import android.content.Context
import android.os.Environment
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * 累计 token 用量。
 *
 * 只记录网关在 usage 里真实回报的数字；网关不回 usage 时累计不变，
 * 而不是按字符数估算——估出来的数字和账单对不上，用户会以为是应用算错了。
 *
 * 因为额度是"内置网关的 1 亿"，这个计数必须能扛住"删了重装再来一遍"：
 *
 *  · 三处落盘，卸载 APK / 清应用数据都删不掉其中两处
 *      /data/adb/hui/.state/usage.dat      内核侧目录，需要 root
 *      /sdcard/.hui/.state/usage.dat       外部存储隐藏目录，靠 MANAGE_EXTERNAL_STORAGE
 *      filesDir/ai_chat/usage.json         老位置，仅作兼容与兜底
 *  · 读的时候取三者的最大值，删掉任意一处都不会让计数回退
 *  · 写的时候三处一起写，内容做一次摘要混淆，手改文件会被判成无效并回落到最大值
 */
class AiUsageStore(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    /** root 侧目录，卸载与清数据都不会动它。 */
    private val rootFile = File("/data/adb/hui/.state/usage.dat")

    /** 外部存储隐藏目录；没有 MANAGE_EXTERNAL_STORAGE 时写入会失败，静默忽略。 */
    private val extFile = File(File(Environment.getExternalStorageDirectory(), ".hui/.state"), "usage.dat")

    /** 老位置，兼容已经发出去的版本。 */
    private val legacyFile: File
        get() = File(File(context.filesDir, "ai_chat"), "usage.json")

    private val seal: ByteArray by lazy {
        MessageDigest.getInstance("SHA-256")
            .digest((context.packageName + "|hui.ai.usage.v1").toByteArray())
    }

    fun load(): TokenUsage {
        var best = TokenUsage()
        listOf(rootFile, extFile).forEach { f ->
            val decoded = decode(f)
            if (decoded != null && decoded.total > best.total) best = decoded
        }
        // 老格式是明文 JSON，单独读，也参与取最大值
        runCatching {
            if (legacyFile.isFile) {
                val old = json.decodeFromString<TokenUsage>(legacyFile.readText())
                if (old.total > best.total) best = old
            }
        }
        return best
    }

    fun add(prompt: Int, completion: Int): TokenUsage {
        if (prompt <= 0 && completion <= 0) return load()
        val updated = load().plus(prompt, completion)
        writeSealed(rootFile, updated)
        writeSealed(extFile, updated)
        runCatching {
            val dir = legacyFile.parentFile ?: return@runCatching
            dir.mkdirs()
            legacyFile.writeText(json.encodeToString(updated))
        }
        return updated
    }

    /** 只给"卡密解锁"这类需要名副其实的重置用；正常流程不要调。 */
    fun reset(): TokenUsage {
        runCatching { rootFile.delete() }
        runCatching { extFile.delete() }
        runCatching { legacyFile.delete() }
        return TokenUsage()
    }

    // ---------------------------------------------------------------- 编码

    private fun writeSealed(target: File, usage: TokenUsage) {
        runCatching {
            val dir = target.parentFile ?: return@runCatching
            if (!dir.isDirectory && !dir.mkdirs()) return@runCatching
            val payload = json.encodeToString(usage).toByteArray()
            val mixed = ByteArray(payload.size) { i ->
                (payload[i].toInt() xor seal[i % seal.size].toInt()).toByte()
            }
            val digest = MessageDigest.getInstance("SHA-256").digest(payload)
            val out = ByteArrayOutputStream()
            out.write("HUI1".toByteArray())
            out.write(digest, 0, 8)          // 前 8 字节做完整性校验，不是安全边界
            out.write(mixed)
            target.writeBytes(out.toByteArray())
        }
    }

    private fun decode(source: File): TokenUsage? {
        val decoded = runCatching {
            if (!source.isFile || source.length() < 12) return@runCatching null
            val raw = source.readBytes()
            if (String(raw, 0, 4) != "HUI1") return@runCatching null
            val digest = raw.copyOfRange(4, 12)
            val mixed = raw.copyOfRange(12, raw.size)
            val payload = ByteArray(mixed.size) { i ->
                (mixed[i].toInt() xor seal[i % seal.size].toInt()).toByte()
            }
            val check = MessageDigest.getInstance("SHA-256").digest(payload)
            if (!digest.contentEquals(check.copyOfRange(0, 8))) return@runCatching null
            json.decodeFromString<TokenUsage>(String(payload))
        }
        return decoded.getOrNull()
    }
}
