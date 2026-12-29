// Solar for macOS 6.0.0 — The app's main-actor state: store + engines + the complete Chat pipeline
// (Agent tools · inline Weather / Market / FX cards · Coding Studio · AI Images · live web search ·
// news · AI Brain) and the Explore / Tasks / Ideas / History / Settings actions.
import SwiftUI
import AppKit
import PDFKit
import UniformTypeIdentifiers

enum SolarPage: String, CaseIterable, Identifiable {
    case chat, explore, ideas, tasks, history, settings

    var id: String { rawValue }

    var label: String {
        switch self {
        case .chat: return "Chat"
        case .explore: return "Explore"
        case .ideas: return "Ideas"
        case .tasks: return "Tasks"
        case .history: return "History"
        case .settings: return "Settings"
        }
    }

    var icon: String {
        switch self {
        case .chat: return "bubble.left.and.bubble.right.fill"
        case .explore: return "safari.fill"
        case .ideas: return "lightbulb.fill"
        case .tasks: return "checklist"
        case .history: return "clock.arrow.circlepath"
        case .settings: return "gearshape.fill"
        }
    }
}

extension Notification.Name {
    static let solarOpenBrowser = Notification.Name("solar.openBrowser")
    static let solarOpenCoding = Notification.Name("solar.openCoding")
    static let solarCommand = Notification.Name("solar.command")
}

struct BrowserOpenRequest: Identifiable, Equatable {
    let id = UUID()
    var url: String
    var isPrivate: Bool
}

enum MarketAsk { case stocks, fx, none }

/// Intention detectors for the inline Chat cards and grounding.
enum SolarIntents {
    private static let weatherWordRx = RegexBox("\\b(weather|forecast|temperature|how hot|how cold|raining|rain today)\\b", [.caseInsensitive])
    private static let weatherPlaceRx = RegexBox("(?:weather|forecast|temperature)\\s+(?:in|for|at|of)\\s+([A-Za-zÀ-ÖØ-öø-ÿ\\- '.]+)", [.caseInsensitive])
    private static let weatherFillerRx = RegexBox("\\b(right now|today|tonight|now|tomorrow|this week|currently)\\b", [.caseInsensitive])

    static func isWeatherAsk(_ text: String) -> Bool {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if t.count > 120 { return false }
        guard weatherWordRx.matches(t) else { return false }
        // Questions about how weather works go to the AI, not the live weather card.
        if RegexBox("\\b(why|how does|how do|explain|what causes|meaning of)\\b", [.caseInsensitive]).matches(t) { return false }
        return true
    }

    static func weatherPlace(in text: String) -> String? {
        guard let m = weatherPlaceRx.firstMatch(text) else { return nil }
        var place = weatherPlaceRx.group(m, 1, in: text)
        place = weatherFillerRx.replace(place, with: "")
        place = place.trimmingCharacters(in: CharacterSet(charactersIn: " ?.!,:;"))
        return place.isEmpty ? nil : place
    }

    static func marketAsk(_ text: String) -> MarketAsk {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if t.count > 140 { return .none }
        if RegexBox("\\b(exchange rate|exchange rates|forex|currency prices|currencies|eur/?usd|gbp/?usd|usd/?jpy|usd/?chf|usd/?cad|usd/?aud|dollar to euro|euro to dollar|dollar to yen|dollar to pound|currency rate)\\b", [.caseInsensitive]).matches(t) {
            return .fx
        }
        if RegexBox("\\b(stock market|stocks|share price|s&p ?500|nasdaq|dow jones|bitcoin price|btc price|bitcoin|nvidia|aapl|market today|market update|markets today)\\b", [.caseInsensitive]).matches(t) {
            return .stocks
        }
        return .none
    }

    static func asksNews(_ text: String) -> Bool {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if t.count > 140 { return false }
        return RegexBox("\\b(news|headlines|top stories|morning briefing|news briefing)\\b", [.caseInsensitive]).matches(t)
            && !RegexBox("\\b(why|how does|explain|what causes)\\b", [.caseInsensitive]).matches(t)
    }

    static func marketSummary(_ snap: MarketSnapshot) -> String {
        if snap.quotes.isEmpty { return "Market data could not be reached right now." }
        var lines = ["**Live market snapshot** — \(snap.source)"]
        for q in snap.quotes {
            let sign = q.change >= 0 ? "▲" : "▼"
            lines.append("• \(q.name): \(MarketEngine.priceText(q.price))  \(sign) \(MarketEngine.changeText(q.change, q.changePercent))")
        }
        return lines.joined(separator: "\n")
    }

