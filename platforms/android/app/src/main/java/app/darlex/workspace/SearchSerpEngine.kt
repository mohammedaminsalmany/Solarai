package app.darlex.workspace

import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64
import java.util.Locale

/**
 * Solar 3.2.0 — the search-result layer shared by the on-device Google/Yahoo WebView SERP engine
 * ([BrowserPageReader.renderSerpPage]) and the HTTP/API fan-out in [AiClient.webSearch].
 *
 * Pure Kotlin (org.json only, zero Android imports) so every parser, redirect unwrapper,
 * deduplicator and ranker is verified by the JVM unit tests.
 *
 *  - Google (`/url?q=…`, `/url?url=…`), Yahoo (`r.search.yahoo.com/…/RU=…/RK=…`),
 *    Bing (`bing.com/ck/a?…&u=a1<base64url>`) and DuckDuckGo (`/l/?uddg=…`) redirect wrappers
 *    are unwrapped to the real destination URL, and tracking parameters are stripped.
 *  - Structured results: title, URL, snippet, featured answer / knowledge panel and top stories.
 *  - Dedupe by canonical host + path (scheme, `www.`, query, fragment and trailing slash ignored)
 *    and by normalized title; ranking blends query relevance, recency and domain authority.
 *  - Parsers: Google SERP HTML, Yahoo SERP HTML, Brave SERP HTML, WebView JSON payload and
 *    generic RSS 2.0 / Atom feeds (Google News, Yahoo News, Bing, BBC, NPR, TechCrunch, The
 *    Verge, Ars Technica, Hacker News, …).
 */
object SearchSerpEngine {

    const val MAX_RESULTS = 12
    const val MAX_STORIES = 5
    const val FEATURED_MAX = 700
    const val SNIPPET_MAX = 360
    const val TITLE_MAX = 180

    /** Google + Yahoo desktop/mobile result anchors are read up to this count per SERP. */
    const val SERP_MAX = 10

    /** One SERP extraction: organic results, optional featured answer and top stories. */
    data class SerpExtraction(
        val engine: String = "",
        val results: List<WebResult> = emptyList(),
        val featured: String = "",
        val topStories: List<WebResult> = emptyList()
    )

    /** One parsed RSS / Atom item (used by [NewsRepository] too). */
    data class RssItem(
        val title: String,
        val link: String,
        val description: String = "",
        val pubDate: String = "",
        val source: String = "",
        val imageUrl: String = ""
    )

    // ------------------------------------------------------------------------
    // Search URLs
    // ------------------------------------------------------------------------

    private fun enc(q: String): String = try { URLEncoder.encode(q, "UTF-8") } catch (_: Exception) { q }

    /** Google search URL for the invisible WebView (mobile Chrome UA, English, 10 results). */
    fun googleSearchUrl(query: String, num: Int = 10): String =
        "https://www.google.com/search?q=${enc(query)}&hl=en&num=$num"

    /** Yahoo search URL for the invisible WebView (mobile Chrome UA, 10 results). */
    fun yahooSearchUrl(query: String, n: Int = 10): String =
        "https://search.yahoo.com/search?p=${enc(query)}&n=$n"

    /** Brave Search HTML URL (no key; probed 429 from the sandbox IP, works on many phones). */
    fun braveSearchUrl(query: String): String = "https://search.brave.com/search?q=${enc(query)}"

    /** Engines the on-device SERP engine can render in the offscreen WebView. */
    val ENGINES: List<String> = listOf("google", "yahoo")

    fun serpUrlFor(engine: String, query: String): String? = when (engine.lowercase(Locale.ROOT)) {
        "google" -> googleSearchUrl(query)
        "yahoo" -> yahooSearchUrl(query)
        else -> null
    }

    // ------------------------------------------------------------------------
    // Redirect unwrapping + canonical keys
    // ------------------------------------------------------------------------

