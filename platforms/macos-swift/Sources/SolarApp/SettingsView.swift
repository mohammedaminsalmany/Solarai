// Solar for macOS 6.0.0 — SettingsView: stationary vertical left list (General, Appearance,
// Voice & Audio, Chat History, Memory, Connectors, Agent, Browser, Device, About Solar) with exact
// 64 × 28 #0061D2 switches and Liquid Glass toggles.
import SwiftUI
import AppKit
import UniformTypeIdentifiers

enum SettingsSection: String, CaseIterable, Identifiable {
    case general = "General"
    case appearance = "Appearance"
    case voice = "Voice & Audio"
    case history = "Chat History"
    case memory = "Memory"
    case connectors = "Connectors"
    case agent = "Agent"
    case browser = "Browser"
    case device = "Device"
    case about = "About Solar"

    var id: String { rawValue }

    var icon: String {
        switch self {
        case .general: return "gearshape.fill"
        case .appearance: return "paintbrush.fill"
        case .voice: return "speaker.wave.2.fill"
        case .history: return "clock.arrow.circlepath"
        case .memory: return "brain.head.profile"
        case .connectors: return "puzzlepiece.extension.fill"
        case .agent: return "bolt.fill"
        case .browser: return "safari.fill"
        case .device: return "laptopcomputer"
        case .about: return "info.circle.fill"
        }
    }
}

struct SettingsView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    @State private var section: SettingsSection = .general

    var body: some View {
        HStack(spacing: 0) {
            sidebar
            Rectangle().fill(theme.line).frame(width: 1)
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text(section.rawValue)
                        .font(.system(size: 24, weight: .heavy, design: .rounded))
                        .foregroundStyle(theme.text)
                    sectionContent
                }
                .padding(.horizontal, 26)
                .padding(.top, 54)
                .padding(.bottom, 36)
                .frame(maxWidth: 720, alignment: .leading)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .solarScrollEdgeFog()
        }
        .background(theme.bg)
        .frame(minWidth: 760, minHeight: 520)
    }

    private var sidebar: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("Settings")
                .font(.system(size: 18, weight: .heavy, design: .rounded))
                .foregroundStyle(theme.text)
                .padding(.horizontal, 12)
                .padding(.top, 16)
                .padding(.bottom, 8)
            ScrollView {
                VStack(spacing: 2) {
                    ForEach(SettingsSection.allCases) { s in
                        Button {
                            section = s
                        } label: {
                            HStack(spacing: 10) {
                                Image(systemName: s.icon)
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundStyle(section == s ? theme.coral : theme.sub)
                                    .frame(width: 20)
                                Text(s.rawValue)
                                    .font(.system(size: 13, weight: section == s ? .bold : .regular))
                                    .foregroundStyle(section == s ? theme.text : theme.sub)
                                Spacer()
                            }
                            .padding(.horizontal, 10)
                            .padding(.vertical, 8)
                            .background(section == s ? theme.fill : Color.clear, in: RoundedRectangle(cornerRadius: 9, style: .continuous))
                            .contentShape(RoundedRectangle(cornerRadius: 9))
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 8)
                .padding(.bottom, 16)
            }
        }
        .frame(width: 200)
        .background(theme.sidebar)
    }

    @ViewBuilder
    private var sectionContent: some View {
        switch section {
        case .general: GeneralSection()
        case .appearance: AppearanceSection()
        case .voice: VoiceSection()
        case .history: HistorySettingsSection()
        case .memory: MemorySection()
        case .connectors: ConnectorsSection()
        case .agent: AgentSection()
        case .browser: BrowserSection()
        case .device: DeviceSection()
        case .about: AboutSection()
        }
    }
}

// MARK: - Shared settings chrome

struct SettingsCard<Content: View>: View {
    @Environment(\.solar) private var theme
    let title: String
    var subtitle: String? = nil
    @ViewBuilder var content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(title).font(.system(size: 15, weight: .bold)).foregroundStyle(theme.text)
            if let subtitle = subtitle {
                Text(subtitle).font(.system(size: 12)).foregroundStyle(theme.sub)
            }
            VStack(spacing: 0) {
                content()
            }
            .background(theme.surface, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
        }
    }
}

struct SettingsRow<Trailing: View>: View {
    @Environment(\.solar) private var theme
    let title: String
    let detail: String
    @ViewBuilder var trailing: () -> Trailing

    var body: some View {
        HStack(alignment: .center, spacing: 14) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.system(size: 13.5, weight: .semibold)).foregroundStyle(theme.text)
                if !detail.isEmpty {
                    Text(detail).font(.system(size: 11.5)).foregroundStyle(theme.sub).fixedSize(horizontal: false, vertical: true)
                }
            }
            Spacer(minLength: 10)
            trailing()
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 11)
        .overlay(alignment: .bottom) {
            Rectangle().fill(theme.line.opacity(0.6)).frame(height: 0.5).padding(.horizontal, 14)
        }
    }
}

struct SolarSegmented: View {
    @Environment(\.solar) private var theme
    let options: [String]
    let selection: String
    let onPick: (String) -> Void

