package com.sukisu.hui.ai

import android.util.Base64

/**
 * Decodes the build-injected key.
 *
 * The build step XORs the key against a fixed salt and Base64-encodes the result,
 * so `strings classes.dex` never shows an `sk-…` literal. The salt lives here in
 * source, which means this is obfuscation rather than secret storage: anyone who
 * reads this file can reverse it. It exists to keep the key out of logs, crash
 * dumps and casual dumps of the APK, not to defeat a determined analyst.
 */
internal object AiKeyBox {

    private const val SALT = "hui.ai.v1"

    fun decode(encoded: String): String {
        if (encoded.isBlank()) return ""
        return runCatching {
            val raw = Base64.decode(encoded, Base64.NO_WRAP)
            val salt = SALT.toByteArray(Charsets.UTF_8)
            val plain = ByteArray(raw.size) { index ->
                (raw[index].toInt() xor salt[index % salt.size].toInt()).toByte()
            }
            String(plain, Charsets.UTF_8)
        }.getOrDefault("")
    }
}
