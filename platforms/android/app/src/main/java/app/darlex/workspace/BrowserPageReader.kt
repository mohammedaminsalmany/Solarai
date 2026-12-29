package app.darlex.workspace

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * v2.6.3 — background headless browser page-reader system.
 *
 * Turns web pages into clean text the AI can ground its answers on, in four tiers:
 *  1. Fast HTTP (OkHttp, real Chrome mobile UA, transparent gzip, accurate charset detection,
 *     ≤1.5 MB body cap, up to 6 manual SSRF-safe redirect hops) plus a rich
 *     Readability-style article extractor (<article> → <main> → [role=main] → <body>,
 *     JSON-LD articleBody/headline/datePublished/description, OpenGraph title/description;
 *     scripts/styles/nav/footer/aside/cookie banners/ads stripped).
 *  2. A real offscreen Android WebView renderer (main-thread, lifecycle-safe, destroyed after
 *     every read, hard 9 s timeout, images/autoplay/popups/file access disabled, non-http(s)
 *     navigation blocked, SSL errors never ignored) for JS-shell pages, Cloudflare/SPA shells
 *     and Google / Yahoo result pages whose raw HTTP answer has no usable text. It is strictly
 *     an invisible background tool — the app UI stays 100% native Jetpack Compose. On the JVM
 *     (unit tests) no renderer is installed, so this tier is skipped cleanly.
 *  3. The r.jina.ai reader proxy (8 s timeout) when tiers 1–2 return empty, thin (<200 chars)
 *     or a 403/429/challenge page.
 *  4. Honest unread status: when a site still requires login or blocks access the page is not
 *     invented — Tools.formatPageContentsContext tells the model plainly it could not be read.
 *
 * The reading budget keeps prompts inside free-model context: at most 6 distinct authoritative
 * pages read in parallel for a search query (3,000 chars each, 12,000 total) and up to 6
 * pasted URLs for a chat message (6,000 chars per link, 14,000 total).
 */
object BrowserPageReader {

    /** v3.2.2 — raised from 256 KB to 1.5 MB: modern article pages exceed 256 KB before <article>. */
    const val MAX_BODY_BYTES = 1536 * 1024
    /** v3.2.2 — manual redirect hops, SSRF-checked at every hop. */
    const val MAX_REDIRECT_HOPS = 6
    const val PAGE_EXCERPT_CHARS = 3000
    const val TOTAL_GROUNDING_CHARS = 12000
    const val MAX_SEARCH_PAGES = 6
    const val MAX_PROMPT_URLS = 6
    /** v3.2.2 — pasted links get a generous excerpt (single link up to 6,000 chars, 14,000 total). */
    const val PASTED_PAGE_EXCERPT_CHARS = 6000
    const val PASTED_GROUNDING_CHARS = 14000
    const val WEBVIEW_TIMEOUT_MS = 9000L
    const val READER_TIMEOUT_MS = 8000L
    /** Pages thinner than this are treated as empty and fall through to the next tier. */
    const val THIN_PAGE_CHARS = 200
    const val READER_MAX_BYTES = 256 * 1024
    private const val GLOBAL_READ_WAIT_MS = 24_000L

    private const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 14; SM-A356B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Mobile Safari/537.36"

    /** Pluggable renderer (the Android WebView one in production; a fake in unit tests). */
    fun interface PageRenderer {
        fun render(url: String, timeoutMs: Long): PageContent?
    }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var renderer: PageRenderer? = null

    /** Called once from DarlexApp.onCreate; installs the Android WebView renderer (lazy, no WebView yet). */
    fun initialize(context: Context) {
        try {
            appContext = context.applicationContext ?: context
            if (renderer == null) renderer = AndroidWebViewRenderer(appContext!!)
        } catch (_: Throwable) {}
    }

    /** Unit-test hook: install a fake renderer (or null to disable the WebView tier). */
    fun setRendererForTest(r: PageRenderer?) { renderer = r }

    fun hasWebViewRenderer(): Boolean = renderer != null

    // ---- v2.9.0 — bounded in-memory reader cache (cleared from Settings → Browser) ----

    private const val CACHE_MAX_ENTRIES = 32

