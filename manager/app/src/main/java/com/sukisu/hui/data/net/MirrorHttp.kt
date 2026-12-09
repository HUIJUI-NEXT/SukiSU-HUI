package com.sukisu.hui.data.net

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.net.ssl.SSLPeerUnverifiedException

/**
 * A fully buffered response together with the endpoint that produced it. The body is read
 * before the connection is released, so the caller never keeps a live socket open.
 */
class MirrorResponse(
    val url: String,
    val status: Int,
    val etag: String?,
    val body: ByteArray,
    val viaMirror: Boolean,
) {
    val isSuccessful: Boolean get() = status in 200..299
}

/** The endpoint answered with more bytes than the caller allows; a mirror would only repeat it. */
private class ResponseTooLargeException(message: String) : IOException(message)

/**
 * Fetches through [Mirrors]: the original endpoint is always the first candidate, and a mirror
 * is only used when that endpoint could not answer.
 *
 * A mirror is tried after a connect, TLS-handshake, read or write failure (any [IOException]),
 * and after HTTP 403, 404 or 5xx. Anything else - including 200, 304, 400 and 401 - is returned
 * to the caller unchanged, so a successful response is never re-requested. TLS settings and
 * redirect policy stay exactly what [OkHttpClient] was built with; only the URL changes, and
 * candidates never contain a plain-http link.
 */
object MirrorHttp {
    private const val TAG = "MirrorFetch"

    /** Buffered-response bound, 32 MiB. */
    const val DEFAULT_MAX_BYTES: Long = 32L * 1024L * 1024L

    /** Statuses that mean "this endpoint cannot serve it", not "the request is wrong". */
    fun shouldFallBack(status: Int): Boolean = status == 403 || status == 404 || status >= 500

    /**
     * Suspending entry point for coroutine callers. The blocking exchange runs on
     * [Dispatchers.IO], so a stalled mirror cannot hold the caller's thread.
     */
    suspend fun fetch(
        client: OkHttpClient,
        url: String,
        maxBytes: Long = DEFAULT_MAX_BYTES,
        configure: (Request.Builder) -> Unit = {},
    ): MirrorResponse = withContext(Dispatchers.IO) {
        fetchBlocking(client, url, maxBytes, configure)
    }

    /**
     * Blocking entry point for callers that already own an IO thread, such as the registry
     * fetcher and the download workers. Same candidate order and same fallback rules as the
     * suspending variant.
     */
    fun fetchBlocking(
        client: OkHttpClient,
        url: String,
        maxBytes: Long = DEFAULT_MAX_BYTES,
        configure: (Request.Builder) -> Unit = {},
    ): MirrorResponse {
        var lastError: IOException? = null
        var lastResponse: MirrorResponse? = null
        for (candidate in Mirrors.candidates(url)) {
            val request = Request.Builder().url(candidate).apply(configure).build()
            val attempt = runCatching { execute(client, request, candidate.trim() != url.trim(), maxBytes) }
            val response = attempt.getOrNull()
            if (response == null) {
                val error = attempt.exceptionOrNull() ?: IOException("request failed: $candidate")
                if (error !is IOException) throw error
                // A certificate the platform rejects, or an oversized body, is a property of the
                // payload: retrying it through a mirror would hide a TLS problem or repeat it.
                if (error is SSLPeerUnverifiedException || error is ResponseTooLargeException) throw error
                lastError = error
                continue
            }
            if (!shouldFallBack(response.status)) {
                if (response.isSuccessful && response.viaMirror) Mirrors.markWorking(candidate)
                logAnswer(response)
                return response
            }
            lastResponse = response
            lastError = IOException("HTTP ${response.status} from $candidate")
        }
        // Every candidate refused: hand the last real answer back, so the caller keeps its own
        // handling of that status, and fall back to the transport failure when nothing answered.
        lastResponse?.let { logAnswer(it); return it }
        throw lastError ?: IOException("no reachable endpoint for $url")
    }

    private fun logAnswer(response: MirrorResponse) {
        if (response.viaMirror) {
            Log.i(TAG, "${response.url} answered the request through a mirror")
        } else {
            Log.d(TAG, "${response.url} answered the request directly")
        }
    }

    private fun execute(
        client: OkHttpClient,
        request: Request,
        viaMirror: Boolean,
        maxBytes: Long,
    ): MirrorResponse {
        client.newCall(request).execute().use { response ->
            val limit = maxBytes.coerceAtLeast(0L)
            val body = response.body
            if (limit > 0L && body.contentLength() > limit) {
                throw ResponseTooLargeException("Response too large for ${request.url}")
            }
            val source = body.source()
            if (limit > 0L && source.request(limit + 1L)) {
                throw ResponseTooLargeException("Response too large for ${request.url}")
            }
            return MirrorResponse(
                url = request.url.toString(),
                status = response.code,
                etag = response.header("ETag"),
                body = source.readByteArray(),
                viaMirror = viaMirror,
            )
        }
    }
}
