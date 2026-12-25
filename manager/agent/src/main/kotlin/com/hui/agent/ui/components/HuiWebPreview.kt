package com.hui.agent.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayOutputStream

/**
 * Compress the current WebView rendering into PNG bytes and recycle the bitmap immediately.
 * Must be called on the main thread. Returns null when the view has no size yet.
 */
fun captureWebViewPng(view: WebView): ByteArray? {
    return try {
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) return null
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            view.draw(Canvas(bmp))
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    } catch (e: Exception) {
        null
    }
}

/**
 * Local file:// preview. JS is on (needed for most generated HTML) but network loads are blocked,
 * so the preview stays fully on-device. `captureRequest` increment triggers one screenshot capture.
 */
@Composable
fun HuiWebPreview(
    url: String,
    onCaptured: (ByteArray?) -> Unit,
    modifier: Modifier = Modifier,
    captureRequest: Int = 0,
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.blockNetworkLoads = true
                settings.allowFileAccess = true
                settings.domStorageEnabled = false
                webViewClient = WebViewClient()
                webView = this
            }
        },
        update = { view ->
            if (view.url != url) view.loadUrl(url)
            webView = view
        },
    )
    LaunchedEffect(captureRequest) {
        if (captureRequest > 0) {
            val bytes = webView?.let { captureWebViewPng(it) }
            onCaptured(bytes)
        }
    }
}
