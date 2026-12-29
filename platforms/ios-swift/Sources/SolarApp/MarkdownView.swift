// Solar for iOS 1.0.0 — mobile Markdown renderer for Solar replies: headings, bullets,
// numbered lists, quotes and inline code blocks rendered in the Android 3.4.7 mobile dark card
// (#14141A body, #1D1D26 header) with a Copy pill that flips to ✓, plus long-code collapsing.
import SwiftUI
import SolarCore
import UIKit

enum MDBlock: Identifiable {
    case paragraph(String)
    case heading(Int, String)
    case bullets([String])
    case numbered([String])
    case quote(String)
    case code(lang: String, code: String)

    var id: String {
        switch self {
        case .paragraph(let t): return "p:" + t.prefix(40)
        case .heading(let l, let t): return "h\(l):" + t.prefix(40)
        case .bullets(let items): return "ul:" + (items.first ?? "").prefix(40)
        case .numbered(let items): return "ol:" + (items.first ?? "").prefix(40)
        case .quote(let t): return "q:" + t.prefix(40)
        case .code(let lang, let code): return "c:\(lang):" + code.prefix(40)
        }
    }
}

enum MarkdownParser {
    static func parse(_ text: String) -> [MDBlock] {
        var blocks: [MDBlock] = []
        let lines = text.components(separatedBy: "\n")
        var i = 0
        var paragraph: [String] = []
        var bullets: [String] = []
        var numbered: [String] = []
        var quote: [String] = []

        func flushParagraph() {
            if !paragraph.isEmpty {
                blocks.append(.paragraph(paragraph.joined(separator: "\n")))
                paragraph = []
            }
        }
        func flushBullets() {
            if !bullets.isEmpty { blocks.append(.bullets(bullets)); bullets = [] }
        }
        func flushNumbered() {
            if !numbered.isEmpty { blocks.append(.numbered(numbered)); numbered = [] }
        }
        func flushQuote() {
            if !quote.isEmpty { blocks.append(.quote(quote.joined(separator: "\n"))); quote = [] }
        }
        func flushAll() { flushParagraph(); flushBullets(); flushNumbered(); flushQuote() }

        while i < lines.count {
            let line = lines[i]
            let trimmed = line.trimmingCharacters(in: .whitespaces)

            if trimmed.hasPrefix("```") {
                flushAll()
                let lang = String(trimmed.dropFirst(3)).trimmingCharacters(in: .whitespaces)
                var codeLines: [String] = []
                i += 1
                while i < lines.count && !lines[i].trimmingCharacters(in: .whitespaces).hasPrefix("```") {
                    codeLines.append(lines[i])
                    i += 1
                }
                blocks.append(.code(lang: lang, code: codeLines.joined(separator: "\n")))
                i += 1
                continue
            }

            if trimmed.isEmpty {
                flushAll()
                i += 1
                continue
            }

            if trimmed.hasPrefix("#") {
                var level = 0
                while level < trimmed.count && trimmed[trimmed.index(trimmed.startIndex, offsetBy: level)] == "#" { level += 1 }
                let title = trimmed.dropFirst(level).trimmingCharacters(in: .whitespaces)
                if !title.isEmpty && level <= 6 {
                    flushAll()
                    blocks.append(.heading(level, title))
                    i += 1
                    continue
                }
            }

            if trimmed.hasPrefix("- ") || trimmed.hasPrefix("* ") || trimmed.hasPrefix("• ") {
                flushParagraph(); flushNumbered(); flushQuote()
                bullets.append(String(trimmed.dropFirst(2)))
                i += 1
                continue
            }

            if let dot = trimmed.firstIndex(of: "."), trimmed[..<dot].allSatisfy({ $0.isNumber }), trimmed[..<dot].count <= 2,
               trimmed.index(after: dot) < trimmed.endIndex, trimmed[trimmed.index(after: dot)] == " " {
                flushParagraph(); flushBullets(); flushQuote()
                numbered.append(String(trimmed[trimmed.index(dot, offsetBy: 2)...]))
                i += 1
                continue
            }

            if trimmed.hasPrefix("> ") {
                flushParagraph(); flushBullets(); flushNumbered()
                quote.append(String(trimmed.dropFirst(2)))
                i += 1
                continue
            }

            // A horizontal rule.
            if trimmed == "---" || trimmed == "***" {
                flushAll()
                i += 1
                continue
            }

            flushBullets(); flushNumbered(); flushQuote()
            paragraph.append(trimmed)
            i += 1
        }
        flushAll()
        return blocks
    }
}

struct MarkdownMessageView: View {
    let text: String
    var collapseCode: Bool = true
    var onOpenLink: ((String) -> Void)? = nil

