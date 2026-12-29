// Solar for macOS 6.0.0 — App paths + all app state persisted as one JSON document in the user's
// profile (~/Library/Application Support/Solar/solar-data.json). Schema v6 turns every Chat mode &
// feature ON by default and migrates existing installs once.
// Parity with Solar for Windows 6.0.0 Store.cs.
import Foundation

public enum AppPaths {
    /// ~/Library/Application Support/Solar (override with SOLAR_DATA_DIR for tests).
    public static var dataDir: URL {
        if let overrideDir = ProcessInfo.processInfo.environment["SOLAR_DATA_DIR"], !overrideDir.isEmpty {
            return URL(fileURLWithPath: overrideDir, isDirectory: true)
        }
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? URL(fileURLWithPath: NSHomeDirectory()).appendingPathComponent("Library/Application Support", isDirectory: true)
        return base.appendingPathComponent("Solar", isDirectory: true)
    }

    public static var dataFile: URL { dataDir.appendingPathComponent("solar-data.json") }
    public static var cacheDir: URL { dataDir.appendingPathComponent("cache", isDirectory: true) }
    public static var backupDir: URL { dataDir.appendingPathComponent("backups", isDirectory: true) }
    public static var imagesDir: URL { dataDir.appendingPathComponent("images", isDirectory: true) }
    public static var projectsDir: URL {
        if let env = ProcessInfo.processInfo.environment["SOLAR_PROJECTS_DIR"], !env.isEmpty {
            return URL(fileURLWithPath: env, isDirectory: true)
        }
        return dataDir.appendingPathComponent("Projects", isDirectory: true)
    }
    public static var documents: URL {
        FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first
            ?? URL(fileURLWithPath: NSHomeDirectory()).appendingPathComponent("Documents", isDirectory: true)
    }
}

public final class SolarStore: @unchecked Sendable {
    public let filePath: URL
    private var data: AppData
    private let lock = NSLock()

    public init(filePath: URL? = nil) {
        self.filePath = filePath ?? AppPaths.dataFile
        self.data = AppData()
    }

