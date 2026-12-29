package app.darlex.workspace

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Solar 3.4.1 — one story from the worldwide news engine.
 *
 * Everything user-facing is ASCII 0-9. [domain] is the publisher host used for the real favicon,
 * [region] the [NewsRegions] id and [language] the ISO language of the publisher feed.
 */
data class NewsArticle(
    val id: String = "",
    val title: String = "",
    val url: String = "",
    val source: String = "",
    val category: String = NewsCategories.TOP,
    val publishedAt: Long = 0L,
    val snippet: String = "",
    val imageUrl: String = "",
    val domain: String = "",
    val region: String = "",
    val language: String = ""
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("id", id)
            o.put("title", title)
            o.put("url", url)
            o.put("source", source)
            o.put("category", category)
            o.put("publishedAt", publishedAt)
            if (snippet.isNotBlank()) o.put("snippet", snippet)
            if (imageUrl.isNotBlank()) o.put("imageUrl", imageUrl)
            if (domain.isNotBlank()) o.put("domain", domain)
            if (region.isNotBlank()) o.put("region", region)
            if (language.isNotBlank()) o.put("language", language)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject?): NewsArticle? {
            if (o == null) return null
            val title = o.optString("title", "").trim()
            val url = o.optString("url", "").trim()
            if (title.isEmpty() || url.isEmpty()) return null
            if (!url.startsWith("http://") && !url.startsWith("https://")) return null
            return NewsArticle(
                id = o.optString("id", "").ifBlank { NewsRepository.idFor(url) },
                title = title.take(220),
                url = url,
                source = o.optString("source", "").trim().ifBlank { Tools.sourceNameForUrl(url) },
                category = NewsCategories.normalize(o.optString("category", NewsCategories.TOP)),
                publishedAt = o.optLong("publishedAt", 0L),
                snippet = o.optString("snippet", "").trim().take(NewsRepository.SNIPPET_MAX),
                imageUrl = o.optString("imageUrl", "").trim(),
                domain = o.optString("domain", "").trim(),
                region = o.optString("region", "").trim(),
                language = o.optString("language", "").trim()
            )
        }
    }
}

/**
 * The eight Daily News category chips: Top, World, Tech, Business, Science, Sports, Health, Culture.
 * `TECHNOLOGY` keeps its 3.2.0 id (`"technology"`) so saved caches and older callers stay valid.
 */
object NewsCategories {
    const val TOP = "top"
    const val WORLD = "world"
    const val TECHNOLOGY = "technology"
    const val TECH = TECHNOLOGY
    const val BUSINESS = "business"
    const val SCIENCE = "science"
    const val SPORTS = "sports"
    const val HEALTH = "health"
    const val CULTURE = "culture"

    data class Category(val id: String, val label: String)

    val ALL: List<Category> = listOf(
        Category(TOP, "Top"),
        Category(WORLD, "World"),
        Category(TECHNOLOGY, "Tech"),
        Category(BUSINESS, "Business"),
        Category(SCIENCE, "Science"),
        Category(SPORTS, "Sports"),
        Category(HEALTH, "Health"),
        Category(CULTURE, "Culture")
    )
    val IDS: List<String> = ALL.map { it.id }

    fun isValid(id: String?): Boolean = id != null && id in IDS

    fun normalize(id: String?): String {
        val raw = (id ?: "").trim().lowercase(Locale.ROOT)
        return when {
            raw in IDS -> raw
            raw == "tech" -> TECHNOLOGY
            raw == "sport" -> SPORTS
            raw == "arts" || raw == "entertainment" -> CULTURE
            else -> TOP
        }
    }

    fun labelFor(id: String?): String = ALL.firstOrNull { it.id == normalize(id) }?.label ?: "Top"

    /** Maps a free-form topic / feed tag / URL / headline to one of the eight categories. */
    fun classify(rawTopic: String?, sourceUrl: String? = null): String {
        val t = (rawTopic ?: "").lowercase(Locale.ROOT)
        val u = (sourceUrl ?: "").lowercase(Locale.ROOT)
        val hay = "$t $u"
        return when {
            hay.contains("sport") || hay.contains("football") || hay.contains("basketball") ||
                hay.contains("soccer") || hay.contains("nba") || hay.contains("nfl") || hay.contains("tennis") ||
                hay.contains("olympic") || hay.contains("cricket") || hay.contains("formula 1") -> SPORTS
            hay.contains("health") || hay.contains("medical") || hay.contains("medicine") ||
                hay.contains("vaccine") || hay.contains("disease") || hay.contains("cancer") ||
                hay.contains("virus") || hay.contains("covid") || hay.contains("hospital") ||
                hay.contains("doctor") || hay.contains("wellness") || hay.contains("mental health") ||
                hay.contains("fitness") || hay.contains("nutrition") -> HEALTH
            hay.contains("culture") || hay.contains("entertainment") || hay.contains("film") ||
                hay.contains("movie") || hay.contains("music") || hay.contains("book") ||
                hay.contains("literature") || hay.contains("theatre") || hay.contains("theater") ||
                hay.contains("celebrity") || hay.contains("fashion") || hay.contains("art ") ||
                hay.contains("arts") || hay.contains("design") || hay.contains("television") -> CULTURE
            hay.contains("business") || hay.contains("econom") || hay.contains("finance") ||
                hay.contains("market") || hay.contains("stock") || hay.contains("money") ||
                hay.contains("company") || hay.contains("startup") -> BUSINESS
            hay.contains("science") || hay.contains("environment") || hay.contains("climate") ||
                hay.contains("space") || hay.contains("nature") || hay.contains("energy") ||
                hay.contains("physics") || hay.contains("biology") || hay.contains("research") ||
                hay.contains("nasa") || hay.contains("spaceflight") -> SCIENCE
            hay.contains("tech") || hay.contains("verge") || hay.contains("arstechnica") ||
                hay.contains("hacker news") || hay.contains("hnrss") || hay.contains("ycombinator") ||
                hay.contains("ai") || hay.contains("software") || hay.contains("android") ||
                hay.contains("apple") || hay.contains("gadget") || hay.contains("deepmind") -> TECHNOLOGY
            hay.contains("world") || hay.contains("international") || hay.contains("global") ||
                hay.contains("politics") || hay.contains("foreign") -> WORLD
            else -> TOP
        }
    }
}

/** Solar 3.4.1 — one worldwide news request: category chip + region / country edition + publisher + search + page. */
data class NewsRequest(
    val category: String = NewsCategories.TOP,
    val region: String = NewsRegions.GLOBAL,
    val edition: String = "",
    val publisher: String = "",
    val query: String = "",
    val page: Int = 1
) {
    fun normalized(): NewsRequest {
        val cat = NewsCategories.normalize(category)
        val reg = NewsRegions.normalize(region)
        val ed = GlobalNewsCatalog.editionByCountry(edition)?.id ?: ""
        val pub = publisher.trim().take(60)
        val q = GlobalNewsCatalog.sanitizeQuery(query)
        return NewsRequest(cat, reg, ed, pub, q, page.coerceIn(1, 50))
    }

    val isSearch: Boolean get() = query.isNotBlank()
}

