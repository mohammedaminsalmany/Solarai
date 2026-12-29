package app.darlex.workspace

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URLEncoder
import java.util.Locale

/**
 * Solar 2.10.0 — autonomous AI browser engine: pure-Kotlin intent router, 13-action schema/parser
 * with JSON repair, permission-only guardrail, deep DOM snapshot model/formatter, step scratchpad,
 * goal-progress verifier, multi-site comparison collection and 20-step loop budget.
 *
 * ZERO Android imports: every rule here is unit-tested on the JVM.
 *
 * The user's request (v2.9.9): "Add a browser control system that processes requests and routes
 * them to AI when a user requests to do something, such as requests to register on a site, check
 * product prices on Amazon and other stores, or see a user's latest post on a social network."
 * The user's feedback (v2.10.0): "The browser control system is very weak and ignorant. This
 * system should be extremely advanced, powerful, and intelligent enough to do everything
 * automatically, only requesting permissions from the user, and also have a high level of
 * understanding."
 */

object BrowserTaskKind {
    const val PRICE_CHECK = "price"
    const val SOCIAL_LATEST_POST = "social"
    const val SITE_ACTION = "site"
    // v2.10.0 — multi-site comparison (e.g. "compare AirPods Pro on Amazon and eBay").
    const val COMPARE = "compare"
}

/** One site in a multi-site task queue. */
data class BrowserQueueItem(
    val site: String = "",
    val url: String = "",
    val query: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        try { put("site", site); put("url", url); put("query", query) } catch (_: Exception) {}
    }

    companion object {
        fun fromJson(o: JSONObject?): BrowserQueueItem? {
            if (o == null) return null
            val url = BrowserUrlGuard.clean(o.optString("url", "")) ?: return null
            return BrowserQueueItem(o.optString("site", ""), url, o.optString("query", ""))
        }
    }
}

/** A routed browser task (what site to open, why, and where to start). */
data class BrowserTask(
    val kind: String = BrowserTaskKind.PRICE_CHECK,
    val site: String = "",
    val query: String = "",
    val url: String = "",
    val badge: String = "Price check",
    val title: String = "",
    val prompt: String = "",
    // v2.10.0 — optional filters such as "under $50" and the site queue for multi-site tasks.
    val filters: String = "",
    val queue: List<BrowserQueueItem> = emptyList()
) {
    /** Compact card title, e.g. "Price check · Amazon". */
    fun cardTitle(): String = badge + " · " + site

    /** The first step line, e.g. "Searching Amazon for AirPods Pro…". */
    fun initialStepText(): String = when (kind) {
        BrowserTaskKind.PRICE_CHECK -> "Searching " + site + " for " + query + "…"
        BrowserTaskKind.COMPARE -> "Comparing " + query + " on " + site + "…"
        BrowserTaskKind.SOCIAL_LATEST_POST -> "Opening " + site + " profile " + query + "…"
        else -> "Opening " + site + "…"
    }

    /** Sites visited in order: the task queue when present, otherwise the single starting site. */
    fun sites(): List<BrowserQueueItem> =
        if (queue.isNotEmpty()) queue else listOf(BrowserQueueItem(site, url, query))
}

/** The compact card stored on the assistant message (persisted with the chat). */
data class BrowserCard(
    val kind: String = BrowserTaskKind.PRICE_CHECK,
    val badge: String = "Price check",
    val site: String = "",
    val query: String = "",
    val url: String = "",
    val prompt: String = "",
    val status: String = BrowserAgentStatus.READY,
    val done: Boolean = false,
    val filters: String = "",
    val queue: List<BrowserQueueItem> = emptyList()
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("kind", kind)
            o.put("badge", badge)
            o.put("site", site)
            o.put("query", query)
            o.put("url", url)
            o.put("prompt", prompt)
            o.put("status", status)
            o.put("done", done)
            if (filters.isNotBlank()) o.put("filters", filters)
            if (queue.isNotEmpty()) {
                val arr = JSONArray()
                for (q in queue) arr.put(q.toJson())
                o.put("queue", arr)
            }
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject?): BrowserCard? {
            if (o == null) return null
            val url = o.optString("url", "")
            if (url.isBlank()) return null
            val queue = ArrayList<BrowserQueueItem>()
            val qa = o.optJSONArray("queue")
            if (qa != null) for (i in 0 until minOf(qa.length(), 6)) {
                BrowserQueueItem.fromJson(qa.optJSONObject(i))?.let { queue.add(it) }
            }
            return BrowserCard(
                kind = o.optString("kind", BrowserTaskKind.PRICE_CHECK),
                badge = o.optString("badge", "Price check"),
                site = o.optString("site", ""),
                query = o.optString("query", ""),
                url = url,
                prompt = o.optString("prompt", ""),
                status = o.optString("status", BrowserAgentStatus.READY),
                done = o.optBoolean("done", false),
                filters = o.optString("filters", ""),
                queue = queue
            )
        }

        fun fromTask(task: BrowserTask, status: String = BrowserAgentStatus.READY): BrowserCard = BrowserCard(
            kind = task.kind,
            badge = task.badge,
            site = task.site,
            query = task.query,
            url = task.url,
            prompt = task.prompt,
            status = status,
            done = false,
            filters = task.filters,
            queue = task.queue
        )
    }
}

// ============================================================================
// 1. Intent router — BrowserTaskDetector
// ============================================================================

object BrowserTaskDetector {

    private data class Store(
        val name: String,
        val regex: Regex,
        val searchBase: String,
        val home: String,
        val faRegex: Regex? = null
    )

