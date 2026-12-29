// Solar for iOS 1.0.0 — core data models shared by SolarCore and the SwiftUI app:
// conversations, messages, sources, attachments, tasks, ideas, memories and settings.
import Foundation

public enum ChatRole: String, Codable, Sendable {
    case user
    case assistant
    case system
}

public struct MessageSource: Codable, Equatable, Hashable, Sendable, Identifiable {
    public var id: String { url }
    public var title: String
    public var url: String
    public var domain: String
    public var snippet: String

    public init(title: String, url: String, domain: String, snippet: String = "") {
        self.title = title
        self.url = url
        self.domain = domain
        self.snippet = snippet
    }
}

public struct AttachmentRef: Codable, Equatable, Sendable, Identifiable {
    public let id: UUID
    public var name: String
    public var kind: String              // "image" | "file"
    public var localPath: String
    public var mimeType: String
    public var byteSize: Int
    public var extractedText: String?

    public init(id: UUID = UUID(), name: String, kind: String, localPath: String, mimeType: String, byteSize: Int, extractedText: String? = nil) {
        self.id = id
        self.name = name
        self.kind = kind
        self.localPath = localPath
        self.mimeType = mimeType
        self.byteSize = byteSize
        self.extractedText = extractedText
    }

    public var isImage: Bool { kind == "image" }
}

public struct ChatMessage: Codable, Equatable, Sendable, Identifiable {
    public let id: UUID
    public var role: ChatRole
    public var content: String
    public var reasoning: String
    public var thinkMs: Int
    public var sources: [MessageSource]
    public var attachments: [AttachmentRef]
    public var replyToID: UUID?
    public var replyToSnippet: String?
    public var replyToRole: ChatRole?
    public var isError: Bool
    public var isStreaming: Bool
    public var isPinned: Bool
    public var weather: WeatherReport?
    public var createdAt: Date

    public init(id: UUID = UUID(),
                role: ChatRole,
                content: String,
                reasoning: String = "",
                thinkMs: Int = 0,
                sources: [MessageSource] = [],
                attachments: [AttachmentRef] = [],
                replyToID: UUID? = nil,
                replyToSnippet: String? = nil,
                replyToRole: ChatRole? = nil,
                isError: Bool = false,
                isStreaming: Bool = false,
                isPinned: Bool = false,
                weather: WeatherReport? = nil,
                createdAt: Date = Date()) {
        self.id = id
        self.role = role
        self.content = content
        self.reasoning = reasoning
        self.thinkMs = thinkMs
        self.sources = sources
        self.attachments = attachments
        self.replyToID = replyToID
        self.replyToSnippet = replyToSnippet
        self.replyToRole = replyToRole
        self.isError = isError
        self.isStreaming = isStreaming
        self.isPinned = isPinned
        self.weather = weather
        self.createdAt = createdAt
    }

    /// The text shown under the user's bubble (quoted-reply header stripped).
    public var shownUserText: String {
        TextUtil.splitReplyQuote(content).body
    }
}

public struct Conversation: Codable, Equatable, Sendable, Identifiable {
    public let id: UUID
    public var title: String
    public var messages: [ChatMessage]
    public var isPinned: Bool
    public var isArchived: Bool
    public var isAnonymous: Bool
    public var createdAt: Date
    public var updatedAt: Date

    public init(id: UUID = UUID(), title: String = "New chat", messages: [ChatMessage] = [], isPinned: Bool = false,
                isArchived: Bool = false, isAnonymous: Bool = false, createdAt: Date = Date(), updatedAt: Date = Date()) {
        self.id = id
        self.title = title
        self.messages = messages
        self.isPinned = isPinned
        self.isArchived = isArchived
        self.isAnonymous = isAnonymous
        self.createdAt = createdAt
        self.updatedAt = updatedAt
    }

    /// Date-group label for the History list ("Today", "Yesterday", "Earlier").
    public var historyBucket: String {
        let cal = Calendar.current
        if cal.isDateInToday(updatedAt) { return "Today" }
        if cal.isDateInYesterday(updatedAt) { return "Yesterday" }
        if let days = cal.dateComponents([.day], from: updatedAt, to: Date()).day, days < 7 { return "Previous 7 Days" }
        return "Older"
    }
}

public enum TaskPriority: String, Codable, CaseIterable, Sendable {
    case low
    case medium
    case high

    public var label: String {
        switch self {
        case .low: return "Low"
        case .medium: return "Medium"
        case .high: return "High"
        }
    }

    public var rank: Int {
        switch self {
        case .high: return 3
        case .medium: return 2
        case .low: return 1
        }
    }

    public static func normalize(_ raw: String?) -> TaskPriority {
        switch (raw ?? "").lowercased() {
        case "high", "urgent", "important": return .high
        case "low": return .low
        default: return .medium
        }
    }
}

public struct SolarTaskItem: Codable, Equatable, Sendable, Identifiable {
    public let id: UUID
    public var title: String
    public var notes: String
    public var priority: TaskPriority
    public var dueDate: Date?
    public var isCompleted: Bool
    public var createdAt: Date