/** Real live counters for one batch — never an invented number. */
data class NewsStats(
    val feedsTried: Int = 0,
    val feedsOk: Int = 0,
    val aggregatorsTried: Int = 0,
    val aggregatorsOk: Int = 0,
    val rawStories: Int = 0,
    val uniqueStories: Int = 0,
    val publishers: Int = 0,
    val fetchedAt: Long = 0L,
    val fromCache: Boolean = false,
    val liveSources: List<String> = emptyList()
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("feedsTried", feedsTried); o.put("feedsOk", feedsOk)
            o.put("aggregatorsTried", aggregatorsTried); o.put("aggregatorsOk", aggregatorsOk)
            o.put("rawStories", rawStories); o.put("uniqueStories", uniqueStories)
            o.put("publishers", publishers); o.put("fetchedAt", fetchedAt)
            val arr = JSONArray(); for (s in liveSources.take(40)) arr.put(s); o.put("liveSources", arr)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject?): NewsStats {
            if (o == null) return NewsStats()
            val src = ArrayList<String>()
            o.optJSONArray("liveSources")?.let { a -> for (i in 0 until a.length()) a.optString(i).takeIf { it.isNotBlank() }?.let { src.add(it) } }
            return NewsStats(
                feedsTried = o.optInt("feedsTried", 0), feedsOk = o.optInt("feedsOk", 0),
                aggregatorsTried = o.optInt("aggregatorsTried", 0), aggregatorsOk = o.optInt("aggregatorsOk", 0),
                rawStories = o.optInt("rawStories", 0), uniqueStories = o.optInt("uniqueStories", 0),
                publishers = o.optInt("publishers", 0), fetchedAt = o.optLong("fetchedAt", 0L),
                fromCache = o.optBoolean("fromCache", false), liveSources = src
            )
        }
    }
}

/** One fetched batch: the ranked unique stories + live stats + the request that produced them. */
data class NewsResult(
    val articles: List<NewsArticle> = emptyList(),
    val stats: NewsStats = NewsStats(),
    val request: NewsRequest = NewsRequest()
)


/**
 * Solar 3.4.1 — the worldwide news repository.
 *
 * Pure Kotlin parsing, ranking, dedupe, search and cache logic (JVM unit-tested); [fetchNews] is the
 * only network path. It fans out in parallel to:
 *  - global aggregators: Google News RSS (top / topic / search, 79 regional editions),
 *    Bing News RSS, Yahoo News, GDELT DOC 2.0 ArtList JSON, Hacker News Algolia JSON and the
 *    Spaceflight News API v4;
 *  - the live-verified direct publisher catalog in [GlobalNewsCatalog] (500+ feeds, 300+
 *    publishers, 70+ countries).
 *
 * Every source runs on a bounded thread pool with a short per-source timeout inside one overall
 * budget, so the feed populates fast and never blocks on one slow publisher. Results are
 * deduplicated (canonical URL + near-duplicate headline token overlap), source-diversified
 * (tiered per-publisher cap) and ordered newest-first.
 */
object NewsRepository {
    const val CACHE_FILE = "darlex_news_cache.json"
    const val CACHE_PREFIX = "solar_news_v2_"
    const val CACHE_VERSION = 2
    const val MAX_ARTICLES = 400
    const val MAX_PER_SOURCE = 8
    const val SNIPPET_MAX = 220
    const val FETCH_BUDGET_MS = 12_000L
    const val PAGE_SIZE = 24
    const val POOL_MAX = 360
    const val DIRECT_FANOUT = 26
    const val POOL_TTL_MS = 15 * 60_000L

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14; SM-A356B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Mobile Safari/537.36"
    private const val ACCEPT_XML =
        "application/rss+xml, application/atom+xml, application/xml;q=0.9, text/xml;q=0.8, */*;q=0.6"
    private const val ACCEPT_JSON = "application/json, text/javascript;q=0.9, */*;q=0.5"

    /** Legacy lightweight feed descriptor — kept API-compatible with 3.2.0 callers and tests. */
    data class Feed(
        val url: String,
        val source: String,
        val category: String,
        val domain: String = "",
        val region: String = NewsRegions.GLOBAL,
        val language: String = "en"
    )

    // ------------------------------------------------------------------------
    // Legacy feed list (aggregators + catalog for one category, global region)
    // ------------------------------------------------------------------------

    private fun googleTopicFeed(category: String, edition: CountryEdition = GlobalNewsCatalog.DEFAULT_EDITION): Feed =
        Feed(GlobalNewsCatalog.googleTopicUrl(edition, category), "Google News", category, "news.google.com", NewsRegions.GLOBAL, "en")

    private fun bingFeed(query: String, category: String): Feed =
        Feed(GlobalNewsCatalog.bingNewsUrl(query), "Bing News", category, "bing.com", NewsRegions.GLOBAL, "en")

    private fun googleSearchFeed(query: String, category: String, edition: CountryEdition = GlobalNewsCatalog.DEFAULT_EDITION): Feed =
        Feed(GlobalNewsCatalog.googleSearchUrl(query, edition), "Google News", category, "news.google.com", NewsRegions.GLOBAL, "en")

    /**
     * Every live feed for one category in the global English view: the worldwide aggregators first,
     * then every live-verified direct publisher feed in [GlobalNewsCatalog] for that category.
     */
    fun feedsFor(category: String): List<Feed> {
        val c = NewsCategories.normalize(category)
        val out = ArrayList<Feed>()
        val ed = GlobalNewsCatalog.DEFAULT_EDITION
        out.add(googleTopicFeed(c, ed))
        out.add(googleSearchFeed(GlobalNewsCatalog.categoryKeyword(c), c, ed))
        out.add(Feed("https://news.yahoo.com/rss/", "Yahoo News", c, "yahoo.com", NewsRegions.GLOBAL, "en"))
        out.add(bingFeed(GlobalNewsCatalog.categoryKeyword(c), c))
        if (c == NewsCategories.SPORTS) out.add(Feed(GlobalNewsCatalog.yahooSportsUrl(), "Yahoo Sports", c, "yahoo.com", NewsRegions.GLOBAL, "en"))
        if (c == NewsCategories.TECHNOLOGY) out.add(Feed(GlobalNewsCatalog.hnAlgoliaUrl(30), "Hacker News", c, "news.ycombinator.com", NewsRegions.GLOBAL, "en"))
        if (c == NewsCategories.SCIENCE) out.add(Feed(GlobalNewsCatalog.spaceflightUrl(30), "Spaceflight News", c, "spaceflightnewsapi.net", NewsRegions.GLOBAL, "en"))
        if (c == NewsCategories.TOP || c == NewsCategories.WORLD) out.add(Feed(GlobalNewsCatalog.gdeltUrl(GlobalNewsCatalog.categoryKeyword(c)), "GDELT", c, "gdeltproject.org", NewsRegions.GLOBAL, "en"))
        for (f in GlobalNewsCatalog.feedsFor(NewsRegions.GLOBAL, c)) {
            out.add(Feed(f.url, f.publisher, c, f.domain, f.region, f.language))
        }
        return out
    }

