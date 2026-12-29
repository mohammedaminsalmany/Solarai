// Solar for macOS 6.0.0 — Core data models (mirrors Solar for Windows 6.0.0 Models.cs).
import Foundation

// MARK: - Decoding helpers (tolerant of older solar-data.json files)

extension KeyedDecodingContainer {
    /// Decodes a value, falling back to a default when the key is missing or has an unexpected type.
    func solarValue<T: Decodable>(_ key: Key, _ fallback: T) -> T {
        if let value = try? decodeIfPresent(T.self, forKey: key), let unwrapped = value {
            return unwrapped
        }
        return fallback
    }

    /// Decodes an optional value, returning nil when the key is missing or has an unexpected type.
    func solarOptional<T: Decodable>(_ key: Key) -> T? {
        (try? decodeIfPresent(T.self, forKey: key)) ?? nil
    }
}

// MARK: - Chat

public enum ChatRole: String, Codable, Sendable {
    case user, assistant, system
}

public struct SourceLink: Codable, Sendable, Identifiable, Hashable {
    public var title: String
    public var url: String
    public var publisher: String
    public var domain: String

    public var id: String { url.isEmpty ? title : url }

    public init(title: String = "", url: String = "", publisher: String = "", domain: String = "") {
        self.title = title
        self.url = url
        self.publisher = publisher
        self.domain = domain
    }

    enum CodingKeys: String, CodingKey { case title, url, publisher, domain }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        title = c.solarValue(.title, "")
        url = c.solarValue(.url, "")
        publisher = c.solarValue(.publisher, "")
        domain = c.solarValue(.domain, "")
    }
}

/// The borderless soft-gray Agent card shown inside a Chat response (an executed tool action or a
/// pending Allow once / Deny approval request).
public struct AgentCard: Codable, Sendable, Hashable, Identifiable {
    public var id: String { toolKey + "|" + action + "|" + title + "|" + status }
    /// action | approval
    public var kind: String
    public var toolKey: String
    /// task.add · task.done · task.list · memory.save · memory.forget · memory.list · device.snapshot · windows.launch · clipboard.read · browser.open · web.search · image.generate · files.read
    public var action: String
    public var title: String
    public var detail: String
    /// done | pending | denied | off | error | blocked
    public var status: String
    public var resultTitle: String
    public var resultDetail: String
    /// Serialized AgentRequest for pending approvals
    public var payload: String
    public var at: Date

    public init(kind: String = "action", toolKey: String = "", action: String = "", title: String = "",
                detail: String = "", status: String = "done", resultTitle: String = "",
                resultDetail: String = "", payload: String = "", at: Date = Date()) {
        self.kind = kind
        self.toolKey = toolKey
        self.action = action
        self.title = title
        self.detail = detail
        self.status = status
        self.resultTitle = resultTitle
        self.resultDetail = resultDetail
        self.payload = payload
        self.at = at
    }

    enum CodingKeys: String, CodingKey {
        case kind, toolKey, action, title, detail, status, resultTitle, resultDetail, payload, at
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        kind = c.solarValue(.kind, "action")
        toolKey = c.solarValue(.toolKey, "")
        action = c.solarValue(.action, "")
        title = c.solarValue(.title, "")
        detail = c.solarValue(.detail, "")
        status = c.solarValue(.status, "done")
        resultTitle = c.solarValue(.resultTitle, "")
        resultDetail = c.solarValue(.resultDetail, "")
        payload = c.solarValue(.payload, "")
        at = c.solarValue(.at, Date())
    }
}

public struct ChatMessage: Codable, Sendable, Identifiable {
    public var id: String
    public var role: ChatRole
    public var content: String
    public var at: Date
    public var offline: Bool
    public var attachmentName: String?
    public var attachmentSummary: String?
    public var replyQuote: String?
    public var sources: [SourceLink]
    public var weather: WeatherSnapshot?
    public var market: MarketSnapshot?
    public var fx: FxSnapshot?
    /// image | image-failed — raster AI images only
    public var artKind: String?
    /// "file:<path>" to the saved raster image (or a data:image/... url)
    public var artMark: String?
    public var artPrompt: String?
    public var artError: String?
    public var attachmentDataUrl: String?
    public var agent: AgentCard?
    /// Coding Studio card state: nil ordinary reply, "coding", "done" or "failed"
    public var codeStatus: String?
    public var codeProjectId: String?
    public var codeTitle: String?
    public var codeSummary: String?
    public var codeChips: [String]?
    public var codeError: String?
    /// Truthful error when every AI route is unreachable (drives the clear Retry card)
    public var aiError: String?

    public init(id: String = ChatMessage.newId(), role: ChatRole, content: String = "",
                at: Date = Date(), offline: Bool = false) {
        self.id = id
        self.role = role
        self.content = content
        self.at = at
        self.offline = offline
        self.sources = []
    }

    public static func newId() -> String {
        String(UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased().prefix(10))
    }

    enum CodingKeys: String, CodingKey {
        case id, role, content, at, offline, attachmentName, attachmentSummary, replyQuote, sources,
             weather, market, fx, artKind, artMark, artPrompt, artError, attachmentDataUrl, agent,
             codeStatus, codeProjectId, codeTitle, codeSummary, codeChips, codeError, aiError
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = c.solarValue(.id, ChatMessage.newId())
        role = c.solarValue(.role, .assistant)
        content = c.solarValue(.content, "")
        at = c.solarValue(.at, Date())
        offline = c.solarValue(.offline, false)
        attachmentName = c.solarOptional(.attachmentName)
        attachmentSummary = c.solarOptional(.attachmentSummary)
        replyQuote = c.solarOptional(.replyQuote)
        sources = c.solarValue(.sources, [])
        weather = c.solarOptional(.weather)
        market = c.solarOptional(.market)
        fx = c.solarOptional(.fx)
        artKind = c.solarOptional(.artKind)
        artMark = c.solarOptional(.artMark)
        artPrompt = c.solarOptional(.artPrompt)
        artError = c.solarOptional(.artError)
        attachmentDataUrl = c.solarOptional(.attachmentDataUrl)
        agent = c.solarOptional(.agent)
        codeStatus = c.solarOptional(.codeStatus)
        codeProjectId = c.solarOptional(.codeProjectId)
        codeTitle = c.solarOptional(.codeTitle)
        codeSummary = c.solarOptional(.codeSummary)
        codeChips = c.solarOptional(.codeChips)
        codeError = c.solarOptional(.codeError)
        aiError = c.solarOptional(.aiError)
    }
}

