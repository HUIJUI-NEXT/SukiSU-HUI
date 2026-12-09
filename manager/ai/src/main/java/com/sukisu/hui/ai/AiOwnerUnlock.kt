package com.sukisu.hui.ai

import android.content.Context
import android.util.Base64
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * Owner unlock.
 *
 * A keycode is an RSA signature over a fixed message. The APK ships only the public
 * key, so:
 *
 *  - the keycode itself is never in the package, and neither is the private key;
 *  - nobody can mint a valid keycode without the private key, which stays off-device;
 *  - the check is local and offline: no server, no phone-home, no quota.
 *
 * What it unlocks is transparency, not extra power: the owner may see the model name
 * and the key in settings, and H123 will answer questions about itself instead of
 * deflecting. Destructive actions still go through the same confirmation, because an
 * unlock must not turn a stray tool call into an unreviewed shell command.
 */
internal object AiOwnerUnlock {

    /** Message that was signed to produce the keycode. Changing it invalidates all keycodes. */
    private const val MESSAGE = "hui-ai-unlock-v1"

    /** Public half of the owner's key pair. The private half is not in this project. */
    private const val PUBLIC_KEY_PEM = """
-----BEGIN PUBLIC KEY-----
MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAhQvZBz2TIfDHwW7KcyEA
XnOSBSnpTnHE9dyEFq/6CSjV/OgpH6DOY5u0EJ0PeBgJM6+8qj+QyHNR4owdvy9f
Mo5gFa7wtG8VIhVb7a9MFyjOsr+CKB1v8wBsc+xPcC3Lk9CpkU7VGWiPgc0z/uMS
L1YnZy+H4qAZsAEdm2Z6ifyPEXZBdtjSTM47xgOChT8RyPDk1863NSM6E+HYZzgv
H2N9N6RM5g4oVGqZDoZwH1yb+9DwOXqtBxs8gXkm1nGr+PAUxqStpG9v+CAALB/X
YnCTx9erkfRlxU7nhoNhFtkTnRTejcG1brRrWYAGkLhau51G/uAafAbIc7j4QHIc
dwIDAQAB
-----END PUBLIC KEY-----
"""

    private const val PREFS = "ai_owner"
    private const val KEY_UNLOCKED = "unlocked"

    /** True when the stored keycode still verifies. Re-checked on every read. */
    fun isUnlocked(context: Context): Boolean {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_UNLOCKED, null) ?: return false
        return verify(stored)
    }

    /**
     * Validates and persists a keycode. Returns a short reason on failure so the UI
     * can distinguish "wrong keycode" from "corrupted input".
     */
    fun unlock(context: Context, raw: String): Result<Unit> {
        val cleaned = raw.filterNot { it.isWhitespace() }
        if (cleaned.isEmpty()) return Result.failure(IllegalArgumentException("卡密为空"))
        if (!verify(cleaned)) return Result.failure(IllegalArgumentException("卡密无效"))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_UNLOCKED, cleaned)
            .apply()
        return Result.success(Unit)
    }

    fun lock(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_UNLOCKED)
            .apply()
    }

    private fun verify(keycode: String): Boolean = runCatching {
        val signatureBytes = Base64.decode(keycode, Base64.DEFAULT)
        val keyBytes = PUBLIC_KEY_PEM
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace("\n", "")
            .trim()
        val spec = X509EncodedKeySpec(Base64.decode(keyBytes, Base64.DEFAULT))
        val key = KeyFactory.getInstance("RSA").generatePublic(spec)
        val verifier = Signature.getInstance("SHA256withRSA")
        verifier.initVerify(key)
        verifier.update(MESSAGE.toByteArray(Charsets.UTF_8))
        verifier.verify(signatureBytes)
    }.getOrDefault(false)
}