    var body: some View {
        HStack(spacing: 3) {
            ForEach(options, id: \.self) { opt in
                Button {
                    onPick(opt)
                } label: {
                    Text(opt)
                        .font(.system(size: 12, weight: selection == opt ? .bold : .medium))
                        .foregroundStyle(selection == opt ? theme.coralText : theme.sub)
                        .padding(.horizontal, 10).padding(.vertical, 5)
                        .background(selection == opt ? theme.coralSoft : Color.clear, in: Capsule())
                }
                .buttonStyle(.plain)
            }
        }
        .padding(3)
        .background(theme.fill, in: Capsule())
    }
}

// MARK: - General

struct GeneralSection: View {
    @EnvironmentObject var state: AppState
    @State private var pinDraft = ""
    @State private var newPin = ""
    @State private var showPinEditor = false

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            SettingsCard(title: "General", subtitle: "Theme, your home place for weather and App Lock.") {
                SettingsRow(title: "Theme", detail: "Light, Dark, or follow your Mac's appearance.") {
                    SolarSegmented(options: ["Light", "Dark", "System"], selection: state.settings.theme.capitalized) { picked in
                        state.updateSettings { $0.theme = picked.lowercased() }
                    }
                }
                SettingsRow(title: "Weather place", detail: "Used when you ask “what's the weather?” without naming a city.") {
                    TextField("New York", text: Binding(
                        get: { state.settings.weatherPlace },
                        set: { v in state.updateSettings { $0.weatherPlace = v } }
                    ))
                    .textFieldStyle(.plain)
                    .font(.system(size: 13))
                    .frame(width: 150)
                    .padding(.horizontal, 10).padding(.vertical, 6)
                    .background(themeFill, in: RoundedRectangle(cornerRadius: 9, style: .continuous))
                }
                SettingsRow(title: "Temperature units", detail: "Celsius or Fahrenheit across Chat and Explore.") {
                    SolarSegmented(options: ["Celsius", "Fahrenheit"], selection: state.settings.weatherUnits.lowercased() == "f" ? "Fahrenheit" : "Celsius") { picked in
                        state.updateSettings { $0.weatherUnits = picked == "Fahrenheit" ? "f" : "c" }
                    }
                }
                SettingsRow(title: "Start with a new chat", detail: "Open a fresh conversation each time Solar starts.") {
                    SolarSwitch(isOn: Binding(get: { state.settings.coldStartNewChat }, set: { v in state.updateSettings { $0.coldStartNewChat = v } }), label: "Start with a new chat")
                }
            }
            SettingsCard(title: "App Lock", subtitle: "Solar asks for your PIN when it opens. The PIN itself is never stored — only a salted SHA-256 hash (PBKDF2).") {
                SettingsRow(title: state.settings.pinHash.isEmpty ? "App Lock PIN is off" : "App Lock PIN is on",
                            detail: state.settings.pinHash.isEmpty ? "Set a 4–8 digit PIN to lock Solar." : "Locked when Solar opens or returns.") {
                    HStack(spacing: 8) {
                        if !state.settings.pinHash.isEmpty {
                            Button("Lock now") { state.showLockScreen = true }
                                .buttonStyle(SolarGlassButtonStyle())
                            Button("Remove PIN") {
                                state.updateSettings { $0.pinHash = ""; $0.pinSalt = "" }
                                state.showToast("App Lock PIN removed")
                            }
                            .buttonStyle(SolarGlassButtonStyle())
                        }
                        Button(state.settings.pinHash.isEmpty ? "Set PIN" : "Change PIN") {
                            newPin = ""
                            showPinEditor = true
                        }
                        .buttonStyle(SolarProminentGlassButtonStyle(tint: state.theme.coral))
                    }
                }
            }
            if showPinEditor {
                SettingsCard(title: "Set App Lock PIN", subtitle: "4 to 8 digits. Stored only as a salted PBKDF2 hash.") {
                    HStack(spacing: 10) {
                        SecureField("PIN", text: $newPin)
                            .textFieldStyle(.plain)
                            .font(.system(size: 15, weight: .semibold, design: .rounded))
                            .frame(width: 140)
                            .padding(.horizontal, 10).padding(.vertical, 6)
                            .background(state.theme.fill, in: RoundedRectangle(cornerRadius: 9, style: .continuous))
                        Button("Save PIN") {
                            if let created = AppLock.createPin(newPin) {
                                state.updateSettings { $0.pinHash = created.hash; $0.pinSalt = created.salt }
                                state.showToast("App Lock PIN saved")
                                showPinEditor = false
                                newPin = ""
                            } else {
                                state.showToast("A PIN is 4 to 8 digits")
                            }
                        }
                        .buttonStyle(SolarProminentGlassButtonStyle(tint: state.theme.coral))
                        Button("Cancel") { showPinEditor = false; newPin = "" }
                            .buttonStyle(SolarGlassButtonStyle())
                        Spacer()
                    }
                    .padding(14)
                }
            }
        }
        .onAppear { pinDraft = "" }
    }

    private var themeFill: Color { state.theme.fill2 }
}

