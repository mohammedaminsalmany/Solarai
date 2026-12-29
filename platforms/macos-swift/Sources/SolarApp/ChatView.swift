// Solar for macOS 6.0.0 — ChatView: pure #FFFFFF Light canvas, zero mode toggles, clean + attach
// menu, right-aligned #B7DEFB user pill, left-aligned #F4F5F7 ••• typing pill / AI answer card
// (Markdown + code Copy morph), detached #EBEEF2 Sources · N › pill, inline Stock Market / Weather /
// FX / AI Image / Approval / Coding cards, Retry card on offline.
import SwiftUI
import AppKit
import UniformTypeIdentifiers

struct ChatView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    @State private var draft = ""
    @State private var attachment: AttachmentInfo?
    @State private var showFindBar = false
    @State private var findQuery = ""
    @FocusState private var composerFocused: Bool

    var body: some View {
        VStack(spacing: 0) {
            header
            if showFindBar { findBar }
            messageList
            composer
        }
        .background(theme.chatCanvas)
        .onReceive(NotificationCenter.default.publisher(for: .solarCommand)) { note in
            if let cmd = note.userInfo?["command"] as? String, cmd == "find", state.page == .chat {
                withAnimation { showFindBar = true }
            }
        }
    }

    // MARK: Header

    private var header: some View {
        HStack(spacing: 10) {
            Text(state.activeConversation?.title ?? "New chat")
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(theme.text)
                .lineLimit(1)
            SolarChip(text: "Solar Ultra", color: theme.coralText, background: theme.coralSoft)
            Spacer()
            if !state.activeMessages.isEmpty {
                SolarIconButton(systemName: "magnifyingglass", help: "Find in conversation (⌘F)") {
                    withAnimation { showFindBar.toggle() }
                }
                SolarIconButton(systemName: "square.and.pencil", help: "New chat (⌘N)") { state.newChat() }
            }
        }
        .padding(.leading, 22)
        .padding(.trailing, 16)
        .padding(.top, 12)
        .padding(.bottom, 8)
        .background(theme.chatCanvas)
    }

    private var findBar: some View {
        let matches = matchingIds
        return HStack(spacing: 8) {
            Image(systemName: "magnifyingglass").foregroundStyle(theme.faint).font(.system(size: 12))
            TextField("Find in conversation", text: $findQuery)
                .textFieldStyle(.plain)
                .font(.system(size: 13))
                .foregroundStyle(theme.text)
            Text(findQuery.isEmpty ? "" : "\(matches.count) match\(matches.count == 1 ? "" : "es")")
                .font(.system(size: 11.5))
                .foregroundStyle(theme.faint)
            Button("Done") {
                withAnimation { showFindBar = false; findQuery = "" }
            }
            .buttonStyle(.plain)
            .font(.system(size: 12, weight: .semibold))
            .foregroundStyle(theme.coral)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 8)
        .background(theme.fill, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
        .padding(.horizontal, 18)
        .padding(.bottom, 6)
    }

    private var matchingIds: [String] {
        let q = findQuery.trimmingCharacters(in: .whitespaces).lowercased()
        guard !q.isEmpty else { return [] }
        return state.activeMessages.filter { $0.content.lowercased().contains(q) }.map { $0.id }
    }

    // MARK: Messages

    private var messageList: some View {
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 16) {
                    if state.activeMessages.isEmpty {
                        EmptyChatHero { prompt in
                            state.send(prompt)
                        }
                    }
                    ForEach(state.activeMessages) { msg in
                        messageRow(msg)
                            .id(msg.id)
                    }
                    Color.clear.frame(height: 8).id("chat-bottom")
                }
                .padding(.horizontal, 22)
                .padding(.top, 10)
                .padding(.bottom, 12)
                .frame(maxWidth: 820, alignment: .leading)
                .frame(maxWidth: .infinity)
            }
            .solarScrollEdgeFog()
            .onChange(of: state.activeMessages.count) { _, _ in
                withAnimation(.easeOut(duration: 0.2)) { proxy.scrollTo("chat-bottom", anchor: .bottom) }
            }
            .onChange(of: state.activeMessages.last?.content) { _, _ in
                proxy.scrollTo("chat-bottom", anchor: .bottom)
            }
            .onChange(of: findQuery) { _, _ in
                if let first = matchingIds.first {
                    withAnimation { proxy.scrollTo(first, anchor: .center) }
                }
            }
        }
    }

    @ViewBuilder
    private func messageRow(_ msg: ChatMessage) -> some View {
        if msg.role == .user {
            userRow(msg)
        } else if msg.role == .assistant {
            assistantRow(msg)
        }
    }

    private func userRow(_ msg: ChatMessage) -> some View {
        HStack(alignment: .top) {
            Spacer(minLength: 60)
            VStack(alignment: .trailing, spacing: 5) {
                if let name = msg.attachmentName {
                    HStack(spacing: 5) {
                        Image(systemName: "paperclip").font(.system(size: 10.5, weight: .semibold))
                        Text(name).font(.system(size: 11.5, weight: .medium)).lineLimit(1)
                        if let summary = msg.attachmentSummary {
                            Text("· " + summary).font(.system(size: 11)).foregroundStyle(theme.sub).lineLimit(1)
                        }
                    }
                    .foregroundStyle(theme.sub)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(theme.chatCard, in: Capsule())
                }
                Text(msg.content)
                    .font(.system(size: 14.5))
                    .foregroundStyle(theme.userText)
                    .lineSpacing(3)
                    .textSelection(.enabled)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 11)
                    .background(theme.chatUserBubble, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    private func assistantRow(_ msg: ChatMessage) -> some View {
        VStack(alignment: .leading, spacing: 9) {
            let isTyping = state.typingMessageId == msg.id
            let hasCards = msg.weather != nil || msg.market != nil || msg.fx != nil || msg.artKind != nil || msg.codeStatus != nil || msg.agent != nil || msg.aiError != nil

            if msg.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && isTyping && !hasCards {
                TypingPill()
            } else if !msg.content.isEmpty {
                VStack(alignment: .leading, spacing: 8) {
                    MarkdownTextView(text: msg.content) { link in
                        if !link.isEmpty { state.openInBrowser(link) }
                    }
                    HStack(spacing: 4) {
                        Button {
                            copyMessage(msg.content)
                        } label: {
                            Label("Copy", systemImage: "doc.on.doc")
                                .font(.system(size: 11.5, weight: .semibold))
                                .foregroundStyle(theme.sub)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 4)
                                .contentShape(RoundedRectangle(cornerRadius: 7))
                        }
                        .buttonStyle(.plain)
                        .help("Copy reply")
                        Button {
                            if state.voice.isSpeaking {
                                state.voice.stop()
                            } else {
                                state.voiceSpeak(msg.content)
                            }
                        } label: {
                            Label(state.voice.isSpeaking ? "Stop" : "Read aloud", systemImage: state.voice.isSpeaking ? "stop.fill" : "speaker.wave.2.fill")
                                .font(.system(size: 11.5, weight: .semibold))
                                .foregroundStyle(state.voice.isSpeaking ? theme.coral : theme.sub)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 4)
                                .contentShape(RoundedRectangle(cornerRadius: 7))
                        }
                        .buttonStyle(.plain)
                        .help("Read aloud (English)")
                        if msg.offline {
                            SolarChip(text: "Offline reply", color: theme.amberText, background: theme.amberSoft)
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 13)
                .background(theme.chatCard, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                .frame(maxWidth: .infinity, alignment: .leading)
            }

            if let w = msg.weather { WeatherInlineCard(snap: w) }
            if let m = msg.market { MarketInlineCard(snap: m) }
            if let fx = msg.fx { FxInlineCard(snap: fx) }
            if msg.artKind != nil { ImageCard(msg: msg) }
            if msg.codeStatus != nil { CodingCard(msg: msg) }
            if let agent = msg.agent { AgentCardView(msg: msg, card: agent) }
            if msg.aiError != nil { RetryCard(onRetry: { state.retry(msg.id) }) }
            if !msg.sources.isEmpty { SourcesPill(sources: msg.sources) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func copyMessage(_ text: String) {
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(text, forType: .string)
    }

    // MARK: Composer

    private var composer: some View {
        VStack(spacing: 8) {
            if let a = attachment {
                HStack(spacing: 8) {
                    Image(systemName: a.isImage ? "photo.fill" : "doc.fill")
                        .foregroundStyle(theme.coral)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(a.name).font(.system(size: 12.5, weight: .semibold)).foregroundStyle(theme.text).lineLimit(1)
                        Text(a.summary).font(.system(size: 11)).foregroundStyle(theme.faint).lineLimit(1)
                    }
                    Spacer()
                    SolarIconButton(systemName: "xmark", size: 11, help: "Remove attachment") { attachment = nil }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .background(theme.chatCard, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            }
            HStack(alignment: .bottom, spacing: 8) {
                Menu {
                    Button {
                        pickAttachment()
                    } label: {
                        Label("Attach file or image…", systemImage: "paperclip")
                    }
                } label: {
                    Image(systemName: "plus")
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(theme.sub)
                        .frame(width: 34, height: 34)
                        .contentShape(Circle())
                }
                .menuStyle(.borderlessButton)
                .menuIndicator(.hidden)
                .fixedSize()
                .help("Attach file or image")

                TextField("Message Solar…", text: $draft, axis: .vertical)
                    .textFieldStyle(.plain)
                    .font(.system(size: 14.5))
                    .foregroundStyle(theme.text)
                    .lineLimit(1...6)
                    .focused($composerFocused)
                    .padding(.vertical, 8)
                    .onSubmit { sendDraft() }

                Button {
                    sendDraft()
                } label: {
                    Image(systemName: state.isSending ? "stop.fill" : "arrow.up")
                        .font(.system(size: 13, weight: .bold))
                        .foregroundStyle(.white)
                        .frame(width: 34, height: 34)
                        .background(canSend ? theme.coral : theme.faint.opacity(0.5), in: Circle())
                }
                .buttonStyle(.plain)
                .disabled(!canSend)
                .help(state.isSending ? "Solar is replying…" : "Send (Enter)")
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 7)
            .background(theme.chatCard, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
        }
        .padding(.horizontal, 22)
        .padding(.top, 8)
        .padding(.bottom, 16)
        .frame(maxWidth: 820)
        .frame(maxWidth: .infinity)
        .background(theme.chatCanvas)
    }

    private var canSend: Bool {
        !state.isSending && (!draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || attachment != nil)
    }

    private func sendDraft() {
        guard canSend else { return }
        let text = draft
        let att = attachment
        draft = ""
        attachment = nil
        state.send(text, attachment: att)
    }

    private func pickAttachment() {
        let panel = NSOpenPanel()
        panel.allowsMultipleSelection = false
        panel.canChooseDirectories = false
        panel.canChooseFiles = true
        panel.title = "Attach file or image"
        panel.prompt = "Attach"
        if panel.runModal() == .OK, let url = panel.url {
            attachment = state.makeAttachment(from: url)
        }
    }
}

// MARK: - Empty chat hero

struct EmptyChatHero: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    let onPrompt: (String) -> Void
    @State private var greetingIndex = 0

    private let greetings = [
        "Good day — what can I help you with?",
        "Ask anything. I'm listening.",
        "What shall we build today?",
        "Ready when you are.",
    ]

    private let suggestions: [(String, String)] = [
        ("sun.max.fill", "What's the weather today?"),
        ("chart.line.uptrend.xyaxis", "Show me the stock market"),
        ("newspaper.fill", "Summarize today's top news"),
        ("chevron.left.forwardslash.chevron.right", "Build a to-do app"),
    ]

    var body: some View {
        VStack(spacing: 18) {
            Spacer(minLength: 40)
            ZStack {
                Circle().fill(theme.coralGradient).frame(width: 62, height: 62)
                Image(systemName: "sun.max.fill").font(.system(size: 28, weight: .bold)).foregroundStyle(.white)
            }
            .shadow(color: theme.coral.opacity(0.28), radius: 16, x: 0, y: 8)
            Text(greetings[greetingIndex])
                .font(.system(size: 22, weight: .bold, design: .rounded))
                .foregroundStyle(theme.text)
                .multilineTextAlignment(.center)
                .animation(.easeInOut(duration: 0.3), value: greetingIndex)
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 190), spacing: 10)], spacing: 10) {
                ForEach(suggestions, id: \.1) { item in
                    Button {
                        onPrompt(item.1)
                    } label: {
                        HStack(spacing: 8) {
                            Image(systemName: item.0).font(.system(size: 12.5, weight: .semibold)).foregroundStyle(theme.coral)
                            Text(item.1).font(.system(size: 13, weight: .medium)).foregroundStyle(theme.text).lineLimit(1)
                            Spacer()
                        }
                        .padding(.horizontal, 12)
                        .padding(.vertical, 10)
                        .background(theme.chatCard, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                        .contentShape(RoundedRectangle(cornerRadius: 14))
                    }
                    .buttonStyle(.plain)
                }
            }
            .frame(maxWidth: 520)
            Spacer(minLength: 40)
        }
        .frame(maxWidth: .infinity)
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 4_000_000_000)
                withAnimation { greetingIndex = (greetingIndex + 1) % greetings.count }
            }
        }
    }
}

// MARK: - Typing pill (#F4F5F7 ••• )

struct TypingPill: View {
    @Environment(\.solar) private var theme
    @State private var phase = 0.0

    var body: some View {
        HStack(spacing: 5) {
            ForEach(0..<3, id: \.self) { i in
                Circle()
                    .fill(theme.sub.opacity(0.55 + 0.45 * dotOpacity(i)))
                    .frame(width: 6, height: 6)
                    .scaleEffect(0.85 + 0.3 * dotOpacity(i))
            }
        }
        .padding(.horizontal, 15)
        .padding(.vertical, 12)
        .background(theme.chatCard, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .onAppear {
            withAnimation(.linear(duration: 1.1).repeatForever(autoreverses: false)) { phase = 3.0 }
        }
    }

    private func dotOpacity(_ index: Int) -> Double {
        let p = (phase - Double(index)).truncatingRemainder(dividingBy: 3.0)
        let v = p < 0 ? p + 3 : p
        return max(0, 1 - abs(v - 0.5) * 1.6)
    }
}

// MARK: - Sources pill (3 overlapping favicons + coral globe)

struct SourcesPill: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    let sources: [SourceLink]
    @State private var showPopover = false

    var body: some View {
        Button {
            showPopover.toggle()
        } label: {
            HStack(spacing: 7) {
                HStack(spacing: -6) {
                    ForEach(Array(sources.prefix(3).enumerated()), id: \.offset) { idx, s in
                        favicon(for: s)
                            .frame(width: 18, height: 18)
                            .clipShape(Circle())
                            .overlay(Circle().stroke(theme.chatCanvas, lineWidth: 1.5))
                            .zIndex(Double(3 - idx))
                    }
                    Image(systemName: "globe")
                        .font(.system(size: 10, weight: .bold))
                        .foregroundStyle(.white)
                        .frame(width: 18, height: 18)
                        .background(theme.coral, in: Circle())
                        .overlay(Circle().stroke(theme.chatCanvas, lineWidth: 1.5))
                }
                Text("Sources · \(sources.count)")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(theme.sub)
                Image(systemName: "chevron.right")
                    .font(.system(size: 9.5, weight: .bold))
                    .foregroundStyle(theme.faint)
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 6)
            .background(theme.chatSourcesPill, in: Capsule())
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .popover(isPresented: $showPopover, arrowEdge: .bottom) {
            ScrollView {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Sources").font(.system(size: 13, weight: .bold)).foregroundStyle(theme.text).padding(.bottom, 4)
                    ForEach(sources) { s in
                        Button {
                            showPopover = false
                            if !s.url.isEmpty { state.openInBrowser(s.url) }
                        } label: {
                            HStack(alignment: .top, spacing: 9) {
                                favicon(for: s).frame(width: 20, height: 20).clipShape(Circle())
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(s.title).font(.system(size: 12.5, weight: .semibold)).foregroundStyle(theme.text).lineLimit(2).multilineTextAlignment(.leading)
                                    Text(s.publisher.isEmpty ? s.domain : s.publisher).font(.system(size: 11)).foregroundStyle(theme.faint)
                                }
                                Spacer()
                            }
                            .padding(.horizontal, 8)
                            .padding(.vertical, 6)
                            .contentShape(RoundedRectangle(cornerRadius: 8))
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(12)
            }
            .frame(width: 320, height: min(360, CGFloat(max(120, sources.count * 54 + 44))))
        }
    }

    @ViewBuilder
    private func favicon(for s: SourceLink) -> some View {
        let domain = s.domain.isEmpty ? BrowserURL.domainOf(s.url) : s.domain
        if !domain.isEmpty, let url = URL(string: "https://www.google.com/s2/favicons?domain=\(domain)&sz=64") {
            AsyncImage(url: url) { phase in
                if let image = phase.image {
                    image.resizable().aspectRatio(contentMode: .fill)
                } else {
                    Image(systemName: "globe").font(.system(size: 9, weight: .bold)).foregroundStyle(theme.sub)
                        .frame(maxWidth: .infinity, maxHeight: .infinity).background(theme.fill2)
                }
            }
        } else {
            Image(systemName: "globe").font(.system(size: 9, weight: .bold)).foregroundStyle(theme.sub)
                .frame(maxWidth: .infinity, maxHeight: .infinity).background(theme.fill2)
        }
    }
}

// MARK: - Inline cards

struct WeatherInlineCard: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    let snap: WeatherSnapshot

    var body: some View {
        let f = state.settings.weatherUnits.lowercased() == "f"
        let glyph = WeatherEngine.describeCode(snap.current.weatherCode, isDay: snap.current.isDay).glyph
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .center, spacing: 14) {
                Image(systemName: glyph)
                    .symbolRenderingMode(.multicolor)
                    .font(.system(size: 34))
                VStack(alignment: .leading, spacing: 2) {
                    Text(snap.placeName + (snap.country.isEmpty ? "" : ", \(snap.country)"))
                        .font(.system(size: 13, weight: .semibold)).foregroundStyle(theme.sub)
                    Text(WeatherEngine.tempText(snap.current.tempC, fahrenheit: f))
                        .font(.system(size: 30, weight: .bold, design: .rounded)).foregroundStyle(theme.text)
                    Text("Feels \(WeatherEngine.tempText(snap.current.feelsC, fahrenheit: f)) · Humidity \(snap.current.humidity)% · \(WeatherEngine.windArrow(snap.current.windDir)) \(WeatherEngine.windText(snap.current.windKmh, fahrenheit: f))")
                        .font(.system(size: 12)).foregroundStyle(theme.sub)
                }
                Spacer()
                if let air = snap.air {
                    VStack(alignment: .trailing, spacing: 2) {
                        Text("AQI \(Int(air.usAqi.rounded()))").font(.system(size: 13, weight: .bold)).foregroundStyle(theme.text)
                        Text(air.category).font(.system(size: 10.5)).foregroundStyle(theme.faint).lineLimit(1)
                    }
                }
            }
            if !snap.hours.isEmpty {
                HStack(spacing: 0) {
                    ForEach(snap.hours.prefix(8)) { h in
                        VStack(spacing: 4) {
                            Text(hourLabel(h.time)).font(.system(size: 10.5, weight: .medium)).foregroundStyle(theme.faint)
                            Image(systemName: WeatherEngine.describeCode(h.code, isDay: h.isDay).glyph)
                                .symbolRenderingMode(.multicolor).font(.system(size: 14))
                            Text(WeatherEngine.tempText(h.tempC, fahrenheit: f)).font(.system(size: 12, weight: .semibold)).foregroundStyle(theme.text)
                        }
                        .frame(maxWidth: .infinity)
                    }
                }
                .padding(.vertical, 8)
                .background(theme.fill.opacity(0.6), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            }
            if !snap.days.isEmpty {
                HStack(spacing: 0) {
                    ForEach(snap.days.prefix(5)) { d in
                        VStack(spacing: 3) {
                            Text(dayLabel(d.date)).font(.system(size: 10.5, weight: .semibold)).foregroundStyle(theme.sub)
                            Image(systemName: WeatherEngine.describeCode(d.code).glyph).symbolRenderingMode(.multicolor).font(.system(size: 13))
                            Text("\(WeatherEngine.tempText(d.maxC, fahrenheit: f, digits: 0)) / \(WeatherEngine.tempText(d.minC, fahrenheit: f, digits: 0))")
                                .font(.system(size: 11, weight: .medium)).foregroundStyle(theme.text).lineLimit(1).minimumScaleFactor(0.8)
                        }
                        .frame(maxWidth: .infinity)
                    }
                }
            }
            HStack {
                Text("Live · \(snap.source)").font(.system(size: 10.5)).foregroundStyle(theme.faint)
                Spacer()
                Button("Open Explore") { state.page = .explore }
                    .buttonStyle(.plain).font(.system(size: 11.5, weight: .semibold)).foregroundStyle(theme.coral)
            }
        }
        .padding(14)
        .frame(maxWidth: 560, alignment: .leading)
        .background(theme.chatCard, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
    }

    private func hourLabel(_ d: Date) -> String {
        let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "ha"
        return f.string(from: d).lowercased()
    }

    private func dayLabel(_ d: Date) -> String {
        let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "EEE"
        return f.string(from: d)
    }
}

struct MarketInlineCard: View {
    @Environment(\.solar) private var theme
    let snap: MarketSnapshot

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Stock Market").font(.system(size: 13, weight: .bold)).foregroundStyle(theme.text)
                Spacer()
                Text(snap.live ? "Live · \(snap.source)" : (snap.error.isEmpty ? snap.source : snap.error))
                    .font(.system(size: 10.5)).foregroundStyle(theme.faint)
            }
            if snap.quotes.isEmpty {
                Text("Market data could not be reached right now.").font(.system(size: 12.5)).foregroundStyle(theme.sub)
            } else {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 170), spacing: 10)], spacing: 10) {
                    ForEach(snap.quotes) { q in
                        MarketQuoteCell(quote: q)
                    }
                }
            }
        }
        .padding(14)
        .frame(maxWidth: 560, alignment: .leading)
        .background(theme.chatCard, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
    }
}

