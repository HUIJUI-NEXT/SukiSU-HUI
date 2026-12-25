package com.hui.agent.xiaoli

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 小栎 API（sub2api 系）HTTP 客户端。
 *
 * 接口与 D:\DSH\eta 的 Eta 内置版一致：
 * ```
 * POST /api/v1/auth/login   {email,password} -> {access_token, refresh_token, user}
 * GET  /api/v1/auth/me      Bearer <token>    -> {balance, frozen_balance, total_recharged, email}
 * GET  /api/v1/keys         Bearer <token>    -> {data:{items:[{key,name,group}]}}
 * GET  /api/v1/groups/available Bearer <token> -> [{id,name,platform,rate_multiplier}]
 * GET  /v1/models           Bearer sk-xxx     -> {data:[{id}]}
 * ```
 */
object XiaoliClient {
    const val HOST = "https://www.xiaoyue.homes"
    const val BASE_URL = "$HOST/v1"
    const val PATH_REGISTER = "/register"
    const val PATH_RECHARGE = "/purchase"

    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    data class Reply(val status: Int, val body: String, val error: String? = null) {
        val ok: Boolean get() = error == null && status in 200..299
        fun json(): JSONObject? = runCatching { JSONObject(body) }.getOrNull()
        fun message(): String {
            error?.let { return it }
            val obj = json() ?: return body.take(200).ifBlank { "HTTP $status" }
            for (key in listOf("message", "reason", "code", "error")) {
                val v = obj.optString(key, "")
                if (v.isNotBlank()) return v
            }
            return "HTTP $status"
        }
    }

    data class Account(
        val email: String,
        val balance: String,
        val frozenBalance: String,
        val totalRecharged: String,
    )

    data class ApiKey(
        val key: String,
        val name: String,
        val groupName: String,
        val groupId: Long = -1L,
    )

    data class Group(
        val id: Long,
        val name: String,
        val platform: String,
        val rateMultiplier: String,
    ) {
        val label: String
            get() = buildString {
                append(name)
                if (platform.isNotBlank()) append(" · ").append(platform)
                if (rateMultiplier.isNotBlank() && rateMultiplier != "1") append(" · ×").append(rateMultiplier)
            }
    }

    data class Session(val accessToken: String, val refreshToken: String, val account: Account?)

    suspend fun login(base: String, email: String, password: String): Reply =
        post(base, "/api/v1/auth/login", JSONObject().put("email", email).put("password", password))

    fun sessionFrom(reply: Reply): Session? {
        val obj = reply.json() ?: return null
        val data = obj.optJSONObject("data")
        val access = obj.optString("access_token", "").ifBlank { data?.optString("access_token", "").orEmpty() }
        if (access.isBlank()) return null
        val refresh = obj.optString("refresh_token", "").ifBlank { data?.optString("refresh_token", "").orEmpty() }
        return Session(access, refresh, accountFrom(obj))
    }

    private fun accountFrom(obj: JSONObject): Account? {
        val user = obj.optJSONObject("user") ?: obj.optJSONObject("data")?.optJSONObject("user") ?: return null
        return Account(
            email = user.optString("email", ""),
            balance = user.optString("balance", "0"),
            frozenBalance = user.optString("frozen_balance", "0"),
            totalRecharged = user.optString("total_recharged", "0"),
        )
    }

    suspend fun me(base: String, token: String): Reply = get(base, "/api/v1/auth/me", token)

    fun accountOf(reply: Reply): Account? {
        val obj = reply.json() ?: return null
        val t = obj.optJSONObject("data") ?: obj
        return Account(
            email = t.optString("email", ""),
            balance = t.optString("balance", "0"),
            frozenBalance = t.optString("frozen_balance", "0"),
            totalRecharged = t.optString("total_recharged", "0"),
        )
    }

    suspend fun keys(base: String, token: String): Reply = get(base, "/api/v1/keys", token)