// MARK: - Appearance

struct AppearanceSection: View {
    @EnvironmentObject var state: AppState

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            SettingsCard(title: "Appearance", subtitle: "A calm, spacious canvas — clean white in light, deep charcoal in dark.") {
                SettingsRow(title: "Compact mode", detail: "Tighter spacing and rows across every workspace.") {
                    SolarSwitch(isOn: Binding(get: { state.connectorOn("ui.compact") }, set: { state.setConnector("ui.compact", $0) }), label: "Compact mode")
                }
                SettingsRow(title: "Visual effects & animation", detail: "Typing indicator, pose motion, and spring transitions.") {
                    SolarSwitch(isOn: Binding(get: { state.connectorOn("ui.animations") }, set: { state.setConnector("ui.animations", $0) }), label: "Visual effects")
                }
                SettingsRow(title: "Foggy headers", detail: "Translucent blurred headers (scroll edge effect) over scrolling content.") {
                    SolarSwitch(isOn: Binding(get: { state.connectorOn("ui.fog") }, set: { state.setConnector("ui.fog", $0) }), label: "Foggy headers")
                }
                SettingsRow(title: "Rotating greetings", detail: "Rotate the greeting while the empty chat sits idle.") {
                    SolarSwitch(isOn: Binding(get: { state.connectorOn("ui.greetingRotation") }, set: { state.setConnector("ui.greetingRotation", $0) }), label: "Rotating greetings")
                }
                SettingsRow(title: "Always on top", detail: "Keep the Solar window above other windows.") {
                    SolarSwitch(isOn: Binding(get: { state.settings.alwaysOnTop }, set: { v in
                        state.updateSettings { $0.alwaysOnTop = v }
                        for window in NSApp?.windows ?? [] { window.level = v ? .floating : .normal }
                    }), label: "Always on top")
                }
            }
            SettingsCard(title: "Liquid Glass", subtitle: "Solar uses macOS 26 Tahoe's native Liquid Glass on glass buttons, the Command Palette and the omnibox — with a clean material fallback on macOS 15.") {
                SettingsRow(title: "Interface scale", detail: "The layout is tuned to 90% for a calm, spacious canvas.") {
                    Text("90%").font(.system(size: 12.5, weight: .bold)).foregroundStyle(state.theme.sub)
                }
            }
        }
    }
}

// MARK: - Voice & Audio

struct VoiceSection: View {
    @EnvironmentObject var state: AppState
    @State private var voiceId: String = VoiceService.preferredEnglishVoice()?.identifier ?? ""

    var body: some View {
        let voices = VoiceService.availableEnglishVoices()
        VStack(alignment: .leading, spacing: 16) {
            SettingsCard(title: "Voice & Audio", subtitle: "Hear replies read aloud with a natural English voice — choose the voice and how fast it speaks.") {
                SettingsRow(title: "English Read-Aloud voice", detail: "Used by Read aloud on every reply.") {
                    Picker("", selection: $voiceId) {
                        ForEach(voices, id: \.identifier) { v in
                            Text("\(v.name) (\(v.language))").tag(v.identifier)
                        }
                    }
                    .labelsHidden()
                    .frame(width: 220)
                }
                SettingsRow(title: "Speak rate", detail: "Read-aloud speed (0.8× – 1.4×).") {
                    HStack(spacing: 8) {
                        Slider(value: Binding(get: { Double(state.settings.voiceRate) ?? 1.0 }, set: { v in
                            state.updateSettings { $0.voiceRate = String(format: "%.1f", v) }
                        }), in: 0.8...1.4, step: 0.1)
                        .frame(width: 140)
                        Text(String(format: "%.1f×", Double(state.settings.voiceRate) ?? 1.0))
                            .font(.system(size: 12.5, weight: .semibold)).monospacedDigit().foregroundStyle(state.theme.sub)
                    }
                }
                SettingsRow(title: "Speed trim", detail: "Fine-tune −3 … +3.") {
                    Stepper(value: Binding(get: { state.settings.voiceSpeed }, set: { v in state.updateSettings { $0.voiceSpeed = v } }), in: -3...3, step: 1) {
                        Text("\(state.settings.voiceSpeed > 0 ? "+" : "")\(state.settings.voiceSpeed)")
                            .font(.system(size: 12.5, weight: .semibold)).foregroundStyle(state.theme.sub)
                    }
                    .frame(width: 110)
                }
                SettingsRow(title: "Try it", detail: "Check that your read-aloud voice speaks.") {
                    HStack(spacing: 8) {
                        Button(state.voice.isSpeaking ? "Stop" : "Test voice") {
                            if state.voice.isSpeaking {
                                state.voice.stop()
                            } else {
                                state.voice.speak("Hello! I am Solar. This is how replies sound when read aloud.",
                                                  rateSetting: state.settings.voiceRate,
                                                  speedOffset: state.settings.voiceSpeed,
                                                  pitchSetting: state.settings.voicePitch,
                                                  voice: voiceId)
                            }
                        }
                        .buttonStyle(SolarGlassButtonStyle())
                    }
                }
                SettingsRow(title: "Task sounds", detail: "Subtle sounds on task actions — off by default.") {
                    SolarSwitch(isOn: Binding(get: { state.settings.taskSounds }, set: { v in state.updateSettings { $0.taskSounds = v } }), label: "Task sounds")
                }
            }
            SettingsCard(title: "Read aloud connector", subtitle: "Read aloud only (English) — Solar never records or listens to your microphone.") {
                SettingsRow(title: "Read aloud", detail: "Allow the Read aloud button on replies (English).") {
                    SolarSwitch(isOn: Binding(get: { state.connectorOn("voice.readAloud") }, set: { state.setConnector("voice.readAloud", $0) }), label: "Read aloud")
                }
            }
        }
    }
}

