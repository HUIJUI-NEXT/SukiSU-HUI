package com.sukisu.hui.ui.screen.about

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

private const val TAG = "AboutSuki"

// Generated into assets/about by hand before a release, most recently active first.
private const val CONTRIBUTORS_JSON = "about/contributors.json"
private const val AVATAR_DIR = "about/contributors"

private val json = Json { ignoreUnknownKeys = true }
private val avatarCache = LruCache<String, ImageBitmap>(64)
private var contributorsCache: List<Contributor>? = null

@Immutable
@Serializable
data class Contributor(
    val login: String,
    val profileUrl: String,
)

private fun loadContributors(context: Context): List<Contributor> = runCatching {
    context.assets.open(CONTRIBUTORS_JSON).use { json.decodeFromString<List<Contributor>>(it.readBytes().decodeToString()) }
}.onFailure { Log.w(TAG, "load contributors failed", it) }
    .getOrDefault(emptyList())
    .also { contributorsCache = it }

private fun loadAvatar(context: Context, login: String): ImageBitmap? = runCatching {
    context.assets.open("$AVATAR_DIR/$login.jpg").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
}.onFailure {
    // A contributor added after the last asset snapshot has no bundled avatar;
    // fall back to a cached network copy instead of an empty circle.
    Log.i(TAG, "no bundled avatar for $login, trying cache")
}.getOrNull() ?: loadNetworkAvatar(context, login)?.also { avatarCache.put(login, it) }

/**
 * Downloads the GitHub avatar once and keeps it in the app cache.
 *
 * Avatars are not committed: they are other people's images and would bloat the
 * repository. One fetch per login per install is cheap, and a failure returns null
 * so the wall draws its initial-letter placeholder instead of an empty ring.
 */
private fun loadNetworkAvatar(context: Context, login: String): ImageBitmap? {
    val file = File(File(context.cacheDir, "contributor_avatars"), "$login.jpg")
    if (file.isFile && file.length() > 1024) {
        return runCatching { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }.getOrNull()
    }
    return runCatching {
        val url = "https://avatars.githubusercontent.com/$login?s=256"
        val connection = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            instanceFollowRedirects = true
        }
        connection.inputStream.use { input ->
            val bytes = input.readBytes()
            if (bytes.size < 1024) return@runCatching null
            file.parentFile?.mkdirs()
            file.writeBytes(bytes)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.also { connection.disconnect() }
    }.onFailure { Log.w(TAG, "avatar download failed: $login", it) }.getOrNull()
}


@Composable
fun rememberContributors(): List<Contributor> {
    val context = LocalContext.current
    val list by produceState(contributorsCache.orEmpty()) {
        if (value.isEmpty()) value = withContext(Dispatchers.IO) { loadContributors(context) }
    }
    return list
}

@Composable
fun rememberContributorAvatar(login: String): ImageBitmap? {
    val context = LocalContext.current
    val bitmap by produceState(avatarCache.get(login), login) {
        if (value == null) value = withContext(Dispatchers.IO) { loadAvatar(context, login) }
    }
    return bitmap
}
