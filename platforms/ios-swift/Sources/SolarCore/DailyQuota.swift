// Solar for iOS 1.0.0 — the daily usage quota engine, ported from Solar Android 3.4.7
// DailyQuota.kt: 1,000 weighted units per day, resetting at 4:00 AM local time.
// Weights: chat 1 · web search/page read 2 · file/photo review 3 · image 5 · voice 1.
import Foundation

public enum QuotaAction: String, Sendable, CaseIterable {
    case chat
    case web
    case files
    case image
    case voice

    public var weight: Int {
        switch self {
        case .chat: return 1
        case .web: return 2
        case .files: return 3
        case .image: return 5
        case .voice: return 1
        }
    }

    public var breakdownKey: String { rawValue }
}

public struct DailyQuotaBreakdown: Codable, Equatable, Sendable {
    public var chat: Int = 0
    public var web: Int = 0
    public var files: Int = 0
    public var image: Int = 0
    public var voice: Int = 0

    public init(chat: Int = 0, web: Int = 0, files: Int = 0, image: Int = 0, voice: Int = 0) {
        self.chat = chat
        self.web = web
        self.files = files
        self.image = image
        self.voice = voice
    }

    public var total: Int { chat + web + files + image + voice }

    public func units(of key: String) -> Int {
        switch key {
        case "chat": return chat
        case "web": return web
        case "files": return files
        case "image": return image
        case "voice": return voice
        default: return 0
        }
    }

    public func adding(_ key: String, _ units: Int) -> DailyQuotaBreakdown {
        var b = self
        switch key {
        case "chat": b.chat += units
        case "web": b.web += units
        case "files": b.files += units
        case "image": b.image += units
        case "voice": b.voice += units
        default: break
        }
        return b
    }
}

public struct DailyQuotaState: Codable, Equatable, Sendable {
    public var used: Int
    public var windowKey: String
    public var breakdown: DailyQuotaBreakdown

    public init(used: Int = 0, windowKey: String = "", breakdown: DailyQuotaBreakdown = DailyQuotaBreakdown()) {
        self.used = used
        self.windowKey = windowKey
        self.breakdown = breakdown
    }
}

public struct DailyQuotaUsage: Equatable, Sendable {
    public let used: Int
    public let limit: Int
    public let usedPercent: Int
    public let remainingPercent: Int
    public let remainingUnits: Int
    public let windowKey: String
    public let nextReset: Date
    public let resetLabel: String
    public let countdownLabel: String

    public var allowed: Bool { used < limit }
    public var blocked: Bool { !allowed }
    public var usedLabel: String { "used \(usedPercent)%" }
    public var leftLabel: String { "\(remainingPercent)% left" }
    public var detailLabel: String { "\(DailyQuota.formatUnits(used)) of \(DailyQuota.formatUnits(limit)) units used" }
    public var remainingLabel: String { "\(DailyQuota.formatUnits(remainingUnits)) units left today" }
}

public struct DailyQuotaRow: Equatable, Sendable, Identifiable {
    public var id: String { key }
    public let key: String
    public let label: String
    public let units: Int
}

public enum DailyQuota {

    public static let limit = 1000
    public static let resetHour = 4

    public static let title = "Daily usage limit"
    public static let resetLabel = "The limit resets every day at 4 AM"
    public static let blockedNotice = "Daily usage limit reached. The limit resets every day at 4 AM."
    public static let capacityLabel = "1,000 units/day"

    public static let labelMessages = "Messages"
    public static let labelSearch = "Search & reader"
    public static let labelFiles = "Files & photos"
    public static let labelImages = "Images"
    public static let labelVoice = "Voice calls"

    private static var calendar: Calendar {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone.current
        return cal
    }

    /// The window's anchor calendar date: local times 00:00–03:59 still belong to the previous
    /// calendar day's window; 04:00 starts the new day's window.
    public static func windowDate(_ now: Date, timeZone: TimeZone = .current) -> Date {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = timeZone
        let hour = cal.component(.hour, from: now)
        let dayStart = cal.startOfDay(for: now)
        let anchor = hour < resetHour ? cal.date(byAdding: .day, value: -1, to: dayStart) ?? dayStart : dayStart
        return anchor
    }