// MARK: - Chat History

struct HistorySettingsSection: View {
    @EnvironmentObject var state: AppState

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            SettingsCard(title: "Chat History", subtitle: "Chats stay on this Mac in one JSON file. Turning Save chat history off starts temporary chats.") {
                SettingsRow(title: "Save chat history", detail: "Store chats on this Mac — turning off starts temporary chats.") {
                    SolarSwitch(isOn: Binding(get: { state.connectorOn("saveHistory") }, set: { state.setConnector("saveHistory", $0) }), label: "Save chat history")
                }
                SettingsRow(title: "Auto-scroll", detail: "Follow new messages while a reply streams in.") {
                    SolarSwitch(isOn: Binding(get: { state.connectorOn("chat.autoScroll") }, set: { state.setConnector("chat.autoScroll", $0) }), label: "Auto-scroll")
                }
                SettingsRow(title: "Markdown tables", detail: "Render pipe tables in replies as tables.") {
                    SolarSwitch(isOn: Binding(get: { state.connectorOn("chat.markdownTables") }, set: { state.setConnector("chat.markdownTables", $0) }), label: "Markdown tables")
                }
                SettingsRow(title: "Sources pill", detail: "Show the compact Sources pill with site icons under grounded replies.") {
                    SolarSwitch(isOn: Binding(get: { state.connectorOn("chat.showSources") }, set: { state.setConnector("chat.showSources", $0) }), label: "Sources pill")
                }
            }
            SettingsCard(title: "Storage", subtitle: AppPaths.dataFile.path) {
                SettingsRow(title: "Conversations saved", detail: "Stored in \(AppPaths.dataFile.lastPathComponent).") {
                    Text("\(state.data.conversations.count)")
                        .font(.system(size: 14, weight: .bold)).monospacedDigit().foregroundStyle(state.theme.text)
                }
                SettingsRow(title: "Clear conversations", detail: "Remove every saved conversation from this Mac.") {
                    Button("Clear history") {
                        state.data.conversations = []
                        state.data.activeChatId = nil
                        state.save()
                        state.showToast("History cleared")
                    }
                    .buttonStyle(SolarGlassButtonStyle())
                }
            }
        }
    }
}

// MARK: - Memory

struct MemorySection: View {
    @EnvironmentObject var state: AppState
    @State private var newMemory = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            SettingsCard(title: "Memory", subtitle: "Facts Solar remembers about you — secrets are scrubbed before anything is saved.") {
                SettingsRow(title: "Memory", detail: "Remember your details and earlier conversations on this Mac.") {
                    SolarSwitch(isOn: Binding(get: { state.connectorOn("memory.enabled") }, set: { state.setConnector("memory.enabled", $0) }), label: "Memory")
                }
                SettingsRow(title: "Remember from chats", detail: "Save a short scrubbed summary after each chat.") {
                    SolarSwitch(isOn: Binding(get: { state.connectorOn("memory.autoLearn") }, set: { state.setConnector("memory.autoLearn", $0) }), label: "Remember from chats")
                }
                SettingsRow(title: "Scrub secrets", detail: "Hide passwords, keys, card numbers, and IDs before anything is saved.") {
                    SolarSwitch(isOn: Binding(get: { state.connectorOn("memory.scrubSecrets") }, set: { state.setConnector("memory.scrubSecrets", $0) }), label: "Scrub secrets")
                }
                HStack(spacing: 10) {
                    TextField("Teach Solar something…", text: $newMemory)
                        .textFieldStyle(.plain)
                        .font(.system(size: 13))
                        .onSubmit { add() }
                    Button("Add") { add() }
                        .buttonStyle(SolarProminentGlassButtonStyle(tint: state.theme.coral))
                        .disabled(newMemory.trimmingCharacters(in: .whitespaces).isEmpty)
                }
                .padding(14)
            }
            SettingsCard(title: "Saved memories", subtitle: state.data.memories.isEmpty ? "Nothing is saved yet — say “remember that …” in Chat." : "\(state.data.memories.count) memories saved.") {
                ForEach(state.data.memories) { m in
                    HStack(alignment: .top, spacing: 10) {
                        Image(systemName: m.source == "chat" ? "bubble.left.fill" : "hand.raised.fill")
                            .font(.system(size: 11)).foregroundStyle(state.theme.coral).padding(.top, 2)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(m.text).font(.system(size: 13)).foregroundStyle(state.theme.text).fixedSize(horizontal: false, vertical: true)
                            Text("\(m.source == "chat" ? "From chats" : "Added by you") · \(TextUtil.timeAgo(m.createdAt))")
                                .font(.system(size: 10.5)).foregroundStyle(state.theme.faint)
                        }
                        Spacer()
                        SolarIconButton(systemName: "trash", size: 12, help: "Forget this memory") {
                            state.deleteMemory(m.id)
                        }
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 10)
                    .overlay(alignment: .bottom) {
                        Rectangle().fill(state.theme.line.opacity(0.6)).frame(height: 0.5).padding(.horizontal, 14)
                    }
                }
            }
        }
    }

    private func add() {
        let t = newMemory.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !t.isEmpty else { return }
        state.addMemory(t)
        newMemory = ""
    }
}

