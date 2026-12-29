// Solar for macOS 6.0.0 — Text helpers: Solar identity scrubbing, markdown, syntax highlighting, HTML cleanup.
// Exact parity with Solar for Windows 6.0.0 Solar.Core/TextUtil.cs.
import Foundation

// MARK: - RegexBox

/// A small, thread-safe wrapper around NSRegularExpression used across SolarCore.
public struct RegexBox: @unchecked Sendable {
    public let re: NSRegularExpression

    public init(_ pattern: String, _ options: NSRegularExpression.Options = []) {
        if let compiled = try? NSRegularExpression(pattern: pattern, options: options) {
            self.re = compiled
        } else {
            // "(?!)" is a valid ICU regex that never matches — keeps the type total.
            self.re = try! NSRegularExpression(pattern: "(?!)")
        }
    }

    public func range(of s: String) -> NSRange {
        NSRange(s.startIndex..<s.endIndex, in: s)
    }

    public func matches(_ s: String) -> Bool {
        re.firstMatch(in: s, options: [], range: range(of: s)) != nil
    }

    public func firstMatch(_ s: String) -> NSTextCheckingResult? {
        re.firstMatch(in: s, options: [], range: range(of: s))
    }

    public func allMatches(_ s: String) -> [NSTextCheckingResult] {
        re.matches(in: s, options: [], range: range(of: s))
    }

    public func count(_ s: String) -> Int {
        re.numberOfMatches(in: s, options: [], range: range(of: s))
    }

    public func replace(_ s: String, with template: String) -> String {
        re.stringByReplacingMatches(in: s, options: [], range: range(of: s), withTemplate: template)
    }

    /// Replaces every match using a closure that receives the match and the matched substring.
    public func replace(_ s: String, using block: (NSTextCheckingResult, String) -> String) -> String {
        let ns = s as NSString
        let results = allMatches(s)
        guard !results.isEmpty else { return s }
        let out = NSMutableString(string: s)
        for m in results.reversed() {
            let existing = ns.substring(with: m.range)
            let replacement = block(m, existing)
            out.replaceCharacters(in: m.range, with: replacement)
        }
        return out as String
    }

    public func group(_ match: NSTextCheckingResult, _ index: Int, in s: String) -> String {
        guard index < match.numberOfRanges else { return "" }
        let r = match.range(at: index)
        guard r.location != NSNotFound, let swiftRange = Range(r, in: s) else { return "" }
        return String(s[swiftRange])
    }
}

// MARK: - HTML entities

public enum HtmlEntities {
    private static let named: [String: String] = [
        "amp": "&", "lt": "<", "gt": ">", "quot": "\"", "apos": "'", "nbsp": " ",
        "ndash": "–", "mdash": "—", "hellip": "…", "rsquo": "’", "lsquo": "‘",
        "ldquo": "“", "rdquo": "”", "copy": "©", "reg": "®", "trade": "™",
        "middot": "·", "bull": "•", "deg": "°", "times": "×", "divide": "÷",
        "euro": "€", "pound": "£", "yen": "¥", "laquo": "«", "raquo": "»",
    ]

    private static let entityRx = RegexBox("&(#x[0-9a-fA-F]+|#\\d+|[A-Za-z][A-Za-z0-9]+);")

    public static func decode(_ input: String) -> String {
        guard input.contains("&") else { return input }
        return entityRx.replace(input) { match, existing in
            let body = String(existing.dropFirst().dropLast())
            if body.hasPrefix("#x") || body.hasPrefix("#X") {
                if let code = UInt32(body.dropFirst(2), radix: 16), let scalar = Unicode.Scalar(code) {
                    return String(Character(scalar))
                }
                return existing
            }
            if body.hasPrefix("#") {
                if let code = UInt32(body.dropFirst(1)), let scalar = Unicode.Scalar(code) {
                    return String(Character(scalar))
                }
                return existing
            }
            return named[body.lowercased()] ?? named[body] ?? existing
        }
    }
}