    private val TRACKING_PARAMS = setOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "utm_id",
        "gclid", "gbraid", "wbraid", "dclid", "fbclid", "msclkid", "yclid", "twclid",
        "mc_cid", "mc_eid", "igshid", "ref_src", "ref_url", "s_cid", "spm", "scm",
        "guccounter", "guce_referrer", "guce_referrer_sig", "ocid", "sr_share"
    )

    /** True for search-engine result pages (never a destination source themselves). */
    fun isSearchHost(host: String?): Boolean {
        val h = (host ?: "").lowercase(Locale.ROOT).removePrefix("www.")
        if (h.isEmpty()) return false
        return h == "google.com" || h.endsWith(".google.com") || h.startsWith("google.") ||
            h == "search.yahoo.com" || h.endsWith(".search.yahoo.com") ||
            h == "search.brave.com" || h == "bing.com" || h == "duckduckgo.com" ||
            h == "lite.duckduckgo.com" || h == "html.duckduckgo.com" || h == "yandex.com" ||
            h == "search.yandex.com" || h == "ecosia.org" || h == "search.aol.com" ||
            h == "startpage.com" || h == "search.marcia.com"
    }

    fun hostOf(url: String?): String {
        val u = (url ?: "").trim()
        if (u.isEmpty()) return ""
        val h = try { java.net.URI(u).host ?: "" } catch (_: Exception) {
            Regex("""^[a-zA-Z][a-zA-Z0-9+.-]*://([^/:?#]+)""").find(u)?.groupValues?.getOrNull(1) ?: ""
        }
        return h.lowercase(Locale.ROOT).removePrefix("www.")
    }

    private fun urlDecode(s: String): String = try { URLDecoder.decode(s, "UTF-8") } catch (_: Exception) { s }

    /**
     * Unwraps Google /url?q=, /url?url=, Yahoo r.search.yahoo.com/…/RU=…/RK=…, Bing ck/a u=a1…
     * and DuckDuckGo uddg= redirect wrappers to the real destination URL. Relative `//host/…`
     * links become https. Returns "" when the input cannot be a destination.
     */
    fun unwrapRedirect(raw: String?): String {
        var u = Tools.decodeHtmlEntities((raw ?: "").trim())
        if (u.isEmpty()) return ""
        if (u.startsWith("//")) u = "https:" + u
        if (u.startsWith("/url?")) u = "https://www.google.com" + u
        if (u.startsWith("/search?")) return ""
        val lower = u.lowercase(Locale.ROOT)

        // Google: google.*/url?q=<dest>&… or /url?url=<dest>
        if (lower.contains("google.") && (lower.contains("/url?") || lower.contains("/url/?"))) {
            val q = paramValue(u, "q") ?: paramValue(u, "url")
            if (!q.isNullOrBlank() && (q.startsWith("http://") || q.startsWith("https://"))) u = q
        }
        // Yahoo: r.search.yahoo.com/…/RU=<dest>/RK=…
        if (lower.contains("search.yahoo.com") || lower.contains("r.search.yahoo.com")) {
            val m = Regex("""(?:[?&/;]|^)RU=([^/&]+)""").find(u)
            if (m != null) {
                val d = urlDecode(m.groupValues[1])
                if (d.startsWith("http")) u = d
            }
        }
        // Bing: bing.com/ck/a?…&u=a1<base64url>
        if ((lower.contains("bing.com/ck/") || lower.contains("bing.com/aclick")) ) {
            val uParam = paramValue(u, "u")
            if (uParam != null && uParam.startsWith("a1")) {
                val b64 = uParam.substring(2).padToBase64()
                try {
                    val d = String(Base64.getUrlDecoder().decode(b64), Charsets.UTF_8)
                    if (d.startsWith("http")) u = d
                } catch (_: Exception) {}
            }
        }
        // DuckDuckGo: /l/?uddg=<dest> or y.js?u3=…
        if (lower.contains("duckduckgo.com")) {
            val d = paramValue(u, "uddg")
            if (!d.isNullOrBlank() && d.startsWith("http")) u = d
        }
        // Google News article redirect: keep as-is (the browser follows it to the publisher).
        return u.trim()
    }

    private fun String.padToBase64(): String {
        val pad = (4 - length % 4) % 4
        return this + "=".repeat(pad)
    }

    private fun paramValue(url: String, name: String): String? {
        val q = url.substringAfter('?', "")
        if (q.isEmpty()) return null
        for (part in q.split('&')) {
            val k = part.substringBefore('=')
            if (k == name) return urlDecode(part.substringAfter('=', ""))
        }
        return null
    }

    /** Removes tracking query parameters from a destination URL. */
    fun stripTracking(url: String): String {
        val base = url.substringBefore('#')
        val qi = base.indexOf('?')
        if (qi < 0) return base
        val path = base.substring(0, qi)
        val kept = base.substring(qi + 1).split('&').filter { part ->
            val k = part.substringBefore('=').lowercase(Locale.ROOT)
            k.isNotEmpty() && k !in TRACKING_PARAMS && !k.startsWith("utm_")
        }
        return if (kept.isEmpty()) path else path + "?" + kept.joinToString("&")
    }

    /**
     * Full cleaning of one result URL: redirect unwrap → https normalize → tracking strip →
     * validation (http/https, public-looking host, not a search-engine page). Null when unusable.
     */
    fun cleanResultUrl(raw: String?): String? {
        var u = unwrapRedirect(raw)
        if (u.isEmpty()) return null
        if (u.startsWith("//")) u = "https:" + u
        if (u.startsWith("/")) return null
        if (!u.startsWith("http://") && !u.startsWith("https://")) return null
        u = stripTracking(u)
        val host = hostOf(u)
        if (host.isEmpty() || !host.contains('.')) return null
        if (isSearchHost(host)) return null
        if (host == "accounts.google.com" || host == "policies.google.com" || host.endsWith("googleadservices.com")) return null
        return u
    }

    /** Canonical dedupe key: lower-case host (no www.) + path (no trailing slash, no query/fragment). */
    fun canonicalKey(url: String?): String {
        val u = (url ?: "").trim()
        if (u.isEmpty()) return ""
        val host = hostOf(u).removePrefix("www.")
        val path = try { java.net.URI(u).rawPath ?: "" } catch (_: Exception) {
            u.substringAfter("://", "").substringAfter('/', "").substringBefore('?').substringBefore('#').let { "/$it" }
        }
        return host + "/" + path.trim('/').lowercase(Locale.ROOT)
    }

    private fun titleKey(title: String): String =
        title.lowercase(Locale.ROOT).replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

    // ------------------------------------------------------------------------
    // Authority + ranking
    // ------------------------------------------------------------------------

    private val AUTHORITY: List<Pair<String, Double>> = listOf(
        "wikipedia.org" to 2.4, "britannica.com" to 1.8, "reuters.com" to 2.2, "apnews.com" to 2.1,
        "bbc.com" to 2.0, "bbc.co.uk" to 2.0, "nytimes.com" to 1.9, "theguardian.com" to 1.8,
        "washingtonpost.com" to 1.7, "aljazeera.com" to 1.6, "bloomberg.com" to 1.8,
        "cnn.com" to 1.5, "npr.org" to 1.7, "nature.com" to 2.2, "science.org" to 2.1,
        "nih.gov" to 2.1, "who.int" to 2.0, "nasa.gov" to 2.0, "cdc.gov" to 2.0,
        "arxiv.org" to 1.7, "harvard.edu" to 1.7, "mit.edu" to 1.7,
        "theverge.com" to 1.4, "techcrunch.com" to 1.4, "arstechnica.com" to 1.5,
        "wired.com" to 1.4, "stackoverflow.com" to 1.3, "github.com" to 1.2,
        "news.ycombinator.com" to 1.0, "reddit.com" to 0.6, "imdb.com" to 0.8,
        "espn.com" to 1.3, "cnbc.com" to 1.4, "yahoo.com" to 1.0, "finance.yahoo.com" to 1.5,
        "open-meteo.com" to 0.0, "wttr.in" to 0.0, "coingecko.com" to 0.0, "exchangerate-api.com" to 0.0
    )

    /** Domain authority boost (0..2.4) for ranking; official .gov / .edu hosts get a base boost. */
    fun authorityOf(url: String?): Double {
        val h = hostOf(url)
        if (h.isEmpty()) return 0.0
        for ((suffix, boost) in AUTHORITY) {
            if (h == suffix || h.endsWith("." + suffix)) return boost
        }
        if (h.endsWith(".gov") || h.endsWith(".gov.uk") || h.endsWith(".mil")) return 1.9
        if (h.endsWith(".edu") || h.endsWith(".ac.uk")) return 1.5
        if (h.endsWith(".org")) return 0.4
        return 0.0
    }

    private val STOPWORDS = setOf(
        "the", "and", "for", "with", "from", "that", "this", "what", "when", "where", "which",
        "who", "how", "why", "are", "was", "were", "will", "would", "can", "could", "should",
        "about", "into", "than", "then", "them", "they", "their", "there", "here", "have", "has",
        "had", "not", "but", "you", "your", "our", "out", "all", "any", "its", "it's", "does",
        "did", "doing", "of", "in", "on", "to", "is", "a", "an", "as", "at", "by", "or", "be"
    )

    private fun queryTerms(query: String): List<String> =
        query.lowercase(Locale.ROOT).split(Regex("""[^\p{L}\p{N}]+"""))
            .filter { it.length > 2 && it !in STOPWORDS }.distinct()

    private fun recencyBoost(date: String, nowMillis: Long): Double {
        if (date.isBlank()) return 0.0
        val d = Tools.parseDate(date) ?: return 0.0
        val ageH = (nowMillis - d.time) / 3_600_000.0
        return when {
            ageH < -24.0 -> 0.0
            ageH <= 6 -> 3.4
            ageH <= 24 -> 3.0
            ageH <= 72 -> 2.2
            ageH <= 24 * 7 -> 1.5
            ageH <= 24 * 31 -> 0.8
            ageH <= 24 * 365 -> 0.0
            else -> -0.6
        }
    }

    /**
     * Deduplicates by canonical host+path and normalized title, then ranks by query relevance
     * (title terms weigh most), recency and domain authority. Live structured-data results
     * (weather, crypto, FX, stock quotes) always stay on top.
     */
    fun rank(
        query: String,
        results: List<WebResult>,
        max: Int = MAX_RESULTS,
        nowMillis: Long = System.currentTimeMillis()
    ): List<WebResult> {
        if (results.isEmpty() || max <= 0) return emptyList()
        val terms = queryTerms(query)
        val newsy = Tools.isNewsQuery(query)
        val qLower = query.lowercase(Locale.ROOT)
        data class Scored(val r: WebResult, val idx: Int, val score: Double)

        val scored = ArrayList<Scored>(results.size)
        for ((idx, r) in results.withIndex()) {
            var score = 0.0
            val titleHay = r.title.lowercase(Locale.ROOT)
            val bodyHay = (r.snippet + " " + r.excerpt).lowercase(Locale.ROOT)
            val urlHay = r.url.lowercase(Locale.ROOT)
            var matched = 0
            for (t in terms) {
                if (titleHay.contains(t)) { score += 2.4; matched++ }
                else if (bodyHay.contains(t)) { score += 0.9; matched++ }
                else if (urlHay.contains(t)) { score += 0.4; matched++ }
            }
            if (terms.isNotEmpty() && matched == terms.size) score += 1.5
            if (qLower.isNotBlank() && titleHay.contains(qLower)) score += 1.2
            score += recencyBoost(r.date, nowMillis)
            score += authorityOf(r.url)
            if (r.excerpt.isNotBlank()) score += 0.5
            when (r.source) {
                "Open-Meteo", "wttr.in", "CoinGecko", "ExchangeRate-API", "Yahoo Finance" -> score += 8.0
            }
            if (newsy && r.url.contains("news.google.com/rss/articles")) score += 4.0
            if (newsy && (r.date.isNotBlank())) score += 0.6
            scored.add(Scored(r, idx, score))
        }
        scored.sortWith(compareByDescending<Scored> { it.score }.thenBy { it.idx })
        val out = ArrayList<WebResult>()
        val seenKey = HashSet<String>()
        val seenTitle = HashSet<String>()
        for (s in scored) {
            val key = canonicalKey(s.r.url)
            val tk = titleKey(s.r.title)
            if (key.isNotEmpty() && !seenKey.add(key)) continue
            if (tk.isNotEmpty() && !seenTitle.add(tk)) continue
            out.add(s.r)
            if (out.size >= max) break
        }
        return out
    }

    /** Deduplicates a list by canonical host+path, keeping the first occurrence. */
    fun dedupe(results: List<WebResult>): List<WebResult> {
        val out = ArrayList<WebResult>()
        val seen = HashSet<String>()
        for (r in results) {
            val k = canonicalKey(r.url)
            if (k.isNotEmpty() && !seen.add(k)) continue
            out.add(r)
        }
        return out
    }

    // ------------------------------------------------------------------------
    // Merging SERP extractions
    // ------------------------------------------------------------------------

    fun merge(extractions: List<SerpExtraction>): SerpExtraction {
        val results = ArrayList<WebResult>()
        val stories = ArrayList<WebResult>()
        var featured = ""
        var engine = ""
        for (e in extractions) {
            if (e.engine.isNotBlank() && engine.isEmpty()) engine = e.engine
            if (featured.isEmpty() && e.featured.isNotBlank()) featured = e.featured.take(FEATURED_MAX)
            results.addAll(e.results)
            stories.addAll(e.topStories)
        }
        return SerpExtraction(
            engine = engine,
            results = dedupe(results),
            featured = featured,
            topStories = dedupe(stories).take(MAX_STORIES)
        )
    }

    // ------------------------------------------------------------------------
    // SERP JSON payload from the offscreen WebView
    // ------------------------------------------------------------------------

    /**
     * Turns the raw JSON string produced by the WebView SERP extractor
     * (`{results:[{title,url,snippet}], featured, stories:[{title,url,source}]}`) into a clean
     * [SerpExtraction]: redirect wrappers removed, search hosts dropped, duplicates collapsed.
     */
    fun fromJsPayload(raw: String?, engine: String, max: Int = SERP_MAX): SerpExtraction {
        if (raw.isNullOrBlank()) return SerpExtraction(engine)
        var text = raw.trim()
        if (text.startsWith("\"")) {
            // evaluateJavascript returns a JSON-encoded string literal: decode it once.
            try {
                text = org.json.JSONTokener(text).nextValue() as? String ?: return SerpExtraction(engine)
            } catch (_: Exception) { return SerpExtraction(engine) }
        }
        if (text.isBlank() || text == "null") return SerpExtraction(engine)
        return try {
            val o = JSONObject(text)
            val results = ArrayList<WebResult>()
            val arr = o.optJSONArray("results")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    if (results.size >= max) break
                    val item = arr.optJSONObject(i) ?: continue
                    val url = cleanResultUrl(item.optString("url", "")) ?: continue
                    val title = Tools.stripHtmlTags(item.optString("title", "")).trim().take(TITLE_MAX)
                    if (title.length < 4) continue
                    val snippet = Tools.stripHtmlTags(item.optString("snippet", "")).trim().take(SNIPPET_MAX)
                    val source = Tools.sourceNameForUrl(url)
                    results.add(WebResult(title, url, snippet, "", source, ""))
                }
            }
            val stories = ArrayList<WebResult>()
            val sArr = o.optJSONArray("stories")
            if (sArr != null) {
                for (i in 0 until sArr.length()) {
                    if (stories.size >= MAX_STORIES) break
                    val item = sArr.optJSONObject(i) ?: continue
                    val url = cleanResultUrl(item.optString("url", "")) ?: continue
                    val title = Tools.stripHtmlTags(item.optString("title", "")).trim().take(TITLE_MAX)
                    if (title.length < 6) continue
                    val src = item.optString("source", "").trim().ifBlank { Tools.sourceNameForUrl(url) }
                    stories.add(WebResult(title, url, "", "", src, ""))
                }
            }
            val featured = Tools.stripHtmlTags(o.optString("featured", "")).trim().take(FEATURED_MAX)
            SerpExtraction(
                engine = engine,
                results = dedupe(results),
                featured = featured,
                topStories = dedupe(stories).take(MAX_STORIES)
            )
        } catch (_: Exception) {
            SerpExtraction(engine)
        }
    }

    // ------------------------------------------------------------------------
    // HTML SERP parsers (Google / Yahoo / Brave)
    // ------------------------------------------------------------------------

    private fun stripTags(s: String?): String = Tools.stripHtmlTags(s ?: "").replace(Regex("""\s+"""), " ").trim()

    private fun looksLikeSerp(html: String?): Boolean {
        val s = html ?: return false
        return s.length > 400 && (s.contains("<a ", ignoreCase = true) || s.contains("<h3", ignoreCase = true))
    }

    /**
     * Google result HTML (mobile or desktop) → structured results. Handles `/url?q=…` and
     * direct `https://` anchors, `<h3>` titles, nearby snippet text, featured snippet blocks and
     * the "Top stories" carousel.
     */
    fun parseGoogleHtml(html: String?, max: Int = SERP_MAX): SerpExtraction {
        val s = html ?: return SerpExtraction("google")
        if (!looksLikeSerp(s)) return SerpExtraction("google")
        val out = ArrayList<WebResult>()
        val seen = HashSet<String>()

        // Featured snippet / knowledge panel text.
        var featured = ""
        val featRe = Regex(
            """(?is)<(?:div|blockquote)\b[^>]*class=["'][^"']*(?:IZ6rdc|hgKRef|kno-|KPqe[^"']*|xpdopen|featured)[^"']*["'][^>]*>(.*?)</(?:div|blockquote)>"""
        )
        for (m in featRe.findAll(s)) {
            val t = stripTags(m.groupValues[1])
            if (t.length in 40..FEATURED_MAX) { featured = t; break }
        }

        // Organic results: <a href="/url?q=…"> or direct links that contain a heading or bold title.
        val anchorRe = Regex(
            """(?is)<a\b[^>]*href=["']((?:/url\?[^"']+)|(?:https?://[^"']+))["'][^>]*>(.*?)</a>"""
        )
        for (m in anchorRe.findAll(s)) {
            if (out.size >= max) break
            val href = m.groupValues[1]
            val url = cleanResultUrl(href) ?: continue
            val inner = m.groupValues[2]
            val h3 = Regex("""(?is)<h3\b[^>]*>(.*?)</h3>""").find(inner)?.let { stripTags(it.groupValues[1]) } ?: ""
            // A direct (non-/url?q=) anchor only counts as an organic result when it carries an
            // <h3> heading; this skips the "Top stories" carousel anchors (handled separately).
            if (h3.isBlank() && !href.startsWith("/url?")) continue
            val title = (h3.ifBlank { stripTags(inner) }).take(TITLE_MAX)
            if (title.length < 8 || title.length > TITLE_MAX) continue
            if (!seen.add(canonicalKey(url))) continue
            // Snippet: first text container right after the anchor (bounded window).
            val windowStart = m.range.last + 1
            val window = s.substring(windowStart, minOf(s.length, windowStart + 1400))
            val snip = Regex("""(?is)<(?:div|span|p)\b[^>]*>(.*?)</(?:div|span|p)>""").findAll(window)
                .map { stripTags(it.groupValues[1]) }
                .firstOrNull { it.length >= 40 && it.length <= 520 && !it.startsWith("http") }
                ?: ""
            out.add(WebResult(title, url, snip.take(SNIPPET_MAX), "", Tools.sourceNameForUrl(url), ""))
        }

        // Top stories carousel.
        val stories = ArrayList<WebResult>()
        val secRe = Regex("""(?is)<g-section-with-header\b[^>]*>(.*?)</g-section-with-header>""")
        for (sec in secRe.findAll(s)) {
            val block = sec.groupValues[1]
            for (am in Regex("""(?is)<a\b[^>]*href=["']([^"']+)["'][^>]*>(.*?)</a>""").findAll(block)) {
                if (stories.size >= MAX_STORIES) break
                val url = cleanResultUrl(am.groupValues[1]) ?: continue
                val title = stripTags(am.groupValues[2]).take(TITLE_MAX)
                if (title.length < 12) continue
                stories.add(WebResult(title, url, "", "", Tools.sourceNameForUrl(url), ""))
            }
            if (stories.isNotEmpty()) break
        }

        return SerpExtraction(
            engine = "google",
            results = dedupe(out),
            featured = featured,
            topStories = dedupe(stories).take(MAX_STORIES)
        )
    }

    /**
     * Yahoo result HTML → structured results. Reads `div.algo` cards: `h3 a` for the title and
     * URL (unwrapping `r.search.yahoo.com/…RU=…`), and `compText` / `<p>` for the snippet. Falls
     * back to any heading anchor with a Yahoo redirect wrapper.
     */
    fun parseYahooHtml(html: String?, max: Int = SERP_MAX): SerpExtraction {
        val s = html ?: return SerpExtraction("yahoo")
        if (!looksLikeSerp(s)) return SerpExtraction("yahoo")
        val out = ArrayList<WebResult>()
        val anchorRe = Regex("""(?is)<h3\b[^>]*>\s*<a\b[^>]*href=["']([^"']+)["'][^>]*>(.*?)</a>""")
        val matches = anchorRe.findAll(s).toList()
        for ((idx, m) in matches.withIndex()) {
            if (out.size >= max) break
            val url = cleanResultUrl(m.groupValues[1]) ?: continue
            val title = stripTags(m.groupValues[2]).take(TITLE_MAX)
            if (title.length < 6) continue
            val start = m.range.last + 1
            val end = if (idx + 1 < matches.size) matches[idx + 1].range.first else minOf(s.length, start + 4000)
            val window = if (start < end) s.substring(start, end) else ""
            val snippet = Regex("""(?is)<(?:div|p|span)\b[^>]*class=["'][^"']*(?:compText|snippet|abstract|Text)[^"']*["'][^>]*>(.*?)</(?:div|p|span)>""")
                .find(window)?.let { stripTags(it.groupValues[1]) }
                ?: Regex("""(?is)<p\b[^>]*>(.*?)</p>""").find(window)?.let { stripTags(it.groupValues[1]) }
                ?: ""
            out.add(WebResult(title, url, snippet.take(SNIPPET_MAX), "", Tools.sourceNameForUrl(url), ""))
        }
        // Featured answer: Yahoo "featured" / instant-answer blocks.
        val featured = Regex("""(?is)<div\b[^>]*class=["'][^"']*(?:Featured|featured|instant-answer|cardReg)[^"']*["'][^>]*>(.*?)</div>""")
            .find(s)?.let { stripTags(it.groupValues[1]) }?.take(FEATURED_MAX) ?: ""
        return SerpExtraction("yahoo", dedupe(out), featured, emptyList())
    }

    /**
     * Brave Search HTML → structured results. Brave renders each web result with a
     * `data-type="web"` block, an external result anchor, a `.title` node and a
     * `.snippet-description` / `.snippet` node. Falls back to external anchors with a heading.
     */
    fun parseBraveHtml(html: String?, max: Int = SERP_MAX): SerpExtraction {
        val s = html ?: return SerpExtraction("brave")
        if (!looksLikeSerp(s)) return SerpExtraction("brave")
        val out = ArrayList<WebResult>()
        val seen = HashSet<String>()
        val blockRe = Regex("""(?is)<div\b[^>]*data-type=["']web["'][^>]*>(.*?)(?=<div\b[^>]*data-type=["']|$)""")
        for (bm in blockRe.findAll(s)) {
            if (out.size >= max) break
            val block = bm.groupValues[1]
            val a = Regex("""(?is)<a\b[^>]*href=["'](https?://[^"']+)["'][^>]*>(.*?)</a>""").find(block) ?: continue
            val url = cleanResultUrl(a.groupValues[1]) ?: continue
            if (!seen.add(canonicalKey(url))) continue
            val title = Regex("""(?is)<div\b[^>]*class=["'][^"']*title[^"']*["'][^>]*>(.*?)</div>""")
                .find(block)?.let { stripTags(it.groupValues[1]) }
                ?.ifBlank { stripTags(a.groupValues[2]) } ?: continue
            if (title.length < 6) continue
            val snippet = Regex("""(?is)<div\b[^>]*class=["'][^"']*snippet[^"']*["'][^>]*>(.*?)</div>""")
                .find(block)?.let { stripTags(it.groupValues[1]) }?.take(SNIPPET_MAX) ?: ""
            out.add(WebResult(title.take(TITLE_MAX), url, snippet, "", Tools.sourceNameForUrl(url), ""))
        }
        if (out.isEmpty()) {
            // Generic fallback: any external anchor with readable anchor text.
            val anchorRe = Regex("""(?is)<a\b[^>]*href=["'](https?://[^"']+)["'][^>]*>(.*?)</a>""")
            for (m in anchorRe.findAll(s)) {
                if (out.size >= max) break
                val url = cleanResultUrl(m.groupValues[1]) ?: continue
                if (!seen.add(canonicalKey(url))) continue
                val title = stripTags(m.groupValues[2])
                if (title.length < 14 || title.length > TITLE_MAX) continue
                out.add(WebResult(title, url, "", "", Tools.sourceNameForUrl(url), ""))
            }
        }
        return SerpExtraction("brave", dedupe(out), "", emptyList())
    }

    // ------------------------------------------------------------------------
    // RSS 2.0 / Atom parsing (Google News, Yahoo News, Bing, BBC, NPR, TechCrunch, …)
    // ------------------------------------------------------------------------

    private fun tagText(block: String, tag: String): String {
        val m = Regex("<" + tag + "\\b[^>]*>(.*?)</" + tag + ">", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(block)
            ?: return ""
        return m.groupValues[1].trim().removePrefix("<![CDATA[").removeSuffix("]]>").trim()
    }

    private fun tagAttr(block: String, tag: String, attr: String): String {
        val m = Regex("<" + tag + "\\b[^>]*\\b" + attr + "=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).find(block) ?: return ""
        return Tools.decodeHtmlEntities(m.groupValues[1]).trim()
    }

    /** Extracts a representative image URL from an RSS item (media:content / media:thumbnail / enclosure / img). */
    fun rssImage(block: String): String {
        val candidates = listOf(
            tagAttr(block, "media:content", "url"),
            tagAttr(block, "media:thumbnail", "url"),
            tagAttr(block, "enclosure", "url"),
            Regex("""(?is)<img\b[^>]*src=["']([^"']+)["']""").find(tagText(block, "content:encoded").ifBlank { tagText(block, "description") })?.groupValues?.get(1) ?: ""
        )
        for (c in candidates) {
            val u = Tools.decodeHtmlEntities(c).trim()
            if (u.startsWith("http://") || u.startsWith("https://")) return u
        }
        return ""
    }

    /**
     * Parses an RSS 2.0 feed (or an Atom feed when no `<item>` blocks exist) into [RssItem]s.
     * Titles are HTML-stripped, Google-News " - Source" suffixes removed, dates normalized.
     */
    fun parseRssItems(xml: String?, sourceFallback: String = "", max: Int = 20): List<RssItem> {
        val s = xml ?: return emptyList()
        if (s.isBlank()) return emptyList()
        val out = ArrayList<RssItem>()
        val itemRe = Regex("""<item\b[^>]*>(.*?)</item>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val items = itemRe.findAll(s).toList()
        if (items.isNotEmpty()) {
            for (m in items) {
                if (out.size >= max) break
                val block = m.groupValues[1]
                val rawTitle = stripTags(tagText(block, "title"))
                val link = Tools.decodeHtmlEntities(tagText(block, "link")).trim().ifBlank { tagAttr(block, "link", "href") }
                if (rawTitle.isBlank() || link.isBlank()) continue
                var source = stripTags(tagText(block, "source")).ifBlank { sourceFallback }
                if (source.isBlank() || source == "Bing" || source == "Google News") source = Tools.sourceNameForUrl(link)
                var title = rawTitle
                if (source.isNotBlank() && title.endsWith(" - $source")) title = title.removeSuffix(" - $source").trim()
                val desc = stripTags(tagText(block, "description").ifBlank { tagText(block, "content:encoded") })
                val rawDate = tagText(block, "pubDate").ifBlank { tagText(block, "dc:date") }
                    .ifBlank { tagText(block, "published") }.ifBlank { tagText(block, "updated") }
                out.add(RssItem(title, link, desc.take(SNIPPET_MAX), Tools.normalizeDate(rawDate), source, rssImage(block)))
            }
            return out
        }
        // Atom (<entry> with <link href="…">).
        val entryRe = Regex("""<entry\b[^>]*>(.*?)</entry>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        for (m in entryRe.findAll(s)) {
            if (out.size >= max) break
            val block = m.groupValues[1]
            val title = stripTags(tagText(block, "title"))
            var link = tagAttr(block, "link", "href")
            if (link.isBlank()) link = tagText(block, "link")
            if (title.isBlank() || link.isBlank()) continue
            val desc = stripTags(tagText(block, "summary").ifBlank { tagText(block, "content") })
            val date = Tools.normalizeDate(tagText(block, "published").ifBlank { tagText(block, "updated") })
            val source = sourceFallback.ifBlank { Tools.sourceNameForUrl(link) }
            out.add(RssItem(title, Tools.decodeHtmlEntities(link).trim(), desc.take(SNIPPET_MAX), date, source, rssImage(block)))
        }
        return out
    }

    /** Generic RSS parser returning [WebResult]s (kept name-compatible with older collectors). */
    fun parseRss(xml: String?, max: Int = 8, sourceFallback: String = ""): List<WebResult> =
        parseRssItems(xml, sourceFallback, max).map { WebResult(it.title.take(TITLE_MAX), it.link, it.description, it.pubDate, it.source, "") }
}
