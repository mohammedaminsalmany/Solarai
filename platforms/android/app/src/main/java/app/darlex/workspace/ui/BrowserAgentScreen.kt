@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.darlex.workspace.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.darlex.workspace.BrowserAgentBridge
import app.darlex.workspace.BrowserAgentStatus
import app.darlex.workspace.BrowserAgentUi
import app.darlex.workspace.BrowserUrlGuard
import app.darlex.workspace.DarlexPalette
import app.darlex.workspace.DarlexUiState
import app.darlex.workspace.DarlexViewModel

/**
 * Solar 2.10.2 — permission-only browser control: the hidden offscreen WebView host.
 *
 * Solar's autonomous 20-step browser agent still runs a real Android WebView (JavaScript,
 * DOM storage, Shadow DOM, JSON-LD, cookies, the full 13-action planner loop), but the user
 * can NEVER open or browse inside it:
 *
 *  - No full-screen browser screen exists and no button opens one.
 *  - The WebView lives in a 0.dp × 0.dp clipped, non-interactive container attached to the
 *    root Compose tree while a browser task is active. It is laid out at a normal phone
 *    viewport size (so responsive pages and SPAs render exactly as before) but clipped to
 *    nothing, never takes focus, never shows the keyboard and swallows any stray touch.
 *  - Everything the user sees is in the chat reply bubble: the task card with live step
 *    status, a compact Stop pill and the inline permission request card (Allow / Deny).
 *  - SSL errors are NEVER ignored, file / content access is off, geolocation is off, camera /
 *    microphone permission requests are denied, and Anonymous mode clears cookies, cache,
 *    history and WebStorage and loads with LOAD_NO_CACHE.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HiddenBrowserHost(vm: DarlexViewModel, ui: DarlexUiState, modifier: Modifier = Modifier) {
    val state: BrowserAgentUi = ui.browser ?: return
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val holder = remember { WebViewHolder() }
    val anonymous = ui.incognito || !ui.store.settings.saveHistory ||
        state.messageTarget == "incognito" || state.messageTarget == "ephemeral"

    DisposableEffect(Unit) {
        fun postWhenReady(attempt: Int, action: (WebView) -> Unit) {
            mainHandler.post {
                val wv = holder.webView
                if (wv == null) {
                    if (attempt < 30) mainHandler.postDelayed({ postWhenReady(attempt + 1, action) }, 120)
                } else {
                    try {
                        action(wv)
                    } catch (_: Exception) {}
                }
            }
        }

        val host = object : BrowserAgentBridge.Host {
            override fun loadUrl(url: String) {
                postWhenReady(0) { wv -> wv.loadUrl(url) }
            }

            override fun evaluate(script: String, onResult: (String?) -> Unit) {
                postWhenReady(0) { wv ->
                    try {
                        wv.evaluateJavascript(script) { result -> onResult(result) }
                    } catch (_: Exception) {
                        onResult(null)
                    }
                }
            }

            override fun reload() {
                mainHandler.post {
                    try {
                        holder.webView?.reload()
                    } catch (_: Exception) {}
                }
            }

            override fun currentUrl(): String {
                return try {
                    holder.webView?.url ?: state.url
                } catch (_: Exception) {
                    state.url
                }
            }

            override fun clearSession(anonymous: Boolean) {
                mainHandler.post {
                    try {
                        val cm = CookieManager.getInstance()
                        cm.removeAllCookies(null)
                        cm.flush()
                        if (anonymous) {
                            cm.setAcceptCookie(false)
                            holder.webView?.clearCache(true)
                            holder.webView?.clearHistory()
                            WebStorage.getInstance().deleteAllData()
                        } else {
                            cm.setAcceptCookie(true)
                        }
                    } catch (_: Exception) {}
                }
            }

            override fun goBack(): Boolean {
                mainHandler.post {
                    try {
                        val wv = holder.webView
                        if (wv != null && wv.canGoBack()) wv.goBack()
                    } catch (_: Exception) {}
                }
                return true
            }
        }
        BrowserAgentBridge.register(host)

        onDispose {
            BrowserAgentBridge.unregister(host)
            if (anonymous) {
                try {
                    val cm = CookieManager.getInstance()
                    cm.removeAllCookies(null)
                    cm.flush()
                    WebStorage.getInstance().deleteAllData()
                } catch (_: Exception) {}
            }
            try {
                CookieManager.getInstance().setAcceptCookie(true)
            } catch (_: Exception) {}
            try {
                holder.webView?.stopLoading()
                holder.webView?.destroy()
            } catch (_: Exception) {}
            holder.webView = null
        }
    }

    // The host is registered above; now tell the AI loop the WebView can be driven.
    LaunchedEffect(state.messageIndex, state.url) {
        vm.onBrowserHostReady()
    }

    // Make sure the WebView asks for the exact task URL once it exists.
    LaunchedEffect(state.url, state.messageIndex) {
        mainHandler.post {
            try {
                val wv = holder.webView ?: return@post
                if (wv.url.isNullOrBlank() || wv.url == "about:blank") wv.loadUrl(state.url)
            } catch (_: Exception) {}
        }
    }

    // 0.dp × 0.dp, clipped, non-interactive: laid out at a normal phone viewport so
    // responsive pages and SPAs behave exactly like before, but invisible and untouchable.
    Box(modifier = modifier.size(0.dp).clipToBounds()) {
        AndroidView(
            modifier = Modifier.requiredSize(412.dp, 915.dp),
            factory = { c ->
                WebView(c).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(android.graphics.Color.WHITE)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    settings.setSupportZoom(false)
                    settings.builtInZoomControls = false
                    settings.displayZoomControls = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    // v3.4.6 — hardening: file:// pages can never read other files or reach
                    // universal resources (explicit for Android 8–10).
                    try {
                        settings.allowFileAccessFromFileURLs = false
                        settings.allowUniversalAccessFromFileURLs = false
                    } catch (_: Exception) {}
                    settings.setGeolocationEnabled(false)
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.cacheMode = if (anonymous) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
                    if (android.os.Build.VERSION.SDK_INT >= 26) {
                        try {
                            settings.safeBrowsingEnabled = true
                        } catch (_: Exception) {}
                    }
                    // Mobile Chrome UA (drop the "; wv" WebView marker; never a desktop UA).
                    val ua = settings.userAgentString ?: ""
                    if (ua.isNotBlank()) settings.userAgentString = ua.replace("; wv", "")
                    try {
                        CookieManager.getInstance().setAcceptCookie(!anonymous)
                        if (anonymous) CookieManager.getInstance().removeAllCookies(null)
                    } catch (_: Exception) {}
                    // Never focusable, never announced, swallows every touch.
                    isFocusable = false
                    isFocusableInTouchMode = false
                    isClickable = false
                    isLongClickable = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    setOnTouchListener { _, _ -> true }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val u = request?.url?.toString() ?: return true
                            return !BrowserUrlGuard.isAllowed(u)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                            val u = url ?: return true
                            return !BrowserUrlGuard.isAllowed(u)
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            vm.onBrowserPageFinished(url ?: "")
                        }

                        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: android.net.http.SslError?) {
                            // Safe SSL: certificate errors are NEVER ignored.
                            try {
                                handler?.cancel()
                            } catch (_: Exception) {}
                            vm.notify("This page has an SSL certificate problem, so Solar stopped loading it.", "warn")
                        }

                        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onPermissionRequest(request: PermissionRequest?) {
                            // Camera / microphone / geolocation are never granted inside the browser.
                            try {
                                request?.deny()
                            } catch (_: Exception) {}
                        }
                    }
                    holder.webView = this
                    try {
                        loadUrl(state.url)
                    } catch (_: Exception) {}
                }
            },
            update = { wv -> holder.webView = wv }
        )
    }
}

private class WebViewHolder {
    var webView: WebView? = null
}

/** Compact URL text: host + path, no scheme, max 48 chars. */
internal fun displayUrl(url: String): String {
    val noScheme = url.trim().removePrefix("https://").removePrefix("http://").removePrefix("www.")
    val clean = if (noScheme.startsWith("about:")) "about:blank" else noScheme
    return if (clean.length > 48) clean.take(45) + "…" else clean
}

/** Small helper used by the chat browser action card (kept here so both share the same labels). */
internal fun browserStatusColorInt(pal: DarlexPalette, status: String): Int = when (status) {
    BrowserAgentStatus.DONE -> pal.success
    BrowserAgentStatus.WAITING -> pal.accent
    BrowserAgentStatus.STOPPED -> pal.textMuted
    BrowserAgentStatus.READY -> pal.textMuted
    else -> pal.accent
}