public struct Conversation: Codable, Sendable, Identifiable {
    public var id: String
    public var title: String
    public var createdAt: Date
    public var updatedAt: Date
    public var pinned: Bool
    public var messages: [ChatMessage]

    public init(id: String = String(UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased().prefix(10)),
                title: String = "New chat", createdAt: Date = Date(), updatedAt: Date = Date(),
                pinned: Bool = false, messages: [ChatMessage] = []) {
        self.id = id
        self.title = title
        self.createdAt = createdAt
        self.updatedAt = updatedAt
        self.pinned = pinned
        self.messages = messages
    }

    enum CodingKeys: String, CodingKey { case id, title, createdAt, updatedAt, pinned, messages }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = c.solarValue(.id, String(UUID().uuidString.prefix(10)))
        title = c.solarValue(.title, "New chat")
        createdAt = c.solarValue(.createdAt, Date())
        updatedAt = c.solarValue(.updatedAt, Date())
        pinned = c.solarValue(.pinned, false)
        messages = c.solarValue(.messages, [])
    }
}

// MARK: - Coding Studio

public struct CodingFile: Codable, Sendable, Identifiable, Hashable {
    public var id: String { name }
    public var name: String
    public var content: String
    public var language: String
    public var updatedAt: Date

    public init(name: String = "", content: String = "", language: String = "", updatedAt: Date = Date()) {
        self.name = name
        self.content = content
        self.language = language
        self.updatedAt = updatedAt
    }

    enum CodingKeys: String, CodingKey { case name, content, language, updatedAt }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        name = c.solarValue(.name, "")
        content = c.solarValue(.content, "")
        language = c.solarValue(.language, "")
        updatedAt = c.solarValue(.updatedAt, Date())
    }
}

public typealias CodeFile = CodingFile

public struct CodingProject: Codable, Sendable, Identifiable {
    public var id: String
    public var title: String
    public var prompt: String
    public var summary: String
    public var language: String
    public var entryFile: String
    public var createdAt: Date
    public var updatedAt: Date
    public var files: [CodingFile]
    public var messageId: String?

    public init(id: String = String(UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased().prefix(10)),
                title: String = "Untitled project", prompt: String = "", summary: String = "",
                language: String = "", entryFile: String = "", createdAt: Date = Date(),
                updatedAt: Date = Date(), files: [CodingFile] = [], messageId: String? = nil) {
        self.id = id
        self.title = title
        self.prompt = prompt
        self.summary = summary
        self.language = language
        self.entryFile = entryFile
        self.createdAt = createdAt
        self.updatedAt = updatedAt
        self.files = files
        self.messageId = messageId
    }

    enum CodingKeys: String, CodingKey {
        case id, title, prompt, summary, language, entryFile, createdAt, updatedAt, files, messageId
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = c.solarValue(.id, String(UUID().uuidString.prefix(10)))
        title = c.solarValue(.title, "Untitled project")
        prompt = c.solarValue(.prompt, "")
        summary = c.solarValue(.summary, "")
        language = c.solarValue(.language, "")
        entryFile = c.solarValue(.entryFile, "")
        createdAt = c.solarValue(.createdAt, Date())
        updatedAt = c.solarValue(.updatedAt, Date())
        files = c.solarValue(.files, [])
        messageId = c.solarOptional(.messageId)
    }
}

// MARK: - Tasks · Memory · Logs · Browser

public enum TaskPriority: String, Codable, Sendable, CaseIterable {
    case low, medium, high
}

public struct TaskItem: Codable, Sendable, Identifiable {
    public var id: String
    public var title: String
    public var notes: String
    public var priority: TaskPriority
    public var due: Date?
    public var done: Bool
    public var createdAt: Date

    public init(id: String = String(UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased().prefix(10)),
                title: String = "", notes: String = "", priority: TaskPriority = .medium,
                due: Date? = nil, done: Bool = false, createdAt: Date = Date()) {
        self.id = id
        self.title = title
        self.notes = notes
        self.priority = priority
        self.due = due
        self.done = done
        self.createdAt = createdAt
    }

    enum CodingKeys: String, CodingKey { case id, title, notes, priority, due, done, createdAt }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = c.solarValue(.id, String(UUID().uuidString.prefix(10)))
        title = c.solarValue(.title, "")
        notes = c.solarValue(.notes, "")
        priority = c.solarValue(.priority, .medium)
        due = c.solarOptional(.due)
        done = c.solarValue(.done, false)
        createdAt = c.solarValue(.createdAt, Date())
    }
}

public typealias TodoTask = TaskItem

public struct MemoryItem: Codable, Sendable, Identifiable {
    public var id: String
    public var text: String
    /// manual | chat
    public var source: String
    public var createdAt: Date

    public init(id: String = String(UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased().prefix(10)),
                text: String = "", source: String = "manual", createdAt: Date = Date()) {
        self.id = id
        self.text = text
        self.source = source
        self.createdAt = createdAt
    }

    enum CodingKeys: String, CodingKey { case id, text, source, createdAt }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = c.solarValue(.id, String(UUID().uuidString.prefix(10)))
        text = c.solarValue(.text, "")
        source = c.solarValue(.source, "manual")
        createdAt = c.solarValue(.createdAt, Date())
    }
}

public typealias MemoryEntry = MemoryItem

public struct AgentActivityItem: Codable, Sendable, Identifiable {
    public var id: String { "\(at.timeIntervalSince1970)-\(toolKey)-\(title)" }
    public var at: Date
    public var toolKey: String
    public var title: String
    public var detail: String
    /// done | denied | off | pending | error | blocked
    public var status: String