struct FxInlineCard: View {
    @Environment(\.solar) private var theme
    let snap: FxSnapshot

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Currency Prices").font(.system(size: 13, weight: .bold)).foregroundStyle(theme.text)
                Spacer()
                Text(snap.live ? "Live · \(snap.source)" : (snap.error.isEmpty ? snap.source : snap.error))
                    .font(.system(size: 10.5)).foregroundStyle(theme.faint)
            }
            if snap.quotes.isEmpty {
                Text("Currency prices could not be reached right now.").font(.system(size: 12.5)).foregroundStyle(theme.sub)
            } else {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 170), spacing: 10)], spacing: 10) {
                    ForEach(snap.quotes) { q in
                        FxQuoteCell(quote: q)
                    }
                }
            }
        }
        .padding(14)
        .frame(maxWidth: 560, alignment: .leading)
        .background(theme.chatCard, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
    }
}

struct SparklineShape: Shape {
    let values: [Double]

    func path(in rect: CGRect) -> Path {
        var path = Path()
        guard values.count >= 2 else { return path }
        let minV = values.min() ?? 0
        let maxV = values.max() ?? 1
        let span = max(maxV - minV, 0.000001)
        for (i, v) in values.enumerated() {
            let x = rect.minX + rect.width * CGFloat(i) / CGFloat(values.count - 1)
            let y = rect.maxY - rect.height * CGFloat((v - minV) / span)
            if i == 0 { path.move(to: CGPoint(x: x, y: y)) } else { path.addLine(to: CGPoint(x: x, y: y)) }
        }
        return path
    }
}

