// Solar for iOS 1.0.0 — the Daily News engine (Solar Android 3.4.4 NewsRepository.kt):
// 8 category chips (Top · World · Tech · Business · Science · Sports · Health · Culture),
// worldwide live feed fan-out (Google News topic/search, Bing News, BBC, GDELT, Spaceflight
// News, Hacker News, Yahoo Sports + the 525-feed Solar catalog), round-robin source mixing,
// dedupe + smart ranking, worldwide search and an offline JSON cache.
import Foundation

public struct NewsArticle: Codable, Equatable, Hashable, Sendable, Identifiable {
    public var id: String
    public var title: String
    public var url: String
    public var source: String
    public var category: String
    public var snippet: String
    public var imageURL: String?
    public var publishedAt: Date?
    public var domain: String

    public init(id: String = "", title: String, url: String, source: String, category: String, snippet: String = "",
                imageURL: String? = nil, publishedAt: Date? = nil, domain: String = "") {
        self.id = id.isEmpty ? NewsEngine.idForURL(url) : id
        self.title = title
        self.url = url
        self.source = source
        self.category = category
        self.snippet = snippet
        self.imageURL = imageURL
        self.publishedAt = publishedAt
        self.domain = domain.isEmpty ? TextUtil.domainOf(url) : domain
    }
}

public enum NewsCategories {
    public static let top = "top"
    public static let world = "world"
    public static let technology = "technology"
    public static let business = "business"
    public static let science = "science"
    public static let sports = "sports"
    public static let health = "health"
    public static let culture = "culture"

    public struct Category: Equatable, Sendable, Identifiable {
        public let id: String
        public let label: String
    }

    public static let all: [Category] = [
        Category(id: top, label: "Top"),
        Category(id: world, label: "World"),
        Category(id: technology, label: "Tech"),
        Category(id: business, label: "Business"),
        Category(id: science, label: "Science"),
        Category(id: sports, label: "Sports"),
        Category(id: health, label: "Health"),
        Category(id: culture, label: "Culture")
    ]

    public static let ids: [String] = all.map(\.id)

    public static func isValid(_ id: String?) -> Bool {
        guard let id else { return false }
        return ids.contains(id)
    }

    public static func normalize(_ id: String?) -> String {
        let raw = (id ?? "").trimmingCharacters(in: .whitespaces).lowercased()
        if ids.contains(raw) { return raw }
        switch raw {
        case "tech": return technology
        case "sport": return sports
        case "arts", "entertainment": return culture
        default: return top
        }
    }

    public static func labelFor(_ id: String?) -> String {
        all.first { $0.id == normalize(id) }?.label ?? "Top"
    }

    /// Maps a free-form topic / feed tag / URL / headline to one of the eight categories.
    public static func classify(_ rawTopic: String?, sourceUrl: String? = nil) -> String {
        let t = (rawTopic ?? "").lowercased()
        let u = (sourceUrl ?? "").lowercased()
        let hay = t + " " + u
        func has(_ words: [String]) -> Bool { words.contains { hay.contains($0) } }
        if has(["sport", "football", "basketball", "soccer", "nba", "nfl", "tennis", "olympic", "cricket", "formula 1"]) { return sports }
        if has(["health", "medical", "medicine", "vaccine", "disease", "cancer", "virus", "covid", "hospital", "doctor", "wellness", "mental health", "fitness", "nutrition"]) { return health }
        if has(["culture", "entertainment", "film", "movie", "music", "book", "literature", "theatre", "theater", "celebrity", "fashion", "art ", "arts", "design", "television"]) { return culture }
        if has(["business", "econom", "finance", "market", "stock", "money", "company", "startup"]) { return business }
        if has(["science", "environment", "climate", "space", "nature", "energy", "physics", "biology", "research", "nasa", "spaceflight"]) { return science }
        if has(["tech", "verge", "arstechnica", "hacker news", "hnrss", "ycombinator", "software", "android", "apple", "gadget", "deepmind"]) { return technology }
        if has(["world", "international", "global", "politics", "foreign"]) { return world }
        return top
    }
}

