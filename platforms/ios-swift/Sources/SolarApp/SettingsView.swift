// Solar for iOS 1.0.0 — full-screen Settings (Solar Android 3.4.7 SettingsScreen): the
// Daily usage limit card first (used %, % left, resets every day at 4 AM, pill bar and
// expandable breakdown), grouped 22 pt cards (Connections & channels · App & security ·
// Data & support) and every sub-page: Connectors, Permissions, Notifications, Browser, Voice,
// Devices, Memory, App lock, Data controls, Archived chats, Storage & data, Help & support,
// Legal info and About Solar. English-only — ZERO language pickers anywhere.
import SwiftUI
import UIKit
import SolarCore

struct SettingsStackView: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal

    var body: some View {
        if let page = app.pageStack.last {
            ZStack {
                pal.bgColor.ignoresSafeArea()
                pageContent(page)
            }
            .transition(.move(edge: .trailing).combined(with: .opacity))
        }
    }

    @ViewBuilder
    private func pageContent(_ page: String) -> some View {
        switch page {
        case SolarPage.memory: MemoryPage()
        case SolarPage.notifications: NotificationsPage()
        case SolarPage.browserSettings: BrowserSettingsPage()
        case SolarPage.voice: VoicePage()
        case SolarPage.appLock: AppLockPage()
        case SolarPage.connectors: ConnectorsPage()
        case SolarPage.permissions: PermissionsPage()
        case SolarPage.devices: DevicesPage()
        case SolarPage.dataControls: DataControlsPage()
        case SolarPage.archivedChats: ArchivedChatsPage()
        case SolarPage.storageData: StorageDataPage()
        case SolarPage.helpSupport: HelpSupportPage()
        case SolarPage.legalInfo: LegalInfoPage()
        case SolarPage.aboutSolar: AboutSolarPage()
        default: SettingsHome()
        }
    }
}

// MARK: - Settings scaffold

struct SettingsScaffold<Content: View>: View {
    let title: String
    @ViewBuilder let content: () -> Content
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 12) {
                SolarCircleButton(icon: SolarIcons.arrowLeft, label: "Back", size: 42, iconSize: 19) {
                    app.backPage()
                }
                Text(title)
                    .font(.system(size: 19, weight: .bold))
                    .foregroundStyle(pal.textColor)
                Spacer()
            }
            .padding(.horizontal, 16)
            .padding(.top, 6)
            .padding(.bottom, 10)

            ScrollView(showsIndicators: false) {
                VStack(alignment: .leading, spacing: 18) {
                    content()
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 34)
            }
        }
    }
}

struct SettingsMenuRow: View {
    let icon: String
    let title: String
    var last: Bool = false
    let action: () -> Void
    @Environment(\.solarPalette) private var pal

    var body: some View {
        VStack(spacing: 0) {
            Button {
                SolarHaptic.tap()
                action()
            } label: {
                HStack(spacing: 14) {
                    SolarIcon(icon, size: 23, tint: pal.textColor)
                    Text(title)
                        .font(.system(size: 15, weight: .medium))
                        .foregroundStyle(pal.textColor)
                    Spacer()
                    SolarIcon(SolarIcons.arrowLeft, size: 16, tint: pal.mutedColor)
                        .rotationEffect(.degrees(180))
                }
                .padding(.horizontal, 18)
                .padding(.vertical, 16)
                .contentShape(Rectangle())
            }
            .buttonStyle(PressScaleButtonStyle(scale: 0.985))
            if !last {
                Rectangle()
                    .fill(pal.borderColor)
                    .frame(height: 1)
                    .padding(.horizontal, 16)
            }
        }
    }
}

struct SettingsToggleRow: View {
    let title: String
    let subtitle: String
    let isOn: Bool
    let onChange: (Bool) -> Void
    @Environment(\.solarPalette) private var pal

    var body: some View {
        HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(.system(size: 14.5, weight: .medium))
                    .foregroundStyle(pal.textColor)
                if !subtitle.isEmpty {
                    Text(subtitle)
                        .font(.system(size: 11.8))
                        .foregroundStyle(pal.mutedColor)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            Spacer(minLength: 8)
            SolarPillSwitch(isOn: isOn, onChange: onChange)
        }
        .padding(.horizontal, 18)
        .padding(.vertical, 12)
    }
}

// MARK: - Settings home

