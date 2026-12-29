// Solar for iOS 1.0.0 — live web search engine: parallel fan-out across Bing & Google News RSS,
// BBC, Wikipedia (EN/FA/AR), Wikidata, Hacker News (Algolia), Stack Exchange, GitHub, arXiv,
// PubMed, Spaceflight News and DuckDuckGo, plus a deep page reader and the grounding context
// builder that feeds Solar's answers and the Sources card.
import Foundation

public struct WebResult: Codable, Equatable, Hashable, Sendable, Identifiable {
    public var id: String { url }
    public var title: String
    public var url: String
    public var domain: String
    public var snippet: String
    public var source: String

    public init(title: String, url: String, domain: String, snippet: String, source: String) {
        self.title = title
        self.url = url
        self.domain = domain
        self.snippet = snippet
        self.source = source
    }

    public var messageSource: MessageSource {
        MessageSource(title: title.isEmpty ? TextUtil.titleFromURL(url) : title, url: url, domain: domain,
                      snippet: TextUtil.truncate(snippet, 220))
    }
}

public struct PageContent: Codable, Equatable, Sendable, Identifiable {
    public var id: String { url }
    public var url: String
    public var title: String
    public var text: String
    public var fetchedAt: Date
}

public final class SolarSearchEngine: @unchecked Sendable {

    public static let maxResults = 12
    public static let maxPages = 6
    public static let pageCharLimit = 3000
    public static let pageByteLimit = 1_500_000

    private let session: URLSession

    public init() {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 8
        config.timeoutIntervalForResource = 16
        config.httpAdditionalHeaders = ["User-Agent": "Solar/1.0.0 (iOS)"]
        self.session = URLSession(configuration: config)
    }

    // MARK: - Question heuristics

    private static let sensitiveRegex = try! NSRegularExpression(
        pattern: "\\b(latest|today|tonight|news|headlines?|weather|forecast|price|prices|stock|stocks|market|markets|bitcoin|ethereum|exchange rate|who is|who won|what happened|score|scores|schedule|release|released|launch|launched|update|updates|yesterday|this week|this month|trending|live|ceo|president|population|capital of|net worth|how old|how much|how many|when is|where is|2025|2026|2027)\\b",
        options: [.caseInsensitive])
    private static let greetingRegex = try! NSRegularExpression(pattern: "^(hi|hello|hey|thanks|thank you|good (morning|afternoon|evening))\\b", options: [.caseInsensitive])

    /// True when the question is time-sensitive or fact-seeking and deserves live grounding.
    public static func needsSearch(_ text: String) -> Bool {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if t.count < 6 { return false }
        if SolarWeatherEngine.parse(t) != nil { return false }
        let ns = t as NSString
        let range = NSRange(location: 0, length: ns.length)
        if greetingRegex.firstMatch(in: t, options: [], range: range) != nil { return false }
        return sensitiveRegex.firstMatch(in: t, options: [], range: range) != nil
    }

    public static func cleanQuery(_ text: String) -> String {
        var s = text.replacingOccurrences(of: "[?!\"“”]+", with: " ", options: .regularExpression)
        s = s.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return TextUtil.truncate(s, 180, ellipsis: false)
    }

    // MARK: - Fan-out search

    /// Parallel live fan-out. Results are merged, de-duplicated by URL and ranked so factual
    /// sources and fresh news sit at the top.
    public func search(_ rawQuery: String) async -> [WebResult] {
        let q = SolarSearchEngine.cleanQuery(rawQuery)
        if q.isEmpty { return [] }
        let tasks: [(Int, String)] = (0..<14).map { ($0, q) }
        var buckets: [Int: [WebResult]] = [:]
        await withTaskGroup(of: (Int, [WebResult]).self) { group in
            for (idx, query) in tasks {
                group.addTask { [self] in (idx, await self.fetchSource(idx, query: query)) }
            }
            for await (idx, list) in group {
                buckets[idx] = list
            }
        }
        var merged: [WebResult] = []
        for idx in 0..<14 {
            merged.append(contentsOf: buckets[idx] ?? [])
        }
        return SolarSearchEngine.dedupeAndRank(merged)
    }