public struct NewsSourceFeed: Equatable, Sendable {
    public let url: String
    public let name: String
    public let category: String

    public init(url: String, name: String, category: String) {
        self.url = url
        self.name = name
        self.category = category
    }
}

public struct NewsFetchResult: Codable, Equatable, Sendable {
    public var articles: [NewsArticle]
    public var fetchedAt: Date
    public var offline: Bool
}

public final class SolarNewsEngine: @unchecked Sendable {

    public static let pageSize = 30
    public static let poolMax = 180
    public static let maxPerSource = 5
    public static let cacheTTL: TimeInterval = 10 * 60

    private let session: URLSession
    private let cacheDirectory: URL?
    private let lock = NSLock()

    public init(cacheDirectory: URL? = nil) {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 10
        config.timeoutIntervalForResource = 22
        config.httpAdditionalHeaders = ["User-Agent": "Solar/1.0.0 (iOS)"]
        self.session = URLSession(configuration: config)
        self.cacheDirectory = cacheDirectory
    }

    // MARK: - URL helpers

    public static func idForURL(_ url: String) -> String {
        var h: UInt64 = 0xcbf29ce484222325
        for b in url.utf8 { h = (h ^ UInt64(b)) &* 0x100000001b3 }
        return String(h, radix: 16)
    }

    public static func canonicalURL(_ url: String) -> String {
        var s = url.lowercased()
            .replacingOccurrences(of: "https://", with: "")
            .replacingOccurrences(of: "http://", with: "")
            .replacingOccurrences(of: "www.", with: "")
        if let q = s.firstIndex(of: "?") { s = String(s[..<q]) }
        while s.hasSuffix("/") { s.removeLast() }
        return s
    }

    public static func isWrapperURL(_ url: String) -> Bool {
        let u = url.lowercased()
        return u.contains("news.google.com/rss/articles") || u.contains("bing.com/news/apiclick") || u.contains("news.yahoo.com/")
    }

    public static func hostOf(_ url: String) -> String { TextUtil.domainOf(url) }

    // MARK: - Feeds for a category (all world sources — no region pills in 3.4.4)

    public static func feedsFor(category: String) -> [NewsSourceFeed] {
        let c = NewsCategories.normalize(category)
        let ed = GlobalNewsCatalog.defaultEdition
        var out: [NewsSourceFeed] = []
        out.append(NewsSourceFeed(url: GlobalNewsCatalog.googleTopicUrl(ed, category: c), name: "Google News", category: c))
        out.append(NewsSourceFeed(url: GlobalNewsCatalog.googleSearchUrl(GlobalNewsCatalog.categoryKeyword(c), edition: ed), name: "Google News", category: c))
        out.append(NewsSourceFeed(url: GlobalNewsCatalog.bingNewsUrl(GlobalNewsCatalog.categoryKeyword(c)), name: "Bing News", category: c))
        if c == NewsCategories.sports {
            out.append(NewsSourceFeed(url: GlobalNewsCatalog.yahooSportsUrl(), name: "Yahoo Sports", category: c))
        }
        if c == NewsCategories.science {
            out.append(NewsSourceFeed(url: GlobalNewsCatalog.spaceflightUrl(20), name: "Spaceflight News", category: c))
            out.append(NewsSourceFeed(url: GlobalNewsCatalog.hnAlgoliaUrl(15), name: "Hacker News", category: NewsCategories.technology))
        }
        if c == NewsCategories.technology {
            out.append(NewsSourceFeed(url: GlobalNewsCatalog.hnAlgoliaUrl(20), name: "Hacker News", category: c))
        }
        // Direct publisher feeds from the curated Solar catalog (verified + English + matching category first).
        let catalog = GlobalNewsCatalog.feeds.filter { f in
            f.verified && (c == NewsCategories.top ? f.category == NewsCategories.top : f.category == c)
        }
        let english = catalog.filter { $0.language == "en" }
        let picks = roundRobinByPublisher(english, limit: 18)
        for f in picks { out.append(NewsSourceFeed(url: f.url, name: f.name, category: c)) }
        return out
    }