// MARK: - Connectors

struct ConnectorsSection: View {
    @EnvironmentObject var state: AppState

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            ForEach(ConnectorsData.groups, id: \.self) { group in
                let items = ConnectorsData.all.filter { $0.group == group }
                if !items.isEmpty {
                    SettingsCard(title: group, subtitle: "\(items.count) connector\(items.count == 1 ? "" : "s")") {
                        ForEach(items) { c in
                            SettingsRow(title: c.title, detail: c.detail) {
                                SolarSwitch(isOn: Binding(
                                    get: { state.connectorOn(c.id) },
                                    set: { state.setConnector(c.id, $0) }
                                ), label: c.title)
                            }
                        }
                    }
                }
            }
        }
    }
}

// MARK: - Agent

struct AgentSection: View {
    @EnvironmentObject var state: AppState

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            SettingsCard(title: "AI Agent", subtitle: "A real agent for macOS — tool calls run against your tasks, memory, device and macOS itself.") {
                SettingsRow(title: "AI Agent Mode", detail: "Let Solar run real tools from Chat: tasks, memory, device diagnostics, folders, apps and System Settings, clipboard, websites and web search.") {
                    SolarSwitch(isOn: Binding(get: { state.settings.agentMode }, set: { v in state.updateSettings { $0.agentMode = v } }), label: "AI Agent Mode")
                }
            }
            SettingsCard(title: "Tool permissions", subtitle: "Allow runs the tool immediately · Ask shows an Allow once / Deny card in Chat · Off blocks the tool.") {
                ForEach(AgentEngine.tools) { tool in
                    SettingsRow(title: tool.label, detail: tool.detail) {
                        SolarSegmented(options: ["Allow", "Ask", "Off"],
                                       selection: AgentEngine.permissionLabel(AgentEngine.getPermissionValue(state.settings, tool.key))) { picked in
                            state.updateSettings { AgentEngine.setPermission(&$0, tool.key, picked.lowercased()) }
                        }
                    }
                }
            }
            SettingsCard(title: "Agent Activity", subtitle: state.data.agentLog.isEmpty ? "No activity yet" : "\(state.data.agentLog.count) tool call\(state.data.agentLog.count == 1 ? "" : "s") logged") {
                if state.data.agentLog.isEmpty {
                    Text("Every executed or denied tool call appears here, newest first.")
                        .font(.system(size: 12.5)).foregroundStyle(state.theme.sub).padding(14)
                } else {
                    ForEach(state.data.agentLog.prefix(30)) { entry in
                        HStack(alignment: .top, spacing: 10) {
                            Image(systemName: entry.status == "done" ? "checkmark.circle.fill" : "exclamationmark.circle.fill")
                                .font(.system(size: 12))
                                .foregroundStyle(entry.status == "done" ? state.theme.up : (entry.status == "pending" ? state.theme.amber : state.theme.down))
                                .padding(.top, 2)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(entry.title).font(.system(size: 12.5, weight: .semibold)).foregroundStyle(state.theme.text)
                                Text(entry.detail).font(.system(size: 11.5)).foregroundStyle(state.theme.sub).lineLimit(2)
                            }
                            Spacer()
                            Text(TextUtil.timeAgo(entry.at)).font(.system(size: 10.5)).foregroundStyle(state.theme.faint)
                        }
                        .padding(.horizontal, 14).padding(.vertical, 9)
                        .overlay(alignment: .bottom) {
                            Rectangle().fill(state.theme.line.opacity(0.6)).frame(height: 0.5).padding(.horizontal, 14)
                        }
                    }
                    HStack {
                        Spacer()
                        Button("Clear log") {
                            state.data.agentLog = []
                            state.save()
                            state.showToast("Agent activity log cleared")
                        }
                        .buttonStyle(SolarGlassButtonStyle())
                    }
                    .padding(12)
                }
            }
        }
    }
}

// MARK: - Browser