    static func fxSummary(_ snap: FxSnapshot) -> String {
        if snap.quotes.isEmpty { return "Currency prices could not be reached right now." }
        var lines = ["**Live currency prices** — \(snap.source)"]
        for q in snap.quotes {
            if q.hasChange {
                let sign = q.change >= 0 ? "▲" : "▼"
                lines.append("• \(q.name): \(MarketEngine.fxPriceText(q.price))  \(sign) \(MarketEngine.changePercentText(q.changePercent))")
            } else {
                lines.append("• \(q.name): \(MarketEngine.fxPriceText(q.price))")
            }
        }
        return lines.joined(separator: "\n")
    }
}

// MARK: - AppKit Agent host

final class SolarAgentHost: AgentHost, @unchecked Sendable {
    func openBrowser(_ url: String) -> Bool {
        NotificationCenter.default.post(name: .solarOpenBrowser, object: nil, userInfo: ["url": url, "private": false])
        return true
    }

    func readClipboardText() -> String? {
        NSPasteboard.general.string(forType: .string)
    }

    func openFolder(_ key: String) -> Bool {
        let fm = FileManager.default
        let target: URL?
        switch key {
        case "downloads": target = fm.urls(for: .downloadsDirectory, in: .userDomainMask).first
        case "documents": target = fm.urls(for: .documentDirectory, in: .userDomainMask).first
        case "pictures": target = fm.urls(for: .picturesDirectory, in: .userDomainMask).first
        case "desktop": target = fm.urls(for: .desktopDirectory, in: .userDomainMask).first
        case "explorer": target = fm.homeDirectoryForCurrentUser
        default: target = nil
        }
        guard let url = target else { return false }
        return NSWorkspace.shared.open(url)
    }

    func openSetting(_ key: String) -> Bool {
        let pane: String
        switch key {
        case "bluetooth": pane = "x-apple.systempreferences:com.apple.Bluetooth-Settings.extension"
        case "wifi": pane = "x-apple.systempreferences:com.apple.wifi-settings-extension"
        case "display": pane = "x-apple.systempreferences:com.apple.Displays-Settings.extension"
        case "sound": pane = "x-apple.systempreferences:com.apple.Sound-Settings.extension"
        case "notifications": pane = "x-apple.systempreferences:com.apple.Notifications-Settings.extension"
        case "privacy": pane = "x-apple.systempreferences:com.apple.settings.PrivacySecurity.extension"
        case "battery": pane = "x-apple.systempreferences:com.apple.Battery-Settings.extension"
        case "appearance": pane = "x-apple.systempreferences:com.apple.Appearance-Settings.extension"
        default: pane = "x-apple.systempreferences:"
        }
        guard let url = URL(string: pane) else { return false }
        return NSWorkspace.shared.open(url)
    }

    func openApp(_ key: String) -> Bool {
        let bundleId: String
        switch key {
        case "calculator": bundleId = "com.apple.calculator"
        case "notes": bundleId = "com.apple.Notes"
        case "textedit": bundleId = "com.apple.TextEdit"
        default: return false
        }
        guard let url = NSWorkspace.shared.urlForApplication(withBundleIdentifier: bundleId) else { return false }
        return NSWorkspace.shared.open(url)
    }
}

// MARK: - AppState

@MainActor
final class AppState: ObservableObject {
    let store: SolarStore
    let ai = AiEngine()
    let weatherEngine = WeatherEngine()
    let marketEngine = MarketEngine()
    let newsEngine = NewsEngine()
    let imageEngine = ImageEngine()
    let searchEngine = SearchEngine()
    let deviceService = DeviceService()
    let voice = VoiceService()
    let agentHost = SolarAgentHost()

    @Published var data: AppData
    @Published var page: SolarPage = .chat
    @Published var palette: SolarPalette
    @Published var isSending = false
    @Published var typingMessageId: String?
    @Published var toast: String?
    @Published var showWelcome: Bool
    @Published var showLaunchLogo: Bool = true
    @Published var showCommandPalette: Bool = false
    @Published var showLockScreen: Bool = false

    // Explore live cards
    @Published var exploreWeather: WeatherSnapshot?
    @Published var exploreMarket: MarketSnapshot?
    @Published var exploreFx: FxSnapshot?
    @Published var exploreNews: [NewsArticle] = []
    @Published var exploreNewsCategory = "top"
    @Published var exploreNewsRegion = "global"
    @Published var exploreWeatherPlace: String
    @Published var loadingWeather = false
    @Published var loadingMarket = false
    @Published var loadingFx = false
    @Published var loadingNews = false

    // Window requests consumed by the Browser and Coding Studio windows
    @Published var browserRequests: [BrowserOpenRequest] = []
    @Published var pendingCodingProjectId: String?
    @Published var browserCommand: String?

    private var lastThemeSetting: String