    private func fetchSource(_ index: Int, query: String) async -> [WebResult] {
        switch index {
        case 0: return await fetchRSS("https://www.bing.com/news/search?q=\(enc(query))&format=RSS", source: "Bing News", limit: 6)
        case 1: return await fetchRSS("https://news.google.com/rss/search?q=\(enc(query))&hl=en-US&gl=US&ceid=US:en", source: "Google News", limit: 6)
        case 2: return await fetchRSS("https://feeds.bbci.co.uk/news/rss.xml", source: "BBC", limit: 3, filter: query)
        case 3: return await fetchWikipedia(query, language: "en")
        case 4: return await fetchWikipedia(query, language: "fa")
        case 5: return await fetchWikipedia(query, language: "ar")
        case 6: return await fetchWikidata(query)
        case 7: return await fetchHackerNews(query)
        case 8: return await fetchStackExchange(query)
        case 9: return await fetchGitHub(query)
        case 10: return await fetchArxiv(query)
        case 11: return await fetchPubMed(query)
        case 12: return await fetchSpaceflight(query)
        default: return await fetchDuckDuckGo(query)
        }
    }

    private func enc(_ s: String) -> String {
        s.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? s
    }

    private func fetchText(_ urlString: String, timeout: TimeInterval = 8, maxBytes: Int = 1_500_000) async -> String? {
        guard let url = URL(string: urlString) else { return nil }
        var request = URLRequest(url: url)
        request.timeoutInterval = timeout
        request.setValue("Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148 Solar/1.0.0", forHTTPHeaderField: "User-Agent")
        request.setValue("Solar/1.0.0 (iOS)", forHTTPHeaderField: "Accept-Language")
        do {
            let (data, response) = try await session.data(for: request)
            guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else { return nil }
            let slice = data.count > maxBytes ? data.prefix(maxBytes) : data
            return TextUtil.decodeText(Data(slice))
        } catch {
            return nil
        }
    }

    private func fetchJSON(_ urlString: String, timeout: TimeInterval = 8) async -> Any? {
        guard let url = URL(string: urlString) else { return nil }
        var request = URLRequest(url: url)
        request.timeoutInterval = timeout
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue("Solar/1.0.0 (iOS)", forHTTPHeaderField: "User-Agent")
        do {
            let (data, response) = try await session.data(for: request)
            guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else { return nil }
            return try JSONSerialization.jsonObject(with: data)
        } catch {
            return nil
        }
    }

    // MARK: - RSS / Atom parser

    private static let itemRegex = try! NSRegularExpression(pattern: "<(?:item|entry)\\b[^>]*>([\\s\\S]*?)</(?:item|entry)>", options: [.caseInsensitive])

    public static func parseRSS(_ xml: String, source: String, limit: Int = 8) -> [WebResult] {
        let ns = xml as NSString
        var out: [WebResult] = []
        for m in itemRegex.matches(in: xml, options: [], range: NSRange(location: 0, length: ns.length)) {
            if out.count >= limit { break }
            let block = ns.substring(with: m.range(at: 1))
            let title = tag(block, "title")
            var link = tag(block, "link")
            if link.isEmpty, let href = attr(block, tag: "link", attr: "href") { link = href }
            if link.isEmpty, let guid = tag(block, "guid"), guid.hasPrefix("http") { link = guid }
            let desc = firstNonEmpty([tag(block, "description"), tag(block, "summary"), tag(block, "content:encoded"), tag(block, "content")])
            let cleanTitle = TextUtil.normalizeWhitespace(TextUtil.decodeEntities(stripCDATA(title)))
            let cleanDesc = TextUtil.truncate(TextUtil.normalizeWhitespace(TextUtil.stripHTML(stripCDATA(desc))), 220)
            let cleanLink = TextUtil.decodeEntities(stripCDATA(link)).trimmingCharacters(in: .whitespacesAndNewlines)
            if cleanTitle.isEmpty || !TextUtil.isHTTPURL(cleanLink) { continue }
            out.append(WebResult(title: cleanTitle, url: cleanLink, domain: TextUtil.domainOf(cleanLink), snippet: cleanDesc, source: source))
        }
        return out
    }

