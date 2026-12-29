// Solar for macOS 6.0.0 — Curated global news: 523 publisher feeds across 8 categories and 6 regions,
// real RSS/Atom/JSON fetching, offline cache, search and a clean reader.
// Parity with Solar for Windows 6.0.0 NewsEngine.cs + NewsEngine.Parsing.cs.
import Foundation
#if canImport(FoundationXML)
import FoundationXML
#endif
import CryptoKit

public struct NewsException: Error, LocalizedError, Sendable {
    public let code: String
    public let message: String
    public var errorDescription: String? { message }
    public init(_ code: String, _ message: String) {
        self.code = code
        self.message = message
    }
}

public final class NewsEngine: @unchecked Sendable {
    private let session: URLSession
    private let cacheDir: URL?

    public init(cacheDir: URL? = AppPaths.cacheDir) {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 14
        config.timeoutIntervalForResource = 25
        config.httpAdditionalHeaders = ["User-Agent": "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Solar/6.0 Safari/537.36"]
        self.session = URLSession(configuration: config)
        self.cacheDir = cacheDir
    }

    public static let regions: [(key: String, label: String)] = [
        ("global", "Global"), ("americas", "Americas"), ("europe", "Europe"),
        ("mena", "Middle East"), ("apac", "Asia-Pacific"), ("africa", "Africa"),
    ]

    public static let categories: [(key: String, label: String)] = [
        ("top", "Top"), ("world", "World"), ("technology", "Tech"), ("business", "Business"),
        ("science", "Science"), ("sports", "Sports"), ("health", "Health"), ("culture", "Culture"),
    ]

    public static let worldRegions = ["global", "europe", "americas", "mena", "apac", "africa"]

    public static func regionLabel(_ key: String) -> String {
        regions.first(where: { $0.key == key })?.label ?? "Global"
    }

    public static func categoryLabel(_ key: String) -> String {
        categories.first(where: { $0.key == key })?.label ?? "Top"
    }

    public static func selectFeeds(category: String, region: String) -> [NewsFeedDef] {
        let enabled = NewsCatalog.feeds.filter { $0.enabled }
        var q: [NewsFeedDef]
        if category != "top" && category != "all" {
            q = enabled.filter { $0.category == category }
        } else {
            q = enabled.filter { $0.category == "top" || $0.category == "world" }
        }
        if region != "global" && region != "all" {
            q = q.filter { $0.region == region }
        }
        var list = q
        // Solar 4.1.0 — balanced global feed across ALL 523 sources: round-robin across the six
        // world regions so every batch mixes Europe, Americas, MENA, Asia-Pacific, Africa and
        // global feeds instead of letting one region fill the whole list.
        if region == "global" {
            let buckets: [[NewsFeedDef]] = worldRegions
                .map { r in list.filter { $0.region == r }.sorted { $0.id < $1.id } }
                .filter { !$0.isEmpty }
            var mixed: [NewsFeedDef] = []
            var round = 0
            var added = true
            while added {
                added = false
                for b in buckets {
                    if round < b.count {
                        mixed.append(b[round])
                        added = true
                    }
                }
                round += 1
            }
            list = mixed
        }
        return Array(list.prefix(36))
    }

