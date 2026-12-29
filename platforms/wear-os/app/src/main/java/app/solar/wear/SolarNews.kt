package app.solar.wear

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class NewsArticle(
    val id: String,
    val title: String,
    val link: String,
    val pubDate: Long,
    val snippet: String,
    val publisher: String
)

/** Live headlines from RSS feeds, parsed with a small testable XML reader (no provider names in UI). */
object SolarNews {

    val CATEGORIES: List<Pair<String, String>> = listOf(
        "Top" to "https://feeds.bbci.co.uk/news/rss.xml",
        "World" to "https://feeds.bbci.co.uk/news/world/rss.xml",
        "Tech" to "https://feeds.bbci.co.uk/news/technology/rss.xml",
        "Business" to "https://feeds.bbci.co.uk/news/business/rss.xml",
        "Science" to "https://feeds.bbci.co.uk/news/science_and_environment/rss.xml"
    )

    private val ITEM_RX = Regex("<item\\b[\\s\\S]*?</item>", RegexOption.IGNORE_CASE)
    private val TITLE_RX = Regex("<title>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE)
    private val LINK_RX = Regex("<link>([\\s\\S]*?)</link>", RegexOption.IGNORE_CASE)
    private val DATE_RX = Regex("<pubDate>([\\s\\S]*?)</pubDate>", RegexOption.IGNORE_CASE)
    private val DESC_RX = Regex("<description>([\\s\\S]*?)</description>", RegexOption.IGNORE_CASE)
    private val TAG_RX = Regex("<[^>]+>")
    private val WS_RX = Regex("\\s+")

    private fun stripCdata(s: String): String = s.replace("<![CDATA[", "").replace("]]>", "").trim()

    fun decodeEntities(s: String): String {
        var out = s
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
        val num = Regex("&#(\\d+);")
        out = num.replace(out) { m -> m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value }
        val hex = Regex("&#x([0-9a-fA-F]+);")
        out = hex.replace(out) { m -> m.groupValues[1].toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value }
        return out
    }

    fun cleanText(raw: String): String = WS_RX.replace(decodeEntities(TAG_RX.replace(stripCdata(raw), " ")), " ").trim()

    fun parseDate(raw: String, fallback: Long = System.currentTimeMillis()): Long {
        val s = stripCdata(raw)
        val patterns = listOf("EEE, dd MMM yyyy HH:mm:ss zzz", "EEE, dd MMM yyyy HH:mm:ss Z", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ssXXX")
        for (p in patterns) {
            try {
                val f = SimpleDateFormat(p, Locale.US)
                f.timeZone = TimeZone.getTimeZone("GMT")
                val d = f.parse(s)
                if (d != null) return d.time
            } catch (_: Exception) {}
        }
        return fallback
    }

    fun parseRss(xml: String, publisher: String = "BBC News", now: Long = System.currentTimeMillis()): List<NewsArticle> {
        val out = ArrayList<NewsArticle>()
        val items = ITEM_RX.findAll(xml).take(20)
        var idx = 0
        for (m in items) {
            val block = m.value
            val title = TITLE_RX.find(block)?.let { cleanText(it.groupValues[1]) } ?: continue
            if (title.isEmpty()) continue
            val link = LINK_RX.find(block)?.let { decodeEntities(stripCdata(it.groupValues[1])) } ?: continue
            val date = DATE_RX.find(block)?.let { parseDate(it.groupValues[1], now) } ?: now
            val desc = DESC_RX.find(block)?.let { cleanText(it.groupValues[1]).take(240) } ?: ""
            out.add(NewsArticle("n${idx++}_${link.hashCode()}", title, link, date, desc, publisher))
        }
        return out
    }

    private fun get(http: OkHttpClient, url: String, timeoutMs: Long = 9000L): String? {
        return try {
            val req = Request.Builder().url(url)
                .header("Accept", "application/rss+xml, application/xml, text/xml, */*")
                .header("User-Agent", SolarAiEngine.USER_AGENT)
                .get().build()
            val call = http.newCall(req)
            call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
            call.execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetch(http: OkHttpClient, categoryIndex: Int): List<NewsArticle> = withContext(Dispatchers.IO) {
        val idx = categoryIndex.coerceIn(0, CATEGORIES.size - 1)
        val (name, url) = CATEGORIES[idx]
        val xml = get(http, url) ?: return@withContext emptyList()
        parseRss(xml, publisher = if (name == "Top") "BBC News" else "BBC $name")
    }
}
