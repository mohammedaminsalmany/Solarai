// Solar for iOS 1.0.0 — the minimalist 4-tab bottom bar model (Chat · News · Ideas · Tasks)
// and the floating modal / page navigation rules, ported from Solar Android 3.4.7 TabBarLogic.kt.
import Foundation

public enum SolarTabs {
    public static let chat = "chat"
    public static let news = "news"
    public static let ideas = "ideas"
    public static let tasks = "tasks"

    public static let barHeight: Double = 54
    public static let fogZone: Double = 28
    public static let headerFog: Double = 28
    public static let frostedAlpha: Double = 0.86
    public static let inactiveTint = "#8E8E93"

    public struct Tab: Equatable, Sendable, Identifiable {
        public let id: String
        public let label: String
    }

    public static let all: [Tab] = [
        Tab(id: chat, label: "Chat"),
        Tab(id: news, label: "News"),
        Tab(id: ideas, label: "Ideas"),
        Tab(id: tasks, label: "Tasks")
    ]

    public static let ids: [String] = all.map(\.id)

    public static func isValid(_ tab: String?) -> Bool {
        guard let tab else { return false }
        return ids.contains(tab)
    }

    public static func normalize(_ tab: String?) -> String {
        isValid(tab) ? tab! : chat
    }

    public static func indexOf(_ tab: String?) -> Int {
        ids.firstIndex(of: normalize(tab)) ?? 0
    }

    public static func labelFor(_ tab: String?) -> String {
        all[indexOf(tab)].label
    }

    /// Pure visibility rule for the bottom bar: shown only on the four root tabs while no
    /// keyboard or full-screen surface covers them. (No tab dot anywhere — removed in 3.3.1.)
    public static func shouldShowTabBar(page: String = "chat",
                                       imeOpen: Bool = false,
                                       onboardingOpen: Bool = false,
                                       cameraOpen: Bool = false,
                                       historyOpen: Bool = false,
                                       inAppBrowserOpen: Bool = false,
                                       plusSheetOpen: Bool = false,
                                       splashVisible: Bool = false,
                                       appLockLocked: Bool = false) -> Bool {
        isValid(page) && page != "settings" && !imeOpen && !onboardingOpen && !cameraOpen && !historyOpen &&
            !inAppBrowserOpen && !plusSheetOpen && !splashVisible && !appLockLocked
    }
}

/// Full-screen Settings pages and their titles (Android pageTitle + SettingsNav).
public enum SolarPage {
    public static let chat = "chat"
    public static let news = "news"
    public static let ideas = "ideas"
    public static let tasks = "tasks"
    public static let settings = "settings"
    public static let memory = "memory"
    public static let notifications = "notifications"
    public static let browserSettings = "browser_settings"
    public static let voice = "voice"
    public static let appLock = "app_lock"
    public static let connectors = "connectors"
    public static let permissions = "permissions"
    public static let messagingChannels = "messaging_channels"
    public static let devices = "devices"
    public static let dataControls = "data_controls"
    public static let archivedChats = "archived_chats"
    public static let storageData = "storage_data"
    public static let helpSupport = "help_support"
    public static let legalInfo = "legal_info"
    public static let aboutSolar = "about_solar"

    public static let settingsPages: Set<String> = [
        settings, memory, notifications, browserSettings, voice, appLock, connectors, permissions,
        messagingChannels, devices, dataControls, archivedChats, storageData, helpSupport, legalInfo, aboutSolar
    ]

    public static func isFullScreenSettingsPage(_ page: String) -> Bool { settingsPages.contains(page) }

    public static func title(for page: String) -> String {
        switch page {
        case settings: return "Settings"
        case memory: return "Memory"
        case notifications: return "Notifications"
        case browserSettings: return "Browser"
        case voice: return "Voice"
        case appLock: return "App lock"
        case connectors: return "Connectors"
        case permissions: return "Permissions"
        case messagingChannels: return "Messaging channels"
        case devices: return "Devices"
        case dataControls: return "Data controls"
        case archivedChats: return "Archived chats"
        case storageData: return "Storage & data"
        case helpSupport: return "Help & support"
        case legalInfo: return "Legal info"
        case aboutSolar: return "About Solar"
        case news: return "News"
        case ideas: return "Ideas"
        case tasks: return "Tasks"
        default: return "Chat"
        }
    }
}
