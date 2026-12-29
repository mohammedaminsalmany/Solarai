// Solar for macOS 6.0.0 — Main shell: flush, frameless, no-fog 64 pt icon rail matching the active
// page background, 7 crisp SF Symbols (New chat · Chat · Explore · Ideas · Tasks · History · Settings),
// ⌘K Command Palette (Liquid Glass modal), native 4-step WelcomeView, LaunchLogoView splash and
// App PIN lock screen.
import SwiftUI
import AppKit

struct MainView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    @Environment(\.openWindow) private var openWindow
    @State private var showCommandPalette = false

    var body: some View {
        ZStack {
            shell
                .opacity(state.showLaunchLogo || state.showWelcome || state.showLockScreen ? 0 : 1)

            if state.showLockScreen && !state.showLaunchLogo {
                LockScreenView()
                    .transition(.opacity)
            } else if state.showWelcome && !state.showLaunchLogo {
                WelcomeView()
                    .transition(.opacity)
            }

            if state.showLaunchLogo {
                LaunchLogoView()
                    .transition(.opacity)
            }

            if showCommandPalette {
                CommandPaletteView(isPresented: $showCommandPalette)
                    .transition(.opacity)
            }
        }
        .background(theme.bg)
        .frame(minWidth: 760, minHeight: 520)
        .onAppear {
            Task { @MainActor in
                try? await Task.sleep(nanoseconds: 1_400_000_000)
                state.finishLaunchAnimation()
            }
        }
        .onReceive(NotificationCenter.default.publisher(for: .solarOpenBrowser)) { _ in
            openWindow(id: "browser")
        }
        .onReceive(NotificationCenter.default.publisher(for: .solarOpenCoding)) { _ in
            openWindow(id: "coding")
        }
        .onChange(of: state.showCommandPalette) { _, newValue in
            showCommandPalette = newValue
        }
    }

    private var shell: some View {
        ZStack(alignment: .topLeading) {
            HStack(spacing: 0) {
                IconRail()
                pageContent
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(activePageBackground)
            }
            // Anonymous icon button beside the traffic lights
            HStack(spacing: 6) {
                Spacer().frame(width: 76)
                AnonymousButton()
                Spacer()
            }
            .padding(.top, 10)
        }
    }

    /// The rail stays flush with every page: pure-white canvas for Chat, page bg elsewhere.
    private var activePageBackground: Color {
        switch state.page {
        case .chat: return theme.chatCanvas
        default: return theme.bg
        }
    }

    @ViewBuilder
    private var pageContent: some View {
        switch state.page {
        case .chat: ChatView()
        case .explore: ExploreView()
        case .ideas: IdeasView()
        case .tasks: TasksView()
        case .history: HistoryView()
        case .settings: SettingsView().environmentObject(state)
        }
    }
}

// MARK: - Icon rail