    @Environment(\.solarPalette) private var pal

    var body: some View {
        let blocks = MarkdownParser.parse(text)
        VStack(alignment: .leading, spacing: 9) {
            ForEach(blocks) { block in
                switch block {
                case .paragraph(let p):
                    inlineText(p)
                case .heading(let level, let title):
                    inlineText(title)
                        .font(.system(size: level <= 2 ? 17 : 15.5, weight: .bold))
                case .bullets(let items):
                    VStack(alignment: .leading, spacing: 5) {
                        ForEach(items.indices, id: \.self) { idx in
                            HStack(alignment: .firstTextBaseline, spacing: 8) {
                                Text("•").font(.system(size: 15, weight: .bold)).foregroundStyle(pal.mutedColor)
                                inlineText(items[idx])
                            }
                        }
                    }
                case .numbered(let items):
                    VStack(alignment: .leading, spacing: 5) {
                        ForEach(items.indices, id: \.self) { idx in
                            HStack(alignment: .firstTextBaseline, spacing: 8) {
                                Text("\(idx + 1).").font(.system(size: 14.5, weight: .semibold)).foregroundStyle(pal.mutedColor)
                                inlineText(items[idx])
                            }
                        }
                    }
                case .quote(let q):
                    HStack(alignment: .top, spacing: 8) {
                        RoundedRectangle(cornerRadius: 2).fill(pal.mutedColor.opacity(0.4)).frame(width: 3)
                        inlineText(q).foregroundStyle(pal.mutedColor)
                    }
                case .code(let lang, let code):
                    CodeBlockCard(lang: lang, code: code, collapseLong: collapseCode)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func inlineText(_ raw: String) -> Text {
        if let attributed = try? AttributedString(
            markdown: raw,
            options: AttributedString.MarkdownParsingOptions(interpretedSyntax: .inlineOnlyPreservingWhitespace)
        ) {
            return Text(attributed).font(.system(size: 15)).foregroundColor(pal.textColor)
        }
        return Text(raw).font(.system(size: 15)).foregroundColor(pal.textColor)
    }
}

/// Inline code block — mobile dark #14141A surface + #1D1D26 header with a Copy pill (✓).
struct CodeBlockCard: View {
    let lang: String
    let code: String
    var collapseLong: Bool
    @Environment(\.solarPalette) private var pal
    @State private var copied = false
    @State private var expanded = false

    private var lineCount: Int { code.components(separatedBy: "\n").count }
    private var isCollapsed: Bool { collapseLong && !expanded && lineCount > 14 }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                Text(lang.isEmpty ? "code" : lang.lowercased())
                    .font(.system(size: 11.5, weight: .semibold, design: .monospaced))
                    .foregroundStyle(Color.white.opacity(0.66))
                Spacer()
                Button {
                    UIPasteboard.general.string = code
                    SolarHaptic.tap()
                    copied = true
                    DispatchQueue.main.asyncAfter(deadline: .now() + 1.4) { copied = false }
                } label: {
                    HStack(spacing: 4) {
                        SolarIcon(copied ? SolarIcons.check : SolarIcons.copy, size: 13, tint: copied ? Color(hex: "#3DDC97") : Color.white.opacity(0.8))
                        Text(copied ? "Copied" : "Copy")
                            .font(.system(size: 11.5, weight: .semibold))
                            .foregroundStyle(copied ? Color(hex: "#3DDC97") : Color.white.opacity(0.8))
                    }
                    .padding(.horizontal, 9)
                    .padding(.vertical, 5)
                    .background(Color.white.opacity(0.08), in: Capsule())
                }
                .buttonStyle(PressScaleButtonStyle(scale: 0.94))
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(Color(hex: pal.codeHeader))

            ScrollView(.horizontal, showsIndicators: false) {
                Text(visibleCode)
                    .font(.system(size: 12.4, design: .monospaced))
                    .foregroundStyle(Color(hex: "#E8E8EC"))
                    .textSelection(.enabled)
                    .padding(12)
                    .fixedSize(horizontal: true, vertical: false)
            }
            .background(Color(hex: pal.codeBg))

            if collapseLong && lineCount > 14 {
                Button {
                    withAnimation(.easeInOut(duration: 0.2)) { expanded.toggle() }
                } label: {
                    Text(expanded ? "Show less" : "Show all \(lineCount) lines")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(Color.white.opacity(0.82))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 8)
                        .background(Color(hex: pal.codeHeader))
                }
                .buttonStyle(.plain)
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private var visibleCode: String {
        if isCollapsed {
            return code.components(separatedBy: "\n").prefix(14).joined(separator: "\n") + "\n…"
        }
        return code
    }
}