    public func fetch(category: String, region: String, limit: Int = 40) async -> NewsBatch {
        let feeds = NewsEngine.selectFeeds(category: category, region: region)
        var results: [NewsArticle] = []
        var okFeeds: [(feed: NewsFeedDef, count: Int)] = []
        var ok = 0

        // Bounded concurrency (8 at a time) keeps memory and sockets calm.
        var index = 0
        while index < feeds.count {
            let chunk = Array(feeds[index..<min(index + 8, feeds.count)])
            index += 8
            await withTaskGroup(of: (NewsFeedDef, [NewsArticle]).self) { group in
                for feed in chunk {
                    group.addTask { [self] in
                        await fetchFeed(feed)
                    }
                }
                for await (feed, items) in group {
                    if !items.isEmpty {
                        ok += 1
                        okFeeds.append((feed, items.count))
                        results.append(contentsOf: items)
                    }
                }
            }
        }

        var merged = NewsEngine.dedupe(results)
        merged.sort { ($0.published ?? .distantPast) > ($1.published ?? .distantPast) }
        merged = Array(merged.prefix(limit))
        var byPublisher: [String: (feed: NewsFeedDef, count: Int)] = [:]
        for entry in okFeeds {
            if var existing = byPublisher[entry.feed.publisher] {
                existing.count += entry.count
                byPublisher[entry.feed.publisher] = existing
            } else {
                byPublisher[entry.feed.publisher] = entry
            }
        }
        let reporting = byPublisher.values.sorted { $0.count > $1.count }.map { $0.feed }

        if ok == 0 {
            let cached = loadCache(category: category, region: region)
            if !cached.isEmpty {
                let cachedReporting = Set(cached.map { $0.publisher }).map { pub -> NewsFeedDef in
                    NewsCatalog.feeds.first(where: { $0.publisher == pub })
                        ?? NewsFeedDef(id: pub, publisher: pub, title: pub, domain: "", url: "", category: category, region: region)
                }
                return NewsBatch(articles: Array(cached.prefix(limit)), feedsQueried: feeds.count, feedsOk: 0,
                                 reporting: cachedReporting, fetchedAt: Date(), live: false)
            }
            return NewsBatch(articles: [], feedsQueried: feeds.count, feedsOk: 0, reporting: [], fetchedAt: Date(), live: false)
        }

        saveCache(category: category, region: region, articles: merged)
        return NewsBatch(articles: merged, feedsQueried: feeds.count, feedsOk: ok, reporting: reporting, fetchedAt: Date(), live: true)
    }

    private func fetchFeed(_ feed: NewsFeedDef) async -> (NewsFeedDef, [NewsArticle]) {
        guard let url = URL(string: feed.url) else { return (feed, []) }
        var request = URLRequest(url: url)
        request.timeoutInterval = 12
        request.setValue("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Solar/6.0 Safari/537.36", forHTTPHeaderField: "User-Agent")
        do {
            let (data, response) = try await session.data(for: request)
            guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else { return (feed, []) }
            let body = String(data: data, encoding: .utf8) ?? String(data: data, encoding: .isoLatin1) ?? ""
            let items = Array(NewsEngine.parseFeed(body, feed: feed).prefix(4))
            return (feed, items)
        } catch {
            return (feed, [])
        }
    }