    private static func roundRobinByPublisher(_ feeds: [NewsSourceFeed], limit: Int) -> [NewsSourceFeed] {
        var seen = Set<String>()
        var out: [NewsSourceFeed] = []
        for f in feeds {
            if seen.insert(f.name).inserted { out.append(f) }
            if out.count >= limit { break }
        }
        return out
    }

    // MARK: - Fetch

    /// Loads one category (or worldwide search) from cache-first, then the live fan-out.
    public func fetchNews(category: String, query: String = "") async -> NewsFetchResult {
        let cat = NewsCategories.normalize(category)
        let q = GlobalNewsCatalog.sanitizeQuery(query)
        let key = cacheKey(category: cat, query: q)

        if q.isEmpty, let cached = loadCache(key: key), Date().timeIntervalSince(cached.fetchedAt) < SolarNewsEngine.cacheTTL, !cached.articles.isEmpty {
            return cached
        }

        let feeds: [NewsSourceFeed]
        if q.isEmpty {
            feeds = SolarNewsEngine.feedsFor(category: cat)
        } else {
            var list: [NewsSourceFeed] = [
                NewsSourceFeed(url: GlobalNewsCatalog.googleSearchUrl(q, edition: GlobalNewsCatalog.defaultEdition), name: "Google News", category: cat),
                NewsSourceFeed(url: GlobalNewsCatalog.bingNewsUrl(q), name: "Bing News", category: cat)
            ]
            for f in GlobalNewsCatalog.matchFeeds(q, limit: 8) { list.append(NewsSourceFeed(url: f.url, name: f.name, category: cat)) }
            feeds = list
        }

        var perFeed: [[NewsArticle]] = Array(repeating: [], count: feeds.count)
        await withTaskGroup(of: (Int, [NewsArticle]).self) { group in
            for (idx, feed) in feeds.enumerated() {
                group.addTask { [self] in
                    let raw = await self.fetchFeed(feed)
                    return (idx, raw)
                }
            }
            for await (idx, list) in group {
                if idx < perFeed.count { perFeed[idx] = list }
            }
        }

        let merged = SolarNewsEngine.mergeFeeds(perFeed, category: cat)
        if merged.isEmpty {
            if let cached = loadCache(key: key), !cached.articles.isEmpty {
                var r = cached
                r.offline = true
                return r
            }
            return NewsFetchResult(articles: [], fetchedAt: Date(), offline: true)
        }
        let result = NewsFetchResult(articles: merged, fetchedAt: Date(), offline: false)
        saveCache(key: key, result: result)
        return result
    }

    private func fetchFeed(_ feed: NewsSourceFeed) async -> [NewsArticle] {
        var request = URLRequest(url: URL(string: feed.url) ?? URL(string: "https://example.com")!)
        request.timeoutInterval = 9
        request.setValue("Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148", forHTTPHeaderField: "User-Agent")
        request.setValue("application/rss+xml, application/atom+xml, application/json, text/xml;q=0.9, */*;q=0.8", forHTTPHeaderField: "Accept")
        guard let (data, response) = try? await session.data(for: request),
              let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else { return [] }
        let slice = data.count > 900_000 ? Data(data.prefix(900_000)) : data
        guard let text = TextUtil.decodeText(slice) else { return [] }

        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.hasPrefix("{") || trimmed.hasPrefix("[") {
            if feed.url.contains("spaceflightnewsapi") { return SolarNewsEngine.parseSpaceflightJSON(text, category: feed.category) }
            if feed.url.contains("hn.algolia") { return SolarNewsEngine.parseHNAJSON(text, category: feed.category) }
            if feed.url.contains("gdeltproject") { return SolarNewsEngine.parseGDELTJSON(text, category: feed.category) }
            return []
        }
        return SolarNewsEngine.parseRSS(text, feed: feed, limit: 14)
    }

