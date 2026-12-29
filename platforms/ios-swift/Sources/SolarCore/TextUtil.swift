// Solar for iOS 1.0.0 — shared text helpers (HTML cleaning, entities, markdown → plain speech,
// URL / domain extraction, query sanitizing, timestamps). Pure Foundation, unit-tested.
import Foundation

public enum TextUtil {

    /// Collapses all runs of whitespace into single spaces and trims.
    public static func normalizeWhitespace(_ text: String) -> String {
        text.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// Decodes the most common HTML / XML entities (including numeric ones).
    public static func decodeEntities(_ text: String) -> String {
        var s = text
        let named: [(String, String)] = [
            ("&amp;", "&"), ("&lt;", "<"), ("&gt;", ">"), ("&quot;", "\""), ("&apos;", "'"), ("&#39;", "'"),
            ("&nbsp;", " "), ("&mdash;", "—"), ("&ndash;", "–"), ("&hellip;", "…"), ("&rsquo;", "’"),
            ("&lsquo;", "‘"), ("&ldquo;", "“"), ("&rdquo;", "”"), ("&copy;", "©"), ("&middot;", "·")
        ]
        for (k, v) in named { s = s.replacingOccurrences(of: k, with: v) }
        // Numeric entities: &#123; and &#x1F600;
        if let rx = try? NSRegularExpression(pattern: "&#(x?[0-9A-Fa-f]{1,6});") {
            let ns = s as NSString
            let matches = rx.matches(in: s, options: [], range: NSRange(location: 0, length: ns.length))
            for m in matches.reversed() {
                let body = ns.substring(with: m.range(at: 1))
                let value: UInt32?
                if body.hasPrefix("x") || body.hasPrefix("X") { value = UInt32(body.dropFirst(), radix: 16) }
                else { value = UInt32(body) }
                if let value, let scalar = UnicodeScalar(value) {
                    s = (s as NSString).replacingCharacters(in: m.range, with: String(scalar))
                }
            }
        }
        return s
    }

    /// Removes HTML tags (and script/style blocks) and decodes entities → readable plain text.
    public static func stripHTML(_ html: String) -> String {
        var s = html
        s = s.replacingOccurrences(of: "(?is)<(script|style|noscript|svg|head)[^>]*>.*?</\\1>", with: " ", options: .regularExpression)
        s = s.replacingOccurrences(of: "(?i)<(br|/p|/div|/li|/h[1-6]|/tr)[^>]*>", with: "\n", options: .regularExpression)
        s = s.replacingOccurrences(of: "(?s)<[^>]+>", with: " ", options: .regularExpression)
        s = decodeEntities(s)
        s = s.replacingOccurrences(of: "[ \\t]+", with: " ", options: .regularExpression)
        s = s.replacingOccurrences(of: "\\n\\s*\\n+", with: "\n", options: .regularExpression)
        return s.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// Truncates to `limit` characters, cutting at a word boundary when possible.
    public static func truncate(_ text: String, _ limit: Int, ellipsis: Bool = true) -> String {
        if text.count <= limit { return text }
        let head = String(text.prefix(max(1, limit - (ellipsis ? 1 : 0))))
        if let cut = head.lastIndex(of: " "), head.distance(from: head.startIndex, to: cut) > limit * 6 / 10 {
            return String(head[..<cut]) + (ellipsis ? "…" : "")
        }
        return head + (ellipsis ? "…" : "")
    }

    /// Markdown → plain text suitable for AVSpeechSynthesizer.
    public static func stripMarkdownToPlain(_ text: String) -> String {
        var s = text
        s = s.replacingOccurrences(of: "```[\\s\\S]*?```", with: " code block. ", options: .regularExpression)
        s = s.replacingOccurrences(of: "`([^`]*)`", with: "$1", options: .regularExpression)
        s = s.replacingOccurrences(of: "!\\[([^\\]]*)\\]\\([^)]*\\)", with: "$1", options: .regularExpression)
        s = s.replacingOccurrences(of: "\\[([^\\]]*)\\]\\([^)]*\\)", with: "$1", options: .regularExpression)
        s = s.replacingOccurrences(of: "(?m)^\\s{0,3}(#{1,6}|>|[-*+]\\s|\\d+\\.\\s)\\s*", with: "", options: .regularExpression)
        s = s.replacingOccurrences(of: "[*_~|#>`]+", with: "", options: .regularExpression)
        s = s.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
        return s.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// Read-aloud helper (same contract as Tools.stripForSpeech in Solar Android).
    public static func stripForSpeech(_ text: String) -> String {
        stripMarkdownToPlain(text)
    }

    /// Splits text into speech-sized chunks (≤ max characters) at sentence boundaries.
    public static func splitForSpeech(_ text: String?, max: Int = 170) -> [String] {
        guard let text else { return [] }
        let clean = normalizeWhitespace(stripMarkdownToPlain(text))
        if clean.isEmpty { return [] }
        var chunks: [String] = []
        var current = ""
        for part in splitSentences(clean) {
            var s = part
            if s.count > max {
                if !current.isEmpty { chunks.append(current.trimmingCharacters(in: .whitespaces)); current = "" }
                var rest = s
                while rest.count > max {
                    let head = String(rest.prefix(max))
                    let cutIdx = head.lastIndex(of: " ")
                    let cut = cutIdx.map { head.distance(from: head.startIndex, to: $0) } ?? max
                    let useCut = cut < 60 ? max : cut
                    chunks.append(String(rest.prefix(useCut)).trimmingCharacters(in: .whitespaces))
                    rest = String(rest.dropFirst(useCut)).trimmingCharacters(in: .whitespaces)
                }
                s = rest
            }
            if current.count + 1 + s.count > max {
                if !current.isEmpty { chunks.append(current.trimmingCharacters(in: .whitespaces)) }
                current = s
            } else {
                current += current.isEmpty ? s : " " + s
            }
        }
        if !current.isEmpty { chunks.append(current.trimmingCharacters(in: .whitespaces)) }
        return Array(chunks.prefix(14))
    }

    public static func splitSentences(_ text: String) -> [String] {
        var result: [String] = []
        var current = ""
        for ch in text {
            current.append(ch)
            if ".!?;:".contains(ch) {
                result.append(current.trimmingCharacters(in: .whitespaces))
                current = ""
            }
        }
        if !current.trimmingCharacters(in: .whitespaces).isEmpty {
            result.append(current.trimmingCharacters(in: .whitespaces))
        }
        return result
    }

    // MARK: - URLs

    private static let urlRegex = try! NSRegularExpression(pattern: "https?://[^\\s<>\"'\\])]+", options: [.caseInsensitive])
    private static let bareDomainRegex = try! NSRegularExpression(pattern: "(?<![@\\w.-])(?:www\\.)?(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+(?:com|org|net|io|ai|dev|app|co|edu|gov|news|tech|info|me|tv|uk|de|fr|ir|jp|ca|au|ru|cn|es|it|nl|se|ch|be|eu|xyz|online|site|blog|us|to|gg|so)(?:/[^\\s<>\"'\\])]*)?", options: [.caseInsensitive])

    /// All http(s) URLs inside a message (deduplicated, in order).
    public static func extractURLs(from text: String) -> [String] {
        let ns = text as NSString
        var out: [String] = []
        for m in urlRegex.matches(in: text, options: [], range: NSRange(location: 0, length: ns.length)) {
            var raw = ns.substring(with: m.range)
            while let last = raw.last, ".,;:!?)".contains(last) { raw.removeLast() }
            if !out.contains(raw) { out.append(raw) }
        }
        return out
    }

    /// Up to 6 pasted links — http(s), www. or bare domains — found in the text.
    public static func extractLinks(from text: String, max: Int = 6) -> [String] {
        var out = extractURLs(from: text).filter { isHTTPURL($0) }
        let ns = text as NSString
        for m in bareDomainRegex.matches(in: text, options: [], range: NSRange(location: 0, length: ns.length)) {
            var raw = ns.substring(with: m.range)
            while let last = raw.last, ".,;:!?)".contains(last) { raw.removeLast() }
            let lower = raw.lowercased()
            if lower.hasSuffix(".png") || lower.hasSuffix(".jpg") || lower.hasSuffix(".jpeg") || lower.hasSuffix(".gif") || lower.hasSuffix(".webp") { continue }
            let full = raw.hasPrefix("http") ? raw : "https://" + raw
            if !out.contains(full) { out.append(full) }
            if out.count >= max { break }
        }
        return Array(out.prefix(max))
    }

    public static func isHTTPURL(_ raw: String?) -> Bool {
        guard let raw = raw?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else { return false }
        guard let url = URL(string: raw), let scheme = url.scheme?.lowercased(), scheme == "http" || scheme == "https" else { return false }
        return (url.host ?? "").contains(".")
    }

    /// Host without "www." for any URL.
    public static func domainOf(_ raw: String) -> String {
        guard let host = URL(string: raw)?.host?.lowercased() else { return "" }
        return host.hasPrefix("www.") ? String(host.dropFirst(4)) : host
    }

    /// Human title from a URL slug when no title is known.
    public static func titleFromURL(_ raw: String) -> String {
        guard let url = URL(string: raw) else { return raw }
        let host = url.host ?? ""
        let last = url.pathComponents.last(where: { !$0.isEmpty && $0 != "/" }) ?? ""
        let decoded = last.replacingOccurrences(of: "-", with: " ").replacingOccurrences(of: "_", with: " ")
            .replacingOccurrences(of: "\\.(html?|php|aspx?)$", with: "", options: .regularExpression)
            .trimmingCharacters(in: .whitespaces)
        if decoded.count >= 4 { return decoded.capitalized }
        return host
    }

    /// Favicon URL for a domain (small inline source badge).
    public static func faviconURL(for domain: String) -> String? {
        let host = domain.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if host.isEmpty { return nil }
        return "https://www.google.com/s2/favicons?domain=" + (host.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? host) + "&sz=64"
    }

    /// First message → short conversation title.
    public static func titleFromMessage(_ text: String) -> String {
        let clean = normalizeWhitespace(text)
        if clean.isEmpty { return "New chat" }
        return truncate(clean, 48)
    }

    /// Supports [Replying to You] / [Replying to Solar] quote headers (3.0.0).
    public static func splitReplyQuote(_ content: String) -> (quote: String?, body: String) {
        if content.hasPrefix("[Replying to ") {
            if let r = content.range(of: "\n\n") {
                let head = String(content[..<r.lowerBound])
                let body = String(content[r.upperBound...])
                let line = head.split(separator: "\n").first.map(String.init) ?? ""
                let q = line.replacingOccurrences(of: "[Replying to ", with: "").replacingOccurrences(of: "]", with: "")
                return (q, body)
            }
        }
        return (nil, content)
    }

    /// Formats an epoch-ms timestamp like Android Tools.formatTime ("HH:mm").
    public static func formatTime(_ date: Date) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "HH:mm"
        return f.string(from: date)
    }

    /// Decodes data → String trying UTF-8 first, then Latin-1, then Windows-1252.
    public static func decodeText(_ data: Data) -> String? {
        if let s = String(data: data, encoding: .utf8) { return s }
        if let s = String(data: data, encoding: .isoLatin1) { return s }
        let cp1252 = String.Encoding(rawValue: 0x80000632)
        return String(data: data, encoding: cp1252)
    }
}
