package com.sukisu.hui.data.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 管理器的更新检查。
 *
 * 两条来源：
 *  - 稳定版：GitHub Releases 的 latest（tag + 安装包）
 *  - CI 版：Actions 上 main 分支最近一次成功的构建（commit + artifacts 页）
 *
 * 只做只读的 GET，不携带任何凭据；GitHub 对未认证请求限流 60 次/小时，
 * 所以调用方必须自己节流（关于页只在打开时查一次）。
 */
data class UpdateInfo(
    val tag: String,
    val name: String,
    val htmlUrl: String,
    val publishedAt: String,
    val apkUrl: String?,
    val prerelease: Boolean,
)

data class CiInfo(
    val sha: String,
    val shortSha: String,
    val runUrl: String,
    val createdAt: String,
    val artifactUrl: String,
)

object UpdateChecker {

    private const val OWNER = "HUIJUI-NEXT"
    private const val REPO = "SukiSU-HUI"

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private fun get(url: String): String? = runCatching {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "SukiSU-HUI-Manager")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            response.body?.string()
        }
    }.getOrNull()

    /** 最新稳定版；仓库还没有 release 时返回 null。 */
    suspend fun latestRelease(): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val body = get("https://api.github.com/repos/$OWNER/$REPO/releases/latest")
                ?: return@runCatching null
            val json = JSONObject(body)
            val assets = json.optJSONArray("assets") ?: JSONArray()
            var apk: String? = null
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apk = asset.optString("browser_download_url")
                    break
                }
            }
            UpdateInfo(
                tag = json.optString("tag_name"),
                name = json.optString("name").ifEmpty { json.optString("tag_name") },
                htmlUrl = json.optString("html_url"),
                publishedAt = json.optString("published_at"),
                apkUrl = apk,
                prerelease = json.optBoolean("prerelease", false),
            )
        }
    }

    /** main 分支最近一次成功的 CI 构建。 */
    suspend fun latestCi(): Result<CiInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val body = get(
                "https://api.github.com/repos/$OWNER/$REPO/actions/runs" +
                    "?branch=main&status=success&per_page=1"
            ) ?: return@runCatching null
            val runs = JSONObject(body).optJSONArray("workflow_runs") ?: JSONArray()
            if (runs.length() == 0) return@runCatching null
            val run = runs.optJSONObject(0) ?: return@runCatching null
            val sha = run.optString("head_sha")
            CiInfo(
                sha = sha,
                shortSha = sha.take(7),
                runUrl = run.optString("html_url"),
                createdAt = run.optString("created_at"),
                artifactUrl = "https://github.com/$OWNER/$REPO/actions/runs/${run.optLong("id")}",
            )
        }
    }
}