    public init(at: Date = Date(), toolKey: String = "", title: String = "", detail: String = "", status: String = "done") {
        self.at = at
        self.toolKey = toolKey
        self.title = title
        self.detail = detail
        self.status = status
    }

    enum CodingKeys: String, CodingKey { case at, toolKey, title, detail, status }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        at = c.solarValue(.at, Date())
        toolKey = c.solarValue(.toolKey, "")
        title = c.solarValue(.title, "")
        detail = c.solarValue(.detail, "")
        status = c.solarValue(.status, "done")
    }
}

public typealias AgentLogEntry = AgentActivityItem

public struct BrowserLogEntry: Codable, Sendable, Identifiable {
    public var id: String { "\(timestamp.timeIntervalSince1970)-\(action)-\(decision)" }
    public var timestamp: Date
    public var action: String
    public var target: String
    /// Allowed | Asked | Denied | Blocked
    public var decision: String
    public var detail: String

    public init(timestamp: Date = Date(), action: String = "", target: String = "", decision: String = "Allowed", detail: String = "") {
        self.timestamp = timestamp
        self.action = action
        self.target = target
        self.decision = decision
        self.detail = detail
    }

    enum CodingKeys: String, CodingKey { case timestamp, action, target, decision, detail }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        timestamp = c.solarValue(.timestamp, Date())
        action = c.solarValue(.action, "")
        target = c.solarValue(.target, "")
        decision = c.solarValue(.decision, "Allowed")
        detail = c.solarValue(.detail, "")
    }
}

public struct BrowserBookmark: Codable, Sendable, Identifiable, Hashable {
    public var id: String
    public var title: String
    public var url: String
    public var addedAt: Date

    public init(id: String = String(UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased().prefix(10)),
                title: String = "", url: String = "", addedAt: Date = Date()) {
        self.id = id
        self.title = title
        self.url = url
        self.addedAt = addedAt
    }

    enum CodingKeys: String, CodingKey { case id, title, url, addedAt }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = c.solarValue(.id, String(UUID().uuidString.prefix(10)))
        title = c.solarValue(.title, "")
        url = c.solarValue(.url, "")
        addedAt = c.solarValue(.addedAt, Date())
    }
}

public typealias Bookmark = BrowserBookmark

public struct BrowserHistoryEntry: Codable, Sendable, Identifiable, Hashable {
    public var id: String
    public var url: String
    public var title: String
    public var visitedAt: Date

    public init(id: String = String(UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased().prefix(10)),
                url: String = "", title: String = "", visitedAt: Date = Date()) {
        self.id = id
        self.url = url
        self.title = title
        self.visitedAt = visitedAt
    }

    enum CodingKeys: String, CodingKey { case id, url, title, visitedAt }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = c.solarValue(.id, String(UUID().uuidString.prefix(10)))
        url = c.solarValue(.url, "")
        title = c.solarValue(.title, "")
        visitedAt = c.solarValue(.visitedAt, Date())
    }
}

public struct BrowserDownloadItem: Codable, Sendable, Identifiable {
    public var id: String
    public var fileName: String
    public var url: String
    public var path: String
    public var totalBytes: Int64
    public var receivedBytes: Int64
    /// downloading | completed | canceled | failed
    public var status: String
    public var error: String
    public var startedAt: Date
    public var completedAt: Date?

    public var progressPercent: Double {
        if status == "completed" { return 100 }
        guard totalBytes > 0 else { return 0 }
        return min(100, max(0, Double(receivedBytes) * 100.0 / Double(totalBytes)))
    }

    public init(id: String = String(UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased().prefix(10)),
                fileName: String = "", url: String = "", path: String = "", totalBytes: Int64 = 0,
                receivedBytes: Int64 = 0, status: String = "downloading", error: String = "",
                startedAt: Date = Date(), completedAt: Date? = nil) {
        self.id = id
        self.fileName = fileName
        self.url = url
        self.path = path
        self.totalBytes = totalBytes
        self.receivedBytes = receivedBytes
        self.status = status
        self.error = error
        self.startedAt = startedAt
        self.completedAt = completedAt
    }

    enum CodingKeys: String, CodingKey {
        case id, fileName, url, path, totalBytes, receivedBytes, status, error, startedAt, completedAt
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = c.solarValue(.id, String(UUID().uuidString.prefix(10)))
        fileName = c.solarValue(.fileName, "")
        url = c.solarValue(.url, "")
        path = c.solarValue(.path, "")
        totalBytes = c.solarValue(.totalBytes, Int64(0))
        receivedBytes = c.solarValue(.receivedBytes, Int64(0))
        status = c.solarValue(.status, "downloading")
        error = c.solarValue(.error, "")
        startedAt = c.solarValue(.startedAt, Date())
        completedAt = c.solarOptional(.completedAt)
    }
}

public typealias DownloadItem = BrowserDownloadItem

public struct BrowserSuggestion: Sendable, Identifiable, Hashable {
    /// bookmark | history | search
    public var kind: String
    public var title: String
    public var url: String
    public var subtitle: String
    public var id: String { kind + "|" + url }

    public init(kind: String = "history", title: String = "", url: String = "", subtitle: String = "") {
        self.kind = kind
        self.title = title
        self.url = url
        self.subtitle = subtitle
    }
}

/// One live tab of the native Solar Browser window (WKWebView state lives in BrowserWindowView).
public struct BrowserTab: Sendable, Identifiable, Hashable {
    public var id: String
    public var url: String
    public var title: String
    public var isPrivate: Bool
    public var isLoading: Bool
    public var canGoBack: Bool
    public var canGoForward: Bool
    public var faviconURL: String?

    public init(id: String = String(UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased().prefix(10)),
                url: String = "", title: String = "New Tab", isPrivate: Bool = false,
                isLoading: Bool = false, canGoBack: Bool = false, canGoForward: Bool = false,
                faviconURL: String? = nil) {
        self.id = id
        self.url = url
        self.title = title
        self.isPrivate = isPrivate
        self.isLoading = isLoading
        self.canGoBack = canGoBack
        self.canGoForward = canGoForward
        self.faviconURL = faviconURL
    }
}