struct BrowserSection: View {
    @EnvironmentObject var state: AppState
    @State private var allowDraft = ""
    @State private var blockDraft = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            SettingsCard(title: "Browser Control", subtitle: "Solar can open URLs, navigate, read pages, search the web and follow steps in the Solar Browser window — each action follows the permissions below.") {
                SettingsRow(title: "Browser Control", detail: "Master switch for the Browser Control System.") {
                    SolarSwitch(isOn: Binding(get: { state.settings.browserControlEnabled }, set: { v in state.updateSettings { $0.browserControlEnabled = v } }), label: "Browser Control")
                }
                SettingsRow(title: "Open links in Solar Browser window", detail: "Links from Chat, Explore and Tasks open in Solar's native browser window. Turn off to use your default browser instead.") {
                    SolarSwitch(isOn: Binding(get: { state.settings.browserOpenLinksInSolar }, set: { v in state.updateSettings { $0.browserOpenLinksInSolar = v } }), label: "Open links in Solar Browser")
                }
                SettingsRow(title: "Remember browser window size & position", detail: "Reopen the browser window exactly where you left it, at the same size.") {
                    SolarSwitch(isOn: Binding(get: { state.settings.browserRememberBounds }, set: { v in state.updateSettings { $0.browserRememberBounds = v } }), label: "Remember browser bounds")
                }
            }

            SettingsCard(title: "Security", subtitle: "Strict HTTPS and Safe browsing protection are always enforced for Browser Control.") {
                SettingsRow(title: "Strict HTTPS only", detail: "Block plain http:// pages — only secure HTTPS connections can open.") {
                    SolarSwitch(isOn: Binding(get: { state.settings.browserStrictHttps }, set: { v in state.updateSettings { $0.browserStrictHttps = v } }), label: "Strict HTTPS only")
                }
                SettingsRow(title: "Safe browsing protection", detail: "Block addresses that look like phishing, malware or other suspicious sites.") {
                    SolarSwitch(isOn: Binding(get: { state.settings.browserSafeBrowsing }, set: { v in state.updateSettings { $0.browserSafeBrowsing = v } }), label: "Safe browsing protection")
                }
                SettingsRow(title: "Browser zoom", detail: "Page zoom percentage 50–200 (⌘+ / ⌘− / ⌘0).") {
                    HStack(spacing: 8) {
                        Slider(value: Binding(get: { Double(state.settings.browserZoomPercent) }, set: { v in state.updateSettings { $0.browserZoomPercent = Int(v) } }), in: 50...200, step: 5)
                            .frame(width: 150)
                        Text("\(state.settings.browserZoomPercent)%").font(.system(size: 12.5, weight: .semibold)).monospacedDigit().foregroundStyle(state.theme.sub).frame(width: 44, alignment: .trailing)
                    }
                }
                SettingsRow(title: "Home page", detail: "Optional Home page URL; empty opens the calm Solar New Tab start page.") {
                    TextField("https://…", text: Binding(get: { state.settings.browserHomeUrl }, set: { v in state.updateSettings { $0.browserHomeUrl = v } }))
                        .textFieldStyle(.plain)
                        .font(.system(size: 13))
                        .frame(width: 200)
                        .padding(.horizontal, 10).padding(.vertical, 6)
                        .background(state.theme.fill2, in: RoundedRectangle(cornerRadius: 9, style: .continuous))
                }
            }

            SettingsCard(title: "Permissions", subtitle: "Allow runs the action immediately · Ask shows an Allow once / Deny card in Chat · Off blocks it.") {
                ForEach(BrowserControlService.permissionDefs, id: \.key) { def in
                    SettingsRow(title: def.label, detail: def.description) {
                        SolarSegmented(options: ["Allow", "Ask", "Off"],
                                       selection: BrowserControlService.modeLabel(BrowserControlService.getPermissionValue(state.settings, def.key))) { picked in
                            state.updateSettings { BrowserControlService.setPermission(&$0, def.key, picked.lowercased()) }
                        }
                    }
                }
            }

            SettingsCard(title: "Domain rules", subtitle: "An allowlist restricts control to those domains; the blocklist always wins.") {
                domainList(title: "Allowed domains", domains: state.settings.browserAllowedDomains, draft: $allowDraft) { domain in
                    state.updateSettings { $0.browserAllowedDomains.append(domain) }
                } onRemove: { domain in
                    state.updateSettings { $0.browserAllowedDomains.removeAll { $0 == domain } }
                }
                domainList(title: "Blocked domains", domains: state.settings.browserBlockedDomains, draft: $blockDraft) { domain in
                    state.updateSettings { $0.browserBlockedDomains.append(domain) }
                } onRemove: { domain in
                    state.updateSettings { $0.browserBlockedDomains.removeAll { $0 == domain } }
                }
                SettingsRow(title: "Clear browsing data", detail: "Removes cached browsing history, cookies and temporary page state. Chats, settings and the activity log stay untouched.") {
                    Button("Clear browsing data") {
                        let removed = BrowserControlService.clearBrowsingData()
                        state.showToast(removed > 0 ? "Cleared \(removed) browser cache item\(removed == 1 ? "" : "s")" : "Browser cache is already clean")
                    }
                    .buttonStyle(SolarGlassButtonStyle(tint: state.theme.coral))
                }
            }

