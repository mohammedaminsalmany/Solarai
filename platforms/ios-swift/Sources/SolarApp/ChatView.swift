// Solar for iOS 1.0.0 — the Chat tab (Solar Android 3.4.7 ChatScreen + FloatingChatChrome):
// floating header (menu circle · still Solar mark with 10 dynamic states · live status capsule ·
// New chat pen circle), pure-white welcome-free home with the Acorn/Back pose and rotating
// 26-line greeting, borderless message cards (#B9E0FD user pill, #FFFFFF assistant card), the
// dots-only typing pill, Thought for X.Xs pill, Sources pill + sheet, inline code blocks and
// the single floating pill composer with the 4-color-bg + → mic → coral send → stop circle and
// the in-app Listening capsule (7 live waveform bars, 42×42 Cancel ×, coral Done ✓).
import SwiftUI
import PhotosUI
import UniformTypeIdentifiers
import SolarCore
import UIKit

struct ChatView: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal

    @FocusState private var composerFocused: Bool
    @State private var photoItem: PhotosPickerItem?
    @State private var showPhotoPicker = false
    @State private var showFileImporter = false
    @State private var showCamera = false
    @State private var greeting: String = HomeGreetings.pickGreeting(hour: Calendar.current.component(.hour, from: Date()))
    @State private var greetingRotation = 0

    private var messages: [ChatMessage] { app.current.messages }

    private var typingPending: Bool {
        guard app.generating, let last = messages.last else { return false }
        return last.role == .assistant && last.isStreaming && last.content.isEmpty && last.weather == nil
    }

    var body: some View {
        GeometryReader { geo in
            ZStack {
                pal.bgColor.ignoresSafeArea()

                // ---- Messages or empty home ----
                if messages.isEmpty {
                    EmptyHomeView(greeting: $greeting)
                        .onTapGesture { composerFocused = false }
                } else {
                    ScrollViewReader { proxy in
                        ScrollView(showsIndicators: false) {
                            LazyVStack(spacing: 0) {
                                ForEach(Array(messages.enumerated()), id: \.element.id) { index, msg in
                                    if typingPending && index == messages.count - 1 {
                                        TypingDotsPill()
                                            .padding(.bottom, 12)
                                    } else {
                                        MessageRow(message: msg, index: index)
                                            .padding(.bottom, bottomGap(index: index))
                                            .id(msg.id)
                                    }
                                }
                                Color.clear.frame(height: 150).id("bottom-anchor")
                            }
                            .padding(.horizontal, 16)
                            .padding(.top, topInset + 96)
                        }
                        .scrollDismissesKeyboard(.interactively)
                        .onChange(of: messages.last?.content.count ?? 0) { _, _ in
                            if app.settings.autoScroll, app.generating {
                                withAnimation(.easeOut(duration: 0.12)) { proxy.scrollTo("bottom-anchor", anchor: .bottom) }
                            }
                        }
                        .onChange(of: messages.count) { _, _ in
                            withAnimation(.easeOut(duration: 0.2)) { proxy.scrollTo("bottom-anchor", anchor: .bottom) }
                        }
                    }
                }

                // ---- Mist scrims ----
                VStack {
                    HeaderMistScrim(height: topInset + 96)
                    Spacer()
                    FooterMistScrim(height: 150)
                }
                .ignoresSafeArea()

                // ---- Floating chrome: header top + composer bottom ----
                VStack(spacing: 0) {
                    ChatHeader(focused: $composerFocused)
                        .padding(.top, topInset + 4)
                    Spacer(minLength: 0)
                    bottomStack
                }

                // ---- Photo viewer overlay ----
                if let image = app.viewerImage {
                    PhotoViewerOverlay(attachment: image) { app.viewerImage = nil }
                }
            }
        }
        .onChange(of: photoItem) { _, item in
            guard let item else { return }
            Task {
                if let data = try? await item.loadTransferable(type: Data.self) {
                    let name = "Photo_\(Int(Date().timeIntervalSince1970)).jpg"
                    await MainActor.run { app.attachImage(data: data, name: name) }
                }
                await MainActor.run { photoItem = nil }
            }
        }
        .onChange(of: showPhotoPicker) { _, showing in
            if !showing && app.plusSheetOpen { app.plusSheetOpen = false }
        }
        .onChange(of: app.photoPickerTrigger) { _, _ in
            showPhotoPicker = true
        }
        .fileImporter(isPresented: $showFileImporter, allowedContentTypes: [.item], allowsMultipleSelection: false) { result in
            if case .success(let urls) = result, let url = urls.first {
                app.attachFile(url: url)
            }
            app.plusSheetOpen = false
        }
        .fullScreenCover(isPresented: $showCamera) {
            CameraPicker { image in
                if let data = image.jpegData(compressionQuality: 0.86) {
                    app.attachImage(data: data, name: "Photo_\(Int(Date().timeIntervalSince1970)).jpg")
                }
                showCamera = false
            } onCancel: {
                showCamera = false
            }
            .ignoresSafeArea()
        }
        .photosPicker(isPresented: $showPhotoPicker, selection: $photoItem, matching: .images)
        .onAppear { wirePlusSheetActions() }
    }

    private var topInset: CGFloat {
        (UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first?.windows.first?.safeAreaInsets.top) ?? 47
    }

    private func bottomGap(index: Int) -> CGFloat {
        let next = index + 1 < messages.count ? messages[index + 1] : nil
        if next == nil { return 0 }
        return next!.role == messages[index].role ? 6 : 12
    }

    // Bridge the `+` sheet's pickers (owned by ChatView) through AppState flags.
    private func wirePlusSheetActions() {
        PlusSheetBridge.shared.onPickPhoto = { showPhotoPicker = true }
        PlusSheetBridge.shared.onAttachFile = { showFileImporter = true }
        PlusSheetBridge.shared.onCamera = { showCamera = true }
    }

    // ---- Bottom stack: scroll-to-bottom / reply strip / chips / composer ----
    private var bottomStack: some View {
        VStack(spacing: 0) {
            if let reply = app.replyingTo {
                ReplyQuoteStrip(target: reply) { app.cancelReply() }
                    .padding(.horizontal, 20)
                    .padding(.bottom, 2)
            }

            if !app.attachments.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(app.attachments) { att in
                            AttachmentChip(attachment: att)
                        }
                    }
                    .padding(.horizontal, 20)
                    .padding(.vertical, 3)
                }
            }

            // Single floating pill composer (soft flat gray, 32 pt corners).
            Group {
                if app.listening {
                    VoiceCapsule().transition(.opacity)
                } else {
                    composerRow.transition(.opacity)
                }
            }
            .background(pal.tertiaryColor, in: RoundedRectangle(cornerRadius: 32, style: .continuous))
            .padding(.horizontal, 20)
            .padding(.top, 8)
            .padding(.bottom, 14)

            Spacer().frame(height: app.canUseTabBar ? 54 : 0)
        }
        .padding(.bottom, bottomSafeInset)
        .animation(.easeInOut(duration: 0.22), value: app.listening)
    }

    private var bottomSafeInset: CGFloat {
        (UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first?.windows.first?.safeAreaInsets.bottom) ?? 0
    }

    private var composerRow: some View {
        HStack(alignment: .bottom, spacing: 2) {
            Button {
                SolarHaptic.tap()
                composerFocused = false
                app.plusSheetOpen.toggle()
            } label: {
                SolarIcon(SolarIcons.plus, size: 24, tint: pal.textColor)
                    .rotationEffect(.degrees(app.plusSheetOpen ? 45 : 0))
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(PressScaleButtonStyle(scale: 0.88))
            .accessibilityLabel("Attach a photo or file")

            TextField("Message Solar...", text: Binding(get: { app.draft }, set: { app.setDraft($0) }), axis: .vertical)
                .font(.system(size: 15.2))
                .lineSpacing(4)
                .lineLimit(1...6)
                .foregroundStyle(pal.textColor)
                .tint(pal.accentColor)
                .focused($composerFocused)
                .padding(.horizontal, 2)
                .padding(.vertical, 11)
                .submitLabel(app.settings.enterToSend ? .send : .return)
                .onSubmit {
                    if app.settings.enterToSend {
                        app.sendMessage()
                        composerFocused = false
                    }
                }

            trailingButton
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 4)
    }

    @ViewBuilder
    private var trailingButton: some View {
        let hasContent = !app.draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || !app.attachments.isEmpty
        if app.generating {
            Button {
                SolarHaptic.tap()
                app.stopGeneration()
            } label: {
                ZStack {
                    Circle().fill(pal.dangerColor).frame(width: 38, height: 38)
                    SolarIcon(SolarIcons.stop, size: 18, tint: .white)
                }
                .frame(width: 44, height: 44)
            }
            .buttonStyle(PressScaleButtonStyle(scale: 0.9))
            .accessibilityLabel("Stop generating")
        } else if hasContent {
            Button {
                SolarHaptic.tap()
                app.sendMessage()
                composerFocused = false
            } label: {
                ZStack {
                    Circle().fill(pal.accentColor).frame(width: 38, height: 38)
                    SolarIcon(SolarIcons.arrowUp, size: 19, tint: pal.onAccentColor)
                }
                .frame(width: 44, height: 44)
            }
            .buttonStyle(PressScaleButtonStyle(scale: 0.9))
            .accessibilityLabel("Send message")
        } else {
            Button {
                composerFocused = false
                app.startVoiceInput()
            } label: {
                SolarIcon(SolarIcons.microphone, size: 24, tint: pal.textColor)
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(PressScaleButtonStyle(scale: 0.88))
            .accessibilityLabel("Voice input")
        }
    }
}

// MARK: - Header (menu circle · dynamic mark + capsule · New chat pen)

struct ChatHeader: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal
    @FocusState.Binding var focused: Bool
    @State private var failedFlash = false
    @State private var wasGenerating = false

    var body: some View {
        HStack(alignment: .center) {
            HStack {
                SolarCircleButton(icon: SolarIcons.menu, label: "Open chat history and menu") {
                    focused = false
                    app.historyOpen = true
                }
                Spacer()
            }
            .frame(width: 48)

            VStack(spacing: 6) {
                Button {
                    SolarHaptic.tap()
                    app.toggleIncognito()
                } label: {
                    BrandMarkView(state: app.markState, size: 31)
                }
                .buttonStyle(PressScaleButtonStyle(scale: 0.94))
                .accessibilityLabel(app.isAnonymous ? "Exit anonymous chat mode" : "Enter anonymous chat mode")

                // Live status capsule — 10.5 pt medium, pulsing coral dot only while active.
                let text = failedFlash && !app.generating ? "Failed" : app.capsuleText
                HStack(spacing: 5) {
                    if app.generating || app.listening {
                        TimelineView(.animation(minimumInterval: 1.0 / 20.0)) { context in
                            let t = context.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 1.24) / 1.24
                            Circle()
                                .fill(pal.accentColor.opacity(0.25 + 0.75 * (0.5 + 0.5 * cos(t * 2 * Double.pi))))
                                .frame(width: 6, height: 6)
                        }
                        .frame(width: 6, height: 6)
                    }
                    Text(text)
                        .font(.system(size: 10.5, weight: .medium))
                        .foregroundStyle(text == "Failed" ? pal.dangerColor : pal.textColor)
                        .lineLimit(1)
                        .contentTransition(.opacity)
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 2.5)
                .frame(maxWidth: 170)
                .background(pal.isDark ? pal.elevatedColor : pal.tertiaryColor, in: Capsule())
                .animation(.easeInOut(duration: 0.2), value: text)
            }
            .frame(maxWidth: .infinity)

            HStack {
                Spacer()
                SolarCircleButton(icon: SolarIcons.penRound, label: "New chat") {
                    focused = false
                    app.newChat()
                }
            }
            .frame(width: 48)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .onChange(of: app.generating) { _, now in
            if wasGenerating && !now, let last = app.lastAssistantMessage, last.isError {
                failedFlash = true
                DispatchQueue.main.asyncAfter(deadline: .now() + 2.0) { failedFlash = false }
            }
            wasGenerating = now
        }
    }
}

