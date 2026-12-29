@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.darlex.workspace.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.darlex.workspace.DarlexViewModel
import app.darlex.workspace.InAppBrowserUi
import app.darlex.workspace.SourcesExtractor
import app.darlex.workspace.TaskSoundController
import app.darlex.workspace.TaskSoundEvent

/**
 * Solar 3.3.4 — lifecycle guard shared by every WebView callback of one in-app browser instance.
 *
 * Once [requestClose] (or disposal) has begun, [dead] is true forever for this instance, so no
 * late WebViewClient / WebChromeClient callback (onPageStarted, onPageFinished, onPageTitle,
 * onProgressChanged, onReceivedError, shouldOverrideUrlLoading …) can mutate UI state, re-fire
 * `onTitle`, or reload a page after the browser has been closed.
 */
private class BrowserSessionGuard {
    /** True from the moment the user taps × / Back until this instance is disposed. */
    var isClosing: Boolean = false
    /** True once the WebView has been torn down. */
    var disposed: Boolean = false
    val dead: Boolean get() = isClosing || disposed
}

/**
 * Solar 3.1.0 — the user-facing Internal In-App Browser. Solar 3.3.4 — top bar always visible,
 * WebView strictly clipped between the bars, single idempotent close path, safe WebView disposal.
 *
 * Important distinction:
 *  - The AI's automated *background browser control* (HiddenBrowserHost) stays strictly hidden
 *    and permission-only — there is no "Open browser" button on browser-task cards.
 *  - This Internal In-App Browser opens whenever the user taps ANY web link inside Solar (an AI
 *    reply, a Sources sheet row, an extracted result link or a chat card), so pages open
 *    cleanly inside Solar instead of launching Chrome.
 *
 * Design: edge-to-edge Light & Dark (Solar palette), flat Solar chrome, zero routine toasts.
 *  - Top bar: Close ×, HTTPS lock + site host/title, linear loading progress bar (0..100%),
 *    Refresh/Stop, More menu (Copy link, Share link, Open in external browser).
 *  - Bottom bar: Back, Forward, Share, Copy link.
 *  - Real WebView: JS + DOM storage on, SSL errors cancel the load (handler.cancel()), file and
 *    content access off, mixed content never allowed. In Anonymous mode cookies, cache, history
 *    and DOM storage are cleared and cookies are refused.
 *
 * Solar 3.3.4 root-cause fixes:
 *  1) TOP BAR MISSING ON FIRST LOAD — since Compose 1.3 an AndroidView (WebView) is NOT clipped to
 *     its layout bounds, and WebView paints its opaque background unbounded before its rendering
 *     pipeline is up. Inside the old un-clipped `Box(weight(1f))` the WebView's white background
 *     painted over everything drawn earlier in the Column — i.e. the whole top bar (Close ×, lock
 *     + host, Refresh, More) — leaving only the bottom bar (drawn after the WebView) visible.
 *     Fix: the WebView lives in `Box(Modifier.weight(1f).fillMaxWidth().clipToBounds())` AND the
 *     AndroidView itself carries `.clipToBounds()` AND the WebView sets `clipToOutline = true`
 *     (opaque background → rectangular outline), so it can never draw outside its slot again.
 *  2) CLOSE REOPENED THE BROWSER / REFUSED TO CLOSE — closing created a brand-new browser
 *     instance from stale state (see DrawerAndBars host), and this screen's own callbacks kept
 *     firing. Fix: one guarded close path ([BrowserSessionGuard]), callbacks ignored after close
 *     begins, WebView stopped/blanked/destroyed in `DisposableEffect(Unit)` onDispose, and a
 *     single history-aware `BackHandler` (go back in history, else close once).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun InAppBrowserScreen(
    browser: InAppBrowserUi,
    onClose: () -> Unit,
    onTitle: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val anonymous = browser.anonymous
    val guard = remember { BrowserSessionGuard() }

    var webView by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf(browser.url) }
    var host by remember { mutableStateOf(SourcesExtractor.domainOf(browser.url)) }
    var title by remember { mutableStateOf(browser.title) }
    var progress by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf("") }
    var moreOpen by remember { mutableStateOf(false) }
    var loadedRequestId by remember { mutableLongStateOf(browser.requestId) }

    // Host is resolved immediately from the requested URL — never waits for a page title.
    val shownHost = host.ifBlank { SourcesExtractor.domainOf(currentUrl) }
        .ifBlank { SourcesExtractor.domainOf(browser.url) }
        .ifBlank { "Loading…" }

    fun syncNav(view: WebView) {
        try { canGoBack = view.canGoBack() } catch (_: Exception) {}
        try { canGoForward = view.canGoForward() } catch (_: Exception) {}
    }

    /** v3.3.4 — the ONLY close path: idempotent, stops the load, marks the session dead, closes once. */
    fun requestClose() {
        if (guard.isClosing) return
        guard.isClosing = true
        moreOpen = false
        try { webView?.stopLoading() } catch (_: Exception) {}
        TaskSoundController.play(ctx, TaskSoundEvent.TAP)
        onClose()
    }

    /** v3.3.4 — tears the WebView down exactly once (never called twice for the same instance). */
    fun disposeWebView() {
        if (guard.disposed) return
        guard.isClosing = true
        guard.disposed = true
        moreOpen = false
        val v = webView
        webView = null
        if (v != null) {
            try { v.stopLoading() } catch (_: Exception) {}
            try { v.loadUrl("about:blank") } catch (_: Exception) {}
            if (anonymous) {
                try { v.clearHistory() } catch (_: Exception) {}
                try { v.clearCache(true) } catch (_: Exception) {}
            }
            try { v.removeAllViews() } catch (_: Exception) {}
            try { v.onPause() } catch (_: Exception) {}
            try { v.destroy() } catch (_: Exception) {}
        }
    }

    fun copyLink() {
        try {
            clipboard.setText(AnnotatedString(currentUrl))
            TaskSoundController.play(ctx, TaskSoundEvent.SAVE)
        } catch (_: Exception) {}
    }

    fun shareLink() {
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, currentUrl)
            }
            ctx.startActivity(Intent.createChooser(send, "Share link").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {}
    }

    fun openExternal() {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {}
    }

    // v3.3.4 — ONE history-aware Back handler for the in-app browser: Back in history while
    // possible, otherwise close the browser exactly once.
    BackHandler(enabled = !guard.dead) {
        val v = webView
        if (v != null && canGoBack) {
            TaskSoundController.play(ctx, TaskSoundEvent.TAP)
            try { v.goBack() } catch (_: Exception) {}
            try { syncNav(v) } catch (_: Exception) {}
        } else {
            requestClose()
        }
    }

    // v3.3.4 — the WebView is stopped/blanked/destroyed on exit, exactly once.
    DisposableEffect(Unit) {
        onDispose { disposeWebView() }
    }

    // Anonymous browsing: never accept cookies and wipe any local web trace on leave.
    DisposableEffect(anonymous) {
        if (anonymous) {
            try { CookieManager.getInstance().setAcceptCookie(false) } catch (_: Exception) {}
            try { CookieManager.getInstance().removeAllCookies(null) } catch (_: Exception) {}
            try { WebStorage.getInstance().deleteAllData() } catch (_: Exception) {}
            try { webView?.clearCache(true) } catch (_: Exception) {}
            try { webView?.clearHistory() } catch (_: Exception) {}
        }
        onDispose {
            if (anonymous) {
                try { CookieManager.getInstance().removeAllCookies(null) } catch (_: Exception) {}
                try { CookieManager.getInstance().flush() } catch (_: Exception) {}
                try { WebStorage.getInstance().deleteAllData() } catch (_: Exception) {}
                try { webView?.clearCache(true) } catch (_: Exception) {}
                try { webView?.clearHistory() } catch (_: Exception) {}
            }
        }
    }

    // A new link opened while the overlay is already showing navigates the same WebView.
    // v3.3.4 — the initial request is loaded by the WebView factory itself, so this only fires
    // for a genuinely NEW requestId (no double loadUrl on first open, nothing after close).
    LaunchedEffect(browser.requestId) {
        if (guard.dead) return@LaunchedEffect
        if (browser.requestId == loadedRequestId) return@LaunchedEffect
        loadedRequestId = browser.requestId
        val v = webView ?: return@LaunchedEffect
        currentUrl = browser.url
        host = SourcesExtractor.domainOf(browser.url)
        title = browser.title
        progress = 0
        loading = true
        loadError = ""
        try { v.loadUrl(browser.url) } catch (_: Exception) {}
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(pal.bg))
    ) {
        // ---------------- Top bar (v3.3.4 — ALWAYS visible from frame 0) ----------------
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(pal.bg))
                .statusBarsPadding()
                .padding(top = 6.dp, start = 14.dp, end = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .pressScale(0.90f)
                        .clip(CircleShape)
                        .background(Color(pal.bgTertiary))
                        .clickable { requestClose() },
                    contentAlignment = Alignment.Center
                ) {
                    SolarIcon(DarlexIcons.Close, "Close browser", Modifier.size(20.dp), tint = Color(pal.text))
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val secure = currentUrl.startsWith("https://", ignoreCase = true)
                        SolarIcon(
                            if (secure) DarlexIcons.Lock else DarlexIcons.Globe,
                            if (secure) "Secure connection" else "Site",
                            Modifier.size(12.dp),
                            tint = if (secure) Color(pal.accent) else Color(pal.textMuted)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            shownHost,
                            color = Color(pal.text),
                            fontSize = fsp(13.5f),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (title.isNotBlank() && !title.equals(shownHost, ignoreCase = true)) {
                        Text(
                            title,
                            color = Color(pal.textMuted),
                            fontSize = fsp(11.2f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .pressScale(0.90f)
                        .clip(CircleShape)
                        .background(Color(pal.bgTertiary))
                        .clickable {
                            TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                            if (loading) {
                                // v3.3.4 — Refresh/Stop toggle: stop the current load.
                                loading = false
                                try { webView?.stopLoading() } catch (_: Exception) {}
                            } else {
                                loadError = ""
                                progress = 0
                                loading = true
                                try { webView?.reload() } catch (_: Exception) {}
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    SolarIcon(
                        if (loading) DarlexIcons.Close else DarlexIcons.Refresh,
                        if (loading) "Stop loading" else "Refresh page",
                        Modifier.size(19.dp),
                        tint = Color(pal.text)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .pressScale(0.90f)
                        .clip(CircleShape)
                        .background(Color(pal.bgTertiary))
                        .clickable { TaskSoundController.play(ctx, TaskSoundEvent.TAP); moreOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    SolarIcon(DarlexIcons.MoreVert, "More browser options", Modifier.size(20.dp), tint = Color(pal.text))
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // ---------------- Crisp 2 dp loading progress bar directly below the top bar ----------------
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(Color(pal.bg))
        ) {
            if (loading || progress in 1..99) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth((progress.coerceIn(0, 100) / 100f).coerceAtLeast(0.04f))
                        .height(2.dp)
                        .background(Color(pal.accent))
                )
            }
        }

        // ---------------- WebView (v3.3.4 — strictly bounded & clipped between the two bars) ----------------
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize().clipToBounds(),
                factory = { c ->
                    WebView(c).apply {
                        // v3.3.4 — WebView paints its background unbounded unless the View clips
                        // itself; clipToOutline + the clipToBounds modifiers keep it inside this Box.
                        clipToOutline = true
                        setBackgroundColor(if (pal.isLight) android.graphics.Color.WHITE else android.graphics.Color.parseColor("#0A0A0C"))
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = !anonymous
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        // v3.4.6 — hardening: file:// pages can never read other files or
                        // reach the network/universal resources (deprecated no-op on 30+,
                        // explicit for 26–29).
                        try {
                            settings.allowFileAccessFromFileURLs = false
                            settings.allowUniversalAccessFromFileURLs = false
                        } catch (_: Exception) {}
                        settings.mediaPlaybackRequiresUserGesture = true
                        settings.setSupportMultipleWindows(false)
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        try { settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW } catch (_: Exception) {}
                        if (Build.VERSION.SDK_INT >= 26) {
                            try { settings.safeBrowsingEnabled = true } catch (_: Exception) {}
                        }
                        if (anonymous) {
                            try { CookieManager.getInstance().setAcceptThirdPartyCookies(this, false) } catch (_: Exception) {}
                            try { settings.cacheMode = WebSettings.LOAD_NO_CACHE } catch (_: Exception) {}
                        }
                        webViewClient = object : WebViewClient() {
                            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                                // Safe SSL: never proceed past an invalid certificate.
                                try { handler?.cancel() } catch (_: Exception) {}
                                if (guard.dead) return
                                loadError = "This page's security certificate isn't valid, so Solar stopped the load."
                                loading = false
                            }

                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                if (guard.dead) return true
                                val u = request.url?.toString() ?: return true
                                return !(u.startsWith("http://", ignoreCase = true) || u.startsWith("https://", ignoreCase = true))
                            }

                            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                                if (guard.dead) return
                                currentUrl = url ?: currentUrl
                                host = SourcesExtractor.domainOf(currentUrl)
                                loading = true
                                loadError = ""
                                progress = maxOf(progress, 8)
                                syncNav(view)
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                if (guard.dead) return
                                currentUrl = url ?: currentUrl
                                host = SourcesExtractor.domainOf(currentUrl)
                                val t = try { view.title ?: "" } catch (_: Exception) { "" }
                                if (t.isNotBlank()) {
                                    title = t
                                    onTitle(t)
                                }
                                loading = false
                                progress = 100
                                syncNav(view)
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError?) {
                                if (guard.dead) return
                                if (request.isForMainFrame) {
                                    loadError = "This page couldn't be loaded. Check your connection and try again."
                                    loading = false
                                }
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView, newProgress: Int) {
                                if (guard.dead) return
                                progress = newProgress
                                if (newProgress >= 100) loading = false
                            }

                            override fun onReceivedTitle(view: WebView?, t: String?) {
                                if (guard.dead) return
                                val clean = t?.trim().orEmpty()
                                if (clean.isNotEmpty()) {
                                    title = clean
                                    onTitle(clean)
                                }
                            }
                        }
                        webView = this
                        loadUrl(browser.url)
                    }
                },
                update = { /* navigation is driven by the WebView's own history */ },
                onRelease = { view ->
                    // v3.3.4 — same guarded teardown as DisposableEffect (runs once).
                    if (!guard.disposed) {
                        disposeWebView()
                    } else {
                        try { view.stopLoading() } catch (_: Exception) {}
                    }
                }
            )
            if (loadError.isNotBlank() && !guard.dead) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(16.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(pal.bgElevated))
                        .clickable {
                            loadError = ""
                            progress = 0
                            loading = true
                            try { webView?.reload() } catch (_: Exception) {}
                        }
                        .padding(horizontal = 16.dp, vertical = 13.dp)
                ) {
                    Text(loadError, color = Color(pal.text), fontSize = fsp(12.8f), lineHeight = fsp(18f))
                    Spacer(Modifier.height(4.dp))
                    Text("Tap to retry", color = Color(pal.accent), fontSize = fsp(12f), fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // ---------------- Bottom bar ----------------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(pal.bg))
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BrowserBarButton(DarlexIcons.ArrowLeft, "Back", enabled = canGoBack) {
                if (guard.dead) return@BrowserBarButton
                TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                try { webView?.goBack() } catch (_: Exception) {}
                webView?.let { syncNav(it) }
            }
            BrowserBarButton(DarlexIcons.ArrowLeft, "Forward", enabled = canGoForward, flip = true) {
                if (guard.dead) return@BrowserBarButton
                TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                try { webView?.goForward() } catch (_: Exception) {}
                webView?.let { syncNav(it) }
            }
            BrowserBarButton(DarlexIcons.Share, "Share", enabled = true) { if (!guard.dead) shareLink() }
            BrowserBarButton(DarlexIcons.Copy, "Copy link", enabled = true) { if (!guard.dead) copyLink() }
        }
    }

    // ---------------- More menu sheet ----------------
    if (moreOpen && !guard.dead) {
        FlatModalSheet(onDismissRequest = { moreOpen = false }, title = "Browser", subtitle = shownHost.ifBlank { currentUrl }) {
            BrowserMoreRow(DarlexIcons.Copy, "Copy link") { moreOpen = false; copyLink() }
            BrowserMoreRow(DarlexIcons.Share, "Share link") { moreOpen = false; shareLink() }
            BrowserMoreRow(DarlexIcons.Globe, "Open in external browser") { moreOpen = false; openExternal() }
            BrowserMoreRow(DarlexIcons.Refresh, "Refresh") {
                moreOpen = false
                loadError = ""
                progress = 0
                loading = true
                try { webView?.reload() } catch (_: Exception) {}
            }
        }
    }
}

