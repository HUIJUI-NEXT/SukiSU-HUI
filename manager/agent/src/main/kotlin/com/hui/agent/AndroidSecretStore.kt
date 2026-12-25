package com.hui.agent

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.hui.agent.core.storage.InMemorySecretStore
import com.hui.agent.core.storage.SecretStore

/**
 * Android Keystore-backed secret storage.
 * If MasterKey / EncryptedSharedPreferences initialization fails we fall back to an in-memory
 * store, expose initError, and allow the UI to call retryInit() (Settings → 重试初始化).
 */
class AndroidSecretStore(private val context: Context) : SecretStore {
    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var error: String? = null

    /** Null when Keystore encryption is healthy; non-null readable reason when degraded. */
    val initError: String? get() = error
    val degraded: Boolean get() = error != null

    private val fallback = InMemorySecretStore()

    init { initEncrypted() }

    private fun initEncrypted() {
        try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            prefs = EncryptedSharedPreferences.create(
                context,
                "hui_secrets",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
            error = null
        } catch (e: Exception) {
            prefs = null
            error = "Keystore 加密存储不可用（${e.javaClass.simpleName}: ${e.message ?: "unknown"}），API Key 仅保存在本次进程内存中"
        }
    }

    /** Re-attempt initialization. Returns null on success, or the readable error still present. */
    fun retryInit(): String? {
        initEncrypted()
        val p = prefs
        if (p != null) {
            // migrate any keys stored in the in-memory fallback while degraded
            for (alias in fallback.aliases()) p.edit().putString(alias, fallback.get(alias)).apply()
        }
        return error
    }

    override fun get(alias: String): String? = prefs?.getString(alias, null) ?: fallback.get(alias)
    override fun put(alias: String, value: String) {
        val p = prefs
        if (p != null) p.edit().putString(alias, value).apply() else fallback.put(alias, value)
    }
    override fun remove(alias: String) {
        prefs?.edit()?.remove(alias)?.apply()
        fallback.remove(alias)
    }
}
