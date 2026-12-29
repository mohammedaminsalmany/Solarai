package app.darlex.workspace

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Locale

/**
 * Solar 3.1.0 — one source behind an AI answer. Shown in the compact "Sources · N" card under
 * the answer and in the Sources bottom sheet; tapping a row opens it inside Solar's Internal
 * In-App Browser.
 */
data class MessageSource(
    val title: String = "",
    val url: String = "",
    val domain: String = "",
    val snippet: String = ""
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("title", title)
            o.put("url", url)
            if (domain.isNotBlank()) o.put("domain", domain)
            if (snippet.isNotBlank()) o.put("snippet", snippet)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject?): MessageSource? {
            if (o == null) return null
            val url = o.optString("url", "").trim()
            if (!SourcesExtractor.isHttpUrl(url)) return null
            val domain = o.optString("domain", "").trim().lowercase(Locale.ROOT)
                .ifBlank { SourcesExtractor.domainOf(url) }
            return MessageSource(
                title = o.optString("title", "").trim().take(160).ifBlank { SourcesExtractor.titleFromUrl(url) },
                url = url,
                domain = domain,
                snippet = o.optString("snippet", "").trim().take(280)
            )
        }
    }
}

/**
 * Solar 3.1.0 — pure-Kotlin Sources engine (zero Android imports, fully JVM unit-testable).
 *
 * [extractAndClean] takes the raw AI reply text plus the structured web-search / page-reader
 * metadata and returns:
 *  - [Extracted.cleanText] — the readable answer with every inline citation bracket (`[1]`,
 *    `[2]`, `[source]`), trailing "Sources:" block, markdown link target and raw URL dump removed;
 *  - [Extracted.sources] — the unique, ordered list of [MessageSource] items gathered from the
 *    attached metadata, markdown links, numbered footnotes, "Sources:" sections and bare URLs.
 */
object SourcesExtractor {
    const val MAX_SOURCES = 12
    const val SNIPPET_MAX = 170
    const val TITLE_MAX = 140

    data class Extracted(val cleanText: String, val sources: List<MessageSource>)

    private val MD_LINK_RE = Regex("""!?\[([^\]\n]*)\]\(\s*(https?://[^\s)]+)\s*\)""")
    private val REF_LINE_RE = Regex("""(?m)^[ \t]*\[([^\]]{1,24})\][ \t]*:?[ \t]*(https?://\S+)[ \t]*$""")
    private val HEADER_RE = Regex(
        """(?im)^[ \t]*(?:#{1,6}[ \t]*)?(?:\*\*)?(sources?|references?|citations?|source list)(?:\*\*)?[ \t]*:?(?:\*\*)?[ \t]*$"""
    )
    private val INLINE_CITE_RE = Regex(
        """[ \t]*\[\s*(?:\d{1,2}|source(?:\s*\d+)?|sources(?:\s*\d+)?|citation(?:\s*\d+)?|citations(?:\s*\d+)?|src)\s*\]""",
        RegexOption.IGNORE_CASE
    )
    private val PAREN_SOURCE_RE = Regex(
        """[ \t]*[\(\[](?:\s*(?:source|sources|via)\s*[:\-]\s*)?(https?://[^\s)\]]+)\s*[\)\]]""",
        RegexOption.IGNORE_CASE
    )
    private val BARE_URL_RE = Regex("""<?(https?://[^\s<>"'`)\]}]+[^\s<>"'`)\]}\.,;:!?])>?""")
    private val EMPTY_BRACKETS_RE = Regex("""\(\s*\)|\[\s*\]|\{\s*\}""")
    private val TRAILING_PUNCT_RE = Regex("""[ \t]+([.,;:!?])""")
    private val MULTI_SPACE_RE = Regex("""(?<=\S)[ \t]{2,}""")
    private val MULTI_BLANK_RE = Regex("""\n{3,}""")

    fun isHttpUrl(url: String): Boolean {
        val u = url.trim()
        if (!u.startsWith("http://", ignoreCase = true) && !u.startsWith("https://", ignoreCase = true)) return false
        return domainOf(u).contains(".")
    }

    /** Clean host for a URL ("www." stripped, lowercase). Falls back to a regex host. */
    fun domainOf(url: String): String {
        val u = url.trim()
        try {
            val host = URI(u).host
            if (!host.isNullOrBlank()) return host.lowercase(Locale.ROOT).removePrefix("www.")
        } catch (_: Exception) {}
        val m = Regex("""^https?://([^/:?#]+)""", RegexOption.IGNORE_CASE).find(u)
        return (m?.groupValues?.getOrNull(1) ?: "").lowercase(Locale.ROOT).removePrefix("www.")
    }

    /** Readable fallback title from a URL (last path segment, or the domain). */
    fun titleFromUrl(url: String): String {
        val domain = domainOf(url)
        val path = try { URI(url.trim()).path ?: "" } catch (_: Exception) { "" }
        val last = path.trim('/').substringAfterLast('/').substringBeforeLast('.')
        val readable = last.replace('-', ' ').replace('_', ' ').trim()
        if (readable.isEmpty() || readable.all { it.isDigit() }) return domain
        return readable.take(TITLE_MAX).replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
    }

    /** Canonical key for de-duplicating sources: host (no www.) + path; scheme, query, fragment and trailing slash ignored. */
    fun dedupeKey(url: String): String {
        val u = url.trim().substringBefore('#').substringBefore('?')
        val host = domainOf(u)
        val path = try { URI(u).path ?: "" } catch (_: Exception) { "" }
        return "https://" + host + path.trimEnd('/').lowercase(Locale.ROOT)
    }