// MARK: - TextUtil

public enum TextUtil {
    // Every provider / backend / model name that must never surface in the UI or in answers.
    public static let bannedNames: [String] = [
        "solar mini", "solar-mini", "upstage", "kilo", "nemotron", "laguna", "olala",
        "pollinations", "openrouter", "groq", "gemini", "llama", "gpt-4", "gpt-3", "gpt", "claude",
        "ovhcloud", "ovh", "nvidia", "deepseek", "qwen", "mistral", "fireworks", "huggingface",
        "hugging face", "gradio", "raphael", "sdxl", "stable diffusion", "stability ai", "realvis",
        "z-image", "zimage", "sana", "horde", "nebula", "flux", "hf.space", "whisper",
        "darlex", "app.darlex.workspace", "google translate", "microsoft edge tts",
    ]

    private static let bannedRegex: RegexBox = {
        let escaped = bannedNames
            .sorted { $0.count > $1.count }
            .map { name -> String in
                let body = NSRegularExpression.escapedPattern(for: name)
                    .replacingOccurrences(of: "\\ ", with: "\\s+")
                return "(?<![A-Za-z0-9])\(body)(?![A-Za-z0-9])"
            }
            .joined(separator: "|")
        return RegexBox(escaped, [.caseInsensitive])
    }()

    private static let repeatedUltraRx = RegexBox("(\\bSolar Ultra\\b)(\\s+\\1)+", [.caseInsensitive])