    fun idFor(url: String): String {
        val key = SearchSerpEngine.canonicalKey(url)
        return "n_" + Integer.toHexString(key.hashCode())
    }

    // ------------------------------------------------------------------------
    // Parsers — RSS 2.0 / Atom / RDF (SearchSerpEngine), GDELT JSON, Spaceflight JSON, HN Algolia JSON
    // ------------------------------------------------------------------------

    /** Domain for an article: catalog lookup by publisher name → explicit domain → URL host. */
    fun domainFor(article: NewsArticle): String {
        if (article.domain.isNotBlank()) return article.domain
        val byName = GlobalNewsCatalog.domainForPublisher(article.source)
        if (byName.isNotEmpty()) return byName
        val h = SearchSerpEngine.hostOf(article.url)
        if (h.isNotEmpty() && !isWrapperHost(h)) return h
        return ""
    }

    private fun isWrapperHost(host: String): Boolean {
        val h = host.lowercase(Locale.ROOT)
        return h == "news.google.com" || h.endsWith(".google.com") || h == "bing.com" || h == "www.bing.com"
    }

    /** True for aggregator redirect links (Google News wrapper, Bing) that hide the publisher URL. */
    fun isWrapper(url: String): Boolean = isWrapperHost(SearchSerpEngine.hostOf(url))

    /** Strips tracking parameters and unwraps redirect wrappers. */
    fun normalizeUrl(url: String): String {
        var u = SearchSerpEngine.unwrapRedirect(url)
        if (u.isEmpty()) return ""
        u = SearchSerpEngine.stripTracking(u)
        return u
    }

    /**
     * Parses one RSS 2.0 / Atom / RDF feed into category-tagged articles. Google News `<source>`
     * tags become the publisher display name and resolve to a real favicon domain via the catalog.
     */
    fun parseFeed(xml: String?, feed: Feed, now: Long = System.currentTimeMillis()): List<NewsArticle> {
        if (xml.isNullOrBlank()) return emptyList()
        val items = SearchSerpEngine.parseRssItems(xml, feed.source, MAX_PER_SOURCE * 2)
        val out = ArrayList<NewsArticle>()
        for (it in items) {
            if (out.size >= MAX_PER_SOURCE) break
            val url = SearchSerpEngine.unwrapRedirect(it.link)
            if (!url.startsWith("http://") && !url.startsWith("https://")) continue
            val title = it.title.trim()
            if (title.length < 6) continue
            val source = it.source.trim().ifBlank { feed.source }
            val ts = Tools.parseDate(it.pubDate)?.time ?: 0L
            val host = SearchSerpEngine.hostOf(url)
            val domain = when {
                feed.domain.isNotBlank() && !isWrapperHost(host) && host.isNotEmpty() -> host.removePrefix("www.")
                feed.domain.isNotBlank() -> feed.domain
                isWrapperHost(host) -> GlobalNewsCatalog.domainForPublisher(source).ifEmpty { "" }
                else -> host.removePrefix("www.")
            }
            out.add(
                NewsArticle(
                    id = idFor(url),
                    title = title.take(220),
                    url = url,
                    source = source,
                    category = feed.category,
                    publishedAt = if (ts > 0L) ts else 0L,
                    snippet = it.description.trim().take(SNIPPET_MAX),
                    imageUrl = it.imageUrl.trim(),
                    domain = domain,
                    region = feed.region,
                    language = feed.language
                )
            )
        }
        return out
    }

