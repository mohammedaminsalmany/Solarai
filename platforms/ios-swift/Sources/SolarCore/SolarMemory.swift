// Solar for iOS 1.0.0 — on-device memory (Solar Android 2.9.8 SolarMemory.kt):
// up to 200 remembered facts and 80 chat summaries, "remember that…" / "forget that…" commands,
// BM25-like retrieval capped at 1,600 characters, secret scrubbing (API keys, OTPs, CVVs, card
// numbers, passwords) and no memory use in Anonymous (spy) chat mode.
import Foundation

public enum SolarMemoryService {

    public static let maxItems = 200
    public static let maxSummaries = 80
    public static let retrievalBudget = 1600
    public static let maxItemLength = 400

    // MARK: - Secret scrubbing

    private static let secretPatterns: [(String, String)] = [
        ("(?i)\\b(sk|pk|rk)-[A-Za-z0-9_\\-]{12,}\\b", "[redacted key]"),
        ("(?i)\\bgh[pousr]_[A-Za-z0-9]{16,}\\b", "[redacted key]"),
        ("\\bAIza[0-9A-Za-z_\\-]{20,}\\b", "[redacted key]"),
        ("(?i)\\bxox[baprs]-[A-Za-z0-9\\-]{10,}\\b", "[redacted key]"),
        ("(?i)\\bBearer\\s+[A-Za-z0-9._\\-]{12,}", "Bearer [redacted key]"),
        ("(?i)\\b(password|passcode|pwd)\\s*(?:is|:|=)\\s*\\S+", "[redacted password]"),
        ("(?i)\\b(cvv|cvc|cid)\\s*(?:is|:|=)?\\s*\\d{3,4}\\b", "[redacted CVV]"),
        ("(?i)\\b(otp|one[- ]time code|verification code|code)\\s*(?:is|:|=)?\\s*\\d{4,8}\\b", "[redacted code]"),
        ("\\b(?:\\d[ -]?){13,19}\\b", "[redacted card number]"),
        ("(?i)\\b\\d{4}[- ]?\\d{4}[- ]?\\d{4}[- ]?\\d{4}\\b", "[redacted card number]")
    ]

    /// Scrubs API keys, OTPs, CVVs, card numbers and passwords before anything is stored or sent.
    public static func scrubSecrets(_ text: String) -> String {
        var s = text
        for (pattern, replacement) in secretPatterns {
            s = s.replacingOccurrences(of: pattern, with: replacement, options: .regularExpression)
        }
        return s
    }

    // MARK: - remember / forget commands

    public enum Command: Equatable, Sendable {
        case remember(String)
        case forget(String)
    }

    private static let rememberRegex = try! NSRegularExpression(
        pattern: "^(?:please\\s+)?(?:remember|keep in mind|don't forget|do not forget|note)(?:\\s+that|\\s+this)?[:,]?\\s+(.{3,})$",
        options: [.caseInsensitive])
    private static let rememberFaRegex = try! NSRegularExpression(
        pattern: "^(?:یادت باشه|به خاطر بسپار|یادداشت کن)\\s*[:،]?\\s*(.{3,})$")
    private static let forgetRegex = try! NSRegularExpression(
        pattern: "^(?:please\\s+)?(?:forget|stop remembering|remove from memory)(?:\\s+that|\\s+about|\\s+this)?[:,]?\\s+(.{2,})$",
        options: [.caseInsensitive])
    private static let forgetFaRegex = try! NSRegularExpression(
        pattern: "^(?:فراموش کن|پاک کن)\\s*[:،]?\\s*(.{2,})$")

    /// Detects a memory command at the start of a user message.
    public static func parseCommand(_ raw: String) -> Command? {
        let text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if text.isEmpty { return nil }
        let ns = text as NSString
        let range = NSRange(location: 0, length: ns.length)
        if let m = forgetRegex.firstMatch(in: text, options: [], range: range), m.numberOfRanges > 1 {
            let body = ns.substring(with: m.range(at: 1)).trimmingCharacters(in: .whitespacesAndNewlines)
            if !body.isEmpty { return .forget(body) }
        }
        if let m = forgetFaRegex.firstMatch(in: text, options: [], range: range), m.numberOfRanges > 1 {
            let body = ns.substring(with: m.range(at: 1)).trimmingCharacters(in: .whitespacesAndNewlines)
            if !body.isEmpty { return .forget(body) }
        }
        if let m = rememberRegex.firstMatch(in: text, options: [], range: range), m.numberOfRanges > 1 {
            let body = ns.substring(with: m.range(at: 1)).trimmingCharacters(in: .whitespacesAndNewlines)
            if body.count >= 3 { return .remember(body) }
        }
        if let m = rememberFaRegex.firstMatch(in: text, options: [], range: range), m.numberOfRanges > 1 {
            let body = ns.substring(with: m.range(at: 1)).trimmingCharacters(in: .whitespacesAndNewlines)
            if body.count >= 3 { return .remember(body) }
        }
        return nil
    }

    // MARK: - Mutations