/// A policy verdict for a URL or Browser Control action: Allowed, Asked (needs the Chat approval card) or Blocked.
public struct BrowserPolicy: Codable, Sendable, Hashable {
    public var decision: String
    public var reason: String
    public var url: String
    public var permissionKey: String

    public init(decision: String = BrowserControlService.blocked, reason: String = "", url: String = "", permissionKey: String = "") {
        self.decision = decision
        self.reason = reason
        self.url = url
        self.permissionKey = permissionKey
    }

    public var allowed: Bool { decision == BrowserControlService.allowed }
    public var needsApproval: Bool { decision == BrowserControlService.asked }
    public var isBlocked: Bool { decision == BrowserControlService.blocked }
}

// MARK: - Usage · Recent files · Attachments

public struct RecentFile: Codable, Sendable, Identifiable, Hashable {
    public var id: String { path + "|" + name }
    public var name: String
    public var path: String
    public var kind: String
    public var at: Date
    public var size: Int64

    public init(name: String = "", path: String = "", kind: String = "", at: Date = Date(), size: Int64 = 0) {
        self.name = name
        self.path = path
        self.kind = kind
        self.at = at
        self.size = size
    }
}

public struct UsageRecord: Codable, Sendable, Identifiable, Hashable {
    public var id: String { kind + "|" + at.timeIntervalSince1970.description }
    public var kind: String
    public var units: Int
    public var at: Date

    public init(kind: String = "", units: Int = 1, at: Date = Date()) {
        self.kind = kind
        self.units = units
        self.at = at
    }
}

public struct UsageState: Codable, Sendable {
    public var dayKey: String
    public var unitsUsed: Int
    public var nextReset: Date
    public var today: [UsageRecord]

    public init(dayKey: String = "", unitsUsed: Int = 0, nextReset: Date = Date(), today: [UsageRecord] = []) {
        self.dayKey = dayKey
        self.unitsUsed = unitsUsed
        self.nextReset = nextReset
        self.today = today
    }

    enum CodingKeys: String, CodingKey { case dayKey, unitsUsed, nextReset, today }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        dayKey = c.solarValue(.dayKey, "")
        unitsUsed = c.solarValue(.unitsUsed, 0)
        nextReset = c.solarValue(.nextReset, Date())
        today = c.solarValue(.today, [])
    }
}

public struct AttachmentInfo: Sendable, Identifiable {
    public var id: String { path + name }
    public var name: String
    public var path: String
    public var kind: String
    public var size: Int64
    public var summary: String
    public var text: String?
    public var width: Int?
    public var height: Int?
    public var dataUrl: String?
    public var visionText: String?
    public var isImage: Bool
    public var bytes: Data?

    public init(name: String = "", path: String = "", kind: String = "", size: Int64 = 0,
                summary: String = "", text: String? = nil, width: Int? = nil, height: Int? = nil,
                dataUrl: String? = nil, visionText: String? = nil, isImage: Bool = false, bytes: Data? = nil) {
        self.name = name
        self.path = path
        self.kind = kind
        self.size = size
        self.summary = summary
        self.text = text
        self.width = width
        self.height = height
        self.dataUrl = dataUrl
        self.visionText = visionText
        self.isImage = isImage
        self.bytes = bytes
    }
}

// MARK: - Settings & App data

public struct AppSettings: Codable, Sendable {
    /// light | dark | system
    public var theme: String = "light"
    public var zoom: Double = 0.90
    public var windowSize: String = "default"
    public var alwaysOnTop: Bool = false
    public var compactMode: Bool = false
    public var coldStartNewChat: Bool = false
    public var sidebarOpen: Bool = true
    public var sidebarWidth: Double = 258
    public var inspectorWidth: Double = 300
    public var inspectorOpen: Bool = false
    public var searchEnabled: Bool = true
    public var voiceRate: String = "1.0"
    public var voiceNeural: Bool = true
    public var voicePitch: Int = 0
    public var voiceSpeed: Int = 0
    public var taskSounds: Bool = false
    public var pinHash: String = ""
    public var pinSalt: String = ""
    public var anonymous: Bool = false
    public var weatherPlace: String = "New York"
    public var weatherUnits: String = "c"
    public var dailyLimit: Int = 1000
    public var readerPermission: String = ""
    public var hasSeenIntroVideo: Bool = false
    public var hasSeenWelcome: Bool = false
    /// Master switch for the real AI Agent tools inside Chat (6.0.0: ON by default)
    public var agentMode: Bool = true
    /// Per-tool permission: tool key → "allow" | "ask" | "off"
    public var agentPermissions: [String: String] = [:]
    // Device integration switches
    public var startWithWindows: Bool = false
    public var keepPcAwake: Bool = false
    public var desktopNotifications: Bool = true
    public var clipboardAccess: Bool = true
    // Browser Control System
    public var browserControlEnabled: Bool = true
    public var browserOpenLinksInSolar: Bool = true
    public var browserRememberBounds: Bool = true
    public var browserStrictHttps: Bool = true
    public var browserSafeBrowsing: Bool = true
    public var browserPermissionOpenLinks: String = "allow"
    public var browserPermissionReadContent: String = "ask"
    public var browserPermissionClickFill: String = "ask"
    public var browserPermissionDownloads: String = "ask"
    public var browserAllowedDomains: [String] = []
    public var browserBlockedDomains: [String] = []
    public var browserWindowWidth: Double = 1120
    public var browserWindowHeight: Double = 740
    public var browserWindowX: Double?
    public var browserWindowY: Double?
    public var browserWindowMaximized: Bool = false
    // Full desktop browser chrome
    public var browserBookmarksBarVisible: Bool = true
    public var browserZoomPercent: Int = 100
    public var browserHomeUrl: String = ""
    // Coding Studio window
    public var codingWindowWidth: Double = 1280
    public var codingWindowHeight: Double = 800
    public var codingWindowX: Double?
    public var codingWindowY: Double?
    public var codingWindowMaximized: Bool = false

    public init() {}

