// Solar for iOS 1.0.0 — the app's single state container: chat pipeline (memory context,
// live weather card, parallel web search with Sources, attachments/vision, AI cascade with
// streaming + "Thought for X.Xs"), navigation (4 tabs, Settings stack, History, In-App
// Browser), tasks, ideas, memories, daily quota and App lock.
import Foundation
import SwiftUI
import Combine
import SolarCore

struct ReplyTarget: Equatable {
    let messageID: UUID
    let role: ChatRole
    let snippet: String
}

@MainActor
final class AppState: ObservableObject {

    // MARK: - Services

    let store: SolarStore
    let aiEngine = SolarAiEngine()
    let searchEngine = SolarSearchEngine()
    let weatherClient = SolarWeatherClient()
    let newsEngine: SolarNewsEngine
    let voice = SolarVoiceController()
    let speech = SolarSpeechReader.shared
    let visionQueue = DispatchQueue(label: "app.solar.ios.vision", qos: .userInitiated)

    // MARK: - Navigation

    @Published var tab: String = SolarTabs.chat
    @Published var pageStack: [String] = []
    @Published var historyOpen = false
    @Published var plusSheetOpen = false
    @Published var browserURL: URL? = nil
    @Published var showWelcome = false
    @Published var appLocked = false
    @Published var sourcesSheet: [MessageSource]? = nil
    @Published var viewerImage: AttachmentRef? = nil

    // MARK: - Data mirrors

    @Published var conversations: [Conversation] = []
    @Published var current: Conversation = Conversation()
    @Published var settings: SolarSettings = .defaults
    @Published var usage: DailyQuotaState = DailyQuotaState()
    @Published var tasks: [SolarTaskItem] = []
    @Published var favoriteIdeaIDs: [String] = []
    @Published var memories: [MemoryItem] = []

    // MARK: - Chat state

    @Published var draft: String = ""
    @Published var attachments: [AttachmentRef] = []
    @Published var generating = false
    @Published var streamingStatus: String? = nil
    @Published var incognito = false
    @Published var replyingTo: ReplyTarget? = nil
    @Published var listening = false
    @Published var reviewingFiles = false
    @Published var creatingImage = false
    @Published var writing = false
    @Published var readingPages = false
    @Published var deviceActive = false
    @Published var speakingMessageID: UUID? = nil
    @Published var notice: String? = nil

    private var generationTask: Task<Void, Never>?
    private var noticeTask: Task<Void, Never>?

    // MARK: - Init

    init() {
        let store = SolarStore()
        self.store = store
        self.newsEngine = SolarNewsEngine(cacheDirectory: store.cacheDir)
        self.conversations = store.sortedConversations
        self.settings = store.settings
        self.usage = store.refreshQuota()
        self.tasks = store.tasks
        self.favoriteIdeaIDs = store.favoriteIdeaIDs
        self.memories = store.memories
        if let id = store.activeConversationID, let active = store.conversation(id: id) {
            self.current = active
        }
        self.showWelcome = WelcomeGate.needed(onboarded: settings.onboarded, welcomeVersionSeen: settings.welcomeVersion)
        self.appLocked = settings.appLockEnabled && !settings.pinHash.isEmpty

        voice.onResult = { [weak self] transcript in
            guard let self else { return }
            let sep = self.draft.isEmpty || self.draft.hasSuffix(" ") || self.draft.hasSuffix("\n") ? "" : " "
            self.draft += sep + transcript
            if self.settings.voiceAutoSend && !self.generating {
                let text = self.draft
                self.draft = ""
                self.sendMessage(text)
            }
        }
        voice.onFinish = { [weak self] in
            self?.listening = false
        }
    }

    // MARK: - Derived view state

    var isSettingsOpen: Bool { !pageStack.isEmpty }
    var currentPage: String { pageStack.last ?? tab }
    var isAnonymous: Bool { incognito || current.isAnonymous }