struct MarketQuoteCell: View {
    @Environment(\.solar) private var theme
    let quote: MarketQuote

    var body: some View {
        let up = quote.change >= 0
        VStack(alignment: .leading, spacing: 5) {
            HStack {
                Text(quote.name).font(.system(size: 12, weight: .semibold)).foregroundStyle(theme.text).lineLimit(1)
                Spacer()
                if quote.spark.count >= 2 {
                    SparklineShape(values: MarketEngine.downsample(quote.spark, max: 32))
                        .stroke(up ? theme.up : theme.down, style: StrokeStyle(lineWidth: 1.6, lineCap: .round, lineJoin: .round))
                        .frame(width: 46, height: 18)
                }
            }
            Text(MarketEngine.priceText(quote.price))
                .font(.system(size: 16, weight: .bold, design: .rounded))
                .monospacedDigit()
                .foregroundStyle(theme.text)
            Text(MarketEngine.changeText(quote.change, quote.changePercent))
                .font(.system(size: 11, weight: .semibold))
                .monospacedDigit()
                .foregroundStyle(up ? theme.up : theme.down)
                .padding(.horizontal, 7).padding(.vertical, 3)
                .background(up ? theme.upSoft : theme.downSoft, in: Capsule())
        }
        .padding(10)
        .background(theme.fill.opacity(0.55), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

struct FxQuoteCell: View {
    @Environment(\.solar) private var theme
    let quote: FxQuote

    var body: some View {
        let up = quote.change >= 0
        VStack(alignment: .leading, spacing: 5) {
            HStack {
                Text(quote.name).font(.system(size: 12, weight: .semibold)).foregroundStyle(theme.text).lineLimit(1)
                Spacer()
                if quote.spark.count >= 2 {
                    SparklineShape(values: MarketEngine.downsample(quote.spark, max: 32))
                        .stroke((quote.hasChange ? (up ? theme.up : theme.down) : theme.faint), style: StrokeStyle(lineWidth: 1.6, lineCap: .round, lineJoin: .round))
                        .frame(width: 46, height: 18)
                }
            }
            Text(MarketEngine.fxPriceText(quote.price))
                .font(.system(size: 16, weight: .bold, design: .rounded))
                .monospacedDigit()
                .foregroundStyle(theme.text)
            if quote.hasChange {
                Text((up ? "▲ " : "▼ ") + MarketEngine.fxChangePercentText(quote.changePercent))
                    .font(.system(size: 11, weight: .semibold))
                    .monospacedDigit()
                    .foregroundStyle(up ? theme.up : theme.down)
                    .padding(.horizontal, 7).padding(.vertical, 3)
                    .background(up ? theme.upSoft : theme.downSoft, in: Capsule())
            } else {
                Text("latest rate").font(.system(size: 10.5)).foregroundStyle(theme.faint)
            }
        }
        .padding(10)
        .background(theme.fill.opacity(0.55), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

// MARK: - AI image card

struct ImageCard: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    let msg: ChatMessage
    @State private var copiedPath = false

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if msg.artKind == "image-failed" {
                HStack(spacing: 10) {
                    Image(systemName: "photo.badge.exclamationmark").foregroundStyle(theme.coral)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Image could not be created").font(.system(size: 13, weight: .semibold)).foregroundStyle(theme.text)
                        Text(msg.artError ?? "Try again in a moment.").font(.system(size: 12)).foregroundStyle(theme.sub)
                    }
                    Spacer()
                    Button("Retry") { state.retry(msg.id) }
                        .buttonStyle(SolarGlassButtonStyle(tint: theme.coral))
                }
                .padding(14)
                .background(theme.chatCard, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            } else if let mark = msg.artMark, let data = ImageStore.readBytes(mark), let ns = NSImage(data: data) {
                Image(nsImage: ns)
                    .resizable()
                    .aspectRatio(contentMode: .fit)
                    .frame(maxWidth: 440, maxHeight: 440)
                    .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                    .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(theme.line.opacity(0.7), lineWidth: 0.5))
                HStack(spacing: 8) {
                    if let prompt = msg.artPrompt, !prompt.isEmpty {
                        Text(prompt).font(.system(size: 11.5)).foregroundStyle(theme.faint).lineLimit(2)
                    }
                    Spacer()
                    Button {
                        saveImage(data: data)
                    } label: {
                        Label("Save", systemImage: "square.and.arrow.down").font(.system(size: 11.5, weight: .semibold))
                    }
                    .buttonStyle(SolarGlassButtonStyle())
                }
                .frame(maxWidth: 440)
            } else {
                HStack(spacing: 10) {
                    ProgressView().controlSize(.small)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Creating image…").font(.system(size: 13, weight: .semibold)).foregroundStyle(theme.text)
                        if let p = msg.artPrompt { Text(p).font(.system(size: 11.5)).foregroundStyle(theme.faint).lineLimit(1) }
                    }
                }
                .padding(14)
                .frame(minWidth: 280, alignment: .leading)
                .background(theme.chatCard, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            }
        }
    }

    private func saveImage(data: Data) {
        let panel = NSSavePanel()
        panel.nameFieldStringValue = ImageStore.suggestFileName(msg.artPrompt, mime: ImageEngine.sniffMime(data) ?? "image/png")
        panel.title = "Save image"
        if panel.runModal() == .OK, let url = panel.url {
            try? data.write(to: url)
            state.showToast("Image saved")
        }
    }
}

// MARK: - Coding Studio card

struct CodingCard: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    let msg: ChatMessage
    @State private var copied = false

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if msg.codeStatus == "coding" {
                HStack(spacing: 10) {
                    ProgressView().controlSize(.small)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Coding…").font(.system(size: 13.5, weight: .bold)).foregroundStyle(theme.text)
                        Text(msg.codeSummary ?? "Planning architecture…").font(.system(size: 12)).foregroundStyle(theme.sub)
                    }
                    Spacer()
                }
            } else if msg.codeStatus == "done" {
                HStack(spacing: 8) {
                    Image(systemName: "chevron.left.forwardslash.chevron.right")
                        .font(.system(size: 13, weight: .bold)).foregroundStyle(theme.coral)
                    Text(msg.codeTitle ?? "Project").font(.system(size: 14, weight: .bold)).foregroundStyle(theme.text).lineLimit(1)
                    Spacer()
                }
                if let chips = msg.codeChips, !chips.isEmpty {
                    HStack(spacing: 6) {
                        ForEach(chips, id: \.self) { c in
                            SolarChip(text: c, color: theme.sub, background: theme.fill2)
                        }
                    }
                }
                if let summary = msg.codeSummary, !summary.isEmpty {
                    Text(summary).font(.system(size: 12.5)).foregroundStyle(theme.sub).lineLimit(3)
                }
                HStack(spacing: 8) {
                    Button {
                        copyAll()
                    } label: {
                        Label(copied ? "Copied" : "Copy", systemImage: copied ? "checkmark" : "doc.on.doc")
                            .font(.system(size: 12, weight: .semibold))
                    }
                    .buttonStyle(SolarGlassButtonStyle(tint: copied ? theme.up : nil))
                    Button {
                        exportZip()
                    } label: {
                        Label("Export ZIP", systemImage: "archivebox")
                            .font(.system(size: 12, weight: .semibold))
                    }
                    .buttonStyle(SolarGlassButtonStyle())
                    Spacer()
                    Button {
                        if let id = msg.codeProjectId { state.openCodingStudio(projectId: id) }
                    } label: {
                        Label("Open", systemImage: "arrow.up.forward.app.fill")
                            .font(.system(size: 12.5, weight: .bold))
                    }
                    .buttonStyle(SolarProminentGlassButtonStyle(tint: theme.coral))
                }
            } else {
                HStack(spacing: 10) {
                    Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(theme.coral)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Coding Studio could not finish").font(.system(size: 13, weight: .semibold)).foregroundStyle(theme.text)
                        Text(msg.codeError ?? "Try again.").font(.system(size: 12)).foregroundStyle(theme.sub)
                    }
                    Spacer()
                    Button("Retry") { state.retry(msg.id) }
                        .buttonStyle(SolarGlassButtonStyle(tint: theme.coral))
                }
            }
        }
        .padding(14)
        .frame(maxWidth: 560, alignment: .leading)
        .background(theme.chatCard, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
    }

    private var project: CodingProject? {
        state.project(msg.codeProjectId)
    }

    private func copyAll() {
        guard let project = project else { return }
        let text = project.files.map { "<<<FILE:\($0.name)>>>\n\($0.content)\n<<<END>>>" }.joined(separator: "\n\n")
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(text, forType: .string)
        withAnimation { copied = true }
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: 1_500_000_000)
            withAnimation { copied = false }
        }
    }

    private func exportZip() {
        guard let project = project else { return }
        let panel = NSSavePanel()
        panel.nameFieldStringValue = project.title.replacingOccurrences(of: "/", with: "-") + ".zip"
        panel.title = "Export project as ZIP"
        if panel.runModal() == .OK, let url = panel.url {
            if let saved = try? CodingEngine.exportZip(project, path: url.path) {
                state.showToast("Exported " + saved.lastPathComponent)
            } else {
                state.showToast("Export failed")
            }
        }
    }
}