    init(store: SolarStore = SolarStore()) {
        self.store = store
        let loaded = store.load()
        self.data = loaded
        self.palette = AppState.paletteFor(theme: loaded.settings.theme)
        self.showWelcome = !loaded.settings.hasSeenWelcome
        self.exploreWeatherPlace = loaded.settings.weatherPlace
        self.lastThemeSetting = loaded.settings.theme
        self.exploreWeather = loaded.lastWeather
        if !loaded.settings.pinHash.isEmpty { self.showLockScreen = true }
        AppState.applyAppearance(loaded.settings.theme)
    }

    var theme: SolarTheme { SolarTheme(palette: palette) }
    var settings: AppSettings { data.settings }

    // MARK: Theme

    static func systemIsDark() -> Bool {
        NSApp?.effectiveAppearance.bestMatch(from: [.darkAqua, .aqua]) == .darkAqua
    }

    static func paletteFor(theme: String) -> SolarPalette {
        switch theme.lowercased() {
        case "dark": return .dark
        case "system": return systemIsDark() ? .dark : .light
        default: return .light
        }
    }

    static func applyAppearance(_ theme: String) {
        switch theme.lowercased() {
        case "dark": NSApp?.appearance = NSAppearance(named: .darkAqua)
        case "light": NSApp?.appearance = NSAppearance(named: .aqua)
        default: NSApp?.appearance = nil
        }
    }

    func refreshTheme() {
        palette = AppState.paletteFor(theme: data.settings.theme)
        AppState.applyAppearance(data.settings.theme)
        lastThemeSetting = data.settings.theme
    }

    // MARK: Persistence

    func save() {
        if data.settings.anonymous {
            var copy = data
            copy.conversations = []
            copy.activeChatId = nil
            store.replace(copy)
            store.save()
        } else {
            store.replace(data)
            store.save()
        }
    }

    func updateSettings(_ body: (inout AppSettings) -> Void) {
        var s = data.settings
        body(&s)
        data.settings = s
        if s.theme != lastThemeSetting { refreshTheme() }
        save()
    }

    func refreshFromStore() {
        data = store.snapshot()
    }