    var palette: SolarPalette { SolarPalette.resolve(theme: settings.theme, systemDark: false) }
    var weatherUnit: WeatherUnit { WeatherUnit.fromKey(settings.weatherUnit) }

    var lastAssistantMessage: ChatMessage? {
        current.messages.last { $0.role == .assistant }
    }

    /// Header capsule text: "Listening…" / live status / "Writing…" / "Thinking…" / "Solar".
    var capsuleText: String {
        if listening { return "Listening…" }
        if generating {
            let raw = (streamingStatus ?? "").trimmingCharacters(in: .whitespaces)
            if !raw.isEmpty { return raw }
            return (lastAssistantMessage?.content.isEmpty == false) ? "Writing…" : "Thinking…"
        }
        if reviewingFiles, let s = streamingStatus, !s.isEmpty { return s }
        return "Solar"
    }

    /// Exact Android 10-state priority mapping for the header mark.
    var markState: BrandMarkState {
        SolarBrandState.state(generating: generating, streamingStatus: streamingStatus, capsuleLabel: capsuleText,
                              anonymous: isAnonymous, creatingImage: creatingImage, readingPages: readingPages,
                              reviewingFiles: reviewingFiles, writing: writing, deviceActive: deviceActive, listening: listening)
    }

    var canUseTabBar: Bool {
        SolarTabs.shouldShowTabBar(page: currentPage, imeOpen: false, onboardingOpen: showWelcome, cameraOpen: false,
                                   historyOpen: historyOpen || plusSheetOpen, inAppBrowserOpen: browserURL != nil,
                                   plusSheetOpen: plusSheetOpen, splashVisible: false, appLockLocked: appLocked)
    }

    // MARK: - Notice

