package com.sukisu.hui.data.net

import android.util.Log
import com.sukisu.hui.data.repository.SettingsRepository
import com.sukisu.hui.data.repository.SettingsRepositoryImpl
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList

/**
 * One gh-proxy shaped mirror: [prefix] plus the untouched original URL, so the mirror fetches
 * `https://host/path` on this device's behalf while host, path and query stay as written.
 *
 * [hosts] is the exact set of hosts the mirror is allowed to serve. Host matching is by
 * equality, never by suffix, so a look-alike domain is not routed through a mirror.
 */
data class MirrorEndpoint(
    val id: String,
    val prefix: String,
    val hosts: Set<String>,
)

/**
 * Built-in mirror list and the endpoint order used by [MirrorHttp].
 *
 * The list is a constant, never user input: a mirrored request is only ever [prefix] plus a URL
 * that already passed the https checks, and a prefix that is not an absolute https URL is
 * dropped when the object loads. Nothing here disables certificate validation.
 */
object Mirrors {
    private const val TAG = "Mirrors"
    private const val DEFAULT_ENABLED = true
    private const val PREFERRED_LIMIT = 4

    /** GitHub download hosts a public GitHub proxy is able to serve. Matched exactly. */
    val COVERED_HOSTS: Set<String> = setOf(
        "github.com",
        "codeload.github.com",
        "raw.githubusercontent.com",
        "gist.github.com",
        "gist.githubusercontent.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
    )

    /**
     * 2026-12 实测（本机直连，raw.githubusercontent.com 探活）可用的前缀排在前面：
     * gh-proxy.com / ghproxy.net / gh-proxy.org / ghproxy.link / slink.ltd / gh-proxy.net
     * 都返回 200；ghfast.top 与 mirror.ghproxy.com 当前连不通，保留在末尾作为地域性后备，
     * 反正 [MirrorHttp] 只在原始地址失败后才逐个尝试，排到后面不会拖慢正常请求。
     */
    private val DECLARED: List<MirrorEndpoint> = listOf(
        MirrorEndpoint("ghproxy-com", "https://gh-proxy.com/", COVERED_HOSTS),
        MirrorEndpoint("ghproxy-net", "https://ghproxy.net/", COVERED_HOSTS),
        MirrorEndpoint("gh-proxy-org", "https://gh-proxy.org/", COVERED_HOSTS),
        MirrorEndpoint("ghproxy-link", "https://ghproxy.link/", COVERED_HOSTS),
        MirrorEndpoint("slink", "https://slink.ltd/", COVERED_HOSTS),
        MirrorEndpoint("gh-proxy-net", "https://gh-proxy.net/", COVERED_HOSTS),
        MirrorEndpoint("ghfast", "https://ghfast.top/", COVERED_HOSTS),
        MirrorEndpoint("ghproxy-mirror", "https://mirror.ghproxy.com/", COVERED_HOSTS),
    )

    /** Built-in mirrors in fallback order; a malformed entry is dropped instead of used. */
    val BUILT_IN: List<MirrorEndpoint> = DECLARED.filter(::isUsable)

    private val settings: SettingsRepository by lazy { SettingsRepositoryImpl() }

    /** Mirrors that already answered, most recently successful first. Process lifetime only. */
    private val preferred = CopyOnWriteArrayList<String>()

    /**
     * True while mirrored requests are allowed. The value lives in the settings store with a
     * default of true, so a device that never opened the switch still gets the fallback.
     */
    fun enabled(): Boolean =
        runCatching { settings.mirrorEndpointsEnabled }.getOrDefault(DEFAULT_ENABLED)

    /** Persists the switch; the change applies to the next request of this process. */
    fun setEnabled(enabled: Boolean) {
        runCatching { settings.mirrorEndpointsEnabled = enabled }
            .onFailure { Log.w(TAG, "cannot persist the mirror switch", it) }
    }

    /**
     * The original URL first, then the same URL behind every mirror that covers its host.
     *
     * Order is deterministic: mirrors that already answered in this process come first, then
     * the built-in order; duplicates are removed. A disabled switch, a non-https URL, a URL
     * with user info or a host no mirror covers is returned alone, so the caller keeps using
     * the original endpoint.
     */
    fun candidates(url: String): List<String> {
        val original = url.trim()
        if (!enabled()) return listOf(original)
        val uri = runCatching { URI(original) }.getOrNull() ?: return listOf(original)
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.rawUserInfo != null) {
            return listOf(original)
        }
        val host = uri.host?.lowercase()?.takeIf { it.isNotEmpty() } ?: return listOf(original)
        val result = LinkedHashSet<String>()
        result.add(original)
        for (endpoint in orderedEndpoints()) {
            if (host !in endpoint.hosts) continue
            result.add(endpoint.prefix + original)
        }
        return result.toList()
    }

    /** Mirror prefixes that answered in this process, most recently successful first. */
    fun preferredPrefixes(): List<String> = preferred.toList()

    /** Records the mirror behind [url] so the next request tries it before the other mirrors. */
    fun markWorking(url: String) {
        val prefix = endpointOf(url)?.prefix ?: return
        preferred.remove(prefix)
        preferred.add(0, prefix)
        while (preferred.size > PREFERRED_LIMIT) preferred.removeAt(preferred.lastIndex)
    }

    /** The built-in mirror whose prefix starts [url], or null when [url] is the plain endpoint. */
    private fun endpointOf(url: String): MirrorEndpoint? =
        BUILT_IN.firstOrNull { it.prefix.isNotEmpty() && url.startsWith(it.prefix) }

    /**
     * True when [url] is a mirror-rewritten form. Callers use it to keep credentials off a
     * third-party proxy: a mirrored request is only ever sent unauthenticated.
     */
    fun isMirrorUrl(url: String): Boolean = endpointOf(url.trim()) != null

    private fun isUsable(endpoint: MirrorEndpoint): Boolean =
        endpoint.id.isNotBlank() && endpoint.hosts.isNotEmpty() &&
            endpoint.prefix.startsWith("https://") && endpoint.prefix.endsWith("/")

    private fun orderedEndpoints(): List<MirrorEndpoint> {
        val known = preferred.toList()
        if (known.isEmpty()) return BUILT_IN
        val head = known.mapNotNull { prefix -> BUILT_IN.firstOrNull { it.prefix == prefix } }
        if (head.isEmpty()) return BUILT_IN
        val headPrefixes = head.map { it.prefix }
        return head + BUILT_IN.filter { it.prefix !in headPrefixes }
    }
}