    enum CodingKeys: String, CodingKey {
        case theme, zoom, windowSize, alwaysOnTop, compactMode, coldStartNewChat, sidebarOpen,
             sidebarWidth, inspectorWidth, inspectorOpen, searchEnabled, voiceRate, voiceNeural,
             voicePitch, voiceSpeed, taskSounds, pinHash, pinSalt, anonymous, weatherPlace,
             weatherUnits, dailyLimit, readerPermission, hasSeenIntroVideo, hasSeenWelcome,
             agentMode, agentPermissions, startWithWindows, keepPcAwake, desktopNotifications,
             clipboardAccess, browserControlEnabled, browserOpenLinksInSolar, browserRememberBounds,
             browserStrictHttps, browserSafeBrowsing, browserPermissionOpenLinks,
             browserPermissionReadContent, browserPermissionClickFill, browserPermissionDownloads,
             browserAllowedDomains, browserBlockedDomains, browserWindowWidth, browserWindowHeight,
             browserWindowX, browserWindowY, browserWindowMaximized, browserBookmarksBarVisible,
             browserZoomPercent, browserHomeUrl, codingWindowWidth, codingWindowHeight,
             codingWindowX, codingWindowY, codingWindowMaximized
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        theme = c.solarValue(.theme, "light")
        zoom = c.solarValue(.zoom, 0.90)
        windowSize = c.solarValue(.windowSize, "default")
        alwaysOnTop = c.solarValue(.alwaysOnTop, false)
        compactMode = c.solarValue(.compactMode, false)
        coldStartNewChat = c.solarValue(.coldStartNewChat, false)
        sidebarOpen = c.solarValue(.sidebarOpen, true)
        sidebarWidth = c.solarValue(.sidebarWidth, 258)
        inspectorWidth = c.solarValue(.inspectorWidth, 300)
        inspectorOpen = c.solarValue(.inspectorOpen, false)
        searchEnabled = c.solarValue(.searchEnabled, true)
        voiceRate = c.solarValue(.voiceRate, "1.0")
        voiceNeural = c.solarValue(.voiceNeural, true)
        voicePitch = c.solarValue(.voicePitch, 0)
        voiceSpeed = c.solarValue(.voiceSpeed, 0)
        taskSounds = c.solarValue(.taskSounds, false)
        pinHash = c.solarValue(.pinHash, "")
        pinSalt = c.solarValue(.pinSalt, "")
        anonymous = c.solarValue(.anonymous, false)
        weatherPlace = c.solarValue(.weatherPlace, "New York")
        weatherUnits = c.solarValue(.weatherUnits, "c")
        dailyLimit = c.solarValue(.dailyLimit, 1000)
        readerPermission = c.solarValue(.readerPermission, "")
        hasSeenIntroVideo = c.solarValue(.hasSeenIntroVideo, false)
        hasSeenWelcome = c.solarValue(.hasSeenWelcome, false)
        agentMode = c.solarValue(.agentMode, true)
        agentPermissions = c.solarValue(.agentPermissions, [:])
        startWithWindows = c.solarValue(.startWithWindows, false)
        keepPcAwake = c.solarValue(.keepPcAwake, false)
        desktopNotifications = c.solarValue(.desktopNotifications, true)
        clipboardAccess = c.solarValue(.clipboardAccess, true)
        browserControlEnabled = c.solarValue(.browserControlEnabled, true)
        browserOpenLinksInSolar = c.solarValue(.browserOpenLinksInSolar, true)
        browserRememberBounds = c.solarValue(.browserRememberBounds, true)
        browserStrictHttps = c.solarValue(.browserStrictHttps, true)
        browserSafeBrowsing = c.solarValue(.browserSafeBrowsing, true)
        browserPermissionOpenLinks = c.solarValue(.browserPermissionOpenLinks, "allow")
        browserPermissionReadContent = c.solarValue(.browserPermissionReadContent, "ask")
        browserPermissionClickFill = c.solarValue(.browserPermissionClickFill, "ask")
        browserPermissionDownloads = c.solarValue(.browserPermissionDownloads, "ask")
        browserAllowedDomains = c.solarValue(.browserAllowedDomains, [])
        browserBlockedDomains = c.solarValue(.browserBlockedDomains, [])
        browserWindowWidth = c.solarValue(.browserWindowWidth, 1120)
        browserWindowHeight = c.solarValue(.browserWindowHeight, 740)
        browserWindowX = c.solarOptional(.browserWindowX)
        browserWindowY = c.solarOptional(.browserWindowY)
        browserWindowMaximized = c.solarValue(.browserWindowMaximized, false)
        browserBookmarksBarVisible = c.solarValue(.browserBookmarksBarVisible, true)
        browserZoomPercent = c.solarValue(.browserZoomPercent, 100)
        browserHomeUrl = c.solarValue(.browserHomeUrl, "")
        codingWindowWidth = c.solarValue(.codingWindowWidth, 1280)
        codingWindowHeight = c.solarValue(.codingWindowHeight, 800)
        codingWindowX = c.solarOptional(.codingWindowX)
        codingWindowY = c.solarOptional(.codingWindowY)
        codingWindowMaximized = c.solarValue(.codingWindowMaximized, false)
    }
}

public struct AppData: Codable, Sendable {
    /// Schema 6 turns every Chat mode & feature ON by default (migration in SolarStore.load).
    public var schema: Int = 6
    /// True once the one-time "all Chat modes & features ON" migration has run on this data file.
    public var modesV6: Bool = false
    public var settings: AppSettings = AppSettings()
    public var conversations: [Conversation] = []
    public var activeChatId: String?
    public var tasks: [TaskItem] = []
    public var memories: [MemoryItem] = []
    public var pinnedIdeas: [String] = []
    public var connectors: [String: Bool] = [:]
    public var usage: UsageState = UsageState()
    public var recentFiles: [RecentFile] = []
    public var lastWeather: WeatherSnapshot?
    public var lastNews: [NewsArticleCache] = []
    public var lastBackupAt: Date?
    public var agentLog: [AgentActivityItem] = []
    public var browserLog: [BrowserLogEntry] = []
    public var browserBookmarks: [Bookmark] = []
    public var browserHistory: [BrowserHistoryEntry] = []
    public var browserDownloads: [BrowserDownloadItem] = []
    public var projects: [CodingProject] = []

