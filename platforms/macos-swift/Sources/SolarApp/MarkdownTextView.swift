// Solar for macOS 6.0.0 — Native SwiftUI Markdown renderer: headings, paragraphs, lists, quotes,
// tables, dividers and syntax-highlighted fenced code blocks with a real NSPasteboard Copy button
// and the ✓ Copied morph animation.
import SwiftUI
import AppKit

struct MarkdownTextView: View {
    let text: String
    var onOpenLink: ((String) -> Void)? = nil
    @Environment(\.solar) private var theme

    var body: some View {
        let blocks = Markdown.parse(text)
        VStack(alignment: .leading, spacing: 10) {
            ForEach(blocks) { block in
                blockView(block)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .textSelection(.enabled)
    }

    @ViewBuilder
    private func blockView(_ block: MdBlock) -> some View {
        switch block.kind {
        case .heading:
            inlineText(block.text)
                .font(.system(size: headingSize(block.level), weight: .bold))
                .foregroundStyle(theme.text)
        case .paragraph:
            inlineText(block.text)
                .font(.system(size: 14))
                .foregroundStyle(theme.text)
                .lineSpacing(4)
                .fixedSize(horizontal: false, vertical: true)
        case .bullet:
            VStack(alignment: .leading, spacing: 5) {
                ForEach(Array(block.lines.enumerated()), id: \.offset) { _, line in
                    HStack(alignment: .firstTextBaseline, spacing: 8) {
                        Text("•")
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(theme.coral)
                        inlineText(line).font(.system(size: 14)).foregroundStyle(theme.text).lineSpacing(3)
                    }
                }
            }
        case .numbered:
            VStack(alignment: .leading, spacing: 5) {
                ForEach(Array(block.lines.enumerated()), id: \.offset) { idx, line in
                    HStack(alignment: .firstTextBaseline, spacing: 8) {
                        Text("\(idx + 1).")
                            .font(.system(size: 14, weight: .semibold, design: .rounded))
                            .foregroundStyle(theme.sub)
                            .frame(minWidth: 18, alignment: .trailing)
                        inlineText(line).font(.system(size: 14)).foregroundStyle(theme.text).lineSpacing(3)
                    }
                }
            }
        case .code:
            CodeBlockView(language: block.language, code: block.text)
        case .quote:
            HStack(alignment: .top, spacing: 10) {
                RoundedRectangle(cornerRadius: 2)
                    .fill(theme.coral)
                    .frame(width: 3)
                inlineText(block.text)
                    .font(.system(size: 14))
                    .italic()
                    .foregroundStyle(theme.sub)
            }
            .fixedSize(horizontal: false, vertical: true)
        case .table:
            tableBlock(block.rows)
        case .divider:
            Rectangle().fill(theme.line).frame(height: 1).padding(.vertical, 2)
        }
    }

    private func headingSize(_ level: Int) -> CGFloat {
        switch level {
        case 1: return 22
        case 2: return 19
        case 3: return 17
        case 4: return 15.5
        default: return 14.5
        }
    }

    private func inlineText(_ s: String) -> Text {
        let tokens = InlineMarkdown.parse(s)
        var attr = AttributedString()
        for t in tokens {
            var part = AttributedString(t.text)
            if t.bold { part.font = .system(size: 14, weight: .bold) }
            if t.italic { part.font = .system(size: 14).italic() }
            if t.code {
                part.font = .system(size: 13, design: .monospaced)
                part.foregroundColor = theme.coralText
                part.backgroundColor = theme.codeBg
            }
            if let link = t.link {
                part.foregroundColor = theme.blue
                part.underlineStyle = .single
                if let url = URL(string: link) { part.link = url }
            }
            attr += part
        }
        return Text(attr)
    }

    private func tableBlock(_ rows: [[String]]) -> some View {
        VStack(spacing: 0) {
            ForEach(Array(rows.enumerated()), id: \.offset) { idx, row in
                HStack(spacing: 0) {
                    ForEach(Array(row.enumerated()), id: \.offset) { _, cell in
                        inlineText(cell)
                            .font(.system(size: 13, weight: idx == 0 ? .semibold : .regular))
                            .foregroundStyle(theme.text)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 7)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
                .background(idx == 0 ? theme.fill2.opacity(0.7) : (idx % 2 == 0 ? theme.fill.opacity(0.45) : Color.clear))
                if idx < rows.count - 1 {
                    Rectangle().fill(theme.line).frame(height: 0.5)
                }
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).stroke(theme.line, lineWidth: 0.5))
    }
}

// MARK: - Code block with Copy → ✓ Copied morph

struct CodeBlockView: View {
    let language: String
    let code: String
    @State private var copied = false
    @Environment(\.solar) private var theme

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text(language.isEmpty ? "code" : language.lowercased())
                    .font(.system(size: 11, weight: .semibold, design: .monospaced))
                    .foregroundStyle(theme.faint)
                Spacer()
                Button {
                    copy()
                } label: {
                    HStack(spacing: 4) {
                        Image(systemName: copied ? "checkmark" : "doc.on.doc")
                            .font(.system(size: 10.5, weight: .semibold))
                        Text(copied ? "Copied" : "Copy")
                            .font(.system(size: 11.5, weight: .semibold))
                    }
                    .foregroundStyle(copied ? theme.up : theme.sub)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 4)
                    .contentShape(RoundedRectangle(cornerRadius: 6))
                }
                .buttonStyle(.plain)
                .help("Copy code")
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 7)
            Rectangle().fill(theme.line.opacity(0.7)).frame(height: 0.5)
            ScrollView(.horizontal, showsIndicators: true) {
                Text(highlighted())
                    .font(.system(size: 12.5, design: .monospaced))
                    .lineSpacing(3)
                    .padding(12)
                    .textSelection(.enabled)
            }
        }
        .background(theme.codeBg, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).stroke(theme.line, lineWidth: 0.5))
    }

    private func copy() {
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(code, forType: .string)
        withAnimation(.spring(response: 0.3, dampingFraction: 0.75)) { copied = true }
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: 1_600_000_000)
            withAnimation(.easeOut(duration: 0.2)) { copied = false }
        }
    }

    private func highlighted() -> AttributedString {
        let lang = CodingEngine.fileLanguage("file." + language)
        let tokens = CodeHighlighter.tokenize(code, language: language.isEmpty ? lang : language,
                                              maxChars: CodeHighlighter.maxHighlightChars,
                                              maxTokens: CodeHighlighter.maxHighlightTokens)
        var out = AttributedString()
        for tok in tokens {
            var part = AttributedString(tok.text)
            switch tok.kind {
            case .plain: part.foregroundColor = theme.synPlain
            case .keyword: part.foregroundColor = theme.synKw
            case .string: part.foregroundColor = theme.synStr
            case .comment: part.foregroundColor = theme.synCom
            case .number: part.foregroundColor = theme.synNum
            case .type: part.foregroundColor = theme.synTyp
            case .tag: part.foregroundColor = theme.synTag
            }
            out += part
        }
        return out
    }
}