struct IconRail: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme

    private var pages: [SolarPage] { [.chat, .explore, .ideas, .tasks, .history, .settings] }

    var body: some View {
        VStack(spacing: 6) {
            Text("Solar")
                .font(.system(size: 13, weight: .heavy, design: .rounded))
                .foregroundStyle(theme.text)
                .padding(.bottom, 8)

            railButton(icon: "square.and.pencil", label: "New chat", active: false, help: "New chat (⌘N)") {
                state.newChat()
            }
            .padding(.bottom, 4)

            ForEach(pages) { page in
                railButton(icon: page.icon, label: page.label,
                           active: state.page == page, help: page.label + shortcutHint(page)) {
                    state.page = page
                }
            }
            Spacer(minLength: 8)
            railButton(icon: "command", label: "Command Palette", active: false, help: "Command Palette (⌘K)") {
                state.showCommandPalette = true
            }
        }
        .padding(.top, 46)
        .padding(.bottom, 12)
        .frame(width: 64)
        .frame(maxHeight: .infinity)
        .background(pageBackground)
    }

    private var pageBackground: Color {
        switch state.page {
        case .chat: return theme.chatCanvas
        default: return theme.bg
        }
    }

    private func shortcutHint(_ page: SolarPage) -> String {
        switch page {
        case .chat: return " (⌘1)"
        case .explore: return " (⌘2)"
        case .ideas: return " (⌘3)"
        case .tasks: return " (⌘4)"
        case .history: return " (⌘5)"
        case .settings: return " (⌘,)"
        }
    }

    private func railButton(icon: String, label: String, active: Bool, help: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon)
                .font(.system(size: 16, weight: active ? .semibold : .regular))
                .foregroundStyle(active ? theme.coral : theme.sub)
                .frame(width: 40, height: 40)
                .background(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .fill(active ? theme.coralSoft : Color.clear)
                )
                .overlay(alignment: .leading) {
                    if active {
                        Capsule().fill(theme.coral).frame(width: 3, height: 18).offset(x: -12)
                    }
                }
                .contentShape(RoundedRectangle(cornerRadius: 12))
        }
        .buttonStyle(.plain)
        .help(help)
        .accessibilityLabel(label)
    }
}

struct AnonymousButton: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme

    var body: some View {
        Button {
            state.updateSettings { $0.anonymous.toggle() }
            state.showToast(state.settings.anonymous ? "Anonymous mode on — chats stay in memory only" : "Anonymous mode off")
        } label: {
            Image(systemName: state.settings.anonymous ? "eye.slash.fill" : "eyeglasses")
                .font(.system(size: 12.5, weight: .semibold))
                .foregroundStyle(state.settings.anonymous ? theme.privateText : theme.sub)
                .frame(width: 30, height: 26)
                .solarGlass(in: Capsule(), interactive: true, tint: state.settings.anonymous ? theme.privatePurple : nil)
        }
        .buttonStyle(.plain)
        .help(state.settings.anonymous ? "Anonymous mode is on" : "Anonymous mode")
        .accessibilityLabel("Anonymous mode")
    }
}

// MARK: - Launch logo (≈1.4 s SwiftUI splash)

struct LaunchLogoView: View {
    @Environment(\.solar) private var theme
    @State private var appeared = false

    var body: some View {
        ZStack {
            theme.bg.ignoresSafeArea()
            VStack(spacing: 14) {
                ZStack {
                    Circle()
                        .fill(theme.coralGradient)
                        .frame(width: 82, height: 82)
                        .shadow(color: theme.coral.opacity(0.35), radius: 22, x: 0, y: 10)
                    Image(systemName: "sun.max.fill")
                        .font(.system(size: 38, weight: .bold))
                        .foregroundStyle(.white)
                }
                .scaleEffect(appeared ? 1 : 0.82)
                .opacity(appeared ? 1 : 0)
                Text("Solar")
                    .font(.system(size: 26, weight: .heavy, design: .rounded))
                    .foregroundStyle(theme.text)
                    .opacity(appeared ? 1 : 0)
                Text("Powered by Solar Ultra")
                    .font(.system(size: 12, weight: .medium))
                    .foregroundStyle(theme.faint)
                    .opacity(appeared ? 1 : 0)
            }
        }
        .onAppear {
            withAnimation(.spring(response: 0.55, dampingFraction: 0.78)) { appeared = true }
        }
    }
}

// MARK: - 4-step native Welcome