    fun apiKeysOf(reply: Reply): List<ApiKey> {
        val obj = reply.json() ?: return emptyList()
        val items = obj.optJSONObject("data")?.optJSONArray("items")
            ?: obj.optJSONArray("items")
            ?: obj.optJSONArray("data")
            ?: JSONArray()
        val out = ArrayList<ApiKey>(items.length())
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val key = item.optString("key", "").ifBlank { item.optString("api_key", "") }
            if (key.isBlank()) continue
            val group = item.optJSONObject("group")
            out += ApiKey(
                key = key,
                name = item.optString("name", "").ifBlank { "key-${i + 1}" },
                groupName = group?.optString("name", "").orEmpty(),
                groupId = group?.optLong("id", -1L) ?: -1L,
            )
        }
        return out
    }

    suspend fun groups(base: String, token: String): Reply = get(base, "/api/v1/groups/available", token)

    fun groupsOf(reply: Reply): List<Group> {
        val root = reply.json() ?: return emptyList()
        val arr = root.optJSONArray("data")
            ?: root.optJSONArray("items")
            ?: root.optJSONArray("groups")
            ?: root.optJSONObject("data")?.optJSONArray("items")
            ?: return emptyList()
        val out = ArrayList<Group>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optLong("id", -1L)
            if (id < 0) continue
            out += Group(
                id = id,
                name = o.optString("name", "").ifBlank { "分组 $id" },
                platform = o.optString("platform", ""),
                rateMultiplier = o.optString("rate_multiplier", ""),
            )
        }
        return out
    }

    suspend fun models(apiBase: String, apiKey: String): Reply =
        get(openAiBase(apiBase), "/models", apiKey)

    /** 指定分组下新建一把 Key（站点返回明文 key / api_key）。 */
    suspend fun createKey(base: String, token: String, name: String, groupId: Long): Reply = withContext(Dispatchers.IO) {
        execute(
            Request.Builder()
                .url(siteBase(base) + "/api/v1/keys")
                .post(JSONObject().put("name", name).put("group_id", groupId).toString().toRequestBody(JSON_TYPE))
                .header("Accept", "application/json")
                .header("Authorization", "Bearer $token"),
        )
    }

    fun createdKeyOf(reply: Reply): String? {
        val root = reply.json() ?: return null
        val target = root.optJSONObject("data") ?: root
        return target.optString("key", "").ifBlank { target.optString("api_key", "") }.takeIf { it.isNotBlank() }
    }

    fun modelIdsOf(reply: Reply): List<String> {
        val obj = reply.json() ?: return emptyList()
        val arr = obj.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val id = arr.optJSONObject(i)?.optString("id", "").orEmpty()
            if (id.isNotBlank()) out += id
        }
        return out
    }

    fun siteBase(base: String): String {
        val trimmed = base.trim().trimEnd('/')
        return if (trimmed.endsWith("/v1")) trimmed.dropLast(3).trimEnd('/') else trimmed
    }

    fun openAiBase(base: String): String = siteBase(base) + "/v1"

    private suspend fun post(base: String, path: String, body: JSONObject): Reply = withContext(Dispatchers.IO) {
        execute(Request.Builder().url(siteBase(base) + path).post(body.toString().toRequestBody(JSON_TYPE)).header("Accept", "application/json"))
    }

    private suspend fun get(base: String, path: String, bearer: String): Reply = withContext(Dispatchers.IO) {
        execute(Request.Builder().url(base.trimEnd('/') + path).get().header("Accept", "application/json").header("Authorization", "Bearer $bearer"))
    }

    private fun execute(builder: Request.Builder): Reply {
        return try {
            client.newCall(builder.build()).execute().use { r ->
                Reply(r.code, r.body?.string() ?: "")
            }
        } catch (e: Exception) {
            Reply(0, "", e.message ?: e.javaClass.simpleName)
        }
    }
}