    private val readCache = object : LinkedHashMap<String, PageContent>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PageContent>?): Boolean =
            size > CACHE_MAX_ENTRIES
    }

    private fun cacheKey(url: String, perPageChars: Int, allowWebView: Boolean): String =
        "$perPageChars|$allowWebView|$url"

    /** Drops every cached page excerpt (Settings → Browser → Clear reader cache). */
    fun clearCache() {
        try { synchronized(readCache) { readCache.clear() } } catch (_: Throwable) {}
    }

    fun cacheSize(): Int = try { synchronized(readCache) { readCache.size } } catch (_: Throwable) { 0 }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build()
    }

    private val readerClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .readTimeout(READER_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(READER_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(false)
            .build()
    }

    // ------------------------------------------------------------------------
    // Public reading API
    // ------------------------------------------------------------------------

    /**
     * Opens [url] with the tiered reader and returns clean page content (≤[perPageChars] chars),
     * or null when the URL is unsafe/unreadable or every tier failed.
     */
    fun read(
        url: String,
        allowWebView: Boolean = true,
        perPageChars: Int = PAGE_EXCERPT_CHARS,
        timeoutMs: Long = WEBVIEW_TIMEOUT_MS
    ): PageContent? {
        val clean = PageUrlGuard.sanitize(url) ?: return null
        val key = cacheKey(clean, perPageChars, allowWebView)
        val cached: PageContent? = try { synchronized(readCache) { readCache[key] } } catch (_: Throwable) { null }
        if (cached != null) return cached
        val page = readUncached(clean, allowWebView, perPageChars, timeoutMs) ?: return null
        try { synchronized(readCache) { readCache[key] = page } } catch (_: Throwable) {}
        return page
    }

    /** Marks the exact pasted/requested URL on a page (kept even when redirects changed `url`). */
    private fun PageContent.markRequested(req: String): PageContent =
        if (requestedUrl.isBlank()) copy(requestedUrl = req) else this

    private fun readUncached(
        url: String,
        allowWebView: Boolean,
        perPageChars: Int,
        timeoutMs: Long
    ): PageContent? {
        val clean = PageUrlGuard.sanitize(url) ?: return null
        if (!PageUrlGuard.isReadableContentUrl(clean)) return null
        if (PageUrlGuard.isGoogleNewsRedirect(clean)) return null

        // 0) Wikipedia REST summary — cleanest possible extract for encyclopedia pages.
        val wiki = try { wikipediaSummary(clean, perPageChars) } catch (_: Exception) { null }
        if (wiki != null && wiki.text.length >= 80) return wiki.markRequested(clean)

        // 1) fast HTTP + rich Readability/JSON-LD/OpenGraph extractor
        val http = try { httpFetch(clean, perPageChars) } catch (_: Exception) { null }
        val httpText = http?.page?.text?.trim().orEmpty()
        if (http != null && !http.needsRender && httpText.length >= 400) return http.page.markRequested(clean)

        // 2) real offscreen WebView (device only) for JS shells / challenge pages / sparse HTML
        val r = renderer
        val sparse = http == null || http.needsRender || httpText.length < THIN_PAGE_CHARS
        var renderedBest: PageContent? = null
        if (allowWebView && r != null && sparse) {
            val rendered = try { r.render(clean, timeoutMs) } catch (_: Exception) { null }
            if (rendered != null) {
                val rt = rendered.text.trim()
                if (rt.length >= THIN_PAGE_CHARS) {
                    val finalUrl = PageUrlGuard.sanitize(rendered.url) ?: clean
                    return rendered.copy(
                        url = finalUrl,
                        text = Tools.capExcerpt(rt, perPageChars),
                        source = "webview"
                    ).markRequested(clean)
                }
                if (rt.isNotBlank()) renderedBest = rendered
            }
        }

        // 3) reader proxy fallback (r.jina.ai, clean markdown text, 8 s timeout) when tiers 1–2
        // were empty, thin (<200 chars) or returned 403 / 429 / a challenge page.
        val challenged = http?.challenged == true || http?.statusCode in listOf(401, 403, 429, 451, 503)
        if (httpText.length < THIN_PAGE_CHARS || challenged) {
            val reader = try { readerFetch(clean, perPageChars) } catch (_: Exception) { null }
            val readerText = reader?.text?.trim().orEmpty()
            if (reader != null && readerText.length >= THIN_PAGE_CHARS) return reader.markRequested(clean)
            if (reader != null && readerText.isNotBlank() && renderedBest == null && httpText.isBlank()) {
                return reader.markRequested(clean)
            }
        }

        // 4) best effort — short static page text fetched over plain HTTP (the 5th, "honest unread",
        // outcome lives in Tools.formatPageContentsContext: the model is told a link could not be
        // read instead of inventing its contents).
        val httpPage = http?.page
        if (httpPage != null && httpPage.text.trim().isNotBlank()) return httpPage.markRequested(clean)
        if (renderedBest != null) {
            return renderedBest.copy(text = Tools.capExcerpt(renderedBest.text, perPageChars)).markRequested(clean)
        }
        return null
    }

    /**
     * Picks up to [maxPages] distinct authoritative URLs from ranked search [results]
     * (skipping binary/PDF/video URLs, login walls, search-engine pages and Google News
     * redirects; one page per domain first for source diversity), reads them in parallel and
     * returns the resulting pages within [totalChars].
     */
    fun readForSearch(
        results: List<WebResult>,
        maxPages: Int = MAX_SEARCH_PAGES,
        perPageChars: Int = PAGE_EXCERPT_CHARS,
        totalChars: Int = TOTAL_GROUNDING_CHARS,
        allowWebView: Boolean = true
    ): List<PageContent> {
        val picked = ArrayList<WebResult>()
        val hosts = HashSet<String>()
        val keys = HashSet<String>()
        for (r in results) {
            if (picked.size >= maxPages) break
            if (!isReadableResult(r)) continue
            if (!keys.add(Tools.urlKey(r.url))) continue
            val host = hostOf(r.url)
            if (host.isNotEmpty() && !hosts.add(host)) continue
            picked.add(r)
        }
        if (picked.size < maxPages) {
            for (r in results) {
                if (picked.size >= maxPages) break
                if (!isReadableResult(r)) continue
                if (!keys.add(Tools.urlKey(r.url))) continue
                picked.add(r)
            }
        }
        return readUrlsParallel(picked.map { it.url }, perPageChars, totalChars, allowWebView)
    }

    /** Attaches the fetched page text as [WebResult.excerpt] on the results whose URL was read. */
    fun applyPages(results: List<WebResult>, pages: List<PageContent>): List<WebResult> {
        if (pages.isEmpty()) return results
        val byKey = HashMap<String, String>()
        for (p in pages) byKey[Tools.urlKey(p.url)] = p.text
        return results.map { r ->
            if (r.excerpt.isNotBlank()) r
            else {
                val text = byKey[Tools.urlKey(r.url)]
                if (text.isNullOrBlank()) r else r.copy(excerpt = text)
            }
        }
    }

    /** Reads up to [maxPages] URLs pasted by the user in a chat message (in parallel, budgeted). */
    fun readPromptPages(
        urls: List<String>,
        maxPages: Int = MAX_PROMPT_URLS,
        perPageChars: Int = PASTED_PAGE_EXCERPT_CHARS,
        totalChars: Int = PASTED_GROUNDING_CHARS,
        allowWebView: Boolean = true
    ): List<PageContent> {
        val clean = ArrayList<String>()
        val keys = HashSet<String>()
        for (u in urls) {
            val s = PageUrlGuard.sanitize(u) ?: continue
            if (!PageUrlGuard.isReadableContentUrl(s)) continue
            if (!keys.add(Tools.urlKey(s))) continue
            clean.add(s)
            if (clean.size >= maxPages) break
        }
        return readUrlsParallel(clean, perPageChars, totalChars, allowWebView)
    }

    /**
     * Device-only: renders a Google or Yahoo results page in the invisible WebView (mobile UA,
     * 8 s timeout, Google consent cookie pre-set) and returns the structured extraction — title,
     * URL, snippet, featured answer / knowledge panel and top stories — with every Google/Yahoo
     * redirect wrapper unwrapped and duplicate URLs removed by [SearchSerpEngine].
     */
    fun renderSerpPage(engine: String, query: String, timeoutMs: Long = WEBVIEW_TIMEOUT_MS): SearchSerpEngine.SerpExtraction {
        val e = engine.lowercase(Locale.ROOT)
        val r = renderer ?: return SearchSerpEngine.SerpExtraction(e)
        val q = query.trim()
        if (q.isEmpty()) return SearchSerpEngine.SerpExtraction(e)
        val target = SearchSerpEngine.serpUrlFor(e, q) ?: return SearchSerpEngine.SerpExtraction(e)
        val page = try { r.render(target, timeoutMs) } catch (_: Exception) { null } ?: return SearchSerpEngine.SerpExtraction(e)
        val structured = page.serp
        if (structured != null && (structured.results.isNotEmpty() || structured.topStories.isNotEmpty() || structured.featured.isNotBlank())) {
            return SearchSerpEngine.SerpExtraction(e, structured.results, structured.featured, structured.topStories)
        }
        // Fallback: the page's anchor links (older WebView extractor / simple HTML SERP).
        if (page.links.isEmpty()) return SearchSerpEngine.SerpExtraction(e)
        val out = ArrayList<WebResult>()
        val seen = HashSet<String>()
        for (l in page.links) {
            if (out.size >= SearchSerpEngine.SERP_MAX) break
            val clean = SearchSerpEngine.cleanResultUrl(l.url) ?: continue
            if (!PageUrlGuard.isReadableContentUrl(clean)) continue
            if (!seen.add(SearchSerpEngine.canonicalKey(clean))) continue
            val title = l.title.trim().ifBlank { clean }
            if (title.length < 4) continue
            out.add(WebResult(title.take(SearchSerpEngine.TITLE_MAX), clean, "", "", Tools.sourceNameForUrl(clean), ""))
        }
        return SearchSerpEngine.SerpExtraction(e, out, "", emptyList())
    }

    /**
     * Device-only: renders a Google or Yahoo results page in the invisible WebView and returns
     * its organic [WebResult]s (top stories first, then the result cards). Empty on the JVM or
     * when the renderer is unavailable / the page shows a consent or CAPTCHA gate.
     */
    fun renderSerp(engine: String, query: String, timeoutMs: Long = WEBVIEW_TIMEOUT_MS): List<WebResult> {
        val ex = renderSerpPage(engine, query, timeoutMs)
        return (ex.topStories + ex.results).ifEmpty { ex.results }.take(6)
    }

    // ------------------------------------------------------------------------
    // Tier 1 — HTTP fetch + extract
    // ------------------------------------------------------------------------

    private class HttpPage(
        val page: PageContent,
        val needsRender: Boolean,
        val statusCode: Int = 200,
        val challenged: Boolean = false
    )

    private fun httpFetch(url: String, perPageChars: Int): HttpPage? {
        val requested = url
        var current = url
        var hops = 0
        while (true) {
            val req = Request.Builder().url(current)
                .header("User-Agent", MOBILE_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,text/plain;q=0.8,*/*;q=0.7")
                .header("Accept-Language", "en-US,en;q=0.9,fa;q=0.8,ar;q=0.7")
                .get().build()
            val resp = try { httpClient.newCall(req).execute() } catch (_: Exception) { return null }
            var nextUrl: String? = null
            var result: HttpPage? = null
            resp.use {
                val code = it.code
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = it.header("Location")
                    val next = if (loc != null) try { URI(current).resolve(loc).toString() } catch (_: Exception) { null } else null
                    val safe = if (next != null) PageUrlGuard.sanitize(next) else null
                    // SSRF-safe at every hop: only public http(s) content URLs are followed.
                    if (safe != null && PageUrlGuard.isReadableContentUrl(safe)) nextUrl = safe
                    return@use
                }
                if (code != 200) {
                    // Remember blocked / rate-limited / challenge replies so the reader fallback can run.
                    if (code in listOf(401, 403, 429, 451, 503)) {
                        result = HttpPage(PageContent(current, requestedUrl = requested), true, code, challenged = true)
                    }
                    return@use
                }
                val ct = (it.header("Content-Type") ?: "").lowercase(Locale.ROOT)
                if (ct.isNotEmpty() && !(ct.contains("html") || ct.contains("xml") || ct.startsWith("text/"))) return@use
                val body = it.body ?: return@use
                val stream = body.byteStream()
                val buf = ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                var total = 0
                while (total < MAX_BODY_BYTES) {
                    val want = minOf(chunk.size, MAX_BODY_BYTES - total)
                    val n = try { stream.read(chunk, 0, want) } catch (_: Exception) { -1 }
                    if (n <= 0) break
                    buf.write(chunk, 0, n)
                    total += n
                }
                val bytes = buf.toByteArray()
                if (bytes.isEmpty()) {
                    result = HttpPage(PageContent(current, requestedUrl = requested), true, code)
                    return@use
                }
                val decoded = PageHtml.decode(bytes, it.header("Content-Type"))
                if (ct.contains("text/plain") || ct.contains("json")) {
                    // Plain text or JSON endpoints (e.g. APIs) — raw body, capped.
                    val text = Tools.capExcerpt(decoded, perPageChars)
                    result = HttpPage(PageContent(current, requestedUrl = requested, text = text, source = "http"), false, code)
                    return@use
                }
                val page = PageHtml.extractArticle(decoded, current, perPageChars)
                val challenged = PageHtml.isChallenge(decoded)
                val needsRender = PageHtml.needsBrowserRender(decoded, page.text, code) || challenged
                result = HttpPage(page.copy(source = "http", requestedUrl = requested), needsRender, code, challenged)
            }
            val next = nextUrl
            if (next != null) {
                if (hops >= MAX_REDIRECT_HOPS) return result ?: null
                current = next
                hops++
                continue
            }
            return result
        }
    }

    /** Clean Wikipedia extract via the REST summary API (fast and very reliable). */
    private fun wikipediaSummary(url: String, perPageChars: Int): PageContent? {
        val uri = try { URI(url) } catch (_: Exception) { return null }
        val host = (uri.host ?: "").lowercase(Locale.ROOT)
        if (!host.endsWith(".wikipedia.org")) return null
        val slash = host.indexOf('.')
        if (slash <= 0) return null
        val lang = host.substring(0, slash)
        val path = uri.path ?: return null
        if (!path.startsWith("/wiki/")) return null
        val title = path.removePrefix("/wiki/").substringBefore('#')
        if (title.isBlank()) return null
        val api = "https://$lang.wikipedia.org/api/rest_v1/page/summary/" +
            java.net.URLEncoder.encode(title.replace('_', ' '), "UTF-8").replace("+", "%20")
        val raw = httpGetCapped(api, "application/json", 65_536) ?: return null
        val d = JSONObject(raw)
        val extract = d.optString("extract", "").trim()
        if (extract.isBlank()) return null
        val pageTitle = d.optString("title", "").ifBlank { title.replace('_', ' ') }
        val date = d.optString("timestamp", "").take(10)
        val revised = d.optString("tstamp", "").take(10)
        val suffix = if (revised.isNotBlank()) " (Wikipedia, last revised $revised)" else ""
        return PageContent(url, pageTitle, date, Tools.capExcerpt(extract + suffix, perPageChars), "wikipedia")
    }

    private fun httpGetCapped(url: String, accept: String, cap: Int): String? {
        return try {
            val req = Request.Builder().url(url)
                .header("User-Agent", MOBILE_UA)
                .header("Accept", accept)
                .get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.code != 200) return null
                val stream = resp.body?.byteStream() ?: return null
                val buf = ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                var total = 0
                while (total < cap) {
                    val n = try { stream.read(chunk, 0, minOf(chunk.size, cap - total)) } catch (_: Exception) { -1 }
                    if (n <= 0) break
                    buf.write(chunk, 0, n)
                    total += n
                }
                PageHtml.decode(buf.toByteArray(), resp.header("Content-Type"))
            }
        } catch (_: Exception) { null }
    }

    // ------------------------------------------------------------------------
    // Tier 3 — reader proxy (r.jina.ai)
    // ------------------------------------------------------------------------

    /** v3.2.2 — the exact reader-proxy URL builder for a target page (unit-tested on the JVM). */
    fun readerProxyUrl(url: String): String = "https://r.jina.ai/" + url.trim()

    private fun readerFetch(url: String, perPageChars: Int): PageContent? {
        val req = Request.Builder().url(readerProxyUrl(url))
            .header("User-Agent", MOBILE_UA)
            .header("Accept", "text/plain, text/markdown, */*;q=0.8")
            .get().build()
        return readerClient.newCall(req).execute().use { resp ->
            if (resp.code != 200) return null
            val body = resp.body ?: return null
            val stream = body.byteStream()
            val buf = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            var total = 0
            while (total < READER_MAX_BYTES) {
                val n = try { stream.read(chunk, 0, minOf(chunk.size, READER_MAX_BYTES - total)) } catch (_: Exception) { -1 }
                if (n <= 0) break
                buf.write(chunk, 0, n)
                total += n
            }
            val raw = PageHtml.decode(buf.toByteArray(), resp.header("Content-Type"))
            PageHtml.parseReaderResult(raw, url, perPageChars)
        }
    }

    // ------------------------------------------------------------------------
    // Parallel reading + budget
    // ------------------------------------------------------------------------

    private fun readUrlsParallel(
        urls: List<String>,
        perPageChars: Int,
        totalChars: Int,
        allowWebView: Boolean
    ): List<PageContent> {
        if (urls.isEmpty()) return emptyList()
        val n = maxOf(1, minOf(urls.size, 6))
        val pool = Executors.newFixedThreadPool(n) { r -> Thread(r, "page-reader").apply { isDaemon = true } }
        try {
            val start = System.currentTimeMillis()
            val futures = urls.map { u ->
                pool.submit(Callable { try { read(u, allowWebView = allowWebView, perPageChars = perPageChars) } catch (_: Exception) { null } })
            }
            val pages = ArrayList<PageContent>()
            for (f in futures) {
                val left = (start + GLOBAL_READ_WAIT_MS) - System.currentTimeMillis()
                if (left <= 0) { try { f.cancel(true) } catch (_: Exception) {}; continue }
                val p = try { f.get(left, TimeUnit.MILLISECONDS) } catch (_: Exception) { null }
                if (p != null && p.text.isNotBlank()) pages.add(p)
            }
            return applyTotalBudget(pages, perPageChars, totalChars)
        } finally {
            try { pool.shutdownNow() } catch (_: Exception) {}
        }
    }

    private fun applyTotalBudget(pages: List<PageContent>, perPageChars: Int, totalChars: Int): List<PageContent> {
        var left = totalChars
        val out = ArrayList<PageContent>()
        for (p in pages) {
            if (left < 200) break
            val cap = minOf(perPageChars, left)
            val t = Tools.capExcerpt(p.text, cap)
            if (t.isBlank()) continue
            left -= t.length
            out.add(p.copy(text = t))
        }
        return out
    }

    private fun isReadableResult(r: WebResult): Boolean {
        if (r.excerpt.isNotBlank()) return false
        val u = r.url.trim()
        if (!u.startsWith("http://") && !u.startsWith("https://")) return false
        if (r.source == "Open-Meteo" || r.source == "wttr.in" || r.source == "CoinGecko" || r.source == "ExchangeRate-API" || r.source == "Yahoo Finance") return false
        if (PageUrlGuard.isGoogleNewsRedirect(u)) return false
        if (PageUrlGuard.isSearchEngineHost(u)) return false
        if (PageUrlGuard.isLoginWall(u)) return false
        if (!PageUrlGuard.isReadableContentUrl(u)) return false
        return PageUrlGuard.sanitize(u) != null
    }

    private fun hostOf(url: String): String {
        return try {
            (URI(url.trim()).host ?: "").lowercase(Locale.ROOT).removePrefix("www.")
        } catch (_: Exception) {
            Regex("""^https?://([^/]+)""").find(url.trim())?.groupValues?.get(1)?.lowercase(Locale.ROOT)?.removePrefix("www.") ?: ""
        }
    }

    /** The DOM extractor evaluated inside the invisible WebView; returns a JSON string. */
    private val EXTRACT_JS = """
        (function(){
          try {
            var doc = document;
            try {
              if ((location.hostname || '').toLowerCase().indexOf('consent.') === 0) {
                var bs = doc.querySelectorAll('button, input[type=submit], div[role=button]');
                for (var bi = 0; bi < bs.length; bi++) {
                  var tx = ((bs[bi].innerText || bs[bi].value || '') + '').trim().toLowerCase();
                  if (tx.indexOf('accept all') >= 0 || tx.indexOf('i agree') >= 0 || tx.indexOf('reject all') < 0 && tx.indexOf('agree') >= 0) { bs[bi].click(); break; }
                }
              }
            } catch (ec) {}
            var title = (doc.title || '').trim();
            var og = doc.querySelector('meta[property="og:title"],meta[name="og:title"]');
            if (og && og.content) title = og.content.trim();
            var desc = '';
            var md = doc.querySelector('meta[name="description"],meta[property="og:description"],meta[name="twitter:description"]');
            if (md && md.content) desc = md.content.trim();
            var date = '';
            var dt = doc.querySelector('meta[property="article:published_time"],meta[name="article:published_time"],meta[itemprop="datePublished"],meta[name="date"],meta[name="pubdate"],meta[property="og:updated_time"]');
            if (dt && dt.content) date = dt.content.trim();
            if (!date) { var tm = doc.querySelector('time[datetime]'); if (tm) date = tm.getAttribute('datetime') || tm.textContent || ''; }
            var root = doc.querySelector('article') || doc.querySelector('main') || doc.body || doc.documentElement;
            var clone = root.cloneNode(true);
            var junk = clone.querySelectorAll('nav,footer,aside,header,form,dialog,script,style,noscript,svg,template,iframe,canvas,object,embed,[class*="cookie"],[id*="cookie"],[class*="consent"],[class*="gdpr"],[class*="advert"],[class*="sponsor"],[class*="newsletter"],[class*="subscribe"],[class*="share-"],[class*="social"],[class*="related"],[class*="recommend"],[class*="sidebar"],[class*="breadcrumb"],[class*="banner"],[class*="popup"],[class*="modal"],[class*="navbar"],[class*="menu-"]');
            for (var i = junk.length - 1; i >= 0; i--) { if (junk[i].parentNode) junk[i].parentNode.removeChild(junk[i]); }
            var blocks = clone.querySelectorAll('p,h1,h2,h3,h4,h5,h6,li,blockquote,pre,td');
            var lines = [];
            var seen = {};
            var total = 0;
            for (var j = 0; j < blocks.length; j++) {
              var el = blocks[j];
              if (el.querySelector && el.querySelector('p,h1,h2,h3,li,blockquote')) continue;
              var t = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
              if (t.length < 40) continue;
              if (seen[t]) continue;
              seen[t] = 1;
              lines.push(t);
              total += t.length;
              if (total > 14000) break;
            }
            var text = lines.join('\n');
            if (text.length < 80) { text = ((clone.innerText || clone.textContent || '') + '').replace(/\s+/g, ' ').trim(); }
            var links = [];
            var anchors = doc.querySelectorAll('#search a[href], #links a[href], #web a[href], div.algo a[href], ol.results a[href], main a[href], article a[href]');
            for (var k = 0; k < anchors.length && links.length < 30; k++) {
              var a = anchors[k];
              var href = a.href || '';
              if (!/^https?:\/\//i.test(href)) continue;
              var t2 = (a.innerText || a.textContent || '').replace(/\s+/g, ' ').trim();
              if (t2.length < 8 || t2.length > 220) continue;
              var parentTag = (a.parentNode && a.parentNode.tagName) ? a.parentNode.tagName.toLowerCase() : '';
              links.push({title: t2, url: href, h: parentTag});
            }
            var serp = {results: [], featured: '', stories: []};
            try {
              var host = (location.hostname || '').toLowerCase();
              var isGoogle = host.indexOf('google.') >= 0;
              var isYahoo = host.indexOf('yahoo.com') >= 0;
              if (isGoogle && (location.pathname || '').indexOf('/search') === 0) {
                var seenG = {};
                var hs = doc.querySelectorAll('#rso a h3, #search a h3, #main a h3, div.MjjYud a h3, a h3');
                for (var g1 = 0; g1 < hs.length && serp.results.length < 14; g1++) {
                  var a1 = hs[g1].closest ? hs[g1].closest('a') : null;
                  if (!a1) continue;
                  var u1 = a1.href || '';
                  if (!/^https?:\/\//i.test(u1)) continue;
                  var cont = (a1.closest && a1.closest('div.MjjYud, div.g, div[data-hveid], div[data-snc]')) || a1.parentNode || a1;
                  var snip1 = ((cont.innerText || cont.textContent || '') + '').replace(/\s+/g, ' ').trim();
                  var t1 = ((hs[g1].innerText || hs[g1].textContent || '') + '').replace(/\s+/g, ' ').trim();
                  if (t1.length < 6 || seenG[u1]) continue;
                  seenG[u1] = 1;
                  serp.results.push({title: t1, url: u1, snippet: snip1.length > 520 ? snip1.substring(0, 520) : snip1});
                }
                var featEl = doc.querySelector('[data-attribution], .IZ6rdc, .hgKRef, blockquote');
                if (featEl) serp.featured = ((featEl.innerText || featEl.textContent || '') + '').replace(/\s+/g, ' ').trim();
                var secs = doc.querySelectorAll('g-section-with-header a[href]');
                for (var g2 = 0; g2 < secs.length && serp.stories.length < 5; g2++) {
                  var h2 = secs[g2].getAttribute('href') || '';
                  var u2 = /^https?:\/\//i.test(h2) ? h2 : (h2.indexOf('/url?') === 0 ? (location.origin + h2) : '');
                  var t2 = ((secs[g2].innerText || '') + '').replace(/\s+/g, ' ').trim();
                  if (u2 && t2.length > 12) serp.stories.push({title: t2, url: u2, source: ''});
                }
              } else if (isYahoo && (location.pathname || '').indexOf('/search') === 0) {
                var cards = doc.querySelectorAll('div.algo, div.dd.algo');
                for (var y1 = 0; y1 < cards.length && serp.results.length < 14; y1++) {
                  var c = cards[y1];
                  var ay = c.querySelector('h3 a[href], a[href]');
                  if (!ay) continue;
                  var hy = c.querySelector('h3');
                  var tY = ((hy ? (hy.innerText || '') : (ay.innerText || '')) + '').replace(/\s+/g, ' ').trim();
                  var sY = ((c.innerText || '') + '').replace(/\s+/g, ' ').trim();
                  if (tY.length < 6) continue;
                  serp.results.push({title: tY, url: ay.href || '', snippet: sY.length > 520 ? sY.substring(0, 520) : sY});
                }
              }
            } catch (es) {}
            return JSON.stringify({url: (location.href || ''), title: title, description: desc, publishedDate: date, text: text.slice(0, 12000), links: links, serp: serp});
          } catch (e) {
            return JSON.stringify({url: '', title: '', description: '', publishedDate: '', text: '', links: [], serp: {results: [], featured: '', stories: []}});
          }
        })()
    """.trimIndent()

    /**
     * v2.6.3 — real offscreen WebView renderer. Created only on the Android main thread, never
     * attached to the app UI, destroyed cleanly after every read, hard-bounded by [timeoutMs].
     */
    class AndroidWebViewRenderer(context: Context) : PageRenderer {
        private val appContext: Context = context.applicationContext ?: context

        override fun render(url: String, timeoutMs: Long): PageContent? {
            if (Looper.myLooper() == Looper.getMainLooper()) return null
            val safe = PageUrlGuard.sanitize(url) ?: return null
            val latch = CountDownLatch(1)
            val out = AtomicReference<PageContent?>(null)
            val main = Handler(Looper.getMainLooper())
            val session = Session(safe, timeoutMs, latch, out, main)
            if (!main.post { session.start() }) return null
            return try {
                if (!latch.await(timeoutMs + 1500L, TimeUnit.MILLISECONDS)) {
                    try { main.post { session.finish(null) } } catch (_: Throwable) {}
                    null
                } else out.get()
            } catch (_: InterruptedException) {
                null
            }
        }

        private inner class Session(
            val url: String,
            val timeoutMs: Long,
            val latch: CountDownLatch,
            val out: AtomicReference<PageContent?>,
            val main: Handler
        ) {
            var webView: WebView? = null
            val finished = AtomicBoolean(false)
            val evalStarted = AtomicBoolean(false)
            val timeoutRunnable = Runnable { evaluate() }
            val hardRunnable = Runnable { finish(null) }

            fun start() {
                try {
                    val wv = WebView(appContext)
                    webView = wv
                    val s = wv.settings
                    s.javaScriptEnabled = true
                    s.domStorageEnabled = false
                    s.blockNetworkImage = true
                    s.loadsImagesAutomatically = false
                    s.allowFileAccess = false
                    s.allowContentAccess = false
                    // v3.4.6 — hardening: file:// pages can never read other files or reach
                    // universal resources (explicit for Android 8–10).
                    try {
                        s.allowFileAccessFromFileURLs = false
                        s.allowUniversalAccessFromFileURLs = false
                    } catch (_: Throwable) {}
                    if (android.os.Build.VERSION.SDK_INT >= 26) {
                        try { s.safeBrowsingEnabled = true } catch (_: Throwable) {}
                    }
                    s.setSupportMultipleWindows(false)
                    s.javaScriptCanOpenWindowsAutomatically = false
                    s.mediaPlaybackRequiresUserGesture = true
                    s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    s.cacheMode = WebSettings.LOAD_NO_CACHE
                    s.userAgentString = MOBILE_UA
                    wv.setBackgroundColor(Color.TRANSPARENT)
                    wv.isFocusable = false
                    wv.isFocusableInTouchMode = false
                    wv.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val u = request?.url?.toString() ?: return true
                            return !(u.startsWith("http://") || u.startsWith("https://"))
                        }

                        @Deprecated("Deprecated in Java")
                        override fun shouldOverrideUrlLoading(view: WebView?, u: String?): Boolean {
                            return u == null || !(u.startsWith("http://") || u.startsWith("https://"))
                        }

                        override fun onPageFinished(view: WebView?, loadedUrl: String?) { evaluate() }

                        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                            val mainFrame = try { request?.isForMainFrame == true } catch (_: Throwable) { true }
                            if (mainFrame) finish(null)
                        }
                        // onReceivedSslError is intentionally NOT overridden: the platform default
                        // cancels the load — SSL errors are never ignored.
                    }
                    // v3.2.0 — skip Google's EU cookie-consent interstitial in the invisible SERP session.
                    try {
                        if (url.contains("google.", ignoreCase = true)) {
                            val cm = android.webkit.CookieManager.getInstance()
                            cm.setCookie("https://www.google.com", "CONSENT=YES+cb.20240101-00-p0.en+FX+410; domain=.google.com; path=/")
                            cm.setCookie("https://www.google.com", "SOCS=CAISHAgBEhJnd3NfMjAyNDAxMDEtMDAtcDBlbitGWCtQMTAA; domain=.google.com; path=/")
                        }
                    } catch (_: Throwable) {}
                    wv.loadUrl(url, mapOf("Accept-Language" to "en-US,en;q=0.9,fa;q=0.8,ar;q=0.7"))
                    main.postDelayed(timeoutRunnable, timeoutMs)
                    main.postDelayed(hardRunnable, timeoutMs + 1300L)
                } catch (_: Throwable) {
                    finish(null)
                }
            }

            fun evaluate() {
                if (finished.get()) return
                if (!evalStarted.compareAndSet(false, true)) return
                val wv = webView
                if (wv == null) { finish(null); return }
                try {
                    wv.evaluateJavascript(EXTRACT_JS) { raw -> finish(parseJs(raw)) }
                } catch (_: Throwable) {
                    finish(null)
                }
            }

            private fun parseJs(raw: String?): PageContent? {
                if (raw.isNullOrBlank() || raw == "null" || raw == "\"\"") return null
                return try {
                    var text = raw.trim()
                    if (text.startsWith("\"")) {
                        val decoded = JSONTokener(text).nextValue() as? String ?: return null
                        text = decoded
                    }
                    if (text == "null" || text.isBlank()) return null
                    val o = JSONObject(text)
                    val finalUrl = o.optString("url", url).ifBlank { url }
                    val title = o.optString("title", "").trim().take(220)
                    val desc = o.optString("description", "").trim()
                    var body = o.optString("text", "").trim()
                    if (body.length < 40 && desc.isNotBlank()) body = desc
                    val dateRaw = o.optString("publishedDate", "").trim()
                    val date = if (dateRaw.isBlank()) "" else Tools.normalizeDate(dateRaw)
                    val links = ArrayList<PageLink>()
                    val arr = o.optJSONArray("links")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val l = arr.optJSONObject(i) ?: continue
                            val lu = l.optString("url", "").trim()
                            val lt = l.optString("title", "").trim()
                            if (lu.startsWith("http") && lt.isNotBlank()) links.add(PageLink(lt.take(200), lu))
                        }
                    }
                    // v3.2.0 — structured Google/Yahoo SERP results from the same WebView pass.
                    var serp: SearchSerpEngine.SerpExtraction? = null
                    val serpObj = o.optJSONObject("serp")
                    if (serpObj != null) {
                        val engine = if (finalUrl.contains("yahoo.", true)) "yahoo" else "google"
                        val ex = SearchSerpEngine.fromJsPayload(serpObj.toString(), engine)
                        if (ex.results.isNotEmpty() || ex.topStories.isNotEmpty() || ex.featured.isNotBlank()) serp = ex
                    }
                    if (body.isBlank() && title.isBlank() && links.isEmpty() && serp == null) return null
                    PageContent(finalUrl, title, date, body, "webview", links, serp)
                } catch (_: Throwable) {
                    null
                }
            }

            fun finish(page: PageContent?) {
                if (!finished.compareAndSet(false, true)) return
                try { out.set(page) } catch (_: Throwable) {}
                latch.countDown()
                try {
                    main.removeCallbacks(timeoutRunnable)
                    main.removeCallbacks(hardRunnable)
                } catch (_: Throwable) {}
                try { main.post { destroyWebView() } } catch (_: Throwable) {}
            }

            private fun destroyWebView() {
                val wv = webView
                webView = null
                if (wv != null) {
                    try { wv.stopLoading() } catch (_: Throwable) {}
                    try { wv.loadUrl("about:blank") } catch (_: Throwable) {}
                    try { wv.clearHistory() } catch (_: Throwable) {}
                    try { wv.removeAllViews() } catch (_: Throwable) {}
                    try { wv.destroy() } catch (_: Throwable) {}
                }
            }
        }
    }
}