struct WelcomeView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    @State private var step = 0

    private let steps: [(icon: String, title: String, body: String)] = [
        ("sun.max.fill", "Welcome to Solar",
         "Solar is your native macOS AI: live web answers, today's news, weather, markets, images and a full Coding Studio — all in one calm window."),
        ("safari.fill", "Ask anything, live",
         "Solar searches the web, reads pages, shows live weather, Stock Market and Currency Prices cards, and builds real AI images — right inside Chat."),
        ("chevron.left.forwardslash.chevron.right", "Coding Studio",
         "Describe an app, website or script and Solar writes every file, previews it live in a native WKWebView and exports a ready .zip."),
        ("lock.shield.fill", "Private by design",
         "Chats, tasks, memories and settings stay on this Mac in one local file. Anonymous mode keeps conversations in memory only."),
    ]

    var body: some View {
        ZStack {
            theme.bg.ignoresSafeArea()
            VStack(spacing: 22) {
                Spacer()
                ZStack {
                    Circle().fill(theme.coralGradient).frame(width: 78, height: 78)
                    Image(systemName: steps[step].icon)
                        .font(.system(size: 32, weight: .semibold))
                        .foregroundStyle(.white)
                }
                .shadow(color: theme.coral.opacity(0.3), radius: 18, x: 0, y: 8)
                Text(steps[step].title)
                    .font(.system(size: 24, weight: .bold, design: .rounded))
                    .foregroundStyle(theme.text)
                Text(steps[step].body)
                    .font(.system(size: 14))
                    .foregroundStyle(theme.sub)
                    .multilineTextAlignment(.center)
                    .lineSpacing(4)
                    .frame(maxWidth: 460)
                Spacer()
                HStack(spacing: 8) {
                    ForEach(0..<steps.count, id: \.self) { idx in
                        Capsule()
                            .fill(idx == step ? theme.coral : theme.line)
                            .frame(width: idx == step ? 22 : 8, height: 8)
                            .animation(.spring(response: 0.3, dampingFraction: 0.8), value: step)
                    }
                }
                HStack(spacing: 10) {
                    if step > 0 {
                        Button("Back") { withAnimation { step -= 1 } }
                            .buttonStyle(SolarGlassButtonStyle())
                    }
                    Spacer()
                    Button(step == steps.count - 1 ? "Get started" : "Next") {
                        if step == steps.count - 1 {
                            state.completeWelcome()
                        } else {
                            withAnimation { step += 1 }
                        }
                    }
                    .buttonStyle(SolarProminentGlassButtonStyle(tint: theme.coral))
                }
                .frame(maxWidth: 460)
                .padding(.bottom, 34)
            }
            .padding(.horizontal, 40)
        }
    }
}

// MARK: - PIN lock screen

struct LockScreenView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    @State private var pin = ""

    var body: some View {
        ZStack {
            theme.bg.ignoresSafeArea()
            VStack(spacing: 16) {
                ZStack {
                    Circle().fill(theme.coralGradient).frame(width: 64, height: 64)
                    Image(systemName: "lock.fill").font(.system(size: 26, weight: .bold)).foregroundStyle(.white)
                }
                Text("Solar is locked").font(.system(size: 20, weight: .bold)).foregroundStyle(theme.text)
                Text("Enter your \(pinLengthHint()) PIN").font(.system(size: 13)).foregroundStyle(theme.sub)
                SecureField("PIN", text: $pin)
                    .textFieldStyle(.plain)
                    .font(.system(size: 18, weight: .semibold, design: .rounded))
                    .multilineTextAlignment(.center)
                    .frame(width: 160)
                    .padding(.vertical, 10)
                    .background(theme.fill, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .onSubmit { _ = state.unlock(pin: pin) }
                Button("Unlock") { _ = state.unlock(pin: pin) }
                    .buttonStyle(SolarProminentGlassButtonStyle(tint: theme.coral))
            }
        }
    }

    private func pinLengthHint() -> String { "4–8 digit" }
}

// MARK: - ⌘K Command Palette (Liquid Glass modal)

struct PaletteCommand: Identifiable {
    let id = UUID()
    let title: String
    let subtitle: String
    let icon: String
    let run: () -> Void
}