    func showNotice(_ text: String) {
        notice = text
        noticeTask?.cancel()
        noticeTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 3_200_000_000)
            guard !Task.isCancelled else { return }
            await MainActor.run { self?.notice = nil }
        }
    }

    // MARK: - Welcome & App lock

    func finishWelcome() {
        showWelcome = false
        settings = store.updateSettings { s in
            s.onboarded = true
            s.welcomeVersion = WelcomeGate.version
        }
    }

    func lockNow() {
        guard settings.appLockEnabled, !settings.pinHash.isEmpty else { return }
        appLocked = true
        pageStack = []
        historyOpen = false
        plusSheetOpen = false
    }

    @discardableResult
    func unlock(pin: String) -> Bool {
        if store.verifyPin(pin) {
            appLocked = false
            return true
        }
        return false
    }

    @discardableResult
    func setPin(_ pin: String) -> Bool {
        let ok = store.setPin(pin)
        settings = store.settings
        return ok
    }

    func disableAppLock(pin: String) -> Bool {
        guard store.verifyPin(pin) else { return false }
        store.clearPin()
        settings = store.settings
        return true
    }

    // MARK: - Navigation

    func setTab(_ next: String) {
        tab = SolarTabs.normalize(next)
        pageStack = []
        historyOpen = false
        plusSheetOpen = false
    }

    func openSettings() {
        pageStack = [SolarPage.settings]
        plusSheetOpen = false
        historyOpen = false
    }

    func openPage(_ page: String) {
        if pageStack.isEmpty { pageStack = [SolarPage.settings] }
        if pageStack.last != page { pageStack.append(page) }
    }

    func backPage() {
        if !pageStack.isEmpty { pageStack.removeLast() }
    }

    func openInAppBrowser(_ urlString: String) {
        guard let url = URL(string: urlString), let scheme = url.scheme?.lowercased(), scheme == "http" || scheme == "https" else { return }
        browserURL = url
    }

    func closeInAppBrowser() { browserURL = nil }

    func openSources(_ sources: [MessageSource]) { sourcesSheet = sources }
    func closeSources() { sourcesSheet = nil }

    /// Widget / Shortcut deep links: solar://new-chat · solar://news · solar://voice · solar://photo
    @Published var photoPickerTrigger = 0
    func handleDeepLink(_ url: URL) {
        guard url.scheme?.lowercased() == "solar" else { return }
        switch url.host?.lowercased() ?? "" {
        case "new-chat":
            newChat()
            tab = SolarTabs.chat
        case "news":
            setTab(SolarTabs.news)
        case "voice":
            setTab(SolarTabs.chat)
            startVoiceInput()
        case "photo":
            setTab(SolarTabs.chat)
            photoPickerTrigger += 1
        default:
            break
        }
    }

    // MARK: - Conversation management

    func reloadConversations() {
        conversations = store.sortedConversations
    }

    func newChat() {
        if generating { stopGeneration() }
        attachments = []
        replyingTo = nil
        draft = ""
        incognito = false
        current = Conversation()
        store.setActiveConversation(nil)
        tab = SolarTabs.chat
        historyOpen = false
        plusSheetOpen = false
        pageStack = []
    }

    func openConversation(_ id: UUID) {
        guard let conv = store.conversation(id: id) else { return }
        if generating { stopGeneration() }
        current = conv
        store.setActiveConversation(id)
        historyOpen = false
        pageStack = []
        tab = SolarTabs.chat
    }

    func deleteConversation(_ id: UUID) {
        store.deleteConversation(id: id)
        reloadConversations()
        if current.id == id { current = Conversation() }
    }

    func togglePinConversation(_ id: UUID) {
        guard var conv = store.conversation(id: id) else { return }
        conv.isPinned.toggle()
        store.saveConversation(conv)
        if current.id == id { current.isPinned = conv.isPinned }
        reloadConversations()
    }

    func toggleArchiveConversation(_ id: UUID) {
        guard var conv = store.conversation(id: id) else { return }
        conv.isArchived.toggle()
        store.saveConversation(conv)
        reloadConversations()
        showNotice(conv.isArchived ? "Chat archived" : "Chat unarchived")
    }

    private func persistCurrent() {
        guard !isAnonymous, settings.saveHistory, !current.messages.isEmpty else { return }
        var c = current
        if c.title == "New chat", let first = c.messages.first(where: { $0.role == .user })?.shownUserText {
            c.title = TextUtil.titleFromMessage(first)
        }
        current = c
        store.saveConversation(c)
        store.setActiveConversation(c.id)
        reloadConversations()
        WidgetSnapshot.write(usage: quotaUsage, lastChatTitle: c.title)
    }

    // MARK: - Draft & attachments

    func setDraft(_ text: String) {
        if draft != text { draft = text }
    }

    func setReplyingTo(_ message: ChatMessage) {
        guard !generating else { return }
        let snippet = message.role == .user ? message.shownUserText : message.content
        replyingTo = ReplyTarget(messageID: message.id, role: message.role, snippet: TextUtil.truncate(snippet, 120))
    }

    func cancelReply() { replyingTo = nil }

    func toggleIncognito() {
        guard !generating else { return }
        incognito.toggle()
        if incognito {
            SolarHaptic.tap()
        }
    }

    func removeAttachment(_ id: UUID) {
        attachments.removeAll { $0.id == id }
    }

    private func attachmentDirectory() -> URL {
        let dir = store.directory.appendingPathComponent("Attachments", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    /// Saves a picked photo, appends it to the composer and runs on-device + cloud vision.
    func attachImage(data: Data, name: String) {
        let safeName = name.isEmpty ? "Photo.jpg" : name
        let url = attachmentDirectory().appendingPathComponent(UUID().uuidString + "-" + safeName)
        try? data.write(to: url)
        let ref = AttachmentRef(name: safeName, kind: "image", localPath: url.path, mimeType: SolarAppStateHelper.mimeFor(name: safeName), byteSize: data.count, extractedText: nil)
        attachments.append(ref)
        reviewingFiles = true
        streamingStatus = "Reading image…"
        let id = ref.id
        Task { [weak self] in
            let report = await SolarVisionEngine.analyzeImage(data: data, mimeType: ref.mimeType, prompt: nil, useCloud: true)
            await MainActor.run { [weak self] in
                guard let self else { return }
                if let idx = self.attachments.firstIndex(where: { $0.id == id }) {
                    self.attachments[idx].extractedText = report.groundingBlock
                }
                self.reviewingFiles = false
                self.streamingStatus = nil
            }
        }
    }

    /// Reads an attached file (PDF, DOCX/XLSX/PPTX, ZIP, CSV, JSON, code, text) into a protected block.
    func attachFile(data: Data, name: String) {
        let safeName = name.isEmpty ? "File" : name
        let url = attachmentDirectory().appendingPathComponent(UUID().uuidString + "-" + safeName)
        try? data.write(to: url)
        reviewingFiles = true
        streamingStatus = "Scanning file…"
        let id = UUID()
        let ref = AttachmentRef(id: id, name: safeName, kind: "file", localPath: url.path, mimeType: SolarAppStateHelper.mimeFor(name: safeName), byteSize: data.count, extractedText: nil)
        attachments.append(ref)
        visionQueue.async { [weak self] in
            let extraction = SolarVisionEngine.extractFile(data: data, name: safeName)
            let block = extraction.groundingBlock
            Task { @MainActor [weak self] in
                guard let self else { return }
                if let idx = self.attachments.firstIndex(where: { $0.id == id }) {
                    self.attachments[idx].extractedText = block
                }
                self.reviewingFiles = false
                self.streamingStatus = nil
            }
        }
    }

    func attachFile(url: URL) {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        guard let data = try? Data(contentsOf: url) else {
            showNotice("Could not read that file.")
            return
        }
        if data.count > 25_000_000 {
            showNotice("That file is too large to attach.")
            return
        }
        attachFile(data: data, name: url.lastPathComponent)
    }

    // MARK: - Voice

    func startVoiceInput() {
        guard settings.voiceInput else {
            showNotice("Voice input is off. Turn it on in Settings → Voice.")
            return
        }
        guard !generating else { return }
        Task { [weak self] in
            guard let self else { return }
            let ok = await self.voice.requestPermissions()
            await MainActor.run { [weak self] in
                guard let self else { return }
                if ok {
                    self.voice.start()
                    self.listening = true
                } else {
                    self.showNotice("Microphone permission is needed for voice input.")
                }
            }
        }
    }

    func cancelVoiceInput() {
        voice.cancel()
        listening = false
    }

    func finishVoiceInput() {
        voice.stopAndKeep()
        listening = false
    }

    // MARK: - Read aloud

    func toggleSpeak(_ message: ChatMessage) {
        if speakingMessageID == message.id {
            speech.stop()
            speakingMessageID = nil
            return
        }
        let id = message.id
        let started = speech.speak(message.content) { [weak self] in
            Task { @MainActor [weak self] in
                if self?.speakingMessageID == id { self?.speakingMessageID = nil }
            }
        }
        if started {
            speakingMessageID = id
        } else {
            showNotice("Speech is not available on this device.")
        }
    }

    // MARK: - Chat send pipeline

    func sendMessage(_ override: String? = nil) {
        if generating { return }
        let rawText = (override ?? draft).trimmingCharacters(in: .whitespacesAndNewlines)
        let pendingAttachments = attachments
        if rawText.isEmpty && pendingAttachments.isEmpty { return }
        if rawText.isEmpty && pendingAttachments.contains(where: { ($0.extractedText ?? "").isEmpty }) {
            showNotice("Still reading the attachment — try again in a moment.")
            return
        }

        // Daily usage quota (1,000 weighted units, resets 4 AM).
        let quota = DailyQuota.usage(store.refreshQuota(), now: Date(), limit: settings.dailyLimit)
        usage = store.usage
        if quota.blocked {
            showNotice(DailyQuota.blockedNotice)
            return
        }

        draft = ""
        attachments = []
        let reply = replyingTo
        replyingTo = nil

        // Compose the user message (quoted reply header + text).
        var content = rawText
        if let reply {
            let who = reply.role == .user ? "You" : "Solar"
            content = "[Replying to \(who)]\n> \(reply.snippet)\n\n" + (rawText.isEmpty ? "(see attached)" : rawText)
        }
        let userMsg = ChatMessage(role: .user, content: content, attachments: pendingAttachments,
                                  replyToID: reply?.messageID, replyToSnippet: reply?.snippet, replyToRole: reply?.role)
        current.messages.append(userMsg)
        let userIndex = current.messages.count - 1

        // "remember that …" / "forget that …" commands (on-device memory).
        if settings.memoryEnabled && !isAnonymous, let cmd = SolarMemoryService.parseCommand(rawText) {
            handleMemoryCommand(cmd, userIndex: userIndex, hadFiles: !pendingAttachments.isEmpty)
            return
        }

        startReply(forUserIndex: userIndex)
    }

    private func handleMemoryCommand(_ command: SolarMemoryService.Command, userIndex: Int, hadFiles: Bool) {
        var replyText: String
        switch command {
        case .remember(let text):
            memories = store.addMemory(text: text, kind: "fact")
            replyText = "Got it — I'll remember that."
        case .forget(let phrase):
            let before = memories.count
            let remaining = SolarMemoryService.remove(items: memories, matching: phrase)
            store.saveMemories(remaining)
            memories = remaining
            replyText = remaining.count < before ? "Done — I've forgotten that." : "I couldn't find a memory matching that."
        }
        current.messages.append(ChatMessage(role: .assistant, content: replyText))
        store.recordUsage(.chat, now: Date())
        usage = store.usage
        persistCurrent()
        _ = userIndex
        _ = hadFiles
    }

    /// Builds context, runs weather/search/memory/attachments and streams the AI answer.
    func startReply(forUserIndex userIndex: Int) {
        guard userIndex >= 0, userIndex < current.messages.count else { return }
        let userMsg = current.messages[userIndex]
        let rawUserText = userMsg.shownUserText
        let turnAttachments = userMsg.attachments

        // Placeholder assistant message (rendered as the dots-only typing pill while blank).
        let placeholder = ChatMessage(role: .assistant, content: "", isStreaming: true)
        current.messages.append(placeholder)
        let aiIndex = current.messages.count - 1
        let aiID = placeholder.id

        generating = true
        streamingStatus = "Thinking…"
        writing = false
        readingPages = false
        creatingImage = false

        generationTask = Task { [weak self] in
            guard let self else { return }
            await self.runReply(userIndex: userIndex, aiIndex: aiIndex, aiID: aiID,
                                rawUserText: rawUserText, turnAttachments: turnAttachments, isRegenerate: false)
        }
    }

    private func runReply(userIndex: Int, aiIndex: Int, aiID: UUID, rawUserText: String, turnAttachments: [AttachmentRef], isRegenerate: Bool) async {
        defer {
            generating = false
            streamingStatus = nil
            writing = false
            readingPages = false
            reviewingFiles = false
            creatingImage = false
            deviceActive = false
        }

        var contextBlocks: [String] = []
        var sources: [MessageSource] = []
        var usedWeb = false
        let hasFiles = turnAttachments.contains { !$0.isImage } || !turnAttachments.isEmpty

        // 1) On-device memory (never in anonymous mode).
        if settings.memoryEnabled && !isAnonymous && !memories.isEmpty {
            let block = SolarMemoryService.contextBlock(rawUserText, items: memories)
            if !block.isEmpty { contextBlocks.append(block) }
        }

        // 2) Attachments: protected vision + file blocks in the shared 14,000-char budget.
        let attachBlocks = turnAttachments.compactMap { $0.extractedText }.filter { !$0.isEmpty }
        if !attachBlocks.isEmpty {
            if turnAttachments.contains(where: { $0.isImage }) { reviewingFiles = true; streamingStatus = "Reading image…" }
            else { reviewingFiles = true; streamingStatus = "Scanning file…" }
            contextBlocks.append(SolarVisionEngine.attachmentBlocks(attachBlocks))
            reviewingFiles = false
        }

        // 3) Live Weather Card for weather questions.
        if settings.weatherCard, let intent = SolarWeatherEngine.parse(rawUserText) {
            guard let city = intent.city, !city.trimmingCharacters(in: .whitespaces).isEmpty else {
                finishAssistant(aiIndex: aiIndex, text: SolarWeatherEngine.noCityReply, error: false, hadFiles: hasFiles, usedWeb: false)
                return
            }
            streamingStatus = "Checking weather…"
            do {
                let report = try await weatherClient.fetch(intent: intent)
                if Task.isCancelled { finishAssistant(aiIndex: aiIndex, text: "", error: true, hadFiles: hasFiles, usedWeb: false); return }
                if aiIndex < current.messages.count, current.messages[aiIndex].id == aiID {
                    current.messages[aiIndex].weather = report
                }
                contextBlocks.append(SolarWeatherEngine.groundingBlock(report, intent: intent, unit: weatherUnit))
                let localSummary = SolarWeatherEngine.summaryReply(report, intent: intent, unit: weatherUnit)
                contextBlocks.append("[Weather summary for your reply — keep it short, natural and consistent with the live numbers]\n" + localSummary)
            } catch let failure as WeatherFailure {
                finishAssistant(aiIndex: aiIndex, text: SolarWeatherEngine.failureReply(failure), error: false, hadFiles: hasFiles, usedWeb: false)
                return
            } catch {
                finishAssistant(aiIndex: aiIndex, text: SolarWeatherEngine.networkReply, error: false, hadFiles: hasFiles, usedWeb: false)
                return
            }
        }

        // 4) Live web search + deep page reading (and pasted links) → Sources card.
        let links = TextUtil.extractLinks(from: rawUserText, max: 6)
        let wantsSearch = settings.webSearch && (SolarSearchEngine.needsSearch(rawUserText) || !links.isEmpty)
        if wantsSearch {
            usedWeb = true
            streamingStatus = "Searching web…"
            if !links.isEmpty { readingPages = true; streamingStatus = "Reading link…" }
            let gathered = await searchEngine.gather(query: rawUserText, links: links)
            if Task.isCancelled { finishAssistant(aiIndex: aiIndex, text: "", error: true, hadFiles: hasFiles, usedWeb: usedWeb); return }
            sources = gathered.sources
            if !gathered.context.isEmpty && !gathered.results.isEmpty || !gathered.pages.isEmpty {
                contextBlocks.append(gathered.context)
            }
            readingPages = false
            if aiIndex < current.messages.count, current.messages[aiIndex].id == aiID {
                current.messages[aiIndex].sources = sources
            }
            streamingStatus = "Thinking…"
        }

        // 5) Build the chat history turns (skip error and placeholder messages).
        var turns: [AiTurn] = []
        for (idx, m) in current.messages.enumerated() {
            if m.role == .system { continue }
            if idx == aiIndex { continue }
            if m.isError { continue }
            if m.role == .assistant && m.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { continue }
            let text = m.role == .user ? m.shownUserText : m.content
            if text.isEmpty { continue }
            turns.append(AiTurn(role: m.role == .user ? "user" : "assistant", content: text))
        }

        let context = contextBlocks.isEmpty ? nil : contextBlocks.joined(separator: "\n\n")
        streamingStatus = "Thinking…"

        let outcome = await aiEngine.chat(
            history: turns,
            context: context,
            custom: settings.customPrompt.isEmpty ? nil : settings.customPrompt,
            opts: .standard,
            onStatus: { [weak self] status in
                Task { @MainActor [weak self] in
                    guard let self, self.generating else { return }
                    self.streamingStatus = status
                    if status == "Writing…" { self.writing = true }
                }
            },
            onToken: { [weak self] text in
                Task { @MainActor [weak self] in
                    guard let self, self.generating else { return }
                    guard let idx = self.current.messages.firstIndex(where: { $0.id == aiID }) else { return }
                    self.current.messages[idx].content = text
                    self.current.messages[idx].isStreaming = true
                    if !self.writing { self.writing = true }
                    if self.streamingStatus != "Writing…" { self.streamingStatus = "Writing…" }
                }
            }
        )

        if Task.isCancelled { return }
        if outcome.ok {
            if let idx = current.messages.firstIndex(where: { $0.id == aiID }) {
                current.messages[idx].isStreaming = false
                current.messages[idx].content = outcome.text
                current.messages[idx].reasoning = outcome.reasoning
                current.messages[idx].thinkMs = outcome.thinkMs
                current.messages[idx].sources = SolarSearchEngine.normalizedSources(sources)
                current.messages[idx].isError = false
            }
            recordTurnUsage(usedWeb: usedWeb, hadFiles: hasFiles)
            persistCurrent()
            if settings.autoSpeak, let msg = current.messages.first(where: { $0.id == aiID }) {
                toggleSpeak(msg)
            }
            addChatSummaryMemory()
        } else if outcome.error != "cancelled" {
            finishAssistant(aiIndex: aiIndex, text: "I couldn't reach Solar right now. Please check your connection and try again.", error: true, hadFiles: hasFiles, usedWeb: usedWeb)
        }
    }

    private func finishAssistant(aiIndex: Int, text: String, error: Bool, hadFiles: Bool, usedWeb: Bool) {
        if aiIndex < current.messages.count {
            current.messages[aiIndex].content = text
            current.messages[aiIndex].isStreaming = false
            current.messages[aiIndex].isError = error
        }
        if !error {
            recordTurnUsage(usedWeb: usedWeb, hadFiles: hadFiles)
            persistCurrent()
        }
    }

    private func recordTurnUsage(usedWeb: Bool, hadFiles: Bool) {
        store.recordUsage(.chat, now: Date())
        if usedWeb { store.recordUsage(.web, now: Date()) }
        if hadFiles { store.recordUsage(.files, now: Date()) }
        usage = store.usage
    }

    private func addChatSummaryMemory() {
        guard settings.memoryEnabled, !isAnonymous, current.messages.count >= 2 else { return }
        if let summary = SolarMemoryService.summarize(conversation: current) {
            memories = store.addMemory(text: summary, kind: "summary")
        }
    }

    func stopGeneration() {
        generationTask?.cancel()
        generationTask = nil
        if let idx = current.messages.indices.last, current.messages[idx].role == .assistant {
            current.messages[idx].isStreaming = false
            if current.messages[idx].content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                current.messages.remove(at: idx)
            } else {
                persistCurrent()
            }
        }
        generating = false
        streamingStatus = nil
        writing = false
        readingPages = false
        reviewingFiles = false
    }

    /// Regenerates the assistant reply after the given user message.
    func regenerate(assistantMessageID: UUID) {
        guard !generating else { return }
        guard let idx = current.messages.firstIndex(where: { $0.id == assistantMessageID }) else { return }
        // Find the user message that produced this reply.
        var userIdx: Int? = nil
        var i = idx - 1
        while i >= 0 {
            if current.messages[i].role == .user { userIdx = i; break }
            i -= 1
        }
        guard let userIndex = userIdx else { return }
        // Drop this reply and anything after it, then regenerate from the same user message.
        if idx < current.messages.count { current.messages.removeSubrange(idx..<current.messages.count) }
        let userMsg = current.messages[userIndex]
        let placeholder = ChatMessage(role: .assistant, content: "", isStreaming: true)
        current.messages.append(placeholder)
        let aiIndex = current.messages.count - 1
        let aiID = placeholder.id
        generating = true
        streamingStatus = "Thinking…"
        writing = false
        generationTask = Task { [weak self] in
            guard let self else { return }
            await self.runReply(userIndex: userIndex, aiIndex: aiIndex, aiID: aiID,
                                rawUserText: userMsg.shownUserText, turnAttachments: userMsg.attachments, isRegenerate: true)
        }
    }

    func deleteMessage(_ id: UUID) {
        current.messages.removeAll { $0.id == id }
        if !isAnonymous && settings.saveHistory && !current.messages.isEmpty {
            persistCurrent()
        }
    }

    // MARK: - Ideas / Tasks / Memory

    func sendIdea(_ idea: IdeaPrompt) {
        newChat()
        tab = SolarTabs.chat
        sendMessage(idea.text)
    }

    func toggleFavoriteIdea(_ id: String) {
        favoriteIdeaIDs = store.toggleFavoriteIdea(id)
        SolarHaptic.tap()
    }

    func addTask(title: String, notes: String = "", priority: TaskPriority = .medium, dueDate: Date? = nil) {
        let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        tasks.insert(SolarTaskItem(title: trimmed, notes: notes, priority: priority, dueDate: dueDate), at: 0)
        store.saveTasks(tasks)
        SolarHaptic.success()
    }

    func toggleTask(_ id: UUID) {
        guard let idx = tasks.firstIndex(where: { $0.id == id }) else { return }
        tasks[idx].isCompleted.toggle()
        store.saveTasks(tasks)
    }

    func deleteTask(_ id: UUID) {
        tasks.removeAll { $0.id == id }
        store.saveTasks(tasks)
    }

    func updateTask(_ task: SolarTaskItem) {
        guard let idx = tasks.firstIndex(where: { $0.id == task.id }) else { return }
        tasks[idx] = task
        store.saveTasks(tasks)
    }

    func clearCompletedTasks() {
        tasks.removeAll { $0.isCompleted }
        store.saveTasks(tasks)
    }

    func addMemory(_ text: String) {
        memories = store.addMemory(text: text, kind: "fact")
    }

    func removeMemory(_ id: UUID) {
        store.removeMemory(id: id)
        memories = store.memories
    }

    func clearMemories() {
        store.clearMemories()
        memories = []
    }

    // MARK: - Settings

    func updateSettings(_ transform: (inout SolarSettings) -> Void) {
        settings = store.updateSettings(transform)
    }

    func setWeatherUnit(_ unit: WeatherUnit) {
        updateSettings { $0.weatherUnit = unit.rawValue }
    }

    func refreshQuota() {
        usage = store.refreshQuota()
    }

    var quotaUsage: DailyQuotaUsage {
        DailyQuota.usage(usage, now: Date(), limit: settings.dailyLimit)
    }

    func resetSettings() {
        store.resetSettings()
        settings = store.settings
    }

    func clearAllChats() {
        store.clearAllConversations()
        conversations = []
        current = Conversation()
    }
}

/// Small helpers shared by AppState.
enum SolarAppStateHelper {
    static func mimeFor(name: String) -> String {
        let ext = (name as NSString).pathExtension.lowercased()
        switch ext {
        case "jpg", "jpeg": return "image/jpeg"
        case "png": return "image/png"
        case "gif": return "image/gif"
        case "webp": return "image/webp"
        case "heic", "heif": return "image/heic"
        case "pdf": return "application/pdf"
        case "json": return "application/json"
        case "csv": return "text/csv"
        case "txt", "md", "log": return "text/plain"
        case "html", "htm": return "text/html"
        default: return "application/octet-stream"
        }
    }
}
