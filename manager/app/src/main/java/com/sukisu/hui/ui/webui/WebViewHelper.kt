package com.sukisu.hui.ui.webui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference
import com.sukisu.hui.R
import com.sukisu.hui.data.model.AppInfo
import com.sukisu.hui.data.repository.ModuleRepositoryImpl
import com.sukisu.hui.ui.util.createRootShell
import com.sukisu.hui.ui.viewmodel.SuperUserViewModel

internal const val WEB_DOMAIN = "mui.kernelsu.org"
internal const val KSU_SCHEME = "ksu"
internal const val ICON_HOST = "icon"
internal const val INTERNAL_BLOB_DOWNLOAD_HOST = "blob-download.kernelsu.internal"

internal fun loadDownloadJs(context: Context): String {
    return context.assets.open("webview/download.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
}

internal fun webUIApps(): List<AppInfo> {
    webUIAppsCache.get()?.let { return it }
    val apps = runBlocking { loadWebUIApps() }
    webUIAppsCache.compareAndSet(null, apps)
    return apps
}

private val webUIAppsCache = AtomicReference<List<AppInfo>?>(null)
private val webUIAppsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private suspend fun loadWebUIApps(): List<AppInfo> =
    SuperUserViewModel.loadApps(useCache = true).getOrNull()?.first.orEmpty()

/**
 * Warms the package list off the main thread at process start. [webUIApps] backs a synchronous
 * JavaScript bridge; without this the first WebUI call pays for a full package scan.
 */
internal fun warmWebUIApps() {
    webUIAppsScope.launch {
        if (webUIAppsCache.get() == null) webUIAppsCache.set(loadWebUIApps())
    }
}

fun Activity.setTaskDescription(label: String) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        @Suppress("DEPRECATION")
        setTaskDescription(ActivityManager.TaskDescription(label))
    } else {
        val taskDescription = ActivityManager.TaskDescription.Builder()
            .setLabel(label)
            .build()
        setTaskDescription(taskDescription)
    }
}

@SuppressLint("SetJavaScriptEnabled")
internal suspend fun prepareWebView(
    activity: Activity,
    moduleId: String,
    webUIState: WebUIState,
) {
    withContext(Dispatchers.IO) {
        val repo = ModuleRepositoryImpl()
        val target = resolveWebUiModuleTarget(activity, webUIState, repo, moduleId) ?: return@withContext

        webUIState.moduleName = target.moduleName
        webUIState.modDir = target.modDir

        val shell = createRootShell(true)
        webUIState.rootShell = shell

        withContext(Dispatchers.Main) {
            activity.setTaskDescription(activity.getString(R.string.app_name) + " - ${target.moduleName}")

            val webView = createConfiguredWebView(activity)
            val assetLoader = buildWebViewAssetLoader(activity, webUIState, shell)
            installWebViewClients(webView, activity, webUIState, assetLoader)
            installWebViewInterfaces(webView, activity, webUIState)
            webUIState.uiEvent = WebUIEvent.WebViewReady
        }
    }
}