/**
 * v2.6.3 — pure-JVM URL safety guard for the page reader (SSRF protection): only http/https
 * URLs on public hosts on standard ports are accepted; file://, javascript:, data:, content:,
 * intent:, localhost, single-label hosts and every private / loopback / link-local / CGNAT
 * IPv4 range (plus IPv6 literals) are rejected.
 */
object PageUrlGuard {

    private val BLOCKED_EXTENSIONS = setOf(
        "pdf", "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "exe", "apk", "aab", "dmg", "iso", "msi", "bin",
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "ico", "tif", "tiff", "avif",
        "mp4", "webm", "mov", "avi", "mkv", "wmv", "flv", "m4v", "mp3", "wav", "ogg", "flac", "m4a", "aac", "wma",
        "doc", "docx", "xls", "xlsx", "ppt", "pptx", "rtf", "torrent", "json", "csv", "xml"
    )

    private val LOGIN_ONLY_HOSTS = listOf(
        "accounts.google.com", "login.live.com", "facebook.com", "instagram.com", "x.com", "twitter.com",
        "linkedin.com", "tiktok.com", "pinterest.com", "discord.com", "telegram.org", "t.me", "wa.me",
        "threads.net"
    )

    /** Returns the cleaned http/https URL when [raw] is safe to fetch; null otherwise. */
    fun sanitize(raw: String?): String? {
        var s = (raw ?: "").trim().trim('<', '>', '"', '\'', '(', ')', '[', ']', ',', ';')
        if (s.isEmpty() || s.length > 2048) return null
        if (s.startsWith("www.", ignoreCase = true)) s = "https://$s"
        val lower = s.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
        if (s.contains(' ')) return null
        val uri = try { URI(s) } catch (_: Exception) { return null }
        val scheme = (uri.scheme ?: "").lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") return null
        val authority = try { uri.rawAuthority ?: "" } catch (_: Exception) { "" }
        if (authority.isEmpty() || authority.contains('@')) return null
        var host = (uri.host ?: "").lowercase(Locale.ROOT).trimEnd('.')
        if (host.isEmpty()) {
            // Fallback: host part between "://" and the first '/', '?' or '#'
            host = s.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
                .substringBefore(':').lowercase(Locale.ROOT).trimEnd('.')
        }
        if (host.isEmpty() || isBlockedHost(host)) return null
        val port = uri.port
        if (port != -1 && port != 80 && port != 443) return null
        return s
    }