    public func search(query: String, region: String, limit: Int = 30) async -> NewsBatch {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        if q.isEmpty { return await fetch(category: "top", region: region, limit: limit) }
        var all: [NewsArticle] = []
        let encoded = q.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? q
        let urlString = "https://www.bing.com/news/search?q=\(encoded)&format=RSS&setmkt=en-US&setlang=en"
        if let url = URL(string: urlString) {
            var request = URLRequest(url: url)
            request.timeoutInterval = 12
            if let (data, response) = try? await session.data(for: request),
               let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) {
                let body = String(data: data, encoding: .utf8) ?? ""
                let feed = NewsFeedDef(id: "bing-news", publisher: "Bing News", title: "Web search", domain: "bing.com",
                                       url: urlString, category: "top", region: region)
                var items = NewsEngine.parseFeed(body, feed: feed)
                for i in items.indices { items[i].category = "search" }
                all.append(contentsOf: items)
            }
        }
        // also match against the offline cache
        for cached in loadCache(category: "top", region: region) {
            if (cached.title + " " + cached.summary).lowercased().contains(q.lowercased()) {
                all.append(cached)
            }
        }
        let merged = Array(NewsEngine.dedupe(all).prefix(limit))
        var seen = Set<String>()
        var reporting: [NewsFeedDef] = []
        for a in merged where seen.insert(a.publisher).inserted {
            reporting.append(NewsFeedDef(id: a.publisher, publisher: a.publisher, title: a.publisher, domain: "", url: "", category: "top", region: region))
        }
        return NewsBatch(articles: merged, feedsQueried: 1, feedsOk: merged.isEmpty ? 0 : 1,
                         reporting: reporting, fetchedAt: Date(), live: !merged.isEmpty)
    }

    public func readArticle(_ article: NewsArticle) async throws -> ReaderContent {
        if article.url.trimmingCharacters(in: .whitespaces).isEmpty {
            throw NewsException("no-url", "This story has no link to read.")
        }
        guard let url = URL(string: article.url) else {
            throw NewsException("no-url", "This story has no valid link to read.")
        }
        var request = URLRequest(url: url)
        request.timeoutInterval = 15
        do {
            let (data, response) = try await session.data(for: request)
            let code = (response as? HTTPURLResponse)?.statusCode ?? 0
            if !(200..<300).contains(code) {
                throw NewsException("http", "The publisher returned \(code).")
            }
            let html = String(data: data, encoding: .utf8) ?? String(data: data, encoding: .isoLatin1) ?? ""
            var r = NewsEngine.extractReadable(html)
            if r.title.trimmingCharacters(in: .whitespaces).isEmpty { r.title = article.title }
            if r.site.trimmingCharacters(in: .whitespaces).isEmpty { r.site = article.publisher }
            return r
        } catch let err as NewsException {
            throw err
        } catch {
            throw NewsException("unreachable", "The page could not be reached: \(error.localizedDescription)")
        }
    }

    private static let htmlTitleRx = RegexBox("<title[^>]*>([\\s\\S]*?)</title>", [.caseInsensitive])
    private static let ogTitleRx = RegexBox("<meta[^>]+property=[\"']og:title[\"'][^>]+content=[\"']([^\"']+)[\"']", [.caseInsensitive])
    private static let authorRx = RegexBox("<meta[^>]+name=[\"']author[\"'][^>]+content=[\"']([^\"']+)[\"']", [.caseInsensitive])
    private static let siteRx = RegexBox("<meta[^>]+property=[\"']og:site_name[\"'][^>]+content=[\"']([^\"']+)[\"']", [.caseInsensitive])
    private static let dropBlocksRx = RegexBox("<(script|style|noscript|nav|header|footer|aside|form|svg|iframe)[\\s\\S]*?</\\1>", [.caseInsensitive])
    private static let paragraphRx = RegexBox("<p[^>]*>([\\s\\S]*?)</p>", [.caseInsensitive])
    private static let anyTagRx = RegexBox("<[^>]+>")
    private static let wsRx = RegexBox("\\s+")

    public static func extractReadable(_ html: String) -> ReaderContent {
        var title = ""
        if let m = htmlTitleRx.firstMatch(html) {
            title = TextUtil.normalizeWhitespace(HtmlEntities.decode(htmlTitleRx.group(m, 1, in: html)))
        }
        if let og = ogTitleRx.firstMatch(html) {
            title = HtmlEntities.decode(ogTitleRx.group(og, 1, in: html)).trimmingCharacters(in: .whitespaces)
        }
        var byline = ""
        if let am = authorRx.firstMatch(html) {
            byline = HtmlEntities.decode(authorRx.group(am, 1, in: html)).trimmingCharacters(in: .whitespaces)
        }
        var site = ""
        if let sm = siteRx.firstMatch(html) {
            site = HtmlEntities.decode(siteRx.group(sm, 1, in: html)).trimmingCharacters(in: .whitespaces)
        }
        var body = dropBlocksRx.replace(html, with: " ")
        var paragraphs: [String] = []
        for m in paragraphRx.allMatches(body) {
            let inner = paragraphRx.group(m, 1, in: body)
            let text = TextUtil.normalizeWhitespace(TextUtil.htmlToText(inner))
            if text.count >= 40 { paragraphs.append(text) }
        }
        if paragraphs.isEmpty {
            let plain = TextUtil.normalizeWhitespace(TextUtil.htmlToText(body))
            if !plain.isEmpty { paragraphs.append(TextUtil.truncate(plain, 2000)) }
        }
        var seen = Set<String>()
        var unique: [String] = []
        for p in paragraphs where seen.insert(p).inserted {
            unique.append(TextUtil.truncate(p, 1200))
            if unique.count >= 24 { break }
        }
        body = ""
        return ReaderContent(title: title, byline: byline, site: site, paragraphs: unique)
    }

    /* ------------------------------------------------------------------ feed parsing */

    public static func parseFeed(_ content: String, feed: NewsFeedDef) -> [NewsArticle] {
        if content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return [] }
        let text = content.trimmingCharacters(in: CharacterSet(charactersIn: "\u{FEFF} \r\n\t"))
        if text.hasPrefix("{") { return parseJsonFeed(text, feed: feed) }
        if let items = parseXMLFeed(text, feed: feed), !items.isEmpty { return items }
        return parseByRegex(text, feed: feed)
    }

    private static func articleFrom(feed: NewsFeedDef, title rawTitle: String, link rawLink: String,
                                    summary rawSummary: String, content: String, dateStr: String,
                                    image: String?, author rawAuthor: String) -> NewsArticle? {
        let title = TextUtil.normalizeWhitespace(TextUtil.decodeXmlEntities(rawTitle))
        if title.isEmpty { return nil }
        var link = rawLink.trimmingCharacters(in: .whitespacesAndNewlines)
        if link.hasPrefix("<") { link = "" }
        let summary = TextUtil.normalizeWhitespace(TextUtil.htmlToText(rawSummary))
        let published = parseDate(dateStr)
        let author = TextUtil.normalizeWhitespace(rawAuthor)
        let key = link.isEmpty ? title : link
        var a = NewsArticle()
        a.id = feed.id + "-" + hash8(key)
        a.title = TextUtil.truncate(title, 220)
        a.summary = TextUtil.truncate(summary, 320)
        a.url = link
        a.publisher = feed.publisher
        a.feedId = feed.id
        a.category = feed.category
        a.region = feed.region
        a.published = published
        a.imageUrl = image
        a.domain = feed.domain
        a.content = content
        a.author = author.isEmpty ? nil : author
        return a
    }

    private static func parseXMLFeed(_ text: String, feed: NewsFeedDef) -> [NewsArticle]? {
        let parser = FeedXMLParser()
        let ok = parser.parse(text)
        if !ok && parser.items.isEmpty {
            // Second chance: strip control characters and escape bare ampersands, then re-parse.
            let cleaned = RegexBox("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]").replace(text, with: "")
            let escaped = RegexBox("&(?!(amp|lt|gt|quot|apos|#\\d+|#x[0-9a-fA-F]+);)").replace(cleaned, with: "&amp;")
            let retry = FeedXMLParser()
            let ok2 = retry.parse(escaped)
            if !ok2 && retry.items.isEmpty { return nil }
            return buildArticles(retry.items, feed: feed)
        }
        if parser.items.isEmpty { return nil }
        return buildArticles(parser.items, feed: feed)
    }

    private static func buildArticles(_ items: [[String: String]], feed: NewsFeedDef) -> [NewsArticle] {
        var list: [NewsArticle] = []
        for item in items {
            let title = item["title"] ?? ""
            var link = (item["link"] ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            if link.isEmpty { link = (item["linkHref"] ?? "").trimmingCharacters(in: .whitespacesAndNewlines) }
            if link.isEmpty { link = item["guid"] ?? "" }
            let rawSummary = firstNonEmpty([item["description"], item["summary"], item["content"]])
            let contentEncoded = item["encoded"] ?? ""
            var summary = HtmlEntities.decode(rawSummary)
            if TextUtil.normalizeWhitespace(TextUtil.htmlToText(summary)).isEmpty {
                summary = contentEncoded
            }
            let dateStr = firstNonEmpty([item["pubDate"], item["published"], item["updated"], item["date"]])
            var image: String? = nil
            if let enc = item["enclosureUrl"], !enc.isEmpty {
                let type = item["enclosureType"] ?? ""
                if type.lowercased().hasPrefix("image") || RegexBox("\\.(jpe?g|png|webp|gif)(\\?|$)", [.caseInsensitive]).matches(enc) {
                    image = enc
                }
            }
            if image == nil, let media = item["mediaUrl"], !media.isEmpty { image = media }
            if image == nil {
                let combined = rawSummary + " " + contentEncoded
                if let m = RegexBox("<img[^>]+src=[\"']([^\"']+)[\"']", [.caseInsensitive]).firstMatch(combined) {
                    image = RegexBox("<img[^>]+src=[\"']([^\"']+)[\"']", [.caseInsensitive]).group(m, 1, in: combined)
                }
            }
            let author = firstNonEmpty([item["creator"], item["author"]])
            if let article = articleFrom(feed: feed, title: title, link: link, summary: summary,
                                         content: contentEncoded, dateStr: dateStr, image: image, author: author) {
                list.append(article)
            }
        }
        return list
    }

    private static func firstNonEmpty(_ values: [String?]) -> String {
        for v in values {
            if let v = v, !v.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return v }
        }
        return ""
    }

    private static func parseJsonFeed(_ json: String, feed: NewsFeedDef) -> [NewsArticle] {
        var list: [NewsArticle] = []
        guard let data = json.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let items = root["items"] as? [[String: Any]] else { return list }
        func s(_ dict: [String: Any], _ key: String) -> String { (dict[key] as? String) ?? "" }
        for it in items {
            let title = TextUtil.normalizeWhitespace(s(it, "title"))
            if title.isEmpty { continue }
            var link = s(it, "url")
            if link.isEmpty { link = s(it, "external_url") }
            let raw = firstNonEmpty([s(it, "summary"), s(it, "content_text"), s(it, "content_html")])
            let summary = TextUtil.normalizeWhitespace(TextUtil.htmlToText(raw))
            let dateStr = s(it, "date_published").isEmpty ? s(it, "date_modified") : s(it, "date_published")
            var image = s(it, "image").isEmpty ? s(it, "banner_image") : s(it, "image")
            if image.isEmpty, let imObj = it["image"] as? [String: Any] { image = s(imObj, "url") }
            var author = s(it, "author")
            if author.isEmpty, let authors = it["authors"] as? [[String: Any]], let first = authors.first {
                author = s(first, "name")
            }
            if let a = articleFrom(feed: feed, title: title, link: link, summary: summary, content: "",
                                   dateStr: dateStr, image: image.isEmpty ? nil : image, author: author) {
                list.append(a)
            }
        }
        return list
    }

    private static func parseByRegex(_ text: String, feed: NewsFeedDef) -> [NewsArticle] {
        var list: [NewsArticle] = []
        let blockRx = RegexBox("<(item|entry)\\b[\\s\\S]*?</\\1>", [.caseInsensitive])
        for m in blockRx.allMatches(text) {
            let block = blockRx.group(m, 0, in: text)
            func tag(_ name: String) -> String {
                let rx = RegexBox("<\(name)[^>]*>([\\s\\S]*?)</\(name)>", [.caseInsensitive])
                guard let mm = rx.firstMatch(block) else { return "" }
                var v = rx.group(mm, 1, in: block)
                if let cdata = RegexBox("^\\s*<!\\[CDATA\\[([\\s\\S]*?)\\]\\]>\\s*$").firstMatch(v) {
                    v = RegexBox("^\\s*<!\\[CDATA\\[([\\s\\S]*?)\\]\\]>\\s*$").group(cdata, 1, in: v)
                }
                return v
            }
            let title = TextUtil.normalizeWhitespace(TextUtil.decodeXmlEntities(tag("title")))
            if title.isEmpty { continue }
            var link = tag("link").trimmingCharacters(in: .whitespacesAndNewlines)
            if link.hasPrefix("<") { link = "" }
            if link.isEmpty, let lm = RegexBox("<link[^>]+href=[\"']([^\"']+)[\"']", [.caseInsensitive]).firstMatch(block) {
                link = RegexBox("<link[^>]+href=[\"']([^\"']+)[\"']", [.caseInsensitive]).group(lm, 1, in: block)
            }
            let rawSummary = tag("description").isEmpty ? tag("summary") : tag("description")
            let summary = TextUtil.normalizeWhitespace(TextUtil.htmlToText(rawSummary))
            let dateStr = !tag("pubDate").isEmpty ? tag("pubDate") : (!tag("updated").isEmpty ? tag("updated") : tag("published"))
            var image: String? = nil
            if let im = RegexBox("<enclosure[^>]+url=[\"']([^\"']+)[\"']", [.caseInsensitive]).firstMatch(block) {
                image = RegexBox("<enclosure[^>]+url=[\"']([^\"']+)[\"']", [.caseInsensitive]).group(im, 1, in: block)
            }
            if let a = articleFrom(feed: feed, title: title, link: link, summary: summary, content: "",
                                   dateStr: dateStr, image: image, author: "") {
                list.append(a)
            }
        }
        return list
    }

    public static func parseDate(_ s: String?) -> Date? {
        guard let raw = s?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else { return nil }
        let iso = ISO8601DateFormatter()
        iso.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let d = iso.date(from: raw) { return d }
        iso.formatOptions = [.withInternetDateTime]
        if let d = iso.date(from: raw) { return d }
        let formats = [
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEE, dd MMM yyyy HH:mm:ss 'GMT'",
            "yyyy-MM-dd'T'HH:mm:ssZ",
            "yyyy-MM-dd'T'HH:mm:ssZZZZZ",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd",
        ]
        for fmt in formats {
            let f = DateFormatter()
            f.locale = Locale(identifier: "en_US_POSIX")
            f.timeZone = TimeZone(identifier: "GMT")
            f.dateFormat = fmt
            if let d = f.date(from: raw) { return d }
        }
        return nil
    }

    public static func hash8(_ s: String) -> String {
        let digest = SHA256.hash(data: Data(s.utf8))
        return digest.prefix(4).map { String(format: "%02x", $0) }.joined()
    }

    public static func dedupe(_ items: [NewsArticle]) -> [NewsArticle] {
        var seenTitles = Set<String>()
        var seenUrls = Set<String>()
        var result: [NewsArticle] = []
        let nonWord = RegexBox("[^\\p{L}\\p{N}]+")
        for a in items {
            let normTitle = nonWord.replace(a.title.lowercased(), with: " ").trimmingCharacters(in: .whitespaces)
            if normTitle.isEmpty { continue }
            if !a.url.isEmpty && !seenUrls.insert(a.url).inserted { continue }
            if !seenTitles.insert(normTitle).inserted { continue }
            result.append(a)
        }
        return result
    }

    /* ------------------------------------------------------------------ offline cache */

    private func cachePath(category: String, region: String) -> URL? {
        cacheDir?.appendingPathComponent("news-\(category)-\(region).json")
    }

    private func loadCache(category: String, region: String) -> [NewsArticle] {
        guard let path = cachePath(category: category, region: region),
              let data = try? Data(contentsOf: path) else { return [] }
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        guard let cached = try? decoder.decode([NewsArticleCache].self, from: data) else { return [] }
        return cached.map { $0.article() }
    }

    private func saveCache(category: String, region: String, articles: [NewsArticle]) {
        guard let path = cachePath(category: category, region: region) else { return }
        let cached = articles.prefix(60).map { NewsArticleCache(article: $0) }
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        guard let data = try? encoder.encode(Array(cached)) else { return }
        try? FileManager.default.createDirectory(at: path.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: path, options: .atomic)
    }
}