    private static func stripCDATA(_ s: String) -> String {
        s.replacingOccurrences(of: "<!\\[CDATA\\[", with: "", options: .regularExpression)
            .replacingOccurrences(of: "\\]\\]>", with: "", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func tag(_ block: String, _ name: String) -> String {
        let pattern = "<\(name)\\b[^>]*>([\\s\\S]*?)</\(name)>"
        guard let rx = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]) else { return "" }
        let ns = block as NSString
        guard let m = rx.firstMatch(in: block, options: [], range: NSRange(location: 0, length: ns.length)), m.numberOfRanges > 1 else { return "" }
        return ns.substring(with: m.range(at: 1)).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func attr(_ block: String, tag name: String, attr: String) -> String? {
        let pattern = "<\(name)\\b[^>]*\\b\(attr)\\s*=\\s*[\"']([^\"']+)[\"']"
        guard let rx = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]) else { return nil }
        let ns = block as NSString
        guard let m = rx.firstMatch(in: block, options: [], range: NSRange(location: 0, length: ns.length)), m.numberOfRanges > 1 else { return nil }
        return ns.substring(with: m.range(at: 1))
    }

    private static func firstNonEmpty(_ list: [String]) -> String {
        list.first { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty } ?? ""
    }

    private func fetchRSS(_ url: String, source: String, limit: Int, filter: String? = nil) async -> [WebResult] {
        guard let xml = await fetchText(url, timeout: 8, maxBytes: 900_000) else { return [] }
        var results = SolarSearchEngine.parseRSS(xml, source: source, limit: limit * (filter == nil ? 1 : 4))
        if let filter, !filter.isEmpty {
            let words = filter.lowercased().split(separator: " ").map(String.init).filter { $0.count >= 3 }
            if !words.isEmpty {
                results = results.filter { r in
                    let hay = (r.title + " " + r.snippet).lowercased()
                    return words.contains { hay.contains($0) }
                }
            }
        }
        return Array(results.prefix(limit))
    }

    // MARK: - Individual sources

    private func fetchWikipedia(_ query: String, language: String) async -> [WebResult] {
        let searchUrl = "https://\(language).wikipedia.org/w/api.php?action=query&list=search&srsearch=\(enc(query))&format=json&srlimit=2"
        guard let json = await fetchJSON(searchUrl) as? [String: Any],
              let q = json["query"] as? [String: Any],
              let hits = q["search"] as? [[String: Any]] else { return [] }
        var out: [WebResult] = []
        for hit in hits.prefix(2) {
            guard let title = hit["title"] as? String else { continue }
            let snippet = TextUtil.normalizeWhitespace(TextUtil.stripHTML((hit["snippet"] as? String) ?? ""))
            let pageTitle = title.replacingOccurrences(of: " ", with: "_")
            let pageUrl = "https://\(language).wikipedia.org/wiki/\(pageTitle.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? pageTitle)"
            out.append(WebResult(title: title, url: pageUrl, domain: "\(language).wikipedia.org", snippet: snippet, source: "Wikipedia"))
        }
        return out
    }

    private func fetchWikidata(_ query: String) async -> [WebResult] {
        let url = "https://www.wikidata.org/w/api.php?action=wbsearchentities&search=\(enc(query))&language=en&uselang=en&format=json&limit=3"
        guard let json = await fetchJSON(url) as? [String: Any], let list = json["search"] as? [[String: Any]] else { return [] }
        var out: [WebResult] = []
        for item in list.prefix(3) {
            guard let id = item["id"] as? String else { continue }
            let label = (item["label"] as? String) ?? id
            let description = (item["description"] as? String) ?? ""
            out.append(WebResult(title: label, url: "https://www.wikidata.org/wiki/\(id)", domain: "wikidata.org", snippet: description, source: "Wikidata"))
        }
        return out
    }

    private func fetchHackerNews(_ query: String) async -> [WebResult] {
        let url = "https://hn.algolia.com/api/v1/search?query=\(enc(query))&tags=story&hitsPerPage=4"
        guard let json = await fetchJSON(url) as? [String: Any], let hits = json["hits"] as? [[String: Any]] else { return [] }
        var out: [WebResult] = []
        for hit in hits.prefix(4) {
            let title = (hit["title"] as? String) ?? ""
            var link = (hit["url"] as? String) ?? ""
            if link.isEmpty, let oid = hit["objectID"] as? String { link = "https://news.ycombinator.com/item?id=\(oid)" }
            if title.isEmpty || link.isEmpty { continue }
            let points = (hit["points"] as? Int) ?? 0
            let comments = (hit["num_comments"] as? Int) ?? 0
            out.append(WebResult(title: title, url: link, domain: TextUtil.domainOf(link), snippet: "Hacker News · \(points) points · \(comments) comments", source: "Hacker News"))
        }
        return out
    }

    private func fetchStackExchange(_ query: String) async -> [WebResult] {
        let url = "https://api.stackexchange.com/2.3/search/advanced?order=desc&sort=relevance&q=\(enc(query))&site=stackoverflow&pagesize=3&filter=default"
        guard let json = await fetchJSON(url) as? [String: Any], let items = json["items"] as? [[String: Any]] else { return [] }
        var out: [WebResult] = []
        for item in items.prefix(3) {
            guard let title = item["title"] as? String, let link = item["link"] as? String else { continue }
            let answered = (item["is_answered"] as? Bool) ?? false
            let score = (item["score"] as? Int) ?? 0
            let body = TextUtil.normalizeWhitespace(TextUtil.stripHTML((item["body"] as? String) ?? ""))
            out.append(WebResult(title: TextUtil.decodeEntities(title), url: link, domain: "stackoverflow.com",
                                 snippet: (answered ? "Answered" : "Unanswered") + " · score \(score) · " + TextUtil.truncate(body, 140), source: "Stack Overflow"))
        }
        return out
    }

    private func fetchGitHub(_ query: String) async -> [WebResult] {
        let url = "https://api.github.com/search/repositories?q=\(enc(query))&sort=stars&order=desc&per_page=3"
        guard let json = await fetchJSON(url) as? [String: Any], let items = json["items"] as? [[String: Any]] else { return [] }
        var out: [WebResult] = []
        for item in items.prefix(3) {
            guard let name = item["full_name"] as? String, let link = item["html_url"] as? String else { continue }
            let stars = (item["stargazers_count"] as? Int) ?? 0
            let desc = (item["description"] as? String) ?? ""
            out.append(WebResult(title: name, url: link, domain: "github.com", snippet: "★ \(stars) · \(TextUtil.truncate(desc, 150))", source: "GitHub"))
        }
        return out
    }

    private func fetchArxiv(_ query: String) async -> [WebResult] {
        let url = "https://export.arxiv.org/api/query?search_query=all:\(enc(query))&max_results=3"
        guard let xml = await fetchText(url, timeout: 8, maxBytes: 600_000) else { return [] }
        var results = SolarSearchEngine.parseRSS(xml, source: "arXiv", limit: 3)
        results = results.map { r in
            var c = r
            c.url = c.url.replacingOccurrences(of: "http://", with: "https://")
            return c
        }
        return results
    }

    private func fetchPubMed(_ query: String) async -> [WebResult] {
        let searchUrl = "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esearch.fcgi?db=pubmed&retmode=json&retmax=3&term=\(enc(query))"
        guard let json = await fetchJSON(searchUrl) as? [String: Any],
              let result = json["esearchresult"] as? [String: Any],
              let ids = result["idlist"] as? [String], !ids.isEmpty else { return [] }
        let summaryUrl = "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esummary.fcgi?db=pubmed&retmode=json&id=\(ids.joined(separator: ","))"
        guard let summary = await fetchJSON(summaryUrl) as? [String: Any], let resultMap = summary["result"] as? [String: Any] else {
            return ids.map { WebResult(title: "PubMed article \($0)", url: "https://pubmed.ncbi.nlm.nih.gov/\($0)/", domain: "pubmed.ncbi.nlm.nih.gov", snippet: "", source: "PubMed") }
        }
        var out: [WebResult] = []
        for id in ids.prefix(3) {
            guard let item = resultMap[id] as? [String: Any] else { continue }
            let title = (item["title"] as? String) ?? "PubMed article"
            let source = (item["source"] as? String) ?? ""
            let date = (item["pubdate"] as? String) ?? ""
            out.append(WebResult(title: TextUtil.decodeEntities(TextUtil.normalizeWhitespace(title)), url: "https://pubmed.ncbi.nlm.nih.gov/\(id)/",
                                 domain: "pubmed.ncbi.nlm.nih.gov", snippet: "\(source) · \(date)", source: "PubMed"))
        }
        return out
    }

    private func fetchSpaceflight(_ query: String) async -> [WebResult] {
        let url = "https://api.spaceflightnewsapi.net/v4/articles/?search=\(enc(query))&limit=3"
        guard let json = await fetchJSON(url) as? [String: Any], let results = json["results"] as? [[String: Any]] else { return [] }
        var out: [WebResult] = []
        for item in results.prefix(3) {
            guard let title = item["title"] as? String, let link = item["url"] as? String else { continue }
            let summary = (item["summary"] as? String) ?? ""
            let site = (item["news_site"] as? String) ?? "Spaceflight"
            out.append(WebResult(title: title, url: link, domain: TextUtil.domainOf(link), snippet: "\(site) · \(TextUtil.truncate(summary, 160))", source: "Spaceflight News"))
        }
        return out
    }

    private func fetchDuckDuckGo(_ query: String) async -> [WebResult] {
        let url = "https://api.duckduckgo.com/?q=\(enc(query))&format=json&no_html=1&skip_disambig=1"
        guard let json = await fetchJSON(url) as? [String: Any] else { return [] }
        var out: [WebResult] = []
        let abstract = TextUtil.normalizeWhitespace((json["AbstractText"] as? String) ?? "")
        if !abstract.isEmpty, let absUrl = json["AbstractURL"] as? String, TextUtil.isHTTPURL(absUrl) {
            out.append(WebResult(title: (json["Heading"] as? String) ?? query, url: absUrl, domain: TextUtil.domainOf(absUrl), snippet: TextUtil.truncate(abstract, 220), source: "DuckDuckGo"))
        }
        if let topics = json["RelatedTopics"] as? [[String: Any]] {
            for topic in topics.prefix(3) {
                guard let firstUrl = topic["FirstURL"] as? String, TextUtil.isHTTPURL(firstUrl), let text = topic["Text"] as? String else { continue }
                let title = text.components(separatedBy: " - ").first ?? text
                out.append(WebResult(title: TextUtil.truncate(title, 100), url: firstUrl, domain: TextUtil.domainOf(firstUrl), snippet: TextUtil.truncate(text, 180), source: "DuckDuckGo"))
            }
        }
        return out
    }

    // MARK: - Ranking

    public static func dedupeAndRank(_ results: [WebResult]) -> [WebResult] {
        func key(_ url: String) -> String {
            var s = url.lowercased()
            s = s.replacingOccurrences(of: "https://", with: "").replacingOccurrences(of: "http://", with: "")
            s = s.replacingOccurrences(of: "www.", with: "")
            if let q = s.firstIndex(of: "?") { s = String(s[..<q]) }
            while s.hasSuffix("/") { s.removeLast() }
            return s
        }
        func score(_ r: WebResult) -> Int {
            var s = 0
            switch r.source {
            case "Wikipedia", "Wikidata": s += 14
            case "Bing News", "Google News", "BBC": s += 12
            case "arXiv", "PubMed", "Stack Overflow", "GitHub": s += 10
            case "DuckDuckGo", "Hacker News", "Spaceflight News": s += 8
            default: s += 4
            }
            if !r.snippet.isEmpty { s += 4 }
            if r.title.count >= 12 { s += 2 }
            return s
        }
        var seen = Set<String>()
        var unique: [WebResult] = []
        for r in results where TextUtil.isHTTPURL(r.url) {
            let k = key(r.url)
            if seen.insert(k).inserted { unique.append(r) }
        }
        let sorted = unique.enumerated().sorted { a, b in
            let sa = score(a.element), sb = score(b.element)
            return sa != sb ? sa > sb : a.offset < b.offset
        }.map(\.element)
        // Keep at most 2 results from any single domain for source diversity.
        var perDomain: [String: Int] = [:]
        var out: [WebResult] = []
        for r in sorted {
            let d = r.domain.isEmpty ? TextUtil.domainOf(r.url) : r.domain
            if (perDomain[d] ?? 0) >= 2 { continue }
            perDomain[d, default: 0] += 1
            out.append(r)
            if out.count >= maxResults { break }
        }
        return out
    }

    // MARK: - Deep page reader

    /// Fetches a page and extracts its title and readable text (up to ~3,000 chars).
    public func readPage(_ rawURL: String) async -> PageContent? {
        let urlString = rawURL.trimmingCharacters(in: .whitespacesAndNewlines)
        guard TextUtil.isHTTPURL(urlString) else { return nil }
        if let html = await fetchText(urlString, timeout: 9, maxBytes: SolarSearchEngine.pageByteLimit) {
            let page = SolarSearchEngine.parsePage(urlString, html: html)
            if let page, page.text.count >= 160 { return page }
        }
        // Fallback: readable-text mirror.
        if let mirror = await fetchText("https://r.jina.ai/\(urlString)", timeout: 10, maxBytes: 1_200_000), mirror.count > 120 {
            let text = TextUtil.normalizeWhitespace(mirror)
            let title = TextUtil.titleFromURL(urlString)
            return PageContent(url: urlString, title: title, text: String(text.prefix(SolarSearchEngine.pageCharLimit)), fetchedAt: Date())
        }
        return nil
    }

    /// Extracts title + main text from an HTML document.
    public static func parsePage(_ url: String, html: String) -> PageContent? {
        var title = ""
        if let rx = try? NSRegularExpression(pattern: "<title\\b[^>]*>([\\s\\S]*?)</title>", options: [.caseInsensitive]),
           let m = rx.firstMatch(in: html, options: [], range: NSRange(location: 0, length: (html as NSString).length)), m.numberOfRanges > 1 {
            title = TextUtil.normalizeWhitespace(TextUtil.decodeEntities((html as NSString).substring(with: m.range(at: 1))))
        }
        if title.isEmpty { title = TextUtil.titleFromURL(url) }
        // Prefer the <article> body when present.
        var body = html
        if let rx = try? NSRegularExpression(pattern: "<article\\b[^>]*>([\\s\\S]*?)</article>", options: [.caseInsensitive]),
           let m = rx.firstMatch(in: html, options: [], range: NSRange(location: 0, length: (html as NSString).length)), m.numberOfRanges > 1 {
            body = (html as NSString).substring(with: m.range(at: 1))
        }
        let text = TextUtil.normalizeWhitespace(TextUtil.stripHTML(body))
        if text.count < 80 { return nil }
        return PageContent(url: url, title: title, text: String(text.prefix(pageCharLimit)), fetchedAt: Date())
    }

    // MARK: - Gather: search + pages + grounding context

    /// Runs the live search, reads up to 6 pages (search results + pasted links) and builds the
    /// grounding context string (and the Sources list) for one chat turn.
    public func gather(query: String, links: [String] = []) async -> (results: [WebResult], pages: [PageContent], context: String, sources: [MessageSource]) {
        var results = await search(query)
        // Include any pasted link as its own top source.
        for link in links.prefix(6) where !results.contains(where: { $0.url == link }) {
            results.insert(WebResult(title: TextUtil.titleFromURL(link), url: link, domain: TextUtil.domainOf(link), snippet: "", source: "Link"), at: 0)
        }
        let pageUrls: [String] = Array((links + results.map(\.url)).prefix(SolarSearchEngine.maxPages))
        var pages: [PageContent] = []
        await withTaskGroup(of: PageContent?.self) { group in
            for url in pageUrls {
                group.addTask { await self.readPage(url) }
            }
            for await page in group {
                if let page { pages.append(page) }
            }
        }
        // Keep the order of pageUrls.
        let orderedPages = pageUrls.compactMap { url in pages.first { $0.url == url } }

        var context = SolarPrompts.groundingPrefix
        var lines: [String] = []
        if !results.isEmpty {
            let today = ISO8601DateFormatter().string(from: Date()).prefix(10)
            lines.append("Today is \(today). Live web results:")
            for (i, r) in results.enumerated() {
                lines.append("[\(i + 1)] \(r.title) — \(r.domain)\n\(r.snippet)")
            }
        }
        for (i, p) in orderedPages.enumerated() {
            lines.append("\nPage \(i + 1): \(p.title) (\(p.url))\n\(p.text)")
        }
        context += "\n" + TextUtil.truncate(lines.joined(separator: "\n"), 9000, ellipsis: false)

        var sources: [MessageSource] = []
        var seen = Set<String>()
        for r in results where seen.insert(r.url).inserted {
            sources.append(r.messageSource)
            if sources.count >= 12 { break }
        }
        return (results, orderedPages, context, sources)
    }

    /// Drops a source list that would exceed the 12-source cap while keeping order.
    public static func normalizedSources(_ sources: [MessageSource]) -> [MessageSource] {
        var seen = Set<String>()
        var out: [MessageSource] = []
        for s in sources where TextUtil.isHTTPURL(s.url) {
            let key = s.url.lowercased().replacingOccurrences(of: "https://", with: "").replacingOccurrences(of: "www.", with: "")
            if seen.insert(key).inserted { out.append(s) }
            if out.count >= 12 { break }
        }
        return out
    }
}