    /** True when [rawHost] is localhost, a single-label name, a private/loopback IP, or an IPv6 literal. */
    fun isBlockedHost(rawHost: String?): Boolean {
        var h = (rawHost ?: "").trim().lowercase(Locale.ROOT).trimEnd('.')
        if (h.isEmpty()) return true
        if (h.startsWith("[") && h.endsWith("]")) h = h.substring(1, h.length - 1)
        if (h.contains(':')) return true // IPv6 literals are never fetched (SSRF guard)
        val blockedNames = setOf(
            "localhost", "localhost.localdomain", "ip6-localhost", "ip6-loopback", "metadata",
            "metadata.google.internal", "instance-data", "0.0.0.0", "127.0.0.1"
        )
        if (h in blockedNames) return true
        for (suffix in listOf(".localhost", ".local", ".internal", ".localdomain", ".home.arpa", ".lan", ".intranet", ".corp", ".private")) {
            if (h.endsWith(suffix)) return true
        }
        if (h.all { it.isDigit() }) return true
        if (h.startsWith("0x") || h.contains(".0x")) return true
        if (Regex("""^\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}$""").matches(h)) return isBlockedIpv4(h)
        if (Regex("""^\d+\.\d+\.\d+$""").matches(h)) return true
        if (!h.contains('.')) return true // single-label hostnames (router, intranet, …)
        return false
    }

