// Solar for iOS 1.0.0 — persisted on-device store (Solar Android 3.4.7 DataStore.kt):
// conversations, tasks, pinned idea favorites, memories, settings and the daily usage quota,
// all saved as JSON in Application Support. App Lock uses a salted SHA-256 4-digit PIN via
// CryptoKit. Nothing ever leaves the device; no account, no cloud sync.
import Foundation
import CryptoKit

public final class SolarStore: @unchecked Sendable {

    public static let appFolder = "Solar"

    private let lock = NSLock()
    public let directory: URL
    private let cacheDirectory: URL
    private let encoder: JSONEncoder
    private let decoder: JSONDecoder

    private var _conversations: [Conversation] = []
    private var _tasks: [SolarTaskItem] = []
    private var _favoriteIdeaIDs: [String] = []
    private var _memories: [MemoryItem] = []
    private var _settings: SolarSettings = .defaults
    private var _usage: DailyQuotaState = DailyQuotaState()
    private var _activeConversationID: UUID?

    public init(directory: URL? = nil) {
        let fm = FileManager.default
        let base = directory ?? (fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first?.appendingPathComponent(SolarStore.appFolder, isDirectory: true)
            ?? fm.temporaryDirectory.appendingPathComponent(SolarStore.appFolder, isDirectory: true))
        self.directory = base
        self.cacheDirectory = base.appendingPathComponent("cache", isDirectory: true)
        try? fm.createDirectory(at: base, withIntermediateDirectories: true)
        try? fm.createDirectory(at: cacheDirectory, withIntermediateDirectories: true)

        let e = JSONEncoder()
        e.dateEncodingStrategy = .iso8601
        e.outputFormatting = [.sortedKeys]
        self.encoder = e
        let d = JSONDecoder()
        d.dateDecodingStrategy = .iso8601
        self.decoder = d

        loadAll()
    }

    public var cacheDir: URL { cacheDirectory }
    public var activeConversationID: UUID? { lock.lock(); defer { lock.unlock() }; return _activeConversationID }

    // MARK: - Loading & saving

    private func fileURL(_ name: String) -> URL { directory.appendingPathComponent(name) }

    private func load<T: Decodable>(_ type: T.Type, _ name: String) -> T? {
        guard let data = try? Data(contentsOf: fileURL(name)) else { return nil }
        return try? decoder.decode(type, from: data)
    }

    private func persist<T: Encodable>(_ value: T, _ name: String) {
        guard let data = try? encoder.encode(value) else { return }
        try? data.write(to: fileURL(name), options: .atomic)
    }

    private func loadAll() {
        _conversations = load([Conversation].self, "conversations.json") ?? []
        _tasks = load([SolarTaskItem].self, "tasks.json") ?? []
        _favoriteIdeaIDs = IdeasCatalog.normalizeFavorites(load([String].self, "ideas.json") ?? [])
        _memories = load([MemoryItem].self, "memories.json") ?? []
        _settings = load(SolarSettings.self, "settings.json") ?? .defaults
        _usage = load(DailyQuotaState.self, "usage.json") ?? DailyQuotaState()
        if let raw = load(String.self, "active.json"), let id = UUID(uuidString: raw), _conversations.contains(where: { $0.id == id }) {
            _activeConversationID = id
        } else {
            _activeConversationID = _conversations.first?.id
        }
    }

    // MARK: - Conversations

    public var conversations: [Conversation] {
        lock.lock(); defer { lock.unlock() }
        return _conversations
    }

    public func conversation(id: UUID) -> Conversation? {
        lock.lock(); defer { lock.unlock() }
        return _conversations.first { $0.id == id }
    }

    /// Upserts a conversation (newest first) and persists it.
    public func saveConversation(_ conversation: Conversation) {
        lock.lock()
        var c = conversation
        c.updatedAt = Date()
        if let idx = _conversations.firstIndex(where: { $0.id == c.id }) {
            _conversations[idx] = c
        } else {
            _conversations.insert(c, at: 0)
        }
        let snapshot = _conversations
        lock.unlock()
        persist(snapshot, "conversations.json")
    }

    public func deleteConversation(id: UUID) {
        lock.lock()
        _conversations.removeAll { $0.id == id }
        if _activeConversationID == id { _activeConversationID = _conversations.first?.id }
        let snapshot = _conversations
        let active = _activeConversationID
        lock.unlock()
        persist(snapshot, "conversations.json")
        persist(active?.uuidString ?? "", "active.json")
    }