    // MARK: - RSS / Atom parsing

    private static let itemRegex = try! NSRegularExpression(pattern: "<(?:item|entry)\\b[^>]*>([\\s\\S]*?)</(?:item|entry)>", options: [.caseInsensitive])
    private static let mediaRegex = try! NSRegularExpression(pattern: "<(?:media:content|media:thumbnail|enclosure)\\b[^>]*\\burl\\s*=\\s*[\"']([^\"']+)[\"']", options: [.caseInsensitive])

    public static func parseRSS(_ xml: String, feed: NewsSourceFeed, limit: Int = 12) -> [NewsArticle] {
        let ns = xml as NSString
        var out: [NewsArticle] = []
        for m in itemRegex.matches(in: xml, options: [], range: NSRange(location: 0, length: ns.length)) {
            if out.count >= limit { break }
            let block = ns.substring(with: m.range(at: 1))
            let title = clean(tag(block, "title"))
            var link = clean(tag(block, "link"))
            if link.isEmpty, let href = attr(block, tag: "link", attr: "href") { link = href }
            if link.isEmpty, let guid = tag(block, "guid"), TextUtil.isHTTPURL(guid) { link = guid }
            if title.isEmpty || !TextUtil.isHTTPURL(link) { continue }
            let descRaw = firstNonEmpty([tag(block, "description"), tag(block, "summary"), tag(block, "content:encoded"), tag(block, "content")])
            let snippet = TextUtil.truncate(TextUtil.normalizeWhitespace(TextUtil.stripHTML(stripCDATA(descRaw))), 220)
            let dateRaw = firstNonEmpty([tag(block, "pubDate"), tag(block, "published"), tag(block, "updated"), tag(block, "dc:date")])
            let published = parseDate(dateRaw)
            var image: String? = nil
            if let mm = mediaRegex.firstMatch(in: block, options: [], range: NSRange(location: 0, length: (block as NSString).length)) {
                let u = (block as NSString).substring(with: mm.range(at: 1))
                if TextUtil.isHTTPURL(u) { image = u }
            }
            let source = clean(tag(block, "source")).isEmpty ? feed.name : clean(tag(block, "source"))
            let host = TextUtil.domainOf(link)
            out.append(NewsArticle(title: title, url: link, source: source, category: feed.category, snippet: snippet,
                                   imageURL: image, publishedAt: published, domain: host))
        }
        return out
    }

    private static func clean(_ s: String) -> String {
        TextUtil.normalizeWhitespace(TextUtil.decodeEntities(stripCDATA(s)))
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
        return TextUtil.decodeEntities(ns.substring(with: m.range(at: 1)))
    }

    private static func firstNonEmpty(_ list: [String]) -> String {
        list.first { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty } ?? ""
    }

    private static let dateFormats = [
        "EEE, dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm Z", "EEE, d MMM yyyy HH:mm:ss Z",
        "yyyy-MM-dd'T'HH:mm:ssZ", "yyyy-MM-dd'T'HH:mm:ss.SSSZ", "yyyy-MM-dd'T'HH:mm:ssXXXXX", "yyyy-MM-dd HH:mm:ss"
    ]

    public static func parseDate(_ raw: String) -> Date? {
        let s = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if s.isEmpty { return nil }
        for fmt in dateFormats {
            let f = DateFormatter()
            f.locale = Locale(identifier: "en_US_POSIX")
            f.dateFormat = fmt
            if let d = f.date(from: s) { return d }
        }
        if let d = ISO8601DateFormatter().date(from: s) { return d }
        return nil
    }