// MARK: - Empty home (Acorn / Back pose · rotating greeting · anonymous note)

struct EmptyHomeView: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal
    @Binding var greeting: String

    var body: some View {
        VStack(spacing: 0) {
            Spacer(minLength: 0)
            Image(app.isAnonymous ? "PoseBack" : "PoseAcorn")
                .resizable()
                .interpolation(.high)
                .scaledToFit()
                .frame(width: 132, height: 132)
                .accessibilityLabel(app.isAnonymous ? "Solar from behind in anonymous mode" : "Solar holding an acorn")
            Spacer().frame(height: 10)
            Text(greeting)
                .font(.system(size: 25, weight: .bold))
                .foregroundStyle(pal.textColor)
                .multilineTextAlignment(.center)
                .contentShape(Rectangle())
                .onTapGesture {
                    SolarHaptic.tap()
                    greeting = HomeGreetings.pickGreeting(hour: Calendar.current.component(.hour, from: Date()), previous: greeting, anonymous: app.isAnonymous)
                }
                .animation(.easeInOut(duration: 0.24), value: greeting)
            if app.isAnonymous {
                Spacer().frame(height: 10)
                Text("Anonymous chat mode is active")
                    .font(.system(size: 13.5, weight: .medium))
                    .foregroundStyle(pal.mutedColor)
                Spacer().frame(height: 3)
                Text("Messages won't be saved to history")
                    .font(.system(size: 12))
                    .foregroundStyle(pal.mutedColor.opacity(0.72))
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 22)
        .padding(.top, 96)
        .padding(.bottom, 150)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .task(id: greeting) {
            try? await Task.sleep(nanoseconds: UInt64(HomeGreetings.autoRotateSeconds * 1_000_000_000))
            if Task.isCancelled { return }
            await MainActor.run {
                greeting = HomeGreetings.pickGreeting(hour: Calendar.current.component(.hour, from: Date()), previous: greeting, anonymous: app.isAnonymous)
            }
        }
    }
}