    /** True for loopback, private, link-local, CGNAT, documentation and multicast IPv4 addresses. */
    fun isBlockedIpv4(ip: String): Boolean {
        val p = ip.split('.').map { it.toIntOrNull() ?: return true }
        if (p.size != 4 || p.any { it !in 0..255 }) return true
        val a = p[0]
        val b = p[1]
        val c = p[2]
        return a == 0 || a == 10 || a == 127 || a >= 224 ||
            (a == 169 && b == 254) ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) ||
            (a == 100 && b in 64..127) ||
            (a == 198 && (b == 18 || b == 19)) ||
            (a == 192 && b == 0 && c == 0) ||
            (a == 198 && b == 51 && c == 100) ||
            (a == 203 && b == 0 && c == 113)
    }

    /** False for binary/media/document file URLs (PDF, images, video, archives, office files). */
    fun isReadableContentUrl(url: String?): Boolean {
        val s = (url ?: "").trim()
        val path = try { URI(s).path ?: "" } catch (_: Exception) { s.substringBefore('?').substringBefore('#') }
        val last = path.substringAfterLast('/').lowercase(Locale.ROOT)
        if (last.contains('.')) {
            val ext = last.substringAfterLast('.')
            if (ext in BLOCKED_EXTENSIONS) return false
        }
        return true
    }

    /** True for login / sign-in / sign-up walls that never show useful article text. */
    fun isLoginWall(url: String?): Boolean {
        val s = (url ?: "").trim().lowercase(Locale.ROOT)
        val host = try { (URI(s).host ?: "").removePrefix("www.") } catch (_: Exception) { "" }
        if (LOGIN_ONLY_HOSTS.any { host == it || host.endsWith(".$it") }) return true
        val path = try { URI(s).path ?: "" } catch (_: Exception) { s }
        return Regex("""/(login|signin|sign-in|sign_in|signup|sign-up|register|ap/signin|accounts/login|auth/login)(/|$)""").containsMatchIn(path)
    }

    /** True for search-engine result pages (never opened as articles). */
    fun isSearchEngineHost(url: String?): Boolean {
        val host = try { (URI((url ?: "").trim()).host ?: "").lowercase(Locale.ROOT).removePrefix("www.") } catch (_: Exception) { return false }
        if (host.isEmpty()) return false
        return host == "google.com" || host.startsWith("google.") ||
            host == "search.yahoo.com" || host.endsWith(".search.yahoo.com") || host == "search.yahoo.co.jp" ||
            host == "bing.com" || host == "www.bing.com" ||
            host == "duckduckgo.com" || host == "lite.duckduckgo.com" || host == "html.duckduckgo.com" ||
            host == "search.brave.com" || host == "yandex.com" || host == "search.yandex.com" ||
            host == "ecosia.org" || host == "search.aol.com"
    }

    /** True for Google News RSS redirect links (they cannot be fetched directly as articles). */
    fun isGoogleNewsRedirect(url: String?): Boolean {
        return (url ?: "").lowercase(Locale.ROOT).contains("news.google.com/rss/articles")
    }
}

