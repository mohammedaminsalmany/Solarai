package app.darlex.workspace

import java.net.URLEncoder
import java.util.Locale

/**
 * Solar 3.4.1 — one curated, live-verified direct publisher feed (RSS 2.0, Atom or RDF).
 *
 * Every entry in [GlobalNewsCatalog.FEEDS] with `verified = true` answered HTTP 200 with parseable
 * items during the 3.4.1 build probe from the build sandbox. The small `verified = false` group
 * (AP, El Pais, Times of Israel, Arab News, News24, Nature, PBS, ESPN, FAZ, Al Arabiya, …) is
 * well-known and valid but answered the sandbox IP with 403 / 202 / redirect bot walls — those
 * are flagged honestly and are simply skipped when they do not answer on the phone.
 */
data class NewsFeed(
    val id: String,
    val publisher: String,
    val name: String,
    val domain: String,
    val url: String,
    val category: String,
    val region: String,
    val country: String,
    val language: String,
    val verified: Boolean = true
)

/** One Google News regional edition (`hl` / `gl` / `ceid` triple) — all 79 were live-probed OK. */
data class CountryEdition(
    val id: String,
    val name: String,
    val hl: String,
    val gl: String,
    val ceid: String,
    val region: String,
    val language: String,
    val primary: Boolean = true
)

/** One worldwide region shown in the Region / Edition sheet. */
data class NewsRegion(val id: String, val label: String, val searchHint: String)

/** The six worldwide regions: Global, Americas, Europe, Middle East, Asia-Pacific, Africa. */
object NewsRegions {
    const val GLOBAL = "global"
    const val AMERICAS = "americas"
    const val EUROPE = "europe"
    const val MENA = "mena"
    const val APAC = "apac"
    const val AFRICA = "africa"

    val ALL: List<NewsRegion> = listOf(
        NewsRegion(GLOBAL, "Global", ""),
        NewsRegion(AMERICAS, "Americas", "Americas"),
        NewsRegion(EUROPE, "Europe", "Europe"),
        NewsRegion(MENA, "Middle East", "Middle East"),
        NewsRegion(APAC, "Asia-Pacific", "Asia-Pacific"),
        NewsRegion(AFRICA, "Africa", "Africa")
    )
    val IDS: List<String> = ALL.map { it.id }

    fun isValid(id: String?): Boolean = id != null && id in IDS
    fun normalize(id: String?): String = if (isValid(id)) id!! else GLOBAL
    fun labelFor(id: String?): String = ALL.firstOrNull { it.id == normalize(id) }?.label ?: "Global"
    fun searchHint(id: String?): String = ALL.firstOrNull { it.id == normalize(id) }?.searchHint ?: ""

    /** Maps a raw catalog region label (including legacy probe labels) to a region id. */
    fun fromRaw(raw: String?): String = when ((raw ?: "").lowercase(Locale.ROOT)) {
        "namerica", "latam", "north america", "latin america", AMERICAS -> AMERICAS
        "mena", "middle east" -> MENA
        "oceania", "asia", "asia-pacific", "apac" -> APAC
        AFRICA -> AFRICA
        EUROPE -> EUROPE
        else -> GLOBAL
    }
}

/**
 * Solar 3.4.1 — the worldwide news source registry.
 *
 * Pure Kotlin (java.* only, zero Android imports) so the whole catalog, every URL builder and
 * every lookup is verified by the JVM unit tests.
 *
 *  - [FEEDS]: 500+ curated direct publisher feeds across 300+ publishers, every region and every
 *    category — 479 live-verified + 46 sandbox-blocked classics flagged `verified = false`.
 *  - [EDITIONS]: 79 live-verified Google News regional editions (65 countries, 22 languages).
 *  - [REGIONS]: Global · Americas · Europe · Middle East · Asia-Pacific · Africa.
 *  - URL builders for Google News (top / topic / search per edition), Bing News RSS, Yahoo News,
 *    GDELT DOC 2.0 ArtList JSON, Spaceflight News API v4 and the Hacker News Algolia API.
 */
object GlobalNewsCatalog {

    const val GOOGLE_NEWS_BASE = "https://news.google.com/rss"
    const val GOOGLE_NEWS_TOPIC_BASE = "https://news.google.com/rss/headlines/section/topic/"
    const val GOOGLE_NEWS_SEARCH_BASE = "https://news.google.com/rss/search"
    const val BING_NEWS_BASE = "https://www.bing.com/news/search"
    const val GDELT_BASE = "https://api.gdeltproject.org/api/v2/doc/doc"
    const val SPACEFLIGHT_BASE = "https://api.spaceflightnewsapi.net/v4/articles/"
    const val HN_ALGOLIA_BASE = "https://hn.algolia.com/api/v1/search_by_date"

    // ------------------------------------------------------------------------
    // Region / edition registry
    // ------------------------------------------------------------------------

    val REGIONS: List<NewsRegion> = NewsRegions.ALL

    /** 79 live-verified Google News editions — primary country edition first, language variants after. */
    val EDITIONS: List<CountryEdition> = listOf(
        CountryEdition("US", "United States", "en-US", "US", "US:en", "americas", "en", true),
        CountryEdition("CA", "Canada", "en-CA", "CA", "CA:en", "americas", "en", true),
        CountryEdition("MX", "Mexico", "es-419", "MX", "MX:es-419", "americas", "es", true),
        CountryEdition("BR", "Brazil", "pt-BR", "BR", "BR:pt-419", "americas", "pt", true),
        CountryEdition("AR", "Argentina", "es-419", "AR", "AR:es-419", "americas", "es", true),
        CountryEdition("CO", "Colombia", "es-419", "CO", "CO:es-419", "americas", "es", true),
        CountryEdition("CL", "Chile", "es-419", "CL", "CL:es-419", "americas", "es", true),
        CountryEdition("GB", "United Kingdom", "en-GB", "GB", "GB:en", "europe", "en", true),
        CountryEdition("IE", "Ireland", "en-IE", "IE", "IE:en", "europe", "en", true),
        CountryEdition("FR", "France", "fr", "FR", "FR:fr", "europe", "fr", true),
        CountryEdition("DE", "Germany", "de", "DE", "DE:de", "europe", "de", true),
        CountryEdition("IT", "Italy", "it", "IT", "IT:it", "europe", "it", true),
        CountryEdition("ES", "Spain", "es", "ES", "ES:es", "europe", "es", true),
        CountryEdition("PT", "Portugal", "pt-PT", "PT", "PT:pt-150", "europe", "pt", true),
        CountryEdition("NL", "Netherlands", "nl", "NL", "NL:nl", "europe", "nl", true),
        CountryEdition("BE", "Belgium", "nl", "BE", "BE:nl", "europe", "nl", true),
        CountryEdition("BE-fr", "Belgium (French)", "fr", "BE", "BE:fr", "europe", "fr", false),
        CountryEdition("CH", "Switzerland", "de", "CH", "CH:de", "europe", "de", true),
        CountryEdition("CH-fr", "Switzerland (French)", "fr", "CH", "CH:fr", "europe", "fr", false),
        CountryEdition("CH-it", "Switzerland (Italian)", "it", "CH", "CH:it", "europe", "it", false),
        CountryEdition("AT", "Austria", "de", "AT", "AT:de", "europe", "de", true),
        CountryEdition("SE", "Sweden", "sv", "SE", "SE:sv", "europe", "sv", true),
        CountryEdition("NO", "Norway", "no", "NO", "NO:no", "europe", "no", true),
        CountryEdition("DK", "Denmark", "da", "DK", "DK:da", "europe", "da", true),
        CountryEdition("FI", "Finland", "fi", "FI", "FI:fi", "europe", "fi", true),
        CountryEdition("PL", "Poland", "pl", "PL", "PL:pl", "europe", "pl", true),
        CountryEdition("CZ", "Czechia", "cs", "CZ", "CZ:cs", "europe", "cs", true),
        CountryEdition("HU", "Hungary", "hu", "HU", "HU:hu", "europe", "hu", true),
        CountryEdition("RO", "Romania", "ro", "RO", "RO:ro", "europe", "ro", true),
        CountryEdition("GR", "Greece", "el", "GR", "GR:el", "europe", "el", true),
        CountryEdition("TR", "Turkey", "tr", "TR", "TR:tr", "europe", "tr", true),
        CountryEdition("UA", "Ukraine", "uk", "UA", "UA:uk", "europe", "uk", true),
        CountryEdition("RU", "Russia", "ru", "RU", "RU:ru", "europe", "ru", true),
        CountryEdition("AE", "United Arab Emirates", "en-AE", "AE", "AE:en", "mena", "en", true),
        CountryEdition("AE-ar", "United Arab Emirates (Arabic)", "ar", "AE", "AE:ar", "mena", "ar", false),
        CountryEdition("SA", "Saudi Arabia", "ar", "SA", "SA:ar", "mena", "ar", true),
        CountryEdition("SA-en", "Saudi Arabia (English)", "en-SA", "SA", "SA:en", "mena", "en", false),
        CountryEdition("IL", "Israel", "en-IL", "IL", "IL:en", "mena", "en", true),
        CountryEdition("IL-he", "Israel (Hebrew)", "he", "IL", "IL:he", "mena", "he", false),
        CountryEdition("IR", "Iran", "fa", "IR", "IR:fa", "mena", "fa", true),
        CountryEdition("EG", "Egypt", "ar", "EG", "EG:ar", "mena", "ar", true),
        CountryEdition("EG-en", "Egypt (English)", "en-EG", "EG", "EG:en", "mena", "en", false),
        CountryEdition("JO", "Jordan", "ar", "JO", "JO:ar", "mena", "ar", true),
        CountryEdition("LB", "Lebanon", "ar", "LB", "LB:ar", "mena", "ar", true),
        CountryEdition("IQ", "Iraq", "ar", "IQ", "IQ:ar", "mena", "ar", true),
        CountryEdition("MA", "Morocco", "ar", "MA", "MA:ar", "mena", "ar", true),
        CountryEdition("MA-fr", "Morocco (French)", "fr", "MA", "MA:fr", "mena", "fr", false),
        CountryEdition("TN", "Tunisia", "ar", "TN", "TN:ar", "mena", "ar", true),
        CountryEdition("DZ", "Algeria", "ar", "DZ", "DZ:ar", "mena", "ar", true),
        CountryEdition("NG", "Nigeria", "en-NG", "NG", "NG:en", "africa", "en", true),
        CountryEdition("GH", "Ghana", "en-GH", "GH", "GH:en", "africa", "en", true),
        CountryEdition("KE", "Kenya", "en-KE", "KE", "KE:en", "africa", "en", true),
        CountryEdition("KE-sw", "Kenya (Swahili)", "sw", "KE", "KE:sw", "africa", "sw", false),
        CountryEdition("ZA", "South Africa", "en-ZA", "ZA", "ZA:en", "africa", "en", true),
        CountryEdition("ET", "Ethiopia", "am", "ET", "ET:am", "africa", "am", true),
        CountryEdition("SN", "Senegal", "fr", "SN", "SN:fr", "africa", "fr", true),
        CountryEdition("AO", "Angola", "pt", "AO", "AO:pt-150", "africa", "pt", true),
        CountryEdition("IN", "India", "en-IN", "IN", "IN:en", "apac", "en", true),
        CountryEdition("IN-hi", "India (Hindi)", "hi", "IN", "IN:hi", "apac", "hi", false),
        CountryEdition("IN-ta", "India (Tamil)", "ta", "IN", "IN:ta", "apac", "ta", false),
        CountryEdition("PK", "Pakistan", "en-PK", "PK", "PK:en", "apac", "en", true),
        CountryEdition("PK-ur", "Pakistan (Urdu)", "ur", "PK", "PK:ur", "apac", "ur", false),
        CountryEdition("BD", "Bangladesh", "bn", "BD", "BD:bn", "apac", "bn", true),
        CountryEdition("LK", "Sri Lanka", "en-LK", "LK", "LK:en", "apac", "en", true),
        CountryEdition("CN", "China", "zh-CN", "CN", "CN:zh-Hans", "apac", "zh", true),
        CountryEdition("HK", "Hong Kong", "zh-HK", "HK", "HK:zh-Hant", "apac", "zh", true),
        CountryEdition("TW", "Taiwan", "zh-TW", "TW", "TW:zh-Hant", "apac", "zh", true),
        CountryEdition("JP", "Japan", "ja", "JP", "JP:ja", "apac", "ja", true),
        CountryEdition("KR", "South Korea", "ko", "KR", "KR:ko", "apac", "ko", true),
        CountryEdition("SG", "Singapore", "en-SG", "SG", "SG:en", "apac", "en", true),
        CountryEdition("MY", "Malaysia", "en-MY", "MY", "MY:en", "apac", "en", true),
        CountryEdition("MY-ms", "Malaysia (Malay)", "ms", "MY", "MY:ms", "apac", "ms", false),
        CountryEdition("ID", "Indonesia", "id", "ID", "ID:id", "apac", "id", true),
        CountryEdition("TH", "Thailand", "th", "TH", "TH:th", "apac", "th", true),
        CountryEdition("VN", "Vietnam", "vi", "VN", "VN:vi", "apac", "vi", true),
        CountryEdition("PH", "Philippines", "en-PH", "PH", "PH:en", "apac", "en", true),
        CountryEdition("PH-fil", "Philippines (Filipino)", "fil", "PH", "PH:fil", "apac", "fil", false),
        CountryEdition("AU", "Australia", "en-AU", "AU", "AU:en", "apac", "en", true),
        CountryEdition("NZ", "New Zealand", "en-NZ", "NZ", "NZ:en", "apac", "en", true),
    )

    val EDITION_IDS: List<String> = EDITIONS.map { it.id }
    val PRIMARY_EDITIONS: List<CountryEdition> = EDITIONS.filter { it.primary }
    val DEFAULT_EDITION: CountryEdition = EDITIONS.first { it.id == "US" }

    fun editionById(id: String?): CountryEdition? {
        val key = (id ?: "").trim().uppercase(Locale.ROOT)
        if (key.isEmpty()) return null
        return EDITIONS.firstOrNull { it.id.equals(key, ignoreCase = true) }
            ?: EDITIONS.firstOrNull { it.gl.uppercase(Locale.ROOT) == key && it.primary }
    }

    /** Primary edition for a country code (or a specific edition id when one is given). */
    fun editionByCountry(code: String?): CountryEdition? {
        val key = (code ?: "").trim().uppercase(Locale.ROOT)
        if (key.isEmpty()) return null
        return EDITIONS.firstOrNull { it.id.equals(key, ignoreCase = true) } ?: EDITIONS.firstOrNull { it.gl == key && it.primary }
    }

    fun editionOrDefault(code: String?): CountryEdition = editionByCountry(code) ?: DEFAULT_EDITION

    /** Editions for a region: region GLOBAL returns the primary edition of every country. */
    fun editionsForRegion(region: String): List<CountryEdition> {
        val r = NewsRegions.normalize(region)
        if (r == NewsRegions.GLOBAL) return PRIMARY_EDITIONS
        return EDITIONS.filter { it.region == r && it.primary }
    }

    // ------------------------------------------------------------------------
    // Direct publisher catalog
    // ------------------------------------------------------------------------