// MARK: - XMLParser delegate for RSS / Atom feeds

private final class FeedXMLParser: NSObject, XMLParserDelegate {
    var items: [[String: String]] = []
    private var current: [String: String]?
    private var currentElement = ""
    private var textBuffer = ""

    func parse(_ input: String) -> Bool {
        guard let data = input.data(using: .utf8) else { return false }
        let parser = XMLParser(data: data)
        parser.delegate = self
        parser.shouldResolveExternalEntities = false
        return parser.parse()
    }

    func parser(_ parser: XMLParser, didStartElement elementName: String, namespaceURI: String?,
                qualifiedName qName: String?, attributes attributeDict: [String: String] = [:]) {
        let name = localName(elementName)
        currentElement = name
        textBuffer = ""
        if name == "item" || name == "entry" {
            current = [:]
            return
        }
        guard current != nil else { return }
        switch name {
        case "link":
            if let href = attributeDict["href"], !href.isEmpty, current?["linkHref"] == nil {
                current?["linkHref"] = href
            }
        case "enclosure":
            if let url = attributeDict["url"] { current?["enclosureUrl"] = url }
            if let type = attributeDict["type"] { current?["enclosureType"] = type }
        case "content", "thumbnail":
            if let url = attributeDict["url"], !url.isEmpty, current?["mediaUrl"] == nil {
                current?["mediaUrl"] = url
            }
        default:
            break
        }
    }