/**
 * v2.6.3 — pure-JVM HTML/text/article extraction helpers for the background page reader.
 * No Android dependencies: fully unit-testable on the JVM.
 */
object PageHtml {

    private val BOILER_LINE = Regex(
        """(?i)^(skip to (content|main content|navigation)|jump to (content|navigation)|main menu|menu|search|donate|log ?in|sign ?in|sign ?up|create (an )?account|subscribe|newsletter|cookie|accept all|accept cookies|manage cookies|privacy policy|terms of (use|service)|share|advertisement|sponsored|all rights reserved|©|copyright|home|about us|contact us|follow us|read more|related articles?|recommended for you|more from|you may also like|enable javascript|javascript is required)\b"""
    )

    private val CHALLENGE_MARKERS = listOf(
        "just a moment", "checking your browser", "cf-challenge", "cf_chl", "challenge-platform",
        "enable javascript", "javascript is disabled", "please turn javascript on", "you need to enable javascript",
        "access denied", "captcha", "unusual traffic", "before you continue", "consent.google",
        "are you a robot", "verify you are human", "attention required! | cloudflare"
    )

    private val SHELL_MARKERS = listOf(
        "id=\"root\"></div>", "id='root'></div>", "id=\"app\"></div>", "id='app'></div>",
        "id=\"__next\"", "id='__next'", "__next_data__", "ng-version", "data-reactroot",
        "window.__nuxt__", "id=\"root\">", "id=\"app\">"
    )