    /**
     * Curated worldwide publisher catalog: 300+ publishers, 500+ feeds, 70+ countries, 22 languages.
     * Region values are [NewsRegions] ids; category values are [NewsCategories] ids.
     */
    val FEEDS: List<NewsFeed> = listOf(
        NewsFeed("hnrss-tech", "Hacker News", "Hacker News", "hnrss.org", "https://hnrss.org/frontpage", "technology", "global", "", "en"),
        NewsFeed("unnews-world", "UN News", "UN News", "un.org", "https://news.un.org/feed/subscribe/en/news/all/rss.xml", "world", "global", "", "en"),
        NewsFeed("vaticannews-world", "Vatican News", "Vatican News", "vaticannews.va", "https://www.vaticannews.va/en.rss.xml", "world", "global", "", "en"),
        NewsFeed("bbc-top", "BBC", "BBC", "bbc.com", "https://feeds.bbci.co.uk/news/rss.xml", "top", "europe", "GB", "en"),
        NewsFeed("bbc-world", "BBC", "BBC World", "bbc.com", "https://feeds.bbci.co.uk/news/world/rss.xml", "world", "europe", "GB", "en"),
        NewsFeed("bbc-tech", "BBC", "BBC Technology", "bbc.com", "https://feeds.bbci.co.uk/news/technology/rss.xml", "technology", "europe", "GB", "en"),
        NewsFeed("bbc-business", "BBC", "BBC Business", "bbc.com", "https://feeds.bbci.co.uk/news/business/rss.xml", "business", "europe", "GB", "en"),
        NewsFeed("bbc-science", "BBC", "BBC Science", "bbc.com", "https://feeds.bbci.co.uk/news/science_and_environment/rss.xml", "science", "europe", "GB", "en"),
        NewsFeed("bbc-sports", "BBC", "BBC Sport", "bbc.com", "https://feeds.bbci.co.uk/sport/rss.xml", "sports", "europe", "GB", "en"),
        NewsFeed("bbc-health", "BBC", "BBC Health", "bbc.com", "https://feeds.bbci.co.uk/news/health/rss.xml", "health", "europe", "GB", "en"),
        NewsFeed("bbc-culture", "BBC", "BBC Entertainment", "bbc.com", "https://feeds.bbci.co.uk/news/entertainment_and_arts/rss.xml", "culture", "europe", "GB", "en"),
        NewsFeed("abcau-top", "ABC News Australia", "ABC News Australia", "abc.net.au", "https://www.abc.net.au/news/feed/45910/rss.xml", "top", "apac", "AU", "en"),
        NewsFeed("abcau-world", "ABC News Australia", "ABC Australia World", "abc.net.au", "https://www.abc.net.au/news/feed/51120/rss.xml", "world", "apac", "AU", "en"),
        NewsFeed("abcau-business", "ABC News Australia", "ABC Australia Business", "abc.net.au", "https://www.abc.net.au/news/feed/51892/rss.xml", "business", "apac", "AU", "en"),
        NewsFeed("abcau-sports", "ABC News Australia", "ABC Australia Sport", "abc.net.au", "https://www.abc.net.au/news/feed/45924/rss.xml", "sports", "apac", "AU", "en"),
        NewsFeed("abcus-top", "ABC News", "ABC News US", "abcnews.go.com", "https://abcnews.go.com/abcnews/topstories", "top", "americas", "US", "en"),
        NewsFeed("abcus-world", "ABC News", "ABC News US International", "abcnews.go.com", "https://abcnews.go.com/abcnews/internationalheadlines", "world", "americas", "US", "en"),
        NewsFeed("cbs-top", "CBS News", "CBS News", "cbsnews.com", "https://www.cbsnews.com/latest/rss/main", "top", "americas", "US", "en"),
        NewsFeed("cbs-world", "CBS News", "CBS World", "cbsnews.com", "https://www.cbsnews.com/latest/rss/world", "world", "americas", "US", "en"),
        NewsFeed("cbs-tech", "CBS News", "CBS Tech", "cbsnews.com", "https://www.cbsnews.com/latest/rss/technology", "technology", "americas", "US", "en"),
        NewsFeed("cbs-science", "CBS News", "CBS Science", "cbsnews.com", "https://www.cbsnews.com/latest/rss/science", "science", "americas", "US", "en"),
        NewsFeed("cbs-health", "CBS News", "CBS Health", "cbsnews.com", "https://www.cbsnews.com/latest/rss/health", "health", "americas", "US", "en"),
        NewsFeed("nbc-top", "NBC News", "NBC News", "nbcnews.com", "https://feeds.nbcnews.com/nbcnews/public/news", "top", "americas", "US", "en"),
        NewsFeed("nbc-world", "NBC News", "NBC World", "nbcnews.com", "https://feeds.nbcnews.com/nbcnews/public/world", "world", "americas", "US", "en"),
        NewsFeed("nbc-tech", "NBC News", "NBC Tech", "nbcnews.com", "https://feeds.nbcnews.com/nbcnews/public/tech", "technology", "americas", "US", "en"),
        NewsFeed("nbc-business", "NBC News", "NBC Business", "nbcnews.com", "https://feeds.nbcnews.com/nbcnews/public/business", "business", "americas", "US", "en"),
        NewsFeed("nbc-science", "NBC News", "NBC Science", "nbcnews.com", "https://feeds.nbcnews.com/nbcnews/public/science", "science", "americas", "US", "en"),
        NewsFeed("npr-top", "NPR", "NPR News", "npr.org", "https://feeds.npr.org/1001/rss.xml", "top", "americas", "US", "en"),
        NewsFeed("npr-world", "NPR", "NPR World", "npr.org", "https://feeds.npr.org/1004/rss.xml", "world", "americas", "US", "en"),
        NewsFeed("npr-tech", "NPR", "NPR Technology", "npr.org", "https://feeds.npr.org/1019/rss.xml", "technology", "americas", "US", "en"),
        NewsFeed("npr-business", "NPR", "NPR Business", "npr.org", "https://feeds.npr.org/1006/rss.xml", "business", "americas", "US", "en"),
        NewsFeed("npr-science", "NPR", "NPR Science", "npr.org", "https://feeds.npr.org/1027/rss.xml", "science", "americas", "US", "en"),
        NewsFeed("npr-sports", "NPR", "NPR Sports", "npr.org", "https://feeds.npr.org/1056/rss.xml", "sports", "americas", "US", "en"),
        NewsFeed("fox-top", "Fox News", "Fox News", "foxnews.com", "https://moxie.foxnews.com/google-publisher/latest.xml", "top", "americas", "US", "en"),
        NewsFeed("fox-world", "Fox News", "Fox News World", "foxnews.com", "https://moxie.foxnews.com/google-publisher/world.xml", "world", "americas", "US", "en"),
        NewsFeed("fox-tech", "Fox News", "Fox News Tech", "foxnews.com", "https://moxie.foxnews.com/google-publisher/tech.xml", "technology", "americas", "US", "en"),
        NewsFeed("fox-science", "Fox News", "Fox News Science", "foxnews.com", "https://moxie.foxnews.com/google-publisher/science.xml", "science", "americas", "US", "en"),
        NewsFeed("guardian-top", "The Guardian", "The Guardian", "theguardian.com", "https://www.theguardian.com/uk/rss", "top", "europe", "GB", "en"),
        NewsFeed("guardian-world", "The Guardian", "The Guardian World", "theguardian.com", "https://www.theguardian.com/world/rss", "world", "europe", "GB", "en"),
        NewsFeed("guardian-tech", "The Guardian", "The Guardian Tech", "theguardian.com", "https://www.theguardian.com/uk/technology/rss", "technology", "europe", "GB", "en"),
        NewsFeed("guardian-business", "The Guardian", "The Guardian Business", "theguardian.com", "https://www.theguardian.com/uk/business/rss", "business", "europe", "GB", "en"),
        NewsFeed("guardian-science", "The Guardian", "The Guardian Science", "theguardian.com", "https://www.theguardian.com/science/rss", "science", "europe", "GB", "en"),
        NewsFeed("guardian-sports", "The Guardian", "The Guardian Sport", "theguardian.com", "https://www.theguardian.com/uk/sport/rss", "sports", "europe", "GB", "en"),
        NewsFeed("skynews-top", "Sky News", "Sky News", "skynews.com", "https://feeds.skynews.com/feeds/rss/home.xml", "top", "europe", "GB", "en"),
        NewsFeed("skynews-world", "Sky News", "Sky News World", "skynews.com", "https://feeds.skynews.com/feeds/rss/world.xml", "world", "europe", "GB", "en"),
        NewsFeed("skynews-tech", "Sky News", "Sky News Tech", "skynews.com", "https://feeds.skynews.com/feeds/rss/technology.xml", "technology", "europe", "GB", "en"),
        NewsFeed("independent-top", "The Independent", "The Independent", "independent.co.uk", "https://www.independent.co.uk/news/rss", "top", "europe", "GB", "en"),
        NewsFeed("independent-world", "The Independent", "The Independent World", "independent.co.uk", "https://www.independent.co.uk/news/world/rss", "world", "europe", "GB", "en"),
        NewsFeed("telegraph-top", "The Telegraph", "The Telegraph", "telegraph.co.uk", "https://www.telegraph.co.uk/rss.xml", "top", "europe", "GB", "en"),
        NewsFeed("ft-business", "Financial Times", "Financial Times", "ft.com", "https://www.ft.com/rss/home", "business", "europe", "GB", "en"),
        NewsFeed("economist-top", "The Economist", "The Economist", "economist.com", "https://www.economist.com/international/rss.xml", "top", "europe", "GB", "en"),
        NewsFeed("economist-business", "The Economist", "The Economist Business", "economist.com", "https://www.economist.com/business/rss.xml", "business", "europe", "GB", "en"),
        NewsFeed("economist-science", "The Economist", "The Economist Science", "economist.com", "https://www.economist.com/science-and-technology/rss.xml", "science", "europe", "GB", "en"),
        NewsFeed("dailymail-top", "Daily Mail", "Daily Mail", "dailymail.co.uk", "https://www.dailymail.co.uk/articles.rss", "top", "europe", "GB", "en"),
        NewsFeed("dailymail-world", "Daily Mail", "Daily Mail News", "dailymail.co.uk", "https://www.dailymail.co.uk/news/index.rss", "world", "europe", "GB", "en"),
        NewsFeed("sun-top", "The Sun", "The Sun", "thesun.co.uk", "https://www.thesun.co.uk/feed/", "top", "europe", "GB", "en"),
        NewsFeed("sun-world", "The Sun", "The Sun News", "thesun.co.uk", "https://www.thesun.co.uk/news/feed/", "world", "europe", "GB", "en"),
        NewsFeed("metro-top", "Metro", "Metro", "metro.co.uk", "https://metro.co.uk/feed/", "top", "europe", "GB", "en"),
        NewsFeed("rte-top", "RTE", "RTE News", "rte.ie", "https://www.rte.ie/feeds/rss/?index=/news/", "top", "europe", "IE", "en"),
        NewsFeed("rte-sports", "RTE", "RTE Sport", "rte.ie", "https://www.rte.ie/feeds/rss/?index=/sport/", "sports", "europe", "IE", "en"),
        NewsFeed("rte-culture", "RTE", "RTE Entertainment", "rte.ie", "https://www.rte.ie/feeds/rss/?index=/entertainment/", "culture", "europe", "IE", "en"),
        NewsFeed("independentie-top", "Irish Independent", "Irish Independent", "independent.ie", "https://www.independent.ie/rss", "top", "europe", "IE", "en"),
        NewsFeed("independentie-world", "Irish Independent", "Irish Independent World", "independent.ie", "https://www.independent.ie/world-news/rss", "world", "europe", "IE", "en"),
        NewsFeed("nytimes-top", "The New York Times", "The New York Times", "nytimes.com", "https://rss.nytimes.com/services/xml/rss/nyt/HomePage.xml", "top", "americas", "US", "en"),
        NewsFeed("nytimes-world", "The New York Times", "NYT World", "nytimes.com", "https://rss.nytimes.com/services/xml/rss/nyt/World.xml", "world", "americas", "US", "en"),
        NewsFeed("nytimes-tech", "The New York Times", "NYT Technology", "nytimes.com", "https://rss.nytimes.com/services/xml/rss/nyt/Technology.xml", "technology", "americas", "US", "en"),
        NewsFeed("nytimes-business", "The New York Times", "NYT Business", "nytimes.com", "https://rss.nytimes.com/services/xml/rss/nyt/Business.xml", "business", "americas", "US", "en"),
        NewsFeed("nytimes-science", "The New York Times", "NYT Science", "nytimes.com", "https://rss.nytimes.com/services/xml/rss/nyt/Science.xml", "science", "americas", "US", "en"),
        NewsFeed("wapo-top", "The Washington Post", "Washington Post", "washingtonpost.com", "https://feeds.washingtonpost.com/rss/national", "top", "americas", "US", "en"),
        NewsFeed("wapo-world", "The Washington Post", "Washington Post World", "washingtonpost.com", "https://feeds.washingtonpost.com/rss/world", "world", "americas", "US", "en"),
        NewsFeed("wapo-business", "The Washington Post", "Washington Post Business", "washingtonpost.com", "https://feeds.washingtonpost.com/rss/business", "business", "americas", "US", "en"),
        NewsFeed("latimes-top", "Los Angeles Times", "Los Angeles Times", "latimes.com", "https://www.latimes.com/rss2.0.xml", "top", "americas", "US", "en"),
        NewsFeed("latimes-world", "Los Angeles Times", "LA Times World", "latimes.com", "https://www.latimes.com/world-nation/rss2.0.xml", "world", "americas", "US", "en"),
        NewsFeed("latimes-business", "Los Angeles Times", "LA Times Business", "latimes.com", "https://www.latimes.com/business/rss2.0.xml", "business", "americas", "US", "en"),
        NewsFeed("latimes-science", "Los Angeles Times", "LA Times Science", "latimes.com", "https://www.latimes.com/science/rss2.0.xml", "science", "americas", "US", "en"),
        NewsFeed("nypost-top", "New York Post", "New York Post", "nypost.com", "https://nypost.com/feed/", "top", "americas", "US", "en"),
        NewsFeed("nypost-world", "New York Post", "NY Post News", "nypost.com", "https://nypost.com/news/feed/", "world", "americas", "US", "en"),
        NewsFeed("nypost-tech", "New York Post", "NY Post Tech", "nypost.com", "https://nypost.com/tech/feed/", "technology", "americas", "US", "en"),
        NewsFeed("newsweek-top", "Newsweek", "Newsweek", "newsweek.com", "https://www.newsweek.com/rss", "top", "americas", "US", "en"),
        NewsFeed("time-top", "TIME", "TIME", "time.com", "https://time.com/feed/", "top", "americas", "US", "en"),
        NewsFeed("theatlantic-top", "The Atlantic", "The Atlantic", "theatlantic.com", "https://www.theatlantic.com/feed/all/", "top", "americas", "US", "en"),
        NewsFeed("vox-top", "Vox", "Vox", "vox.com", "https://www.vox.com/rss/index.xml", "top", "americas", "US", "en"),
        NewsFeed("politico-world", "Politico", "Politico", "politico.com", "https://rss.politico.com/politics-news.xml", "world", "americas", "US", "en"),
        NewsFeed("politico-tech", "Politico", "Politico Tech", "politico.com", "https://rss.politico.com/technology.xml", "technology", "americas", "US", "en"),
        NewsFeed("politico-business", "Politico", "Politico Economy", "politico.com", "https://rss.politico.com/economy.xml", "business", "americas", "US", "en"),
        NewsFeed("politico-health", "Politico", "Politico Healthcare", "politico.com", "https://rss.politico.com/healthcare.xml", "health", "americas", "US", "en"),
        NewsFeed("thehill-world", "The Hill", "The Hill", "thehill.com", "https://thehill.com/news/feed/", "world", "americas", "US", "en"),
        NewsFeed("axios-top", "Axios", "Axios", "axios.com", "https://api.axios.com/feed/", "top", "americas", "US", "en"),
        NewsFeed("huffpost-world", "HuffPost", "HuffPost World", "huffpost.com", "https://www.huffpost.com/section/world-news/feed", "world", "americas", "US", "en"),
        NewsFeed("huffpost-sports", "HuffPost", "HuffPost Sports", "huffpost.com", "https://www.huffpost.com/section/sports/feed", "sports", "americas", "US", "en"),
        NewsFeed("huffpost-health", "HuffPost", "HuffPost Health", "huffpost.com", "https://www.huffpost.com/section/health/feed", "health", "americas", "US", "en"),
        NewsFeed("huffpost-culture", "HuffPost", "HuffPost Entertainment", "huffpost.com", "https://www.huffpost.com/section/entertainment/feed", "culture", "americas", "US", "en"),
        NewsFeed("slate-culture", "Slate", "Slate", "slate.com", "https://slate.com/feeds/all.rss", "culture", "americas", "US", "en"),
        NewsFeed("salon-top", "Salon", "Salon", "salon.com", "https://www.salon.com/feed/", "top", "americas", "US", "en"),
        NewsFeed("motherjones-world", "Mother Jones", "Mother Jones", "motherjones.com", "https://www.motherjones.com/feed/", "world", "americas", "US", "en"),
        NewsFeed("theintercept-world", "The Intercept", "The Intercept", "theintercept.com", "https://theintercept.com/feed/?lang=en", "world", "americas", "US", "en"),
        NewsFeed("newyorker-culture", "The New Yorker", "The New Yorker", "newyorker.com", "https://www.newyorker.com/feed/everything", "culture", "americas", "US", "en"),
        NewsFeed("vanityfair-culture", "Vanity Fair", "Vanity Fair", "vanityfair.com", "https://www.vanityfair.com/feed/rss", "culture", "americas", "US", "en"),
        NewsFeed("vogue-culture", "Vogue", "Vogue", "vogue.com", "https://www.vogue.com/feed/rss", "culture", "americas", "US", "en"),
        NewsFeed("smithsonianmag-culture", "Smithsonian Magazine", "Smithsonian Magazine", "smithsonianmag.com", "https://www.smithsonianmag.com/rss/latest_articles/", "culture", "americas", "US", "en"),
        NewsFeed("cnbc-world", "CNBC", "CNBC World", "cnbc.com", "https://www.cnbc.com/id/100727362/device/rss/rss.html", "world", "americas", "US", "en"),
        NewsFeed("cnbc-tech", "CNBC", "CNBC Tech", "cnbc.com", "https://www.cnbc.com/id/19854910/device/rss/rss.html", "technology", "americas", "US", "en"),
        NewsFeed("cnbc-business", "CNBC", "CNBC Top", "cnbc.com", "https://www.cnbc.com/id/100003114/device/rss/rss.html", "business", "americas", "US", "en"),
        NewsFeed("cnbc-health", "CNBC", "CNBC Health", "cnbc.com", "https://www.cnbc.com/id/10000108/device/rss/rss.html", "health", "americas", "US", "en"),
        NewsFeed("marketwatch-business", "MarketWatch", "MarketWatch", "marketwatch.com", "https://feeds.marketwatch.com/marketwatch/topstories/", "business", "americas", "US", "en"),
        NewsFeed("bloomberg-world", "Bloomberg", "Bloomberg Politics", "bloomberg.com", "https://feeds.bloomberg.com/politics/news.rss", "world", "americas", "US", "en"),
        NewsFeed("bloomberg-tech", "Bloomberg", "Bloomberg Tech", "bloomberg.com", "https://feeds.bloomberg.com/technology/news.rss", "technology", "americas", "US", "en"),
        NewsFeed("bloomberg-business", "Bloomberg", "Bloomberg Markets", "bloomberg.com", "https://feeds.bloomberg.com/markets/news.rss", "business", "americas", "US", "en"),
        NewsFeed("fortune-business", "Fortune", "Fortune", "fortune.com", "https://fortune.com/feed/", "business", "americas", "US", "en"),
        NewsFeed("forbes-business", "Forbes", "Forbes", "forbes.com", "https://www.forbes.com/business/feed/", "business", "americas", "US", "en"),
        NewsFeed("forbes-science", "Forbes", "Forbes Innovation", "forbes.com", "https://www.forbes.com/innovation/feed/", "science", "americas", "US", "en"),
        NewsFeed("wsj-world", "The Wall Street Journal", "WSJ World", "wsj.com", "https://feeds.a.dj.com/rss/RSSWorldNews.xml", "world", "americas", "US", "en"),
        NewsFeed("wsj-tech", "The Wall Street Journal", "WSJ Tech", "wsj.com", "https://feeds.a.dj.com/rss/RSSWSJD.xml", "technology", "americas", "US", "en"),
        NewsFeed("wsj-business", "The Wall Street Journal", "WSJ Business", "wsj.com", "https://feeds.a.dj.com/rss/WSJcomUSBusiness.xml", "business", "americas", "US", "en"),
        NewsFeed("businessinsider-business", "Business Insider", "Business Insider", "businessinsider.com", "https://www.businessinsider.com/rss", "business", "americas", "US", "en"),
        NewsFeed("techcrunch-tech", "TechCrunch", "TechCrunch", "techcrunch.com", "https://techcrunch.com/feed/", "technology", "americas", "US", "en"),
        NewsFeed("verge-tech", "The Verge", "The Verge", "theverge.com", "https://www.theverge.com/rss/index.xml", "technology", "americas", "US", "en"),
        NewsFeed("ars-tech", "Ars Technica", "Ars Technica", "arstechnica.com", "https://feeds.arstechnica.com/arstechnica/index", "technology", "americas", "US", "en"),
        NewsFeed("wired-tech", "WIRED", "WIRED", "wired.com", "https://www.wired.com/feed/rss", "technology", "americas", "US", "en"),
        NewsFeed("wired-business", "WIRED", "WIRED Business", "wired.com", "https://www.wired.com/feed/category/business/latest/rss", "business", "americas", "US", "en"),
        NewsFeed("wired-science", "WIRED", "WIRED Science", "wired.com", "https://www.wired.com/feed/category/science/latest/rss", "science", "americas", "US", "en"),
        NewsFeed("engadget-tech", "Engadget", "Engadget", "engadget.com", "https://www.engadget.com/rss.xml", "technology", "americas", "US", "en"),
        NewsFeed("zdnet-tech", "ZDNET", "ZDNet", "zdnet.com", "https://www.zdnet.com/news/rss.xml", "technology", "americas", "US", "en"),
        NewsFeed("technologyreview-tech", "MIT Technology Review", "MIT Technology Review", "technologyreview.com", "https://www.technologyreview.com/feed/", "technology", "americas", "US", "en"),
        NewsFeed("theregister-tech", "The Register", "The Register", "theregister.com", "https://www.theregister.com/headlines.atom", "technology", "europe", "", "en"),
        NewsFeed("slashdot-tech", "Slashdot", "Slashdot", "slashdot.org", "https://rss.slashdot.org/Slashdot/slashdotMain", "technology", "americas", "US", "en"),
        NewsFeed("gizmodo-tech", "Gizmodo", "Gizmodo", "gizmodo.com", "https://gizmodo.com/feed", "technology", "americas", "US", "en"),
        NewsFeed("thenextweb-tech", "The Next Web", "The Next Web", "thenextweb.com", "https://thenextweb.com/feed", "technology", "europe", "", "en"),
        NewsFeed("androidauthority-tech", "Android Authority", "Android Authority", "androidauthority.com", "https://www.androidauthority.com/feed/", "technology", "americas", "US", "en"),
        NewsFeed("androidpolice-tech", "Android Police", "Android Police", "androidpolice.com", "https://www.androidpolice.com/feed/", "technology", "americas", "US", "en"),
        NewsFeed("9to5google-tech", "9to5Google", "9to5Google", "9to5google.com", "https://9to5google.com/feed/", "technology", "americas", "US", "en"),
        NewsFeed("9to5mac-tech", "9to5Mac", "9to5Mac", "9to5mac.com", "https://9to5mac.com/feed/", "technology", "americas", "US", "en"),
        NewsFeed("macrumors-tech", "MacRumors", "MacRumors", "macrumors.com", "https://feeds.macrumors.com/MacRumors-All", "technology", "americas", "US", "en"),
        NewsFeed("appleinsider-tech", "AppleInsider", "AppleInsider", "appleinsider.com", "https://appleinsider.com/rss/news/", "technology", "americas", "US", "en"),
        NewsFeed("xda-tech", "XDA Developers", "XDA Developers", "xda-developers.com", "https://www.xda-developers.com/feed/", "technology", "americas", "US", "en"),
        NewsFeed("tomshardware-tech", "Tom's Hardware", "Tom's Hardware", "tomshardware.com", "https://www.tomshardware.com/feeds/all", "technology", "americas", "US", "en"),
        NewsFeed("techradar-tech", "TechRadar", "TechRadar", "techradar.com", "https://www.techradar.com/rss", "technology", "europe", "", "en"),
        NewsFeed("wccftech-tech", "Wccftech", "Wccftech", "wccftech.com", "https://wccftech.com/feed/", "technology", "americas", "US", "en"),
        NewsFeed("bleepingcomputer-tech", "BleepingComputer", "BleepingComputer", "bleepingcomputer.com", "https://www.bleepingcomputer.com/feed/", "technology", "americas", "US", "en"),
        NewsFeed("krebs-tech", "Krebs on Security", "Krebs on Security", "krebsonsecurity.com", "https://krebsonsecurity.com/feed/", "technology", "americas", "US", "en"),
        NewsFeed("stackoverflowblog-tech", "Stack Overflow Blog", "Stack Overflow Blog", "stackoverflow.blog", "https://stackoverflow.blog/feed/", "technology", "americas", "US", "en"),
        NewsFeed("githubblog-tech", "GitHub Blog", "GitHub Blog", "github.blog", "https://github.blog/feed/", "technology", "americas", "US", "en"),
        NewsFeed("deepmind-tech", "Google DeepMind", "Google DeepMind", "deepmind.google", "https://deepmind.google/blog/rss.xml", "technology", "europe", "", "en"),
        NewsFeed("openai-tech", "OpenAI", "OpenAI News", "openai.com", "https://openai.com/news/rss.xml", "technology", "americas", "US", "en"),
        NewsFeed("huggingface-tech", "Hugging Face", "Hugging Face", "huggingface.co", "https://huggingface.co/blog/feed.xml", "technology", "americas", "US", "en"),
        NewsFeed("science-science", "Science", "Science", "science.org", "https://www.science.org/rss/news_current.xml", "science", "americas", "US", "en"),
        NewsFeed("sciencedaily-science", "ScienceDaily", "ScienceDaily", "sciencedaily.com", "https://www.sciencedaily.com/rss/top/science.xml", "science", "americas", "US", "en"),
        NewsFeed("physorg-tech", "Phys.org", "Phys.org Tech", "phys.org", "https://phys.org/rss-feed/technology-news/", "technology", "americas", "US", "en"),
        NewsFeed("physorg-science", "Phys.org", "Phys.org", "phys.org", "https://phys.org/rss-feed/", "science", "americas", "US", "en"),
        NewsFeed("newscientist-science", "New Scientist", "New Scientist", "newscientist.com", "https://www.newscientist.com/feed/home/", "science", "europe", "", "en"),
        NewsFeed("livescience-science", "Live Science", "Live Science", "livescience.com", "https://www.livescience.com/feeds/all", "science", "americas", "US", "en"),
        NewsFeed("spacecom-science", "Space.com", "Space.com", "space.com", "https://www.space.com/feeds/all", "science", "americas", "US", "en"),
        NewsFeed("nasa-science", "NASA", "NASA", "nasa.gov", "https://www.nasa.gov/feed/", "science", "americas", "US", "en"),
        NewsFeed("quanta-science", "Quanta Magazine", "Quanta Magazine", "quantamagazine.org", "https://www.quantamagazine.org/feed/", "science", "americas", "US", "en"),
        NewsFeed("mitnews-science", "MIT News", "MIT News", "news.mit.edu", "https://news.mit.edu/rss/feed", "science", "americas", "US", "en"),
        NewsFeed("harvardgazette-science", "Harvard Gazette", "Harvard Gazette", "news.harvard.edu", "https://news.harvard.edu/gazette/feed/", "science", "americas", "US", "en"),
        NewsFeed("theconversation-world", "The Conversation", "The Conversation", "theconversation.com", "https://theconversation.com/global/articles.atom", "world", "global", "", "en"),
        NewsFeed("theconversation-science", "The Conversation", "The Conversation US", "theconversation.com", "https://theconversation.com/us/articles.atom", "science", "americas", "US", "en"),
        NewsFeed("who-health", "WHO", "WHO News", "who.int", "https://www.who.int/rss-feeds/news-english.xml", "health", "global", "", "en"),
        NewsFeed("statnews-health", "STAT News", "STAT News", "statnews.com", "https://www.statnews.com/feed/", "health", "americas", "US", "en"),
        NewsFeed("kff-health", "KFF Health News", "KFF Health News", "kffhealthnews.org", "https://kffhealthnews.org/feed/", "health", "americas", "US", "en"),
        NewsFeed("medicalxpress-health", "Medical Xpress", "Medical Xpress", "medicalxpress.com", "https://medicalxpress.com/rss-feed/", "health", "americas", "US", "en"),
        NewsFeed("healthline-health", "Healthline", "Healthline", "healthline.com", "https://www.healthline.com/rss/health-news", "health", "americas", "US", "en"),
        NewsFeed("cdc-health", "CDC", "CDC Newsroom", "cdc.gov", "https://tools.cdc.gov/api/v2/resources/media/316422.rss", "health", "americas", "US", "en"),
        NewsFeed("skysports-sports", "Sky Sports Football", "Sky Sports Football", "skysports.com", "https://www.skysports.com/rss/11095", "sports", "europe", "", "en"),
        NewsFeed("cbssports-sports", "CBS Sports", "CBS Sports", "cbssports.com", "https://www.cbssports.com/rss/headlines/", "sports", "americas", "US", "en"),
        NewsFeed("autosport-sports", "Autosport", "Autosport", "autosport.com", "https://www.autosport.com/rss/feed/all", "sports", "europe", "", "en"),
        NewsFeed("espncricinfo-sports", "ESPNcricinfo", "ESPNcricinfo", "espncricinfo.com", "https://www.espncricinfo.com/rss/livescores.xml", "sports", "apac", "", "en"),
        NewsFeed("variety-culture", "Variety", "Variety", "variety.com", "https://variety.com/feed/", "culture", "americas", "US", "en"),
        NewsFeed("hollywoodreporter-culture", "The Hollywood Reporter", "The Hollywood Reporter", "hollywoodreporter.com", "https://www.hollywoodreporter.com/feed/", "culture", "americas", "US", "en"),
        NewsFeed("billboard-culture", "Billboard", "Billboard", "billboard.com", "https://www.billboard.com/feed/", "culture", "americas", "US", "en"),
        NewsFeed("rollingstone-culture", "Rolling Stone", "Rolling Stone", "rollingstone.com", "https://www.rollingstone.com/feed/", "culture", "americas", "US", "en"),
        NewsFeed("pitchfork-culture", "Pitchfork", "Pitchfork", "pitchfork.com", "https://pitchfork.com/rss/news/", "culture", "americas", "US", "en"),
        NewsFeed("artnews-culture", "ARTnews", "ARTnews", "artnews.com", "https://www.artnews.com/feed/", "culture", "americas", "US", "en"),
        NewsFeed("artnet-culture", "Artnet News", "Artnet News", "news.artnet.com", "https://news.artnet.com/feed", "culture", "americas", "US", "en"),
        NewsFeed("lithub-culture", "Literary Hub", "Literary Hub", "lithub.com", "https://lithub.com/feed/", "culture", "americas", "US", "en"),
        NewsFeed("electricliterature-culture", "Electric Literature", "Electric Literature", "electricliterature.com", "https://electricliterature.com/feed/", "culture", "americas", "US", "en"),
        NewsFeed("deadline-culture", "Deadline", "Deadline", "deadline.com", "https://deadline.com/feed/", "culture", "americas", "US", "en"),
        NewsFeed("indiewire-culture", "IndieWire", "IndieWire", "indiewire.com", "https://www.indiewire.com/feed/", "culture", "americas", "US", "en"),
        NewsFeed("consequence-culture", "Consequence", "Consequence", "consequence.net", "https://consequence.net/feed/", "culture", "americas", "US", "en"),
        NewsFeed("nme-culture", "NME", "NME", "nme.com", "https://www.nme.com/feed", "culture", "europe", "", "en"),
        NewsFeed("artforum-culture", "Artforum", "Artforum", "artforum.com", "https://www.artforum.com/feed/", "culture", "americas", "US", "en"),
        NewsFeed("cbc-top", "CBC", "CBC Top Stories", "cbc.ca", "https://www.cbc.ca/webfeed/rss/rss-topstories", "top", "americas", "CA", "en"),
        NewsFeed("cbc-world", "CBC", "CBC World", "cbc.ca", "https://www.cbc.ca/webfeed/rss/rss-world", "world", "americas", "CA", "en"),
        NewsFeed("cbc-tech", "CBC", "CBC Technology", "cbc.ca", "https://www.cbc.ca/webfeed/rss/rss-technology", "technology", "americas", "CA", "en"),
        NewsFeed("cbc-business", "CBC", "CBC Business", "cbc.ca", "https://www.cbc.ca/webfeed/rss/rss-business", "business", "americas", "CA", "en"),
        NewsFeed("globalnews-top", "Global News", "Global News", "globalnews.ca", "https://globalnews.ca/feed/", "top", "americas", "CA", "en"),
        NewsFeed("globalnews-world", "Global News", "Global News World", "globalnews.ca", "https://globalnews.ca/world/feed/", "world", "americas", "CA", "en"),
        NewsFeed("nationalpost-top", "National Post", "National Post", "nationalpost.com", "https://nationalpost.com/feed/", "top", "americas", "CA", "en"),
        NewsFeed("torontosun-top", "Toronto Sun", "Toronto Sun", "torontosun.com", "https://torontosun.com/feed/", "top", "americas", "CA", "en"),
        NewsFeed("macleans-top", "Macleans", "Macleans", "macleans.ca", "https://macleans.ca/feed/", "top", "americas", "CA", "en"),
        NewsFeed("g1-top", "G1", "G1", "g1.globo.com", "https://g1.globo.com/rss/g1/", "top", "americas", "BR", "pt"),
        NewsFeed("g1-world", "G1", "G1 Mundo", "g1.globo.com", "https://g1.globo.com/rss/g1/mundo/", "world", "americas", "BR", "pt"),
        NewsFeed("g1-tech", "G1", "G1 Tecnologia", "g1.globo.com", "https://g1.globo.com/rss/g1/tecnologia/", "technology", "americas", "BR", "pt"),
        NewsFeed("g1-business", "G1", "G1 Economia", "g1.globo.com", "https://g1.globo.com/rss/g1/economia/", "business", "americas", "BR", "pt"),
        NewsFeed("g1-science", "G1", "G1 Ciencia", "g1.globo.com", "https://g1.globo.com/rss/g1/ciencia/", "science", "americas", "BR", "pt"),
        NewsFeed("folha-world", "Folha de S.Paulo", "Folha Mundo", "folha.uol.com.br", "https://feeds.folha.uol.com.br/mundo/rss.xml", "world", "americas", "BR", "pt"),
        NewsFeed("folha-business", "Folha de S.Paulo", "Folha Mercado", "folha.uol.com.br", "https://feeds.folha.uol.com.br/mercado/rss.xml", "business", "americas", "BR", "pt"),
        NewsFeed("uol-top", "UOL", "UOL Noticias", "uol.com.br", "https://rss.uol.com.br/feed/noticias.xml", "top", "americas", "BR", "pt"),
        NewsFeed("uol-tech", "UOL", "UOL Tecnologia", "uol.com.br", "https://rss.uol.com.br/feed/tecnologia.xml", "technology", "americas", "BR", "pt"),
        NewsFeed("uol-business", "UOL", "UOL Economia", "uol.com.br", "https://rss.uol.com.br/feed/economia.xml", "business", "americas", "BR", "pt"),
        NewsFeed("cnnbrasil-top", "CNN Brasil", "CNN Brasil", "cnnbrasil.com.br", "https://www.cnnbrasil.com.br/feed/", "top", "americas", "BR", "pt"),
        NewsFeed("agenciabrasil-top", "Agencia Brasil", "Agencia Brasil", "agenciabrasil.ebc.com.br", "https://agenciabrasil.ebc.com.br/rss/geral/feed.xml", "top", "americas", "BR", "pt"),
        NewsFeed("agenciabrasil-world", "Agencia Brasil", "Agencia Brasil Internacional", "agenciabrasil.ebc.com.br", "https://agenciabrasil.ebc.com.br/rss/internacional/feed.xml", "world", "americas", "BR", "pt"),
        NewsFeed("infomoney-business", "InfoMoney", "InfoMoney", "infomoney.com.br", "https://www.infomoney.com.br/feed/", "business", "americas", "BR", "pt"),
        NewsFeed("veja-top", "Veja", "Veja", "veja.abril.com.br", "https://veja.abril.com.br/rss", "top", "americas", "BR", "pt"),
        NewsFeed("elfinanciero-business", "El Financiero", "El Financiero", "elfinanciero.com.mx", "https://www.elfinanciero.com.mx/arc/outboundfeeds/rss/?outputType=xml", "business", "americas", "MX", "es"),
        NewsFeed("jornada-top", "La Jornada", "La Jornada", "jornada.com.mx", "https://www.jornada.com.mx/rss/edicion.xml", "top", "americas", "MX", "es"),
        NewsFeed("jornada-world", "La Jornada", "La Jornada Mundo", "jornada.com.mx", "https://www.jornada.com.mx/rss/mundo.xml", "world", "americas", "MX", "es"),
        NewsFeed("jornada-business", "La Jornada", "La Jornada Economia", "jornada.com.mx", "https://www.jornada.com.mx/rss/economia.xml", "business", "americas", "MX", "es"),
        NewsFeed("clarin-top", "Clarin", "Clarin", "clarin.com", "https://www.clarin.com/rss/lo-ultimo/", "top", "americas", "AR", "es"),
        NewsFeed("clarin-world", "Clarin", "Clarin Mundo", "clarin.com", "https://www.clarin.com/rss/mundo/", "world", "americas", "AR", "es"),
        NewsFeed("clarin-business", "Clarin", "Clarin Economia", "clarin.com", "https://www.clarin.com/rss/economia/", "business", "americas", "AR", "es"),
        NewsFeed("lanacion-top", "La Nacion", "La Nacion", "lanacion.com.ar", "https://www.lanacion.com.ar/arc/outboundfeeds/rss/?outputType=xml", "top", "americas", "AR", "es"),
        NewsFeed("infobae-top", "Infobae", "Infobae", "infobae.com", "https://www.infobae.com/arc/outboundfeeds/rss/", "top", "americas", "AR", "es"),
        NewsFeed("perfil-top", "Perfil", "Perfil", "perfil.com", "https://www.perfil.com/feed", "top", "americas", "AR", "es"),
        NewsFeed("semana-top", "Semana", "Semana", "semana.com", "https://www.semana.com/arc/outboundfeeds/rss/", "top", "americas", "CO", "es"),
        NewsFeed("lasillavacia-world", "La Silla Vacia", "La Silla Vacia", "lasillavacia.com", "https://www.lasillavacia.com/feed", "world", "americas", "CO", "es"),
        NewsFeed("latercera-top", "La Tercera", "La Tercera", "latercera.com", "https://www.latercera.com/arc/outboundfeeds/rss/?outputType=xml", "top", "americas", "CL", "es"),
        NewsFeed("rpp-top", "RPP Noticias", "RPP Noticias", "rpp.pe", "https://rpp.pe/feed/", "top", "americas", "PE", "es"),
        NewsFeed("elnacional-top", "El Nacional", "El Nacional", "elnacional.com", "https://www.elnacional.com/feed/", "top", "americas", "VE", "es"),
        NewsFeed("efectococuyo-world", "Efecto Cocuyo", "Efecto Cocuyo", "efectococuyo.com", "https://efectococuyo.com/feed/", "world", "americas", "VE", "es"),
        NewsFeed("talcual-world", "TalCual", "TalCual", "talcualdigital.com", "https://talcualdigital.com/feed/", "world", "americas", "VE", "es"),
        NewsFeed("14ymedio-world", "14ymedio", "14ymedio", "14ymedio.com", "https://www.14ymedio.com/rss/", "world", "americas", "CU", "es"),
        NewsFeed("abccolor-top", "ABC Color", "ABC Color", "abc.com.py", "https://www.abc.com.py/arc/outboundfeeds/rss/?outputType=xml", "top", "americas", "PY", "es"),
        NewsFeed("spiegel-top", "Der Spiegel", "Der Spiegel", "spiegel.de", "https://www.spiegel.de/schlagzeilen/index.rss", "top", "europe", "DE", "de"),
        NewsFeed("spiegel-world", "Der Spiegel", "Der Spiegel Intl", "spiegel.de", "https://www.spiegel.de/international/index.rss", "world", "europe", "DE", "en"),
        NewsFeed("zeit-top", "Die Zeit", "Die Zeit", "zeit.de", "https://newsfeed.zeit.de/index", "top", "europe", "DE", "de"),
        NewsFeed("zeit-world", "Die Zeit", "Die Zeit Politik", "zeit.de", "https://newsfeed.zeit.de/politik/index", "world", "europe", "DE", "de"),
        NewsFeed("zeit-tech", "Die Zeit", "Die Zeit Digital", "zeit.de", "https://newsfeed.zeit.de/digital/index", "technology", "europe", "DE", "de"),
        NewsFeed("zeit-business", "Die Zeit", "Die Zeit Wirtschaft", "zeit.de", "https://newsfeed.zeit.de/wirtschaft/index", "business", "europe", "DE", "de"),
        NewsFeed("sueddeutsche-top", "Sueddeutsche Zeitung", "Sueddeutsche", "sueddeutsche.de", "https://rss.sueddeutsche.de/rss/Topthemen", "top", "europe", "DE", "de"),
        NewsFeed("tagesschau-top", "Tagesschau", "Tagesschau", "tagesschau.de", "https://www.tagesschau.de/xml/rss2", "top", "europe", "DE", "de"),
        NewsFeed("tagesschau-world", "Tagesschau", "Tagesschau Ausland", "tagesschau.de", "https://www.tagesschau.de/ausland/index~rss2.xml", "world", "europe", "DE", "de"),
        NewsFeed("tagesschau-business", "Tagesschau", "Tagesschau Wirtschaft", "tagesschau.de", "https://www.tagesschau.de/wirtschaft/index~rss2.xml", "business", "europe", "DE", "de"),
        NewsFeed("ntv-top", "n-tv", "n-tv", "n-tv.de", "https://www.n-tv.de/rss", "top", "europe", "DE", "de"),
        NewsFeed("heise-tech", "heise online", "heise", "heise.de", "https://www.heise.de/rss/heise-atom.xml", "technology", "europe", "DE", "de"),
        NewsFeed("handelsblatt-business", "Handelsblatt", "Handelsblatt", "handelsblatt.com", "https://www.handelsblatt.com/contentexport/feed/schlagzeilen", "business", "europe", "DE", "de"),
        NewsFeed("stern-top", "Stern", "Stern", "stern.de", "https://www.stern.de/feed/standard/alle-nachrichten/", "top", "europe", "DE", "de"),
        NewsFeed("stern-world", "Stern", "Stern Politik", "stern.de", "https://www.stern.de/feed/standard/politik/", "world", "europe", "DE", "de"),
        NewsFeed("stern-tech", "Stern", "Stern Digital", "stern.de", "https://www.stern.de/feed/standard/digital/", "technology", "europe", "DE", "de"),
        NewsFeed("dw-top", "DW", "DW English", "dw.com", "https://rss.dw.com/rdf/rss-en-all", "top", "europe", "DE", "en"),
        NewsFeed("dw-world", "DW", "DW World", "dw.com", "https://rss.dw.com/rdf/rss-en-world", "world", "europe", "DE", "en"),
        NewsFeed("dw-business", "DW", "DW Business", "dw.com", "https://rss.dw.com/rdf/rss-en-bus", "business", "europe", "DE", "en"),
        NewsFeed("taz-top", "taz", "taz", "taz.de", "https://taz.de/!p4608;rss/", "top", "europe", "DE", "de"),
        NewsFeed("lemonde-top", "Le Monde", "Le Monde", "lemonde.fr", "https://www.lemonde.fr/rss/une.xml", "top", "europe", "FR", "fr"),
        NewsFeed("lemonde-world", "Le Monde", "Le Monde International", "lemonde.fr", "https://www.lemonde.fr/international/rss_full.xml", "world", "europe", "FR", "fr"),
        NewsFeed("lemonde-tech", "Le Monde", "Le Monde Technologies", "lemonde.fr", "https://www.lemonde.fr/technologies/rss_full.xml", "technology", "europe", "FR", "fr"),
        NewsFeed("lemonde-business", "Le Monde", "Le Monde Economie", "lemonde.fr", "https://www.lemonde.fr/economie/rss_full.xml", "business", "europe", "FR", "fr"),
        NewsFeed("lefigaro-top", "Le Figaro", "Le Figaro", "lefigaro.fr", "https://www.lefigaro.fr/rss/figaro_actualites.xml", "top", "europe", "FR", "fr"),
        NewsFeed("lefigaro-world", "Le Figaro", "Le Figaro International", "lefigaro.fr", "https://www.lefigaro.fr/rss/figaro_international.xml", "world", "europe", "FR", "fr"),
        NewsFeed("lefigaro-business", "Le Figaro", "Le Figaro Economie", "lefigaro.fr", "https://www.lefigaro.fr/rss/figaro_economie.xml", "business", "europe", "FR", "fr"),
        NewsFeed("france24-top", "France 24", "France 24", "france24.com", "https://www.france24.com/en/rss", "top", "europe", "FR", "en"),
        NewsFeed("france24-world", "France 24", "France 24 (Espanol)", "france24.com", "https://www.france24.com/es/rss", "world", "europe", "FR", "es"),
        NewsFeed("rfi-world", "RFI", "RFI English", "rfi.fr", "https://www.rfi.fr/en/rss", "world", "europe", "FR", "en"),
        NewsFeed("leparisien-top", "Le Parisien", "Le Parisien", "leparisien.fr", "https://feeds.leparisien.fr/leparisien/rss", "top", "europe", "FR", "fr"),
        NewsFeed("liberation-top", "Liberation", "Liberation", "liberation.fr", "https://www.liberation.fr/arc/outboundfeeds/rss/?outputType=xml", "top", "europe", "FR", "fr"),
        NewsFeed("20minutes-top", "20 Minutes", "20 Minutes", "20minutes.fr", "https://www.20minutes.fr/feeds/rss-une.xml", "top", "europe", "FR", "fr"),
        NewsFeed("20minutes-world", "20 Minutes", "20 Minutes Monde", "20minutes.fr", "https://www.20minutes.fr/feeds/rss-monde.xml", "world", "europe", "FR", "fr"),
        NewsFeed("europe1-top", "Europe 1", "Europe 1", "europe1.fr", "https://www.europe1.fr/rss.xml", "top", "europe", "FR", "fr"),
        NewsFeed("euronews-top", "Euronews", "Euronews", "euronews.com", "https://www.euronews.com/rss?level=theme&name=news", "top", "europe", "FR", "en"),
        NewsFeed("courrierintl-world", "Courrier International", "Courrier International", "courrierinternational.com", "https://www.courrierinternational.com/feed/all/rss.xml", "world", "europe", "FR", "fr"),
        NewsFeed("elmundo-top", "El Mundo", "El Mundo", "elmundo.es", "https://www.elmundo.es/rss/portada.xml", "top", "europe", "ES", "es"),
        NewsFeed("elmundo-world", "El Mundo", "El Mundo Internacional", "elmundo.es", "https://www.elmundo.es/rss/internacional.xml", "world", "europe", "ES", "es"),
        NewsFeed("elmundo-tech", "El Mundo", "El Mundo Tecnologia", "elmundo.es", "https://www.elmundo.es/rss/tecnologia.xml", "technology", "europe", "ES", "es"),
        NewsFeed("elmundo-business", "El Mundo", "El Mundo Economia", "elmundo.es", "https://www.elmundo.es/rss/economia.xml", "business", "europe", "ES", "es"),
        NewsFeed("abc-top", "ABC", "ABC Espana", "abc.es", "https://www.abc.es/rss/feeds/abc_ultima.xml", "top", "europe", "ES", "es"),
        NewsFeed("abc-world", "ABC", "ABC Internacional", "abc.es", "https://www.abc.es/rss/feeds/abc_Internacional.xml", "world", "europe", "ES", "es"),
        NewsFeed("abc-business", "ABC", "ABC Economia", "abc.es", "https://www.abc.es/rss/feeds/abc_Economia.xml", "business", "europe", "ES", "es"),
        NewsFeed("lavanguardia-top", "La Vanguardia", "La Vanguardia", "lavanguardia.com", "https://www.lavanguardia.com/rss/home.xml", "top", "europe", "ES", "es"),
        NewsFeed("lavanguardia-world", "La Vanguardia", "La Vanguardia Internacional", "lavanguardia.com", "https://www.lavanguardia.com/rss/internacional.xml", "world", "europe", "ES", "es"),
        NewsFeed("20minutos-top", "20minutos", "20minutos", "20minutos.es", "https://www.20minutos.es/rss/", "top", "europe", "ES", "es"),
        NewsFeed("eldiario-top", "elDiario.es", "elDiario.es", "eldiario.es", "https://www.eldiario.es/rss/", "top", "europe", "ES", "es"),
        NewsFeed("eldiario-world", "elDiario.es", "elDiario Internacional", "eldiario.es", "https://www.eldiario.es/rss/internacional/", "world", "europe", "ES", "es"),
        NewsFeed("eldiario-business", "elDiario.es", "elDiario Economia", "eldiario.es", "https://www.eldiario.es/rss/economia/", "business", "europe", "ES", "es"),
        NewsFeed("marca-sports", "Marca", "Marca", "marca.com", "https://www.marca.com/rss/portada.xml", "sports", "europe", "ES", "es"),
        NewsFeed("observador-top", "Observador", "Observador", "observador.pt", "https://observador.pt/feed/", "top", "europe", "PT", "pt"),
        NewsFeed("ansa-top", "ANSA", "ANSA", "ansa.it", "https://www.ansa.it/sito/notizie/topnews/topnews_rss.xml", "top", "europe", "IT", "it"),
        NewsFeed("ansa-world", "ANSA", "ANSA Mondo", "ansa.it", "https://www.ansa.it/sito/notizie/mondo/mondo_rss.xml", "world", "europe", "IT", "it"),
        NewsFeed("ansa-tech", "ANSA", "ANSA Tecnologia", "ansa.it", "https://www.ansa.it/sito/notizie/tecnologia/tecnologia_rss.xml", "technology", "europe", "IT", "it"),
        NewsFeed("ansa-business", "ANSA", "ANSA Economia", "ansa.it", "https://www.ansa.it/sito/notizie/economia/economia_rss.xml", "business", "europe", "IT", "it"),
        NewsFeed("corriere-top", "Corriere della Sera", "Corriere della Sera", "corriere.it", "https://www.corriere.it/rss/homepage.xml", "top", "europe", "IT", "it"),
        NewsFeed("corriere-world", "Corriere della Sera", "Corriere Esteri", "corriere.it", "https://www.corriere.it/rss/esteri.xml", "world", "europe", "IT", "it"),
        NewsFeed("corriere-tech", "Corriere della Sera", "Corriere Tecnologia", "corriere.it", "https://www.corriere.it/rss/tecnologia.xml", "technology", "europe", "IT", "it"),
        NewsFeed("corriere-business", "Corriere della Sera", "Corriere Economia", "corriere.it", "https://www.corriere.it/rss/economia.xml", "business", "europe", "IT", "it"),
        NewsFeed("repubblica-top", "la Repubblica", "La Repubblica", "repubblica.it", "https://www.repubblica.it/rss/homepage/rss2.0.xml", "top", "europe", "IT", "it"),
        NewsFeed("repubblica-world", "la Repubblica", "Repubblica Esteri", "repubblica.it", "https://www.repubblica.it/rss/esteri/rss2.0.xml", "world", "europe", "IT", "it"),
        NewsFeed("repubblica-tech", "la Repubblica", "Repubblica Tecnologia", "repubblica.it", "https://www.repubblica.it/rss/tecnologia/rss2.0.xml", "technology", "europe", "IT", "it"),
        NewsFeed("repubblica-business", "la Repubblica", "Repubblica Economia", "repubblica.it", "https://www.repubblica.it/rss/economia/rss2.0.xml", "business", "europe", "IT", "it"),
        NewsFeed("sole24ore-business", "Il Sole 24 Ore", "Il Sole 24 Ore", "ilsole24ore.com", "https://www.ilsole24ore.com/rss/italia.xml", "business", "europe", "IT", "it"),
        NewsFeed("ilfattoquotidiano-top", "Il Fatto Quotidiano", "Il Fatto Quotidiano", "ilfattoquotidiano.it", "https://www.ilfattoquotidiano.it/feed/", "top", "europe", "IT", "it"),
        NewsFeed("nos-top", "NOS", "NOS", "nos.nl", "https://feeds.nos.nl/nosnieuwsalgemeen", "top", "europe", "NL", "nl"),
        NewsFeed("nos-world", "NOS", "NOS Buitenland", "nos.nl", "https://feeds.nos.nl/nosnieuwsbuitenland", "world", "europe", "NL", "nl"),
        NewsFeed("nos-business", "NOS", "NOS Economie", "nos.nl", "https://feeds.nos.nl/nosnieuwseconomie", "business", "europe", "NL", "nl"),
        NewsFeed("nu-top", "NU.nl", "NU.nl Algemeen", "nu.nl", "https://www.nu.nl/rss/Algemeen", "top", "europe", "NL", "nl"),
        NewsFeed("nu-world", "NU.nl", "NU.nl Buitenland", "nu.nl", "https://www.nu.nl/rss/Buitenland", "world", "europe", "NL", "nl"),
        NewsFeed("nu-tech", "NU.nl", "NU.nl Tech", "nu.nl", "https://www.nu.nl/rss/Tech", "technology", "europe", "NL", "nl"),
        NewsFeed("nu-business", "NU.nl", "NU.nl Economie", "nu.nl", "https://www.nu.nl/rss/Economie", "business", "europe", "NL", "nl"),
        NewsFeed("nrc-top", "NRC", "NRC", "nrc.nl", "https://www.nrc.nl/rss/", "top", "europe", "NL", "nl"),
        NewsFeed("ad-top", "AD", "AD", "ad.nl", "https://www.ad.nl/rss.xml", "top", "europe", "NL", "nl"),
        NewsFeed("telegraaf-top", "De Telegraaf", "De Telegraaf", "telegraaf.nl", "https://www.telegraaf.nl/rss/", "top", "europe", "NL", "nl"),
        NewsFeed("rtl-top", "RTL Nieuws", "RTL Nieuws", "rtlnieuws.nl", "https://www.rtlnieuws.nl/rss.xml", "top", "europe", "NL", "nl"),
        NewsFeed("vrt-world", "VRT NWS", "VRT NWS English", "vrt.be", "https://www.vrt.be/vrtnws/en.rss.articles.xml", "world", "europe", "BE", "en"),
        NewsFeed("standaard-top", "De Standaard", "De Standaard", "standaard.be", "https://www.standaard.be/rss/", "top", "europe", "BE", "nl"),
        NewsFeed("hln-top", "HLN", "HLN", "hln.be", "https://www.hln.be/rss.xml", "top", "europe", "BE", "nl"),
        NewsFeed("nrk-top", "NRK", "NRK", "nrk.no", "https://www.nrk.no/toppsaker.rss", "top", "europe", "NO", "no"),
        NewsFeed("nrk-sports", "NRK", "NRK Sport", "nrk.no", "https://www.nrk.no/sport.rss", "sports", "europe", "NO", "no"),
        NewsFeed("nrk-culture", "NRK", "NRK Kultur", "nrk.no", "https://www.nrk.no/kultur.rss", "culture", "europe", "NO", "no"),
        NewsFeed("svt-top", "SVT", "SVT Nyheter", "svt.se", "https://www.svt.se/nyheter/rss.xml", "top", "europe", "SE", "sv"),
        NewsFeed("dn-top", "Dagens Nyheter", "Dagens Nyheter", "dn.se", "https://www.dn.se/nyheter/rss/", "top", "europe", "SE", "sv"),
        NewsFeed("dn-business", "Dagens Nyheter", "DN Ekonomi", "dn.se", "https://www.dn.se/ekonomi/rss/", "business", "europe", "SE", "sv"),
        NewsFeed("dn-sports", "Dagens Nyheter", "DN Sport", "dn.se", "https://www.dn.se/sport/rss/", "sports", "europe", "SE", "sv"),
        NewsFeed("svd-top", "Svenska Dagbladet", "Svenska Dagbladet", "svd.se", "https://www.svd.se/feed/articles.rss", "top", "europe", "SE", "sv"),
        NewsFeed("expressen-top", "Expressen", "Expressen", "expressen.se", "https://www.expressen.se/rss/nyheter", "top", "europe", "SE", "sv"),
        NewsFeed("expressen-sports", "Expressen", "Expressen Sport", "expressen.se", "https://www.expressen.se/rss/sport", "sports", "europe", "SE", "sv"),
        NewsFeed("di-business", "Dagens Industri", "Dagens Industri", "di.se", "https://www.di.se/rss", "business", "europe", "SE", "sv"),
        NewsFeed("yle-top", "Yle", "Yle Uutiset", "yle.fi", "https://yle.fi/rss/uutiset/paauutiset", "top", "europe", "FI", "fi"),
        NewsFeed("hs-top", "Helsingin Sanomat", "Helsingin Sanomat", "hs.fi", "https://www.hs.fi/rss/tuoreimmat.xml", "top", "europe", "FI", "fi"),
        NewsFeed("dr-top", "DR", "DR Nyheder", "dr.dk", "https://www.dr.dk/nyheder/service/feeds/allenyheder", "top", "europe", "DK", "da"),
        NewsFeed("dr-world", "DR", "DR Udland", "dr.dk", "https://www.dr.dk/nyheder/service/feeds/udland", "world", "europe", "DK", "da"),
        NewsFeed("dr-business", "DR", "DR Penge", "dr.dk", "https://www.dr.dk/nyheder/service/feeds/penge", "business", "europe", "DK", "da"),
        NewsFeed("ruv-top", "RUV", "RUV", "ruv.is", "https://www.ruv.is/rss/frettir", "top", "europe", "IS", "is"),
        NewsFeed("ruv-sports", "RUV", "RUV Ithrottir", "ruv.is", "https://www.ruv.is/rss/ithrottir", "sports", "europe", "IS", "is"),
        NewsFeed("srf-top", "SRF", "SRF News", "srf.ch", "https://www.srf.ch/news/bnf/rss/1646", "top", "europe", "CH", "de"),
        NewsFeed("srf-world", "SRF", "SRF International", "srf.ch", "https://www.srf.ch/news/bnf/rss/1922", "world", "europe", "CH", "de"),
        NewsFeed("nzz-world", "NZZ", "NZZ International", "nzz.ch", "https://www.nzz.ch/international.rss", "world", "europe", "CH", "de"),
        NewsFeed("nzz-tech", "NZZ", "NZZ Technologie", "nzz.ch", "https://www.nzz.ch/technologie.rss", "technology", "europe", "CH", "de"),
        NewsFeed("nzz-business", "NZZ", "NZZ Wirtschaft", "nzz.ch", "https://www.nzz.ch/wirtschaft.rss", "business", "europe", "CH", "de"),
        NewsFeed("tagesanzeiger-top", "Tages-Anzeiger", "Tages-Anzeiger", "tagesanzeiger.ch", "https://www.tagesanzeiger.ch/rss.html", "top", "europe", "CH", "de"),
        NewsFeed("derstandard-top", "Der Standard", "Der Standard", "derstandard.at", "https://www.derstandard.at/rss", "top", "europe", "AT", "de"),
        NewsFeed("onet-top", "Onet", "Onet Wiadomosci", "wiadomosci.onet.pl", "https://wiadomosci.onet.pl/rss", "top", "europe", "PL", "pl"),
        NewsFeed("tvn24-top", "TVN24", "TVN24", "tvn24.pl", "https://tvn24.pl/najnowsze.xml", "top", "europe", "PL", "pl"),
        NewsFeed("rmf24-top", "RMF24", "RMF24", "rmf24.pl", "https://www.rmf24.pl/feed", "top", "europe", "PL", "pl"),
        NewsFeed("notesfrompoland-world", "Notes from Poland", "Notes from Poland", "notesfrompoland.com", "https://notesfrompoland.com/feed/", "world", "europe", "PL", "en"),
        NewsFeed("irozhlas-top", "iRozhlas", "iRozhlas", "irozhlas.cz", "https://www.irozhlas.cz/rss/irozhlas", "top", "europe", "CZ", "cs"),
        NewsFeed("ct24-top", "CT24", "CT24", "ct24.ceskatelevize.cz", "https://ct24.ceskatelevize.cz/rss/hlavni-zpravy", "top", "europe", "CZ", "cs"),
        NewsFeed("seznamzpravy-top", "Seznam Zpravy", "Seznam Zpravy", "seznamzpravy.cz", "https://www.seznamzpravy.cz/rss", "top", "europe", "CZ", "cs"),
        NewsFeed("idnes-top", "iDNES", "iDNES", "idnes.cz", "https://www.idnes.cz/zpravy/rss", "top", "europe", "CZ", "cs"),
        NewsFeed("aktualne-top", "Aktualne", "Aktualne", "aktualne.cz", "https://www.aktualne.cz/rss/", "top", "europe", "CZ", "cs"),
        NewsFeed("telex-top", "Telex", "Telex", "telex.hu", "https://telex.hu/rss", "top", "europe", "HU", "hu"),
        NewsFeed("telex-world", "Telex", "Telex Kulfold", "telex.hu", "https://telex.hu/rss/kulfold", "world", "europe", "HU", "hu"),
        NewsFeed("444-top", "444", "444", "444.hu", "https://444.hu/feed", "top", "europe", "HU", "hu"),
        NewsFeed("index-top", "Index", "Index", "index.hu", "https://index.hu/24ora/rss/", "top", "europe", "HU", "hu"),
        NewsFeed("hotnews-top", "HotNews", "HotNews", "hotnews.ro", "https://www.hotnews.ro/rss", "top", "europe", "RO", "ro"),
        NewsFeed("digi24-top", "Digi24", "Digi24", "digi24.ro", "https://www.digi24.ro/rss", "top", "europe", "RO", "ro"),
        NewsFeed("ertnews-top", "ERT News", "ERT News", "ertnews.gr", "https://www.ertnews.gr/feed/", "top", "europe", "GR", "el"),
        NewsFeed("naftemporiki-business", "Naftemporiki", "Naftemporiki", "naftemporiki.gr", "https://www.naftemporiki.gr/feed/", "business", "europe", "GR", "el"),
        NewsFeed("hurriyet-top", "Hurriyet", "Hurriyet", "hurriyet.com.tr", "https://www.hurriyet.com.tr/rss/anasayfa", "top", "europe", "TR", "tr"),
        NewsFeed("hurriyet-world", "Hurriyet", "Hurriyet Dunya", "hurriyet.com.tr", "https://www.hurriyet.com.tr/rss/dunya", "world", "europe", "TR", "tr"),
        NewsFeed("hurriyet-tech", "Hurriyet", "Hurriyet Teknoloji", "hurriyet.com.tr", "https://www.hurriyet.com.tr/rss/teknoloji", "technology", "europe", "TR", "tr"),
        NewsFeed("hurriyet-business", "Hurriyet", "Hurriyet Ekonomi", "hurriyet.com.tr", "https://www.hurriyet.com.tr/rss/ekonomi", "business", "europe", "TR", "tr"),
        NewsFeed("dailysabah-world", "Daily Sabah", "Daily Sabah World", "dailysabah.com", "https://www.dailysabah.com/rss/world", "world", "europe", "TR", "en"),
        NewsFeed("aa-top", "Anadolu Agency", "Anadolu Agency", "aa.com.tr", "https://www.aa.com.tr/en/rss/default?cat=guncel", "top", "europe", "TR", "en"),
        NewsFeed("aa-world", "Anadolu Agency", "Anadolu Agency World", "aa.com.tr", "https://www.aa.com.tr/en/rss/default?cat=world", "world", "europe", "TR", "en"),
        NewsFeed("pravda-top", "Ukrainska Pravda", "Ukrainska Pravda EN", "pravda.com.ua", "https://www.pravda.com.ua/eng/rss/", "top", "europe", "UA", "en"),
        NewsFeed("kyivpost-world", "Kyiv Post", "Kyiv Post", "kyivpost.com", "https://www.kyivpost.com/feed", "world", "europe", "UA", "en"),
        NewsFeed("meduza-world", "Meduza", "Meduza EN", "meduza.io", "https://meduza.io/rss/en/all", "world", "europe", "RU", "en"),
        NewsFeed("moscowtimes-world", "The Moscow Times", "The Moscow Times", "themoscowtimes.com", "https://www.themoscowtimes.com/rss/news", "world", "europe", "RU", "en"),
        NewsFeed("novayagazeta-world", "Novaya Gazeta Europe", "Novaya Gazeta Europe", "novayagazeta.eu", "https://novayagazeta.eu/feed/all", "world", "europe", "RU", "ru"),
        NewsFeed("intellinews-business", "IntelliNews", "IntelliNews", "intellinews.com", "https://www.intellinews.com/rss/", "business", "europe", "", "en"),
        NewsFeed("aljazeera-top", "Al Jazeera", "Al Jazeera", "aljazeera.com", "https://www.aljazeera.com/xml/rss/all.xml", "top", "mena", "QA", "en"),
        NewsFeed("aljazeera-world", "Al Jazeera", "Al Jazeera Middle East", "aljazeera.com", "https://www.aljazeera.com/xml/rss/all.xml?", "world", "mena", "QA", "en"),
        NewsFeed("arabianbusiness-business", "Arabian Business", "Arabian Business", "arabianbusiness.com", "https://www.arabianbusiness.com/feed", "business", "mena", "AE", "en"),
        NewsFeed("aawsat-world", "Asharq Al-Awsat", "Asharq Al-Awsat", "english.aawsat.com", "https://english.aawsat.com/feed", "world", "mena", "SA", "en"),
        NewsFeed("jpost-top", "The Jerusalem Post", "Jerusalem Post", "jpost.com", "https://www.jpost.com/rss/rssfeedsfrontpage.aspx", "top", "mena", "IL", "en"),
        NewsFeed("jpost-world", "The Jerusalem Post", "Jerusalem Post Middle East", "jpost.com", "https://www.jpost.com/rss/rssfeedsmiddleeastnews.aspx", "world", "mena", "IL", "en"),
        NewsFeed("israelhayom-top", "Israel Hayom", "Israel Hayom", "israelhayom.com", "https://www.israelhayom.com/feed/", "top", "mena", "IL", "en"),
        NewsFeed("haaretz-top", "Haaretz", "Haaretz", "haaretz.com", "https://www.haaretz.com/srv/haaretz-latest-headlines", "top", "mena", "IL", "en"),
        NewsFeed("tehrantimes-top", "Tehran Times", "Tehran Times", "tehrantimes.com", "https://www.tehrantimes.com/rss", "top", "mena", "IR", "en"),
        NewsFeed("iranintl-top", "Iran International", "Iran International", "iranintl.com", "https://www.iranintl.com/en/feed", "top", "mena", "GB", "en"),
        NewsFeed("egyptindependent-top", "Egypt Independent", "Egypt Independent", "egyptindependent.com", "https://egyptindependent.com/feed/", "top", "mena", "EG", "en"),
        NewsFeed("dailynewsegypt-top", "Daily News Egypt", "Daily News Egypt", "dailynewsegypt.com", "https://www.dailynewsegypt.com/feed/", "top", "mena", "EG", "en"),
        NewsFeed("madamasr-world", "Mada Masr", "Mada Masr", "madamasr.com", "https://www.madamasr.com/en/feed/", "world", "mena", "EG", "en"),
        NewsFeed("dohanews-top", "Doha News", "Doha News", "dohanews.co", "https://dohanews.co/feed/", "top", "mena", "QA", "en"),
        NewsFeed("syriadirect-world", "Syria Direct", "Syria Direct", "syriadirect.org", "https://syriadirect.org/feed/", "world", "mena", "SY", "en"),
        NewsFeed("enabbaladi-world", "Enab Baladi", "Enab Baladi", "english.enabbaladi.net", "https://english.enabbaladi.net/feed/", "world", "mena", "SY", "en"),
        NewsFeed("cyprusmail-top", "Cyprus Mail", "Cyprus Mail", "cyprus-mail.com", "https://cyprus-mail.com/feed/", "top", "mena", "CY", "en"),
        NewsFeed("incyprus-top", "In-Cyprus", "In-Cyprus", "in-cyprus.philenews.com", "https://in-cyprus.philenews.com/feed/", "top", "mena", "CY", "en"),
        NewsFeed("hespress-top", "Hespress", "Hespress", "hespress.com", "https://www.hespress.com/feed", "top", "mena", "MA", "ar"),
        NewsFeed("tsa-top", "TSA Algerie", "TSA Algerie", "tsa-algerie.com", "https://www.tsa-algerie.com/feed/", "top", "mena", "DZ", "fr"),
        NewsFeed("libyaherald-top", "Libya Herald", "Libya Herald", "libyaherald.com", "https://www.libyaherald.com/feed/", "top", "mena", "LY", "en"),
        NewsFeed("middleeasteye-top", "Middle East Eye", "Middle East Eye", "middleeasteye.net", "https://www.middleeasteye.net/rss", "top", "mena", "GB", "en"),
        NewsFeed("newarab-top", "The New Arab", "The New Arab", "newarab.com", "https://www.newarab.com/rss", "top", "mena", "GB", "en"),
        NewsFeed("middleeastmonitor-top", "Middle East Monitor", "Middle East Monitor", "middleeastmonitor.com", "https://www.middleeastmonitor.com/feed/", "top", "mena", "GB", "en"),
        NewsFeed("skynewsarabia-top", "Sky News Arabia", "Sky News Arabia", "skynewsarabia.com", "https://www.skynewsarabia.com/rss", "top", "mena", "AE", "ar"),
        NewsFeed("allafrica-top", "AllAfrica", "AllAfrica", "allafrica.com", "https://allafrica.com/tools/headlines/rdf/latest/headlines.rdf", "top", "africa", "", "en"),
        NewsFeed("allafrica-world", "AllAfrica", "AllAfrica Africa", "allafrica.com", "https://allafrica.com/tools/headlines/rdf/africa/headlines.rdf", "world", "africa", "", "en"),
        NewsFeed("allafrica-business", "AllAfrica", "AllAfrica Business", "allafrica.com", "https://allafrica.com/tools/headlines/rdf/business/headlines.rdf", "business", "africa", "", "en"),
        NewsFeed("punchng-top", "Punch", "Punch Nigeria", "punchng.com", "https://punchng.com/feed/", "top", "africa", "NG", "en"),
        NewsFeed("vanguardngr-top", "Vanguard", "Vanguard Nigeria", "vanguardngr.com", "https://www.vanguardngr.com/feed/", "top", "africa", "NG", "en"),
        NewsFeed("premiumtimes-top", "Premium Times", "Premium Times", "premiumtimesng.com", "https://www.premiumtimesng.com/feed", "top", "africa", "NG", "en"),
        NewsFeed("dailypostng-top", "Daily Post", "Daily Post Nigeria", "dailypost.ng", "https://dailypost.ng/feed/", "top", "africa", "NG", "en"),
        NewsFeed("channelstv-top", "Channels Television", "Channels TV", "channelstv.com", "https://www.channelstv.com/feed/", "top", "africa", "NG", "en"),
        NewsFeed("thisdaylive-top", "ThisDay Live", "ThisDay Live", "thisdaylive.com", "https://www.thisdaylive.com/index.php/feed/", "top", "africa", "NG", "en"),
        NewsFeed("businessdayng-business", "BusinessDay", "BusinessDay Nigeria", "businessday.ng", "https://businessday.ng/feed/", "business", "africa", "NG", "en"),
        NewsFeed("standardmedia-top", "Standard Media", "Standard Media Kenya", "standardmedia.co.ke", "https://www.standardmedia.co.ke/rss/headlines.php", "top", "africa", "KE", "en"),
        NewsFeed("capitalfm-top", "Capital FM", "Capital FM Kenya", "capitalfm.co.ke", "https://www.capitalfm.co.ke/news/feed/", "top", "africa", "KE", "en"),
        NewsFeed("iol-top", "IOL", "IOL", "iol.co.za", "https://www.iol.co.za/rss", "top", "africa", "ZA", "en"),
        NewsFeed("myjoyonline-top", "MyJoyOnline", "MyJoyOnline", "myjoyonline.com", "https://www.myjoyonline.com/feed/", "top", "africa", "GH", "en"),
        NewsFeed("ethiopianmonitor-top", "Ethiopian Monitor", "Ethiopian Monitor", "ethiopianmonitor.com", "https://ethiopianmonitor.com/feed/", "top", "africa", "ET", "en"),
        NewsFeed("observerug-top", "The Observer", "The Observer", "observer.ug", "https://observer.ug/feed", "top", "africa", "UG", "en"),
        NewsFeed("dailynews-top", "Daily News", "Daily News Tanzania", "dailynews.co.tz", "https://dailynews.co.tz/feed/", "top", "africa", "TZ", "en"),
        NewsFeed("lusakatimes-top", "Lusaka Times", "Lusaka Times", "lusakatimes.com", "https://www.lusakatimes.com/feed/", "top", "africa", "ZM", "en"),
        NewsFeed("aps-top", "APS", "APS Senegal", "aps.sn", "https://aps.sn/feed", "top", "africa", "SN", "fr"),
        NewsFeed("journalducameroun-top", "Journal du Cameroun", "Journal du Cameroun", "journalducameroun.com", "https://www.journalducameroun.com/feed/", "top", "africa", "CM", "fr"),
        NewsFeed("radiookapi-top", "Radio Okapi", "Radio Okapi", "radiookapi.net", "https://www.radiookapi.net/rss.xml", "top", "africa", "CD", "fr"),
        NewsFeed("garoweonline-top", "Garowe Online", "Garowe Online", "garoweonline.com", "https://www.garoweonline.com/feed", "top", "africa", "SO", "en"),
        NewsFeed("clubofmozambique-top", "Club of Mozambique", "Club of Mozambique", "clubofmozambique.com", "https://clubofmozambique.com/feed/", "top", "africa", "MZ", "en"),
        NewsFeed("neweralive-top", "New Era", "New Era", "neweralive.na", "https://neweralive.na/feed/", "top", "africa", "NA", "en"),
        NewsFeed("nyasatimes-top", "Nyasa Times", "Nyasa Times", "nyasatimes.com", "https://www.nyasatimes.com/feed/", "top", "africa", "MW", "en"),
        NewsFeed("jeuneafrique-world", "Jeune Afrique", "Jeune Afrique", "jeuneafrique.com", "https://www.jeuneafrique.com/feed/", "world", "africa", "", "fr"),
        NewsFeed("africanews-top", "Africanews", "Africanews", "africanews.com", "https://www.africanews.com/feed/", "top", "africa", "", "en"),
        NewsFeed("tunisienumerique-top", "Tunisie Numerique", "Tunisie Numerique", "tunisienumerique.com", "https://www.tunisienumerique.com/feed/", "top", "africa", "TN", "fr"),
        NewsFeed("nhk-top", "NHK", "NHK News", "nhk.or.jp", "https://www3.nhk.or.jp/rss/news/cat0.xml", "top", "apac", "JP", "ja"),
        NewsFeed("nhk-world", "NHK", "NHK Society", "nhk.or.jp", "https://www3.nhk.or.jp/rss/news/cat1.xml", "world", "apac", "JP", "ja"),
        NewsFeed("nhk-business", "NHK", "NHK Economy", "nhk.or.jp", "https://www3.nhk.or.jp/rss/news/cat4.xml", "business", "apac", "JP", "ja"),
        NewsFeed("nhk-science", "NHK", "NHK Science & Culture", "nhk.or.jp", "https://www3.nhk.or.jp/rss/news/cat2.xml", "science", "apac", "JP", "ja"),
        NewsFeed("nhk-sports", "NHK", "NHK Sports", "nhk.or.jp", "https://www3.nhk.or.jp/rss/news/cat6.xml", "sports", "apac", "JP", "ja"),
        NewsFeed("nhk-health", "NHK", "NHK Life", "nhk.or.jp", "https://www3.nhk.or.jp/rss/news/cat7.xml", "health", "apac", "JP", "ja"),
        NewsFeed("japantimes-top", "The Japan Times", "The Japan Times", "japantimes.co.jp", "https://www.japantimes.co.jp/feed/", "top", "apac", "JP", "en"),
        NewsFeed("yonhap-top", "Yonhap", "Yonhap", "en.yna.co.kr", "https://en.yna.co.kr/RSS/news.xml", "top", "apac", "KR", "en"),
        NewsFeed("koreatimes-top", "The Korea Times", "The Korea Times", "koreatimes.co.kr", "https://www.koreatimes.co.kr/www/rss/rss.xml", "top", "apac", "KR", "en"),
        NewsFeed("hankyoreh-top", "Hankyoreh", "Hankyoreh", "english.hani.co.kr", "https://english.hani.co.kr/rss/", "top", "apac", "KR", "en"),
        NewsFeed("scmp-top", "South China Morning Post", "SCMP Hong Kong", "scmp.com", "https://www.scmp.com/rss/91/feed", "top", "apac", "HK", "en"),
        NewsFeed("scmp-world", "South China Morning Post", "SCMP China", "scmp.com", "https://www.scmp.com/rss/4/feed", "world", "apac", "HK", "en"),
        NewsFeed("scmp-tech", "South China Morning Post", "SCMP Tech", "scmp.com", "https://www.scmp.com/rss/12/feed", "technology", "apac", "HK", "en"),
        NewsFeed("scmp-business", "South China Morning Post", "SCMP Business", "scmp.com", "https://www.scmp.com/rss/92/feed", "business", "apac", "HK", "en"),
        NewsFeed("taipeitimes-top", "Taipei Times", "Taipei Times", "taipeitimes.com", "https://www.taipeitimes.com/xml/index.rss", "top", "apac", "TW", "en"),
        NewsFeed("straitstimes-top", "The Straits Times", "The Straits Times", "straitstimes.com", "https://www.straitstimes.com/news/world/rss.xml", "top", "apac", "SG", "en"),
        NewsFeed("straitstimes-world", "The Straits Times", "The Straits Times Asia", "straitstimes.com", "https://www.straitstimes.com/news/asia/rss.xml", "world", "apac", "SG", "en"),
        NewsFeed("thehindu-top", "The Hindu", "The Hindu", "thehindu.com", "https://www.thehindu.com/news/national/feeder/default.rss", "top", "apac", "IN", "en"),
        NewsFeed("thehindu-world", "The Hindu", "The Hindu International", "thehindu.com", "https://www.thehindu.com/news/international/feeder/default.rss", "world", "apac", "IN", "en"),
        NewsFeed("thehindu-tech", "The Hindu", "The Hindu Tech", "thehindu.com", "https://www.thehindu.com/sci-tech/technology/feeder/default.rss", "technology", "apac", "IN", "en"),
        NewsFeed("thehindu-business", "The Hindu", "The Hindu Business", "thehindu.com", "https://www.thehindu.com/business/feeder/default.rss", "business", "apac", "IN", "en"),
        NewsFeed("toi-top", "The Times of India", "Times of India", "timesofindia.indiatimes.com", "https://timesofindia.indiatimes.com/rssfeedstopstories.cms", "top", "apac", "IN", "en"),
        NewsFeed("toi-world", "The Times of India", "Times of India World", "timesofindia.indiatimes.com", "https://timesofindia.indiatimes.com/rssfeeds/296589292.cms", "world", "apac", "IN", "en"),
        NewsFeed("toi-tech", "The Times of India", "Times of India Tech", "timesofindia.indiatimes.com", "https://timesofindia.indiatimes.com/rssfeeds/66949542.cms", "technology", "apac", "IN", "en"),
        NewsFeed("toi-business", "The Times of India", "Times of India Business", "timesofindia.indiatimes.com", "https://timesofindia.indiatimes.com/rssfeeds/-2128936835.cms", "business", "apac", "IN", "en"),
        NewsFeed("ndtv-top", "NDTV", "NDTV Top Stories", "ndtv.com", "https://feeds.feedburner.com/ndtvnews-top-stories", "top", "apac", "IN", "en"),
        NewsFeed("ndtv-world", "NDTV", "NDTV World", "ndtv.com", "https://feeds.feedburner.com/ndtvnews-world-news", "world", "apac", "IN", "en"),
        NewsFeed("ndtvprofit-business", "NDTV Profit", "NDTV Profit", "ndtv.com", "https://feeds.feedburner.com/ndtvprofit-latest", "business", "apac", "IN", "en"),
        NewsFeed("indianexpress-top", "The Indian Express", "Indian Express", "indianexpress.com", "https://indianexpress.com/section/india/feed/", "top", "apac", "IN", "en"),
        NewsFeed("indianexpress-world", "The Indian Express", "Indian Express World", "indianexpress.com", "https://indianexpress.com/section/world/feed/", "world", "apac", "IN", "en"),
        NewsFeed("indianexpress-tech", "The Indian Express", "Indian Express Tech", "indianexpress.com", "https://indianexpress.com/section/technology/feed/", "technology", "apac", "IN", "en"),
        NewsFeed("indianexpress-business", "The Indian Express", "Indian Express Business", "indianexpress.com", "https://indianexpress.com/section/business/feed/", "business", "apac", "IN", "en"),
        NewsFeed("hindustantimes-top", "Hindustan Times", "Hindustan Times India", "hindustantimes.com", "https://www.hindustantimes.com/feeds/rss/india-news/rssfeed.xml", "top", "apac", "IN", "en"),
        NewsFeed("hindustantimes-world", "Hindustan Times", "Hindustan Times World", "hindustantimes.com", "https://www.hindustantimes.com/feeds/rss/world-news/rssfeed.xml", "world", "apac", "IN", "en"),
        NewsFeed("hindustantimes-business", "Hindustan Times", "Hindustan Times Business", "hindustantimes.com", "https://www.hindustantimes.com/feeds/rss/business/rssfeed.xml", "business", "apac", "IN", "en"),
        NewsFeed("hindustantimes-sports", "Hindustan Times", "Hindustan Times Sports", "hindustantimes.com", "https://www.hindustantimes.com/feeds/rss/sports/rssfeed.xml", "sports", "apac", "IN", "en"),
        NewsFeed("scroll-top", "Scroll.in", "Scroll.in", "ndtv.com", "https://feeds.feedburner.com/ScrollinArticles.rss", "top", "apac", "IN", "en"),
        NewsFeed("dawn-top", "Dawn", "Dawn", "dawn.com", "https://www.dawn.com/feeds/home", "top", "apac", "PK", "en"),
        NewsFeed("dawn-world", "Dawn", "Dawn World", "dawn.com", "https://www.dawn.com/feeds/world", "world", "apac", "PK", "en"),
        NewsFeed("dawn-business", "Dawn", "Dawn Business", "dawn.com", "https://www.dawn.com/feeds/business", "business", "apac", "PK", "en"),
        NewsFeed("dawn-sports", "Dawn", "Dawn Sport", "dawn.com", "https://www.dawn.com/feeds/sport", "sports", "apac", "PK", "en"),
        NewsFeed("tribune-top", "The Express Tribune", "Express Tribune", "tribune.com.pk", "https://tribune.com.pk/feed/home", "top", "apac", "PK", "en"),
        NewsFeed("tribune-world", "The Express Tribune", "Express Tribune World", "tribune.com.pk", "https://tribune.com.pk/feed/world", "world", "apac", "PK", "en"),
        NewsFeed("tribune-tech", "The Express Tribune", "Express Tribune Tech", "tribune.com.pk", "https://tribune.com.pk/feed/technology", "technology", "apac", "PK", "en"),
        NewsFeed("tribune-business", "The Express Tribune", "Express Tribune Business", "tribune.com.pk", "https://tribune.com.pk/feed/business", "business", "apac", "PK", "en"),
        NewsFeed("geonews-top", "Geo News", "Geo News", "geo.tv", "https://www.geo.tv/rss/1/0", "top", "apac", "PK", "en"),
        NewsFeed("geonews-world", "Geo News", "Geo World", "geo.tv", "https://www.geo.tv/rss/1/2", "world", "apac", "PK", "en"),
        NewsFeed("thedailystar-top", "The Daily Star", "The Daily Star BD", "thedailystar.net", "https://www.thedailystar.net/frontpage/rss.xml", "top", "apac", "BD", "en"),
        NewsFeed("vnexpress-top", "VnExpress", "VnExpress Intl", "e.vnexpress.net", "https://e.vnexpress.net/rss/news.rss", "top", "apac", "VN", "en"),
        NewsFeed("vnexpress-world", "VnExpress", "VnExpress World", "vnexpress.net", "https://vnexpress.net/rss/the-gioi.rss", "world", "apac", "VN", "vi"),
        NewsFeed("vnexpress-tech", "VnExpress", "VnExpress Tech", "vnexpress.net", "https://vnexpress.net/rss/khoa-hoc-cong-nghe.rss", "technology", "apac", "VN", "vi"),
        NewsFeed("asiafas-world", "Asia Times", "Asia Times", "asiatimes.com", "https://asiatimes.com/feed/", "world", "apac", "HK", "en"),
        NewsFeed("nikkei-business", "Nikkei Asia", "Nikkei Asia", "asia.nikkei.com", "https://asia.nikkei.com/rss/feed/nar", "business", "apac", "JP", "en"),
        NewsFeed("thediplomat-world", "The Diplomat", "The Diplomat", "thediplomat.com", "https://thediplomat.com/feed/", "world", "apac", "US", "en"),
        NewsFeed("rnz-top", "RNZ", "RNZ News", "rnz.co.nz", "https://www.rnz.co.nz/rss/news", "top", "apac", "NZ", "en"),
        NewsFeed("rnz-world", "RNZ", "RNZ World", "rnz.co.nz", "https://www.rnz.co.nz/rss/world", "world", "apac", "NZ", "en"),
        NewsFeed("rnz-business", "RNZ", "RNZ Business", "rnz.co.nz", "https://www.rnz.co.nz/rss/business", "business", "apac", "NZ", "en"),
        NewsFeed("rnz-sports", "RNZ", "RNZ Sport", "rnz.co.nz", "https://www.rnz.co.nz/rss/sport", "sports", "apac", "NZ", "en"),
        NewsFeed("stuff-top", "Stuff", "Stuff", "stuff.co.nz", "https://www.stuff.co.nz/rss/", "top", "apac", "NZ", "en"),
        NewsFeed("smh-top", "The Sydney Morning Herald", "Sydney Morning Herald", "smh.com.au", "https://www.smh.com.au/rss/feed.xml", "top", "apac", "AU", "en"),
        NewsFeed("smh-world", "The Sydney Morning Herald", "SMH World", "smh.com.au", "https://www.smh.com.au/rss/world.xml", "world", "apac", "AU", "en"),
        NewsFeed("smh-tech", "The Sydney Morning Herald", "SMH Tech", "smh.com.au", "https://www.smh.com.au/rss/technology.xml", "technology", "apac", "AU", "en"),
        NewsFeed("smh-business", "The Sydney Morning Herald", "SMH Business", "smh.com.au", "https://www.smh.com.au/rss/business.xml", "business", "apac", "AU", "en"),
        NewsFeed("theage-top", "The Age", "The Age", "theage.com.au", "https://www.theage.com.au/rss/feed.xml", "top", "apac", "AU", "en"),
        NewsFeed("sbsnews-top", "SBS News", "SBS News", "sbs.com.au", "https://www.sbs.com.au/news/feed", "top", "apac", "AU", "en"),
        NewsFeed("crikey-world", "Crikey", "Crikey", "crikey.com.au", "https://www.crikey.com.au/feed/", "world", "apac", "AU", "en"),
        NewsFeed("apnews", "Associated Press", "AP News", "apnews.com", "https://apnews.com/index.rss", "top", "global", "US", "en", verified = false),
        NewsFeed("apnews-world", "Associated Press", "AP Top News", "apnews.com", "https://apnews.com/hub/ap-top-news.rss", "world", "global", "US", "en", verified = false),
        NewsFeed("elpais", "El Pais", "El Pais", "elpais.com", "https://feeds.elpais.com/mrss-s/portada", "top", "europe", "ES", "es", verified = false),
        NewsFeed("elpais-world", "El Pais", "El Pais Internacional", "elpais.com", "https://feeds.elpais.com/mrss-s/internacional", "world", "europe", "ES", "es", verified = false),
        NewsFeed("elpais-business", "El Pais", "El Pais Economia", "elpais.com", "https://feeds.elpais.com/mrss-s/economia", "business", "europe", "ES", "es", verified = false),
        NewsFeed("elpais-tech", "El Pais", "El Pais Tecnologia", "elpais.com", "https://feeds.elpais.com/mrss-s/tecnologia", "technology", "europe", "ES", "es", verified = false),
        NewsFeed("elpais-sports", "El Pais", "El Pais Deportes", "elpais.com", "https://feeds.elpais.com/mrss-s/deportes", "sports", "europe", "ES", "es", verified = false),
        NewsFeed("elpais-culture", "El Pais", "El Pais Cultura", "elpais.com", "https://feeds.elpais.com/mrss-s/cultura", "culture", "europe", "ES", "es", verified = false),
        NewsFeed("elpais-science", "El Pais", "El Pais Ciencia", "elpais.com", "https://feeds.elpais.com/mrss-s/ciencia", "science", "europe", "ES", "es", verified = false),
        NewsFeed("toi-israel", "The Times of Israel", "The Times of Israel", "timesofisrael.com", "https://www.timesofisrael.com/feed/", "top", "mena", "IL", "en", verified = false),
        NewsFeed("arabnews", "Arab News", "Arab News", "arabnews.com", "https://www.arabnews.com/rss.xml", "top", "mena", "SA", "en", verified = false),
        NewsFeed("arabnews-world", "Arab News", "Arab News Middle East", "arabnews.com", "https://www.arabnews.com/middle-east/rss.xml", "world", "mena", "SA", "en", verified = false),
        NewsFeed("arabnews-business", "Arab News", "Arab News Economy", "arabnews.com", "https://www.arabnews.com/economy/rss.xml", "business", "mena", "SA", "en", verified = false),
        NewsFeed("arabnews-sports", "Arab News", "Arab News Sport", "arabnews.com", "https://www.arabnews.com/sport/rss.xml", "sports", "mena", "SA", "en", verified = false),
        NewsFeed("news24", "News24", "News24 Top Stories", "news24.com", "https://feeds.news24.com/articles/news24/TopStories/rss", "top", "africa", "ZA", "en", verified = false),
        NewsFeed("news24-world", "News24", "News24 World", "news24.com", "https://feeds.news24.com/articles/news24/World/rss", "world", "africa", "ZA", "en", verified = false),
        NewsFeed("news24-sa", "News24", "News24 South Africa", "news24.com", "https://feeds.news24.com/articles/news24/SouthAfrica/rss", "world", "africa", "ZA", "en", verified = false),
        NewsFeed("nature", "Nature", "Nature", "nature.com", "https://www.nature.com/nature.rss", "science", "europe", "GB", "en", verified = false),
        NewsFeed("nature-news", "Nature", "Nature News", "nature.com", "https://www.nature.com/nature/articles?type=news&format=rss", "science", "europe", "GB", "en", verified = false),
        NewsFeed("pbs", "PBS NewsHour", "PBS NewsHour", "pbs.org", "https://www.pbs.org/newshour/feeds/rss/headlines", "top", "americas", "US", "en", verified = false),
        NewsFeed("pbs-world", "PBS NewsHour", "PBS NewsHour World", "pbs.org", "https://www.pbs.org/newshour/feeds/rss/world", "world", "americas", "US", "en", verified = false),
        NewsFeed("pbs-politics", "PBS NewsHour", "PBS NewsHour Politics", "pbs.org", "https://www.pbs.org/newshour/feeds/rss/politics", "world", "americas", "US", "en", verified = false),
        NewsFeed("pbs-economy", "PBS NewsHour", "PBS NewsHour Economy", "pbs.org", "https://www.pbs.org/newshour/feeds/rss/economy", "business", "americas", "US", "en", verified = false),
        NewsFeed("pbs-science", "PBS NewsHour", "PBS NewsHour Science", "pbs.org", "https://www.pbs.org/newshour/feeds/rss/science", "science", "americas", "US", "en", verified = false),
        NewsFeed("pbs-health", "PBS NewsHour", "PBS NewsHour Health", "pbs.org", "https://www.pbs.org/newshour/feeds/rss/health", "health", "americas", "US", "en", verified = false),
        NewsFeed("espn", "ESPN", "ESPN", "espn.com", "https://www.espn.com/espn/rss/news", "sports", "americas", "US", "en", verified = false),
        NewsFeed("espn-nfl", "ESPN", "ESPN NFL", "espn.com", "https://www.espn.com/espn/rss/nfl/news", "sports", "americas", "US", "en", verified = false),
        NewsFeed("espn-nba", "ESPN", "ESPN NBA", "espn.com", "https://www.espn.com/espn/rss/nba/news", "sports", "americas", "US", "en", verified = false),
        NewsFeed("espn-mlb", "ESPN", "ESPN MLB", "espn.com", "https://www.espn.com/espn/rss/mlb/news", "sports", "americas", "US", "en", verified = false),
        NewsFeed("espn-soccer", "ESPN", "ESPN Soccer", "espn.com", "https://www.espn.com/espn/rss/soccer/news", "sports", "americas", "US", "en", verified = false),
        NewsFeed("faz", "FAZ", "FAZ", "faz.net", "https://www.faz.net/rss/aktuell/", "top", "europe", "DE", "de", verified = false),
        NewsFeed("faz-politik", "FAZ", "FAZ Politik", "faz.net", "https://www.faz.net/rss/aktuell/politik/", "world", "europe", "DE", "de", verified = false),
        NewsFeed("faz-wirtschaft", "FAZ", "FAZ Wirtschaft", "faz.net", "https://www.faz.net/rss/aktuell/wirtschaft/", "business", "europe", "DE", "de", verified = false),
        NewsFeed("faz-sport", "FAZ", "FAZ Sport", "faz.net", "https://www.faz.net/rss/aktuell/sport/", "sports", "europe", "DE", "de", verified = false),
        NewsFeed("faz-feuilleton", "FAZ", "FAZ Feuilleton", "faz.net", "https://www.faz.net/rss/aktuell/feuilleton/", "culture", "europe", "DE", "de", verified = false),
        NewsFeed("faz-wissen", "FAZ", "FAZ Wissen", "faz.net", "https://www.faz.net/rss/aktuell/wissen/", "science", "europe", "DE", "de", verified = false),
        NewsFeed("cbs-business", "CBS News", "CBS MoneyWatch", "cbsnews.com", "https://www.cbsnews.com/latest/rss/business", "business", "americas", "US", "en", verified = false),
        NewsFeed("cbs-sports", "CBS News", "CBS Sports News", "cbsnews.com", "https://www.cbsnews.com/latest/rss/sports", "sports", "americas", "US", "en", verified = false),
        NewsFeed("cbs-ent", "CBS News", "CBS Entertainment", "cbsnews.com", "https://www.cbsnews.com/latest/rss/entertainment", "culture", "americas", "US", "en", verified = false),
        NewsFeed("alarabiya", "Al Arabiya", "Al Arabiya English", "english.alarabiya.net", "https://english.alarabiya.net/tools/rss", "top", "mena", "AE", "en", verified = false),
        NewsFeed("reliefweb", "ReliefWeb", "ReliefWeb", "reliefweb.int", "https://reliefweb.int/updates/rss.xml", "world", "global", "", "en", verified = false),
        NewsFeed("olympics", "Olympics.com", "Olympics.com", "olympics.com", "https://olympics.com/en/news/rss", "sports", "global", "", "en", verified = false),
        NewsFeed("venturebeat", "VentureBeat", "VentureBeat", "venturebeat.com", "https://venturebeat.com/feed/", "technology", "americas", "US", "en", verified = false),
        NewsFeed("venturebeat-ai", "VentureBeat", "VentureBeat AI", "venturebeat.com", "https://venturebeat.com/category/ai/feed/", "technology", "americas", "US", "en", verified = false),
        NewsFeed("politicoeu", "Politico Europe", "Politico Europe", "politico.eu", "https://www.politico.eu/feed/", "world", "europe", "BE", "en", verified = false),
        NewsFeed("chicagotribune", "Chicago Tribune", "Chicago Tribune", "chicagotribune.com", "https://www.chicagotribune.com/feed/", "top", "americas", "US", "en", verified = false),
    )