            SettingsCard(title: "Browser Control Activity", subtitle: state.data.browserLog.isEmpty ? "No browser activity yet" : "\(state.data.browserLog.count) action\(state.data.browserLog.count == 1 ? "" : "s") logged") {
                if state.data.browserLog.isEmpty {
                    Text("Every Browser Control action and decision appears here, newest first.")
                        .font(.system(size: 12.5)).foregroundStyle(state.theme.sub).padding(14)
                } else {
                    ForEach(state.data.browserLog.prefix(20)) { entry in
                        HStack(alignment: .top, spacing: 10) {
                            SolarChip(text: entry.decision, color: decisionColor(entry.decision), background: state.theme.fill2)
                            VStack(alignment: .leading, spacing: 2) {
                                Text("\(BrowserControlService.actionLabel(entry.action)) · \(entry.target)")
                                    .font(.system(size: 12, weight: .semibold)).foregroundStyle(state.theme.text).lineLimit(1)
                                Text(entry.detail).font(.system(size: 11.5)).foregroundStyle(state.theme.sub).lineLimit(2)
                            }
                            Spacer()
                            Text(TextUtil.timeAgo(entry.timestamp)).font(.system(size: 10.5)).foregroundStyle(state.theme.faint)
                        }
                        .padding(.horizontal, 14).padding(.vertical, 9)
                        .overlay(alignment: .bottom) {
                            Rectangle().fill(state.theme.line.opacity(0.6)).frame(height: 0.5).padding(.horizontal, 14)
                        }
                    }
                    HStack {
                        Spacer()
                        Button("Clear log") {
                            state.data.browserLog = []
                            state.save()
                            state.showToast("Browser activity log cleared")
                        }
                        .buttonStyle(SolarGlassButtonStyle())
                    }
                    .padding(12)
                }
            }
        }
    }

    private func decisionColor(_ d: String) -> Color {
        switch d {
        case BrowserControlService.allowed: return state.theme.up
        case BrowserControlService.asked: return state.theme.amberText
        case BrowserControlService.blocked, BrowserControlService.denied: return state.theme.down
        default: return state.theme.sub
        }
    }

    @ViewBuilder
    private func domainList(title: String, domains: [String], draft: Binding<String>, onAdd: @escaping (String) -> Void, onRemove: @escaping (String) -> Void) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title).font(.system(size: 13, weight: .semibold)).foregroundStyle(state.theme.text)
            if domains.isEmpty {
                Text("No domains yet.").font(.system(size: 11.5)).foregroundStyle(state.theme.faint)
            } else {
                FlowChips(domains: domains, onRemove: onRemove)
            }
            HStack(spacing: 8) {
                TextField("example.com", text: draft)
                    .textFieldStyle(.plain)
                    .font(.system(size: 12.5))
                    .frame(width: 180)
                    .padding(.horizontal, 10).padding(.vertical, 5)
                    .background(state.theme.fill2, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                Button("Add") {
                    let d = draft.wrappedValue.trimmingCharacters(in: .whitespaces)
                    guard BrowserControlService.isValidDomain(d) else {
                        state.showToast("Enter a valid domain like example.com")
                        return
                    }
                    onAdd(BrowserControlService.normalizeDomain(d))
                    draft.wrappedValue = ""
                }
                .buttonStyle(SolarGlassButtonStyle())
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 11)
        .overlay(alignment: .bottom) {
            Rectangle().fill(state.theme.line.opacity(0.6)).frame(height: 0.5).padding(.horizontal, 14)
        }
    }
}

struct FlowChips: View {
    @Environment(\.solar) private var theme
    let domains: [String]
    let onRemove: (String) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            ForEach(0..<((domains.count + 2) / 3), id: \.self) { row in
                HStack(spacing: 6) {
                    ForEach(Array(domains.enumerated()).filter { $0.offset / 3 == row }, id: \.offset) { _, domain in
                        HStack(spacing: 4) {
                            Text(domain).font(.system(size: 11.5, weight: .medium)).foregroundStyle(theme.text).lineLimit(1)
                            Button {
                                onRemove(domain)
                            } label: {
                                Image(systemName: "xmark").font(.system(size: 8.5, weight: .bold)).foregroundStyle(theme.faint)
                            }
                            .buttonStyle(.plain)
                        }
                        .padding(.horizontal, 8).padding(.vertical, 4)
                        .background(theme.fill2, in: Capsule())
                    }
                }
            }
        }
    }
}

// MARK: - Device

