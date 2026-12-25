package com.hui.agent.env

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.StatFs

/** EnvForge 的平台适配：磁盘剩余空间、网络可用性、CPU 架构（用于 manifest 变体选择）。 */
object EnvPlatform {
    fun freeSpaceBytes(context: Context): Long =
        runCatching { StatFs(context.filesDir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)

    fun isNetworkAvailable(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return@runCatching true
        val net = cm.activeNetwork ?: return@runCatching false
        val caps = cm.getNetworkCapabilities(net) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)

    fun arch(): String {
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: return "aarch64"
        return when {
            abi.startsWith("x86_64") -> "x86_64"
            abi.startsWith("arm64") || abi.startsWith("aarch64") -> "aarch64"
            else -> "aarch64"
        }
    }
}