    func showToast(_ text: String) {
        toast = text
        Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: 2_200_000_000)
            if self?.toast == text { self?.toast = nil }
        }
    }

    // MARK: Launch / welcome / lock

    func finishLaunchAnimation() {
        withAnimation(.easeOut(duration: 0.35)) { showLaunchLogo = false }
    }

    func completeWelcome() {
        updateSettings { $0.hasSeenWelcome = true }
        showWelcome = false
    }

    func unlock(pin: String) -> Bool {
        let ok = AppLock.verifyPin(pin, hashBase64: data.settings.pinHash, saltBase64: data.settings.pinSalt)
        if ok { showLockScreen = false } else { showToast("That PIN is not correct") }
        return ok
    }

    // MARK: Conversations

    var activeConversation: Conversation? {
        guard let id = data.activeChatId else { return nil }
        return data.conversations.first(where: { $0.id == id })
    }

    var activeMessages: [ChatMessage] { activeConversation?.messages ?? [] }

    var sortedConversations: [Conversation] {
        data.conversations.sorted { a, b in
            if a.pinned != b.pinned { return a.pinned }
            return a.updatedAt > b.updatedAt
        }
    }

    func newChat() {
        if let active = activeConversation, active.messages.isEmpty { page = .chat; return }
        let c = Conversation()
        data.conversations.insert(c, at: 0)
        data.activeChatId = c.id
        page = .chat
        save()
    }

    func selectConversation(_ id: String) {
        data.activeChatId = id
        page = .chat
    }

    func deleteConversation(_ id: String) {
        data.conversations.removeAll { $0.id == id }
        if data.activeChatId == id { data.activeChatId = sortedConversations.first?.id }
        save()
    }

    func togglePinConversation(_ id: String) {
        guard let idx = data.conversations.firstIndex(where: { $0.id == id }) else { return }
        data.conversations[idx].pinned.toggle()
        save()
    }

    private func withConversation(_ id: String, _ body: (inout Conversation) -> Void) {
        guard let idx = data.conversations.firstIndex(where: { $0.id == id }) else { return }
        body(&data.conversations[idx])
    }

    func updateMessage(_ convId: String, _ msgId: String, _ body: (inout ChatMessage) -> Void) {
        guard let ci = data.conversations.firstIndex(where: { $0.id == convId }),
              let mi = data.conversations[ci].messages.firstIndex(where: { $0.id == msgId }) else { return }
        body(&data.conversations[ci].messages[mi])
    }

    private func messages(_ convId: String) -> [ChatMessage] {
        data.conversations.first(where: { $0.id == convId })?.messages ?? []
    }

    // MARK: Send

    func send(_ text: String, attachment: AttachmentInfo? = nil) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty || attachment != nil else { return }
        if data.activeChatId == nil || !data.conversations.contains(where: { $0.id == data.activeChatId! }) {
            let c = Conversation()
            data.conversations.insert(c, at: 0)
            data.activeChatId = c.id
        }
        guard let convId = data.activeChatId else { return }
        var userMsg = ChatMessage(role: .user, content: trimmed.isEmpty ? (attachment?.name ?? "") : trimmed)
        userMsg.attachmentName = attachment?.name
        userMsg.attachmentSummary = attachment?.summary
        let assistantMsg = ChatMessage(role: .assistant, content: "")
        withConversation(convId) { conv in
            if conv.title == "New chat" {
                conv.title = TextUtil.titleFromMessage(trimmed.isEmpty ? (attachment?.name ?? "Attachment") : trimmed)
            }
            conv.messages.append(userMsg)
            conv.messages.append(assistantMsg)
            conv.updatedAt = Date()
        }
        page = .chat
        save()
        isSending = true
        typingMessageId = assistantMsg.id
        Task { [weak self] in
            guard let self = self else { return }
            await self.runAssistant(convId: convId, msgId: assistantMsg.id, userText: trimmed, attachment: attachment)
        }
    }

    func retry(_ msgId: String) {
        guard let convId = data.activeChatId,
              let ci = data.conversations.firstIndex(where: { $0.id == convId }),
              let mi = data.conversations[ci].messages.firstIndex(where: { $0.id == msgId }),
              let ui = data.conversations[ci].messages[..<mi].lastIndex(where: { $0.role == .user }) else { return }
        let userText = data.conversations[ci].messages[ui].content
        data.conversations[ci].messages[mi] = ChatMessage(id: msgId, role: .assistant, content: "")
        isSending = true
        typingMessageId = msgId
        Task { [weak self] in
            guard let self = self else { return }
            await self.runAssistant(convId: convId, msgId: msgId, userText: userText, attachment: nil)
        }
    }

    func runAssistant(convId: String, msgId: String, userText: String, attachment: AttachmentInfo?) async {
        defer {
            isSending = false
            if typingMessageId == msgId { typingMessageId = nil }
        }

        // 1. Attachment context (local text or cloud vision for photos)
        var attachmentContext = ""
        if let a = attachment {
            if a.isImage, let bytes = a.bytes {
                let mime = a.dataUrl?.components(separatedBy: ";").first?.replacingOccurrences(of: "data:", with: "") ?? "image/jpeg"
                let vision = await ai.vision(imageBytes: bytes, mime: mime, prompt: userText.isEmpty ? nil : userText)
                let description = vision.ok ? vision.text : (a.summary.isEmpty ? "An attached image." : a.summary)
                attachmentContext = "Attached image: \(a.name)\n\(description)"
                updateMessage(convId, msgId) { m in m.attachmentSummary = vision.ok ? vision.text : a.summary }
            } else {
                let body = TextUtil.truncate(a.text ?? a.summary, 14000)
                attachmentContext = "Attached file: \(a.name) (\(a.kind))\n\(body)"
            }
        }

        // 2. Agent tools (tasks, memory, device, macOS apps/folders/settings, clipboard, browser, explicit search)
        if attachment == nil, let req = AgentEngine.detect(userText), data.settings.agentMode {
            let outcome = await AgentEngine.run(req, store: store, settings: data.settings, device: deviceService, host: agentHost)
            refreshFromStore()
            if outcome.status == "pending" {
                let card = AgentEngine.pendingCard(req)
                updateMessage(convId, msgId) { m in
                    m.agent = card
                    m.content = "Waiting for your approval — Allow once to run \(AgentEngine.toolLabel(req.toolKey))."
                }
                recordAgentLog(AgentEngine.logFrom(req, outcome))
            } else {
                let card = AgentEngine.cardFor(req, outcome)
                let bodyText = outcome.detail.isEmpty ? outcome.summary : outcome.summary + "\n\n" + outcome.detail
                updateMessage(convId, msgId) { m in
                    m.agent = card
                    m.content = bodyText
                    if req.action == "web.search" && !outcome.sources.isEmpty { m.sources = outcome.sources }
                }
                recordAgentLog(AgentEngine.logFrom(req, outcome))
            }
            save()
            return
        }

        // 3. Inline live Weather card
        if attachment == nil, SolarIntents.isWeatherAsk(userText) {
            let place = SolarIntents.weatherPlace(in: userText) ?? data.settings.weatherPlace
            do {
                let snap = try await weatherEngine.get(placeName: place)
                let readout = WeatherEngine.readout(snap, fahrenheit: data.settings.weatherUnits.lowercased() == "f")
                updateMessage(convId, msgId) { m in
                    m.weather = snap
                    m.content = readout
                }
                exploreWeather = snap
                data.lastWeather = snap
            } catch {
                let message = (error as? WeatherError)?.message ?? "Weather could not be reached right now."
                updateMessage(convId, msgId) { m in m.content = "I couldn't reach live weather right now. \(message)" }
            }
            save()
            return
        }

        // 4. Inline live Stock Market / Currency Prices cards
        if attachment == nil {
            switch SolarIntents.marketAsk(userText) {
            case .stocks:
                let snap = await marketEngine.get()
                updateMessage(convId, msgId) { m in
                    m.market = snap
                    m.content = SolarIntents.marketSummary(snap)
                }
                exploreMarket = snap
                save()
                return
            case .fx:
                let snap = await marketEngine.getFx()
                updateMessage(convId, msgId) { m in
                    m.fx = snap
                    m.content = SolarIntents.fxSummary(snap)
                }
                exploreFx = snap
                save()
                return
            case .none:
                break
            }
        }

        // 5. Coding Studio — multi-file project build
        if CodingEngine.isCodingIntent(userText) {
            updateMessage(convId, msgId) { m in
                m.codeStatus = "coding"
                m.codeSummary = "Planning architecture…"
                m.content = ""
            }
            let result = await CodingEngine.generate(ai: ai, prompt: userText) { status in
                Task { @MainActor [weak self] in
                    self?.updateMessage(convId, msgId) { $0.codeSummary = status }
                }
            }
            if result.ok, let project = result.project {
                upsertProject(project)
                updateMessage(convId, msgId) { m in
                    m.codeStatus = "done"
                    m.codeProjectId = project.id
                    m.codeTitle = project.title
                    m.codeSummary = project.summary
                    m.codeChips = CodingEngine.chips(project)
                    m.codeError = nil
                }
            } else {
                let reason = result.error == "offline" ? "All live Solar routes are unreachable right now." : (result.error ?? "The project could not be built.")
                updateMessage(convId, msgId) { m in
                    m.codeStatus = "failed"
                    m.codeError = reason
                }
            }
            recordUsage()
            save()
            return
        }

        // 6. AI Image generation
        if ImageEngine.isImageIntent(userText) {
            let cleaned = ImageEngine.cleanImagePrompt(userText)
            updateMessage(convId, msgId) { m in
                m.artKind = "image"
                m.artPrompt = cleaned
                m.artError = nil
                m.content = ""
            }
            let result = await imageEngine.generate(prompt: userText, onStatus: nil)
            if result.ok, let bytes = result.bytes {
                let path = ImageStore.save(messageId: msgId, bytes: bytes, mime: result.mime)
                updateMessage(convId, msgId) { m in
                    m.artKind = "image"
                    m.artMark = "file:" + path
                    m.artPrompt = cleaned
                    m.artError = nil
                }
            } else {
                updateMessage(convId, msgId) { m in
                    m.artKind = "image-failed"
                    m.artError = "The image services are busy right now. Try again in a moment."
                }
            }
            recordUsage()
            save()
            return
        }

        // 7. Grounding: news digest · live web search · page reading · memory · attachment
        var groundingBlocks: [String] = []
        if !attachmentContext.isEmpty { groundingBlocks.append(attachmentContext) }
        let memoryBlock = MemoryService.buildContext(data.memories)
        if !memoryBlock.isEmpty { groundingBlocks.append(memoryBlock) }

        let historyForGate = messages(convId).filter { $0.id != msgId && $0.role != .assistant || ($0.id != msgId && !$0.content.isEmpty) }
        var usedSearch = false
        if SolarIntents.asksNews(userText) {
            let batch = await newsEngine.fetch(category: "top", region: "global", limit: 20)
            if !batch.articles.isEmpty {
                updateMessage(convId, msgId) { m in
                    m.sources = batch.articles.prefix(8).map {
                        SourceLink(title: $0.title, url: $0.url, publisher: $0.publisher, domain: $0.domain ?? "")
                    }
                }
                groundingBlocks.append(SearchBrain.formatNewsContext(batch.articles, nowLocal: Date(), max: 8))
                usedSearch = true
            }
        } else if SearchBrain.shouldRunWebSearch(userText, history: historyForGate) {
            let query = SearchBrain.buildSearchQuery(userText, history: historyForGate)
            let report = await searchEngine.search(query, max: 8)
            if !report.items.isEmpty {
                updateMessage(convId, msgId) { m in
                    m.sources = report.items.map {
                        SourceLink(title: $0.title, url: $0.url, publisher: $0.publisher, domain: $0.domain)
                    }
                }
                groundingBlocks.append(SearchBrain.formatWebSearchContext(query, report: report, max: 6))
                usedSearch = true
            }
            // Read any pasted URLs directly so the answer is grounded in the actual page.
            for urlString in SearchBrain.extractUrls(userText).prefix(2) {
                if let page = await WebPageReader.read(urlString) {
                    groundingBlocks.append("[Page content from \(urlString)]\n\(TextUtil.truncate(page.text, 6000))")
                }
            }
        }

        // 8. AI Brain
        var aiMessages: [ChatMessage] = groundingBlocks.map { ChatMessage(role: .system, content: $0) }
        let history = messages(convId).filter { m in
            m.id != msgId && m.role != .system && !m.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        }.suffix(20).map { ChatMessage(id: $0.id, role: $0.role, content: $0.content, at: $0.at) }
        aiMessages.append(contentsOf: history)
        _ = usedSearch

        let result = await ai.chat(messages: aiMessages, onToken: { partial in
            Task { @MainActor [weak self] in
                self?.updateMessage(convId, msgId) { $0.content = partial }
            }
        }, onStatus: nil, options: .standard)

        if result.ok {
            updateMessage(convId, msgId) { m in
                m.content = result.text
                m.offline = result.offline
                m.aiError = nil
            }
            autoLearnMemory(convId: convId)
        } else {
            updateMessage(convId, msgId) { m in
                m.aiError = result.error ?? "offline"
                m.content = ""
            }
        }
        recordUsage()
        save()
    }

    private func recordAgentLog(_ entry: AgentActivityItem) {
        AgentEngine.addLog(&data, entry)
        store.mutate { d in AgentEngine.addLog(&d, entry) }
    }

    func resolveApproval(_ msgId: String, allow: Bool) {
        guard let convId = data.activeChatId,
              let msg = messages(convId).first(where: { $0.id == msgId }),
              let card = msg.agent, card.kind == "approval",
              let req = AgentEngine.deserialize(card.payload) else { return }
        if allow {
            Task { [weak self] in
                guard let self = self else { return }
                let outcome = await AgentEngine.run(req, store: self.store, settings: self.data.settings,
                                                    device: self.deviceService, host: self.agentHost, force: true)
                self.refreshFromStore()
                let newCard = AgentEngine.cardFor(req, outcome)
                let bodyText = outcome.detail.isEmpty ? outcome.summary : outcome.summary + "\n\n" + outcome.detail
                self.updateMessage(convId, msgId) { m in
                    m.agent = newCard
                    m.content = bodyText
                    if req.action == "web.search" { m.sources = outcome.sources }
                }
                self.recordAgentLog(AgentEngine.logFrom(req, outcome))
                self.save()
            }
        } else {
            let outcome = AgentOutcome(ok: false, status: "denied", toolKey: req.toolKey, title: req.title,
                                       summary: "You denied that action.", detail: req.detail)
            let newCard = AgentEngine.cardFor(req, outcome)
            updateMessage(convId, msgId) { m in
                m.agent = newCard
                m.content = "You denied that action."
            }
            recordAgentLog(AgentEngine.logFrom(req, outcome))
            save()
        }
    }

    private func autoLearnMemory(convId: String) {
        guard store.connector("memory.enabled"), store.connector("memory.autoLearn") else { return }
        guard let conv = data.conversations.first(where: { $0.id == convId }), conv.messages.count >= 2 else { return }
        let summary = MemoryService.summarizeConversation(conv)
        guard !summary.isEmpty else { return }
        if data.memories.contains(where: { $0.text == summary }) { return }
        data.memories.insert(MemoryItem(text: summary, source: "chat", createdAt: Date()), at: 0)
        if data.memories.count > 200 { data.memories.removeLast(data.memories.count - 200) }
    }

    private func recordUsage() {
        data.usage.unitsUsed += 1
        data.usage.today.append(UsageRecord(kind: "chat", units: 1, at: Date()))
        if data.usage.today.count > 200 { data.usage.today.removeFirst(data.usage.today.count - 200) }
    }

    // MARK: Coding projects

    func upsertProject(_ project: CodingProject) {
        if let idx = data.projects.firstIndex(where: { $0.id == project.id }) {
            data.projects[idx] = project
        } else {
            data.projects.insert(project, at: 0)
        }
    }

    var projects: [CodingProject] { data.projects }

    func project(_ id: String?) -> CodingProject? {
        guard let id = id else { return nil }
        return data.projects.first(where: { $0.id == id })
    }

    // MARK: Explore

    func loadExploreWeather(place: String? = nil) {
        let p = (place ?? exploreWeatherPlace).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !p.isEmpty, !loadingWeather else { return }
        exploreWeatherPlace = p
        loadingWeather = true
        Task { [weak self] in
            guard let self = self else { return }
            defer { self.loadingWeather = false }
            do {
                let snap = try await self.weatherEngine.get(placeName: p)
                self.exploreWeather = snap
                self.data.lastWeather = snap
                self.save()
            } catch {
                self.showToast((error as? WeatherError)?.message ?? "Weather is unavailable right now")
            }
        }
    }

    func loadExploreMarket() {
        guard !loadingMarket else { return }
        loadingMarket = true
        Task { [weak self] in
            guard let self = self else { return }
            defer { self.loadingMarket = false }
            self.exploreMarket = await self.marketEngine.get()
        }
    }

    func loadExploreFx() {
        guard !loadingFx else { return }
        loadingFx = true
        Task { [weak self] in
            guard let self = self else { return }
            defer { self.loadingFx = false }
            self.exploreFx = await self.marketEngine.getFx()
        }
    }

    func loadExploreNews(category: String? = nil, region: String? = nil) {
        if let c = category { exploreNewsCategory = c }
        if let r = region { exploreNewsRegion = r }
        let cat = exploreNewsCategory
        let reg = exploreNewsRegion
        loadingNews = true
        Task { [weak self] in
            guard let self = self else { return }
            defer { self.loadingNews = false }
            let batch = await self.newsEngine.fetch(category: cat, region: reg, limit: 40)
            self.exploreNews = batch.articles
            if !batch.articles.isEmpty {
                self.data.lastNews = batch.articles.prefix(40).map { NewsArticleCache(article: $0) }
                self.save()
            }
        }
    }

    func loadExploreIfNeeded() {
        if exploreWeather == nil { loadExploreWeather() }
        if exploreMarket == nil { loadExploreMarket() }
        if exploreFx == nil { loadExploreFx() }
        if exploreNews.isEmpty { loadExploreNews() }
    }

    // MARK: Tasks

    func addTask(title: String, notes: String = "", priority: TaskPriority = .medium) {
        let t = title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !t.isEmpty else { return }
        data.tasks.insert(TaskItem(title: t, notes: notes, priority: priority, createdAt: Date()), at: 0)
        save()
    }

    func toggleTask(_ id: String) {
        guard let idx = data.tasks.firstIndex(where: { $0.id == id }) else { return }
        data.tasks[idx].done.toggle()
        save()
    }

    func deleteTask(_ id: String) {
        data.tasks.removeAll { $0.id == id }
        save()
    }

    // MARK: Ideas

    func isIdeaPinned(_ id: String) -> Bool { data.pinnedIdeas.contains(id) }

    func toggleIdeaPin(_ id: String) {
        if let idx = data.pinnedIdeas.firstIndex(of: id) {
            data.pinnedIdeas.remove(at: idx)
        } else {
            data.pinnedIdeas.append(id)
        }
        save()
    }

    func useIdea(_ card: IdeaCard) {
        let c = Conversation()
        data.conversations.insert(c, at: 0)
        data.activeChatId = c.id
        page = .chat
        send(card.prompt)
    }

    // MARK: Memory

    func deleteMemory(_ id: String) {
        data.memories.removeAll { $0.id == id }
        save()
    }

    func addMemory(_ text: String) {
        let clean = MemoryService.scrubSecrets(text).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        data.memories.insert(MemoryItem(text: clean, source: "manual", createdAt: Date()), at: 0)
        save()
    }

    // MARK: Connectors

    func setConnector(_ id: String, _ on: Bool) {
        data.connectors[id] = on
        store.setConnector(id, on)
        save()
    }

    func connectorOn(_ id: String) -> Bool {
        if let v = data.connectors[id] { return v }
        return ConnectorsData.all.first(where: { $0.id == id })?.defaultOn ?? false
    }

    // MARK: Data & backup

    func exportBackup() -> URL? {
        guard let url = store.exportBackup() else { showToast("Backup could not be saved"); return nil }
        showToast("Backup saved to " + url.lastPathComponent)
        return url
    }

    func importBackup(from url: URL) {
        guard let json = try? String(contentsOf: url, encoding: .utf8) else {
            showToast("That file could not be read")
            return
        }
        if store.importBackup(json) {
            refreshFromStore()
            refreshTheme()
            exploreWeather = data.lastWeather
            showToast("Backup restored")
        } else {
            showToast("That file is not a Solar backup")
        }
    }

    func clearAllData() {
        store.clearAll()
        refreshFromStore()
        refreshTheme()
        exploreWeather = nil
        exploreMarket = nil
        exploreFx = nil
        exploreNews = []
        showToast("All local Solar data cleared")
    }

    // MARK: Attachments

    func makeAttachment(from url: URL) -> AttachmentInfo? {
        let name = url.lastPathComponent
        let ext = url.pathExtension.lowercased()
        let size = (try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize).map { Int64($0) } ?? 0
        let imageExts: Set<String> = ["png", "jpg", "jpeg", "webp", "gif", "heic", "bmp", "tiff", "heif"]

        if imageExts.contains(ext), let data = try? Data(contentsOf: url) {
            var a = AttachmentInfo(name: name, path: url.path, kind: "image", size: size)
            a.isImage = true
            a.bytes = data
            let mime: String
            if data.starts(with: [0x89, 0x50, 0x4E, 0x47]) { mime = "image/png" }
            else if data.starts(with: [0xFF, 0xD8]) { mime = "image/jpeg" }
            else if data.count > 12 && data[8] == 0x57 && data[9] == 0x45 { mime = "image/webp" }
            else { mime = "image/jpeg" }
            a.dataUrl = "data:\(mime);base64,\(data.base64EncodedString())"
            if let img = NSImage(contentsOf: url), let rep = img.representations.first {
                a.width = rep.pixelsWide
                a.height = rep.pixelsHigh
                a.summary = "Image · \(rep.pixelsWide)×\(rep.pixelsHigh) · \(ByteCountFormatter.string(fromByteCount: size, countStyle: .file))"
            } else {
                a.summary = "Image · \(ByteCountFormatter.string(fromByteCount: size, countStyle: .file))"
            }
            recordRecentFile(a)
            return a
        }

        if ext == "pdf", let doc = PDFDocument(url: url) {
            var a = AttachmentInfo(name: name, path: url.path, kind: "pdf", size: size)
            a.text = String((doc.string ?? "").prefix(16000))
            a.summary = "PDF · \(doc.pageCount) page\(doc.pageCount == 1 ? "" : "s") · \(ByteCountFormatter.string(fromByteCount: size, countStyle: .file))"
            recordRecentFile(a)
            return a
        }

        if let data = try? Data(contentsOf: url), let text = String(data: data, encoding: .utf8) {
            var a = AttachmentInfo(name: name, path: url.path, kind: ext.isEmpty ? "text" : ext, size: size)
            a.text = String(text.prefix(16000))
            let lines = text.isEmpty ? 0 : text.components(separatedBy: "\n").count
            a.summary = "\(ext.isEmpty ? "Text" : ext.uppercased()) · \(lines) lines · \(ByteCountFormatter.string(fromByteCount: size, countStyle: .file))"
            recordRecentFile(a)
            return a
        }

        let a = AttachmentInfo(name: name, path: url.path, kind: ext, size: size,
                               summary: "File · \(ByteCountFormatter.string(fromByteCount: size, countStyle: .file))")
        recordRecentFile(a)
        return a
    }

    private func recordRecentFile(_ a: AttachmentInfo) {
        let rf = RecentFile(name: a.name, path: a.path, kind: a.kind, at: Date(), size: a.size)
        data.recentFiles.removeAll { $0.path == a.path }
        data.recentFiles.insert(rf, at: 0)
        if data.recentFiles.count > 30 { data.recentFiles.removeLast(data.recentFiles.count - 30) }
    }

    // MARK: Windows

    func openInBrowser(_ url: String, isPrivate: Bool = false) {
        browserRequests.append(BrowserOpenRequest(url: url, isPrivate: isPrivate))
        NotificationCenter.default.post(name: .solarOpenBrowser, object: nil, userInfo: ["url": url, "private": isPrivate])
    }

    func openCodingStudio(projectId: String) {
        pendingCodingProjectId = projectId
        NotificationCenter.default.post(name: .solarOpenCoding, object: nil, userInfo: ["projectId": projectId])
    }

    func takeBrowserRequest() -> BrowserOpenRequest? {
        guard !browserRequests.isEmpty else { return nil }
        return browserRequests.removeFirst()
    }

    func takeCodingProjectId() -> String? {
        defer { pendingCodingProjectId = nil }
        return pendingCodingProjectId
    }

    func voiceSpeak(_ text: String) {
        guard connectorOn("voice.readAloud") else {
            showToast("Read aloud is turned off in Connectors")
            return
        }
        voice.speak(text, rateSetting: data.settings.voiceRate, speedOffset: data.settings.voiceSpeed, pitchSetting: data.settings.voicePitch)
    }
}

// MARK: - Web page reader (for pasted URLs in Chat)

enum WebPageReader {
    static func read(_ urlString: String) async -> ReaderContent? {
        guard let url = URL(string: urlString) else { return nil }
        var request = URLRequest(url: url)
        request.timeoutInterval = 12
        request.setValue("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Solar/6.0 Safari/537.36", forHTTPHeaderField: "User-Agent")
        do {
            let (data, response) = try await URLSession.shared.data(for: request)
            guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else { return nil }
            let html = String(data: data, encoding: .utf8) ?? String(data: data, encoding: .isoLatin1) ?? ""
            return NewsEngine.extractReadable(html)
        } catch {
            return nil
        }
    }
}