    public init() {}

    enum CodingKeys: String, CodingKey {
        case schema, modesV6, settings, conversations, activeChatId, tasks, memories, pinnedIdeas,
             connectors, usage, recentFiles, lastWeather, lastNews, lastBackupAt, agentLog,
             browserLog, browserBookmarks, browserHistory, browserDownloads, projects
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        schema = c.solarValue(.schema, 6)
        modesV6 = c.solarValue(.modesV6, false)
        settings = c.solarValue(.settings, AppSettings())
        conversations = c.solarValue(.conversations, [])
        activeChatId = c.solarOptional(.activeChatId)
        tasks = c.solarValue(.tasks, [])
        memories = c.solarValue(.memories, [])
        pinnedIdeas = c.solarValue(.pinnedIdeas, [])
        connectors = c.solarValue(.connectors, [:])
        usage = c.solarValue(.usage, UsageState())
        recentFiles = c.solarValue(.recentFiles, [])
        lastWeather = c.solarOptional(.lastWeather)
        lastNews = c.solarValue(.lastNews, [])
        lastBackupAt = c.solarOptional(.lastBackupAt)
        agentLog = c.solarValue(.agentLog, [])
        browserLog = c.solarValue(.browserLog, [])
        browserBookmarks = c.solarValue(.browserBookmarks, [])
        browserHistory = c.solarValue(.browserHistory, [])
        browserDownloads = c.solarValue(.browserDownloads, [])
        projects = c.solarValue(.projects, [])
    }
}

// MARK: - Weather

public struct WeatherCurrent: Codable, Sendable {
    public var tempC: Double = 0
    public var feelsC: Double = 0
    public var humidity: Int = 0
    public var windKmh: Double = 0
    public var windDir: Int = 0
    public var precipMm: Double = 0
    public var uv: Double = 0
    public var weatherCode: Int = 0
    public var isDay: Bool = true
    public var pressureHpa: Double = 0
    public var localTime: Date = Date()

    public init() {}

    enum CodingKeys: String, CodingKey {
        case tempC, feelsC, humidity, windKmh, windDir, precipMm, uv, weatherCode, isDay, pressureHpa, localTime
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        tempC = c.solarValue(.tempC, 0)
        feelsC = c.solarValue(.feelsC, 0)
        humidity = c.solarValue(.humidity, 0)
        windKmh = c.solarValue(.windKmh, 0)
        windDir = c.solarValue(.windDir, 0)
        precipMm = c.solarValue(.precipMm, 0)
        uv = c.solarValue(.uv, 0)
        weatherCode = c.solarValue(.weatherCode, 0)
        isDay = c.solarValue(.isDay, true)
        pressureHpa = c.solarValue(.pressureHpa, 0)
        localTime = c.solarValue(.localTime, Date())
    }
}

public struct HourlyPoint: Codable, Sendable, Identifiable {
    public var id: String { "\(time.timeIntervalSince1970)-\(code)" }
    public var time: Date
    public var tempC: Double
    public var precipProb: Double
    public var windKmh: Double
    public var windDir: Int
    public var code: Int
    public var isDay: Bool

    public init(time: Date = Date(), tempC: Double = 0, precipProb: Double = 0, windKmh: Double = 0,
                windDir: Int = 0, code: Int = 0, isDay: Bool = true) {
        self.time = time
        self.tempC = tempC
        self.precipProb = precipProb
        self.windKmh = windKmh
        self.windDir = windDir
        self.code = code
        self.isDay = isDay
    }

    enum CodingKeys: String, CodingKey { case time, tempC, precipProb, windKmh, windDir, code, isDay }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        time = c.solarValue(.time, Date())
        tempC = c.solarValue(.tempC, 0)
        precipProb = c.solarValue(.precipProb, 0)
        windKmh = c.solarValue(.windKmh, 0)
        windDir = c.solarValue(.windDir, 0)
        code = c.solarValue(.code, 0)
        isDay = c.solarValue(.isDay, true)
    }
}

public struct DailyPoint: Codable, Sendable, Identifiable {
    public var id: String { "\(date.timeIntervalSince1970)" }
    public var date: Date
    public var maxC: Double
    public var minC: Double
    public var code: Int
    public var precipProb: Double
    public var uv: Double
    public var sunrise: String
    public var sunset: String

    public init(date: Date = Date(), maxC: Double = 0, minC: Double = 0, code: Int = 0,
                precipProb: Double = 0, uv: Double = 0, sunrise: String = "", sunset: String = "") {
        self.date = date
        self.maxC = maxC
        self.minC = minC
        self.code = code
        self.precipProb = precipProb
        self.uv = uv
        self.sunrise = sunrise
        self.sunset = sunset
    }

    enum CodingKeys: String, CodingKey { case date, maxC, minC, code, precipProb, uv, sunrise, sunset }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        date = c.solarValue(.date, Date())
        maxC = c.solarValue(.maxC, 0)
        minC = c.solarValue(.minC, 0)
        code = c.solarValue(.code, 0)
        precipProb = c.solarValue(.precipProb, 0)
        uv = c.solarValue(.uv, 0)
        sunrise = c.solarValue(.sunrise, "")
        sunset = c.solarValue(.sunset, "")
    }
}

public struct AirQuality: Codable, Sendable {
    public var usAqi: Double
    public var pm25: Double
    public var pm10: Double
    public var europeanAqi: Double?
    public var category: String

    public init(usAqi: Double = 0, pm25: Double = 0, pm10: Double = 0, europeanAqi: Double? = nil, category: String = "") {
        self.usAqi = usAqi
        self.pm25 = pm25
        self.pm10 = pm10
        self.europeanAqi = europeanAqi
        self.category = category
    }