    /// Stable key of the current 4:00 AM-anchored window, e.g. "2026-12-25".
    public static func windowKey(_ now: Date, timeZone: TimeZone = .current) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = timeZone
        f.dateFormat = "yyyy-MM-dd"
        return f.string(from: windowDate(now, timeZone: timeZone))
    }

    public static func windowStart(_ now: Date, timeZone: TimeZone = .current) -> Date {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = timeZone
        let anchor = windowDate(now, timeZone: timeZone)
        return cal.date(bySettingHour: resetHour, minute: 0, second: 0, of: anchor) ?? anchor
    }

    /// The next automatic 4:00 AM reset.
    public static func nextReset(_ now: Date, timeZone: TimeZone = .current) -> Date {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = timeZone
        let anchor = windowDate(now, timeZone: timeZone)
        let next = cal.date(byAdding: .day, value: 1, to: anchor) ?? anchor
        return cal.date(bySettingHour: resetHour, minute: 0, second: 0, of: next) ?? next
    }

    public static func msUntilReset(_ now: Date, timeZone: TimeZone = .current) -> Int64 {
        max(0, Int64(nextReset(now, timeZone: timeZone).timeIntervalSince(now) * 1000))
    }

    /// Human countdown, strict ASCII 0-9: "Resets in 6h 14m", "Resets in 42m", "Resets in <1m".
    public static func countdown(_ now: Date, timeZone: TimeZone = .current) -> String {
        let totalMin = msUntilReset(now, timeZone: timeZone) / 60_000
        if totalMin <= 0 { return "Resets in <1m" }
        if totalMin >= 60 { return "Resets in \(totalMin / 60)h \(totalMin % 60)m" }
        return "Resets in \(totalMin)m"
    }

    /// Brings a persisted counter into the current window (resetting cleanly on rollover).
    public static func normalize(_ state: DailyQuotaState, now: Date, timeZone: TimeZone = .current) -> DailyQuotaState {
        let key = windowKey(now, timeZone: timeZone)
        let used = max(0, state.used)
        if state.windowKey != key {
            return DailyQuotaState(used: 0, windowKey: key, breakdown: DailyQuotaBreakdown())
        }
        var copy = state
        copy.used = used
        return copy
    }

    public static func usage(_ state: DailyQuotaState, now: Date, timeZone: TimeZone = .current, limit: Int = DailyQuota.limit) -> DailyQuotaUsage {
        let norm = normalize(state, now: now, timeZone: timeZone)
        let lim = limit <= 0 ? DailyQuota.limit : limit
        let percent = min(100, max(0, Int((Int64(norm.used) * 100) / Int64(lim))))
        return DailyQuotaUsage(
            used: norm.used,
            limit: lim,
            usedPercent: percent,
            remainingPercent: 100 - percent,
            remainingUnits: max(0, lim - norm.used),
            windowKey: norm.windowKey,
            nextReset: nextReset(now, timeZone: timeZone),
            resetLabel: resetLabel,
            countdownLabel: countdown(now, timeZone: timeZone)
        )
    }

    public static func allowed(_ state: DailyQuotaState, now: Date, timeZone: TimeZone = .current, limit: Int = DailyQuota.limit) -> Bool {
        usage(state, now: now, timeZone: timeZone, limit: limit).allowed
    }

    /// Records a completed, successful user-triggered action in the current window.
    public static func record(_ state: DailyQuotaState, action: QuotaAction, count: Int = 1, now: Date, timeZone: TimeZone = .current) -> DailyQuotaState {
        var norm = normalize(state, now: now, timeZone: timeZone)
        if count <= 0 { return norm }
        let units = action.weight * count
        norm.used += units
        norm.breakdown = norm.breakdown.adding(action.breakdownKey, units)
        return norm
    }

    public static func breakdownRows(_ state: DailyQuotaState, now: Date, timeZone: TimeZone = .current) -> [DailyQuotaRow] {
        let b = normalize(state, now: now, timeZone: timeZone).breakdown
        return [
            DailyQuotaRow(key: "chat", label: labelMessages, units: b.chat),
            DailyQuotaRow(key: "web", label: labelSearch, units: b.web),
            DailyQuotaRow(key: "files", label: labelFiles, units: b.files),
            DailyQuotaRow(key: "image", label: labelImages, units: b.image),
            DailyQuotaRow(key: "voice", label: labelVoice, units: b.voice)
        ]
    }

    /// ASCII digits with thousands separators: 1000 → "1,000".
    public static func formatUnits(_ units: Int) -> String {
        let f = NumberFormatter()
        f.locale = Locale(identifier: "en_US")
        f.numberStyle = .decimal
        f.groupingSeparator = ","
        f.usesGroupingSeparator = true
        return f.string(from: NSNumber(value: max(0, units))) ?? String(units)
    }
}