    public func clearAllConversations() {
        lock.lock()
        _conversations = []
        _activeConversationID = nil
        lock.unlock()
        persist([Conversation](), "conversations.json")
        persist("", "active.json")
    }

    public func setActiveConversation(_ id: UUID?) {
        lock.lock(); _activeConversationID = id; lock.unlock()
        persist(id?.uuidString ?? "", "active.json")
    }

    /// Pinned conversations first, then the newest first — the History order.
    public var sortedConversations: [Conversation] {
        let list = conversations
        return list.sorted { a, b in
            if a.isPinned != b.isPinned { return a.isPinned }
            return a.updatedAt > b.updatedAt
        }
    }

    // MARK: - Tasks

    public var tasks: [SolarTaskItem] {
        lock.lock(); defer { lock.unlock() }
        return _tasks
    }

    public func saveTasks(_ tasks: [SolarTaskItem]) {
        lock.lock(); _tasks = tasks; lock.unlock()
        persist(tasks, "tasks.json")
    }

    // MARK: - Ideas (pinned favorites)

    public var favoriteIdeaIDs: [String] {
        lock.lock(); defer { lock.unlock() }
        return _favoriteIdeaIDs
    }

    @discardableResult
    public func toggleFavoriteIdea(_ id: String) -> [String] {
        lock.lock()
        _favoriteIdeaIDs = IdeasCatalog.toggleFavorite(_favoriteIdeaIDs, id)
        let snapshot = _favoriteIdeaIDs
        lock.unlock()
        persist(snapshot, "ideas.json")
        return snapshot
    }

    // MARK: - Memories

    public var memories: [MemoryItem] {
        lock.lock(); defer { lock.unlock() }
        return _memories
    }

    @discardableResult
    public func addMemory(text: String, kind: String = "fact") -> [MemoryItem] {
        lock.lock()
        _memories = SolarMemoryService.add(items: _memories, text: text, kind: kind)
        let snapshot = _memories
        lock.unlock()
        persist(snapshot, "memories.json")
        return snapshot
    }

    public func removeMemory(id: UUID) {
        lock.lock()
        _memories.removeAll { $0.id == id }
        let snapshot = _memories
        lock.unlock()
        persist(snapshot, "memories.json")
    }

    public func clearMemories() {
        lock.lock(); _memories = []; lock.unlock()
        persist([MemoryItem](), "memories.json")
    }

    public func saveMemories(_ items: [MemoryItem]) {
        lock.lock(); _memories = items; lock.unlock()
        persist(items, "memories.json")
    }

    // MARK: - Settings

    public var settings: SolarSettings {
        lock.lock(); defer { lock.unlock() }
        return _settings
    }

    @discardableResult
    public func updateSettings(_ transform: (inout SolarSettings) -> Void) -> SolarSettings {
        lock.lock()
        transform(&_settings)
        let snapshot = _settings
        lock.unlock()
        persist(snapshot, "settings.json")
        return snapshot
    }

    public func resetSettings(keepOnboarding: Bool = true) {
        lock.lock()
        let onboarded = _settings.onboarded
        let welcomeVersion = _settings.welcomeVersion
        _settings = .defaults
        if keepOnboarding {
            _settings.onboarded = onboarded
            _settings.welcomeVersion = welcomeVersion
        }
        let snapshot = _settings
        lock.unlock()
        persist(snapshot, "settings.json")
    }

    // MARK: - Daily usage quota

    public var usage: DailyQuotaState {
        lock.lock(); defer { lock.unlock() }
        return _usage
    }

    /// Records a completed, successful user-triggered action (never failed/aborted ones).
    @discardableResult
    public func recordUsage(_ action: QuotaAction, now: Date = Date()) -> DailyQuotaState {
        lock.lock()
        _usage = DailyQuota.record(_usage, action: action, now: now)
        let snapshot = _usage
        lock.unlock()
        persist(snapshot, "usage.json")
        return snapshot
    }

    /// Brings the persisted counter into the current 4:00 AM window (call on launch / Settings).
    @discardableResult
    public func refreshQuota(now: Date = Date()) -> DailyQuotaState {
        lock.lock()
        let normalized = DailyQuota.normalize(_usage, now: now)
        let changed = normalized != _usage
        _usage = normalized
        let snapshot = _usage
        lock.unlock()
        if changed { persist(snapshot, "usage.json") }
        return snapshot
    }