    // MARK: - JSON sources

    public static func parseSpaceflightJSON(_ json: String, category: String = NewsCategories.science) -> [NewsArticle] {
        guard let data = json.data(using: .utf8), let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let results = root["results"] as? [[String: Any]] else { return [] }
        var out: [NewsArticle] = []
        for r in results {
            guard let title = r["title"] as? String, let url = r["url"] as? String, TextUtil.isHTTPURL(url) else { continue }
            let site = (r["news_site"] as? String) ?? "Spaceflight News"
            let summary = (r["summary"] as? String) ?? ""
            let image = (r["image_url"] as? String)
            let published = parseDate((r["published_at"] as? String) ?? "")
            out.append(NewsArticle(title: title, url: url, source: site, category: category, snippet: TextUtil.truncate(summary, 200),
                                   imageURL: image, publishedAt: published, domain: TextUtil.domainOf(url)))
        }
        return out
    }

    public static func parseHNAJSON(_ json: String, category: String = NewsCategories.technology) -> [NewsArticle] {
        guard let data = json.data(using: .utf8), let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let hits = root["hits"] as? [[String: Any]] else { return [] }
        var out: [NewsArticle] = []
        for h in hits {
            guard let title = h["title"] as? String else { continue }
            var url = (h["url"] as? String) ?? ""
            if url.isEmpty, let oid = h["objectID"] as? String { url = "https://news.ycombinator.com/item?id=\(oid)" }
            if !TextUtil.isHTTPURL(url) { continue }
            let points = (h["points"] as? Int) ?? 0
            let comments = (h["num_comments"] as? Int) ?? 0
            let published = parseDate((h["created_at"] as? String) ?? "")
            out.append(NewsArticle(title: title, url: url, source: "Hacker News", category: category,
                                   snippet: "\(points) points · \(comments) comments", imageURL: nil, publishedAt: published, domain: TextUtil.domainOf(url)))
        }
        return out
    }

    public static func parseGDELTJSON(_ json: String, category: String = NewsCategories.top) -> [NewsArticle] {
        guard let data = json.data(using: .utf8), let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let arts = root["articles"] as? [[String: Any]] else { return [] }
        var out: [NewsArticle] = []
        for a in arts {
            guard let title = a["title"] as? String, let url = a["url"] as? String, TextUtil.isHTTPURL(url) else { continue }
            let source = (a["domain"] as? String) ?? TextUtil.domainOf(url)
            let published = parseDate((a["seendate"] as? String) ?? "")
            out.append(NewsArticle(title: title, url: url, source: source, category: category, snippet: "", imageURL: (a["socialimage"] as? String),
                                   publishedAt: published, domain: TextUtil.domainOf(url)))
        }
        return out
    }

    // MARK: - Merge / rank / search

    /// Round-robin mix of per-feed lists so no single feed dominates, then dedupe + rank.
    public static func mergeFeeds(_ perFeed: [[NewsArticle]], category: String) -> [NewsArticle] {
        var mixed: [NewsArticle] = []
        var i = 0
        while true {
            var added = false
            for list in perFeed where i < list.count {
                mixed.append(list[i])
                added = true
            }
            if !added { break }
            i += 1
        }
        return dedupeAndRank(mixed, now: Date(), total: poolMax, perSource: maxPerSource)
    }

