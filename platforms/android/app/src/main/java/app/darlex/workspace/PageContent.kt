package app.darlex.workspace

/**
 * v2.6.3 — one page opened and read by the background browser page-reader system.
 * Pure JVM data (no Android imports) so unit tests and the JVM search pipeline can use it.
 *
 * @param url final URL that was read (after redirects)
 * @param title page title (og:title / <title>)
 * @param publishedDate normalized publication date when found ("" otherwise)
 * @param text readable article text (scripts, nav, ads and cookie banners removed)
 * @param source which reading tier produced it: "http", "webview", "reader", "wikipedia", "serp"
 * @param links anchors discovered on the page (used when a search-engine result page is rendered)
 * @param serp structured SERP data when the invisible WebView rendered a search page
 * @param requestedUrl v3.2.2 — the exact URL the user pasted (before redirects); used to tell
 *        which pasted links were read and which could not be read
 */
data class PageContent(
    val url: String,
    val title: String = "",
    val publishedDate: String = "",
    val text: String = "",
    val source: String = "http",
    val links: List<PageLink> = emptyList(),
    // v3.2.0 — structured SERP data when the invisible WebView rendered a Google or Yahoo
    // result page: organic results, the featured answer / knowledge panel text and top stories.
    val serp: SearchSerpEngine.SerpExtraction? = null,
    // v3.2.2 — pasted URL as the user typed it (kept even after redirects).
    val requestedUrl: String = ""
)

/** One anchor found on a page (title + absolute http/https URL). */
data class PageLink(
    val title: String,
    val url: String
)