struct SettingsHome: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal

    var body: some View {
        SettingsScaffold(title: "Settings") {
            DailyUsageCardView()
                .onTapGesture { app.refreshQuota() }

            SettingsGroupCard(title: "Connections & channels") {
                SettingsMenuRow(icon: SolarIcons.plug, title: "Connectors") { app.openPage(SolarPage.connectors) }
                SettingsMenuRow(icon: SolarIcons.hand, title: "Permissions") { app.openPage(SolarPage.permissions) }
                SettingsMenuRow(icon: SolarIcons.bell, title: "Notifications") { app.openPage(SolarPage.notifications) }
                SettingsMenuRow(icon: SolarIcons.globe, title: "Browser") { app.openPage(SolarPage.browserSettings) }
                SettingsMenuRow(icon: SolarIcons.volumeLoud, title: "Voice") { app.openPage(SolarPage.voice) }
                SettingsMenuRow(icon: SolarIcons.devices, title: "Devices", last: true) { app.openPage(SolarPage.devices) }
            }

            SettingsGroupCard(title: "App & security") {
                SettingsMenuRow(icon: SolarIcons.notes, title: "Memory") { app.openPage(SolarPage.memory) }
                SettingsMenuRow(icon: SolarIcons.lockPassword, title: "App lock", last: true) { app.openPage(SolarPage.appLock) }
            }

            SettingsGroupCard(title: "Data & support") {
                SettingsMenuRow(icon: SolarIcons.lock, title: "Data controls") { app.openPage(SolarPage.dataControls) }
                SettingsMenuRow(icon: SolarIcons.archive, title: "Archived chats") { app.openPage(SolarPage.archivedChats) }
                SettingsMenuRow(icon: SolarIcons.database, title: "Storage & data") { app.openPage(SolarPage.storageData) }
                SettingsMenuRow(icon: SolarIcons.help, title: "Help & support") { app.openPage(SolarPage.helpSupport) }
                SettingsMenuRow(icon: SolarIcons.shield, title: "Legal info") { app.openPage(SolarPage.legalInfo) }
                SettingsMenuRow(icon: SolarIcons.info, title: "About Solar", last: true) { app.openPage(SolarPage.aboutSolar) }
            }
        }
        .onAppear { app.refreshQuota() }
    }
}

// MARK: - Daily usage limit card

struct DailyUsageCardView: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal
    @State private var expanded = false

    var body: some View {
        let usage = app.quotaUsage
        let fraction = min(1, max(0, Double(usage.usedPercent) / 100.0))
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text(DailyQuota.title)
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(pal.usageTitleColor)
                Spacer()
                Text(usage.usedLabel)
                    .font(.system(size: 13))
                    .foregroundStyle(pal.usageUsedColor)
            }
            Spacer().frame(height: 6)
            HStack {
                Text(usage.leftLabel)
                    .font(.system(size: 12.5))
                    .foregroundStyle(pal.usageUsedColor)
                Spacer()
                Text(usage.resetLabel)
                    .font(.system(size: 12.5))
                    .foregroundStyle(pal.usageResetColor)
            }
            Spacer().frame(height: 14)
            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Capsule().fill(pal.usageTrackColor)
                    Capsule().fill(pal.usageFillColor).frame(width: max(8, geo.size.width * fraction))
                }
            }
            .frame(height: 8)
            .animation(.spring(response: 0.5, dampingFraction: 0.85), value: fraction)

            if expanded {
                Spacer().frame(height: 14)
                VStack(alignment: .leading, spacing: 7) {
                    Text(usage.detailLabel)
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(pal.textColor)
                    ForEach(DailyQuota.breakdownRows(app.usage, now: Date())) { row in
                        HStack {
                            Text(row.label).font(.system(size: 12)).foregroundStyle(pal.mutedColor)
                            Spacer()
                            Text("\(row.units)").font(.system(size: 12, weight: .medium)).foregroundStyle(pal.textColor)
                        }
                    }
                    HStack {
                        Text(usage.countdownLabel).font(.system(size: 12)).foregroundStyle(pal.mutedColor)
                        Spacer()
                        Text(DailyQuota.capacityLabel).font(.system(size: 12)).foregroundStyle(pal.mutedColor)
                    }
                }
                .transition(.opacity)
            }
        }
        .padding(.horizontal, 18)
        .padding(.vertical, 16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(pal.elevatedColor, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
        .contentShape(Rectangle())
        .onTapGesture {
            withAnimation(.easeInOut(duration: 0.22)) { expanded.toggle() }
        }
    }
}

// MARK: - Memory page