    /// Cross-source dedupe + smart ranking: canonical-URL dedupe (preferring direct publisher URLs),
    /// near-duplicate headline filter, freshness order and a tiered per-publisher cap.
    public static func dedupeAndRank(_ articles: [NewsArticle], now: Date = Date(), total: Int = 180, perSource: Int = 5) -> [NewsArticle] {
        if articles.isEmpty || total <= 0 { return [] }
        var byKey: [String: NewsArticle] = [:]
        var order: [String] = []
        for a in articles {
            let k = canonicalURL(a.url)
            if k.isEmpty { continue }
            if let cur = byKey[k] {
                if isWrapperURL(cur.url) && !isWrapperURL(a.url) { byKey[k] = a }
                else if cur.publishedAt == nil && a.publishedAt != nil { byKey[k] = a }
                else if (cur.imageURL ?? "").isEmpty && !(a.imageURL ?? "").isEmpty && !isWrapperURL(cur.url) { byKey[k] = a }
            } else {
                byKey[k] = a
                order.append(k)
            }
        }
        let base = order.compactMap { byKey[$0] }
        let sorted = base.sorted { a, b in
            let da = a.publishedAt ?? .distantPast
            let db = b.publishedAt ?? .distantPast
            if da != db { return da > db }
            return a.title.lowercased() < b.title.lowercased()
        }
        var seenTitles: [Set<String>] = []
        var perSourceCount: [String: Int] = [:]
        var out: [NewsArticle] = []
        for a in sorted {
            if out.count >= 36 && (perSourceCount[sourceKey(a)] ?? 0) >= 3 { continue }
            if out.count >= 120 && (perSourceCount[sourceKey(a)] ?? 0) >= perSource { continue }
            let tokens = titleTokens(a.title)
            if tokens.count >= 3, seenTitles.contains(where: { other in
                let overlap = tokens.intersection(other).count
                return overlap >= max(3, Int(Double(min(tokens.count, other.count)) * 0.7))
            }) { continue }
            seenTitles.append(tokens)
            let key = sourceKey(a)
            perSourceCount[key, default: 0] += 1
            if (perSourceCount[key] ?? 0) > perSource { continue }
            out.append(a)
            if out.count >= total { break }
        }
        return out
    }

    private static func sourceKey(_ a: NewsArticle) -> String {
        let s = a.source.lowercased().trimmingCharacters(in: .whitespaces)
        return s.isEmpty ? TextUtil.domainOf(a.url) : s
    }

    private static func titleTokens(_ title: String) -> Set<String> {
        let stop: Set<String> = ["the", "and", "for", "with", "that", "this", "from", "into", "after", "over", "will", "has", "have", "are", "was", "its", "new", "says", "amid", "about", "more", "than"]
        let words = title.lowercased().split(whereSeparator: { !$0.isLetter && !$0.isNumber }).map(String.init)
        return Set(words.filter { $0.count >= 3 && !stop.contains($0) })
    }

    public static func filterByCategory(_ articles: [NewsArticle], category: String) -> [NewsArticle] {
        let c = NewsCategories.normalize(category)
        return articles.filter { NewsCategories.normalize($0.category) == c }
    }

    /// Case-insensitive search across headline, source and summary (all terms must match).
    public static func search(_ articles: [NewsArticle], query: String) -> [NewsArticle] {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if q.isEmpty { return articles }
        let terms = q.split(whereSeparator: { $0 == " " }).map(String.init).filter { !$0.isEmpty }
        return articles.filter { a in
            let hay = (a.title + " " + a.source + " " + a.snippet).lowercased()
            return terms.allSatisfy { hay.contains($0) }
        }
    }

    // MARK: - Cache

    private func cacheKey(category: String, query: String) -> String {
        let slug = query.isEmpty ? category : "search-" + String(SolarNewsEngine.idForURL(query))
        return "news-" + slug + ".json"
    }

    private func loadCache(key: String) -> NewsFetchResult? {
        guard let dir = cacheDirectory else { return nil }
        let url = dir.appendingPathComponent(key)
        guard let data = try? Data(contentsOf: url) else { return nil }
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        return try? decoder.decode(NewsFetchResult.self, from: data)
    }

    private func saveCache(key: String, result: NewsFetchResult) {
        guard let dir = cacheDirectory else { return }
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        if let data = try? encoder.encode(result) {
            try? data.write(to: dir.appendingPathComponent(key), options: .atomic)
        }
    }
}