    enum CodingKeys: String, CodingKey { case usAqi, pm25, pm10, europeanAqi, category }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        usAqi = c.solarValue(.usAqi, 0)
        pm25 = c.solarValue(.pm25, 0)
        pm10 = c.solarValue(.pm10, 0)
        europeanAqi = c.solarOptional(.europeanAqi)
        category = c.solarValue(.category, "")
    }
}

public struct WeatherSnapshot: Codable, Sendable {
    public var placeName: String = ""
    public var admin: String = ""
    public var country: String = ""
    public var lat: Double = 0
    public var lon: Double = 0
    public var current: WeatherCurrent = WeatherCurrent()
    public var hours: [HourlyPoint] = []
    public var days: [DailyPoint] = []
    public var air: AirQuality?
    public var fetchedAt: Date = Date()
    public var source: String = "Open-Meteo"
    public var live: Bool = true

    public init() {}

    enum CodingKeys: String, CodingKey {
        case placeName, admin, country, lat, lon, current, hours, days, air, fetchedAt, source, live
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        placeName = c.solarValue(.placeName, "")
        admin = c.solarValue(.admin, "")
        country = c.solarValue(.country, "")
        lat = c.solarValue(.lat, 0)
        lon = c.solarValue(.lon, 0)
        current = c.solarValue(.current, WeatherCurrent())
        hours = c.solarValue(.hours, [])
        days = c.solarValue(.days, [])
        air = c.solarOptional(.air)
        fetchedAt = c.solarValue(.fetchedAt, Date())
        source = c.solarValue(.source, "Open-Meteo")
        live = c.solarValue(.live, true)
    }
}

public struct PlaceSuggestion: Sendable, Hashable {
    public var name: String
    public var admin1: String
    public var country: String
    public var lat: Double
    public var lon: Double
    public var timezone: String
}

// MARK: - Markets · FX

public struct MarketQuote: Codable, Sendable, Identifiable, Hashable {
    public var id: String { key }
    /// sp500 · nasdaq · dow · aapl · nvda · btc
    public var key: String = ""
    /// ^GSPC · ^IXIC · ^DJI · AAPL · NVDA · BTC-USD
    public var symbol: String = ""
    public var name: String = ""
    public var price: Double = 0
    public var previousClose: Double = 0
    public var change: Double = 0
    public var changePercent: Double = 0
    public var spark: [Double] = []
    public var quoteTime: Date = Date()
    public var currency: String = "USD"
    public var quoteUrl: String = ""

    public init() {}

    enum CodingKeys: String, CodingKey {
        case key, symbol, name, price, previousClose, change, changePercent, spark, quoteTime, currency, quoteUrl
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        key = c.solarValue(.key, "")
        symbol = c.solarValue(.symbol, "")
        name = c.solarValue(.name, "")
        price = c.solarValue(.price, 0)
        previousClose = c.solarValue(.previousClose, 0)
        change = c.solarValue(.change, 0)
        changePercent = c.solarValue(.changePercent, 0)
        spark = c.solarValue(.spark, [])
        quoteTime = c.solarValue(.quoteTime, Date())
        currency = c.solarValue(.currency, "USD")
        quoteUrl = c.solarValue(.quoteUrl, "")
    }
}

public struct MarketSnapshot: Codable, Sendable {
    public var quotes: [MarketQuote] = []
    public var fetchedAt: Date = Date()
    public var live: Bool = false
    public var source: String = "Yahoo Finance"
    public var error: String = ""
    public var ok: Bool { !quotes.isEmpty }

    public init() {}

    enum CodingKeys: String, CodingKey { case quotes, fetchedAt, live, source, error }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        quotes = c.solarValue(.quotes, [])
        fetchedAt = c.solarValue(.fetchedAt, Date())
        live = c.solarValue(.live, false)
        source = c.solarValue(.source, "Yahoo Finance")
        error = c.solarValue(.error, "")
    }
}

public struct FxQuote: Codable, Sendable, Identifiable, Hashable {
    public var id: String { key }
    /// eurusd · gbpusd · usdjpy · usdchf · usdcad · usdaud
    public var key: String = ""
    public var symbol: String = ""
    public var name: String = ""
    public var base: String = ""
    public var quote: String = ""
    public var price: Double = 0
    public var previousClose: Double = 0
    public var change: Double = 0
    public var hasChange: Bool = false
    public var changePercent: Double = 0
    public var spark: [Double] = []
    public var quoteTime: Date = Date()
    public var source: String = "Yahoo Finance"
    public var quoteUrl: String = ""

    public init() {}

    enum CodingKeys: String, CodingKey {
        case key, symbol, name, base, quote, price, previousClose, change, hasChange,
             changePercent, spark, quoteTime, source, quoteUrl
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        key = c.solarValue(.key, "")
        symbol = c.solarValue(.symbol, "")
        name = c.solarValue(.name, "")
        base = c.solarValue(.base, "")
        quote = c.solarValue(.quote, "")
        price = c.solarValue(.price, 0)
        previousClose = c.solarValue(.previousClose, 0)
        change = c.solarValue(.change, 0)
        hasChange = c.solarValue(.hasChange, false)
        changePercent = c.solarValue(.changePercent, 0)
        spark = c.solarValue(.spark, [])
        quoteTime = c.solarValue(.quoteTime, Date())
        source = c.solarValue(.source, "Yahoo Finance")
        quoteUrl = c.solarValue(.quoteUrl, "")
    }
}

public struct FxSnapshot: Codable, Sendable {
    public var quotes: [FxQuote] = []
    public var fetchedAt: Date = Date()
    public var live: Bool = false
    public var source: String = "Yahoo Finance"
    public var error: String = ""
    public var ok: Bool { !quotes.isEmpty }

    public init() {}

    enum CodingKeys: String, CodingKey { case quotes, fetchedAt, live, source, error }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        quotes = c.solarValue(.quotes, [])
        fetchedAt = c.solarValue(.fetchedAt, Date())
        live = c.solarValue(.live, false)
        source = c.solarValue(.source, "Yahoo Finance")
        error = c.solarValue(.error, "")
    }
}

// MARK: - News