    public func quotaUsage(now: Date = Date()) -> DailyQuotaUsage {
        DailyQuota.usage(usage, now: now, limit: settings.dailyLimit)
    }

    // MARK: - App lock (salted SHA-256 4-digit PIN)

    private static func hash(salt: String, pin: String) -> String {
        let digest = SHA256.hash(data: Data((salt + ":" + pin).utf8))
        return digest.map { String(format: "%02x", $0) }.joined()
    }

    private static func randomSalt() -> String {
        var rng = SystemRandomNumberGenerator()
        let bytes = (0..<16).map { _ in UInt8.random(in: 0...255, using: &rng) }
        return bytes.map { String(format: "%02x", $0) }.joined()
    }

    /// Sets a new 4-digit PIN (must be exactly 4 ASCII digits) and enables App lock.
    @discardableResult
    public func setPin(_ pin: String) -> Bool {
        let digits = pin.filter { $0.isNumber }
        guard digits.count == 4, digits.count == pin.count else { return false }
        let salt = SolarStore.randomSalt()
        let hash = SolarStore.hash(salt: salt, pin: digits)
        updateSettings { s in
            s.pinSalt = salt
            s.pinHash = hash
            s.appLockEnabled = true
        }
        return true
    }

    /// Verifies a 4-digit PIN against the salted SHA-256 hash (constant-time compare).
    public func verifyPin(_ pin: String) -> Bool {
        let s = settings
        guard !s.pinHash.isEmpty, !s.pinSalt.isEmpty else { return false }
        let candidate = SolarStore.hash(salt: s.pinSalt, pin: pin.filter { $0.isNumber })
        let a = Array(candidate.utf8)
        let b = Array(s.pinHash.utf8)
        guard a.count == b.count else { return false }
        var diff: UInt8 = 0
        for i in 0..<a.count { diff |= a[i] ^ b[i] }
        return diff == 0
    }

    @discardableResult
    public func clearPin() -> Bool {
        updateSettings { s in
            s.pinHash = ""
            s.pinSalt = ""
            s.appLockEnabled = false
        }
        return true
    }

    // MARK: - Exports (Data controls)

    /// Full JSON backup (settings + chats + tasks + ideas + memories; the PIN hash is excluded).
    public func backupJSON() -> String? {
        struct Backup: Encodable {
            let version: Int
            let exportedAt: Date
            let conversations: [Conversation]
            let tasks: [SolarTaskItem]
            let favoriteIdeaIDs: [String]
            let memories: [MemoryItem]
            let settings: SolarSettings
        }
        var safeSettings = settings
        safeSettings.pinHash = ""
        safeSettings.pinSalt = ""
        let backup = Backup(version: 1, exportedAt: Date(), conversations: conversations, tasks: tasks,
                            favoriteIdeaIDs: favoriteIdeaIDs, memories: memories, settings: safeSettings)
        guard let data = try? encoder.encode(backup) else { return nil }
        return String(data: data, encoding: .utf8)
    }

    /// Every conversation as Markdown.
    public func allChatsMarkdown() -> String {
        var lines: [String] = ["# Solar chats", ""]
        for c in sortedConversations where !c.isAnonymous {
            lines.append("## \(c.title)")
            lines.append("")
            for m in c.messages where m.role != .system {
                let who = m.role == .user ? "You" : "Solar"
                lines.append("**\(who):** \(m.content)")
                lines.append("")
            }
        }
        return lines.joined(separator: "\n")
    }

    /// Spreadsheet-friendly CSV of every message.
    public func chatsCSV() -> String {
        func esc(_ s: String) -> String {
            "\"" + s.replacingOccurrences(of: "\"", with: "\"\"").replacingOccurrences(of: "\n", with: " ") + "\""
        }
        var rows: [String] = ["conversation,role,created_at,text"]
        let fmt = ISO8601DateFormatter()
        for c in sortedConversations where !c.isAnonymous {
            for m in c.messages where m.role != .system {
                rows.append([esc(c.title), esc(m.role.rawValue), esc(fmt.string(from: m.createdAt)), esc(m.content)].joined(separator: ","))
            }
        }
        return rows.joined(separator: "\n")
    }

    /// Settings-only JSON export (never includes the PIN hash or salt).
    public func settingsJSON() -> String? {
        var safe = settings
        safe.pinHash = ""
        safe.pinSalt = ""
        guard let data = try? encoder.encode(safe) else { return nil }
        return String(data: data, encoding: .utf8)
    }
}