struct DeviceSection: View {
    @EnvironmentObject var state: AppState
    @State private var snapshot: DeviceSnapshot?

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            SettingsCard(title: "Live Device Diagnostics", subtitle: "Real macOS system counters — battery, CPU, RAM, disk and network.") {
                SettingsRow(title: "Refresh", detail: snapshot.map { DeviceService.summaryLine($0) } ?? "Read live system status.") {
                    Button("Refresh") { snapshot = state.deviceService.snapshot() }
                        .buttonStyle(SolarGlassButtonStyle())
                }
                if let snap = snapshot {
                    ForEach(DeviceService.rows(snap)) { row in
                        SettingsRow(title: row.label, detail: "") {
                            Text(row.value).font(.system(size: 12.5, weight: .semibold)).foregroundStyle(state.theme.sub).monospacedDigit()
                        }
                    }
                }
            }
            SettingsCard(title: "Mac integration", subtitle: "Switches that connect Solar to macOS itself.") {
                SettingsRow(title: "Open Solar at login", detail: "Start Solar automatically when you sign in.") {
                    SolarSwitch(isOn: Binding(get: { state.settings.startWithWindows }, set: { v in state.updateSettings { $0.startWithWindows = v } }), label: "Open Solar at login")
                }
                SettingsRow(title: "Keep Mac awake", detail: "Keep the display awake while Solar is open.") {
                    SolarSwitch(isOn: Binding(get: { state.settings.keepPcAwake }, set: { v in
                        state.updateSettings { $0.keepPcAwake = v }
                        if v {
                            ProcessInfo.processInfo.beginActivity(options: [.idleDisplaySleepDisabled, .userInitiated], reason: "Solar keep awake")
                        }
                    }), label: "Keep Mac awake")
                }
                SettingsRow(title: "Notifications", detail: "Allow desktop notifications from Solar.") {
                    SolarSwitch(isOn: Binding(get: { state.settings.desktopNotifications }, set: { v in state.updateSettings { $0.desktopNotifications = v } }), label: "Notifications")
                }
                SettingsRow(title: "Clipboard quick-access", detail: "Allow the Agent's Read Clipboard tool to read the clipboard when permitted.") {
                    SolarSwitch(isOn: Binding(get: { state.settings.clipboardAccess }, set: { v in state.updateSettings { $0.clipboardAccess = v } }), label: "Clipboard quick-access")
                }
            }
            SettingsCard(title: "Data & Backup", subtitle: "Everything Solar saves lives in one JSON file on this Mac.") {
                SettingsRow(title: "Backup & restore", detail: "Export a complete JSON backup, or restore it on this Mac.") {
                    HStack(spacing: 8) {
                        Button("Export backup") { _ = state.exportBackup() }
                            .buttonStyle(SolarGlassButtonStyle())
                        Button("Import backup") { importBackup() }
                            .buttonStyle(SolarGlassButtonStyle())
                    }
                }
                SettingsRow(title: "Clear All Data", detail: "Erase chats, tasks, memories, connectors and settings from this Mac. This cannot be undone.") {
                    Button("Clear All Data") { state.clearAllData() }
                        .buttonStyle(SolarGlassButtonStyle(tint: state.theme.coral))
                }
            }
        }
        .onAppear { if snapshot == nil { snapshot = state.deviceService.snapshot() } }
    }

    private func importBackup() {
        let panel = NSOpenPanel()
        panel.allowsMultipleSelection = false
        panel.canChooseDirectories = false
        panel.title = "Choose a Solar backup"
        panel.allowedContentTypes = [.json]
        if panel.runModal() == .OK, let url = panel.url {
            state.importBackup(from: url)
        }
    }
}

// MARK: - About

struct AboutSection: View {
    @EnvironmentObject var state: AppState

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            SettingsCard(title: "About Solar", subtitle: "Solar for macOS 6.0.0 — native Swift 6 · SwiftUI · AppKit · Liquid Glass.") {
                HStack(spacing: 16) {
                    ZStack {
                        RoundedRectangle(cornerRadius: 20, style: .continuous)
                            .fill(state.theme.coralGradient)
                            .frame(width: 74, height: 74)
                        Image(systemName: "sun.max.fill").font(.system(size: 34, weight: .bold)).foregroundStyle(.white)
                    }
                    VStack(alignment: .leading, spacing: 3) {
                        Text("Solar").font(.system(size: 22, weight: .heavy, design: .rounded)).foregroundStyle(state.theme.text)
                        Text("Version 6.0.0 (Build 1) · Solar Ultra").font(.system(size: 12.5)).foregroundStyle(state.theme.sub)
                        Text("Ranfeld R&D Group · Manhattan, New York City").font(.system(size: 12)).foregroundStyle(state.theme.faint)
                    }
                    Spacer()
                }
                .padding(16)
                SettingsRow(title: "Bundle identifier", detail: "com.ranfeld.solar.mac") {
                    Text("macOS 15.0+").font(.system(size: 12, weight: .semibold)).foregroundStyle(state.theme.sub)
                }
                SettingsRow(title: "Data file", detail: AppPaths.dataFile.path) {
                    Button("Reveal") { NSWorkspace.shared.activateFileViewerSelecting([AppPaths.dataFile]) }
                        .buttonStyle(SolarGlassButtonStyle())
                }
                SettingsRow(title: "AI Brain", detail: "Nine live-verified routes with automatic failover, health cooldowns and 8,192-token coding budget.") {
                    SolarChip(text: "Solar Ultra", color: state.theme.coralText, background: state.theme.coralSoft)
                }
                SettingsRow(title: "What's new in 6.0.0", detail: "Liquid Glass design, all Chat modes ON by default, Coding Studio with live WKWebView preview, Solar Browser multi-tab, FX currency prices, 523 news feeds, 43 connectors and 36 idea cards.") {
                    EmptyView()
                }
            }
        }
    }
}