struct MemoryPage: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal
    @State private var newMemory = ""
    @State private var confirmClear = false

    var body: some View {
        SettingsScaffold(title: "Memory") {
            Text("Solar remembers details you ask it to keep — on this device only. Say \"remember that…\" in chat or add one below. Memories are never used in Anonymous mode.")
                .font(.system(size: 12.5))
                .foregroundStyle(pal.mutedColor)
                .lineSpacing(2)

            HStack(spacing: 8) {
                TextField("Add a memory…", text: $newMemory)
                    .font(.system(size: 14))
                    .foregroundStyle(pal.textColor)
                    .tint(pal.accentColor)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 10)
                    .background(pal.elevatedColor, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                Button {
                    let t = newMemory.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard !t.isEmpty else { return }
                    app.addMemory(t)
                    newMemory = ""
                    SolarHaptic.success()
                } label: {
                    SolarIcon(SolarIcons.plus, size: 20, tint: pal.onAccentColor)
                        .frame(width: 42, height: 42)
                        .background(pal.accentColor, in: Circle())
                }
                .buttonStyle(PressScaleButtonStyle(scale: 0.92))
            }

            if app.memories.isEmpty {
                VStack(spacing: 10) {
                    Image("PoseThink")
                        .resizable()
                        .scaledToFit()
                        .frame(width: 110, height: 110)
                    Text("Nothing remembered yet.")
                        .font(.system(size: 13.5))
                        .foregroundStyle(pal.mutedColor)
                }
                .frame(maxWidth: .infinity)
                .padding(.top, 20)
            } else {
                SettingsGroupCard(title: "\(app.memories.count) remembered") {
                    ForEach(app.memories.reversed()) { item in
                        HStack(alignment: .top, spacing: 10) {
                            SolarIcon(item.kind == "summary" ? SolarIcons.chat : SolarIcons.notes, size: 16, tint: pal.accentColor)
                                .padding(.top, 2)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(item.text)
                                    .font(.system(size: 13.5))
                                    .foregroundStyle(pal.textColor)
                                Text(item.kind == "summary" ? "Chat summary" : "Remembered fact")
                                    .font(.system(size: 10.8))
                                    .foregroundStyle(pal.mutedColor)
                            }
                            Spacer(minLength: 0)
                            Button {
                                app.removeMemory(item.id)
                                SolarHaptic.tap()
                            } label: {
                                SolarIcon(SolarIcons.trash, size: 15, tint: pal.mutedColor).frame(width: 30, height: 30)
                            }
                            .buttonStyle(.plain)
                        }
                        .padding(.horizontal, 14)
                        .padding(.vertical, 10)
                    }
                }
                Button {
                    confirmClear = true
                } label: {
                    Text("Clear all memories")
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(pal.dangerColor)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 13)
                        .background(pal.elevatedColor, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                }
                .buttonStyle(PressScaleButtonStyle(scale: 0.97))
            }
        }
        .alert("Clear all memories?", isPresented: $confirmClear) {
            Button("Cancel", role: .cancel) {}
            Button("Clear all", role: .destructive) { app.clearMemories() }
        } message: {
            Text("All \(app.memories.count) memories will be deleted from this device.")
        }
    }
}

// MARK: - Notifications / Browser / Voice / App lock pages

struct NotificationsPage: View {
    @EnvironmentObject var app: AppState
    var body: some View {
        SettingsScaffold(title: "Notifications") {
            SettingsGroupCard(title: "Notifications") {
                SettingsToggleRow(title: "Notifications", subtitle: "Allow reply alerts", isOn: app.settings.notificationsEnabled) { v in
                    app.updateSettings { $0.notificationsEnabled = v }
                }
                SettingsToggleRow(title: "Reply alerts", subtitle: "Notify when a reply finishes while you're away", isOn: app.settings.replyAlerts) { v in
                    app.updateSettings { $0.replyAlerts = v }
                }
            }
            SettingsGroupCard(title: "Reading") {
                SettingsToggleRow(title: "Auto-speak replies", subtitle: "Read new AI replies aloud in English", isOn: app.settings.autoSpeak) { v in
                    app.updateSettings { $0.autoSpeak = v }
                }
                SettingsToggleRow(title: "Task sounds", subtitle: "Soft sound cues for buttons and tasks. Off by default.", isOn: app.settings.taskSounds) { v in
                    app.updateSettings { $0.taskSounds = v }
                }
            }
        }
    }
}