    /// Replace any provider, model or backend name with "Solar Ultra" (word-boundary safe).
    public static func sanitizeProviderNames(_ text: String?) -> String {
        guard let text = text, !text.isEmpty else { return "" }
        var replaced = bannedRegex.replace(text, with: "Solar Ultra")
        replaced = repeatedUltraRx.replace(replaced, with: "$1")
        return replaced.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public static func containsProviderName(_ text: String?) -> Bool {
        guard let text = text, !text.isEmpty else { return false }
        return bannedRegex.matches(text)
    }

    public static func truncate(_ text: String?, _ max: Int) -> String {
        guard let text = text, !text.isEmpty else { return "" }
        if text.count <= max { return text }
        let cut = max <= 1 ? "" : String(text.prefix(max - 1)).trimmingCharacters(in: .whitespaces)
        return cut + "…"
    }

    private static let wsRx = RegexBox("\\s+")
    private static let titleLeadRx = RegexBox("^(please\\s+|can you\\s+|could you\\s+)", [.caseInsensitive])

    public static func normalizeWhitespace(_ s: String?) -> String {
        guard let s = s else { return "" }
        return wsRx.replace(s, with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public static func titleFromMessage(_ message: String?) -> String {
        var t = normalizeWhitespace(message)
        t = titleLeadRx.replace(t, with: "")
        if t.isEmpty { return "New chat" }
        return truncate(t, 42)
    }

    private static let slugRx = RegexBox("[^a-z0-9]+")

    public static func slug(_ s: String?) -> String {
        var t = slugRx.replace((s ?? "").lowercased(), with: "-")
        while t.hasPrefix("-") { t.removeFirst() }
        while t.hasSuffix("-") { t.removeLast() }
        return t.isEmpty ? "item" : t
    }

    public static func timeAgo(_ when: Date?, now: Date = Date()) -> String {
        guard let when = when else { return "" }
        let delta = now.timeIntervalSince(when)
        if delta < 60 { return "just now" }
        if delta < 3600 { return "\(Int(delta / 60))m ago" }
        if delta < 86_400 { return "\(Int(delta / 3600))h ago" }
        if delta < 7 * 86_400 { return "\(Int(delta / 86_400))d ago" }
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "MMM d"
        return f.string(from: when)
    }

    private static let htmlDropRx = RegexBox("<(script|style|noscript|svg)[\\s\\S]*?</\\1>", [.caseInsensitive])
    private static let htmlBrRx = RegexBox("<br\\s*/?>", [.caseInsensitive])
    private static let htmlBlockEndRx = RegexBox("</(p|div|section|article|h[1-6]|li|tr|blockquote)>", [.caseInsensitive])
    private static let htmlTagRx = RegexBox("<[^>]+>")
    private static let htmlSpacesRx = RegexBox("[ \\t]+")
    private static let htmlSpaceNlRx = RegexBox("\\s*\\n\\s*")
    private static let htmlManyNlRx = RegexBox("\\n{3,}")

    public static func htmlToText(_ html: String?) -> String {
        guard let html = html, !html.isEmpty else { return "" }
        var s = htmlDropRx.replace(html, with: " ")
        s = htmlBrRx.replace(s, with: "\n")
        s = htmlBlockEndRx.replace(s, with: "\n")
        s = htmlTagRx.replace(s, with: " ")
        s = HtmlEntities.decode(s)
        s = s.replacingOccurrences(of: "\u{00a0}", with: " ")
        s = htmlSpacesRx.replace(s, with: " ")
        s = htmlSpaceNlRx.replace(s, with: "\n")
        s = htmlManyNlRx.replace(s, with: "\n\n")
        return s.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public static func decodeXmlEntities(_ s: String?) -> String {
        HtmlEntities.decode(s ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static let mdFenceStripRx = RegexBox("```[\\s\\S]*?```")
    private static let mdInlineCodeRx = RegexBox("`([^`]+)`")
    private static let mdImageRx = RegexBox("!\\[([^\\]]*)\\]\\([^)]*\\)")
    private static let mdLinkRx = RegexBox("\\[([^\\]]+)\\]\\([^)]*\\)")
    private static let mdMarksRx = RegexBox("(\\*\\*|__|\\*|_|~~|#+\\s?)")
    private static let mdBulletRx = RegexBox("^\\s*[-*+]\\s+", [.anchorsMatchLines])
    private static let mdNumberRx = RegexBox("^\\s*\\d+\\.\\s+", [.anchorsMatchLines])

    public static func stripMarkdownToPlain(_ md: String?) -> String {
        guard let md = md, !md.isEmpty else { return "" }
        var s = mdFenceStripRx.replace(md, with: " ")
        s = mdInlineCodeRx.replace(s, with: "$1")
        s = mdImageRx.replace(s, with: "$1")
        s = mdLinkRx.replace(s, with: "$1")
        s = mdMarksRx.replace(s, with: "")
        s = mdBulletRx.replace(s, with: "")
        s = mdNumberRx.replace(s, with: "")
        s = s.replacingOccurrences(of: "|", with: " ")
        return normalizeWhitespace(s)
    }
}

// MARK: - Markdown blocks

public enum MdKind: String, Sendable {
    case heading, paragraph, bullet, numbered, code, quote, table, divider
}

public struct MdBlock: Sendable, Identifiable, Hashable {
    public var id = UUID()
    public var kind: MdKind
    public var level: Int = 0
    public var text: String = ""
    public var language: String = ""
    public var lines: [String] = []
    /// First row = header
    public var rows: [[String]] = []

    public init(kind: MdKind, level: Int = 0, text: String = "", language: String = "",
                lines: [String] = [], rows: [[String]] = []) {
        self.kind = kind
        self.level = level
        self.text = text
        self.language = language
        self.lines = lines
        self.rows = rows
    }
}

public enum Markdown {
    private static let dividerRx = RegexBox("^([-*_])\\1{2,}$")
    private static let headingRx = RegexBox("^(#{1,6})\\s+(.*)$")
    private static let tableSepRx = RegexBox("^\\|?\\s*:?-{2,}")
    private static let bulletRx = RegexBox("^(\\s*)[-*+]\\s+(.*)$")
    private static let numberRx = RegexBox("^(\\s*)\\d+[.)]\\s+(.*)$")

    public static func parse(_ source: String?) -> [MdBlock] {
        var blocks: [MdBlock] = []
        guard let source = source, !source.isEmpty else { return blocks }
        let lines = source.replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")
            .components(separatedBy: "\n")
        var i = 0
        while i < lines.count {
            let line = lines[i]
            let trimmed = line.trimmingCharacters(in: .whitespaces)

            if trimmed.hasPrefix("```") {
                let lang = trimmed.count > 3 ? String(trimmed.dropFirst(3)).trimmingCharacters(in: .whitespaces) : ""
                var code: [String] = []
                i += 1
                while i < lines.count && !lines[i].trimmingCharacters(in: .whitespaces).hasPrefix("```") {
                    code.append(lines[i])
                    i += 1
                }
                i += 1
                blocks.append(MdBlock(kind: .code, language: lang, text: code.joined(separator: "\n"), lines: code))
                continue
            }

            if trimmed.isEmpty {
                i += 1
                continue
            }

            if dividerRx.matches(trimmed) {
                blocks.append(MdBlock(kind: .divider))
                i += 1
                continue
            }

            if let m = headingRx.firstMatch(trimmed) {
                let hashes = headingRx.group(m, 1, in: trimmed)
                let text = headingRx.group(m, 2, in: trimmed).trimmingCharacters(in: .whitespaces)
                blocks.append(MdBlock(kind: .heading, level: hashes.count, text: text))
                i += 1
                continue
            }

            if trimmed.hasPrefix("|"), i + 1 < lines.count,
               tableSepRx.matches(lines[i + 1].trimmingCharacters(in: .whitespaces)) {
                var rows: [[String]] = [splitTableRow(trimmed)]
                i += 2
                while i < lines.count && lines[i].trimmingCharacters(in: .whitespaces).hasPrefix("|") {
                    rows.append(splitTableRow(lines[i].trimmingCharacters(in: .whitespaces)))
                    i += 1
                }
                blocks.append(MdBlock(kind: .table, rows: rows))
                continue
            }

            if trimmed.hasPrefix(">") {
                var quote: [String] = []
                while i < lines.count && lines[i].trimmingCharacters(in: .whitespaces).hasPrefix(">") {
                    quote.append(String(lines[i].trimmingCharacters(in: .whitespaces).dropFirst())
                        .trimmingCharacters(in: .whitespaces))
                    i += 1
                }
                blocks.append(MdBlock(kind: .quote, text: quote.joined(separator: "\n")))
                continue
            }

            if bulletRx.matches(line) {
                var items: [String] = []
                while i < lines.count, let m = bulletRx.firstMatch(lines[i]) {
                    items.append(bulletRx.group(m, 2, in: lines[i]).trimmingCharacters(in: .whitespaces))
                    i += 1
                }
                blocks.append(MdBlock(kind: .bullet, text: items.joined(separator: "\n"), lines: items))
                continue
            }

            if numberRx.matches(line) {
                var items: [String] = []
                while i < lines.count, let m = numberRx.firstMatch(lines[i]) {
                    items.append(numberRx.group(m, 2, in: lines[i]).trimmingCharacters(in: .whitespaces))
                    i += 1
                }
                blocks.append(MdBlock(kind: .numbered, text: items.joined(separator: "\n"), lines: items))
                continue
            }

            var para: [String] = []
            while i < lines.count {
                let t = lines[i].trimmingCharacters(in: .whitespaces)
                let startsNewTable = t.hasPrefix("|") && i + 1 < lines.count &&
                    tableSepRx.matches(lines[i + 1].trimmingCharacters(in: .whitespaces))
                if t.isEmpty || t.hasPrefix("```") || t.hasPrefix(">") || headingRx.matches(t) ||
                    bulletRx.matches(t) || numberRx.matches(t) || dividerRx.matches(t) || startsNewTable {
                    break
                }
                para.append(t)
                i += 1
            }
            blocks.append(MdBlock(kind: .paragraph, text: para.joined(separator: " ")))
        }
        return blocks
    }

    public static func splitTableRow(_ row: String) -> [String] {
        var t = row.trimmingCharacters(in: .whitespaces)
        if t.hasPrefix("|") { t.removeFirst() }
        if t.hasSuffix("|") { t.removeLast() }
        return t.components(separatedBy: "|").map { $0.trimmingCharacters(in: .whitespaces) }
    }
}

// MARK: - Inline markdown

public struct InlineToken: Sendable, Hashable {
    public var text: String
    public var bold: Bool
    public var italic: Bool
    public var code: Bool
    public var link: String?

    public init(text: String, bold: Bool = false, italic: Bool = false, code: Bool = false, link: String? = nil) {
        self.text = text
        self.bold = bold
        self.italic = italic
        self.code = code
        self.link = link
    }
}

public enum InlineMarkdown {
    private static let linkRx = RegexBox("^\\[([^\\]]+)\\]\\(([^)\\s]+)\\)")

    public static func parse(_ text: String?) -> [InlineToken] {
        var tokens: [InlineToken] = []
        let s = text ?? ""
        var i = s.startIndex
        var plain = ""
        func flush() {
            if !plain.isEmpty {
                tokens.append(InlineToken(text: plain))
                plain = ""
            }
        }
        while i < s.endIndex {
            let c = s[i]
            if c == "`" {
                if let end = s[s.index(after: i)...].firstIndex(of: "`") {
                    flush()
                    tokens.append(InlineToken(text: String(s[s.index(after: i)..<end]), code: true))
                    i = s.index(after: end)
                    continue
                }
            }
            if c == "[" {
                let rest = String(s[i...])
                if let m = linkRx.firstMatch(rest) {
                    flush()
                    let label = linkRx.group(m, 1, in: rest)
                    let href = linkRx.group(m, 2, in: rest)
                    tokens.append(InlineToken(text: label, link: href))
                    i = s.index(i, offsetBy: m.range.length)
                    continue
                }
            }
            if let next = s.index(i, offsetBy: 1, limitedBy: s.index(before: s.endIndex)),
               s[i...next] == "**" || s[i...next] == "__" {
                let marker = String(s[i...next])
                if let end = s.range(of: marker, range: s.index(i, offsetBy: 2)..<s.endIndex) {
                    flush()
                    tokens.append(InlineToken(text: String(s[s.index(i, offsetBy: 2)..<end.lowerBound]), bold: true))
                    i = end.upperBound
                    continue
                }
            }
            if c == "*" || c == "_" {
                let after = s.index(after: i)
                if after < s.endIndex, !s[after].isWhitespace,
                   let end = s[after...].firstIndex(of: c), end > after {
                    flush()
                    tokens.append(InlineToken(text: String(s[after..<end]), italic: true))
                    i = s.index(after: end)
                    continue
                }
            }
            plain.append(c)
            i = s.index(after: i)
        }
        flush()
        return tokens
    }
}

// MARK: - Code highlighter

public enum CodeTokenKind: String, Sendable {
    case plain, keyword, string, comment, number, type, tag
}

public struct CodeToken: Sendable, Hashable {
    public var text: String
    public var kind: CodeTokenKind
    public init(text: String, kind: CodeTokenKind) {
        self.text = text
        self.kind = kind
    }
}

public enum CodeHighlighter {
    public static let keywords: Set<String> = [
        "abstract", "as", "async", "await", "base", "bool", "break", "byte", "case", "catch", "char",
        "class", "const", "continue", "decimal", "def", "default", "delegate", "do", "double", "elif",
        "else", "enum", "event", "export", "extends", "false", "final", "finally", "float", "fn", "for",
        "from", "fun", "func", "function", "if", "implements", "import", "in", "instanceof", "int",
        "interface", "is", "lambda", "let", "long", "match", "mod", "namespace", "new", "nil", "none",
        "None", "null", "object", "of", "override", "package", "pass", "private", "protected", "pub",
        "public", "raise", "readonly", "record", "return", "self", "short", "static", "struct", "super",
        "switch", "this", "throw", "trait", "true", "True", "False", "try", "type", "typeof", "uint",
        "ulong", "using", "val", "var", "virtual", "void", "while", "with", "yield", "and", "or", "not",
        "echo", "local", "end", "then", "fi", "guard", "some", "any", "mutating", "extension", "protocol",
    ]

    /// 6.0.0 — highlight caps for very large files (5,000+ lines).
    public static let maxHighlightChars = 160_000
    public static let maxHighlightTokens = 14_000

    private static let hashRx = RegexBox(
        "(?<comment>#[^\\n]*)|(?<str>\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*')|(?<num>\\b\\d+(?:\\.\\d+)?\\b)|(?<id>[A-Za-z_][A-Za-z0-9_]*)")
    private static let markupRx = RegexBox(
        "(?<comment><!--[\\s\\S]*?-->)|(?<str>\"[^\"]*\"|'[^']*')|(?<tag></?[A-Za-z][\\w:.-]*)|(?<id>[A-Za-z_][\\w-]*)")
    private static let codeRx = RegexBox(
        "(?<comment>//[^\\n]*|/\\*[\\s\\S]*?\\*/)|(?<str>\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|`(?:\\\\.|[^`\\\\])*`)|(?<num>\\b\\d+(?:\\.\\d+)?\\b)|(?<id>[A-Za-z_][A-Za-z0-9_]*)")

    private static let hashLangs: Set<String> = [
        "py", "python", "sh", "bash", "yaml", "yml", "toml", "r", "rb", "ruby", "perl", "ps1", "powershell", "ini",
    ]
    private static let markupLangs: Set<String> = ["html", "xml", "svg", "xaml", "axaml"]

    public static func tokenize(_ code: String?, language: String? = nil,
                                maxChars: Int = 0, maxTokens: Int = 0) -> [CodeToken] {
        guard let code = code, !code.isEmpty else { return [] }
        let lang = (language ?? "").lowercased()
        enum Flavor { case hash, markup, code }
        let flavor: Flavor = hashLangs.contains(lang) ? .hash : (markupLangs.contains(lang) ? .markup : .code)
        let rx: RegexBox = flavor == .hash ? hashRx : (flavor == .markup ? markupRx : codeRx)

        let limit = maxChars > 0 && code.count > maxChars ? maxChars : code.count
        let slice = limit == code.count ? code : String(code.prefix(limit))
        let ns = code as NSString
        let sliceRange = NSRange(slice.startIndex..<slice.endIndex, in: slice)
        var result: [CodeToken] = []
        var pos = 0
        for m in rx.re.matches(in: slice, options: [], range: sliceRange) {
            if maxTokens > 0 && result.count >= maxTokens {
                if pos < ns.length { result.append(CodeToken(text: ns.substring(from: pos), kind: .plain)) }
                return result
            }
            if m.range.location > pos {
                result.append(CodeToken(text: ns.substring(with: NSRange(location: pos, length: m.range.location - pos)), kind: .plain))
            }
            let hasGroup: (Int) -> Bool = { idx in
                idx < m.numberOfRanges && m.range(at: idx).location != NSNotFound
            }
            let kind: CodeTokenKind
            if hasGroup(1) {
                kind = .comment
            } else if hasGroup(2) {
                kind = .string
            } else if flavor == .markup && hasGroup(3) {
                kind = .tag
            } else if flavor != .markup && hasGroup(3) {
                kind = .number
            } else {
                let word = ns.substring(with: m.range)
                if keywords.contains(word) {
                    kind = .keyword
                } else if word.count > 1, let first = word.first, first.isUppercase,
                          word.contains(where: { $0.isLowercase }) {
                    kind = .type
                } else {
                    kind = .plain
                }
            }
            result.append(CodeToken(text: ns.substring(with: m.range), kind: kind))
            pos = m.range.location + m.range.length
        }
        if pos < ns.length {
            result.append(CodeToken(text: ns.substring(from: pos), kind: .plain))
        }
        return result
    }
}