    val FEED_IDS: List<String> = FEEDS.map { it.id }
    val PUBLISHERS: List<String> = FEEDS.map { it.publisher }.distinct()
    val VERIFIED_FEEDS: List<NewsFeed> = FEEDS.filter { it.verified }

    private fun normKey(s: String): String = s.lowercase(Locale.ROOT).removePrefix("the ").filter { it.isLetterOrDigit() }

    private val publisherDomain: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        for (f in FEEDS) {
            val k = normKey(f.publisher)
            if (k.isNotEmpty() && k !in m) m[k] = f.domain
        }
        m
    }

    private val nameDomain: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        for (f in FEEDS) {
            val k = normKey(f.name)
            if (k.isNotEmpty() && k !in m) m[k] = f.domain
            val k2 = normKey(f.name.removePrefix(f.publisher))
            if (k2.length >= 3 && k2 !in m) m[k2] = f.domain
        }
        m
    }

    private val domainPublisher: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        for (f in FEEDS) {
            if (f.domain.isNotEmpty() && f.domain !in m) m[f.domain] = f.publisher
        }
        m
    }

    /**
     * Resolves a publisher display name (as Google News writes it in `<source>`, e.g. "BBC",
     * "The New York Times", "Reuters", "NDTV Profit") back to a favicon domain. Returns "" when
     * the name is not in the catalog.
     */
    fun domainForPublisher(source: String?): String {
        val raw = (source ?: "").trim()
        if (raw.isEmpty()) return ""
        val k = normKey(raw)
        if (k.isEmpty()) return ""
        publisherDomain[k]?.let { return it }
        nameDomain[k]?.let { return it }
        // "BBC Sport" → try the leading publisher token(s)
        val first = raw.split(" ").firstOrNull() ?: raw
        publisherDomain[normKey(first)]?.let { return it }
        return ""
    }

    /** Resolves a bare host ("bbc.com", "www.cnn.com", "news.sky.com") to a catalog publisher name. */
    fun publisherForDomain(host: String?): String {
        val h = (host ?: "").trim().lowercase(Locale.ROOT)
            .removePrefix("https://").removePrefix("http://").removePrefix("www.")
            .substringBefore("/")
        if (h.isEmpty()) return ""
        domainPublisher[h]?.let { return it }
        val parts = h.split(".")
        if (parts.size > 2) domainPublisher[parts.takeLast(2).joinToString(".")]?.let { return it }
        return ""
    }

    fun feedByUrl(url: String?): NewsFeed? = FEEDS.firstOrNull { it.url == (url ?: "").trim() }

    // ---- catalog queries ----

    fun feedsIn(region: String = NewsRegions.GLOBAL): List<NewsFeed> {
        val r = NewsRegions.normalize(region)
        return if (r == NewsRegions.GLOBAL) FEEDS else FEEDS.filter { it.region == r }
    }

    /**
     * Catalog feeds for a region + category. For GLOBAL every region is included; for a specific
     * region the global feeds (UN News, Hacker News, WHO, …) stay in the mix when their category
     * matches.
     */
    fun feedsFor(region: String, category: String): List<NewsFeed> {
        val r = NewsRegions.normalize(region)
        val c = NewsCategories.normalize(category)
        return FEEDS.filter { f -> f.category == c && (r == NewsRegions.GLOBAL || f.region == r || f.region == NewsRegions.GLOBAL) }
    }

    /** Feeds of one country (primary edition country first, then any other feed of that country). */
    fun feedsForCountry(country: String, category: String = NewsCategories.TOP, region: String = NewsRegions.GLOBAL): List<NewsFeed> {
        val cc = country.trim().uppercase(Locale.ROOT)
        if (cc.isEmpty()) return emptyList()
        val c = NewsCategories.normalize(category)
        return FEEDS.filter { it.country == cc && (c == NewsCategories.TOP || it.category == c) && (region == NewsRegions.GLOBAL || it.region == region) }
    }

    fun feedsForPublisher(publisher: String): List<NewsFeed> {
        val p = publisher.trim()
        if (p.isEmpty()) return emptyList()
        val k = normKey(p)
        return FEEDS.filter { it.publisher.equals(p, ignoreCase = true) || normKey(it.publisher) == k }
    }

    fun publishersIn(region: String = NewsRegions.GLOBAL): List<String> = feedsIn(region).map { it.publisher }.distinct()

    fun publishersForCategory(category: String, region: String = NewsRegions.GLOBAL): List<String> =
        feedsFor(region, category).map { it.publisher }.distinct()

    fun catalogCount(region: String = NewsRegions.GLOBAL, category: String = ""): Int =
        if (category.isBlank()) feedsIn(region).size else feedsFor(region, category).size

    fun publisherCount(region: String = NewsRegions.GLOBAL): Int = publishersIn(region).size

    /** Distinct regions that actually have feeds in a category (used by tests and the Sources sheet). */
    fun regionsWithFeeds(category: String = NewsCategories.TOP): List<String> =
        NewsRegions.IDS.filter { r -> r != NewsRegions.GLOBAL && FEEDS.any { it.region == r && it.category == NewsCategories.normalize(category) } }

    // ------------------------------------------------------------------------
    // URL builders — Google News (edition aware), GDELT, Bing, Yahoo, Spaceflight, HN
    // ------------------------------------------------------------------------

    fun enc(s: String): String = try {
        URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    } catch (_: Exception) {
        s.replace(" ", "%20")
    }

    /** Trims, collapses whitespace, strips control characters and caps a query to 120 chars. */
    fun sanitizeQuery(raw: String?): String =
        (raw ?: "").replace(Regex("""[\u0000-\u001F\u007F]+"""), " ").replace(Regex("""\s+"""), " ").trim().take(120)

    private val TOPIC_MAP: Map<String, String> = mapOf(
        NewsCategories.WORLD to "WORLD",
        NewsCategories.TECHNOLOGY to "TECHNOLOGY",
        NewsCategories.BUSINESS to "BUSINESS",
        NewsCategories.SCIENCE to "SCIENCE",
        NewsCategories.SPORTS to "SPORTS",
        NewsCategories.HEALTH to "HEALTH",
        NewsCategories.CULTURE to "ENTERTAINMENT"
    )

    /** Google News topic slug for a Solar category (null for Top — use the edition's top feed). */
    fun googleTopicFor(category: String?): String? = TOPIC_MAP[NewsCategories.normalize(category)]

    fun googleTopUrl(edition: CountryEdition = DEFAULT_EDITION): String =
        "$GOOGLE_NEWS_BASE?hl=${edition.hl}&gl=${edition.gl}&ceid=${edition.ceid}"

    fun googleTopicUrl(edition: CountryEdition = DEFAULT_EDITION, category: String? = NewsCategories.TOP): String {
        val topic = googleTopicFor(category)
        return if (topic == null) googleTopUrl(edition)
        else "$GOOGLE_NEWS_TOPIC_BASE$topic?hl=${edition.hl}&gl=${edition.gl}&ceid=${edition.ceid}"
    }

    fun googleSearchUrl(query: String, edition: CountryEdition = DEFAULT_EDITION): String =
        "$GOOGLE_NEWS_SEARCH_BASE?q=${enc(sanitizeQuery(query))}&hl=${edition.hl}&gl=${edition.gl}&ceid=${edition.ceid}"

    fun yahooNewsUrl(): String = "https://news.yahoo.com/rss/"

    fun yahooSportsUrl(): String = "https://sports.yahoo.com/rss/"

    fun bingNewsUrl(query: String): String =
        "$BING_NEWS_BASE?q=${enc(sanitizeQuery(query))}&format=rss"

    fun gdeltUrl(query: String, maxRecords: Int = 75): String =
        "$GDELT_BASE?query=${enc(sanitizeQuery(query))}&mode=ArtList&format=json&maxrecords=${maxRecords.coerceIn(10, 250)}&sort=datedesc"

    fun spaceflightUrl(limit: Int = 30): String =
        "${SPACEFLIGHT_BASE}?limit=${limit.coerceIn(1, 100)}"

    fun hnAlgoliaUrl(hits: Int = 30): String =
        "$HN_ALGOLIA_BASE?tags=front_page&hitsPerPage=${hits.coerceIn(1, 100)}"

    /** Search phrase for a Solar category in the global English edition. */
    fun categoryKeyword(category: String?): String = when (NewsCategories.normalize(category)) {
        NewsCategories.WORLD -> "world news"
        NewsCategories.TECHNOLOGY -> "technology"
        NewsCategories.BUSINESS -> "business news"
        NewsCategories.SCIENCE -> "science"
        NewsCategories.SPORTS -> "sports"
        NewsCategories.HEALTH -> "health"
        NewsCategories.CULTURE -> "entertainment"
        else -> "top stories"
    }

    // ------------------------------------------------------------------------
    // Local catalog matching for worldwide search (publisher, show name, category, country)
    // ------------------------------------------------------------------------

    /**
     * Finds catalog feeds matching a free-form query locally: publisher name ("BBC", "The Verge"),
     * feed name ("BBC Science"), domain ("bbc.com") or category keyword ("technology"). Returns at
     * most [limit] feeds, top-category feeds first — so searching a publisher name pulls their
     * live feeds directly, even when Google News is unreachable.
     */
    fun matchFeeds(query: String?, limit: Int = 6): List<NewsFeed> {
        val q = sanitizeQuery(query).lowercase(Locale.ROOT)
        if (q.length < 2) return emptyList()
        val tokens = q.split(" ").filter { it.length >= 2 }
        val scored = ArrayList<Pair<Int, NewsFeed>>()
        for (f in FEEDS) {
            var score = 0
            val pub = f.publisher.lowercase(Locale.ROOT)
            val name = f.name.lowercase(Locale.ROOT)
            val dom = f.domain.lowercase(Locale.ROOT)
            if (pub == q || name == q || dom == q) score += 100
            if (q.length >= 3 && (pub.contains(q) || name.contains(q) || dom.contains(q))) score += 40
            for (t in tokens) {
                if (t.length < 3) continue
                if (pub.contains(t)) score += 14
                if (name.contains(t)) score += 10
                if (dom.contains(t)) score += 8
            }
            // category keyword match ("technology", "sports", "science news")
            if (q.contains(categoryKeyword(f.category)) || q.contains(f.category)) {
                score += if (f.category == NewsCategories.TOP) 0 else 12
            }
            if (score <= 0) continue
            val boost = when (f.category) {
                NewsCategories.TOP -> 12
                NewsCategories.WORLD -> 6
                else -> 2
            }
            scored.add((score + boost) to f)
        }
        if (scored.isEmpty()) return emptyList()
        return scored.sortedWith(compareByDescending<Pair<Int, NewsFeed>> { it.first }.thenBy { it.second.id })
            .map { it.second }.distinctBy { it.publisher }.take(limit)
    }

    /** Distinct categories the catalog can serve for a region, in chip order. */
    fun categoriesFor(region: String = NewsRegions.GLOBAL): List<String> =
        NewsCategories.IDS.filter { c -> feedsFor(region, c).isNotEmpty() || c == NewsCategories.TOP }

    /** One-line honest catalog summary, e.g. "525 feeds · 311 publishers · 79 editions". */
    fun summary(): String = "${FEEDS.size} feeds · ${PUBLISHERS.size} publishers · ${EDITIONS.size} editions"
}