struct BrowserSettingsPage: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal
    var body: some View {
        SettingsScaffold(title: "Browser") {
            SettingsGroupCard(title: "In-App Browser") {
                SettingsToggleRow(title: "Live web search", subtitle: "Search the web and read pages for fresh, factual answers", isOn: app.settings.webSearch) { v in
                    app.updateSettings { $0.webSearch = v }
                }
                SettingsToggleRow(title: "Weather Card", subtitle: "Show the live Weather Card for weather questions", isOn: app.settings.weatherCard) { v in
                    app.updateSettings { $0.weatherCard = v }
                }
            }
            Text("Links open inside Solar's own In-App Browser (WKWebView) with an always-visible top bar and a clean close — never leaving the app.")
                .font(.system(size: 12))
                .foregroundStyle(pal.mutedColor)
                .lineSpacing(2)
        }
    }
}

struct VoicePage: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal
    var body: some View {
        SettingsScaffold(title: "Voice") {
            SettingsGroupCard(title: "Speech input") {
                SettingsToggleRow(title: "Voice input", subtitle: "Speak to type — English (en-US) voice recognition", isOn: app.settings.voiceInput) { v in
                    app.updateSettings { $0.voiceInput = v }
                }
                SettingsToggleRow(title: "Send automatically", subtitle: "Send the message as soon as you tap Done", isOn: app.settings.voiceAutoSend) { v in
                    app.updateSettings { $0.voiceAutoSend = v }
                }
            }
            SettingsGroupCard(title: "Read aloud") {
                SettingsToggleRow(title: "Read replies aloud", subtitle: "Use the English en-US voice", isOn: app.settings.autoSpeak) { v in
                    app.updateSettings { $0.autoSpeak = v }
                }
            }
            Text("Voice input uses Apple's on-device speech recognition (SFSpeechRecognizer, en-US) and your microphone is only active while the Listening capsule is open. Read aloud uses AVSpeechSynthesizer with the en-US voice.")
                .font(.system(size: 12))
                .foregroundStyle(pal.mutedColor)
                .lineSpacing(2)
        }
    }
}