@Composable
private fun BrowserBarButton(
    icon: Int,
    label: String,
    enabled: Boolean,
    flip: Boolean = false,
    onClick: () -> Unit
) {
    val pal = LocalPal.current
    val tint = if (enabled) Color(pal.text) else Color(pal.textMuted).copy(alpha = 0.4f)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .pressScale(0.90f, enabled = enabled)
                .clip(CircleShape)
                .background(Color(pal.bgTertiary).copy(alpha = if (enabled) 1f else 0.5f))
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Box(modifier = if (flip) Modifier.graphicsLayer { scaleX = -1f } else Modifier) {
                SolarIcon(icon, label, Modifier.size(20.dp), tint = tint)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = tint, fontSize = fsp(10.5f), fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun BrowserMoreRow(icon: Int, label: String, onClick: () -> Unit) {
    val pal = LocalPal.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(0.985f)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 13.dp)
    ) {
        SolarIconBadge(icon, size = 34.dp, iconSize = 17.dp, radius = 11.dp)
        Spacer(Modifier.width(11.dp))
        Text(label, color = Color(pal.text), fontSize = fsp(13.6f), fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Solar 3.1.0 — installs the app-wide URI handler so every Compose markdown link (`[label](url)`,
 * bare links inside text, source links) opens inside Solar's Internal In-App Browser instead of
 * leaving for an external browser app. Non-web schemes (tel:, mailto:) fall back to an intent.
 */
@Composable
fun SolarUriHandlerProvider(vm: DarlexViewModel, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val handler = remember(vm, ctx) {
        object : UriHandler {
            override fun openUri(uri: String) {
                val u = uri.trim()
                if (SourcesExtractor.isHttpUrl(u)) {
                    vm.openInAppBrowser(u)
                    return
                }
                try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {}
            }
        }
    }
    CompositionLocalProvider(LocalUriHandler provides handler, content = content)
}
