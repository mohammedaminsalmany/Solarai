// Solar for macOS 6.0.0 — @main App scene: unified hidden-titlebar main window, separate native
// Windows for the Solar Browser and the Solar Coding Studio, a native macOS menu bar and the
// Settings scene.
import SwiftUI
import AppKit

@main
struct SolarMacApp: App {
    @StateObject private var state = AppState()

    var body: some Scene {
        WindowGroup("Solar", id: "main") {
            MainView()
                .environmentObject(state)
                .environment(\.solar, state.theme)
                .preferredColorScheme(state.settings.theme == "system" ? nil : (state.palette.isDark ? .dark : .light))
                .background(WindowConfigurator(hiddenTitleBar: true, titlebarAppearsTransparent: true,
                                               movableByWindowBackground: true, minSize: CGSize(width: 760, height: 520)))
        }
        .windowStyle(.hiddenTitleBar)
        .defaultSize(width: 1060, height: 700)
        .windowResizability(.contentMinSize)
        .commands { SolarCommands(state: state) }

        Window("Solar Browser", id: "browser") {
            BrowserWindowView()
                .environmentObject(state)
                .environment(\.solar, state.theme)
                .preferredColorScheme(state.settings.theme == "system" ? nil : (state.palette.isDark ? .dark : .light))
        }
        .windowStyle(.hiddenTitleBar)
        .defaultSize(width: 1120, height: 740)

        Window("Solar Coding Studio", id: "coding") {
            CodingWindowView()
                .environmentObject(state)
                .environment(\.solar, state.theme)
                .preferredColorScheme(state.settings.theme == "system" ? nil : (state.palette.isDark ? .dark : .light))
        }
        .windowStyle(.hiddenTitleBar)
        .defaultSize(width: 1280, height: 800)

        Settings {
            SettingsView()
                .environmentObject(state)
                .environment(\.solar, state.theme)
                .preferredColorScheme(state.settings.theme == "system" ? nil : (state.palette.isDark ? .dark : .light))
        }
    }
}

// MARK: - Native macOS menu bar commands

struct SolarCommands: Commands {
    @ObservedObject var state: AppState
    @Environment(\.openWindow) private var openWindow

    var body: some Commands {
        CommandGroup(replacing: .newItem) {
            Button("New Chat") { state.newChat() }
                .keyboardShortcut("n", modifiers: .command)
            Button("New Browser Tab") {
                openWindow(id: "browser")
                DispatchQueue.main.async { state.browserCommand = "newTab" }
            }
            .keyboardShortcut("t", modifiers: .command)
            Button("New Private Browser Tab") {
                openWindow(id: "browser")
                DispatchQueue.main.async { state.browserCommand = "newPrivateTab" }
            }
            .keyboardShortcut("n", modifiers: [.command, .shift])
            Divider()
            Button("Open Solar Browser") { openWindow(id: "browser") }
                .keyboardShortcut("b", modifiers: [.command, .shift])
            Button("Open Coding Studio") { openWindow(id: "coding") }
                .keyboardShortcut("e", modifiers: [.command, .shift])
        }

        CommandMenu("Solar") {
            Button("Command Palette…") { state.showCommandPalette.toggle() }
                .keyboardShortcut("k", modifiers: .command)
            Divider()
            Button("Chat") { state.page = .chat }.keyboardShortcut("1", modifiers: .command)
            Button("Explore") { state.page = .explore }.keyboardShortcut("2", modifiers: .command)
            Button("Ideas") { state.page = .ideas }.keyboardShortcut("3", modifiers: .command)
            Button("Tasks") { state.page = .tasks }.keyboardShortcut("4", modifiers: .command)
            Button("History") { state.page = .history }.keyboardShortcut("5", modifiers: .command)
            Divider()
            Button("Find") {
                NotificationCenter.default.post(name: .solarCommand, object: nil, userInfo: ["command": "find"])
            }
            .keyboardShortcut("f", modifiers: .command)
            Button("Save") {
                state.save()
                state.showToast("Saved")
                NotificationCenter.default.post(name: .solarCommand, object: nil, userInfo: ["command": "save"])
            }
            .keyboardShortcut("s", modifiers: .command)
        }

        CommandGroup(replacing: .help) {
            Button("Solar Help") { state.page = .settings }
        }
    }
}