// MARK: - Agent card (action + approval)

struct AgentCardView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    let msg: ChatMessage
    let card: AgentCard

    private var icon: String {
        switch card.action {
        case "task.add", "task.done", "task.list": return "checklist"
        case "memory.save", "memory.forget", "memory.list": return "brain.head.profile"
        case "device.snapshot": return "cpu"
        case "windows.launch": return "macwindow"
        case "clipboard.read": return "doc.on.clipboard"
        case "browser.open": return "safari.fill"
        case "web.search": return "magnifyingglass"
        default: return "bolt.fill"
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 9) {
                Image(systemName: icon).font(.system(size: 13, weight: .semibold)).foregroundStyle(theme.coral)
                Text(card.title).font(.system(size: 13, weight: .bold)).foregroundStyle(theme.text)
                Spacer()
                SolarChip(text: statusLabel, color: statusColor, background: statusBackground)
            }
            if card.kind == "approval" && card.status == "pending" {
                Text(card.detail).font(.system(size: 12.5)).foregroundStyle(theme.sub).textSelection(.enabled)
                HStack(spacing: 8) {
                    Button("Allow once") { state.resolveApproval(msg.id, allow: true) }
                        .buttonStyle(SolarProminentGlassButtonStyle(tint: theme.coral))
                    Button("Deny") { state.resolveApproval(msg.id, allow: false) }
                        .buttonStyle(SolarGlassButtonStyle())
                }
            } else {
                if !card.resultTitle.isEmpty {
                    Text(card.resultTitle).font(.system(size: 13, weight: .semibold)).foregroundStyle(theme.text)
                }
                if !card.resultDetail.isEmpty {
                    Text(card.resultDetail)
                        .font(.system(size: 12.5))
                        .foregroundStyle(theme.sub)
                        .lineSpacing(3)
                        .textSelection(.enabled)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        }
        .padding(14)
        .frame(maxWidth: 560, alignment: .leading)
        .background(theme.chatCard, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
    }

    private var statusLabel: String {
        switch card.status {
        case "done": return "Done"
        case "pending": return "Approval"
        case "denied": return "Denied"
        case "off": return "Off"
        case "blocked": return "Blocked"
        case "error": return "Error"
        default: return card.status.capitalized
        }
    }

    private var statusColor: Color {
        switch card.status {
        case "done": return theme.up
        case "pending": return theme.amberText
        case "error", "blocked", "denied": return theme.down
        default: return theme.sub
        }
    }

    private var statusBackground: Color {
        switch card.status {
        case "done": return theme.upSoft
        case "pending": return theme.amberSoft
        case "error", "blocked", "denied": return theme.downSoft
        default: return theme.fill2
        }
    }
}

// MARK: - Retry card (online failure)

struct RetryCard: View {
    @Environment(\.solar) private var theme
    let onRetry: () -> Void

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: "wifi.exclamationmark").font(.system(size: 15, weight: .semibold)).foregroundStyle(theme.coral)
            VStack(alignment: .leading, spacing: 2) {
                Text("Solar couldn't be reached").font(.system(size: 13, weight: .semibold)).foregroundStyle(theme.text)
                Text("Every live route is offline right now. Check your connection and try again.").font(.system(size: 12)).foregroundStyle(theme.sub)
            }
            Spacer()
            Button {
                onRetry()
            } label: {
                Label("Retry", systemImage: "arrow.clockwise").font(.system(size: 12.5, weight: .bold))
            }
            .buttonStyle(SolarProminentGlassButtonStyle(tint: theme.coral))
        }
        .padding(14)
        .frame(maxWidth: 560, alignment: .leading)
        .background(theme.chatCard, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
    }
}
