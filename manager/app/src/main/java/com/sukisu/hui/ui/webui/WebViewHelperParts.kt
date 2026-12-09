package com.sukisu.hui.ui.webui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import com.topjohnwu.superuser.Shell
import com.sukisu.hui.R
import com.sukisu.hui.data.repository.ModuleRepositoryImpl
import com.sukisu.hui.ui.util.AppIconCache
import com.sukisu.hui.ui.util.withMainUserUid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/** Display name and on-disk directory a WebUI page was resolved to. */
internal class WebUiModuleTarget(val moduleName: String, val modDir: String)

/**
 * Resolves the module a WebUI page runs for, reporting the failure through [webUIState] exactly
 * like the inline branch it replaces. Returns null when the module is missing or unusable.
 */
internal suspend fun resolveWebUiModuleTarget(
    activity: Activity,
    webUIState: WebUIState,
    repo: ModuleRepositoryImpl,
    moduleId: String,
): WebUiModuleTarget? {
    if (moduleId == "builtin_zygisk") {
        return WebUiModuleTarget(
            moduleName = activity.getString(R.string.settings_builtin_zygisk),
            modDir = "/data/adb/nyazygisk",
        )
    }

    val modules = repo.getModules().getOrDefault(emptyList())
    val moduleInfo = modules.find { info -> info.id == moduleId }

    if (moduleInfo == null) {
        withContext(Dispatchers.Main) {
            webUIState.uiEvent = WebUIEvent.Error(activity.getString(R.string.no_such_module, moduleId))
        }
        return null
    }

    if (!moduleInfo.hasWebUi || !moduleInfo.enabled || moduleInfo.update || moduleInfo.remove) {
        withContext(Dispatchers.Main) {
            webUIState.uiEvent = WebUIEvent.Error(activity.getString(R.string.module_unavailable, moduleInfo.name))
        }
        return null
    }

    return WebUiModuleTarget(moduleInfo.name, "/data/adb/modules/${moduleId}")
}

@SuppressLint("SetJavaScriptEnabled")
internal fun createConfiguredWebView(activity: Activity): WebView {
    val webView = WebView(activity)
    webView.setBackgroundColor(Color.TRANSPARENT)

    val prefs = activity.getSharedPreferences("settings", Context.MODE_PRIVATE)
    WebView.setWebContentsDebuggingEnabled(prefs.getBoolean("enable_web_debugging", false))

    webView.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowFileAccess = false
    }
    return webView
}

internal fun buildWebViewAssetLoader(
    activity: Activity,
    webUIState: WebUIState,
    shell: Shell,
): WebViewAssetLoader {
    val webRoot = File("${webUIState.modDir}/webroot")
    return WebViewAssetLoader.Builder()
        .setDomain(WEB_DOMAIN)
        .addPathHandler(
            "/",
            SuFilePathHandler(
                activity,
                webRoot,
                shell,
                { webUIState.currentInsets },
                { enable -> webUIState.isInsetsEnabled = enable })
        )
        .build()
}

/** Icon or 404 body for a ksu://icon request; null when this is not an icon request. */
internal fun iconResponseFor(activity: Activity, url: Uri): WebResourceResponse? {
    if (!url.scheme.equals(KSU_SCHEME, ignoreCase = true) ||
        !url.host.equals(ICON_HOST, ignoreCase = true)
    ) {
        return null
    }
    val packageName = url.path?.substring(1)
    if (packageName.isNullOrEmpty()) return null

    val appInfo = webUIApps()
        .find { it.packageName == packageName }
        ?.packageInfo?.applicationInfo
    if (appInfo == null) {
        val errorMsg = "No such package"
        val errorStream = ByteArrayInputStream(errorMsg.toByteArray(Charsets.UTF_8))
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            404,
            "Not Found",
            mapOf("Access-Control-Allow-Origin" to "*"),
            errorStream
        )
    }

    val icon = AppIconCache.loadIconSync(activity, appInfo.withMainUserUid(activity), 512)
    val stream = ByteArrayOutputStream()
    icon.compress(Bitmap.CompressFormat.PNG, 100, stream)
    return WebResourceResponse(
        "image/png", null, 200, "OK",
        mapOf("Access-Control-Allow-Origin" to "*"),
        ByteArrayInputStream(stream.toByteArray())
    )
}

internal fun buildWebViewClient(
    activity: Activity,
    webUIState: WebUIState,
    assetLoader: WebViewAssetLoader,
): WebViewClient = object : WebViewClient() {
    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
        webUIState.onPageStarted(view)
        super.onPageStarted(view, url, favicon)
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        BlobDownloadHandler.shouldInterceptRequest(request)?.let { return it }
        iconResponseFor(activity, request.url)?.let { return it }
        return assetLoader.shouldInterceptRequest(request.url)
    }

    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
        webUIState.webCanGoBack = view?.canGoBack() ?: false
        if (webUIState.isInsetsEnabled) webUIState.webView?.evaluateJavascript(webUIState.currentInsets.js, null)
        view?.evaluateJavascript(loadDownloadJs(activity), null)
        super.doUpdateVisitedHistory(view, url, isReload)
    }
}

internal fun buildWebChromeClient(webUIState: WebUIState): WebChromeClient = object : WebChromeClient() {
    override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
        if (message == null || result == null) return false
        webUIState.uiEvent = WebUIEvent.ShowAlert(message, result)
        return true
    }

    override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
        if (message == null || result == null) return false
        webUIState.uiEvent = WebUIEvent.ShowConfirm(message, result)
        return true
    }

    override fun onJsPrompt(
        view: WebView?,
        url: String?,
        message: String?,
        defaultValue: String?,
        result: JsPromptResult?
    ): Boolean {
        if (message == null || result == null || defaultValue == null) return false
        webUIState.uiEvent = WebUIEvent.ShowPrompt(message, defaultValue, result)
        return true
    }

    override fun onShowFileChooser(
        webView: WebView?, filePathCallback: ValueCallback<Array<Uri>>?, fileChooserParams: FileChooserParams?
    ): Boolean {
        webUIState.filePathCallback?.onReceiveValue(null)
        webUIState.filePathCallback = filePathCallback

        val intent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply { type = "*/*" }
        if (fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        webUIState.uiEvent = WebUIEvent.ShowFileChooser(intent)
        return true
    }
}

internal fun installWebViewClients(
    webView: WebView,
    activity: Activity,
    webUIState: WebUIState,
    assetLoader: WebViewAssetLoader,
) {
    webView.webViewClient = buildWebViewClient(activity, webUIState, assetLoader)
    webView.webChromeClient = buildWebChromeClient(webUIState)
}

internal fun installWebViewInterfaces(webView: WebView, activity: Activity, webUIState: WebUIState) {
    val webviewInterface = WebViewInterface(webUIState)
    val downloadInterface = WebUIDownloadInterface(webUIState)
    webUIState.webViewInterface = webviewInterface
    webUIState.downloadInterface = downloadInterface
    webUIState.webView = webView
    webView.addJavascriptInterface(webviewInterface, "ksu")
    webView.addJavascriptInterface(downloadInterface, "ksu_download")
    webView.setDownloadListener { url, _, _, _, _ ->
        if (Uri.parse(url).host != INTERNAL_BLOB_DOWNLOAD_HOST) {
            downloadInterface.openExternal(url)
        }
    }
    webView.evaluateJavascript(loadDownloadJs(activity), null)
    webUIState.uiEvent = WebUIEvent.WebViewReady
}