    /** GDELT `seendate` looks like `20260102T123000Z` (UTC compact ISO). */
    fun parseGdeltDate(raw: String?): Long {
        val s = (raw ?: "").trim()
        if (s.length < 15) return 0L
        return try {
            val f = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US)
            f.timeZone = TimeZone.getTimeZone("UTC")
            f.isLenient = false
            val pos = java.text.ParsePosition(0)
            f.parse(s, pos)?.time ?: 0L
        } catch (_: Exception) { 0L }
    }

    /** Parses the GDELT DOC 2.0 `ArtList` JSON response. */
    fun parseGdeltJson(json: String?, category: String = NewsCategories.TOP, now: Long = System.currentTimeMillis()): List<NewsArticle> {
        if (json.isNullOrBlank()) return emptyList()
        val out = ArrayList<NewsArticle>()
        try {
            val root = JSONObject(json)
            val arr = root.optJSONArray("articles") ?: return emptyList()
            for (i in 0 until arr.length()) {
                if (out.size >= MAX_PER_SOURCE * 2) break
                val o = arr.optJSONObject(i) ?: continue
                val title = Tools.decodeHtmlEntities(o.optString("title", "")).trim()
                var url = o.optString("url", "").trim().ifBlank { o.optString("url_mobile", "").trim() }
                if (title.length < 6) continue
                if (!url.startsWith("http://") && !url.startsWith("https://")) continue
                url = normalizeUrl(url)
                val host = o.optString("domain", "").trim().lowercase(Locale.ROOT).removePrefix("www.").ifBlank { SearchSerpEngine.hostOf(url) }
                val source = GlobalNewsCatalog.publisherForDomain(host).ifBlank { host }
                val img = o.optString("socialimage", "").trim()
                out.add(
                    NewsArticle(
                        id = idFor(url),
                        title = title.take(220),
                        url = url,
                        source = source,
                        category = category,
                        publishedAt = parseGdeltDate(o.optString("seendate", "")),
                        snippet = "",
                        imageUrl = if (img.startsWith("https://") || img.startsWith("http://")) img else "",
                        domain = host,
                        region = "",
                        language = gdeltLanguageCode(o.optString("language", ""))
                    )
                )
            }
        } catch (_: Exception) { return emptyList() }
        return out
    }

    private fun gdeltLanguageCode(name: String?): String = when ((name ?: "").trim().lowercase(Locale.ROOT)) {
        "english" -> "en"; "spanish" -> "es"; "french" -> "fr"; "german" -> "de"; "italian" -> "it"
        "portuguese" -> "pt"; "russian" -> "ru"; "arabic" -> "ar"; "chinese" -> "zh"; "japanese" -> "ja"
        "korean" -> "ko"; "turkish" -> "tr"; "polish" -> "pl"; "dutch" -> "nl"; "swedish" -> "sv"
        "greek" -> "el"; "czech" -> "cs"; "hungarian" -> "hu"; "romanian" -> "ro"; "ukrainian" -> "uk"
        "persian" -> "fa"; "hindi" -> "hi"; "urdu" -> "ur"; "bengali" -> "bn"; "vietnamese" -> "vi"
        "thai" -> "th"; "indonesian" -> "id"; "malay" -> "ms"; "hebrew" -> "he"; "finnish" -> "fi"
        "danish" -> "da"; "norwegian" -> "no"; else -> ""
    }

    /** Parses the Spaceflight News API v4 JSON response (`results[]`). */
    fun parseSpaceflightJson(json: String?, category: String = NewsCategories.SCIENCE, now: Long = System.currentTimeMillis()): List<NewsArticle> {
        if (json.isNullOrBlank()) return emptyList()
        val out = ArrayList<NewsArticle>()
        try {
            val root = JSONObject(json)
            val arr = root.optJSONArray("results") ?: return emptyList()
            for (i in 0 until arr.length()) {
                if (out.size >= MAX_PER_SOURCE * 2) break
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title", "").trim()
                val url = o.optString("url", "").trim()
                if (title.length < 6 || !url.startsWith("http")) continue
                val site = o.optString("news_site", "").trim().ifBlank { SearchSerpEngine.hostOf(url) }
                val img = o.optString("image_url", "").trim()
                out.add(
                    NewsArticle(
                        id = idFor(url), title = title.take(220), url = url, source = site, category = category,
                        publishedAt = Tools.parseDate(o.optString("published_at", ""))?.time ?: 0L,
                        snippet = o.optString("summary", "").trim().take(SNIPPET_MAX),
                        imageUrl = if (img.startsWith("http")) img else "",
                        domain = SearchSerpEngine.hostOf(url).removePrefix("www."),
                        region = "", language = "en"
                    )
                )
            }
        } catch (_: Exception) { return emptyList() }
        return out
    }

    /** Parses the Hacker News Algolia API JSON (`hits[]`, front page stories). */
    fun parseHnAlgoliaJson(json: String?, category: String = NewsCategories.TECHNOLOGY, now: Long = System.currentTimeMillis()): List<NewsArticle> {
        if (json.isNullOrBlank()) return emptyList()
        val out = ArrayList<NewsArticle>()
        try {
            val root = JSONObject(json)
            val arr = root.optJSONArray("hits") ?: return emptyList()
            for (i in 0 until arr.length()) {
                if (out.size >= MAX_PER_SOURCE * 2) break
                val o = arr.optJSONObject(i) ?: continue
                val title = Tools.decodeHtmlEntities(o.optString("title", "")).trim()
                if (title.length < 6) continue
                val id = o.optString("objectID", "").trim()
                var url = o.optString("url", "").trim()
                if (!url.startsWith("http")) url = "https://news.ycombinator.com/item?id=$id"
                val points = o.optInt("points", 0)
                val comments = o.optInt("num_comments", 0)
                val snippet = (if (points > 0) "$points points" else "") + (if (comments > 0) (if (points > 0) ", " else "") + "$comments comments" else "")
                out.add(
                    NewsArticle(
                        id = idFor(url), title = title.take(220), url = url, source = "Hacker News", category = category,
                        publishedAt = Tools.parseDate(o.optString("created_at", ""))?.time ?: 0L,
                        snippet = snippet.ifBlank { o.optString("story_text", "").trim().take(SNIPPET_MAX) }.take(SNIPPET_MAX),
                        imageUrl = "", domain = "ycombinator.com", region = NewsRegions.GLOBAL, language = "en"
                    )
                )
            }
        } catch (_: Exception) { return emptyList() }
        return out
    }

    // ------------------------------------------------------------------------
    // Dedupe + diversity + freshness ranking
    // ------------------------------------------------------------------------

    private fun titleKey(t: String): String =
        t.lowercase(Locale.ROOT).replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

    private val TITLE_STOP: Set<String> = setOf(
        "the", "and", "for", "with", "from", "that", "this", "are", "was", "were", "will", "would", "can",
        "could", "should", "about", "into", "than", "then", "they", "their", "there", "have", "has", "had",
        "not", "but", "you", "your", "our", "out", "all", "any", "its", "does", "did", "of", "in", "on",
        "to", "is", "as", "at", "by", "or", "be", "it", "his", "her", "he", "she", "we", "us", "new",
        "after", "over", "amid", "says", "say", "said", "now", "up", "more", "most", "why", "how", "what",
        "when", "where", "who", "one", "two", "first", "last", "year", "years", "day", "days", "week"
    )

    /** Significant lower-case headline tokens (used for near-duplicate detection). */
    fun titleTokens(title: String): Set<String> =
        titleKey(title).split(" ").filter { it.length >= 3 && it !in TITLE_STOP }.toSet()

    /** Near-duplicate test: high Jaccard overlap or near-complete containment with ≥ 4 shared tokens. */
    fun nearDuplicate(a: Set<String>, b: Set<String>): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        val inter = a.count { it in b }
        if (inter < 3) return false
        val union = a.size + b.size - inter
        if (union <= 0) return false
        val jaccard = inter.toDouble() / union.toDouble()
        val containment = inter.toDouble() / minOf(a.size, b.size).toDouble()
        return jaccard >= 0.62 || (containment >= 0.85 && inter >= 4)
    }

    fun sourceKey(a: NewsArticle): String =
        a.source.trim().lowercase(Locale.ROOT).ifBlank { SearchSerpEngine.hostOf(a.url) }

    /**
     * Removes duplicate articles by canonical URL and normalized headline, keeping the earliest first.
     * (Legacy 3.2.0 helper — [dedupeAndRank] is the richer engine used by the live fetch.)
     */
    fun dedupe(articles: List<NewsArticle>): List<NewsArticle> {
        val out = ArrayList<NewsArticle>()
        val seenUrl = HashSet<String>()
        val seenTitle = HashSet<String>()
        for (a in articles) {
            val uk = SearchSerpEngine.canonicalKey(a.url)
            val tk = titleKey(a.title)
            if (uk.isNotEmpty() && !seenUrl.add(uk)) continue
            if (tk.isNotEmpty() && !seenTitle.add(tk)) continue
            out.add(a)
        }
        return out
    }

    /** Newest first; undated stories sink to the end. */
    fun sortForDisplay(articles: List<NewsArticle>): List<NewsArticle> =
        articles.sortedWith(compareByDescending<NewsArticle> { it.publishedAt }.thenBy { it.title.lowercase(Locale.ROOT) })

    /** Caps one source's share of the list so the feed stays multi-source. */
    fun capPerSource(articles: List<NewsArticle>, cap: Int = MAX_PER_SOURCE): List<NewsArticle> {
        val counts = HashMap<String, Int>()
        val out = ArrayList<NewsArticle>()
        for (a in articles) {
            val key = a.source.lowercase(Locale.ROOT).ifBlank { SearchSerpEngine.hostOf(a.url) }
            val n = counts[key] ?: 0
            if (n >= cap) continue
            counts[key] = n + 1
            out.add(a)
            if (out.size >= MAX_ARTICLES) break
        }
        return out
    }

    fun filterByCategory(articles: List<NewsArticle>, category: String): List<NewsArticle> {
        val c = NewsCategories.normalize(category)
        return articles.filter { NewsCategories.normalize(it.category) == c }
    }

    /** Case-insensitive search across headline, source and summary. */
    fun search(articles: List<NewsArticle>, query: String): List<NewsArticle> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return articles
        val terms = q.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        return articles.filter { a ->
            val hay = (a.title + " " + a.source + " " + a.snippet).lowercase(Locale.ROOT)
            terms.all { hay.contains(it) }
        }
    }

    /**
     * Merge parsed per-feed lists into one clean category list: flat-mix the sources (round-robin
     * so no single feed dominates), dedupe, newest first, cap per source then total.
     */
    fun mergeFeeds(perFeed: List<List<NewsArticle>>): List<NewsArticle> {
        val roundRobin = ArrayList<NewsArticle>()
        var i = 0
        while (true) {
            var added = false
            for (list in perFeed) {
                if (i < list.size) { roundRobin.add(list[i]); added = true }
            }
            if (!added) break
            i++
        }
        return capPerSource(sortForDisplay(dedupe(roundRobin)))
    }

    /**
     * Solar 3.4.1 — cross-source dedupe + smart ranking:
     *  1. canonical-URL dedupe, preferring the direct publisher URL over a Google/Bing wrapper;
     *  2. near-duplicate headline filter across publishers (token overlap);
     *  3. freshness order with a tiered per-publisher cap (3 of the first 36 stories, 5 of the
     *     next 84, then [perSource]) so no single outlet floods the list;
     *  4. cap at [total] stories.
     */
    fun dedupeAndRank(
        articles: List<NewsArticle>,
        now: Long = System.currentTimeMillis(),
        total: Int = POOL_MAX,
        perSource: Int = MAX_PER_SOURCE
    ): List<NewsArticle> {
        if (articles.isEmpty() || total <= 0) return emptyList()
        val byUrl = LinkedHashMap<String, NewsArticle>()
        for (a in articles) {
            val k = SearchSerpEngine.canonicalKey(normalizeUrl(a.url))
            if (k.isEmpty()) continue
            val cur = byUrl[k]
            if (cur == null) { byUrl[k] = a; continue }
            if (isWrapper(cur.url) && !isWrapper(a.url)) byUrl[k] = a
            else if (cur.publishedAt == 0L && a.publishedAt > 0L) byUrl[k] = a
            else if (cur.imageUrl.isBlank() && a.imageUrl.isNotBlank() && !isWrapper(cur.url)) byUrl[k] = a
        }
        val ordered = byUrl.values.sortedWith(
            compareByDescending<NewsArticle> { it.publishedAt }
                .thenBy { if (isWrapper(it.url)) 1 else 0 }
                .thenBy { it.title.lowercase(Locale.ROOT) }
        )
        val accepted = ArrayList<NewsArticle>()
        val acceptedTokens = ArrayList<Set<String>>()
        val inverted = HashMap<String, MutableList<Int>>()
        for (a in ordered) {
            val tok = titleTokens(a.title)
            var dup = false
            if (tok.isNotEmpty()) {
                val cand = HashSet<Int>()
                for (t in tok) inverted[t]?.let { cand.addAll(it) }
                for (i in cand) if (nearDuplicate(tok, acceptedTokens[i])) { dup = true; break }
            }
            if (dup) continue
            val idx = accepted.size
            accepted.add(a); acceptedTokens.add(tok)
            for (t in tok) inverted.getOrPut(t) { ArrayList() }.add(idx)
            if (accepted.size >= total * 2) break
        }
        val chosen = ArrayList<NewsArticle>()
        val overflow = ArrayList<NewsArticle>()
        val counts = HashMap<String, Int>()
        for (a in accepted) {
            val key = sourceKey(a)
            val n = counts[key] ?: 0
            val cap = when {
                chosen.size < 36 -> minOf(3, perSource)
                chosen.size < 120 -> minOf(5, perSource)
                else -> perSource
            }
            if (n >= cap) { overflow.add(a); continue }
            counts[key] = n + 1
            chosen.add(a)
            if (chosen.size >= total) break
        }
        if (chosen.size < total) {
            // Fill any remainder in date order, still honouring the hard per-publisher cap.
            for (a in overflow) {
                val key = sourceKey(a)
                val n = counts[key] ?: 0
                if (n >= perSource) continue
                counts[key] = n + 1
                chosen.add(a)
                if (chosen.size >= total) break
            }
        }
        return chosen
    }

    /** "just now", "5m ago", "2h ago", "3d ago", "Dec 20" — always ASCII digits. */
    fun relativeTime(publishedAt: Long, now: Long = System.currentTimeMillis()): String {
        if (publishedAt <= 0L) return ""
        val diff = now - publishedAt
        if (diff < 60_000L) return "just now"
        val min = diff / 60_000L
        if (min < 60) return "${min}m ago"
        val h = min / 60
        if (h < 24) return "${h}h ago"
        val d = h / 24
        if (d < 7) return "${d}d ago"
        return try {
            val f = SimpleDateFormat("MMM d", Locale.US)
            f.timeZone = TimeZone.getDefault()
            f.format(Date(publishedAt))
        } catch (_: Exception) { "" }
    }

    /** The one-tap prompt behind the "Ask Solar" pill on a news card. */
    fun askPrompt(article: NewsArticle): String {
        val title = article.title.trim()
        val src = article.source.ifBlank { SearchSerpEngine.hostOf(article.url) }
        return "Summarize this news story in a few clear points and explain why it matters: \"$title\" ($src) ${article.url}"
    }

    // ------------------------------------------------------------------------
    // Fan-out planning (pure Kotlin — unit-tested)
    // ------------------------------------------------------------------------

    private fun rotate(list: List<NewsFeed>, page: Int): List<NewsFeed> {
        val n = list.size
        if (n == 0 || page <= 1) return list
        val off = (((page - 1).toLong() * DIRECT_FANOUT) % n).toInt()
        return list.drop(off) + list.take(off)
    }

    /**
     * Solar 3.4.4 — round-robin interleaving across the six world regions in [NewsRegions.ALL]
     * order (Global, Americas, Europe, Middle East, Asia-Pacific, Africa). Feed-dense regions such
     * as Europe (193 of 525 feeds) used to fill the whole first batch; mixing region by region
     * makes every "all world sources" load and hourly rotation a genuinely balanced global mix.
     * Live-verified feeds always lead: the verified feeds are interleaved region by region first
     * (stable id order inside each region), then the small `verified = false` group is interleaved
     * the same way at the tail of the pool.
     *
     * [shift] rotates EACH region's own queue by `shift * DIRECT_FANOUT` before interleaving, so
     * page 2 and every hourly bucket serve fresh publishers from every region while the batch
     * stays balanced (rotating the flat interleaved list would land in one dense region's tail).
     */
    fun interleaveWorldRegions(feeds: List<NewsFeed>, shift: Int = 0): List<NewsFeed> {
        if (feeds.isEmpty()) return emptyList()
        val order = compareByDescending<NewsFeed> { it.verified }.thenBy { it.id }
        val s = shift.coerceAtLeast(0)
        fun roundRobin(onlyVerified: Boolean): List<NewsFeed> {
            val queues = NewsRegions.ALL.map { region ->
                val list = feeds.filter { NewsRegions.normalize(it.region) == region.id && it.verified == onlyVerified }.sortedWith(order)
                val off = if (list.isEmpty()) 0 else ((s.toLong() * DIRECT_FANOUT) % list.size).toInt()
                ArrayDeque(list.drop(off) + list.take(off))
            }
            val out = ArrayList<NewsFeed>()
            while (true) {
                var added = false
                for (q in queues) {
                    if (q.isNotEmpty()) {
                        out.add(q.removeFirst())
                        added = true
                    }
                }
                if (!added) break
            }
            return out
        }
        return roundRobin(true) + roundRobin(false)
    }

    /**
     * Picks the direct publisher feeds for a request: publisher filter → that publisher's feeds;
     * else the catalog feeds of the requested category, ordered country-edition first, then the
     * edition's region, then global feeds. When a category/region has fewer than 12 feeds the
     * region's Top/World feeds fill the batch so it never starves. Pages rotate through the pool.
     * Solar 3.4.4 — the default Global view (region Global, no edition, no publisher) interleaves
     * all six world regions round-robin so "all world sources" is balanced on every load.
     */
    fun selectDirectFeeds(request: NewsRequest, bucket: Int = 0): List<NewsFeed> {
        val req = request.normalized()
        val order = compareByDescending<NewsFeed> { it.verified }.thenBy { it.id }
        val turn = bucket.coerceAtLeast(0)
        if (req.isSearch) {
            // Worldwide search: only catalog feeds whose publisher / name / domain matches the query.
            val m = GlobalNewsCatalog.matchFeeds(req.query, 6)
            return if (req.publisher.isBlank()) m else m.filter { it.publisher.equals(req.publisher, ignoreCase = true) }
        }
        if (req.publisher.isNotBlank()) {
            val pf = GlobalNewsCatalog.feedsForPublisher(req.publisher)
            if (pf.isEmpty()) return emptyList()
            val byCat = pf.filter { it.category == req.category }
            val pool = if (req.category != NewsCategories.TOP && byCat.isNotEmpty()) byCat else pf
            return rotate(pool.sortedWith(order), req.page + turn).take(DIRECT_FANOUT)
        }
        val cat = req.category
        val scoped = GlobalNewsCatalog.feedsFor(req.region, cat)
        val ed = GlobalNewsCatalog.editionByCountry(req.edition.ifBlank { null })
        if (ed != null) {
            // Country-edition view: that country's feeds always lead (rotating among themselves);
            // the edition's region and global feeds follow, walking deeper with each page.
            var country = scoped.filter { it.country == ed.gl }.sortedWith(order)
            var rest = (scoped.filter { it.country != ed.gl && it.region == ed.region } +
                scoped.filter { it.region == NewsRegions.GLOBAL }).distinctBy { it.id }.sortedWith(order)
            if (country.size + rest.size < 12) {
                val have = (country + rest).map { it.id }.toHashSet()
                rest = (rest + GlobalNewsCatalog.feedsIn(ed.region).filter { it.id !in have }.sortedWith(order)).distinctBy { it.id }
            }
            val head = rotate(country, turn + req.page)
            val tail = rotate(rest, turn + req.page - 1)
            return (head + tail).distinctBy { it.id }.take(DIRECT_FANOUT)
        }
        var pool = scoped.sortedWith(order)
        if (pool.size < 12) {
            // Thin category/region slice: widen with the region's Top/World feeds instead of starving.
            val have = pool.map { it.id }.toHashSet()
            val extra = GlobalNewsCatalog.feedsIn(req.region).filter { it.id !in have }
                .sortedWith(compareBy<NewsFeed> {
                    when (it.category) {
                        NewsCategories.TOP -> 0
                        NewsCategories.WORLD -> 1
                        else -> 2
                    }
                }.thenBy { it.id })
            pool = (pool + extra.filter { it.region == req.region }.sortedWith(order) + extra.filter { it.region != req.region }.sortedWith(order)).distinctBy { it.id }
        }
        if (pool.isEmpty()) return emptyList()
        // Solar 3.4.4 — "all world sources": round-robin across Global, Americas, Europe,
        // Middle East, Asia-Pacific and Africa so no single region takes the whole batch; each
        // page and hourly bucket rotates inside each region so the mix stays balanced every load.
        if (req.region == NewsRegions.GLOBAL) {
            return interleaveWorldRegions(pool, req.page + turn - 1).take(DIRECT_FANOUT)
        }
        // page 1 + the hourly bucket pick a different slice of the pool first; deeper pages walk on.
        return rotate(pool, req.page + turn).take(DIRECT_FANOUT)
    }

    /** One aggregator / JSON API call in the plan. */
    data class RemoteSource(
        val kind: String,      // rss | gdelt | spaceflight | hnalgolia
        val name: String,
        val url: String,
        val feed: Feed
    )

    /**
     * The aggregator calls for a request: Google News (edition top/topic, or the worldwide search),
     * Bing News RSS, Yahoo News, GDELT DOC 2.0, Hacker News Algolia and the Spaceflight News API.
     */
    fun aggregatorSources(request: NewsRequest): List<RemoteSource> {
        val req = request.normalized()
        val cat = req.category
        val out = ArrayList<RemoteSource>()
        val ed = GlobalNewsCatalog.editionByCountry(req.edition.ifBlank { null })
        if (req.isSearch) {
            val edition = ed ?: GlobalNewsCatalog.DEFAULT_EDITION
            out.add(RemoteSource("rss", "Google News", GlobalNewsCatalog.googleSearchUrl(req.query, edition),
                Feed("", "Google News", cat, "news.google.com", NewsRegions.GLOBAL, "en")))
            out.add(RemoteSource("rss", "Bing News", GlobalNewsCatalog.bingNewsUrl(req.query),
                Feed("", "Bing News", cat, "bing.com", NewsRegions.GLOBAL, "en")))
            out.add(RemoteSource("gdelt", "GDELT", GlobalNewsCatalog.gdeltUrl(req.query, 75),
                Feed("", "GDELT", cat, "gdeltproject.org", NewsRegions.GLOBAL, "en")))
            return out
        }
        // A publisher filter shows only that publisher's own feeds — no aggregator headlines.
        if (req.publisher.isNotBlank()) return out
        val keyword = GlobalNewsCatalog.categoryKeyword(cat)
        if (ed != null) {
            // A specific country edition: its own Google News top/topic + a same-edition keyword search.
            out.add(RemoteSource("rss", "Google News", GlobalNewsCatalog.googleTopicUrl(ed, cat),
                Feed("", "Google News", cat, "news.google.com", ed.region, ed.language)))
            if (req.page > 1 || cat != NewsCategories.TOP) {
                out.add(RemoteSource("rss", "Google News", GlobalNewsCatalog.googleSearchUrl(keyword, ed),
                    Feed("", "Google News", cat, "news.google.com", ed.region, ed.language)))
            }
            out.add(RemoteSource("rss", "Bing News", GlobalNewsCatalog.bingNewsUrl(keyword),
                Feed("", "Bing News", cat, "bing.com", NewsRegions.GLOBAL, "en")))
        } else if (req.region != NewsRegions.GLOBAL) {
            // A whole region: Google News search for "Europe technology" (etc.) + Bing + GDELT.
            val hint = NewsRegions.searchHint(req.region)
            val phrase = (hint + " " + keyword).trim()
            out.add(RemoteSource("rss", "Google News", GlobalNewsCatalog.googleSearchUrl(phrase),
                Feed("", "Google News", cat, "news.google.com", req.region, "en")))
            out.add(RemoteSource("rss", "Bing News", GlobalNewsCatalog.bingNewsUrl(phrase),
                Feed("", "Bing News", cat, "bing.com", req.region, "en")))
            if (cat == NewsCategories.TOP || cat == NewsCategories.WORLD) {
                out.add(RemoteSource("gdelt", "GDELT", GlobalNewsCatalog.gdeltUrl(phrase, 75),
                    Feed("", "GDELT", cat, "gdeltproject.org", req.region, "en")))
            }
        } else {
            // Global: Google News topic (US English), a keyword search, Yahoo, Bing and topic APIs.
            out.add(RemoteSource("rss", "Google News", GlobalNewsCatalog.googleTopicUrl(GlobalNewsCatalog.DEFAULT_EDITION, cat),
                Feed("", "Google News", cat, "news.google.com", NewsRegions.GLOBAL, "en")))
            out.add(RemoteSource("rss", "Google News", GlobalNewsCatalog.googleSearchUrl(keyword),
                Feed("", "Google News", cat, "news.google.com", NewsRegions.GLOBAL, "en")))
            out.add(RemoteSource("rss", "Bing News", GlobalNewsCatalog.bingNewsUrl(keyword),
                Feed("", "Bing News", cat, "bing.com", NewsRegions.GLOBAL, "en")))
            if (cat == NewsCategories.TOP || cat == NewsCategories.WORLD) {
                out.add(RemoteSource("rss", "Yahoo News", "https://news.yahoo.com/rss/",
                    Feed("", "Yahoo News", cat, "yahoo.com", NewsRegions.GLOBAL, "en")))
                out.add(RemoteSource("gdelt", "GDELT", GlobalNewsCatalog.gdeltUrl(keyword, 75),
                    Feed("", "GDELT", cat, "gdeltproject.org", NewsRegions.GLOBAL, "en")))
            }
            if (cat == NewsCategories.SPORTS) {
                out.add(RemoteSource("rss", "Yahoo Sports", GlobalNewsCatalog.yahooSportsUrl(),
                    Feed("", "Yahoo Sports", cat, "yahoo.com", NewsRegions.GLOBAL, "en")))
            }
            if (cat == NewsCategories.TECHNOLOGY) {
                out.add(RemoteSource("hnalgolia", "Hacker News", GlobalNewsCatalog.hnAlgoliaUrl(30),
                    Feed("", "Hacker News", cat, "news.ycombinator.com", NewsRegions.GLOBAL, "en")))
            }
            if (cat == NewsCategories.SCIENCE || cat == NewsCategories.TOP) {
                out.add(RemoteSource("spaceflight", "Spaceflight News", GlobalNewsCatalog.spaceflightUrl(30),
                    Feed("", "Spaceflight News", cat, "spaceflightnewsapi.net", NewsRegions.GLOBAL, "en")))
            }
        }
        return out
    }

    // ------------------------------------------------------------------------
    // Network fetch (device only)
    // ------------------------------------------------------------------------

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    private fun httpGet(url: String, accept: String): String? = try {
        val req = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Accept", accept)
            .header("Accept-Language", "en-US,en;q=0.9")
            .get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) null
            else {
                val body = resp.body?.string() ?: ""
                if (body.length > 3_000_000) body.substring(0, 3_000_000) else body
            }
        }
    } catch (_: Exception) { null }

    private fun fetchDirect(feed: NewsFeed, category: String, now: Long): List<NewsArticle> {
        val xml = httpGet(feed.url, ACCEPT_XML) ?: return emptyList()
        if (!xml.contains("<rss", true) && !xml.contains("<feed", true) && !xml.contains("<item", true) &&
            !xml.contains("<rdf:rdf", true) && !xml.contains("<rdf:RDF", false)) return emptyList()
        return parseFeed(xml, Feed(feed.url, feed.publisher, category, feed.domain, feed.region, feed.language), now)
    }

    private fun fetchRemote(src: RemoteSource, category: String, now: Long): List<NewsArticle> {
        val accept = if (src.kind == "rss") ACCEPT_XML else ACCEPT_JSON
        val body = httpGet(src.url, accept) ?: return emptyList()
        val f = src.feed.copy(category = category, url = src.url)
        return when (src.kind) {
            "gdelt" -> parseGdeltJson(body, category, now)
            "spaceflight" -> parseSpaceflightJson(body, category, now)
            "hnalgolia" -> parseHnAlgoliaJson(body, category, now)
            else -> {
                if (!body.contains("<rss", true) && !body.contains("<feed", true) && !body.contains("<item", true) &&
                    !body.contains("<rdf:rdf", true)) emptyList()
                else parseFeed(body, f, now)
            }
        }
    }

    /**
     * Fetches one worldwide batch for [request]: aggregators + matching direct publisher feeds in
     * parallel (bounded thread pool, short per-source timeouts, [FETCH_BUDGET_MS] overall budget),
     * then dedupe + rank. Never throws; a failed source is silently skipped and counted in stats.
     */
    fun fetchNews(request: NewsRequest, now: Long = System.currentTimeMillis()): NewsResult {
        val req = request.normalized()
        // Every hour the world turns: page 1 loads a different slice of the catalog first.
        val bucket = ((now / 3_600_000L) % 24L).toInt()
        val direct = selectDirectFeeds(req, bucket)
        val remotes = aggregatorSources(req)
        val perSourceCap = if (req.publisher.isNotBlank()) 24 else MAX_PER_SOURCE
        val threads = minOf(16, maxOf(4, direct.size + remotes.size))
        val pool = Executors.newFixedThreadPool(threads) { r ->
            Thread(r, "solar-news").apply { isDaemon = true }
        }
        val deadline = System.currentTimeMillis() + FETCH_BUDGET_MS
        var feedsOk = 0
        var aggsOk = 0
        var raw = 0
        val all = ArrayList<NewsArticle>()
        val okNames = ArrayList<String>()
        try {
            val futures = ArrayList<java.util.concurrent.Future<Pair<String, List<NewsArticle>>>>()
            for (f in direct) futures.add(pool.submit(Callable { f.name to fetchDirect(f, req.category, now) }))
            for (s in remotes) futures.add(pool.submit(Callable { s.name to fetchRemote(s, req.category, now) }))
            for (i in futures.indices) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0L) { try { futures[i].cancel(true) } catch (_: Exception) {}; continue }
                try {
                    val (name, list) = futures[i].get(left, TimeUnit.MILLISECONDS)
                    if (list.isNotEmpty()) {
                        all.addAll(list)
                        raw += list.size
                        okNames.add(name)
                        if (i < direct.size) feedsOk++ else aggsOk++
                    }
                } catch (_: Exception) {}
            }
        } finally {
            try { pool.shutdownNow() } catch (_: Exception) {}
        }
        val ranked = dedupeAndRank(all, now, POOL_MAX, perSourceCap)
        val pubs = ranked.map { sourceKey(it) }.distinct().size
        val stats = NewsStats(
            feedsTried = direct.size,
            feedsOk = feedsOk,
            aggregatorsTried = remotes.size,
            aggregatorsOk = aggsOk,
            rawStories = raw,
            uniqueStories = ranked.size,
            publishers = pubs,
            fetchedAt = now,
            fromCache = false,
            liveSources = okNames.distinct()
        )
        return NewsResult(ranked, stats, req)
    }

    /**
     * Worldwide search: fans out to Google News Search RSS + Bing News RSS + GDELT DOC 2.0 and,
     * when the query names a publisher / domain / category the catalog knows, to those direct
     * publisher feeds as well.
     */
    fun searchNews(query: String, region: String = NewsRegions.GLOBAL, edition: String = "", publisher: String = "", page: Int = 1, now: Long = System.currentTimeMillis()): NewsResult {
        val q = GlobalNewsCatalog.sanitizeQuery(query)
        if (q.isEmpty()) return NewsResult(emptyList(), NewsStats(fetchedAt = now), NewsRequest())
        // fetchNews with a query fans out to Google News Search RSS + Bing News RSS + GDELT DOC 2.0
        // and to the catalog feeds whose publisher / name / domain matches the query.
        return fetchNews(NewsRequest(NewsCategories.TOP, region, edition, publisher, q, page), now)
    }

    /** Legacy 3.2.0 entry point — global Top batch for one category. */
    fun fetchCategory(category: String, now: Long = System.currentTimeMillis()): List<NewsArticle> =
        fetchNews(NewsRequest(category = category), now).articles

    // ------------------------------------------------------------------------
    // Disk cache: legacy default file + per-key 3.4.1 result cache (cacheDir)
    // ------------------------------------------------------------------------

    fun cacheFile(dir: File): File = File(dir, CACHE_FILE)

    /** ASCII-only stable cache key for a request: category, region, edition, publisher, page + hash. */
    fun cacheKeyFor(request: NewsRequest): String {
        val r = request.normalized()
        val raw = listOf(r.category, r.region, r.edition, r.publisher, r.query, r.page.toString()).joinToString("|")
        val slug = buildString {
            append(r.category).append('-').append(r.region)
            append('-').append(r.edition.ifBlank { "xx" })
            append('-').append(r.publisher.ifBlank { "all" })
            if (r.query.isNotBlank()) append("-q")
            append("-p").append(r.page)
        }.lowercase(Locale.ROOT).map { c -> if (c.isLetterOrDigit() || c == '-') c else '_' }.joinToString("").take(64)
        return slug + "-" + Integer.toHexString(raw.hashCode())
    }

    fun cacheFileFor(dir: File, key: String): File = File(dir, CACHE_PREFIX + key + ".json")

    fun cacheJson(articles: List<NewsArticle>, savedAt: Long): JSONObject {
        val root = JSONObject()
        try {
            root.put("version", CACHE_VERSION)
            root.put("savedAt", savedAt)
            val arr = JSONArray()
            for (a in articles.take(MAX_ARTICLES)) arr.put(a.toJson())
            root.put("articles", arr)
        } catch (_: Exception) {}
        return root
    }

    fun parseCache(json: String?): List<NewsArticle> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val root = JSONObject(json)
            val arr = root.optJSONArray("articles") ?: return emptyList()
            val out = ArrayList<NewsArticle>()
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { o -> NewsArticle.fromJson(o)?.let { out.add(it) } }
            out
        } catch (_: Exception) { emptyList() }
    }

    fun writeCache(dir: File, articles: List<NewsArticle>, savedAt: Long = System.currentTimeMillis()): Boolean {
        return try {
            dir.mkdirs()
            val f = cacheFile(dir)
            val tmp = File(dir, CACHE_FILE + ".tmp")
            tmp.writeText(cacheJson(articles, savedAt).toString(), StandardCharsets.UTF_8)
            if (!tmp.renameTo(f)) { f.writeText(tmp.readText(StandardCharsets.UTF_8), StandardCharsets.UTF_8); tmp.delete() }
            true
        } catch (_: Exception) { false }
    }

    fun readCache(dir: File): List<NewsArticle> {
        return try {
            val f = cacheFile(dir)
            if (!f.exists()) emptyList() else parseCache(f.readText(StandardCharsets.UTF_8))
        } catch (_: Exception) { emptyList() }
    }

    fun readCacheSavedAt(dir: File): Long {
        return try {
            val f = cacheFile(dir)
            if (!f.exists()) 0L else JSONObject(f.readText(StandardCharsets.UTF_8)).optLong("savedAt", 0L)
        } catch (_: Exception) { 0L }
    }

    // ---- 3.4.1 per-key result cache ----

    fun resultJson(result: NewsResult, key: String, savedAt: Long = System.currentTimeMillis()): JSONObject {
        val root = JSONObject()
        try {
            root.put("version", CACHE_VERSION)
            root.put("key", key)
            root.put("savedAt", savedAt)
            root.put("stats", result.stats.copy(fromCache = false, fetchedAt = savedAt).toJson())
            val arr = JSONArray()
            for (a in result.articles.take(MAX_ARTICLES)) arr.put(a.toJson())
            root.put("articles", arr)
        } catch (_: Exception) {}
        return root
    }

    fun parseResult(json: String?): NewsResult? {
        if (json.isNullOrBlank()) return null
        return try {
            val root = JSONObject(json)
            val arr = root.optJSONArray("articles") ?: return null
            val out = ArrayList<NewsArticle>()
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { o -> NewsArticle.fromJson(o)?.let { out.add(it) } }
            val stats = NewsStats.fromJson(root.optJSONObject("stats")).copy(
                fromCache = true,
                fetchedAt = root.optLong("savedAt", 0L),
                uniqueStories = out.size,
                publishers = out.map { sourceKey(it) }.distinct().size
            )
            NewsResult(out, stats, NewsRequest())
        } catch (_: Exception) { null }
    }

    fun saveResult(dir: File, key: String, result: NewsResult, savedAt: Long = System.currentTimeMillis()): Boolean {
        return try {
            dir.mkdirs()
            val f = cacheFileFor(dir, key)
            val tmp = File(dir, CACHE_PREFIX + key + ".json.tmp")
            tmp.writeText(resultJson(result, key, savedAt).toString(), StandardCharsets.UTF_8)
            if (!tmp.renameTo(f)) { f.writeText(tmp.readText(StandardCharsets.UTF_8), StandardCharsets.UTF_8); tmp.delete() }
            true
        } catch (_: Exception) { false }
    }

    fun loadResult(dir: File, key: String): NewsResult? {
        return try {
            val f = cacheFileFor(dir, key)
            if (!f.exists()) null else parseResult(f.readText(StandardCharsets.UTF_8))
        } catch (_: Exception) { null }
    }

    /** Deletes per-key result caches older than [maxAgeMs] (keeps the cache dir tidy). */
    fun pruneResultCaches(dir: File, maxAgeMs: Long = 7L * 24 * 3_600_000L, now: Long = System.currentTimeMillis()): Int {
        var removed = 0
        try {
            dir.listFiles { f -> f.isFile && f.name.startsWith(CACHE_PREFIX) && f.name.endsWith(".json") }?.forEach { f ->
                val saved = try { JSONObject(f.readText(StandardCharsets.UTF_8)).optLong("savedAt", 0L) } catch (_: Exception) { 0L }
                if (saved > 0L && now - saved > maxAgeMs) { if (f.delete()) removed++ }
            }
        } catch (_: Exception) {}
        return removed
    }
}
