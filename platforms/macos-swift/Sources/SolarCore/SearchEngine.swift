// Solar for macOS 6.0.0 — Advanced multi-engine search used right inside Chat: fans out in parallel
// across DuckDuckGo HTML, Bing RSS, Google News RSS, Wikipedia API and Hacker News Algolia, then
// deduplicates and ranks the merged results.
// Parity with Solar for Windows 6.0.0 SearchEngine.cs.
import Foundation

public final class SearchEngine: @unchecked Sendable {
    public static let engineNames = ["DuckDuckGo", "Bing", "Google News", "Wikipedia", "Hacker News"]

    private let session: URLSession

    public init() {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 9
        config.timeoutIntervalForResource = 18
        config.httpAdditionalHeaders = [
            "User-Agent": "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Solar-Desktop/6.0",
            "Accept-Language": "en-US,en;q=0.9",
        ]
        self.session = URLSession(configuration: config)
    }

    public static func duckDuckGoUrl(_ query: String) -> String {
        "https://html.duckduckgo.com/html/?q=\(query.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? query)"
    }

    public static func bingRssUrl(_ query: String) -> String {
        "https://www.bing.com/search?format=rss&count=10&q=\(query.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? query)"
    }

    public static func googleNewsRssUrl(_ query: String) -> String {
        "https://news.google.com/rss/search?hl=en-US&gl=US&ceid=US:en&q=\(query.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? query)"
    }

    public static func wikipediaApiUrl(_ query: String) -> String {
        "https://en.wikipedia.org/w/api.php?action=query&list=search&srlimit=5&format=json&origin=*&srsearch=\(query.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? query)"
    }

    public static func hackerNewsApiUrl(_ query: String) -> String {
        "https://hn.algolia.com/api/v1/search?tags=story&hitsPerPage=6&query=\(query.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? query)"
    }

    private func run(_ urlString: String, parse: @escaping @Sendable (String) -> [SearchResultItem]) async -> [SearchResultItem] {
        guard let url = URL(string: urlString) else { return [] }
        var request = URLRequest(url: url)
        request.timeoutInterval = 9
        do {
            let (data, response) = try await session.data(for: request)
            guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else { return [] }
            let text = String(data: data, encoding: .utf8) ?? String(data: data, encoding: .isoLatin1) ?? ""
            return parse(text)
        } catch {
            return []
        }
    }

    private static func engineWeight(_ name: String) -> Double {
        switch name {
        case "Wikipedia": return 1.35
        case "DuckDuckGo": return 1.25
        case "Bing": return 1.15
        case "Google News": return 1.05
        case "Hacker News": return 0.9
        default: return 0.8
        }
    }

    /// Fans out to every engine in parallel and returns a merged, deduplicated, ranked list.
    public func search(_ query: String, max: Int = 8) async -> SearchReport {
        let started = Date()
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        var report = SearchReport()
        report.query = q
        report.enginesTried = SearchEngine.engineNames
        if q.isEmpty { return report }

        async let ddg = run(SearchEngine.duckDuckGoUrl(q)) { SearchEngine.parseDuckDuckGoHtml($0) }
        async let bing = run(SearchEngine.bingRssUrl(q)) { SearchEngine.parseBingRss($0) }
        async let gnews = run(SearchEngine.googleNewsRssUrl(q)) { SearchEngine.parseGoogleNewsRss($0) }
        async let wiki = run(SearchEngine.wikipediaApiUrl(q)) { SearchEngine.parseWikipediaJson($0) }
        async let hn = run(SearchEngine.hackerNewsApiUrl(q)) { SearchEngine.parseHackerNewsJson($0) }

        let results: [(name: String, items: [SearchResultItem])] = [
            ("DuckDuckGo", await ddg),
            ("Bing", await bing),
            ("Google News", await gnews),
            ("Wikipedia", await wiki),
            ("Hacker News", await hn),
        ]

        var merged: [SearchResultItem] = []
        for r in results {
            if !r.items.isEmpty { report.enginesOk.append(r.name) }
            for (idx, var item) in r.items.enumerated() {
                item.engines.append(r.name)
                item.score = SearchEngine.engineWeight(r.name) + max(0, 0.5 - Double(idx) * 0.05)
                merged.append(item)
            }
        }
        report.items = SearchEngine.dedupeAndRank(merged, query: q, max: max)
        report.live = !report.enginesOk.isEmpty && !report.items.isEmpty
        report.elapsedMs = Int64(Date().timeIntervalSince(started) * 1000)
        return report
    }