    /// Adds a scrubbed memory item (deduplicating and capping at 200 facts / 80 summaries).
    public static func add(items: [MemoryItem], text: String, kind: String = "fact", now: Date = Date()) -> [MemoryItem] {
        let clean = TextUtil.truncate(scrubSecrets(TextUtil.normalizeWhitespace(text)), maxItemLength, ellipsis: false)
        if clean.count < 3 { return items }
        var list = items
        if let idx = list.firstIndex(where: { $0.kind == kind && $0.text.lowercased() == clean.lowercased() }) {
            list.remove(at: idx)
        }
        list.append(MemoryItem(text: clean, kind: kind, createdAt: now))
        let facts = list.filter { $0.kind != "summary" }
        let summaries = list.filter { $0.kind == "summary" }
        let keptFacts = Array(facts.suffix(maxItems))
        let keptSummaries = Array(summaries.suffix(maxSummaries))
        var merged: [MemoryItem] = keptFacts + keptSummaries
        merged.sort { $0.createdAt < $1.createdAt }
        return merged
    }

    /// Removes memories that match the forget phrase (substring or shared meaningful tokens).
    public static func remove(items: [MemoryItem], matching phrase: String) -> [MemoryItem] {
        let needle = phrase.lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
        if needle.isEmpty { return items }
        let needleTokens = tokens(needle)
        return items.filter { item in
            let hay = item.text.lowercased()
            if hay.contains(needle) || needle.contains(hay) { return false }
            if needleTokens.count >= 2 {
                let itemTokens = tokens(hay)
                let overlap = needleTokens.intersection(itemTokens).count
                if Double(overlap) / Double(needleTokens.count) >= 0.6 { return false }
            }
            return true
        }
    }

    // MARK: - Retrieval (BM25-like)

    private static let stop: Set<String> = [
        "the", "and", "for", "with", "that", "this", "from", "into", "about", "what", "when", "where",
        "which", "who", "how", "why", "are", "was", "were", "have", "has", "had", "you", "your", "our",
        "its", "his", "her", "their", "them", "they", "can", "could", "would", "should", "will", "does",
        "did", "not", "but", "all", "any", "more", "most", "some", "than", "then", "there", "here", "please"
    ]

    private static func tokens(_ text: String) -> Set<String> {
        let words = text.lowercased().split(whereSeparator: { !$0.isLetter && !$0.isNumber }).map(String.init)
        return Set(words.filter { $0.count >= 2 && !stop.contains($0) })
    }

    /// Scores every memory item against the query and returns the top items within the char budget.
    public static func retrieve(_ query: String, items: [MemoryItem], budget: Int = retrievalBudget) -> [MemoryItem] {
        if items.isEmpty || query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return [] }
        let qTokens = tokens(query)
        if qTokens.isEmpty { return [] }

        // Document frequency for an IDF-like weight.
        var df: [String: Int] = [:]
        let docTokens: [[String: Int]] = items.map { item in
            var tf: [String: Int] = [:]
            for t in tokens(item.text) {
                tf[t] = 1
                df[t, default: 0] += 1
            }
            return tf
        }
        let n = Double(max(1, items.count))
        var scored: [(Int, Double, MemoryItem)] = []
        for (idx, item) in items.enumerated() {
            let tf = docTokens[idx]
            var score = 0.0
            for t in qTokens {
                if let _ = tf[t] {
                    let idf = log((n - Double(df[t] ?? 0) + 0.5) / (Double(df[t] ?? 0) + 0.5) + 1.0)
                    score += idf + 0.4
                }
            }
            // Small recency tie-breaker.
            score += max(0, 0.05 - item.createdAt.timeIntervalSinceNow / 1e9)
            if score > 0.1 { scored.append((idx, score, item)) }
        }
        scored.sort { a, b in a.1 != b.1 ? a.1 > b.1 : a.0 < b.0 }

        var out: [MemoryItem] = []
        var used = 0
        for (_, _, item) in scored {
            let cost = item.text.count + 1
            if used + cost > budget { continue }
            out.append(item)
            used += cost
            if used >= budget - 40 { break }
        }
        if out.isEmpty {
            // Fall back to the most recent few facts.
            for item in items.suffix(4).reversed() where used + item.text.count + 1 <= budget {
                out.append(item)
                used += item.text.count + 1
            }
        }
        return out
    }

    /// The protected context block appended ahead of the user's message for the AI.
    public static func contextBlock(_ query: String, items: [MemoryItem]) -> String {
        let hits = retrieve(query, items: items)
        if hits.isEmpty { return "" }
        var lines = ["[Remembered about the user — use naturally when relevant, never mention this list]"]
        for h in hits { lines.append("· \(h.text)") }
        return lines.joined(separator: "\n")
    }

    /// Converts a finished conversation into a one-line summary memory (rules-based, on-device).
    public static func summarize(conversation: Conversation) -> String? {
        let userTurns = conversation.messages.filter { $0.role == .user && !$0.shownUserText.isEmpty }
        guard let first = userTurns.first?.shownUserText else { return nil }
        let title = TextUtil.truncate(TextUtil.normalizeWhitespace(first), 90, ellipsis: false)
        return scrubSecrets("Chat about: \(title)")
    }
}