    /** Detects the character set from BOM, Content-Type header, <meta charset> or XML encoding. */
    fun decode(bytes: ByteArray, contentType: String?): String {
        if (bytes.isEmpty()) return ""
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        var charset: java.nio.charset.Charset? = null
        Regex("""(?i)charset\s*=\s*["']?([a-zA-Z0-9_\-]+)""").find(contentType ?: "")?.let { charset = charsetFor(it.groupValues[1]) }
        if (charset == null) {
            val head = String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1)
            Regex("""(?i)<meta[^>]+charset\s*=\s*["']?([a-zA-Z0-9_\-]+)""").find(head)?.let { charset = charsetFor(it.groupValues[1]) }
            if (charset == null) {
                Regex("""(?i)<\?xml[^>]+encoding\s*=\s*["']([a-zA-Z0-9_\-]+)["']""").find(head)?.let { charset = charsetFor(it.groupValues[1]) }
            }
        }
        return try {
            String(bytes, charset ?: Charsets.UTF_8)
        } catch (_: Exception) {
            String(bytes, Charsets.UTF_8)
        }
    }

    private fun charsetFor(label: String): java.nio.charset.Charset? {
        val l = label.trim().lowercase(Locale.ROOT)
        if (l.isEmpty()) return null
        if (l == "utf8" || l == "utf-8" || l == "utf_8") return Charsets.UTF_8
        if (l == "latin1" || l == "iso-8859-1" || l == "iso8859-1") return Charsets.ISO_8859_1
        // v3.2.2 — Persian/Arabic Windows-1256 pages (common on older news sites).
        if (l == "windows-1256" || l == "windows1256" || l == "cp1256" || l == "win1256" || l == "arabic") {
            return try { java.nio.charset.Charset.forName("windows-1256") } catch (_: Exception) { null }
        }
        return try { java.nio.charset.Charset.forName(l) } catch (_: Exception) { null }
    }

    /** v3.2.2 — true when raw HTML looks like a Cloudflare/CAPTCHA/JS challenge or consent wall. */
    fun isChallenge(html: String?): Boolean {
        val lower = (html ?: "").lowercase(Locale.ROOT)
        return CHALLENGE_MARKERS.any { lower.contains(it) }
    }

    /** v3.2.2 — structured article fields pulled from JSON-LD (`application/ld+json`) blocks. */
    data class JsonLdArticle(
        val headline: String = "",
        val description: String = "",
        val datePublished: String = "",
        val articleBody: String = ""
    )

    /**
     * v3.2.2 — parses every `<script type="application/ld+json">` block (including @graph
     * arrays and nested objects) and collects the longest articleBody, headline, description
     * and datePublished. Pure JVM (org.json), safe on malformed JSON.
     */
    fun extractJsonLd(html: String?): JsonLdArticle {
        val raw = html ?: return JsonLdArticle()
        if (raw.isBlank()) return JsonLdArticle()
        var headline = ""
        var description = ""
        var date = ""
        var body = ""
        val blockRe = Regex("""(?is)<script\b[^>]*type\s*=\s*["']application/ld\+json["'][^>]*>(.*?)</script\s*>""")
        fun clean(s: String): String = Tools.decodeHtmlEntities(s.replace(Regex("""<[^>]+>"""), " ")).replace(Regex("""\s+"""), " ").trim()
        fun scan(v: Any?) {
            when (v) {
                is JSONObject -> {
                    val h = v.optString("headline", "").ifBlank { v.optString("name", "") }
                    if (v.has("articleBody") || v.has("headline") || v.has("datePublished") || v.has("@type")) {
                        val hl = clean(h)
                        if (hl.length in 2..300 && hl.length > headline.length) headline = hl
                        val d = clean(v.optString("description", ""))
                        if (d.length > description.length) description = d
                        val dp = v.optString("datePublished", "").trim()
                        if (dp.isNotBlank() && date.isBlank()) date = dp
                        val ab = clean(v.optString("articleBody", ""))
                        if (ab.length > body.length) body = ab
                    }
                    val keys = v.keys()
                    while (keys.hasNext()) scan(v.opt(keys.next()))
                }
                is org.json.JSONArray -> for (i in 0 until v.length()) scan(v.opt(i))
                is String -> { /* primitive values are read at the object level */ }
            }
        }
        for (m in blockRe.findAll(raw)) {
            var block = m.groupValues[1].trim()
            if (block.isEmpty()) continue
            // Strip CDATA wrappers / HTML comments some sites wrap around JSON-LD.
            block = block.removePrefix("<!--").removeSuffix("-->")
                .removePrefix("<![CDATA[").removeSuffix("]]>").trim()
            try {
                val parsed = JSONTokener(block).nextValue()
                scan(parsed)
            } catch (_: Throwable) { /* ignore malformed block */ }
        }
        return JsonLdArticle(headline, description, date, body)
    }

    /**
     * v3.2.2 — Readability-style article extraction: title, description, publication date and
     * clean body text, enriched by JSON-LD (articleBody/headline/description/datePublished) and
     * OpenGraph (og:title / og:description) metadata.
     */
    fun extractArticle(html: String?, url: String = "", maxChars: Int = 12000): PageContent {
        val raw = html ?: return PageContent(url)
        if (raw.isBlank()) return PageContent(url)
        val ld = extractJsonLd(raw)
        val title = extractTitle(raw).ifBlank { ld.headline }
        val description = Tools.extractMetaDescription(raw).ifBlank { ld.description }
        val date = extractPublishedDate(raw).ifBlank { Tools.normalizeDate(ld.datePublished) }
        val mainText = extractMainText(raw)
        val ldBody = ld.articleBody
        val body = when {
            ldBody.length >= 200 && ldBody.length > mainText.length -> ldBody
            mainText.isNotBlank() -> mainText
            else -> ldBody
        }
        val combined = when {
            body.isNotBlank() && body.length >= 200 -> body
            description.isBlank() -> body
            body.isBlank() -> description
            else -> body + " " + description
        }
        val text = Tools.capExcerpt(combined, maxChars)
        return PageContent(url = url, title = title, publishedDate = date, text = text, source = "http")
    }

    fun extractTitle(html: String): String {
        val s = html
        val og = Regex("""(?is)<meta\b[^>]*(?:property|name)\s*=\s*["'](?:og:title|twitter:title)["'][^>]*>""").find(s)?.value
        if (og != null) {
            val c = Regex("""(?is)\bcontent\s*=\s*(?:"([^"]*)"|'([^']*)')""").find(og)
            val raw = c?.groupValues?.let { it[1].ifBlank { it[2] } } ?: ""
            val t = Tools.decodeHtmlEntities(raw).replace(Regex("""\s+"""), " ").trim()
            if (t.isNotBlank()) return t.take(200)
        }
        val m = Regex("""(?is)<title\b[^>]*>(.*?)</title\s*>""").find(s)
        val t = m?.groupValues?.get(1)?.let { Tools.decodeHtmlEntities(it).replace(Regex("""\s+"""), " ").trim() } ?: ""
        return t.take(200)
    }

    fun extractPublishedDate(html: String): String {
        val metaNames = listOf(
            "article:published_time", "og:article:published_time", "datePublished", "datepublished",
            "date", "pubdate", "publish-date", "publish_date", "dc.date.issued", "DC.date.issued"
        )
        val metaRe = Regex("""(?is)<meta\b[^>]*>""")
        for (m in metaRe.findAll(html)) {
            val tag = m.value
            val keyMatch = Regex("""(?i)(?:property|name|itemprop)\s*=\s*["']([^"']+)["']""").find(tag) ?: continue
            val key = keyMatch.groupValues[1].trim()
            if (metaNames.none { it.equals(key, ignoreCase = true) }) continue
            val content = Regex("""(?is)\bcontent\s*=\s*(?:"([^"]*)"|'([^']*)')""").find(tag) ?: continue
            val raw = content.groupValues[1].ifBlank { content.groupValues[2] }.trim()
            val norm = Tools.normalizeDate(raw)
            if (norm.isNotBlank()) return norm
        }
        val time = Regex("""(?is)<time\b[^>]*datetime\s*=\s*["']([^"']+)["']""").find(html)
        if (time != null) {
            val norm = Tools.normalizeDate(time.groupValues[1].trim())
            if (norm.isNotBlank()) return norm
        }
        return ""
    }

    /** Removes scripts/styles/nav/footer/aside/header/forms/cookie banners/ads and returns clean prose. */
    fun extractMainText(html: String): String {
        var s = html
        s = s.replace(Regex("""(?s)<!--.*?-->"""), " ")
        for (tag in listOf("script", "style", "noscript", "svg", "template", "iframe", "canvas", "object", "embed", "nav", "footer", "aside", "header", "form", "dialog")) {
            s = s.replace(Regex("""(?is)<$tag\b[^>]*>.*?</$tag\s*>"""), " ")
        }
        // Unterminated trailing blocks (a download cut in the middle of <script>/<style>)
        for (tag in listOf("script", "style", "noscript", "svg", "template")) {
            val open = Regex("""(?is)<$tag\b[^>]*>""").find(s) ?: continue
            val close = Regex("""(?is)</$tag\s*>""").find(s, open.range.last + 1)
            if (close == null) s = s.substring(0, open.range.first)
        }
        val boiler = Regex(
            """(?is)<(div|section|aside|ul|p|span|small)\b[^>]*(?:class|id)\s*=\s*["'][^"']*(?:cookie|consent|gdpr|advert|sponsor|promo|newsletter|subscribe|signup|share-|social|related|recommend|sidebar|breadcrumb|navbar|popup|modal|paywall|banner|toolbar|menu)[^"']*["'][^>]*>.*?</\1\s*>"""
        )
        repeat(2) { s = boiler.replace(s, " ") }
        val article = Regex("""(?is)<article\b[^>]*>(.*?)</article\s*>""").findAll(s).map { it.groupValues[1] }.maxByOrNull { it.length }
        val main = Regex("""(?is)<main\b[^>]*>(.*?)</main\s*>""").findAll(s).map { it.groupValues[1] }.maxByOrNull { it.length }
        // v3.2.2 — semantic [role=main] containers (common on news sites that avoid <main>).
        val roleMain = Regex("""(?is)<(?:div|section|main|article)\b[^>]*role\s*=\s*["']main["'][^>]*>(.*?)</(?:div|section|main|article)\s*>""")
            .findAll(s).map { it.groupValues[1] }.maxByOrNull { it.length }
        val body = Regex("""(?is)<body\b[^>]*>(.*?)</body\s*>""").find(s)?.groupValues?.get(1) ?: s
        val chosen = when {
            article != null && article.length >= 200 -> article
            main != null && main.length >= 200 -> main
            roleMain != null && roleMain.length >= 200 -> roleMain
            else -> body
        }
        var t = chosen
        t = t.replace(Regex("""(?i)<(br|/p|/div|/li|/h[1-6]|/tr|/td|/th|/section|/article|/blockquote|/pre)\s*/?>"""), "\n")
        t = t.replace(Regex("""<[^>]+>"""), " ")
        t = Tools.decodeHtmlEntities(t)
        val lines = ArrayList<String>()
        val shortLines = ArrayList<String>()
        for (rawLine in t.split('\n')) {
            val line = rawLine.replace(Regex("""\s+"""), " ").trim()
            if (line.length < 12) continue
            if (BOILER_LINE.containsMatchIn(line)) continue
            if (line.startsWith("{") && line.endsWith("}")) continue
            if (line.contains("@media") || line.contains("var(--") || line.contains("function(")) continue
            if (shortLines.isNotEmpty() && shortLines.last() == line) continue
            shortLines.add(line)
            if (line.length >= 40) lines.add(line)
        }
        var joined = lines.joinToString(" ")
        if (joined.length < 80) joined = shortLines.joinToString(" ")
        return joined.replace(Regex("""\s+"""), " ").trim()
    }

    /**
     * True when raw HTML is a sparse JS shell, a Cloudflare/consent/CAPTCHA challenge page or
     * otherwise has too little readable text to ground an answer — i.e. the invisible WebView
     * should render it.
     */
    fun needsBrowserRender(html: String?, extractedText: String? = null, statusCode: Int = 200): Boolean {
        val raw = html ?: return true
        if (raw.isBlank()) return true
        val lower = raw.lowercase(Locale.ROOT)
        val textLen = extractedText?.trim()?.length ?: 0
        if (CHALLENGE_MARKERS.any { lower.contains(it) }) return true
        if (statusCode in listOf(403, 429, 503) && textLen < 400) return true
        // v3.2.2 — anything thinner than THIN_PAGE_CHARS (200) is not enough to ground an answer:
        // let the WebView / reader proxy try for a real page instead. (This also covers sparse JS
        // shells: textLen < 200 && (shell || heavy scripts), plus tiny pages with big raw HTML.)
        if (textLen < BrowserPageReader.THIN_PAGE_CHARS) return true
        return false
    }

    /** Parses an r.jina.ai reader reply (title / published time / markdown body); null on error JSON. */
    fun parseReaderResult(raw: String?, url: String, maxChars: Int = 2200): PageContent? {
        val s = raw ?: return null
        val trimmed = s.trimStart()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("{")) return null // reader error JSON (abuse / 403)
        var title = ""
        var date = ""
        val titleLine = Regex("""(?m)^Title:\s*(.+)$""").find(s)
        if (titleLine != null) title = titleLine.groupValues[1].trim().take(200)
        val dateLine = Regex("""(?m)^Published Time:\s*(.+)$""").find(s)
        if (dateLine != null) date = Tools.normalizeDate(dateLine.groupValues[1].trim())
        val text = Tools.readerMarkdownToText(s, maxChars)
        if (text.isBlank()) return null
        return PageContent(url, title, date, text, "reader")
    }
}