    public init(id: UUID = UUID(), title: String, notes: String = "", priority: TaskPriority = .medium,
                dueDate: Date? = nil, isCompleted: Bool = false, createdAt: Date = Date()) {
        self.id = id
        self.title = title
        self.notes = notes
        self.priority = priority
        self.dueDate = dueDate
        self.isCompleted = isCompleted
        self.createdAt = createdAt
    }
}

public struct MemoryItem: Codable, Equatable, Sendable, Identifiable {
    public let id: UUID
    public var text: String
    public var kind: String      // "fact" | "summary"
    public var createdAt: Date

    public init(id: UUID = UUID(), text: String, kind: String = "fact", createdAt: Date = Date()) {
        self.id = id
        self.text = text
        self.kind = kind
        self.createdAt = createdAt
    }
}

/// A single OpenAI-compatible chat turn used by the engines (decoupled from UI models).
public struct AiTurn: Sendable, Equatable {
    public let role: String      // "system" | "user" | "assistant"
    public let content: String

    public init(role: String, content: String) {
        self.role = role
        self.content = content
    }
}

/// Persisted Solar settings — English-only UI, zero language pickers.
public struct SolarSettings: Codable, Equatable, Sendable {
    public var theme: String = "system"          // system | light | dark (follows the iOS appearance)
    public var weatherUnit: String = "c"         // c | f
    public var autoSpeak: Bool = false
    public var taskSounds: Bool = false
    public var voiceInput: Bool = true
    public var voiceAutoSend: Bool = false
    public var saveHistory: Bool = true
    public var autoScroll: Bool = true
    public var timestamps: Bool = false
    public var enterToSend: Bool = false
    public var collapseCode: Bool = true
    public var webSearch: Bool = true
    public var weatherCard: Bool = true
    public var memoryEnabled: Bool = true
    public var notificationsEnabled: Bool = false
    public var replyAlerts: Bool = false
    public var appLockEnabled: Bool = false
    public var pinHash: String = ""
    public var pinSalt: String = ""
    public var onboarded: Bool = false
    public var welcomeVersion: Int = 0
    public var customPrompt: String = ""
    public var dailyLimit: Int = 1000

    public init() {}

    public static let defaults = SolarSettings()

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        theme = try c.decodeIfPresent(String.self, forKey: .theme) ?? Self.defaults.theme
        weatherUnit = try c.decodeIfPresent(String.self, forKey: .weatherUnit) ?? Self.defaults.weatherUnit
        autoSpeak = try c.decodeIfPresent(Bool.self, forKey: .autoSpeak) ?? Self.defaults.autoSpeak
        taskSounds = try c.decodeIfPresent(Bool.self, forKey: .taskSounds) ?? Self.defaults.taskSounds
        voiceInput = try c.decodeIfPresent(Bool.self, forKey: .voiceInput) ?? Self.defaults.voiceInput
        voiceAutoSend = try c.decodeIfPresent(Bool.self, forKey: .voiceAutoSend) ?? Self.defaults.voiceAutoSend
        saveHistory = try c.decodeIfPresent(Bool.self, forKey: .saveHistory) ?? Self.defaults.saveHistory
        autoScroll = try c.decodeIfPresent(Bool.self, forKey: .autoScroll) ?? Self.defaults.autoScroll
        timestamps = try c.decodeIfPresent(Bool.self, forKey: .timestamps) ?? Self.defaults.timestamps
        enterToSend = try c.decodeIfPresent(Bool.self, forKey: .enterToSend) ?? Self.defaults.enterToSend
        collapseCode = try c.decodeIfPresent(Bool.self, forKey: .collapseCode) ?? Self.defaults.collapseCode
        webSearch = try c.decodeIfPresent(Bool.self, forKey: .webSearch) ?? Self.defaults.webSearch
        weatherCard = try c.decodeIfPresent(Bool.self, forKey: .weatherCard) ?? Self.defaults.weatherCard
        memoryEnabled = try c.decodeIfPresent(Bool.self, forKey: .memoryEnabled) ?? Self.defaults.memoryEnabled
        notificationsEnabled = try c.decodeIfPresent(Bool.self, forKey: .notificationsEnabled) ?? Self.defaults.notificationsEnabled
        replyAlerts = try c.decodeIfPresent(Bool.self, forKey: .replyAlerts) ?? Self.defaults.replyAlerts
        appLockEnabled = try c.decodeIfPresent(Bool.self, forKey: .appLockEnabled) ?? Self.defaults.appLockEnabled
        pinHash = try c.decodeIfPresent(String.self, forKey: .pinHash) ?? ""
        pinSalt = try c.decodeIfPresent(String.self, forKey: .pinSalt) ?? ""
        onboarded = try c.decodeIfPresent(Bool.self, forKey: .onboarded) ?? false
        welcomeVersion = try c.decodeIfPresent(Int.self, forKey: .welcomeVersion) ?? 0
        customPrompt = try c.decodeIfPresent(String.self, forKey: .customPrompt) ?? ""
        dailyLimit = try c.decodeIfPresent(Int.self, forKey: .dailyLimit) ?? 1000
    }
}

/// Whether the pure-white 4-step welcome flow must be shown (Android 3.2.2 WELCOME_VERSION = 5).
public enum WelcomeGate {
    public static let version = 5
    public static func needed(onboarded: Bool, welcomeVersionSeen: Int) -> Bool {
        !onboarded || welcomeVersionSeen < version
    }
}