    private val STORES: List<Store> = listOf(
        Store("Amazon", Regex("""\bamazon(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.amazon.com/s?k=", "https://www.amazon.com/", Regex("""آمازون|امازون""")),
        Store("eBay", Regex("""\be\s?bay(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.ebay.com/sch/i.html?_nkw=", "https://www.ebay.com/", Regex("""ای[\u200c ]?بی""")),
        Store("Walmart", Regex("""\bwalmart(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.walmart.com/search?q=", "https://www.walmart.com/", Regex("""وال[\u200c ]?مارت""")),
        Store("Target", Regex("""\btarget(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.target.com/s?searchTerm=", "https://www.target.com/", Regex("""تارگت""")),
        Store("Best Buy", Regex("""\bbest\s?buy(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.bestbuy.com/site/searchpage.jsp?st=", "https://www.bestbuy.com/", Regex("""بست[\u200c ]?بای""")),
        Store("AliExpress", Regex("""\bali\s?express(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.aliexpress.com/wholesale?SearchText=", "https://www.aliexpress.com/", Regex("""علی[\u200c ]?اکسپرس""")),
        Store("Etsy", Regex("""\betsy(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.etsy.com/search?q=", "https://www.etsy.com/", Regex("""ایتسی|اتسی""")),
        Store("Newegg", Regex("""\bnewegg(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.newegg.com/p/pl?d=", "https://www.newegg.com/", Regex("""نیو[\u200c ]?اگ""")),
        Store("Costco", Regex("""\bcostco(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.costco.com/CatalogSearch?keyword=", "https://www.costco.com/", Regex("""کاستکو""")),
        Store("Home Depot", Regex("""\bhome\s?depot(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.homedepot.com/s/", "https://www.homedepot.com/", Regex("""هوم[\u200c ]?دیپو"""))
    )

    private val PRICE_WORD = Regex("""\b(price|prices|pricing|cost|costs|how\s+much|deal|deals|discount|discounts|cheap|cheapest|cheaper|compare|comparison|on\s+sale|sale\s+price|best\s+rated|top\s+rated|highest\s+rated)\b""", RegexOption.IGNORE_CASE)
    private val STOCK_WORD = Regex("""\b(in\s+stock|out\s+of\s+stock|stock\s+status|is\s+it\s+available|availability|available\s+at)\b""", RegexOption.IGNORE_CASE)
    private val PRICE_VERB = Regex("""\b(check|find|look\s*up|lookup|search|see|show|tell\s+me|compare|get|track|what(?:'s|\s+is|\s+are)|how\s+much|is\s+there|any|is|are|does|do)\b|^\s*prices?\s+(of|for)\b""", RegexOption.IGNORE_CASE)
    private val PRICE_REJECT = Regex("""\b(return\s+policy|refund|shipping\s+policy|seller\s+fees?|marketplace\s+fees?|owner|ceo|stock\s+price|share\s+price|revenue|founded|headquarters|customer\s+service|privacy\s+policy|terms\s+of\s+service|business\s+models?|history|how\s+does|how\s+do|how\s+can|why\s+do|why\s+does|explain|differ|news)\b""", RegexOption.IGNORE_CASE)
    private val STORE_SEARCH_VERB = Regex("""\b(search|browse|look\s*up|find\s+(?:me\s+)?(?:a|an|the|some|any)?|shop\s+for)\b""", RegexOption.IGNORE_CASE)
    private val COMPARE_WORD = Regex("""\b(compare|comparison|versus|vs\.?|cheaper|cheapest\s+(?:of|between))\b""", RegexOption.IGNORE_CASE)
    private val FILTER_PHRASE = Regex("""(?i)\b(?:under|below|less\s+than|over|above|around)\s*\$?\s*\d[\d,.]*""")
    private val FA_PRICE_WORD = Regex("""قیمت|چنده|چقدر|ارزان[\u200c ]?ترین|ارزانترین""")
    private val FA_SITE_ACTION = Regex("""ثبت[\u200c ]?نام|حساب\s+کاربری|ورود\s+به|لاگین|وارد\s+شو|پر\s+کن|رزرو""")
    private val FA_OPEN = Regex("""^\s*(?:برو\s+به|برو|باز\s+کن\s+برای\s+من|باز\s+کن)\s+(.+?)\s+(?:و|را\s+باز\s+کن\s+و)\s+(.+)$""")

    private val PERSIAN_STOPWORDS = listOf(
        "قیمت", "چنده", "چقدر", "چند", "است", "هست", "ارزان‌ترین", "ارزانترین", "ارزون‌ترین", "بهترین",
        "آخرین", "جدیدترین", "تازه‌ترین", "در", "از", "را", "برای", "رو", "و", "به", "با", "تا", "این", "آن",
        "یک", "کن", "کنید", "بگیر", "پیدا", "بگرد", "ببین", "نشان", "لیست", "همه", "تومان", "دلار", "زیر", "کمتر", "برو", "باز", "کنم", "کنی"
    )

    private data class Platform(val name: String, val regex: Regex, val build: (String) -> String, val faRegex: Regex? = null)

    private val PLATFORMS: List<Platform> = listOf(
        Platform("X", Regex("""\b(x\.com|twitter|tweet|tweets|on\s+x\b|x\s+post|x\s+account|x\s+profile|x\s+feed)\b""", RegexOption.IGNORE_CASE), { h -> "https://x.com/" + h }, Regex("""توییتر|ایکس|توییت""")),
        Platform("Instagram", Regex("""\b(instagram|insta|ig)\b""", RegexOption.IGNORE_CASE), { h -> "https://www.instagram.com/" + h + "/" }, Regex("""اینستاگرام|اینستا|ریلز""")),
        Platform("Threads", Regex("""\bthreads(?:\.net)?\b""", RegexOption.IGNORE_CASE), { h -> "https://www.threads.net/@" + h }, Regex("""تریدز""")),
        Platform("TikTok", Regex("""\btik\s?tok\b""", RegexOption.IGNORE_CASE), { h -> "https://www.tiktok.com/@" + h }, Regex("""تیک[\u200c ]?تاک""")),
        Platform("Reddit", Regex("""\breddit\b""", RegexOption.IGNORE_CASE), { h -> "https://www.reddit.com/user/" + h + "/submitted/" }, Regex("""ردیت""")),
        Platform("YouTube", Regex("""\b(youtube|yt)\b""", RegexOption.IGNORE_CASE), { h -> "https://www.youtube.com/@" + h + "/videos" }, Regex("""یو[\u200c ]?تیوب|یوتوب""")),
        Platform("LinkedIn", Regex("""\blinked\s?in\b""", RegexOption.IGNORE_CASE), { h -> "https://www.linkedin.com/in/" + h + "/" }, Regex("""لینکدین|لینک\s?دین""")),
        Platform("GitHub", Regex("""\bgithub\b""", RegexOption.IGNORE_CASE), { h -> "https://github.com/" + h }, Regex("""گیت[\u200c ]?هاب"""))
    )

    private val LATEST_WORD = Regex("""\b(latest|newest|most\s+recent|recent|last|just\s+posted|new)\b""", RegexOption.IGNORE_CASE)
    private val POST_WORD = Regex("""\b(post|posts|tweet|tweets|video|videos|reel|reels|thread|threads|update|updates|activity|feed|status|upload|uploads|repo|repository|commit|commits|release|releases|tag|tags|star|stars)\b""", RegexOption.IGNORE_CASE)
    private val FA_LATEST_WORD = Regex("""آخرین|جدیدترین|تازه[\u200c ]?ترین""")
    private val FA_POST_WORD = Regex("""پست|توییت|ویدیو|ویدئو|ریلز|آپدیت|به[\u200c ]?روزرسانی|انتشار|نسخه""")
    private val RELEASE_WORD = Regex("""\b(release|releases|version|versions|tag|tags)\b""", RegexOption.IGNORE_CASE)

    private val SITE_ACTION = Regex("""\b(register|sign\s*up|signup|create\s+(?:an?\s+)?account|make\s+(?:an?\s+)?account|log\s*in|login|sign\s*in|signin|fill\s+(?:in|out)?\s*(?:the\s+|a\s+)?form|fill\s+a\s+form|fill\s+out|book\s+(?:a\s+|an\s+|the\s+)?(?:table|room|ticket|tickets|flight|hotel|appointment|reservation|stay)|reserve\s+(?:a\s+|an\s+|the\s+)?\w+|reservation|check\s+(?:the\s+)?(?:availability|flights?|hotels?|tickets?|status|hours|times|seat|seats)|availability|complete\s+registration|delete\s+(?:my\s+|the\s+)?account|add\s+to\s+cart|apply\s+for|submit\s+(?:the\s+|a\s+|an\s+)?(?:form|application|report))\b""", RegexOption.IGNORE_CASE)
    private val OPEN_AND = Regex("""^\s*(?:open|go\s+to|visit|navigate\s+to|head\s+to)\s+(.+?)\s+and\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val ABSTRACT_START = Regex("""^\s*(write|explain|describe|summarize|translate|define|compare|what\s+does|how\s+does|how\s+do\s+i|how\s+can\s+i|why\s+does|why\s+do|who\s+owns|who\s+made|give\s+me|tell\s+me\s+about)\b""", RegexOption.IGNORE_CASE)

    private val URL_REGEX = Regex("""(?i)(?<![@\w.-])(?:https?://[^\s<>"']+|www\.[a-z0-9-]+(?:\.[a-z0-9-]+)+(?:/[^\s<>"']*)?|[a-z0-9][a-z0-9-]{0,62}\.(?:com|org|net|io|dev|app|co|ai|gg|me|tv|shop|store|us|uk|de|info|edu|gov)(?:/[^\s<>"']*)?)""")

    private data class KnownSite(val name: String, val regex: Regex, val home: String, val hosts: List<String>)

    private val KNOWN_SITES: List<KnownSite> = listOf(
        KnownSite("Amazon", Regex("""\bamazon(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.amazon.com/", listOf("amazon.com")),
        KnownSite("eBay", Regex("""\be\s?bay(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.ebay.com/", listOf("ebay.com")),
        KnownSite("Walmart", Regex("""\bwalmart(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.walmart.com/", listOf("walmart.com")),
        KnownSite("Target", Regex("""\btarget(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.target.com/", listOf("target.com")),
        KnownSite("Best Buy", Regex("""\bbest\s?buy(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.bestbuy.com/", listOf("bestbuy.com")),
        KnownSite("AliExpress", Regex("""\bali\s?express(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.aliexpress.com/", listOf("aliexpress.com")),
        KnownSite("Etsy", Regex("""\betsy(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.etsy.com/", listOf("etsy.com")),
        KnownSite("Newegg", Regex("""\bnewegg(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.newegg.com/", listOf("newegg.com")),
        KnownSite("Costco", Regex("""\bcostco(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.costco.com/", listOf("costco.com")),
        KnownSite("Home Depot", Regex("""\bhome\s?depot(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.homedepot.com/", listOf("homedepot.com")),
        KnownSite("X", Regex("""\b(x\.com|twitter|on\s+x\b|to\s+x\b|at\s+x\b|x\s+account)\b""", RegexOption.IGNORE_CASE), "https://x.com/", listOf("x.com", "twitter.com")),
        KnownSite("Instagram", Regex("""\b(instagram|insta)\b""", RegexOption.IGNORE_CASE), "https://www.instagram.com/", listOf("instagram.com")),
        KnownSite("Threads", Regex("""\bthreads(?:\.net)?\b""", RegexOption.IGNORE_CASE), "https://www.threads.net/", listOf("threads.net", "threads.com")),
        KnownSite("TikTok", Regex("""\btik\s?tok\b""", RegexOption.IGNORE_CASE), "https://www.tiktok.com/", listOf("tiktok.com")),
        KnownSite("Reddit", Regex("""\breddit(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.reddit.com/", listOf("reddit.com")),
        KnownSite("YouTube", Regex("""\b(youtube|yt)\b""", RegexOption.IGNORE_CASE), "https://www.youtube.com/", listOf("youtube.com", "youtu.be")),
        KnownSite("LinkedIn", Regex("""\blinked\s?in(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.linkedin.com/", listOf("linkedin.com")),
        KnownSite("GitHub", Regex("""\bgithub(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://github.com/", listOf("github.com")),
        KnownSite("Facebook", Regex("""\bfacebook(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.facebook.com/", listOf("facebook.com")),
        KnownSite("Google", Regex("""\bgoogle(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.google.com/", listOf("google.com")),
        KnownSite("Gmail", Regex("""\bgmail(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://mail.google.com/", listOf("gmail.com", "mail.google.com")),
        KnownSite("Outlook", Regex("""\boutlook(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://outlook.live.com/", listOf("outlook.com", "outlook.live.com")),
        KnownSite("Apple", Regex("""\b(apple\.com|apple\s+id|icloud)\b""", RegexOption.IGNORE_CASE), "https://www.apple.com/", listOf("apple.com", "icloud.com")),
        KnownSite("Microsoft", Regex("""\bmicrosoft(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.microsoft.com/", listOf("microsoft.com")),
        KnownSite("Netflix", Regex("""\bnetflix(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.netflix.com/", listOf("netflix.com")),
        KnownSite("Spotify", Regex("""\bspotify(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://accounts.spotify.com/", listOf("spotify.com")),
        KnownSite("Discord", Regex("""\bdiscord(?:\.com|\.gg)?\b""", RegexOption.IGNORE_CASE), "https://discord.com/", listOf("discord.com", "discord.gg")),
        KnownSite("PayPal", Regex("""\bpaypal(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.paypal.com/", listOf("paypal.com")),
        KnownSite("Notion", Regex("""\bnotion(?:\.so|\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.notion.so/", listOf("notion.so", "notion.com")),
        KnownSite("Slack", Regex("""\bslack(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://slack.com/", listOf("slack.com")),
        KnownSite("ChatGPT", Regex("""\b(chatgpt|chat\s*gpt)\b""", RegexOption.IGNORE_CASE), "https://chatgpt.com/", listOf("chatgpt.com", "chat.openai.com")),
        KnownSite("OpenAI", Regex("""\bopenai(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://openai.com/", listOf("openai.com")),
        KnownSite("Figma", Regex("""\bfigma(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.figma.com/", listOf("figma.com")),
        KnownSite("Canva", Regex("""\bcanva(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.canva.com/", listOf("canva.com")),
        KnownSite("Zoom", Regex("""\bzoom(?:\.us|\.com)?\b""", RegexOption.IGNORE_CASE), "https://zoom.us/", listOf("zoom.us", "zoom.com")),
        KnownSite("Dropbox", Regex("""\bdropbox(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.dropbox.com/", listOf("dropbox.com")),
        KnownSite("Airbnb", Regex("""\bairbnb(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.airbnb.com/", listOf("airbnb.com")),
        KnownSite("Booking.com", Regex("""\bbooking\.com\b|\bbooking\b""", RegexOption.IGNORE_CASE), "https://www.booking.com/", listOf("booking.com")),
        KnownSite("Expedia", Regex("""\bexpedia(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.expedia.com/", listOf("expedia.com")),
        KnownSite("OpenTable", Regex("""\bopentable(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.opentable.com/", listOf("opentable.com")),
        KnownSite("Uber", Regex("""\buber(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.uber.com/", listOf("uber.com")),
        KnownSite("DoorDash", Regex("""\bdoordash(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.doordash.com/", listOf("doordash.com")),
        KnownSite("Pinterest", Regex("""\bpinterest(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.pinterest.com/", listOf("pinterest.com")),
        KnownSite("Twitch", Regex("""\btwitch(?:\.tv|\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.twitch.tv/", listOf("twitch.tv")),
        KnownSite("Steam", Regex("""\bsteam(?:powered)?\.com\b|\bsteam\b""", RegexOption.IGNORE_CASE), "https://store.steampowered.com/", listOf("steampowered.com")),
        KnownSite("Shopify", Regex("""\bshopify(?:\.com)?\b""", RegexOption.IGNORE_CASE), "https://www.shopify.com/", listOf("shopify.com")),
        KnownSite("Wikipedia", Regex("""\bwikipedia(?:\.org)?\b""", RegexOption.IGNORE_CASE), "https://www.wikipedia.org/", listOf("wikipedia.org"))
    )

    private data class FaSiteAlias(val regex: Regex, val name: String)

    private val FA_KNOWN_SITES: List<FaSiteAlias> = listOf(
        FaSiteAlias(Regex("""آمازون|امازون"""), "Amazon"),
        FaSiteAlias(Regex("""ای[\u200c ]?بی"""), "eBay"),
        FaSiteAlias(Regex("""وال[\u200c ]?مارت"""), "Walmart"),
        FaSiteAlias(Regex("""تارگت"""), "Target"),
        FaSiteAlias(Regex("""بست[\u200c ]?بای"""), "Best Buy"),
        FaSiteAlias(Regex("""توییتر|ایکس"""), "X"),
        FaSiteAlias(Regex("""اینستاگرام|اینستا"""), "Instagram"),
        FaSiteAlias(Regex("""ردیت"""), "Reddit"),
        FaSiteAlias(Regex("""یو[\u200c ]?تیوب|یوتوب"""), "YouTube"),
        FaSiteAlias(Regex("""گیت[\u200c ]?هاب"""), "GitHub"),
        FaSiteAlias(Regex("""تیک[\u200c ]?تاک"""), "TikTok"),
        FaSiteAlias(Regex("""لینکدین"""), "LinkedIn"),
        FaSiteAlias(Regex("""تریدز"""), "Threads")
    )

    private val STOP_WORDS = setOf(
        "the", "a", "an", "my", "his", "her", "their", "this", "that", "latest", "newest", "new", "recent",
        "last", "post", "posts", "tweet", "tweets", "video", "videos", "update", "updates", "on", "in", "at",
        "to", "for", "of", "from", "profile", "account", "user", "news", "check", "see", "show", "me", "what",
        "whats", "is", "are", "did", "x", "twitter", "instagram", "reddit", "youtube", "github", "tiktok",
        "threads", "linkedin", "platform", "page", "today", "just", "posted", "most", "reel", "reels", "thread"
    )

    /**
     * Classifies [prompt] as an interactive browser task, or returns null so ordinary chat stays
     * fast (math, identity, code, greetings, translations and simple factual questions).
     */
    fun detect(prompt: String?): BrowserTask? {
        val raw = prompt?.trim().orEmpty()
        if (raw.isEmpty() || raw.length > 500) return null
        if (raw.contains("```")) return null
        val text = raw.lowercase(Locale.ROOT)
        compareTask(raw, text)?.let { return it }
        priceCheck(raw, text)?.let { return it }
        socialLatest(raw, text)?.let { return it }
        redditSearch(raw, text)?.let { return it }
        siteAction(raw, text)?.let { return it }
        return null
    }

    /** Rebuilds a task from a persisted card (when reopening an older browser card). */
    fun fromCard(card: BrowserCard?): BrowserTask? {
        if (card == null) return null
        val url = BrowserUrlGuard.clean(card.url) ?: return null
        return BrowserTask(card.kind, card.site, card.query, url, card.badge, card.query, card.prompt, card.filters, card.queue)
    }

    // ---------------------------------------------------------------- helpers

    private fun storeMatch(text: String, s: Store): Int {
        val a = s.regex.find(text)?.range?.first
        val b = s.faRegex?.find(text)?.range?.first
        return when {
            a == null && b == null -> -1
            a == null -> b!!
            b == null -> a
            else -> minOf(a, b)
        }
    }

    /** Every store mentioned in [text], sorted by first appearance. */
    private fun findStores(text: String): List<Store> =
        STORES.mapNotNull { s -> storeMatch(text, s).let { if (it >= 0) it to s else null } }
            .sortedBy { it.first }.map { it.second }

    private fun findStore(text: String): Store? = findStores(text).firstOrNull()

    // ---------------------------------------------------------------- multi-site compare

    private fun compareTask(raw: String, text: String): BrowserTask? {
        if (!COMPARE_WORD.containsMatchIn(text)) return null
        if (PRICE_REJECT.containsMatchIn(text)) return null
        val found = findStores(text)
        if (found.size < 2) return null
        val stores = found.take(4)
        val query = cleanProductQuery(raw, stores, stripConjunctions = true)
        if (query.isBlank() || query.length < 2) return null
        val queue = stores.map { s -> BrowserQueueItem(s.name, s.searchBase + enc(query), query) }
        if (queue.any { BrowserUrlGuard.clean(it.url) == null }) return null
        return BrowserTask(
            kind = BrowserTaskKind.COMPARE,
            site = stores.joinToString(" + ") { it.name },
            query = query,
            url = queue[0].url,
            badge = "Compare",
            title = query,
            prompt = raw,
            filters = FILTER_PHRASE.find(raw)?.value?.trim() ?: "",
            queue = queue
        )
    }

    // ---------------------------------------------------------------- price check

    private fun priceCheck(raw: String, text: String): BrowserTask? {
        val store = findStore(text) ?: return null
        val priceWord = PRICE_WORD.containsMatchIn(text) || FA_PRICE_WORD.containsMatchIn(raw)
        val stockWord = STOCK_WORD.containsMatchIn(text)
        val searchWord = !priceWord && !stockWord && STORE_SEARCH_VERB.containsMatchIn(text)
        if (!priceWord && !stockWord && !searchWord) return null
        if (!PRICE_VERB.containsMatchIn(text) && !FA_PRICE_WORD.containsMatchIn(raw) && !searchWord) return null
        if (PRICE_REJECT.containsMatchIn(text)) return null
        val query = cleanProductQuery(raw, listOf(store))
        if (query.isBlank() || query.length < 2) return null
        val url = store.searchBase + enc(query)
        if (BrowserUrlGuard.clean(url) == null) return null
        val badge = when {
            searchWord -> "Product search"
            stockWord && !priceWord -> "Stock check"
            else -> "Price check"
        }
        return BrowserTask(
            kind = BrowserTaskKind.PRICE_CHECK,
            site = store.name,
            query = query,
            url = url,
            badge = badge,
            title = query,
            prompt = raw,
            filters = FILTER_PHRASE.find(raw)?.value?.trim() ?: ""
        )
    }

    private fun cleanProductQuery(raw: String, stores: List<Store>, stripConjunctions: Boolean = false): String {
        var s = " " + raw.trim() + " "
        s = s.replace(Regex("""(?i)\bhttps?://\S+|www\.\S+"""), " ")
        for (store in stores) {
            val storeSource = store.regex.pattern.replace("(?i)", "").removePrefix("^").removeSuffix("$")
            // "on Amazon", "at Walmart", "from eBay", "در آمازون" …
            s = s.replace(Regex("""(?i)\b(?:on|at|from|via|in|through|of)\s+$storeSource"""), " ")
            s = s.replace(store.regex, " ")
            store.faRegex?.let { fa ->
                s = s.replace(Regex("""(?:در|از|روی|توی|تو)\s*""" + fa.pattern), " ")
                s = s.replace(fa, " ")
            }
        }

        val phrases = listOf(
            Regex("""(?i)\b(?:can|could|would)\s+you\b"""),
            Regex("""(?i)\bplease\b"""),
            Regex("""(?i)\bi\s+(?:want|need|would\s+like)\s+to\b"""),
            Regex("""(?i)\bhelp\s+me\b"""),
            Regex("""(?i)\bwhat\s+(?:does|do)\b"""),
            Regex("""(?i)\bcheck\s+(?:the\s+)?(?:current\s+)?(?:price|prices|pricing)\s+(?:of|for|on|at)\b"""),
            Regex("""(?i)\bcheck\s+(?:the\s+)?(?:cheapest|lowest|best)\s+(?:price|deal)\s+(?:of|for|on)\b"""),
            Regex("""(?i)\bfind\s+(?:the\s+)?(?:cheapest|lowest|best)\s+(?:price|deal)\s+(?:of|for|on)\b"""),
            Regex("""(?i)\bfind\s+(?:the\s+)?(?:price|prices|deal|deals)\s+(?:of|for|on)\b"""),
            Regex("""(?i)\bfind\s+(?:me\s+)?(?:the\s+)?(?:cheapest|lowest|best)\b"""),
            Regex("""(?i)\bcompare\s+(?:the\s+)?(?:current\s+)?(?:prices?|costs?)\s+(?:of|for|on)\b"""),
            Regex("""(?i)\bcompare\s+(?:the\s+)?prices?\b"""),
            Regex("""(?i)\bcompare\b"""),
            Regex("""(?i)\blook\s*up\s+(?:the\s+)?(?:current\s+)?(?:price|prices|cost)\s+(?:of|for|on)\b"""),
            Regex("""(?i)\blook\s*up\b"""),
            Regex("""(?i)\bwhat(?:'s|s|’s)?\s+(?:the\s+)?(?:current\s+)?(?:price|prices|pricing|cost)\s+(?:of|for|on)\b"""),
            Regex("""(?i)\bwhat\s+(?:is|are)\s+(?:the\s+)?(?:current\s+)?(?:price|prices|pricing|cost)\s+(?:of|for|on)\b"""),
            Regex("""(?i)\bwhat(?:'s|s|’s)?\s+(?:the\s+)?(?:cheapest|lowest|best)\s+(?:price|deal)\s+(?:of|for|on)\b"""),
            Regex("""(?i)\bhow\s+much\s+(?:is|are|does|do|would|for)\b"""),
            Regex("""(?i)\bhow\s+much\b"""),
            Regex("""(?i)\bthe\s+(?:current\s+)?(?:price|prices|cost)\s+(?:of|for|on)\b"""),
            Regex("""(?i)\b(?:price|prices|pricing|cost|costs)\s+(?:of|for|on)\b"""),
            Regex("""(?i)\b(?:best|latest|current|today'?s)\s+deals?\s+(?:on|for)\b"""),
            Regex("""(?i)\bdeals?\s+(?:on|for)\b"""),
            Regex("""(?i)\b(?:top|best|highest)\s+rated\b"""),
            Regex("""(?i)\brated\b"""),
            Regex("""(?i)\b(?:under|below|less\s+than|over|above|around)\s*\$?\s*\d[\d,.]*"""),
            Regex("""(?i)\b(?:the\s+)?(?:cheapest|lowest|best)\b"""),
            Regex("""(?i)\b(?:top|best|highest)\b"""),
            Regex("""(?i)\bin\s+stock\b"""),
            Regex("""(?i)\bout\s+of\s+stock\b"""),
            Regex("""(?i)\bis\s+it\s+available\b"""),
            Regex("""(?i)^\s*(?:is|are|does|do)\s+(?:the\s+|a\s+|an\s+)?"""),
            Regex("""(?i)\bsearch\s+for\b"""),
            Regex("""(?i)\bsearch\b"""),
            Regex("""(?i)\bbrowse\b"""),
            Regex("""(?i)\bshop\s+for\b"""),
            Regex("""(?i)^\s*for\s+"""),
            Regex("""(?i)\btell\s+me\b"""),
            Regex("""(?i)\bshow\s+me\b"""),
            Regex("""(?i)\bshow\b"""),
            Regex("""(?i)\bcheck\b"""),
            Regex("""(?i)\bfind\b"""),
            Regex("""(?i)\bbuy\b"""),
            Regex("""(?i)\border\b"""),
            Regex("""(?i)\bget\s+me\b"""),
            Regex("""(?i)\bprice\b"""),
            Regex("""(?i)\bprices\b"""),
            Regex("""(?i)\bcost\b"""),
            Regex("""(?i)\bdeals?\b"""),
            Regex("""(?i)\btoday\b"""),
            Regex("""(?i)\bright\s+now\b"""),
            Regex("""(?i)\bfor\s+me\b"""),
            Regex("""(?i)\bonline\b"""),
            Regex("""(?i)\bsee\b""")
        ) + if (stripConjunctions) listOf(
            Regex("""(?i)\b(?:and|vs\.?|versus|between|or)\b"""),
            Regex("""(?i)\bprices?\s+(?:on|at|between)\b"""),
            Regex("""(?i)\bcheaper\b""")
        ) else emptyList()

        var changed = true
        var guard = 0
        while (changed && guard < 14) {
            changed = false
            guard++
            for (r in phrases) {
                val next = s.replace(r, " ")
                if (next != s) {
                    s = next
                    changed = true
                }
            }
        }
        // Persian stopwords (only when the text carries Persian letters).
        if (s.any { it.code in 0x0600..0x06FF }) {
            for (w in PERSIAN_STOPWORDS) {
                val pat = Regex("""(?:^|[\s،,؟?!.؛;:])""" + Regex.escape(w) + """(?=$|[\s،,؟?!.؛;:])""")
                s = s.replace(pat, " ")
            }
        }
        s = s.replace(Regex("""(?i)^\s*(?:a|an|the)\s+"""), " ")
        s = s.replace(Regex("""\s+"""), " ").trim()
        s = s.trim { ch -> !(ch.isLetterOrDigit() || ch == ' ' || ch == '-' || ch == '+' || ch == '&' || ch == '\'' || ch == '\u200C') }
        return s.trim().take(80)
    }

    private fun enc(s: String): String =
        URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    // ---------------------------------------------------------------- social latest post

    private fun findPlatform(text: String, raw: String): Platform? =
        PLATFORMS.firstOrNull { it.regex.containsMatchIn(text) || (it.faRegex?.containsMatchIn(raw) == true) }

    private fun socialLatest(raw: String, text: String): BrowserTask? {
        val latest = LATEST_WORD.containsMatchIn(text) || FA_LATEST_WORD.containsMatchIn(raw)
        if (!latest) return null
        val atHandle = Regex("""@([A-Za-z0-9_.]{1,30})""").find(raw)?.groupValues?.get(1)?.trimEnd('.')
        var platform = findPlatform(text, raw)
        // "what did @user post last?" with an explicit @handle and post word defaults to X.
        if (platform == null && !atHandle.isNullOrBlank() && POST_WORD.containsMatchIn(text)) platform = PLATFORMS[0]
        if (platform == null) return null
        val postWord = POST_WORD.containsMatchIn(text) || FA_POST_WORD.containsMatchIn(raw)
        if (!postWord && !platform.regex.containsMatchIn(text)) return null
        val handle = extractHandle(raw) ?: return null

        // GitHub release: "latest GitHub release of owner/repo" → /releases
        if (platform.name == "GitHub" && RELEASE_WORD.containsMatchIn(text)) {
            val repo = Regex("""\b([A-Za-z0-9_.-]{2,40}/[A-Za-z0-9_.-]{2,60})\b""").find(raw)?.groupValues?.get(1)
            if (!repo.isNullOrBlank()) {
                val url = "https://github.com/" + repo + "/releases"
                if (BrowserUrlGuard.clean(url) != null) {
                    return BrowserTask(
                        kind = BrowserTaskKind.SOCIAL_LATEST_POST,
                        site = "GitHub",
                        query = repo,
                        url = url,
                        badge = "Latest release",
                        title = repo,
                        prompt = raw
                    )
                }
            }
        }

        val url = platform.build(handle)
        if (BrowserUrlGuard.clean(url) == null) return null
        return BrowserTask(
            kind = BrowserTaskKind.SOCIAL_LATEST_POST,
            site = platform.name,
            query = "@" + handle,
            url = url,
            badge = "Latest post",
            title = "@" + handle,
            prompt = raw
        )
    }

    private fun extractHandle(raw: String): String? {
        val at = Regex("""@([A-Za-z0-9_.]{1,30})""").find(raw)?.groupValues?.get(1)?.trimEnd('.')
        // An explicit @handle is always accepted (even when the handle matches a platform name, e.g. @tiktok).
        if (!at.isNullOrBlank() && isValidHandle(at, allowPlatformName = true)) return at
        val userPrefixed = Regex("""(?i)\b(?:u/|user\s+|profile\s+|account\s+|channel\s+)([A-Za-z0-9_.-]{2,30})""").find(raw)?.groupValues?.get(1)
        if (!userPrefixed.isNullOrBlank() && isValidHandle(userPrefixed, allowPlatformName = true)) return userPrefixed
        val possessive = Regex("""(?i)\b([A-Za-z0-9_.-]{2,30})'s\s+(?:latest|newest|recent|last|new)\b""").find(raw)?.groupValues?.get(1)
        if (!possessive.isNullOrBlank() && isValidHandle(possessive)) return possessive
        val from = Regex("""(?i)\b(?:from|of|for)\s+(?:@)?([A-Za-z0-9_.-]{2,30})""").find(raw)?.groupValues?.get(1)
        if (!from.isNullOrBlank() && isValidHandle(from)) return from
        // "latest post on X by elonmusk"
        val by = Regex("""(?i)\bby\s+(?:@)?([A-Za-z0-9_.-]{2,30})""").find(raw)?.groupValues?.get(1)
        if (!by.isNullOrBlank() && isValidHandle(by)) return by
        return null
    }

    private fun isValidHandle(h: String, allowPlatformName: Boolean = false): Boolean {
        val s = h.trim().trimStart('@')
        if (s.length < 2 || s.length > 30) return false
        if (!Regex("^[A-Za-z0-9_][A-Za-z0-9_.-]*$").matches(s)) return false
        val low = s.lowercase(Locale.ROOT)
        if (!allowPlatformName && low in STOP_WORDS) return false
        if (low.endsWith(".") || low.startsWith(".")) return false
        return true
    }

    // ---------------------------------------------------------------- reddit search

    private fun redditSearch(raw: String, text: String): BrowserTask? {
        if (!Regex("""\breddit\b|ردیت|\br/[A-Za-z0-9_]{2,30}\b""", RegexOption.IGNORE_CASE).containsMatchIn(raw)) return null
        if (LATEST_WORD.containsMatchIn(text) || FA_LATEST_WORD.containsMatchIn(raw)) return null // latest-post path handles it
        // An explicit URL or a site action (create account, log in …) is routed by siteAction instead.
        if (URL_REGEX.containsMatchIn(raw) || SITE_ACTION.containsMatchIn(text)) return null
        val sub = Regex("""(?i)\br/([A-Za-z0-9_]{2,30})\b""").find(raw)?.groupValues?.get(1)
        val intent = Regex("""(?i)\b(check|search|look\s+up|look\s+for|find|see|browse|recommend|recommendations?|what|anyone|reddit)\b""").containsMatchIn(raw)
        if (!intent) return null
        var q = raw
        q = q.replace(Regex("""(?i)\bhttps?://\S+|\bwww\.\S+"""), " ")
        q = q.replace(Regex("""(?i)\br/[A-Za-z0-9_]{2,30}\b"""), " ")
        if (sub != null) q = q.replace(Regex("""(?i)subreddit"""), " ")
        q = q.replace(Regex("""(?i)\b(?:can|could|would)\s+you\b|\bplease\b|\bcheck\b|\bsearch\b|\blook\s+up\b|\blook\s+for\b|\bfind\b|\bsee\b|\bbrowse\b|\bon\s+reddit\b|\breddit\b|\bsubreddit\b|\bfor\b|\babout\b|\bwhat\b|\banyone\b|\brecommend(?:ations?)?\b|\bon\b"""), " ")
        q = q.replace(Regex("""\s+"""), " ").trim().trim('?', '.', ',', '!', ':')
        if (q.length < 2) return null
        val url = if (sub != null) "https://www.reddit.com/r/" + sub + "/search/?q=" + enc(q) + "&restrict_sr=1"
        else "https://www.reddit.com/search/?q=" + enc(q)
        if (BrowserUrlGuard.clean(url) == null) return null
        return BrowserTask(
            kind = BrowserTaskKind.SITE_ACTION,
            site = "Reddit",
            query = if (sub != null) "r/" + sub + " · " + q else q,
            url = url,
            badge = "Site search",
            title = q,
            prompt = raw
        )
    }

    // ---------------------------------------------------------------- site action

    private fun siteAction(raw: String, text: String): BrowserTask? {
        val action = SITE_ACTION.containsMatchIn(text) || FA_SITE_ACTION.containsMatchIn(raw)
        val openMatch = OPEN_AND.find(raw) ?: FA_OPEN.find(raw)
        if (!action && openMatch == null) return null
        val urlMatch = URL_REGEX.find(raw)
        val abstract = ABSTRACT_START.containsMatchIn(raw) && urlMatch == null && openMatch == null
        if (abstract) return null
        // Explicit URL always wins.
        if (urlMatch != null) {
            val token = urlMatch.value.trim().trimEnd('.', ',', ')', '?', '!', '"', '\'', ';')
            val clean = BrowserUrlGuard.clean(ensureScheme(token))
            if (clean != null) {
                val host = hostOf(clean)
                return BrowserTask(
                    kind = BrowserTaskKind.SITE_ACTION,
                    site = siteNameForHost(host),
                    query = token,
                    url = clean,
                    badge = "Site action",
                    title = token,
                    prompt = raw
                )
            }
        }
        if (openMatch != null) {
            val token = openMatch.groupValues[1].trim().trim { it in "\"'()" }
            val known = findKnownSite(token) ?: findKnownSite(raw)
            if (known != null) {
                return BrowserTask(
                    kind = BrowserTaskKind.SITE_ACTION,
                    site = known.name,
                    query = token,
                    url = known.home,
                    badge = "Site action",
                    title = token,
                    prompt = raw
                )
            }
            val clean = BrowserUrlGuard.clean(ensureScheme(token))
            if (clean != null) {
                return BrowserTask(
                    kind = BrowserTaskKind.SITE_ACTION,
                    site = siteNameForHost(hostOf(clean)),
                    query = token,
                    url = clean,
                    badge = "Site action",
                    title = token,
                    prompt = raw
                )
            }
        }
        val known = findKnownSite(raw) ?: return null
        return BrowserTask(
            kind = BrowserTaskKind.SITE_ACTION,
            site = known.name,
            query = known.name,
            url = known.home,
            badge = "Site action",
            title = "on " + known.name,
            prompt = raw
        )
    }

    private fun findKnownSite(text: String): KnownSite? {
        var best: KnownSite? = null
        var bestIndex = Int.MAX_VALUE
        for (k in KNOWN_SITES) {
            val m = k.regex.find(text) ?: continue
            if (m.range.first < bestIndex) {
                bestIndex = m.range.first
                best = k
            }
        }
        if (best != null) return best
        for (a in FA_KNOWN_SITES) {
            val m = a.regex.find(text) ?: continue
            if (m.range.first < bestIndex) {
                val k = KNOWN_SITES.firstOrNull { it.name == a.name } ?: continue
                bestIndex = m.range.first
                best = k
            }
        }
        return best
    }

    private fun ensureScheme(token: String): String {
        val t = token.trim()
        return when {
            t.startsWith("http://", ignoreCase = true) || t.startsWith("https://", ignoreCase = true) -> t
            else -> "https://" + t
        }
    }

    private fun hostOf(url: String): String = try {
        java.net.URI(url).host?.lowercase(Locale.ROOT)?.removePrefix("www.") ?: ""
    } catch (_: Exception) {
        ""
    }

    private fun siteNameForHost(host: String): String {
        val h = host.lowercase(Locale.ROOT).removePrefix("www.")
        if (h.isEmpty()) return "Website"
        for (k in KNOWN_SITES) {
            for (kh in k.hosts) {
                if (h == kh || h.endsWith("." + kh)) return k.name
            }
        }
        val label = h.substringBefore('.').replace('-', ' ').replace('_', ' ').trim()
        if (label.isEmpty()) return "Website"
        return label.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase(Locale.ROOT) } }
    }
}

// ============================================================================
// 2. Permission kinds, action schema, parser and URL safety
// ============================================================================

object PermissionKind {
    const val LOGIN_CREDENTIALS = "LOGIN_CREDENTIALS"
    const val CAPTCHA_CHECK = "CAPTCHA_CHECK"
    const val PAYMENT_OR_CHECKOUT = "PAYMENT_OR_CHECKOUT"
    const val FINAL_SUBMIT = "FINAL_SUBMIT"
    const val OTP_CODE = "OTP_CODE"

    val ALL: List<String> = listOf(LOGIN_CREDENTIALS, CAPTCHA_CHECK, PAYMENT_OR_CHECKOUT, FINAL_SUBMIT, OTP_CODE)

    fun normalize(raw: String?): String {
        val v = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return when {
            v.isEmpty() -> FINAL_SUBMIT
            v.contains("login") || v.contains("log_in") || v.contains("sign") || v.contains("credential") || v.contains("password") -> LOGIN_CREDENTIALS
            v.contains("captcha") || v.contains("human") || v.contains("robot") || v.contains("challenge") -> CAPTCHA_CHECK
            v.contains("pay") || v.contains("card") || v.contains("checkout") || v.contains("purchase") -> PAYMENT_OR_CHECKOUT
            v.contains("otp") || v.contains("2fa") || v.contains("code") || v.contains("verification") -> OTP_CODE
            else -> FINAL_SUBMIT
        }
    }

    fun label(kind: String): String = when (normalize(kind)) {
        LOGIN_CREDENTIALS -> "Sign-in needed"
        CAPTCHA_CHECK -> "Verify you're human"
        PAYMENT_OR_CHECKOUT -> "Payment approval"
        OTP_CODE -> "Verification code needed"
        else -> "Confirm final action"
    }

    fun inferFromReason(reason: String?): String {
        val r = reason?.lowercase(Locale.ROOT).orEmpty()
        return when {
            r.contains("captcha") || r.contains("human") || r.contains("robot") || r.contains("press & hold") || r.contains("press and hold") || r.contains("challenge") -> CAPTCHA_CHECK
            r.contains("password") || r.contains("sign in") || r.contains("sign-in") || r.contains("log in") || r.contains("login") || r.contains("sign up") || r.contains("sign-up") || r.contains("username") -> LOGIN_CREDENTIALS
            r.contains("card") || r.contains("cvv") || r.contains("cvc") || r.contains("payment") || r.contains("checkout") || r.contains("pay") -> PAYMENT_OR_CHECKOUT
            r.contains("otp") || r.contains("verification code") || r.contains("one-time") || r.contains("2fa") || r.contains("code") -> OTP_CODE
            else -> FINAL_SUBMIT
        }
    }

    // ------------------------------------------------------------------------------------
    // v2.10.2 — permission-only inline prompt helpers (the user never opens a browser).
    // ------------------------------------------------------------------------------------

    /**
     * True for permissions that are a simple "go ahead?" confirmation and can be answered
     * with Allow (runs the paused step) / Deny (stops cleanly): final submits and payment
     * approvals. Sign-in, human check, verification code and card entry are NOT confirmable.
     */
    fun isConfirmable(kind: String): Boolean {
        val k = normalize(kind)
        return k == FINAL_SUBMIT || k == PAYMENT_OR_CHECKOUT
    }

    /**
     * Confirmable for one specific pending action: a card / password field can never be run
     * automatically, so only click-style payment approvals (Pay now / Place order) allow Allow.
     */
    fun confirmableFor(action: BrowserAction?, kind: String): Boolean {
        val k = normalize(kind)
        if (k == FINAL_SUBMIT) return true
        if (k == PAYMENT_OR_CHECKOUT) {
            return action == null || action is BrowserAction.Click || action is BrowserAction.Done
        }
        return false
    }

    /** True when the paused step needs the user on the website itself (sign-in, human, code). */
    fun requiresSiteStep(kind: String): Boolean = !isConfirmable(kind)

    /**
     * One clear sentence shown inside the inline permission request card explaining what
     * Solar needs permission for — never a password, card number or other secret.
     */
    fun cardExplanation(kind: String): String = when (normalize(kind)) {
        LOGIN_CREDENTIALS -> "This step needs a site sign-in on the website itself. Open the site in your browser to sign in, or deny to stop."
        CAPTCHA_CHECK -> "This step needs a human verification on the website itself. Open the site in your browser to complete it, or deny to stop."
        OTP_CODE -> "This step needs a verification code entered on the website itself. Open the site in your browser to enter it, or deny to stop."
        PAYMENT_OR_CHECKOUT -> "This step needs your payment details entered on the website itself. Open the site in your browser to finish, or deny to stop."
        else -> "Solar paused before this step. Allow to continue, or deny to stop."
    }
}

/** A permission request: the ONLY reason the agent pauses. */
data class BrowserPermission(val kind: String = PermissionKind.FINAL_SUBMIT, val reason: String = "") {
    fun label(): String = PermissionKind.label(kind)
}

data class TypeField(val elementId: String = "", val label: String = "", val text: String = "")

sealed class BrowserAction {
    data class Navigate(val url: String) : BrowserAction()
    data class Click(val elementId: String, val label: String = "") : BrowserAction()
    data class Type(val elementId: String, val label: String = "", val text: String = "", val submit: Boolean = false) : BrowserAction()
    data class MultiType(val fields: List<TypeField> = emptyList(), val submit: Boolean = false) : BrowserAction()
    data class Select(val elementId: String, val label: String = "", val value: String = "") : BrowserAction()
    data class PressKey(val key: String = "Enter") : BrowserAction()
    data class Scroll(val direction: String = "down", val amount: Int = 1) : BrowserAction()
    object Back : BrowserAction()
    data class Wait(val ms: Int = 800, val reason: String = "") : BrowserAction()
    object DismissPopup : BrowserAction()
    data class ExtractList(val focus: String = "") : BrowserAction()
    data class AskPermission(val reason: String = "", val kind: String = PermissionKind.FINAL_SUBMIT) : BrowserAction()
    data class Done(val summary: String = "", val findings: List<String> = emptyList(), val sourceUrl: String = "") : BrowserAction()
    // Legacy aliases kept so older persisted planner output still parses.
    data class AskUser(val reason: String = "") : BrowserAction()
    data class Extract(val focus: String = "") : BrowserAction()

    /** Stable signature used for loop / stuck detection. */
    fun signature(): String = when (this) {
        is Navigate -> "navigate:" + url
        is Click -> "click:" + elementId + ":" + label.lowercase(Locale.ROOT)
        is Type -> "type:" + elementId + ":" + submit + ":" + text
        is MultiType -> "multi_type:" + fields.joinToString("|") { it.elementId + "=" + it.text } + ":" + submit
        is Select -> "select:" + elementId + ":" + value.lowercase(Locale.ROOT)
        is PressKey -> "press_key:" + key.lowercase(Locale.ROOT)
        is Scroll -> "scroll:" + direction + ":" + amount
        is Back -> "back"
        is Wait -> "wait:" + ms
        is DismissPopup -> "dismiss_popup"
        is ExtractList -> "extract_list:" + focus.lowercase(Locale.ROOT)
        is AskPermission -> "ask_permission:" + kind + ":" + reason.lowercase(Locale.ROOT).take(60)
        is Done -> "done:" + summary.take(60)
        is AskUser -> "ask_user:" + reason.lowercase(Locale.ROOT).take(60)
        is Extract -> "extract:" + focus.lowercase(Locale.ROOT)
    }

    fun name(): String = when (this) {
        is Navigate -> "navigate"
        is Click -> "click"
        is Type -> "type"
        is MultiType -> "multi_type"
        is Select -> "select"
        is PressKey -> "press_key"
        is Scroll -> "scroll"
        is Back -> "back"
        is Wait -> "wait"
        is DismissPopup -> "dismiss_popup"
        is ExtractList -> "extract_list"
        is AskPermission, is AskUser, is Extract -> if (this is Extract) "extract_list" else "ask_permission"
        is Done -> "done"
    }

    /** True for actions that pause the loop for the user. */
    fun isPermission(): Boolean = this is AskPermission || this is AskUser
}

/** SSRF guard shared by the planner parser and every navigation the browser performs. */
object BrowserUrlGuard {
    /** Only http/https URLs on public hosts, standard ports; blocks file:, javascript:, data:, private IPs. */
    fun isAllowed(url: String?): Boolean = PageUrlGuard.sanitize(url) != null

    /** Returns the cleaned URL when allowed, null otherwise. */
    fun clean(url: String?): String? = PageUrlGuard.sanitize(url)
}

/**
 * v2.10.0 — robust JSON repair for planner replies: strips code fences / prose, extracts the
 * first balanced object, normalizes smart quotes, single-quoted strings, unquoted keys, JS
 * comments and trailing commas. Returns null when nothing parseable remains.
 */
object BrowserJsonRepair {

    fun repair(raw: String?): String? {
        var s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        // Strip markdown code fences (```json ... ``` or ``` ... ```).
        if (s.contains("```")) {
            val idx = s.indexOf("```")
            val after = s.indexOf('\n', idx)
            if (after >= 0) {
                val rest = s.substring(after + 1)
                val close = rest.indexOf("```")
                s = if (close >= 0) rest.substring(0, close).trim() else rest.trim()
            } else {
                s = s.replace("```json", "").replace("```JSON", "").replace("```", "").trim()
            }
        }
        val start = s.indexOf('{')
        if (start < 0) return null
        val balanced = firstBalancedObject(s, start)
        if (balanced == null) return null
        var body = balanced
        // Smart quotes → straight quotes.
        body = body.replace('\u201C', '"').replace('\u201D', '"').replace('\u2018', '\'').replace('\u2019', '\'')
        body = stripComments(body)
        body = singleToDoubleQuotes(body)
        body = quoteUnquotedKeys(body)
        body = removeTrailingCommas(body)
        return try {
            JSONObject(body)
            body
        } catch (_: Exception) {
            // Second chance: some models escape inner quotes oddly — try the lenient tokener.
            try {
                JSONTokener(body).nextValue()
                body
            } catch (_: Exception) {
                null
            }
        }
    }

    /** Index of the '}' matching the '{' at [start] (string- and escape-aware), or null. */
    fun firstBalancedObject(s: String, start: Int): String? {
        var depth = 0
        var inStr = false
        var quote = '"'
        var escape = false
        for (i in start until s.length) {
            val c = s[i]
            if (inStr) {
                if (escape) { escape = false; continue }
                if (c == '\\') { escape = true; continue }
                if (c == quote) inStr = false
                continue
            }
            when (c) {
                '"', '\'' -> { inStr = true; quote = c }
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return s.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private fun stripComments(s: String): String {
        val sb = StringBuilder()
        var inStr = false
        var quote = '"'
        var escape = false
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (inStr) {
                sb.append(c)
                if (escape) escape = false
                else if (c == '\\') escape = true
                else if (c == quote) inStr = false
                i++
                continue
            }
            if (c == '"' || c == '\'') { inStr = true; quote = c; sb.append(c); i++; continue }
            if (c == '/' && i + 1 < s.length && s[i + 1] == '/') {
                while (i < s.length && s[i] != '\n') i++
                continue
            }
            if (c == '/' && i + 1 < s.length && s[i + 1] == '*') {
                i += 2
                while (i + 1 < s.length && !(s[i] == '*' && s[i + 1] == '/')) i++
                i += 2
                continue
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    /** Converts single-quoted JSON strings to double-quoted ones (other chars untouched). */
    private fun singleToDoubleQuotes(s: String): String {
        val sb = StringBuilder()
        var i = 0
        var inDouble = false
        var escape = false
        while (i < s.length) {
            val c = s[i]
            if (inDouble) {
                sb.append(c)
                if (escape) escape = false
                else if (c == '\\') escape = true
                else if (c == '"') inDouble = false
                i++
                continue
            }
            if (c == '"') { inDouble = true; sb.append(c); i++; continue }
            if (c == '\'') {
                // Read the single-quoted literal.
                val lit = StringBuilder()
                i++
                var esc = false
                while (i < s.length) {
                    val ch = s[i]
                    if (esc) { lit.append('\\').append(ch); esc = false; i++; continue }
                    if (ch == '\\') { esc = true; i++; continue }
                    if (ch == '\'') { i++; break }
                    if (ch == '"') lit.append("\\\"") else lit.append(ch)
                    i++
                }
                sb.append('"').append(lit).append('"')
                continue
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    /** Wraps unquoted object keys: {action: "click"} → {"action": "click"}. */
    private fun quoteUnquotedKeys(s: String): String {
        val sb = StringBuilder()
        var i = 0
        var inStr = false
        var escape = false
        while (i < s.length) {
            val c = s[i]
            if (inStr) {
                sb.append(c)
                if (escape) escape = false
                else if (c == '\\') escape = true
                else if (c == '"') inStr = false
                i++
                continue
            }
            if (c == '"') { inStr = true; sb.append(c); i++; continue }
            if (c.isLetter() || c == '_' || c == '$') {
                var j = i
                while (j < s.length && (s[j].isLetterOrDigit() || s[j] == '_' || s[j] == '-' || s[j] == '$')) j++
                var k = j
                while (k < s.length && s[k] == ' ') k++
                val prev = sb.lastOrNull { !it.isWhitespace() }
                if (k < s.length && s[k] == ':' && (prev == '{' || prev == ',')) {
                    sb.append('"').append(s.substring(i, j)).append('"')
                    i = j
                    continue
                }
                sb.append(s.substring(i, j))
                i = j
                continue
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    private fun removeTrailingCommas(s: String): String {
        val sb = StringBuilder()
        var inStr = false
        var escape = false
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (inStr) {
                sb.append(c)
                if (escape) escape = false
                else if (c == '\\') escape = true
                else if (c == '"') inStr = false
                i++
                continue
            }
            if (c == '"') { inStr = true; sb.append(c); i++; continue }
            if (c == ',') {
                var j = i + 1
                while (j < s.length && s[j].isWhitespace()) j++
                if (j < s.length && (s[j] == '}' || s[j] == ']')) { i++; continue }
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }
}

/** Decides whether a planner reply is usable (repaired JSON → valid action) or must be retried. */
object BrowserPlanPolicy {
    const val RETRY_NUDGE = "Your previous reply was not a valid action. Reply with exactly one JSON action object and nothing else."

    /** Repaired JSON string that parses to a valid [BrowserAction], or null. */
    fun normalize(raw: String?): String? {
        val repaired = BrowserJsonRepair.repair(raw) ?: return null
        return if (BrowserActionParser.parse(repaired) != null) repaired else null
    }

    fun needsRetry(raw: String?): Boolean = normalize(raw) == null
}

object BrowserActionParser {

    /** Parses one JSON action emitted by the planner (after repair). Returns null for malformed or unsafe output. */
    fun parse(raw: String?): BrowserAction? {
        val json = BrowserJsonRepair.repair(raw) ?: extractJsonObject(raw) ?: return null
        val o = try {
            JSONObject(json)
        } catch (_: Exception) {
            return null
        }
        val a = o.optString("action", o.optString("type", o.optString("name", "")))
            .trim().lowercase(Locale.ROOT).replace('-', '_').replace(' ', '_')
        return when (a) {
            "navigate", "goto", "go_to", "open", "open_url" -> {
                val url = BrowserUrlGuard.clean(o.optString("url", o.optString("value", ""))) ?: return null
                BrowserAction.Navigate(url)
            }
            "click", "tap", "press" -> {
                val id = firstNonBlank(o, "elementId", "element_id", "id", "ref")
                if (id.isBlank()) return null
                BrowserAction.Click(id, o.optString("label", o.optString("text", "")))
            }
            "type", "input", "fill", "enter_text", "type_text" -> {
                val id = firstNonBlank(o, "elementId", "element_id", "id", "ref")
                if (id.isBlank()) return null
                BrowserAction.Type(
                    elementId = id,
                    label = o.optString("label", ""),
                    text = o.optString("text", o.optString("value", "")),
                    submit = o.optBoolean("submit", false)
                )
            }
            "multi_type", "multitype", "fill_form", "fill_many", "type_many" -> {
                val arr = o.optJSONArray("fields") ?: return null
                val fields = ArrayList<TypeField>()
                for (i in 0 until minOf(arr.length(), 10)) {
                    val f = arr.optJSONObject(i) ?: continue
                    val id = firstNonBlank(f, "elementId", "element_id", "id", "ref")
                    if (id.isBlank()) return null
                    fields.add(TypeField(id, f.optString("label", ""), f.optString("text", f.optString("value", ""))))
                }
                if (fields.isEmpty()) return null
                BrowserAction.MultiType(fields, o.optBoolean("submit", false))
            }
            "select", "choose", "select_option", "choose_option" -> {
                val id = firstNonBlank(o, "elementId", "element_id", "id", "ref")
                if (id.isBlank()) return null
                val value = firstNonBlank(o, "value", "option", "text", "label").ifBlank { return null }
                BrowserAction.Select(id, o.optString("label", ""), value)
            }
            "press_key", "keypress", "presskey", "key" -> {
                val rawKey = firstNonBlank(o, "key", "text", "value").ifBlank { "Enter" }
                BrowserAction.PressKey(normalizeKey(rawKey))
            }
            "scroll" -> {
                val dir = o.optString("direction", o.optString("dir", "down")).trim().lowercase(Locale.ROOT)
                val d = when (dir) {
                    "up" -> "up"; "top" -> "top"; "bottom" -> "bottom"; "end" -> "bottom"; "start" -> "top"
                    else -> "down"
                }
                val amount = o.optInt("amount", o.optInt("pages", 1)).coerceIn(1, 6)
                BrowserAction.Scroll(d, amount)
            }
            "back", "go_back", "browser_back", "history_back" -> BrowserAction.Back
            "wait", "sleep", "delay", "wait_for" -> {
                val ms = o.optInt("ms", o.optInt("duration", 800)).coerceIn(200, 5000)
                BrowserAction.Wait(ms, o.optString("reason", ""))
            }
            "dismiss_popup", "dismiss", "close_popup", "accept_cookies", "dismiss_cookie_banner" -> BrowserAction.DismissPopup
            "extract_list", "extract", "extract_data", "list", "read", "read_page" -> {
                BrowserAction.ExtractList(o.optString("focus", o.optString("what", "")))
            }
            "ask_permission", "askpermission", "ask_user", "askuser", "ask", "handoff", "pause" -> {
                val reason = o.optString("reason", o.optString("question", "")).ifBlank { "Needs your confirmation." }
                val kindRaw = firstNonBlank(o, "kind", "permission", "permissionKind", "permission_kind", "category")
                val kind = if (kindRaw.isBlank()) PermissionKind.inferFromReason(reason) else PermissionKind.normalize(kindRaw)
                BrowserAction.AskPermission(reason, kind)
            }
            "done", "finish", "complete", "answer" -> {
                val summary = o.optString("summary", o.optString("text", o.optString("answer", "")))
                val findings = ArrayList<String>()
                val fa = o.optJSONArray("findings")
                if (fa != null) for (i in 0 until minOf(fa.length(), 16)) {
                    val line = BrowserSecretFilter.scrub(fa.optString(i, "")).trim()
                    if (line.isNotEmpty()) findings.add(line.take(300))
                }
                val src = BrowserUrlGuard.clean(o.optString("sourceUrl", o.optString("source_url", o.optString("source", "")))) ?: ""
                BrowserAction.Done(BrowserSecretFilter.scrub(summary), findings, src)
            }
            else -> null
        }
    }

    /** Normalizes key names to DOM KeyboardEvent.key values. */
    fun normalizeKey(raw: String): String {
        val k = raw.trim()
        return when (k.lowercase(Locale.ROOT)) {
            "enter", "return" -> "Enter"
            "esc", "escape" -> "Escape"
            "down", "arrowdown", "arrow_down", "arrow down" -> "ArrowDown"
            "up", "arrowup", "arrow_up", "arrow up" -> "ArrowUp"
            "pagedown", "page_down", "page down" -> "PageDown"
            "pageup", "page_up", "page up" -> "PageUp"
            "tab" -> "Tab"
            "backspace" -> "Backspace"
            "space", " " -> " "
            else -> k.take(20).ifBlank { "Enter" }
        }
    }

    /** Pulls the first JSON object out of a model reply (strips code fences and prose). */
    fun extractJsonObject(raw: String?): String? {
        var s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        if (s.startsWith("```")) {
            s = s.removePrefix("```json").removePrefix("```JSON").removePrefix("```").trim()
            if (s.endsWith("```")) s = s.dropLast(3).trim()
        }
        val start = s.indexOf('{')
        if (start < 0) return null
        return BrowserJsonRepair.firstBalancedObject(s, start)
    }

    private fun firstNonBlank(o: JSONObject, vararg keys: String): String {
        for (k in keys) {
            val v = o.optString(k, "").trim()
            if (v.isNotEmpty()) return v
        }
        return ""
    }
}

// ============================================================================
// 3. Permission-only guardrail + secret redaction
// ============================================================================

object BrowserSecretFilter {

    private val PASSWORD_ASSIGN = Regex("""(?i)\b(?:password|passwd|pwd|passcode)\b\s*(?:is|=|:)\s*\S+""")
    private val SECRET_ASSIGN = Regex("""(?i)\b(?:api[_-]?key|access[_-]?token|refresh[_-]?token|secret|bearer)\b\s*(?:is|=|:)?\s*[A-Za-z0-9._\-]{8,}""")
    private val OTP_ASSIGN = Regex("""(?i)\b(?:otp|one[-\s]?time\s+code|verification\s+code|verification\s+code\s+is|auth\s+code|2fa\s+code)\b\s*(?:is|=|:)?\s*\d{4,8}""")
    private val CVV_ASSIGN = Regex("""(?i)\b(?:cvv|cvc|cid|security\s+code|card\s+security\s+code)\b\s*(?:is|=|:)?\s*\d{3,4}""")
    private val CARD_RUN = Regex("""(?<!\d)(?:\d[ \-]?){13,19}(?!\d)""")
    private val LONG_DIGITS = Regex("""(?<!\d)\d{6,8}(?!\d)""")

    /** Removes / masks anything that looks like a password, card number, CVV, OTP or token. */
    fun scrub(text: String?): String {
        var s = text ?: return ""
        s = PASSWORD_ASSIGN.replace(s, "password: [redacted]")
        s = CVV_ASSIGN.replace(s, "security code: [redacted]")
        s = OTP_ASSIGN.replace(s, "verification code: [redacted]")
        s = SECRET_ASSIGN.replace(s, "[redacted]")
        s = CARD_RUN.replace(s) { m ->
            val digits = m.value.filter { it in '0'..'9' }
            if (digits.length >= 13) "[card redacted]" else m.value
        }
        return s
    }

    /** Redacts a standalone OTP-like code (used on typed values). */
    fun isSecretText(text: String?): Boolean {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return false
        if (Regex("^\\d{4,8}$").matches(t)) return true
        if (Regex("^\\d{13,19}$").matches(t)) return true
        return false
    }
}

object BrowserGuardrail {

    private val FINAL_ACTION = Regex("""(?i)\b(place\s+(?:your\s+)?order|pay\s+now|complete\s+(?:purchase|order|payment|registration|checkout)|create\s+(?:an?\s+)?account|sign\s+up|signup|register|delete\s+account|delete\s+my\s+account|close\s+account|confirm\s+(?:payment|order|purchase|and\s+pay)|submit\s+(?:payment|order|purchase|application)|buy\s+now|checkout|check\s+out|subscribe|confirm\s+booking|complete\s+booking|place\s+bid|send\s+message|send\s+email|publish|post\s+reply|confirm\s+and\s+pay)\b""")
    private val PASSWORD_HINT = Regex("""(?i)\b(password|passwd|passcode|pass\s?word)\b""")
    private val CARD_HINT = Regex("""(?i)\b(card\s*number|card\s*no|credit\s*card|debit\s*card|cc-?num|cvv|cvc|cid|security\s*code|expiry|expiration|exp\s*date|name\s+on\s+(?:the\s+)?card)\b""")
    private val OTP_HINT = Regex("""(?i)\b(otp|one[-\s]?time|verification\s*code|verify\s*code|2fa|two[-\s]?factor|auth(?:entication)?\s*code|sms\s*code|email\s*code|confirm(?:ation)?\s*code)\b""")
    private val CAPTCHA_HINT = Regex("""(?i)\b(captcha|recaptcha|hcaptcha|i['’]?m\s+not\s+a\s+robot|are\s+you\s+a\s+robot|verify\s+you\s+are\s+human|human\s+check|press\s*(?:&|\+|and)\s*hold|cloudflare|security\s+check|challenge)\b""")

    private fun fieldHay(action: BrowserAction.Type, snapshot: BrowserPageSnapshot?): String {
        val el = snapshot?.element(action.elementId)
        return listOf(
            action.label, el?.label.orEmpty(), el?.placeholder.orEmpty(),
            el?.name.orEmpty(), el?.autocomplete.orEmpty(), el?.type.orEmpty(), el?.id.orEmpty()
        ).joinToString(" ")
    }

    private fun sensitiveField(action: BrowserAction.Type, snapshot: BrowserPageSnapshot?): BrowserPermission? {
        val el = snapshot?.element(action.elementId)
        val hay = fieldHay(action, snapshot)
        if (el?.type.equals("password", ignoreCase = true) || PASSWORD_HINT.containsMatchIn(hay)) {
            return BrowserPermission(PermissionKind.LOGIN_CREDENTIALS, "Password field — please type your password yourself.")
        }
        if (CARD_HINT.containsMatchIn(hay)) return BrowserPermission(PermissionKind.PAYMENT_OR_CHECKOUT, "Payment card field — please enter your card details yourself.")
        if (OTP_HINT.containsMatchIn(hay)) return BrowserPermission(PermissionKind.OTP_CODE, "Verification code — please enter the code yourself.")
        if (BrowserSecretFilter.isSecretText(action.text) && Regex("""(?i)(code|pin|otp|verify|confirm)""").containsMatchIn(hay)) {
            return BrowserPermission(PermissionKind.OTP_CODE, "Verification code — please enter the code yourself.")
        }
        return null
    }

    /** The permission a sensitive [action] needs, or null when it is safe to run automatically. */
    fun permissionFor(action: BrowserAction, snapshot: BrowserPageSnapshot? = null): BrowserPermission? {
        return when (action) {
            is BrowserAction.AskPermission -> BrowserPermission(
                PermissionKind.normalize(action.kind),
                action.reason.ifBlank { PermissionKind.label(action.kind) }
            )
            is BrowserAction.AskUser -> {
                val kind = PermissionKind.inferFromReason(action.reason)
                BrowserPermission(kind, action.reason.ifBlank { PermissionKind.label(kind) })
            }
            is BrowserAction.Type -> sensitiveField(action, snapshot)
            is BrowserAction.MultiType -> {
                for (f in action.fields) {
                    val perm = sensitiveField(BrowserAction.Type(f.elementId, f.label, f.text, action.submit), snapshot)
                    if (perm != null) return perm
                }
                null
            }
            is BrowserAction.Click -> {
                val el = snapshot?.element(action.elementId)
                val label = listOf(action.label, el?.label.orEmpty()).joinToString(" ").trim()
                when {
                    CAPTCHA_HINT.containsMatchIn(label) ->
                        BrowserPermission(PermissionKind.CAPTCHA_CHECK, "Human check — please complete it yourself.")
                    FINAL_ACTION.containsMatchIn(label) ->
                        BrowserPermission(PermissionKind.FINAL_SUBMIT, "Final step — confirm \"" + label.take(48) + "\" yourself.")
                    else -> null
                }
            }
            // Everything else — navigate, select, press_key, scroll, back, wait, dismiss_popup,
            // extract_list, done — is safe and always runs automatically.
            else -> null
        }
    }

    /** Human-readable reason when [action] needs the user, or null when it is safe to run. */
    fun reasonFor(action: BrowserAction, snapshot: BrowserPageSnapshot? = null): String? =
        permissionFor(action, snapshot)?.reason

    /**
     * Applies the user's "Pause before sensitive steps" preference: when enabled, a sensitive
     * action becomes AskPermission; when disabled the action is returned unchanged (explicit
     * permission requests from the planner still stay permission requests).
     */
    fun enforce(action: BrowserAction, confirmSensitive: Boolean, snapshot: BrowserPageSnapshot? = null): BrowserAction {
        if (action is BrowserAction.AskPermission || action is BrowserAction.AskUser) return action
        if (!confirmSensitive) return action
        val perm = permissionFor(action, snapshot) ?: return action
        return BrowserAction.AskPermission(perm.reason, perm.kind)
    }

    /**
     * Page-level walls that can never be auto-solved: CAPTCHA, Cloudflare / "Press & hold"
     * checks and sign-in walls always pause the loop for the user to take over.
     */
    fun pageChallenge(snapshot: BrowserPageSnapshot?): String? = pagePermission(snapshot)?.reason

    /** Kind-aware page-level permission request, or null when the page is clear. */
    fun pagePermission(snapshot: BrowserPageSnapshot?): BrowserPermission? {
        val c = snapshot?.challenge?.trim().orEmpty()
        if (c.isEmpty()) return null
        return when (c.lowercase(Locale.ROOT)) {
            "captcha" -> BrowserPermission(PermissionKind.CAPTCHA_CHECK, "Human check (CAPTCHA) on the page — please complete it yourself, then tap Continue.")
            "press_hold" -> BrowserPermission(PermissionKind.CAPTCHA_CHECK, "Press & hold check — please complete it yourself, then tap Continue.")
            "login_wall" -> BrowserPermission(PermissionKind.LOGIN_CREDENTIALS, "Sign in to continue — sign in yourself on the page, then tap Continue.")
            else -> BrowserPermission(PermissionKind.CAPTCHA_CHECK, "Security check on the page — please finish it yourself, then tap Continue.")
        }
    }

    /** True when the page snapshot shows any challenge / wall marker. */
    fun hasChallenge(snapshot: BrowserPageSnapshot?): Boolean = pagePermission(snapshot) != null
}

// ============================================================================
// 4. Deep DOM snapshot model, formatter and planner prompt
// ============================================================================

data class BrowserElement(
    val id: String = "",
    val tag: String = "",
    val role: String = "",
    val type: String = "",
    val label: String = "",
    val placeholder: String = "",
    val name: String = "",
    val autocomplete: String = "",
    val disabled: Boolean = false,
    val checked: Boolean = false,
    val sensitive: Boolean = false,
    // v2.10.0 — data-testid and whether the element sits inside an overlay / dialog.
    val testId: String = "",
    val overlay: Boolean = false
)

data class BrowserProductCard(
    val title: String = "",
    val price: String = "",
    val rating: String = "",
    val href: String = "",
    // v2.10.0 — seller, shipping and stock info from the card / JSON-LD Offer.
    val seller: String = "",
    val shipping: String = "",
    val availability: String = ""
)

data class BrowserPostItem(
    val text: String = "",
    val time: String = "",
    val href: String = "",
    // v2.10.0 — author / handle of the post.
    val author: String = ""
)

data class BrowserOverlay(
    val text: String = "",
    val buttons: List<String> = emptyList()
)

data class BrowserPageSnapshot(
    val url: String = "",
    val title: String = "",
    val challenge: String = "",
    val text: List<String> = emptyList(),
    val products: List<BrowserProductCard> = emptyList(),
    val posts: List<BrowserPostItem> = emptyList(),
    val elements: List<BrowserElement> = emptyList(),
    // v2.10.0 — overlays/cookie banners, OpenGraph/JSON-LD meta lines.
    val overlays: List<BrowserOverlay> = emptyList(),
    val meta: List<String> = emptyList()
) {
    fun element(id: String): BrowserElement? = elements.firstOrNull { it.id == id }
    fun isHttps(): Boolean = url.startsWith("https://", ignoreCase = true)
    fun host(): String = try {
        java.net.URI(url).host?.removePrefix("www.") ?: ""
    } catch (_: Exception) { "" }
}

object BrowserSnapshotParser {

    /** Parses the JSON string returned by BrowserAgentJs.snapshotScript() (raw or JSON-escaped). */
    fun parse(raw: String?): BrowserPageSnapshot? {
        var s = raw?.trim().orEmpty()
        if (s.isEmpty() || s == "null") return null
        if (s.startsWith("\"")) {
            s = try {
                (JSONTokener(s).nextValue() as? String) ?: return null
            } catch (_: Exception) {
                return null
            }.trim()
        }
        val o = try {
            JSONObject(s)
        } catch (_: Exception) {
            return null
        }
        val elements = ArrayList<BrowserElement>()
        val ea = o.optJSONArray("elements")
        if (ea != null) for (i in 0 until minOf(ea.length(), 90)) {
            val e = ea.optJSONObject(i) ?: continue
            elements.add(
                BrowserElement(
                    id = e.optString("id", ""),
                    tag = e.optString("tag", ""),
                    role = e.optString("role", ""),
                    type = e.optString("type", ""),
                    label = BrowserSecretFilter.scrub(e.optString("label", "")).take(100),
                    placeholder = BrowserSecretFilter.scrub(e.optString("placeholder", "")).take(80),
                    name = e.optString("name", "").take(48),
                    autocomplete = e.optString("autocomplete", "").take(48),
                    disabled = e.optBoolean("disabled", false),
                    checked = e.optBoolean("checked", false),
                    sensitive = e.optBoolean("sensitive", false),
                    testId = e.optString("testid", "").take(48),
                    overlay = e.optBoolean("overlay", false)
                )
            )
        }
        val products = ArrayList<BrowserProductCard>()
        val pa = o.optJSONArray("products")
        if (pa != null) for (i in 0 until minOf(pa.length(), 14)) {
            val p = pa.optJSONObject(i) ?: continue
            val title = BrowserSecretFilter.scrub(p.optString("title", "")).take(140)
            val price = p.optString("price", "").take(40)
            if (title.isBlank() && price.isBlank()) continue
            products.add(
                BrowserProductCard(
                    title, price, p.optString("rating", "").take(30), p.optString("href", "").take(300),
                    seller = p.optString("seller", "").take(60),
                    shipping = p.optString("shipping", "").take(60),
                    availability = p.optString("availability", "").take(40)
                )
            )
        }
        val posts = ArrayList<BrowserPostItem>()
        val po = o.optJSONArray("posts")
        if (po != null) for (i in 0 until minOf(po.length(), 10)) {
            val p = po.optJSONObject(i) ?: continue
            val text = BrowserSecretFilter.scrub(p.optString("text", "")).take(360)
            if (text.isBlank()) continue
            posts.add(BrowserPostItem(text, p.optString("time", "").take(48), p.optString("href", "").take(300), p.optString("author", "").take(40)))
        }
        val overlays = ArrayList<BrowserOverlay>()
        val oa = o.optJSONArray("overlays")
        if (oa != null) for (i in 0 until minOf(oa.length(), 4)) {
            val ov = oa.optJSONObject(i) ?: continue
            val buttons = ArrayList<String>()
            val ba = ov.optJSONArray("buttons")
            if (ba != null) for (j in 0 until minOf(ba.length(), 6)) {
                val b = ba.optString(j, "").trim()
                if (b.isNotEmpty()) buttons.add(b.take(40))
            }
            overlays.add(BrowserOverlay(ov.optString("text", "").take(120), buttons))
        }
        val meta = ArrayList<String>()
        val ma = o.optJSONArray("meta")
        if (ma != null) for (i in 0 until minOf(ma.length(), 12)) {
            val m = BrowserSecretFilter.scrub(ma.optString(i, "")).trim()
            if (m.isNotEmpty()) meta.add(m.take(180))
        }
        val text = ArrayList<String>()
        val ta = o.optJSONArray("text")
        if (ta != null) for (i in 0 until minOf(ta.length(), 36)) {
            val line = BrowserSecretFilter.scrub(ta.optString(i, "")).trim()
            if (line.isNotEmpty()) text.add(line.take(220))
        }
        return BrowserPageSnapshot(
            url = o.optString("url", "").take(2048),
            title = BrowserSecretFilter.scrub(o.optString("title", "")).take(180),
            challenge = o.optString("challenge", "").take(24),
            text = text,
            products = products,
            posts = posts,
            elements = elements,
            overlays = overlays,
            meta = meta
        )
    }
}

object BrowserAgentPrompt {

    const val CONTEXT_MARKER = "[Solar browser agent step]"

    /** True when [text] is the internal planner context (skips automatic web search noise). */
    fun isPlannerContext(text: String?): Boolean = text?.trimStart()?.startsWith(CONTEXT_MARKER) == true

    /**
     * The PURE dedicated planner system prompt (v2.10.0). It is sent alone by
     * [AiClient.fetchBrowserPlan] — never combined with the Solar chat identity prompt — so free
     * models output one JSON action instead of chat prose.
     */
    const val SYSTEM_PROMPT: String = CONTEXT_MARKER + " planner instructions.\n" +
        "You are an autonomous mobile browser control agent. You drive a live Android WebView to complete a real task for the user, step by step, and you know whether each step worked.\n" +
        "OUTPUT RULE: reply with EXACTLY ONE JSON object and nothing else — no markdown, no code fences, no prose, no explanation. Ignore every chat style, identity or formatting rule for this internal step.\n" +
        "You have exactly 13 actions (one JSON object per step):\n" +
        "{\"action\":\"navigate\",\"url\":\"https://...\"}\n" +
        "{\"action\":\"click\",\"elementId\":\"e3\",\"label\":\"Sign in\"}\n" +
        "{\"action\":\"type\",\"elementId\":\"e2\",\"label\":\"Search\",\"text\":\"AirPods Pro\",\"submit\":true}\n" +
        "{\"action\":\"multi_type\",\"fields\":[{\"elementId\":\"e1\",\"label\":\"Name\",\"text\":\"...\"},{\"elementId\":\"e2\",\"label\":\"Email\",\"text\":\"...\"}],\"submit\":true}\n" +
        "{\"action\":\"select\",\"elementId\":\"e5\",\"label\":\"Sort by\",\"value\":\"Price: Low to High\"}\n" +
        "{\"action\":\"press_key\",\"key\":\"Escape\"}\n" +
        "{\"action\":\"scroll\",\"direction\":\"down\",\"amount\":1}\n" +
        "{\"action\":\"back\"}\n" +
        "{\"action\":\"wait\",\"ms\":1200,\"reason\":\"results loading\"}\n" +
        "{\"action\":\"dismiss_popup\"}\n" +
        "{\"action\":\"extract_list\",\"focus\":\"products\"}\n" +
        "{\"action\":\"ask_permission\",\"kind\":\"LOGIN_CREDENTIALS|CAPTCHA_CHECK|PAYMENT_OR_CHECKOUT|FINAL_SUBMIT|OTP_CODE\",\"reason\":\"...\"}\n" +
        "{\"action\":\"done\",\"summary\":\"...\",\"findings\":[\"...\"],\"sourceUrl\":\"https://...\"}\n" +
        "Rules:\n" +
        "1. Use ONLY element ids shown in the snapshot (e1, e2, ...). Never invent an element id or a URL that is not in the snapshot or task.\n" +
        "2. Only http or https URLs. Never navigate to file:, javascript:, data: or local/private addresses.\n" +
        "3. Do everything automatically: search, click, fill safe fields (name, email, address, search box), sort, filter, scroll, paginate, open items, go back, wait, dismiss popups. ask_permission is the ONLY reason to pause.\n" +
        "4. Never type passwords, card numbers, CVVs, OTP or verification codes, or any secret. Emit ask_permission with the right kind instead (LOGIN_CREDENTIALS, PAYMENT_OR_CHECKOUT, OTP_CODE).\n" +
        "5. If the page shows a CAPTCHA, Cloudflare/browser check, \"Press & hold\", or a sign-in wall, emit ask_permission with kind CAPTCHA_CHECK or LOGIN_CREDENTIALS.\n" +
        "6. Before clicking a final irreversible button (Place order, Pay now, Create account, Complete registration, Delete account, Subscribe, Publish, Send) emit ask_permission with kind FINAL_SUBMIT.\n" +
        "7. Read the action history: if the outcome says \"No visible change — try another control or scroll\", DO NOT repeat the same action — try a different element, dismiss a popup, press Escape, or scroll.\n" +
        "8. For lists of products or posts use extract_list: it stores the structured items so you can open the top item for details, compare pages, or compare sites. Collected data is shown to you in later steps.\n" +
        "9. When the task is finished, emit done with a short summary and a findings array that use ONLY facts observed in the page snapshots. NEVER invent prices, stock, ratings, posts or dates. If something was not visible, say so honestly. Put the best direct source URL in sourceUrl.\n" +
        "10. For price checks, report the exact product titles, prices, ratings and store observed; respect filters like \"under $50\". For comparisons, list the best match per store. For latest posts, quote the author/handle, a short excerpt and the time observed; if no post is visible, say so.\n" +
        "11. At most 20 steps per task. Prefer the shortest path: dismiss a cookie banner, type in the site's search box, extract_list, then done."

    const val MAX_SNAPSHOT_CHARS = 12_000
    const val PLANNER_MAX_CHARS = 16_000
    const val MAX_ELEMENTS_IN_SNAPSHOT = 70

    /** Ranks interactive elements: labelled & enabled first, sensitive last. Ids stay stable. */
    fun rankElements(elements: List<BrowserElement>): List<BrowserElement> {
        val (sensitive, normal) = elements.partition { it.sensitive || it.type.equals("password", true) }
        val (disabled, enabled) = normal.partition { it.disabled }
        val (unlabelled, labelled) = enabled.partition { it.label.isBlank() && it.placeholder.isBlank() && it.testId.isBlank() }
        return (labelled + unlabelled + disabled + sensitive).take(MAX_ELEMENTS_IN_SNAPSHOT)
    }

    /** Compact structured DOM snapshot, scrubbed and capped at [maxChars] (default 12,000). */
    fun formatSnapshot(snapshot: BrowserPageSnapshot?, maxChars: Int = MAX_SNAPSHOT_CHARS): String {
        if (snapshot == null) return "Current page snapshot: (unavailable — the page did not respond in time)"
        val sb = StringBuilder()
        fun add(line: String) {
            val l = BrowserSecretFilter.scrub(line)
            if (sb.length + l.length + 1 > maxChars - 1) {
                if (sb.length < maxChars - 12) {
                    val room = (maxChars - 1 - sb.length).coerceAtLeast(0)
                    if (room > 2) sb.append(l.take(room - 1)).append("…")
                }
                return
            }
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(l)
        }
        add("URL: " + snapshot.url)
        add("Title: " + snapshot.title.ifBlank { "(untitled)" })
        if (snapshot.challenge.isNotBlank()) add("CHALLENGE: " + snapshot.challenge + " (pause for the user)")
        if (snapshot.meta.isNotEmpty()) {
            add("Page metadata: " + snapshot.meta.take(6).joinToString(" · "))
        }
        if (snapshot.overlays.isNotEmpty()) {
            add("Overlays (" + snapshot.overlays.size + "):")
            for (ov in snapshot.overlays.take(3)) {
                add("- \"" + ov.text.take(100) + "\" buttons: " + ov.buttons.joinToString(" | ").ifBlank { "(none)" })
            }
        }
        if (snapshot.text.isNotEmpty()) {
            add("Visible text:")
            for (i in 0 until minOf(snapshot.text.size, 24)) add("- " + snapshot.text[i])
        }
        if (snapshot.products.isNotEmpty()) {
            add("Products (" + snapshot.products.size + "):")
            for ((i, p) in snapshot.products.withIndex()) {
                val parts = ArrayList<String>()
                parts.add(p.title.ifBlank { "(untitled)" })
                if (p.price.isNotBlank()) parts.add(p.price)
                if (p.rating.isNotBlank()) parts.add(p.rating)
                if (p.seller.isNotBlank()) parts.add("seller: " + p.seller)
                if (p.shipping.isNotBlank()) parts.add("shipping: " + p.shipping)
                if (p.availability.isNotBlank()) parts.add(p.availability)
                if (p.href.isNotBlank()) parts.add(p.href)
                add((i + 1).toString() + ". " + parts.joinToString(" | "))
            }
        }
        if (snapshot.posts.isNotEmpty()) {
            add("Posts (" + snapshot.posts.size + "):")
            for ((i, p) in snapshot.posts.withIndex()) {
                val t = if (p.time.isNotBlank()) "(" + p.time + ") " else ""
                val a = if (p.author.isNotBlank()) p.author + ": " else ""
                val h = if (p.href.isNotBlank()) " | " + p.href else ""
                add((i + 1).toString() + ". " + t + a + p.text + h)
            }
        }
        if (snapshot.elements.isNotEmpty()) {
            val ranked = rankElements(snapshot.elements)
            add("Elements (" + snapshot.elements.size + "):")
            for (e in ranked) {
                val flags = ArrayList<String>()
                if (e.role.isNotBlank()) flags.add(e.role)
                if (e.type.isNotBlank()) flags.add("type=" + e.type)
                if (e.placeholder.isNotBlank()) flags.add("placeholder=\"" + e.placeholder + "\"")
                if (e.name.isNotBlank()) flags.add("name=" + e.name)
                if (e.autocomplete.isNotBlank()) flags.add("autocomplete=" + e.autocomplete)
                if (e.testId.isNotBlank()) flags.add("testid=" + e.testId)
                if (e.overlay) flags.add("in-overlay")
                if (e.disabled) flags.add("disabled")
                if (e.checked) flags.add("checked")
                if (e.sensitive || e.type.equals("password", true)) flags.add("SENSITIVE")
                add("[" + e.id + "] " + e.tag + " \"" + e.label.take(70) + "\" (" + flags.joinToString(", ") + ")")
            }
        }
        if (snapshot.text.isEmpty() && snapshot.elements.isEmpty() && snapshot.products.isEmpty() && snapshot.posts.isEmpty()) {
            add("(page content is still loading or not readable)")
        }
        return sb.toString()
    }

    /** The per-step user message sent to the planner (snapshot scrubbed + capped). */
    fun buildStepPrompt(
        task: BrowserTask,
        snapshot: BrowserPageSnapshot?,
        step: Int,
        remaining: Int,
        actionsTried: List<String> = emptyList(),
        confirmSensitive: Boolean = true,
        history: List<BrowserStepRecord> = emptyList(),
        collected: String = "",
        queueLabel: String = ""
    ): String {
        val sb = StringBuilder()
        sb.append(CONTEXT_MARKER).append('\n')
        sb.append("Task: ").append(task.badge).append(" — ").append(task.prompt).append('\n')
        sb.append("Target site: ").append(task.site).append('\n')
        if (task.filters.isNotBlank()) sb.append("Filter: ").append(task.filters).append('\n')
        if (queueLabel.isNotBlank()) sb.append("Progress: ").append(queueLabel).append('\n')
        sb.append("Starting URL: ").append(task.url).append('\n')
        sb.append("Step ").append(step.coerceIn(1, BrowserAgentLimits.MAX_AGENT_STEPS))
            .append(" of ").append(BrowserAgentLimits.MAX_AGENT_STEPS)
            .append(" — remaining steps after this one: ").append(remaining.coerceAtLeast(0)).append('\n')
        sb.append("Pause before sensitive steps: ").append(if (confirmSensitive) "ON" else "OFF").append('\n')
        if (actionsTried.isNotEmpty()) {
            sb.append("Actions already tried: ").append(actionsTried.takeLast(8).joinToString(" ; ")).append('\n')
        }
        if (history.isNotEmpty()) {
            sb.append("Action history (last ").append(BrowserAgentLimits.MAX_HISTORY).append(" steps, with outcomes — learn from it):\n")
            for (r in history.takeLast(BrowserAgentLimits.MAX_HISTORY)) sb.append(r.line()).append('\n')
        }
        if (collected.isNotBlank()) {
            sb.append("Collected data so far:\n").append(collected).append('\n')
        }
        sb.append("Current page snapshot:\n")
        sb.append(formatSnapshot(snapshot))
        sb.append("\nReply with exactly one JSON action object.")
        return BrowserSecretFilter.scrub(sb.toString()).let { if (it.length > PLANNER_MAX_CHARS) it.take(PLANNER_MAX_CHARS) else it }
    }

    /** Asks the planner to finish now from the latest snapshot and collected data. */
    fun buildFinalPrompt(
        task: BrowserTask,
        snapshot: BrowserPageSnapshot?,
        actionsTried: List<String> = emptyList(),
        history: List<BrowserStepRecord> = emptyList(),
        collected: String = ""
    ): String {
        val sb = StringBuilder()
        sb.append(CONTEXT_MARKER).append('\n')
        sb.append("Task: ").append(task.badge).append(" — ").append(task.prompt).append('\n')
        sb.append("Target site: ").append(task.site).append('\n')
        if (actionsTried.isNotEmpty()) sb.append("Actions already tried: ").append(actionsTried.takeLast(8).joinToString(" ; ")).append('\n')
        if (history.isNotEmpty()) {
            sb.append("Action history:\n")
            for (r in history.takeLast(BrowserAgentLimits.MAX_HISTORY)) sb.append(r.line()).append('\n')
        }
        if (collected.isNotBlank()) sb.append("Collected data:\n").append(collected).append('\n')
        sb.append("Current page snapshot:\n").append(formatSnapshot(snapshot)).append('\n')
        sb.append("Now finish. Reply with exactly one JSON object: {\"action\":\"done\",\"summary\":\"...\",\"findings\":[\"...\"],\"sourceUrl\":\"https://...\"} using ONLY the observed page data above. Never invent prices, stock, ratings or posts.")
        return BrowserSecretFilter.scrub(sb.toString()).let { if (it.length > PLANNER_MAX_CHARS) it.take(PLANNER_MAX_CHARS) else it }
    }

    /**
     * Honest, deterministic summary built strictly from what the snapshot actually showed.
     * Used when the planner is unavailable or returned no usable action.
     */
    fun fallbackSummary(task: BrowserTask, snapshot: BrowserPageSnapshot?, note: String = ""): String {
        val sb = StringBuilder()
        when (task.kind) {
            BrowserTaskKind.PRICE_CHECK -> {
                val priced = snapshot?.products.orEmpty().filter { it.price.isNotBlank() }
                val best = priced.minByOrNull { numericPrice(it.price) ?: Double.MAX_VALUE }
                if (best != null) {
                    sb.append("Lowest observed price on ").append(task.site).append(": ")
                        .append(best.price).append(" — ").append(best.title.ifBlank { task.query })
                        .append(if (best.rating.isNotBlank()) " (" + best.rating + ")" else "").append('.')
                    val rest = priced.filter { it !== best }.take(4)
                    if (rest.isNotEmpty()) {
                        for (p in rest) {
                            sb.append("\n- ").append(p.title.ifBlank { "Item" }).append(" — ").append(p.price)
                            if (p.rating.isNotBlank()) sb.append(" · ").append(p.rating)
                        }
                    }
                } else {
                    sb.append("I opened ").append(task.site).append(" for \"").append(task.query)
                        .append("\" but couldn't read a price from the page")
                    val hint = snapshot?.text?.firstOrNull { it.isNotBlank() }
                    if (!hint.isNullOrBlank()) sb.append(" (page shows: ").append(hint.take(120)).append(")")
                    sb.append('.')
                }
            }
            BrowserTaskKind.COMPARE -> {
                sb.append("I checked ").append(task.site).append(" for \"").append(task.query).append("\".")
                val priced = snapshot?.products.orEmpty().filter { it.price.isNotBlank() }
                val best = priced.minByOrNull { numericPrice(it.price) ?: Double.MAX_VALUE }
                if (best != null) sb.append("\nBest observed on ").append(task.site).append(": ").append(best.title).append(" — ").append(best.price)
            }
            BrowserTaskKind.SOCIAL_LATEST_POST -> {
                val post = snapshot?.posts?.firstOrNull { it.text.isNotBlank() }
                if (post != null) {
                    sb.append("Latest observed post from ").append(task.query).append(" on ").append(task.site).append(": ")
                    if (post.author.isNotBlank()) sb.append(post.author).append(" ")
                    if (post.time.isNotBlank()) sb.append("(").append(post.time).append(") ")
                    sb.append('"').append(post.text.take(280)).append('"')
                } else {
                    sb.append("I opened ").append(task.site).append(" profile ").append(task.query)
                        .append(" but no post content was visible on the page")
                    val hint = snapshot?.text?.firstOrNull { it.isNotBlank() }
                    if (!hint.isNullOrBlank()) sb.append(" (page shows: ").append(hint.take(120)).append(")")
                    sb.append('.')
                }
            }
            else -> {
                val url = snapshot?.url?.takeIf { it.isNotBlank() } ?: task.url
                sb.append("I opened ").append(task.site).append(" (")
                    .append(snapshot?.title?.takeIf { it.isNotBlank() } ?: url).append(')')
                val hint = snapshot?.text?.firstOrNull { it.isNotBlank() }
                if (!hint.isNullOrBlank()) sb.append(". The page shows: ").append(hint.take(160))
                sb.append('.')
            }
        }
        if (note.isNotBlank()) sb.append("\n\n").append(note)
        return BrowserSecretFilter.scrub(sb.toString())
    }

    /** Final reply body: summary + extracted-data block (with direct links) + source link. */
    fun buildReply(summary: String, findings: List<String>, sourceUrl: String): String {
        val sb = StringBuilder(BrowserSecretFilter.scrub(summary).trim())
        if (findings.isNotEmpty()) {
            if (sb.isNotEmpty()) sb.append("\n\n")
            sb.append("Extracted data:\n")
            sb.append(findings.joinToString("\n") { it.trim() })
        }
        val safe = BrowserUrlGuard.clean(sourceUrl)
        if (safe != null) {
            if (sb.isNotEmpty()) sb.append("\n\n")
            sb.append("[Open source](").append(safe).append(')')
        }
        return sb.toString()
    }

    private fun numericPrice(price: String): Double? {
        val m = Regex("""\d[\d,]*(?:\.\d{1,2})?""").find(price) ?: return null
        return m.value.replace(",", "").toDoubleOrNull()
    }
}

// ============================================================================
// 5. Action history / scratchpad, goal-progress verifier, collected items
// ============================================================================

data class BrowserStepRecord(
    val step: Int = 0,
    val action: String = "",
    val target: String = "",
    val outcome: String = "",
    val url: String = ""
) {
    /** "3. click "Search" — URL changed" (used in the planner prompt and the on-screen timeline). */
    fun line(): String = step.toString() + ". " + action + " " + target + " — " + outcome
}

/** Working memory of the last 12 steps (action, target, outcome) fed back to the planner. */
class BrowserScratchpad(val maxEntries: Int = BrowserAgentLimits.MAX_HISTORY) {
    private val items = ArrayList<BrowserStepRecord>()

    fun add(r: BrowserStepRecord) {
        items.add(r)
        while (items.size > maxEntries) items.removeAt(0)
    }

    fun records(): List<BrowserStepRecord> = items.toList()

    fun last(n: Int = maxEntries): List<BrowserStepRecord> = items.takeLast(n)

    fun size(): Int = items.size

    fun clear() = items.clear()

    fun render(): String = if (items.isEmpty()) "(none yet)" else items.joinToString("\n") { it.line() }
}

/** A cheap fingerprint of the page used to verify whether an action actually changed anything. */
data class PageFingerprint(
    val url: String = "",
    val hash: Int = 0,
    val elementCount: Int = 0,
    val productCount: Int = 0,
    val postCount: Int = 0,
    val overlayCount: Int = 0
)

object BrowserPageFingerprint {
    fun of(snapshot: BrowserPageSnapshot?): PageFingerprint {
        if (snapshot == null) return PageFingerprint()
        val text = BrowserAgentPrompt.formatSnapshot(snapshot)
        return PageFingerprint(
            url = snapshot.url,
            hash = text.hashCode(),
            elementCount = snapshot.elements.size,
            productCount = snapshot.products.size,
            postCount = snapshot.posts.size,
            overlayCount = snapshot.overlays.size
        )
    }
}

object BrowserProgressVerifier {

    const val NO_CHANGE = "No visible change — try another control or scroll"
    const val URL_CHANGED = "URL changed"
    const val DOM_CHANGED = "DOM changed"

    /** Outcome string comparing the page before and after [action]. */
    fun outcome(before: PageFingerprint?, after: PageFingerprint?, action: BrowserAction): String {
        if (action is BrowserAction.Wait) return "Waited " + action.ms + " ms"
        if (after == null) return NO_CHANGE
        if (before == null) return "Page loaded"
        if (before.url != after.url && after.url.isNotBlank()) return URL_CHANGED
        val delta = after.elementCount - before.elementCount
        if (delta > 0) return DOM_CHANGED + " +" + delta + " elements"
        if (delta < 0) return DOM_CHANGED + " " + delta + " elements"
        if (before.hash != after.hash) return DOM_CHANGED
        return NO_CHANGE
    }

    /** True when the outcome shows progress was made. */
    fun changed(outcome: String): Boolean =
        outcome.startsWith("URL changed") || outcome.startsWith("DOM changed") ||
            outcome.startsWith("Page loaded") || outcome.startsWith("Waited") ||
            outcome.startsWith("Extracted")

    fun isNoChange(outcome: String): Boolean = outcome.startsWith("No visible change")
}

data class CollectedItem(
    val site: String = "",
    val sourceUrl: String = "",
    val kind: String = "product", // "product" | "post"
    val title: String = "",
    val price: String = "",
    val rating: String = "",
    val extra: String = "",
    val link: String = ""
)

/** Cross-page / cross-site structured data collected by extract_list. */
class BrowserCollectedItems(val maxItems: Int = 40) {
    private val items = ArrayList<CollectedItem>()

    fun addProducts(site: String, sourceUrl: String, products: List<BrowserProductCard>): Int {
        var added = 0
        for (p in products) {
            if (items.size >= maxItems) break
            val title = p.title.trim()
            if (title.isBlank() && p.price.isBlank()) continue
            if (items.any { it.kind == "product" && it.site == site && it.title.equals(title, ignoreCase = true) && it.price == p.price }) continue
            val extra = listOf(p.seller, p.shipping, p.availability).filter { it.isNotBlank() }.joinToString(" · ")
            items.add(CollectedItem(site, sourceUrl, "product", title.take(140), p.price.take(40), p.rating.take(30), extra.take(120), resolveHref(sourceUrl, p.href)))
            added++
        }
        return added
    }

    fun addPosts(site: String, sourceUrl: String, posts: List<BrowserPostItem>): Int {
        var added = 0
        for (p in posts) {
            if (items.size >= maxItems) break
            val text = p.text.trim()
            if (text.isBlank()) continue
            if (items.any { it.kind == "post" && it.site == site && it.title == text.take(140) }) continue
            val extra = listOf(p.author, p.time).filter { it.isNotBlank() }.joinToString(" · ")
            items.add(CollectedItem(site, sourceUrl, "post", text.take(140), "", "", extra.take(96), resolveHref(sourceUrl, p.href)))
            added++
        }
        return added
    }

    /** Adds whatever structured data the snapshot carries; returns how many items were added. */
    fun addFromSnapshot(site: String, snapshot: BrowserPageSnapshot?): Int {
        if (snapshot == null) return 0
        val url = snapshot.url
        var added = addProducts(site, url, snapshot.products)
        added += addPosts(site, url, snapshot.posts)
        return added
    }

    fun all(): List<CollectedItem> = items.toList()

    fun size(): Int = items.size

    fun clear() = items.clear()

    fun sites(): List<String> = items.map { it.site }.filter { it.isNotBlank() }.distinct()

    /** Compact block shown to the planner in later steps. */
    fun renderForPrompt(maxChars: Int = 1600): String {
        if (items.isEmpty()) return ""
        val sb = StringBuilder()
        for (it in items) {
            val line = when (it.kind) {
                "post" -> "- [" + it.site + "] " + (if (it.extra.isNotBlank()) it.extra + " " else "") + "\"" + it.title + "\""
                else -> "- [" + it.site + "] " + it.title + (if (it.price.isNotBlank()) " — " + it.price else "") +
                    (if (it.rating.isNotBlank()) " · " + it.rating else "") + (if (it.extra.isNotBlank()) " · " + it.extra else "")
            }
            if (sb.length + line.length + 1 > maxChars) break
            sb.append(line).append('\n')
        }
        return sb.toString().trim()
    }

    /** Markdown bullets with direct links, shown in the final chat reply. */
    fun findings(): List<String> {
        return items.map { it ->
            val sb = StringBuilder("- ")
            if (it.kind == "post") {
                sb.append(if (it.site.isNotBlank()) "[" + it.site + "] " else "")
                if (it.extra.isNotBlank()) sb.append(it.extra).append(" — ")
                sb.append('"').append(it.title).append('"')
            } else {
                sb.append(it.title.ifBlank { "Item" })
                if (it.price.isNotBlank()) sb.append(" — ").append(it.price)
                if (it.rating.isNotBlank()) sb.append(" · ").append(it.rating)
                if (it.extra.isNotBlank()) sb.append(" · ").append(it.extra)
                if (it.site.isNotBlank()) sb.append(" — ").append(it.site)
            }
            if (it.link.isNotBlank()) sb.append(" · [link](").append(it.link).append(')')
            sb.toString()
        }
    }

    /** Side-by-side comparison grouped by site (for multi-site tasks); null for one site. */
    fun comparisonMarkdown(): String? {
        val grouped = items.filter { it.kind == "product" }.groupBy { it.site }.filter { it.key.isNotBlank() }
        if (grouped.size < 2) return null
        val sb = StringBuilder("Comparison\n")
        for ((site, list) in grouped) {
            sb.append(site).append(":\n")
            for (it in list.take(5)) {
                sb.append("- ").append(it.title)
                if (it.price.isNotBlank()) sb.append(" — ").append(it.price)
                if (it.rating.isNotBlank()) sb.append(" · ").append(it.rating)
                sb.append('\n')
            }
        }
        return sb.toString().trim()
    }

    private fun resolveHref(sourceUrl: String, href: String): String {
        if (href.isBlank()) return ""
        if (href.startsWith("http://", true) || href.startsWith("https://", true)) return BrowserUrlGuard.clean(href) ?: ""
        return try {
            val base = java.net.URI(sourceUrl)
            val resolved = base.resolve(href).toString()
            BrowserUrlGuard.clean(resolved) ?: ""
        } catch (_: Exception) { "" }
    }
}

// ============================================================================
// 6. Step cap (20) and loop / stuck detection
// ============================================================================

object BrowserAgentLimits {
    const val MAX_AGENT_STEPS = 20
    const val PAGE_LOAD_TIMEOUT_MS = 15_000L
    const val SNAPSHOT_TIMEOUT_MS = 8_000L
    const val SETTLE_MS = 650L
    const val MAX_HISTORY = 12
    const val MAX_AUTO_DISMISS = 3
}

enum class LoopVerdict { CAN_RUN, STUCK, LIMIT_REACHED }

/**
 * Tracks the actions of one browser task: at most [maxSteps] (20) automated steps, and a
 * repeated action (three times in a row, or twice with no visible change) counts as stuck.
 */
class BrowserLoopGuard(val maxSteps: Int = BrowserAgentLimits.MAX_AGENT_STEPS) {

    private val history = ArrayList<String>()
    private val changed = ArrayList<Boolean>()

    val stepsDone: Int get() = history.size

    fun canTakeStep(): Boolean = history.size < maxSteps

    fun remaining(): Int = (maxSteps - history.size).coerceAtLeast(0)

    fun verdictFor(next: BrowserAction): LoopVerdict {
        if (!canTakeStep()) return LoopVerdict.LIMIT_REACHED
        val sig = next.signature()
        if (history.size >= 2 && history[history.size - 1] == sig && history[history.size - 2] == sig) {
            return LoopVerdict.STUCK
        }
        if (history.size >= 1 && history[history.size - 1] == sig && changed.isNotEmpty() && !changed.last()) {
            return LoopVerdict.STUCK
        }
        return LoopVerdict.CAN_RUN
    }

    fun record(action: BrowserAction) = record(action, true)

    fun record(action: BrowserAction, progressed: Boolean) {
        history.add(action.signature())
        changed.add(progressed)
    }

    fun actionsTried(): List<String> = history.toList()

    fun reset() {
        history.clear()
        changed.clear()
    }
}

// ============================================================================
// 7. UI status copy
// ============================================================================

object BrowserAgentStatus {
    const val READY = "Ready"
    const val BROWSING = "Browsing…"
    const val CHECKING_PRICE = "Checking price…"
    const val READING_PROFILE = "Reading profile…"
    const val WAITING = "Waiting for you…"
    const val DONE = "Done"
    const val STOPPED = "Stopped"

    const val HANDOFF_PROMPT = "Sign in or complete the check, then tap Resume AI."
    const val CONTROL_PROMPT = "You're in control. Tap Resume AI when you want Solar to continue."
    const val STEP_LIMIT_NOTE = "I reached the 20-step limit for one task, so I stopped here."
    const val STUCK_NOTE = "I stopped because the page kept repeating the same step."
    const val PERMISSION_PROMPT = "Take over the page yourself, or tap Continue to let Solar go ahead."
    const val TIMELINE_TITLE = "Steps"

    fun running(task: BrowserTask): String = when (task.kind) {
        BrowserTaskKind.PRICE_CHECK -> CHECKING_PRICE
        BrowserTaskKind.COMPARE -> "Comparing…"
        BrowserTaskKind.SOCIAL_LATEST_POST -> READING_PROFILE
        else -> BROWSING
    }

    /** "Step 2 of 20 · Searching Amazon for AirPods Pro…" */
    fun stepLine(step: Int, task: BrowserTask, detail: String = ""): String {
        val s = step.coerceIn(1, BrowserAgentLimits.MAX_AGENT_STEPS)
        return "Step " + s + " of " + BrowserAgentLimits.MAX_AGENT_STEPS + " · " + detail.ifBlank { task.initialStepText() }
    }

    fun describeAction(task: BrowserTask, action: BrowserAction?): String = when (action) {
        is BrowserAction.Navigate -> "Opening " + (safeHost(action.url).ifBlank { task.site }) + "…"
        is BrowserAction.Click -> "Tapping \"" + action.label.ifBlank { action.elementId } + "\"…"
        is BrowserAction.Type -> "Typing in \"" + action.label.ifBlank { action.elementId } + "\"…"
        is BrowserAction.MultiType -> "Filling " + action.fields.size + " fields…"
        is BrowserAction.Select -> "Selecting \"" + action.value + "\"…"
        is BrowserAction.PressKey -> "Pressing " + action.key + "…"
        is BrowserAction.Scroll -> "Scrolling " + action.direction + "…"
        is BrowserAction.Back -> "Going back…"
        is BrowserAction.Wait -> "Waiting " + action.ms + " ms…"
        is BrowserAction.DismissPopup -> "Dismissing popup…"
        is BrowserAction.ExtractList -> "Extracting items…"
        is BrowserAction.Done -> "Writing the answer…"
        is BrowserAction.AskPermission -> action.reason
        is BrowserAction.AskUser -> action.reason
        is BrowserAction.Extract -> "Reading the results…"
        null -> task.initialStepText()
    }

    /** Short timeline line title for the collapsible step timeline. */
    fun timelineTitle(action: BrowserAction): String = when (action) {
        is BrowserAction.Navigate -> "Opened " + safeHost(action.url).ifBlank { "page" }
        is BrowserAction.Click -> "Tapped \"" + action.label.ifBlank { action.elementId } + "\""
        is BrowserAction.Type -> "Typed \"" + action.text.take(24) + "\" in " + action.label.ifBlank { action.elementId }
        is BrowserAction.MultiType -> "Filled " + action.fields.size + " fields"
        is BrowserAction.Select -> "Selected \"" + action.value.take(24) + "\""
        is BrowserAction.PressKey -> "Pressed " + action.key
        is BrowserAction.Scroll -> "Scrolled " + action.direction
        is BrowserAction.Back -> "Went back"
        is BrowserAction.Wait -> "Waited " + action.ms + " ms"
        is BrowserAction.DismissPopup -> "Dismissed popup"
        is BrowserAction.ExtractList -> "Extracted items"
        is BrowserAction.Done -> "Wrote the answer"
        is BrowserAction.AskPermission -> "Waiting for permission"
        is BrowserAction.AskUser -> "Waiting for you"
        is BrowserAction.Extract -> "Extracted items"
    }

    private fun safeHost(url: String): String = try {
        java.net.URI(url).host?.removePrefix("www.") ?: ""
    } catch (_: Exception) { "" }
}