struct AppLockPage: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal
    @State private var pin = ""
    @State private var confirmPin = ""
    @State private var currentPin = ""
    @State private var message = ""

    private var lockOn: Bool { app.settings.appLockEnabled && !app.settings.pinHash.isEmpty }

    var body: some View {
        SettingsScaffold(title: "App lock") {
            if lockOn {
                SettingsGroupCard(title: "App lock is on") {
                    HStack(spacing: 10) {
                        SolarIcon(SolarIcons.lockPassword, size: 20, tint: pal.accentColor)
                        Text("Solar asks for your 4-digit PIN every time it opens.")
                            .font(.system(size: 13.5))
                            .foregroundStyle(pal.textColor)
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 14)
                }
                SettingsGroupCard(title: "Turn off or change") {
                    VStack(alignment: .leading, spacing: 10) {
                        pinField("Current PIN", text: $currentPin)
                        pinField("New PIN (4 digits)", text: $pin)
                        pinField("Confirm new PIN", text: $confirmPin)
                        Button {
                            guard app.disableAppLock(pin: currentPin) else { message = "Current PIN is incorrect."; return }
                            currentPin = ""; pin = ""; confirmPin = ""
                            message = "App lock turned off."
                        } label: {
                            Text("Turn off App lock")
                                .font(.system(size: 14, weight: .semibold))
                                .foregroundStyle(pal.dangerColor)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .background(pal.tertiaryColor, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                        }
                        .buttonStyle(PressScaleButtonStyle(scale: 0.97))
                        Button {
                            guard app.unlock(pin: currentPin) else { message = "Current PIN is incorrect."; return }
                            message = setNewPin() ? "PIN updated." : "Enter a 4-digit PIN twice to change it."
                        } label: {
                            Text("Change PIN")
                                .font(.system(size: 14, weight: .semibold))
                                .foregroundStyle(pal.onAccentColor)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .background(pal.accentColor, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                        }
                        .buttonStyle(PressScaleButtonStyle(scale: 0.97))
                    }
                    .padding(14)
                }
            } else {
                SettingsGroupCard(title: "Set a 4-digit PIN") {
                    VStack(alignment: .leading, spacing: 10) {
                        pinField("PIN (4 digits)", text: $pin)
                        pinField("Confirm PIN", text: $confirmPin)
                        Button {
                            message = setNewPin() ? "App lock is now on." : "Enter the same 4-digit PIN twice."
                        } label: {
                            Text("Turn on App lock")
                                .font(.system(size: 14, weight: .semibold))
                                .foregroundStyle(pal.onAccentColor)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .background(pal.accentColor, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                        }
                        .buttonStyle(PressScaleButtonStyle(scale: 0.97))
                    }
                    .padding(14)
                }
                Text("The PIN is stored on this device as a salted SHA-256 hash — it never leaves your iPhone.")
                    .font(.system(size: 12))
                    .foregroundStyle(pal.mutedColor)
            }
            if !message.isEmpty {
                Text(message)
                    .font(.system(size: 12.5, weight: .medium))
                    .foregroundStyle(pal.mutedColor)
            }
        }
    }

    private func setNewPin() -> Bool {
        let p = pin.filter { $0.isNumber }
        guard p.count == 4, p == confirmPin.filter({ $0.isNumber }) else { return false }
        let ok = app.setPin(p)
        if ok { pin = ""; confirmPin = "" }
        return ok
    }

    private func pinField(_ label: String, text: Binding<String>) -> some View {
        SecureField(label, text: Binding(get: { text.wrappedValue }, set: { newValue in
            text.wrappedValue = String(newValue.filter { $0.isNumber }.prefix(4))
        }))
        .keyboardType(.numberPad)
        .font(.system(size: 16))
        .foregroundStyle(pal.textColor)
        .tint(pal.accentColor)
        .padding(.horizontal, 12)
        .padding(.vertical, 11)
        .background(pal.tertiaryColor, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }
}

// MARK: - Connectors / Permissions / Devices

struct ConnectorsPage: View {
    @EnvironmentObject var app: AppState
    var body: some View {
        SettingsScaffold(title: "Connectors") {
            SettingsGroupCard(title: "Intelligence") {
                SettingsToggleRow(title: "Live web search", subtitle: "Bing/Google News, BBC, Wikipedia EN/FA/AR, Wikidata, HN, Stack Exchange, GitHub, arXiv, PubMed, Spaceflight News, DuckDuckGo", isOn: app.settings.webSearch) { v in app.updateSettings { $0.webSearch = v } }
                SettingsToggleRow(title: "Weather Card", subtitle: "Live conditions, 24-hour strip, 7-day forecast and air quality", isOn: app.settings.weatherCard) { v in app.updateSettings { $0.weatherCard = v } }
                SettingsToggleRow(title: "On-device memory", subtitle: "Remember facts you ask Solar to keep", isOn: app.settings.memoryEnabled) { v in app.updateSettings { $0.memoryEnabled = v } }
            }
            SettingsGroupCard(title: "Chat") {
                SettingsToggleRow(title: "Save history", subtitle: "Store chats on this device (off starts temporary chats)", isOn: app.settings.saveHistory) { v in app.updateSettings { $0.saveHistory = v } }
                SettingsToggleRow(title: "Auto-scroll", subtitle: "Follow new messages while streaming", isOn: app.settings.autoScroll) { v in app.updateSettings { $0.autoScroll = v } }
                SettingsToggleRow(title: "Timestamps", subtitle: "Show message times", isOn: app.settings.timestamps) { v in app.updateSettings { $0.timestamps = v } }
                SettingsToggleRow(title: "Enter to send", subtitle: "Return sends your message", isOn: app.settings.enterToSend) { v in app.updateSettings { $0.enterToSend = v } }
                SettingsToggleRow(title: "Collapse long code blocks", subtitle: "Start code blocks with more than 14 lines collapsed", isOn: app.settings.collapseCode) { v in app.updateSettings { $0.collapseCode = v } }
            }
            SettingsGroupCard(title: "Input & output") {
                SettingsToggleRow(title: "Voice input", subtitle: "English (en-US) speech recognition", isOn: app.settings.voiceInput) { v in app.updateSettings { $0.voiceInput = v } }
                SettingsToggleRow(title: "Auto-send voice", subtitle: "Send after tapping Done", isOn: app.settings.voiceAutoSend) { v in app.updateSettings { $0.voiceAutoSend = v } }
                SettingsToggleRow(title: "Read replies aloud", subtitle: "English en-US voice", isOn: app.settings.autoSpeak) { v in app.updateSettings { $0.autoSpeak = v } }
                SettingsToggleRow(title: "Task sounds", subtitle: "Soft cues for buttons and tasks — off by default", isOn: app.settings.taskSounds) { v in app.updateSettings { $0.taskSounds = v } }
            }
            SettingsGroupCard(title: "Privacy") {
                SettingsToggleRow(title: "Reply notifications", subtitle: "Allow reply alerts", isOn: app.settings.notificationsEnabled) { v in app.updateSettings { $0.notificationsEnabled = v } }
                SettingsToggleRow(title: "Reply alerts", subtitle: "Notify when a reply finishes", isOn: app.settings.replyAlerts) { v in app.updateSettings { $0.replyAlerts = v } }
            }
        }
    }
}

struct PermissionsPage: View {
    @Environment(\.solarPalette) private var pal
    var body: some View {
        SettingsScaffold(title: "Permissions") {
            SettingsGroupCard(title: "Requested only when you use a feature") {
                permRow(SolarIcons.microphone, "Microphone", "Voice input (Listening capsule)")
                permRow(SolarIcons.soundwave, "Speech Recognition", "On-device speech-to-text (en-US)")
                permRow(SolarIcons.gallery, "Photos", "Upload a photo to chat")
                permRow(SolarIcons.camera, "Camera", "Take a photo inside Solar")
                permRow(SolarIcons.folder, "Files", "Attach a PDF, document or data file")
                permRow(SolarIcons.bell, "Notifications", "Optional reply alerts", last: true)
            }
            Text("Solar asks for each permission at the moment you use that feature — never on launch.")
                .font(.system(size: 12))
                .foregroundStyle(pal.mutedColor)
        }
    }

    private func permRow(_ icon: String, _ title: String, _ subtitle: String, last: Bool = false) -> some View {
        VStack(spacing: 0) {
            HStack(spacing: 12) {
                SolarIcon(icon, size: 19, tint: pal.textColor)
                VStack(alignment: .leading, spacing: 1) {
                    Text(title).font(.system(size: 14, weight: .medium)).foregroundStyle(pal.textColor)
                    Text(subtitle).font(.system(size: 11.8)).foregroundStyle(pal.mutedColor)
                }
                Spacer()
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            if !last { Rectangle().fill(pal.borderColor).frame(height: 1).padding(.horizontal, 16) }
        }
    }
}

struct DevicesPage: View {
    @Environment(\.solarPalette) private var pal
    @State private var deviceName = UIDevice.current.name
    var body: some View {
        SettingsScaffold(title: "Devices") {
            SettingsGroupCard(title: "This device") {
                HStack(spacing: 12) {
                    SolarIcon(SolarIcons.phone, size: 20, tint: pal.accentColor)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(deviceName).font(.system(size: 14.5, weight: .semibold)).foregroundStyle(pal.textColor)
                        Text("\(UIDevice.current.model) · iOS \(UIDevice.current.systemVersion)")
                            .font(.system(size: 12)).foregroundStyle(pal.mutedColor)
                    }
                    Spacer()
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 14)
            }
            Text("Chats, tasks, ideas and memories stay on this iPhone. Android device actions (calls, SMS, alarms) are only available in the Android app.")
                .font(.system(size: 12))
                .foregroundStyle(pal.mutedColor)
                .lineSpacing(2)
        }
    }
}

// MARK: - Data controls / Archived / Storage / Help / Legal / About

struct DataControlsPage: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal
    @State private var confirmClear = false
    @State private var confirmReset = false

    var body: some View {
        SettingsScaffold(title: "Data controls") {
            SettingsGroupCard(title: "Export") {
                if let backup = app.store.backupJSON() {
                    ShareLink(item: backup, subject: Text("Solar backup"), message: Text("Solar backup (settings, chats, tasks, ideas, memories — PIN excluded)")) {
                        dataRow(icon: SolarIcons.download, title: "Export Backup (.json)", subtitle: "Chats, tasks, ideas, memories and settings — PIN excluded")
                    }
                }
                ShareLink(item: app.store.allChatsMarkdown()) {
                    dataRow(icon: SolarIcons.document, title: "Export All Chats (.md)", subtitle: "Every conversation as Markdown")
                }
                ShareLink(item: app.store.chatsCSV()) {
                    dataRow(icon: SolarIcons.chart, title: "Export Chats (.csv)", subtitle: "Spreadsheet-friendly chat export")
                }
                if let settingsJSON = app.store.settingsJSON() {
                    ShareLink(item: settingsJSON) {
                        dataRow(icon: SolarIcons.settings, title: "Export Settings (.json)", subtitle: "Preferences only — PIN excluded", last: true)
                    }
                }
            }
            SettingsGroupCard(title: "Danger zone") {
                Button {
                    confirmClear = true
                } label: {
                    dataRow(icon: SolarIcons.trash, title: "Clear All Chats", subtitle: "Delete all conversations from this device", danger: true)
                }
                .buttonStyle(.plain)
                Button {
                    confirmReset = true
                } label: {
                    dataRow(icon: SolarIcons.refresh, title: "Reset Settings", subtitle: "Restore all settings to defaults", danger: true, last: true)
                }
                .buttonStyle(.plain)
            }
            Text("Everything stays on this device: chats, tasks, ideas and memories are stored in a private app folder, and the App Lock PIN is a salted SHA-256 hash that is excluded from every backup and export.")
                .font(.system(size: 12))
                .foregroundStyle(pal.mutedColor)
                .lineSpacing(2)
        }
        .alert("Clear all chats?", isPresented: $confirmClear) {
            Button("Cancel", role: .cancel) {}
            Button("Clear all", role: .destructive) { app.clearAllChats() }
        } message: {
            Text("All \(app.conversations.count) conversations will be deleted from this device.")
        }
        .alert("Reset settings?", isPresented: $confirmReset) {
            Button("Cancel", role: .cancel) {}
            Button("Reset", role: .destructive) { app.resetSettings() }
        } message: {
            Text("All preferences return to their defaults. Chats and memories are kept.")
        }
    }

    private func dataRow(icon: String, title: String, subtitle: String, danger: Bool = false, last: Bool = false) -> some View {
        VStack(spacing: 0) {
            HStack(spacing: 12) {
                SolarBadge(icon: icon, size: 30, iconSize: 15, tint: danger ? pal.dangerColor : pal.accentColor,
                           container: danger ? pal.dangerSoftColor : pal.accentSoftColor, radius: 9)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.system(size: 13.5, weight: .semibold)).foregroundStyle(danger ? pal.dangerColor : pal.textColor)
                    Text(subtitle).font(.system(size: 11)).foregroundStyle(pal.mutedColor)
                }
                Spacer()
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 10)
            .contentShape(Rectangle())
            if !last { Rectangle().fill(pal.borderColor).frame(height: 1).padding(.horizontal, 14) }
        }
    }
}