    public static func shouldAutoSearch(_ prompt: String) -> Bool {
        SearchBrain.shouldRunWebSearch(prompt)
    }

    public static func shouldAutoSearch(_ prompt: String, history: [ChatMessage]?) -> Bool {
        SearchBrain.shouldRunWebSearch(prompt, history: history)
    }

    public static func buildSearchQuery(_ prompt: String, history: [ChatMessage]? = nil) -> String {
        SearchBrain.buildSearchQuery(prompt, history: history)
    }

    public static func buildGroundedContext(_ query: String, report: SearchReport, max: Int = 6) -> String {
        SearchBrain.formatWebSearchContext(query, report: report, max: max)
    }

    /* ------------------------------------------------------------------ parsers */

    private static let anyTagRx = RegexBox("<[^>]+>")
    private static let wsRx = RegexBox("\\s+")

    public static func clean(_ s: String?) -> String {
        guard let s = s, !s.isEmpty else { return "" }
        let t = anyTagRx.replace(s, with: " ")
        return wsRx.replace(HtmlEntities.decode(t), with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public static func unwrapDuckDuckGo(_ href: String) -> String {
        guard !href.trimmingCharacters(in: .whitespaces).isEmpty else { return "" }
        var h = HtmlEntities.decode(href.trimmingCharacters(in: .whitespacesAndNewlines))
        if h.hasPrefix("//") { h = "https:" + h }
        if let range = h.range(of: "uddg=", options: .caseInsensitive) {
            var rest = String(h[range.upperBound...])
            if let amp = rest.firstIndex(of: "&") { rest = String(rest[..<amp]) }
            return rest.removingPercentEncoding ?? rest
        }
        return h
    }

    public static func parseDuckDuckGoHtml(_ html: String) -> [SearchResultItem] {
        var list: [SearchResultItem] = []
        if html.isEmpty { return list }
        let anchorA = RegexBox("<a[^>]*class=\"[^\"]*result__a[^\"]*\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", [.caseInsensitive, .dotMatchesLineSeparators])
        let anchorB = RegexBox("<a[^>]*href=\"([^\"]*uddg=[^\"]+)\"[^>]*class=\"[^\"]*result__a[^\"]*\"[^>]*>(.*?)</a>", [.caseInsensitive, .dotMatchesLineSeparators])
        var anchors = anchorA.allMatches(html)
        var usedRx = anchorA
        if anchors.isEmpty {
            anchors = anchorB.allMatches(html)
            usedRx = anchorB
        }
        let snippetRx = RegexBox("class=\"[^\"]*(?:result__snippet|result__body)[^\"]*\"[^>]*>(.*?)</(?:a|div|span)>", [.caseInsensitive, .dotMatchesLineSeparators])
        let snippets = snippetRx.allMatches(html)
        for (i, m) in anchors.enumerated() where i < 10 {
            let url = unwrapDuckDuckGo(usedRx.group(m, 1, in: html))
            if !isHttp(url) { continue }
            var item = SearchResultItem(title: clean(usedRx.group(m, 2, in: html)), url: url)
            if i < snippets.count { item.snippet = clean(snippetRx.group(snippets[i], 1, in: html)) }
            fillDomain(&item, url: url)
            if !item.title.isEmpty { list.append(item) }
        }
        return list
    }

    public static func parseBingRss(_ xml: String) -> [SearchResultItem] {
        var list: [SearchResultItem] = []
        for it in parseRssItems(xml) {
            if !isHttp(it.link) { continue }
            var item = SearchResultItem(title: it.title, url: it.link, snippet: it.desc, publisher: it.source, domain: "")
            fillDomain(&item, url: it.link)
            if item.publisher.isEmpty { item.publisher = item.domain }
            item.published = it.published
            list.append(item)
        }
        return Array(list.prefix(10))
    }

    public static func parseGoogleNewsRss(_ xml: String) -> [SearchResultItem] {
        var list: [SearchResultItem] = []
        for it in parseRssItems(xml) {
            if !isHttp(it.link) { continue }
            var cleanTitle = it.title
            var publisher = it.source
            // Google News titles look like "Headline - Publisher"
            if let range = cleanTitle.range(of: " - ", options: .backwards), cleanTitle.distance(from: cleanTitle.startIndex, to: range.lowerBound) > 8 {
                if publisher.isEmpty { publisher = String(cleanTitle[range.upperBound...]).trimmingCharacters(in: .whitespaces) }
                cleanTitle = String(cleanTitle[..<range.lowerBound]).trimmingCharacters(in: .whitespaces)
            }
            let desc = stripGoogleTitle(it.desc, title: cleanTitle)
            var item = SearchResultItem(title: cleanTitle, url: it.link, snippet: desc, publisher: publisher, domain: "")
            fillDomain(&item, url: it.link)
            if item.publisher.isEmpty { item.publisher = "Google News" }
            item.published = it.published
            list.append(item)
        }
        return Array(list.prefix(10))
    }

    private static func stripGoogleTitle(_ desc: String, title: String) -> String {
        if desc.isEmpty { return "" }
        var d = desc.replacingOccurrences(of: title, with: "")
        d = d.trimmingCharacters(in: CharacterSet(charactersIn: " -—"))
        return d.count > 4 ? d : desc
    }

    private static let itemRx = RegexBox("<item[^>]*>(.*?)</item>", [.caseInsensitive, .dotMatchesLineSeparators])

    private static func tagValue(_ name: String, in block: String) -> String {
        let rx = RegexBox("<\(name)[^>]*>(.*?)</\(name)>", [.caseInsensitive, .dotMatchesLineSeparators])
        guard let m = rx.firstMatch(block) else { return "" }
        var v = rx.group(m, 1, in: block).trimmingCharacters(in: .whitespacesAndNewlines)
        let cdata = RegexBox("^\\s*<!\\[CDATA\\[([\\s\\S]*?)\\]\\]>\\s*$")
        if let cm = cdata.firstMatch(v) { v = cdata.group(cm, 1, in: v) }
        return v
    }

    private static func parseRssItems(_ xml: String) -> [(title: String, link: String, desc: String, published: String?, source: String)] {
        var list: [(title: String, link: String, desc: String, published: String?, source: String)] = []
        if xml.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return list }
        for m in itemRx.allMatches(xml) {
            let block = itemRx.group(m, 1, in: xml)
            let title = clean(tagValue("title", in: block))
            var link = tagValue("link", in: block).trimmingCharacters(in: .whitespacesAndNewlines)
            if link.isEmpty {
                let linkRx = RegexBox("<link[^>]*href=[\"']([^\"']+)[\"']", [.caseInsensitive])
                if let lm = linkRx.firstMatch(block) { link = linkRx.group(lm, 1, in: block) }
            }
            let desc = clean(tagValue("description", in: block))
            let pubRaw = tagValue("pubDate", in: block)
            let pub = pubRaw.isEmpty ? tagValue("date", in: block) : pubRaw
            let source = clean(tagValue("source", in: block))
            if !title.isEmpty && !link.isEmpty {
                list.append((title: title, link: link, desc: desc, published: pub.isEmpty ? nil : pub, source: source))
            }
        }
        return list
    }

    public static func parseWikipediaJson(_ json: String) -> [SearchResultItem] {
        var list: [SearchResultItem] = []
        guard let data = json.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let query = root["query"] as? [String: Any],
              let arr = query["search"] as? [[String: Any]] else { return list }
        for it in arr {
            let title = (it["title"] as? String) ?? ""
            let snippet = clean(it["snippet"] as? String)
            if title.isEmpty { continue }
            let encoded = (title.replacingOccurrences(of: " ", with: "_")).addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? title
            var item = SearchResultItem(title: title, url: "https://en.wikipedia.org/wiki/\(encoded)", snippet: snippet, publisher: "Wikipedia", domain: "en.wikipedia.org")
            item.published = it["timestamp"] as? String
            list.append(item)
        }
        return list
    }

    public static func parseHackerNewsJson(_ json: String) -> [SearchResultItem] {
        var list: [SearchResultItem] = []
        guard let data = json.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let hits = root["hits"] as? [[String: Any]] else { return list }
        for it in hits {
            let title = (it["title"] as? String) ?? ""
            if title.isEmpty { continue }
            var url = (it["url"] as? String) ?? ""
            if !isHttp(url) {
                let id = (it["objectID"] as? String) ?? ""
                url = "https://news.ycombinator.com/item?id=\(id)"
            }
            let points = (it["points"] as? NSNumber)?.intValue ?? 0
            let comments = (it["num_comments"] as? NSNumber)?.intValue ?? 0
            let created = (it["created_at"] as? String) ?? ""
            var item = SearchResultItem(title: title, url: url,
                                        snippet: "\(points) points · \(comments) comments on Hacker News",
                                        publisher: "Hacker News", domain: "")
            if created.count >= 10 { item.published = String(created.prefix(10)) }
            fillDomain(&item, url: url)
            list.append(item)
        }
        return list
    }

    /* ------------------------------------------------------------------ dedupe + rank */

    private static func isHttp(_ url: String?) -> Bool {
        guard let url = url, !url.trimmingCharacters(in: .whitespaces).isEmpty else { return false }
        let l = url.lowercased()
        return l.hasPrefix("http://") || l.hasPrefix("https://")
    }

    private static func fillDomain(_ item: inout SearchResultItem, url: String) {
        guard let host = URL(string: url)?.host?.lowercased() else { return }
        item.domain = host.hasPrefix("www.") ? String(host.dropFirst(4)) : host
        if item.publisher.isEmpty { item.publisher = item.domain }
    }

    public static func canonicalUrlKey(_ url: String) -> String {
        guard let u = URLComponents(string: url), let hostRaw = u.host?.lowercased() else {
            return url.trimmingCharacters(in: .whitespaces).lowercased()
        }
        var host = hostRaw
        if host.hasPrefix("www.") { host = String(host.dropFirst(4)) }
        var path = u.path.lowercased()
        while path.hasSuffix("/") { path.removeLast() }
        if host == "news.google.com" { return "gnews:" + path }
        return host + path
    }

    private static let titleKeyRx = RegexBox("[^a-z0-9]+")
    private static let termRx = RegexBox("[a-z0-9]{3,}")
    private static let newsyRx = RegexBox("\\b(news|latest|today|tonight|breaking|headlines?|recent|updates?|this week)\\b", [.caseInsensitive])

    private static func titleKey(_ title: String) -> String {
        titleKeyRx.replace(title.lowercased(), with: " ").trimmingCharacters(in: .whitespaces)
    }

    /// Merges duplicate URLs/titles across engines and ranks by agreement, position and query relevance.
    public static func dedupeAndRank(_ items: [SearchResultItem], query: String, max: Int = 8) -> [SearchResultItem] {
        var merged: [SearchResultItem] = []
        var byUrl: [String: Int] = [:]
        var byTitle: [String: Int] = [:]
        for it in items {
            if it.title.trimmingCharacters(in: .whitespaces).isEmpty || !isHttp(it.url) { continue }
            let uk = canonicalUrlKey(it.url)
            let tk = titleKey(it.title)
            var existingIdx: Int? = byUrl[uk]
            if existingIdx == nil && tk.count >= 12 { existingIdx = byTitle[tk] }
            if let idx = existingIdx {
                for e in it.engines where !merged[idx].engines.contains(e) {
                    merged[idx].engines.append(e)
                }
                if it.snippet.count > merged[idx].snippet.count { merged[idx].snippet = it.snippet }
                if merged[idx].publisher.isEmpty || merged[idx].publisher == merged[idx].domain {
                    merged[idx].publisher = it.publisher
                }
                merged[idx].score += 0.45 + it.score * 0.25
                continue
            }
            var copy = it
            fillDomain(&copy, url: copy.url)
            if copy.publisher.isEmpty { copy.publisher = copy.domain }
            merged.append(copy)
            let newIdx = merged.count - 1
            byUrl[uk] = newIdx
            if tk.count >= 12 { byTitle[tk] = newIdx }
        }

        let terms = Set(termRx.allMatches(query.lowercased()).map { termRx.group($0, 0, in: query.lowercased()) })
        let newsy = newsyRx.matches(query)
        for i in merged.indices {
            let title = merged[i].title.lowercased()
            let hits = terms.filter { title.contains($0) }.count
            merged[i].score += min(0.9, Double(hits) * 0.3)
            if merged[i].url.lowercased().hasPrefix("https://") { merged[i].score += 0.05 }
            merged[i].score += min(0.2, Double(merged[i].snippet.count) / 1000.0)
            if merged[i].publisher == "Wikipedia" { merged[i].score += 0.1 }
            if newsy {
                if merged[i].engines.contains("Google News") { merged[i].score += 0.8 }
                if let p = merged[i].published, !p.isEmpty { merged[i].score += 0.3 }
            }
        }
        return Array(merged.sorted {
            if $0.score != $1.score { return $0.score > $1.score }
            return $0.engines.count > $1.engines.count
        }.prefix(max))
    }
}