    func parser(_ parser: XMLParser, foundCharacters string: String) {
        textBuffer += string
    }

    func parser(_ parser: XMLParser, foundCDATA CDATABlock: Data) {
        if let s = String(data: CDATABlock, encoding: .utf8) {
            textBuffer += s
        }
    }

    func parser(_ parser: XMLParser, didEndElement elementName: String, namespaceURI: String?, qualifiedName qName: String?) {
        let name = localName(elementName)
        if name == "item" || name == "entry" {
            if let item = current { items.append(item) }
            current = nil
            textBuffer = ""
            return
        }
        guard current != nil else { textBuffer = ""; return }
        let text = textBuffer.trimmingCharacters(in: .whitespacesAndNewlines)
        if !text.isEmpty {
            switch name {
            case "title": current?["title"] = text
            case "link": if (current?["link"] ?? "").isEmpty { current?["link"] = text }
            case "description": current?["description"] = text
            case "summary": current?["summary"] = text
            case "content": if (current?["content"] ?? "").isEmpty { current?["content"] = text }
            case "encoded": current?["encoded"] = text
            case "pubDate", "published", "updated", "date":
                if (current?["pubDate"] ?? "").isEmpty { current?["pubDate"] = text }
                if (current?["published"] ?? "").isEmpty { current?["published"] = text }
            case "guid": current?["guid"] = text
            case "creator": current?["creator"] = text
            case "author": current?["author"] = text
            default: break
            }
        }
        textBuffer = ""
    }

    private func localName(_ name: String) -> String {
        if let colon = name.lastIndex(of: ":") {
            return String(name[name.index(after: colon)...])
        }
        return name
    }
}