struct ArchivedChatsPage: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal

    var body: some View {
        let archived = app.conversations.filter { $0.isArchived }
        SettingsScaffold(title: "Archived chats") {
            if archived.isEmpty {
                Text("No archived chats.")
                    .font(.system(size: 13.5))
                    .foregroundStyle(pal.mutedColor)
                    .padding(.top, 12)
            } else {
                SettingsGroupCard(title: "\(archived.count) archived") {
                    ForEach(archived) { conv in
                        HStack(spacing: 10) {
                            SolarIcon(SolarIcons.archive, size: 17, tint: pal.mutedColor)
                            Text(conv.title)
                                .font(.system(size: 14, weight: .medium))
                                .foregroundStyle(pal.textColor)
                                .lineLimit(1)
                            Spacer()
                            Button {
                                app.toggleArchiveConversation(conv.id)
                            } label: {
                                Text("Unarchive")
                                    .font(.system(size: 12, weight: .semibold))
                                    .foregroundStyle(pal.accentColor)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 5)
                                    .background(pal.accentSoftColor, in: Capsule())
                            }
                            .buttonStyle(.plain)
                        }
                        .padding(.horizontal, 14)
                        .padding(.vertical, 11)
                    }
                }
            }
        }
    }
}

struct StorageDataPage: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal
    @State private var cleared = false

    private var messageCount: Int {
        app.conversations.reduce(0) { $0 + $1.messages.count }
    }

    private var cacheSize: String {
        let dir = app.store.cacheDir
        let files = (try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: [.fileSizeKey])) ?? []
        let total = files.reduce(0) { sum, url in sum + ((try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0) }
        return ByteCountFormatter.string(fromByteCount: Int64(total), countStyle: .file)
    }

    var body: some View {
        SettingsScaffold(title: "Storage & data") {
            SettingsGroupCard(title: "On this device") {
                statRow("Conversations", "\(app.conversations.count)")
                statRow("Messages", "\(messageCount)")
                statRow("Tasks", "\(app.tasks.count)")
                statRow("Memories", "\(app.memories.count)")
                statRow("News cache", cleared ? "0 KB" : cacheSize)
                statRow("Data folder", app.store.directory.path, last: true)
            }
            Button {
                let dir = app.store.cacheDir
                try? FileManager.default.removeItem(at: dir)
                try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
                cleared = true
                SolarHaptic.success()
                app.showNotice("News cache cleared")
            } label: {
                Text("Clear news cache")
                    .font(.system(size: 13.5, weight: .semibold))
                    .foregroundStyle(pal.textColor)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 13)
                    .background(pal.elevatedColor, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            }
            .buttonStyle(PressScaleButtonStyle(scale: 0.97))
        }
    }

    private func statRow(_ label: String, _ value: String, last: Bool = false) -> some View {
        VStack(spacing: 0) {
            HStack {
                Text(label).font(.system(size: 13.5)).foregroundStyle(pal.textColor)
                Spacer()
                Text(value).font(.system(size: 13)).foregroundStyle(pal.mutedColor).lineLimit(1).truncationMode(.middle)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            if !last { Rectangle().fill(pal.borderColor).frame(height: 1).padding(.horizontal, 16) }
        }
    }
}

