// Solar for iOS 1.0.0 — app root: theme resolution, pure-white welcome gate, App Lock overlay,
// the four root tabs (Chat · News · Ideas · Tasks) with the floating 4-tab bar, and every
// overlay surface (Settings stack, History, Sources sheet, composer `+` sheet, In-App Browser).
import SwiftUI
import SolarCore

@main
struct SolarIOSApp: App {
    var body: some Scene {
        WindowGroup {
            RootView()
        }
    }
}

struct RootView: View {
    @StateObject private var app = AppState()
    @Environment(\.colorScheme) private var systemScheme

    private var palette: SolarPalette {
        SolarPalette.resolve(theme: app.settings.theme, systemDark: systemScheme == .dark)
    }

    var body: some View {
        ZStack {
            palette.bgColor.ignoresSafeArea()

            if app.showWelcome {
                WelcomeView { app.finishWelcome() }
                    .environment(\.solarPalette, .light)
                    .environmentObject(app)
                    .transition(.opacity)
            } else {
                MainScaffold()
                    .environment(\.solarPalette, palette)
                    .environmentObject(app)
            }

            if app.appLocked && !app.showWelcome {
                AppLockView()
                    .environment(\.solarPalette, palette)
                    .environmentObject(app)
                    .transition(.opacity)
            }
        }
        .preferredColorScheme(app.settings.theme == "light" ? .light : (app.settings.theme == "dark" ? .dark : nil))
        .onOpenURL { url in app.handleDeepLink(url) }
        .animation(.easeInOut(duration: 0.22), value: app.showWelcome)
        .animation(.easeInOut(duration: 0.18), value: app.appLocked)
        .onChange(of: systemScheme) { _, _ in
            app.objectWillChange.send()
        }
    }
}

// MARK: - Main scaffold

struct MainScaffold: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal

    var body: some View {
        ZStack(alignment: .bottom) {
            // Root tab content.
            Group {
                switch SolarTabs.normalize(app.tab) {
                case SolarTabs.news: NewsView()
                case SolarTabs.ideas: IdeasView()
                case SolarTabs.tasks: TasksView()
                default: ChatView()
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .ignoresSafeArea(.keyboard, edges: .bottom)

            // Icon-only 4-tab bar (hidden under keyboard / full-screen surfaces).
            if app.canUseTabBar {
                SolarTabBar(current: app.tab) { tab in
                    app.setTab(tab)
                }
                .transition(.opacity)
            }
        }
        .background(pal.bgColor.ignoresSafeArea())
        .animation(.easeInOut(duration: 0.2), value: app.canUseTabBar)
        .overlay { SettingsStackView().transition(.move(edge: .trailing).combined(with: .opacity)) }
        .overlay { HistoryView().transition(.opacity) }
        .overlay { ComposerPlusSheet().transition(.opacity) }
        .overlay {
            if let sources = app.sourcesSheet {
                SourcesSheetView(sources: sources).transition(.opacity)
            }
        }
        .overlay {
            if let url = app.browserURL {
                InAppBrowserView(url: url).transition(.move(edge: .bottom))
            }
        }
        .overlay(alignment: .top) {
            if let notice = app.notice { NoticeLine(text: notice) }
        }
        .animation(.easeInOut(duration: 0.22), value: app.isSettingsOpen)
        .animation(.easeInOut(duration: 0.18), value: app.historyOpen)
        .animation(.easeInOut(duration: 0.2), value: app.plusSheetOpen)
        .animation(.easeInOut(duration: 0.2), value: app.browserURL)
    }
}

/// Quiet, capsule-free notice line (zero toast capsules).
struct NoticeLine: View {
    let text: String
    @Environment(\.solarPalette) private var pal

    var body: some View {
        Text(text)
            .font(.system(size: 12.5, weight: .medium))
            .foregroundStyle(pal.textColor)
            .multilineTextAlignment(.center)
            .padding(.horizontal, 24)
            .padding(.top, 58)
            .shadow(color: pal.bgColor.opacity(0.9), radius: 6)
            .transition(.opacity)
    }
}

// MARK: - App Lock (4-digit PIN, salted SHA-256)

struct AppLockView: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal
    @State private var entered = ""
    @State private var errorShake = 0
    @State private var wrong = false

    private let keys: [[String]] = [["1", "2", "3"], ["4", "5", "6"], ["7", "8", "9"], ["", "0", "⌫"]]

    var body: some View {
        ZStack {
            pal.bgColor.ignoresSafeArea()
            VStack(spacing: 20) {
                Spacer().frame(height: 40)
                BrandMarkView(state: .idle, size: 64)
                Text("Enter your PIN")
                    .font(.system(size: 20, weight: .bold))
                    .foregroundStyle(pal.textColor)
                HStack(spacing: 14) {
                    ForEach(0..<4, id: \.self) { i in
                        Circle()
                            .fill(i < entered.count ? pal.textColor : Color.clear)
                            .frame(width: 12, height: 12)
                            .overlay(Circle().stroke(pal.textColor.opacity(0.5), lineWidth: 1.2))
                    }
                }
                .offset(x: CGFloat(errorShake))
                Text(wrong ? "Wrong PIN — try again" : "Solar is locked")
                    .font(.system(size: 12.5))
                    .foregroundStyle(wrong ? pal.dangerColor : pal.mutedColor)
                Spacer()
                VStack(spacing: 14) {
                    ForEach(keys, id: \.self) { row in
                        HStack(spacing: 22) {
                            ForEach(row, id: \.self) { key in
                                if key.isEmpty {
                                    Color.clear.frame(width: 72, height: 72)
                                } else {
                                    Button {
                                        tap(key)
                                    } label: {
                                        Text(key)
                                            .font(.system(size: 26, weight: .medium))
                                            .foregroundStyle(pal.textColor)
                                            .frame(width: 72, height: 72)
                                            .background(pal.elevatedColor, in: Circle())
                                    }
                                    .buttonStyle(PressScaleButtonStyle(scale: 0.92))
                                }
                            }
                        }
                    }
                }
                Spacer().frame(height: 26)
            }
        }
    }

    private func tap(_ key: String) {
        SolarHaptic.tap()
        if key == "⌫" {
            if !entered.isEmpty { entered.removeLast() }
            wrong = false
            return
        }
        guard entered.count < 4 else { return }
        entered += key
        wrong = false
        if entered.count == 4 {
            if app.unlock(pin: entered) {
                SolarHaptic.success()
                entered = ""
            } else {
                SolarHaptic.warning()
                wrong = true
                withAnimation(.default) { errorShake = 10 }
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) { errorShake = -8 }
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.16) { errorShake = 0 }
                entered = ""
            }
        }
    }
}