public struct NewsArticle: Codable, Sendable, Identifiable, Hashable {
    public var id: String = ""
    public var title: String = ""
    public var summary: String = ""
    public var url: String = ""
    public var publisher: String = ""
    public var feedId: String = ""
    public var category: String = "top"
    public var region: String = "global"
    public var published: Date?
    public var imageUrl: String?
    public var domain: String?
    public var content: String = ""
    public var author: String?

    public init() {}

    enum CodingKeys: String, CodingKey {
        case id, title, summary, url, publisher, feedId, category, region, published, imageUrl, domain, content, author
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = c.solarValue(.id, "")
        title = c.solarValue(.title, "")
        summary = c.solarValue(.summary, "")
        url = c.solarValue(.url, "")
        publisher = c.solarValue(.publisher, "")
        feedId = c.solarValue(.feedId, "")
        category = c.solarValue(.category, "top")
        region = c.solarValue(.region, "global")
        published = c.solarOptional(.published)
        imageUrl = c.solarOptional(.imageUrl)
        domain = c.solarOptional(.domain)
        content = c.solarValue(.content, "")
        author = c.solarOptional(.author)
    }
}

public struct NewsArticleCache: Codable, Sendable {
    public var id: String = ""
    public var title: String = ""
    public var summary: String = ""
    public var url: String = ""
    public var publisher: String = ""
    public var feedId: String = ""
    public var category: String = ""
    public var region: String = ""
    public var published: Date?
    public var imageUrl: String?
    public var domain: String?

    public init(article: NewsArticle) {
        id = article.id
        title = article.title
        summary = article.summary
        url = article.url
        publisher = article.publisher
        feedId = article.feedId
        category = article.category
        region = article.region
        published = article.published
        imageUrl = article.imageUrl
        domain = article.domain
    }

    public func article() -> NewsArticle {
        var a = NewsArticle()
        a.id = id
        a.title = title
        a.summary = summary
        a.url = url
        a.publisher = publisher
        a.feedId = feedId
        a.category = category
        a.region = region
        a.published = published
        a.imageUrl = imageUrl
        a.domain = domain
        return a
    }
}

public struct NewsFeedDef: Sendable, Hashable {
    public var id: String
    public var publisher: String
    public var title: String
    public var domain: String
    public var url: String
    public var category: String
    public var region: String
    public var country: String
    public var lang: String
    public var enabled: Bool

    public init(id: String, publisher: String, title: String, domain: String, url: String,
                category: String, region: String, country: String = "", lang: String = "en", enabled: Bool = true) {
        self.id = id
        self.publisher = publisher
        self.title = title
        self.domain = domain
        self.url = url
        self.category = category
        self.region = region
        self.country = country
        self.lang = lang
        self.enabled = enabled
    }
}

public struct NewsBatch: Sendable {
    public var articles: [NewsArticle]
    public var feedsQueried: Int
    public var feedsOk: Int
    public var reporting: [NewsFeedDef]
    public var fetchedAt: Date
    public var live: Bool

    public init(articles: [NewsArticle] = [], feedsQueried: Int = 0, feedsOk: Int = 0,
                reporting: [NewsFeedDef] = [], fetchedAt: Date = Date(), live: Bool = false) {
        self.articles = articles
        self.feedsQueried = feedsQueried
        self.feedsOk = feedsOk
        self.reporting = reporting
        self.fetchedAt = fetchedAt
        self.live = live
    }
}

public struct ReaderContent: Sendable {
    public var title: String
    public var byline: String
    public var site: String
    public var paragraphs: [String]
    public var text: String

    public init(title: String = "", byline: String = "", site: String = "", paragraphs: [String] = []) {
        self.title = title
        self.byline = byline
        self.site = site
        self.paragraphs = paragraphs
        self.text = paragraphs.joined(separator: "\n\n")
    }
}

// MARK: - Ideas · Connectors · Search · Images

public struct IdeaCard: Sendable, Identifiable, Hashable {
    public var id: String
    public var cat: String
    public var icon: String
    public var title: String
    public var prompt: String

    public init(id: String, cat: String, icon: String, title: String, prompt: String) {
        self.id = id
        self.cat = cat
        self.icon = icon
        self.title = title
        self.prompt = prompt
    }
}

public struct ConnectorInfo: Sendable, Identifiable, Hashable {
    public var id: String
    public var group: String
    public var title: String
    public var detail: String
    public var defaultOn: Bool

    public init(id: String, group: String, title: String, detail: String, defaultOn: Bool) {
        self.id = id
        self.group = group
        self.title = title
        self.detail = detail
        self.defaultOn = defaultOn
    }
}

public struct SearchResultItem: Sendable, Identifiable, Hashable {
    public var id: String { url.isEmpty ? title : url }
    public var title: String = ""
    public var url: String = ""
    public var snippet: String = ""
    public var publisher: String = ""
    public var domain: String = ""
    public var engines: [String] = []
    public var score: Double = 0
    public var published: String?

    public init() {}

    public init(title: String, url: String, snippet: String = "", publisher: String = "", domain: String = "") {
        self.title = title
        self.url = url
        self.snippet = snippet
        self.publisher = publisher
        self.domain = domain
    }

    public var faviconUrl: String {
        domain.isEmpty ? "" : "https://www.google.com/s2/favicons?domain=\(domain.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? domain)&sz=64"
    }
}

public struct SearchReport: Sendable {
    public var query: String = ""
    public var items: [SearchResultItem] = []
    public var enginesTried: [String] = []
    public var enginesOk: [String] = []
    public var live: Bool = false
    public var elapsedMs: Int64 = 0
    public var error: String?

    public init() {}
}

public struct GeneratedImageResult: Sendable {
    public var ok: Bool
    public var bytes: Data?
    public var mime: String
    public var width: Int
    public var height: Int
    public var route: String
    public var error: String?
    public var ms: Int64

    public init(ok: Bool, bytes: Data? = nil, mime: String = "", width: Int = 0, height: Int = 0,
                route: String = "", error: String? = nil, ms: Int64 = 0) {
        self.ok = ok
        self.bytes = bytes
        self.mime = mime
        self.width = width
        self.height = height
        self.route = route
        self.error = error
        self.ms = ms
    }
}