struct HelpSupportPage: View {
    @Environment(\.solarPalette) private var pal
    var body: some View {
        SettingsScaffold(title: "Help & support") {
            SettingsGroupCard(title: "Tips") {
                helpRow(SolarIcons.magnifier, "Ask anything", "Solar answers in clear English and uses live web sources when a question needs fresh facts.")
                helpRow(SolarIcons.globe, "Paste a link", "Paste up to 6 links and Solar reads each page before answering.")
                helpRow(SolarIcons.notes, "Remember", "Say \"remember that I prefer…\" and Solar keeps it in on-device Memory.")
                helpRow(SolarIcons.volumeLoud, "Read aloud", "Tap the speaker under any reply to hear it in English.", last: true)
            }
            Text("Solar 1.0.0 for iOS — a native Swift 6 + SwiftUI app. Free, keyless and private: no account and no cloud sync.")
                .font(.system(size: 12))
                .foregroundStyle(pal.mutedColor)
                .lineSpacing(2)
        }
    }

    private func helpRow(_ icon: String, _ title: String, _ body: String, last: Bool = false) -> some View {
        VStack(spacing: 0) {
            HStack(alignment: .top, spacing: 12) {
                SolarIcon(icon, size: 19, tint: pal.accentColor).padding(.top, 1)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.system(size: 14, weight: .semibold)).foregroundStyle(pal.textColor)
                    Text(body).font(.system(size: 12)).foregroundStyle(pal.mutedColor).lineSpacing(2)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            if !last { Rectangle().fill(pal.borderColor).frame(height: 1).padding(.horizontal, 16) }
        }
    }
}