    private fun normalizeSource(title: String, url: String, snippet: String = ""): MessageSource? {
        val u = url.trim().trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '>')
        if (!isHttpUrl(u)) return null
        val domain = domainOf(u)
        val t = title.trim().trim('-', '\u2014', '\u2013', ':', '\u00b7', '\u2022', '*', ' ').take(TITLE_MAX)
            .ifBlank { titleFromUrl(u) }
        val sn = snippet.replace(Regex("""\s+"""), " ").trim().take(SNIPPET_MAX)
        return MessageSource(title = t, url = u, domain = domain, snippet = sn)
    }

    private class Collector {
        val list = ArrayList<MessageSource>()
        private val keys = HashSet<String>()

        fun add(title: String, url: String, snippet: String = "") {
            if (list.size >= MAX_SOURCES) return
            val src = normalizeSource(title, url, snippet) ?: return
            if (keys.add(dedupeKey(src.url))) list.add(src)
        }
    }

    /** Extracts and cleans the answer text. [attachedSources] come from web search metadata. */
    fun extractAndClean(rawText: String, attachedSources: List<MessageSource> = emptyList()): Extracted {
        val col = Collector()
        for (s in attachedSources) col.add(s.title, s.url, s.snippet)
        var text = (rawText ?: "").replace("\r\n", "\n").replace('\r', '\n')

        // 1) Trailing "Sources:" / "References:" / "Citations:" section → capture + cut it.
        val headers = HEADER_RE.findAll(text).toList()
        val lastHeader = headers.lastOrNull { m ->
            // Only treat as a sources block when the tail actually holds at least one URL.
            Regex("""https?://""", RegexOption.IGNORE_CASE).containsMatchIn(text.substring(m.range.last + 1))
        }
        if (lastHeader != null) {
            val tail = text.substring(lastHeader.range.last + 1)
            for (line in tail.split('\n')) {
                val raw = line.trim()
                if (raw.isEmpty()) continue
                val um = BARE_URL_RE.find(raw) ?: continue
                val url = um.groupValues[1]
                val before = raw.substring(0, um.range.first)
                    .replace(Regex("""^\s*(?:[-*\u2022]|\d+[.)]|\[\d{1,2}])\s*"""), "")
                    .trim().trim('-', '\u2014', '\u2013', ':', '\u00b7', '\u2022', '*', ' ')
                col.add(before.ifBlank { titleFromUrl(url) }, url)
            }
            text = text.substring(0, lastHeader.range.first)
        }

        // 2) Reference-style footnotes on their own line: "[1]: https://..." (URL only).
        for (m in REF_LINE_RE.findAll(text).toList()) col.add("", m.groupValues[2])
        text = REF_LINE_RE.replace(text, "")

        // 3) Inline markdown links: [Label](https://...) → keep the readable label, capture the URL.
        text = MD_LINK_RE.replace(text) { m ->
            val label = m.groupValues[1].trim()
            val url = m.groupValues[2].trim()
            col.add(label.ifBlank { titleFromUrl(url) }, url)
            val keep = label.isNotEmpty() && !label.matches(Regex("""\d{1,3}""")) && !isHttpUrl(label) &&
                !label.lowercase(Locale.ROOT).matches(Regex("""(sources?|links?|here|link)"""))
            if (keep) label else ""
        }

        // 4) "(Source: https://...)" / "(https://...)" / "[https://...]" wrappers → capture + remove.
        text = PAREN_SOURCE_RE.replace(text) { m ->
            col.add("", m.groupValues[1])
            ""
        }

        // 5) Any remaining bare URL → capture + remove from the displayed answer.
        text = BARE_URL_RE.replace(text) { m ->
            col.add("", m.groupValues[1])
            ""
        }

        // 6) Inline citation brackets: [1], [2], [source], [citation 3] ...
        text = INLINE_CITE_RE.replace(text, "")

        // 7) Tidy up leftover whitespace / empty brackets / stray punctuation.
        text = EMPTY_BRACKETS_RE.replace(text, "")
        text = text.split('\n').joinToString("\n") { line ->
            MULTI_SPACE_RE.replace(TRAILING_PUNCT_RE.replace(line.replace(Regex("""[ \t]+$"""), ""), "$1"), " ")
        }
        text = MULTI_BLANK_RE.replace(text, "\n\n")
        // Remove lines that became empty list markers like "- " or "1. " after cleaning.
        text = text.lines().filterNot { it.trim().matches(Regex("""(?:[-*\u2022]|\d+[.)])""")) }.joinToString("\n")
        text = text.trim()

        return Extracted(cleanText = text, sources = col.list)
    }

    // ---- JSON helpers (persisted on DarlexMessage.sources) ----

    fun listToJson(list: List<MessageSource>): JSONArray {
        val a = JSONArray()
        for (s in list) if (isHttpUrl(s.url)) a.put(s.toJson())
        return a
    }

    fun listFromJson(a: JSONArray?): List<MessageSource> {
        if (a == null) return emptyList()
        val out = ArrayList<MessageSource>()
        val seen = HashSet<String>()
        for (i in 0 until a.length()) {
            val s = MessageSource.fromJson(a.optJSONObject(i)) ?: continue
            if (seen.add(dedupeKey(s.url))) out.add(s)
        }
        return out
    }
}