// MARK: - Message row

struct MessageRow: View {
    let message: ChatMessage
    let index: Int
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal
    @State private var userExpanded = false

    var body: some View {
        if message.role == .user {
            userRow
        } else {
            assistantRow
        }
    }

    private var userRow: some View {
        HStack {
            Spacer(minLength: 44)
            VStack(alignment: .trailing, spacing: 0) {
                VStack(alignment: .leading, spacing: 6) {
                    if let snippet = message.replyToSnippet {
                        QuoteChip(role: message.replyToRole ?? .user, snippet: snippet, container: pal.elevatedColor.opacity(0.62))
                    }
                    if !message.attachments.isEmpty {
                        HStack(spacing: 6) {
                            ForEach(message.attachments) { att in
                                AttachmentThumb(attachment: att, side: message.attachments.count == 1 ? 180 : 122)
                            }
                        }
                    }
                    let text = message.shownUserText
                    if !text.isEmpty && text != "(see attached)" {
                        Text(text)
                            .font(.system(size: 15))
                            .lineSpacing(5)
                            .foregroundStyle(pal.userTextColor)
                            .textSelection(.enabled)
                    } else if message.attachments.isEmpty {
                        Text("(see attached)")
                            .font(.system(size: 15))
                            .foregroundStyle(pal.userTextColor)
                    }
                }
                .padding(.horizontal, message.attachments.isEmpty ? 18 : 8)
                .padding(.vertical, message.attachments.isEmpty ? 11 : 8)
                .background(pal.userBubbleColor, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
                .contextMenu {
                    Button {
                        app.setReplyingTo(message)
                    } label: { Label("Reply", systemImage: "arrowshape.turn.up.left") }
                    Button {
                        UIPasteboard.general.string = message.shownUserText
                        SolarHaptic.tap()
                    } label: { Label("Copy", systemImage: "doc.on.doc") }
                    Button(role: .destructive) {
                        app.deleteMessage(message.id)
                    } label: { Label("Delete", systemImage: "trash") }
                }
                .onTapGesture {
                    SolarHaptic.tap()
                    withAnimation(.easeInOut(duration: 0.18)) { userExpanded.toggle() }
                }

                if userExpanded {
                    HStack(spacing: 10) {
                        if app.settings.timestamps {
                            Text(TextUtil.formatTime(message.createdAt))
                                .font(.system(size: 10.5))
                                .foregroundStyle(pal.mutedColor)
                        }
                        MsgIcon(icon: SolarIcons.reply, desc: "Reply") { app.setReplyingTo(message); userExpanded = false }
                        MsgIcon(icon: SolarIcons.copy, desc: "Copy message") {
                            UIPasteboard.general.string = message.shownUserText
                            SolarHaptic.tap()
                        }
                        MsgIcon(icon: SolarIcons.trash, desc: "Delete message") {
                            app.deleteMessage(message.id)
                            userExpanded = false
                        }
                    }
                    .padding(.top, 5)
                }
            }
        }
    }

    private var assistantRow: some View {
        VStack(alignment: .leading, spacing: 0) {
            if message.isPinned {
                HStack(spacing: 3) {
                    SolarIcon(SolarIcons.pin, size: 11, tint: pal.accentColor)
                    Text("Pinned").font(.system(size: 10.5, weight: .semibold)).foregroundStyle(pal.accentColor)
                }
                .padding(.horizontal, 8)
                .padding(.vertical, 3)
                .background(pal.accentSoftColor, in: Capsule())
                .padding(.bottom, 6)
            }

            // Thought for X.Xs pill (collapsible hidden reasoning).
            if !message.reasoning.isEmpty && !message.isStreaming {
                ThoughtPill(reasoning: message.reasoning, thinkMs: message.thinkMs)
                    .padding(.bottom, 6)
            }

            VStack(alignment: .leading, spacing: 0) {
                if let snippet = message.replyToSnippet {
                    QuoteChip(role: message.replyToRole ?? .user, snippet: snippet, container: pal.tertiaryColor)
                        .padding(.bottom, 10)
                }
                if let report = message.weather {
                    WeatherCardView(report: report, unit: app.weatherUnit) { unit in
                        app.setWeatherUnit(unit)
                    }
                }
                if message.isStreaming && message.content.isEmpty && message.weather == nil {
                    BlinkingCursor()
                } else if !message.content.isEmpty {
                    MarkdownMessageView(text: message.content, collapseCode: app.settings.collapseCode) { url in
                        app.openInAppBrowser(url)
                    }
                    if message.isStreaming {
                        BlinkingCursor()
                    }
                } else if !message.isStreaming && message.weather == nil {
                    Text("(empty reply)")
                        .font(.system(size: 13.5))
                        .foregroundStyle(pal.mutedColor)
                }
            }
            .padding(.horizontal, 18)
            .padding(.vertical, 16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(message.isError ? pal.dangerColor.opacity(pal.isDark ? 0.16 : 0.08) : pal.assistantBubbleColor,
                        in: RoundedRectangle(cornerRadius: 24, style: .continuous))
            .contextMenu {
                Button {
                    app.setReplyingTo(message)
                } label: { Label("Reply", systemImage: "arrowshape.turn.up.left") }
                Button {
                    UIPasteboard.general.string = message.content
                    SolarHaptic.tap()
                } label: { Label("Copy", systemImage: "doc.on.doc") }
                Button {
                    app.deleteMessage(message.id)
                } label: { Label("Delete", systemImage: "trash") }
            }

            // Sources pill card right below the answer.
            if !message.isStreaming && !message.sources.isEmpty {
                SourcesPillCard(sources: message.sources)
                    .padding(.top, 6)
                    .onTapGesture {
                        SolarHaptic.tap()
                        app.openSources(message.sources)
                    }
            }

            // Subtle inline actions: Copy · Read aloud / Stop · Regenerate.
            if !message.isStreaming && !message.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                HStack(spacing: 10) {
                    MsgIcon(icon: SolarIcons.copy, desc: "Copy response") {
                        UIPasteboard.general.string = message.content
                        SolarHaptic.tap()
                    }
                    MsgIcon(icon: SolarIcons.volumeLoud, desc: app.speakingMessageID == message.id ? "Stop reading" : "Read aloud",
                            active: app.speakingMessageID == message.id) {
                        app.toggleSpeak(message)
                    }
                    MsgIcon(icon: SolarIcons.refresh, desc: "Regenerate response") {
                        app.regenerate(assistantMessageID: message.id)
                    }
                    if app.settings.timestamps {
                        Text(TextUtil.formatTime(message.createdAt))
                            .font(.system(size: 10.5))
                            .foregroundStyle(pal.mutedColor)
                    }
                    Spacer()
                }
                .padding(.top, 4)
            }
        }
    }
}

struct MsgIcon: View {
    let icon: String
    let desc: String
    var active: Bool = false
    let action: () -> Void
    @Environment(\.solarPalette) private var pal

