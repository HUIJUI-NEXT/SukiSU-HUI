package com.sukisu.hui.data.registry

import java.io.IOException

/** Transport used by [RegistryClient]; injected so callers can supply their own fetcher. */
fun interface RegistryFetcher {
    @Throws(IOException::class)
    fun fetch(url: String): String
}

/** Cache used by [RegistryClient] for the last consistent catalog and module details. */
interface RegistryCache {
    fun read(key: String): String?
    fun write(key: String, value: String)
}