struct CommandPaletteView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    @Environment(\.openWindow) private var openWindow
    @Binding var isPresented: Bool
    @State private var query = ""
    @FocusState private var focused: Bool

    private var commands: [PaletteCommand] {
        var list: [PaletteCommand] = []
        list.append(PaletteCommand(title: "New chat", subtitle: "Start a fresh conversation", icon: "square.and.pencil") {
            state.newChat()
        })
        for page in SolarPage.allCases where page != .settings {
            list.append(PaletteCommand(title: "Go to \(page.label)", subtitle: "Open the \(page.label) page", icon: page.icon) {
                state.page = page
            })
        }
        list.append(PaletteCommand(title: "Settings", subtitle: "Appearance, Agent, Browser, Connectors…", icon: "gearshape.fill") {
            state.page = .settings
        })
        list.append(PaletteCommand(title: "Open Solar Browser", subtitle: "Native WKWebView browser window", icon: "safari.fill") {
            openWindow(id: "browser")
        })
        list.append(PaletteCommand(title: "Open Coding Studio", subtitle: "Projects, editor and live preview", icon: "chevron.left.forwardslash.chevron.right") {
            openWindow(id: "coding")
        })
        list.append(PaletteCommand(title: "Toggle Anonymous mode", subtitle: state.settings.anonymous ? "Currently on" : "Currently off", icon: "eye.slash.fill") {
            state.updateSettings { $0.anonymous.toggle() }
        })
        for themeName in ["Light", "Dark", "System"] {
            list.append(PaletteCommand(title: "Theme: \(themeName)", subtitle: "Switch Solar's appearance", icon: "circle.lefthalf.filled") {
                state.updateSettings { $0.theme = themeName.lowercased() }
            })
        }
        return list
    }

    private var filtered: [PaletteCommand] {
        let q = query.trimmingCharacters(in: .whitespaces).lowercased()
        if q.isEmpty { return commands }
        return commands.filter { $0.title.lowercased().contains(q) || $0.subtitle.lowercased().contains(q) }
    }

    var body: some View {
        ZStack {
            Color.black.opacity(0.28)
                .ignoresSafeArea()
                .onTapGesture { close() }
            VStack(spacing: 0) {
                HStack(spacing: 10) {
                    Image(systemName: "magnifyingglass").foregroundStyle(theme.faint)
                    TextField("Type a command…", text: $query)
                        .textFieldStyle(.plain)
                        .font(.system(size: 15))
                        .foregroundStyle(theme.text)
                        .focused($focused)
                        .onSubmit { if let first = filtered.first { run(first) } }
                    Text("esc").font(.system(size: 11, weight: .semibold, design: .monospaced)).foregroundStyle(theme.faint)
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 13)
                Rectangle().fill(theme.line).frame(height: 0.5)
                ScrollView {
                    LazyVStack(spacing: 2) {
                        ForEach(filtered) { cmd in
                            Button {
                                run(cmd)
                            } label: {
                                HStack(spacing: 12) {
                                    Image(systemName: cmd.icon)
                                        .font(.system(size: 14, weight: .medium))
                                        .foregroundStyle(theme.coral)
                                        .frame(width: 26)
                                    VStack(alignment: .leading, spacing: 1) {
                                        Text(cmd.title).font(.system(size: 13.5, weight: .semibold)).foregroundStyle(theme.text)
                                        Text(cmd.subtitle).font(.system(size: 11.5)).foregroundStyle(theme.faint)
                                    }
                                    Spacer()
                                }
                                .padding(.horizontal, 12)
                                .padding(.vertical, 8)
                                .contentShape(RoundedRectangle(cornerRadius: 10))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(8)
                }
                .frame(maxHeight: 360)
            }
            .frame(width: 480)
            .solarGlass(in: RoundedRectangle(cornerRadius: 18, style: .continuous), interactive: false)
            .shadow(color: .black.opacity(0.25), radius: 30, x: 0, y: 14)
        }
        .onAppear { focused = true }
        .onExitCommand { close() }
    }

    private func run(_ cmd: PaletteCommand) {
        cmd.run()
        close()
    }

    private func close() {
        state.showCommandPalette = false
        isPresented = false
    }
}