    var body: some View {
        Button {
            SolarHaptic.tap()
            action()
        } label: {
            SolarIcon(icon, size: 17, tint: active ? pal.accentColor : pal.mutedColor)
                .frame(width: 30, height: 30)
                .contentShape(Rectangle())
        }
        .buttonStyle(PressScaleButtonStyle(scale: 0.9))
        .accessibilityLabel(desc)
    }
}

/// Collapsible "Thought for X.Xs" pill showing the sanitized hidden reasoning.
struct ThoughtPill: View {
    let reasoning: String
    let thinkMs: Int
    @Environment(\.solarPalette) private var pal
    @State private var open = false

    private var secondsLabel: String {
        let s = max(0.4, Double(thinkMs) / 1000.0)
        return String(format: "Thought for %.1fs", s)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Button {
                withAnimation(.easeInOut(duration: 0.2)) { open.toggle() }
            } label: {
                HStack(spacing: 5) {
                    Text(secondsLabel)
                        .font(.system(size: 11.5, weight: .semibold))
                        .foregroundStyle(pal.mutedColor)
                    SolarIcon(SolarIcons.chevronDown, size: 12, tint: pal.mutedColor)
                        .rotationEffect(.degrees(open ? 180 : 0))
                }
                .padding(.horizontal, 9)
                .padding(.vertical, 4)
                .background(pal.tertiaryColor, in: Capsule())
            }
            .buttonStyle(.plain)
            if open {
                Text(reasoning)
                    .font(.system(size: 12.5))
                    .lineSpacing(3)
                    .foregroundStyle(pal.mutedColor)
                    .padding(.horizontal, 4)
                    .transition(.opacity)
            }
        }
    }
}