struct LegalInfoPage: View {
    @Environment(\.solarPalette) private var pal
    var body: some View {
        SettingsScaffold(title: "Legal info") {
            SettingsGroupCard(title: "Privacy") {
                Text("Solar stores chats, tasks, ideas, memories and settings only on this device. Nothing is uploaded to a Solar server, there is no account and no cloud sync. Questions you send are processed by Solar's free AI routes to generate a reply; web searches go to the public sources you see in the Sources card.")
                    .font(.system(size: 12.5))
                    .foregroundStyle(pal.mutedColor)
                    .lineSpacing(3)
                    .padding(16)
            }
            SettingsGroupCard(title: "About") {
                Text("Solar is a free AI workspace. Free tiers are rate-limited and may change without notice. The interface works offline; AI replies and web search need internet. Solar icon pack by 480 Design (via Iconify). © 2026 Ranfeld R&D Group.")
                    .font(.system(size: 12.5))
                    .foregroundStyle(pal.mutedColor)
                    .lineSpacing(3)
                    .padding(16)
            }
        }
    }
}

struct AboutSolarPage: View {
    @Environment(\.solarPalette) private var pal
    var body: some View {
        SettingsScaffold(title: "About Solar") {
            SettingsGroupCard(title: "Version") {
                VStack(alignment: .leading, spacing: 6) {
                    Text("Solar 1.0.0 · Swift 6 + SwiftUI · Solar icons")
                        .font(.system(size: 13.5, weight: .semibold))
                        .foregroundStyle(pal.textColor)
                    Text("Solar is a free AI workspace with no API keys and no cloud sync. Chats, tasks, ideas and memories are stored only on this device. Answers stream with automatic failover between live routes. The interface is English-only and works offline; AI replies and web search need internet.")
                        .font(.system(size: 12))
                        .foregroundStyle(pal.mutedColor)
                        .lineSpacing(3)
                    Text("Native SwiftUI with the 4-tab bottom bar (Chat · News · Ideas · Tasks), floating detached 34 pt modal cards, 64×28 pill switches, a live 13-route AI cascade, parallel live search with a Sources sheet, the inline interactive Weather Card, the Daily News feed (525 published feeds · 79 editions), on-device OCR + file intelligence, on-device Memory, App lock, the Daily usage limit (1,000 units, resets 4 AM), WidgetKit QuickBar + Usage widgets and an In-App Browser — matching Solar Android 3.4.7.")
                        .font(.system(size: 11.5))
                        .foregroundStyle(pal.mutedColor)
                        .lineSpacing(3)
                }
                .padding(16)
            }
        }
    }
}
