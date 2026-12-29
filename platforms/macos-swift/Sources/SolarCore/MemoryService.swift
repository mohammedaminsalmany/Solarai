// Solar for macOS 6.0.0 — Memory hygiene: secrets are scrubbed before anything is stored; chat
// summaries feed memory. Parity with Solar for Windows 6.0.0 MemoryService.cs.
import Foundation

public enum MemoryService {
    private static let rules: [(RegexBox, String)] = [
        (RegexBox("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z ]*PRIVATE KEY-----"), "[private key removed]"),
        (RegexBox("\\b(password|passcode|passwd|pwd|pin|secret|token|api[\\s_-]?key|access[\\s_-]?key|seed phrase|recovery phrase|otp)\\b(\\s*(?:is|was|:|=)\\s*|\\s+)([^\\s,;]{2,})", [.caseInsensitive]), "$1 [removed]"),
        (RegexBox("\\b(?:\\d[ -]?){13,19}\\b"), "[card number removed]"),
        (RegexBox("\\b\\d{3}-\\d{2}-\\d{4}\\b"), "[ID removed]"),
        (RegexBox("\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\b"), "[email removed]"),
        (RegexBox("(?<!\\w)(?:\\+?\\d{1,3}[\\s.-]?)?(?:\\(?\\d{3}\\)?[\\s.-]?)\\d{3}[\\s.-]?\\d{4}(?!\\w)"), "[phone removed]"),
    ]

    private static let multiSpaceRx = RegexBox("[ \\t]{2,}")

    public static func scrubSecrets(_ text: String?) -> String {
        guard let text = text, !text.isEmpty else { return "" }
        var s = text
        for (rx, rep) in rules { s = rx.replace(s, with: rep) }
        return multiSpaceRx.replace(s, with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public static func containsSensitive(_ text: String?) -> Bool {
        guard let text = text, !text.isEmpty else { return false }
        return rules.contains { $0.0.matches(text) }
    }

    public static func summarizeConversation(_ c: Conversation) -> String {
        var topics: [String] = []
        for m in c.messages.filter({ $0.role == .user }).prefix(6) {
            let t = TextUtil.normalizeWhitespace(m.content)
            if !t.isEmpty { topics.append(TextUtil.truncate(t, 70)) }
        }
        var seen = Set<String>()
        let distinct = topics.filter { seen.insert($0).inserted }.prefix(3).joined(separator: " · ")
        let summary = "Chat summary — \(c.title). \(c.messages.count) messages · \(distinct)"
        return TextUtil.truncate(scrubSecrets(summary), 240)
    }

    public static func buildContext(_ memories: [MemoryItem]) -> String {
        let items = memories.filter { !$0.text.trimmingCharacters(in: .whitespaces).isEmpty }
            .prefix(30)
            .map { "- " + scrubSecrets($0.text) }
        return items.isEmpty ? "" : "What Solar remembers about the user (only use when relevant):\n" + items.joined(separator: "\n")
    }
}