    public static func makeCoders() -> (encoder: JSONEncoder, decoder: JSONDecoder) {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]
        encoder.dateEncodingStrategy = .iso8601
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        return (encoder, decoder)
    }

    @discardableResult
    public func load() -> AppData {
        lock.lock()
        defer { lock.unlock() }
        let fm = FileManager.default
        if fm.fileExists(atPath: filePath.path) {
            do {
                let raw = try Data(contentsOf: filePath)
                let decoder = SolarStore.makeCoders().decoder
                if let loaded = try? decoder.decode(AppData.self, from: raw) {
                    data = loaded
                } else {
                    // keep a copy of a damaged file and start fresh rather than crash
                    try? fm.copyItem(at: filePath, to: URL(fileURLWithPath: filePath.path + ".damaged"))
                    data = AppData()
                }
            } catch {
                data = AppData()
            }
        }
        normalize(&data)
        // 4.9.0 — migrate the 4.3–4.8 intro-video flag to the native Welcome screen flag:
        //   • legacy hasSeenIntroVideo == true  → the welcome counts as already seen (no repeat prompt)
        //   • legacy false / unset (new install) → hasSeenWelcome stays false → the welcome opens once
        if data.settings.hasSeenIntroVideo && !data.settings.hasSeenWelcome {
            data.settings.hasSeenWelcome = true
        }
        return data
    }

    private func normalize(_ d: inout AppData) {
        if d.settings.agentPermissions.isEmpty { d.settings.agentPermissions = [:] }
        for c in ConnectorsData.all where d.connectors[c.id] == nil {
            d.connectors[c.id] = c.defaultOn
        }
        // 6.0.0 — every Chat mode & feature is ON by default; migrate existing installs once.
        SolarStore.applyV6Defaults(&d)
    }

    public func snapshot() -> AppData {
        lock.lock()
        defer { lock.unlock() }
        return data
    }

    public func replace(_ newData: AppData) {
        lock.lock()
        data = newData
        lock.unlock()
    }

    public func save() {
        lock.lock()
        let copy = data
        lock.unlock()
        let fm = FileManager.default
        do {
            try fm.createDirectory(at: filePath.deletingLastPathComponent(), withIntermediateDirectories: true)
            let encoder = SolarStore.makeCoders().encoder
            let encoded = try encoder.encode(copy)
            let tmp = URL(fileURLWithPath: filePath.path + ".tmp")
            try encoded.write(to: tmp, options: .atomic)
            if fm.fileExists(atPath: filePath.path) { _ = try fm.replaceItemAt(filePath, withItemAt: tmp) }
            else { try fm.moveItem(at: tmp, to: filePath) }
        } catch {
            // Persistence failure never crashes the app; the in-memory state stays intact.
        }
    }

    public func backupJson() -> String {
        lock.lock()
        let copy = data
        lock.unlock()
        let encoder = SolarStore.makeCoders().encoder
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]
        guard let encoded = try? encoder.encode(copy) else { return "{}" }
        return String(data: encoded, encoding: .utf8) ?? "{}"
    }

    public func exportBackup(targetDir: URL? = nil) -> URL? {
        let dir = targetDir ?? AppPaths.documents
        let fm = FileManager.default
        do {
            try fm.createDirectory(at: dir, withIntermediateDirectories: true)
            let f = DateFormatter()
            f.locale = Locale(identifier: "en_US_POSIX")
            f.dateFormat = "yyyy-MM-dd-HHmm"
            let path = dir.appendingPathComponent("Solar-Backup-\(f.string(from: Date())).json")
            try backupJson().write(to: path, atomically: true, encoding: .utf8)
            lock.lock()
            data.lastBackupAt = Date()
            lock.unlock()
            save()
            return path
        } catch {
            return nil
        }
    }

    public func importBackup(_ json: String) -> Bool {
        let decoder = SolarStore.makeCoders().decoder
        guard let raw = json.data(using: .utf8), let loaded = try? decoder.decode(AppData.self, from: raw) else {
            return false
        }
        lock.lock()
        data = loaded
        normalize(&data)
        if data.settings.hasSeenIntroVideo && !data.settings.hasSeenWelcome {
            data.settings.hasSeenWelcome = true
        }
        lock.unlock()
        save()
        return true
    }

    /// 6.0.0 — all Chat modes & features are enabled by default and existing solar-data.json files
    /// (created by 5.9.0 or earlier) are migrated once so none of them stays disabled:
    ///  • Agent Mode, live web search and the Browser Control system are ON;
    ///  • Web Search, Browser open, File & Vision reading, AI Image Generation and Tasks permissions
    ///    are Allow (never blocking a normal Chat request behind an off switch).
    /// Runs once per data file (tracked by modesV6), so later manual choices in Settings are still respected.
    public static func applyV6Defaults(_ data: inout AppData) {
        if data.modesV6 { return }
        data.settings.agentMode = true
        data.settings.searchEnabled = true
        data.settings.browserControlEnabled = true
        for key in [AgentEngine.toolWebSearch, AgentEngine.toolBrowserOpen, AgentEngine.toolFilesRead,
                    AgentEngine.toolImageGenerate, AgentEngine.toolTasks] {
            data.settings.agentPermissions[key] = AgentEngine.permAllow
        }
        data.modesV6 = true
        data.schema = 6
    }

    public func clearAll() {
        lock.lock()
        var fresh = AppData()
        for c in ConnectorsData.all { fresh.connectors[c.id] = c.defaultOn }
        SolarStore.applyV6Defaults(&fresh)
        data = fresh
        lock.unlock()
        try? FileManager.default.removeItem(at: filePath)
    }

    public func connector(_ id: String) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return data.connectors[id] ?? false
    }

    public func setConnector(_ id: String, _ on: Bool) {
        lock.lock()
        data.connectors[id] = on
        lock.unlock()
    }

    /// Applies a mutation to the in-memory AppData under the store lock (for AgentEngine + AppState).
    public func mutate(_ body: (inout AppData) -> Void) {
        lock.lock()
        body(&data)
        lock.unlock()
    }
}