struct BlinkingCursor: View {
    @Environment(\.solarPalette) private var pal
    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 20.0)) { context in
            let p = context.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 1.04) / 1.04
            let alpha = 0.12 + 0.88 * (0.5 + 0.5 * cos(p * 2 * Double.pi))
            Text("▍")
                .font(.system(size: 15, weight: .bold))
                .foregroundStyle(pal.accentColor.opacity(alpha))
        }
    }
}

// MARK: - Quote chip, Sources pill, favicon badge

struct QuoteChip: View {
    let role: ChatRole
    let snippet: String
    var container: Color
    @Environment(\.solarPalette) private var pal

    var body: some View {
        VStack(alignment: .leading, spacing: 1) {
            Text(role == .user ? "Replying to You" : "Replying to Solar")
                .font(.system(size: 10.5, weight: .semibold))
                .foregroundStyle(pal.accentColor)
            Text(snippet)
                .font(.system(size: 12))
                .foregroundStyle(pal.textColor.opacity(0.86))
                .lineLimit(2)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 6)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(container, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

struct SourcesPillCard: View {
    let sources: [MessageSource]
    @Environment(\.solarPalette) private var pal

    var body: some View {
        let ring = pal.isDark ? pal.tertiaryColor : Color(hex: "#ECECEF")
        HStack(spacing: 0) {
            HStack(spacing: -6) {
                ForEach(sources.prefix(3)) { s in
                    SourceFaviconBadge(domain: s.domain, size: 18, ringColor: ring, ringWidth: 1.5)
                }
            }
            Spacer().frame(width: 7)
            SolarIcon(SolarIcons.globe, size: 13, tint: pal.accentColor)
            Spacer().frame(width: 5)
            Text("Sources · \(sources.count)")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(pal.textColor)
                .lineLimit(1)
            Spacer().frame(width: 4)
            SolarIcon(SolarIcons.chevronDown, size: 14, tint: pal.mutedColor)
                .rotationEffect(.degrees(-90))
        }
        .padding(.horizontal, 9)
        .padding(.vertical, 7)
        .background(pal.isDark ? pal.tertiaryColor : Color(hex: "#ECECEF"), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        .contentShape(Rectangle())
    }
}

struct SourceFaviconBadge: View {
    let domain: String
    var size: CGFloat = 18
    var ringColor: Color
    var ringWidth: CGFloat = 1.5
    @Environment(\.solarPalette) private var pal

    var body: some View {
        ZStack {
            Circle().fill(pal.elevatedColor)
            AsyncImage(url: URL(string: TextUtil.faviconURL(for: domain) ?? "")) { phase in
                if let image = phase.image {
                    image.resizable().scaledToFill()
                } else {
                    Text(String(domain.first ?? "?").uppercased())
                        .font(.system(size: size * 0.5, weight: .bold))
                        .foregroundStyle(pal.mutedColor)
                }
            }
        }
        .frame(width: size, height: size)
        .clipShape(Circle())
        .overlay(Circle().stroke(ringColor, lineWidth: ringWidth))
    }
}

/// Floating "Sources" modal sheet (floating detached 34 pt card).
struct SourcesSheetView: View {
    let sources: [MessageSource]
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal

    var body: some View {
        SolarModalSheet(title: "Sources",
                        subtitle: "\(sources.count) source\(sources.count == 1 ? "" : "s")",
                        onDismiss: { app.closeSources() }) {
            VStack(spacing: 2) {
                ForEach(sources) { s in
                    Button {
                        SolarHaptic.tap()
                        app.closeSources()
                        app.openInAppBrowser(s.url)
                    } label: {
                        HStack(alignment: .top, spacing: 10) {
                            SourceFaviconBadge(domain: s.domain, size: 28, ringColor: .clear, ringWidth: 0)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(s.title)
                                    .font(.system(size: 13.5, weight: .semibold))
                                    .foregroundStyle(pal.textColor)
                                    .lineLimit(2)
                                    .multilineTextAlignment(.leading)
                                Text(s.domain)
                                    .font(.system(size: 11))
                                    .foregroundStyle(pal.mutedColor)
                                if !s.snippet.isEmpty {
                                    Text(s.snippet)
                                        .font(.system(size: 11.5))
                                        .foregroundStyle(pal.mutedColor)
                                        .lineLimit(2)
                                        .multilineTextAlignment(.leading)
                                }
                            }
                            Spacer(minLength: 0)
                            SolarIcon(SolarIcons.chevronDown, size: 14, tint: pal.mutedColor)
                                .rotationEffect(.degrees(-90))
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 10)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }
}

// MARK: - Reply quote strip & attachments

struct ReplyQuoteStrip: View {
    let target: ReplyTarget
    let onCancel: () -> Void
    @Environment(\.solarPalette) private var pal

    var body: some View {
        HStack(spacing: 8) {
            SolarIcon(SolarIcons.reply, size: 15, tint: pal.accentColor)
            VStack(alignment: .leading, spacing: 1) {
                Text(target.role == .user ? "Replying to You" : "Replying to Solar")
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundStyle(pal.accentColor)
                Text(target.snippet)
                    .font(.system(size: 12))
                    .foregroundStyle(pal.textColor.opacity(0.86))
                    .lineLimit(1)
            }
            Spacer()
            Button(action: onCancel) {
                SolarIcon(SolarIcons.close, size: 14, tint: pal.textColor)
                    .frame(width: 30, height: 30)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Cancel reply")
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 7)
        .background(pal.elevatedColor, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
    }
}

struct AttachmentChip: View {
    let attachment: AttachmentRef
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal

    var body: some View {
        if attachment.isImage {
            ZStack(alignment: .topTrailing) {
                if let image = UIImage(contentsOfFile: attachment.localPath) {
                    Image(uiImage: image)
                        .resizable()
                        .scaledToFill()
                        .frame(width: 56, height: 56)
                        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                } else {
                    RoundedRectangle(cornerRadius: 16).fill(pal.tertiaryColor).frame(width: 56, height: 56)
                }
                Button {
                    app.removeAttachment(attachment.id)
                } label: {
                    SolarIcon(SolarIcons.close, size: 10, tint: pal.textColor)
                        .frame(width: 18, height: 18)
                        .background(pal.elevatedColor, in: Circle())
                }
                .buttonStyle(.plain)
                .padding(2)
                .accessibilityLabel("Remove \(attachment.name)")
            }
            .onTapGesture { app.viewerImage = attachment }
        } else {
            HStack(spacing: 5) {
                SolarIcon(SolarIcons.paperclip, size: 13, tint: pal.mutedColor)
                Text(attachment.name)
                    .font(.system(size: 12))
                    .foregroundStyle(pal.textColor)
                    .lineLimit(1)
                Button {
                    app.removeAttachment(attachment.id)
                } label: {
                    SolarIcon(SolarIcons.close, size: 13, tint: pal.mutedColor)
                        .frame(width: 26, height: 26)
                }
                .buttonStyle(.plain)
            }
            .padding(.leading, 10)
            .padding(.trailing, 2)
            .padding(.vertical, 4)
            .background(pal.elevatedColor, in: Capsule())
        }
    }
}

struct AttachmentThumb: View {
    let attachment: AttachmentRef
    let side: CGFloat
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal

    var body: some View {
        Group {
            if attachment.isImage, let image = UIImage(contentsOfFile: attachment.localPath) {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFill()
                    .frame(width: side, height: side)
                    .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                    .contentShape(Rectangle())
                    .onTapGesture { app.viewerImage = attachment }
            } else {
                HStack(spacing: 5) {
                    SolarIcon(SolarIcons.paperclip, size: 12, tint: pal.mutedColor)
                    Text(attachment.name).font(.system(size: 12)).foregroundStyle(pal.textColor).lineLimit(1)
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 6)
                .background(pal.elevatedColor, in: Capsule())
            }
        }
    }
}

struct PhotoViewerOverlay: View {
    let attachment: AttachmentRef
    let onClose: () -> Void

    var body: some View {
        ZStack {
            Color.black.opacity(0.92).ignoresSafeArea()
            if let image = UIImage(contentsOfFile: attachment.localPath) {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFit()
                    .padding(18)
            }
            VStack {
                HStack {
                    Spacer()
                    Button(action: onClose) {
                        Image(systemName: "xmark")
                            .font(.system(size: 15, weight: .bold))
                            .foregroundStyle(.white)
                            .frame(width: 40, height: 40)
                            .background(Color.white.opacity(0.16), in: Circle())
                    }
                    .padding(.top, 8)
                    .padding(.trailing, 16)
                }
                Spacer()
            }
        }
        .onTapGesture { onClose() }
    }
}

// MARK: - Voice capsule (7 live waveform bars · 42×42 Cancel × · coral Done ✓)

struct VoiceCapsule: View {
    @EnvironmentObject var app: AppState

    var body: some View {
        VoiceCapsuleBody(voice: app.voice)
    }
}

private struct VoiceCapsuleBody: View {
    @ObservedObject var voice: SolarVoiceController
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal

    var body: some View {
        HStack(spacing: 10) {
            Button {
                SolarHaptic.tap()
                app.cancelVoiceInput()
            } label: {
                ZStack {
                    Circle().fill(pal.elevatedColor).frame(width: 42, height: 42)
                    SolarIcon(SolarIcons.close, size: 19, tint: pal.textColor)
                }
            }
            .buttonStyle(PressScaleButtonStyle(scale: 0.9))
            .accessibilityLabel("Cancel voice input")

            HStack(spacing: 10) {
                WaveformBars()
                Text(voice.partialText.isEmpty ? "Listening…" : voice.partialText)
                    .font(.system(size: voice.partialText.isEmpty ? 13.5 : 14.5, weight: voice.partialText.isEmpty ? .medium : .regular))
                    .foregroundStyle(voice.partialText.isEmpty ? pal.mutedColor : pal.textColor)
                    .lineLimit(2)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }

            Button {
                SolarHaptic.tap()
                app.finishVoiceInput()
            } label: {
                ZStack {
                    Circle().fill(pal.accentColor).frame(width: 42, height: 42)
                    SolarIcon(SolarIcons.check, size: 20, tint: pal.onAccentColor)
                }
            }
            .buttonStyle(PressScaleButtonStyle(scale: 0.9))
            .accessibilityLabel("Keep voice text")
        }
        .padding(8)
    }
}

struct WaveformBars: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 30.0)) { context in
            let t = context.date.timeIntervalSinceReferenceDate
            let phase = t.truncatingRemainder(dividingBy: 1.3) / 1.3
            let level = Double(app.voice.level)
            HStack(alignment: .center, spacing: 3) {
                ForEach(0..<7, id: \.self) { i in
                    let wave = (cos((phase + Double(i) * 0.145) * 2 * Double.pi) + 1) / 2
                    let centerWeight = 1 - abs(Double(i) - 3) * 0.11
                    let idle = 0.16 + 0.14 * wave
                    let active = (0.22 + 0.78 * level) * centerWeight * (0.55 + 0.45 * wave)
                    let frac = min(1, max(0.08, max(idle, active)))
                    Capsule()
                        .fill(pal.accentColor.opacity(0.42 + 0.58 * frac))
                        .frame(width: 4, height: 5 + 19 * frac)
                }
            }
            .frame(height: 24)
        }
    }
}

// MARK: - Composer `+` modal sheet (Take photo · Upload photo · Attach file)

final class PlusSheetBridge {
    static let shared = PlusSheetBridge()
    var onPickPhoto: (() -> Void)?
    var onAttachFile: (() -> Void)?
    var onCamera: (() -> Void)?
}

struct ComposerPlusSheet: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal

    var body: some View {
        if app.plusSheetOpen {
            SolarModalSheet(onDismiss: { app.plusSheetOpen = false }) {
                VStack(spacing: 8) {
                    plusRow(icon: SolarIcons.camera, title: "Take photo", subtitle: "Use the camera") {
                        app.plusSheetOpen = false
                        if PlusSheetBridge.shared.onCamera != nil && UIImagePickerController.isSourceTypeAvailable(.camera) {
                            PlusSheetBridge.shared.onCamera?()
                        } else {
                            PlusSheetBridge.shared.onPickPhoto?()
                        }
                    }
                    plusRow(icon: SolarIcons.gallery, title: "Upload photo", subtitle: "Choose from your library") {
                        app.plusSheetOpen = false
                        DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) { PlusSheetBridge.shared.onPickPhoto?() }
                    }
                    plusRow(icon: SolarIcons.paperclip, title: "Attach file", subtitle: "PDF, DOCX, XLSX, PPTX, ZIP, CSV, JSON, code") {
                        app.plusSheetOpen = false
                        DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) { PlusSheetBridge.shared.onAttachFile?() }
                    }
                }
            }
        }
    }

    private func plusRow(icon: String, title: String, subtitle: String, action: @escaping () -> Void) -> some View {
        Button {
            SolarHaptic.tap()
            action()
        } label: {
            HStack(spacing: 12) {
                SolarBadge(icon: icon, size: 40, iconSize: 20, tint: pal.accentColor, container: pal.accentSoftColor, radius: 13)
                VStack(alignment: .leading, spacing: 1) {
                    Text(title).font(.system(size: 14.5, weight: .semibold)).foregroundStyle(pal.textColor)
                    Text(subtitle).font(.system(size: 11.8)).foregroundStyle(pal.mutedColor)
                }
                Spacer()
                SolarIcon(SolarIcons.chevronDown, size: 14, tint: pal.mutedColor).rotationEffect(.degrees(-90))
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 8)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressScaleButtonStyle(scale: 0.98))
    }
}

// MARK: - Camera (UIImagePickerController)

struct CameraPicker: UIViewControllerRepresentable {
    let onPicked: (UIImage) -> Void
    let onCancel: () -> Void

    func makeUIViewController(context: Context) -> UIImagePickerController {
        let picker = UIImagePickerController()
        picker.sourceType = .camera
        picker.cameraCaptureMode = .photo
        picker.delegate = context.coordinator
        return picker
    }

    func updateUIViewController(_ uiViewController: UIImagePickerController, context: Context) {}

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    final class Coordinator: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate {
        let parent: CameraPicker
        init(_ parent: CameraPicker) { self.parent = parent }

        func imagePickerController(_ picker: UIImagePickerController, didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) {
            if let image = info[.originalImage] as? UIImage {
                parent.onPicked(image)
            } else {
                parent.onCancel()
            }
        }

        func imagePickerControllerDidCancel(_ picker: UIImagePickerController) {
            parent.onCancel()
        }
    }
}
