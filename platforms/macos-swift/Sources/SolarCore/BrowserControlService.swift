// Solar for macOS 6.0.0 — The Browser Control System. Solar's Agent (and the Browser window) can
// drive the dedicated Solar Browser window: open URLs, navigate, search the web, read the live
// page, scroll, focus and stop control — every action follows Settings → Browser:
//   • master switch (Browser Control on/off)
//   • Strict HTTPS only (plain http:// is blocked)
//   • Safe browsing protection
//   • domain blocklist + allowlist
//   • per-action permissions Allow | Ask | Off
// Every decision — Allowed / Asked / Denied / Blocked — is written to the activity log.
// Parity with Solar for Windows 6.0.0 BrowserControlService.cs.
import Foundation

public struct BrowserLink: Codable, Sendable, Hashable {
    public var text: String
    public var href: String

    public init(text: String = "", href: String = "") {
        self.text = text
        self.href = href
    }
}

public struct BrowserControlRequest: Codable, Sendable {
    public var action: String = BrowserControlService.actOpenUrl
    public var target: String = ""
    public var arg: String = ""
    public var force: Bool = false

    public init(action: String = BrowserControlService.actOpenUrl, target: String = "", arg: String = "", force: Bool = false) {
        self.action = action
        self.target = target
        self.arg = arg
        self.force = force
    }
}

public struct BrowserControlResult: Sendable {
    public var ok: Bool = false
    public var decision: String = BrowserControlService.blocked
    public var status: String = "blocked"
    public var action: String = ""
    public var title: String = ""
    public var detail: String = ""
    public var url: String = ""
    public var text: String = ""
    public var links: [BrowserLink] = []

    public init() {}
}

/// URL helpers shared by the Browser, Browser Control and Agent rules.
public enum BrowserURL {
    /// Normalizes a user-typed address: adds https:// when no scheme, trims whitespace.
    public static func normalizeUrl(_ raw: String?) -> String {
        var s = (raw ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if s.isEmpty { return "" }
        let lower = s.lowercased()
        if lower.hasPrefix("http://") || lower.hasPrefix("https://") || lower.hasPrefix("about:") || lower.hasPrefix("file:") {
            return s
        }
        if lower.hasPrefix("localhost") || lower.hasPrefix("127.0.0.1") {
            return "http://" + s
        }
        if s.contains(".") && !s.contains(" ") {
            s = "https://" + s
            return s
        }
        return ""
    }

    public static func domainOf(_ url: String?) -> String {
        guard let url = url, let host = URL(string: url)?.host else { return "" }
        return host.hasPrefix("www.") ? String(host.dropFirst(4)) : host
    }
}

public enum BrowserControlService {
    // decision names
    public static let allowed = "Allowed"
    public static let asked = "Asked"
    public static let denied = "Denied"
    public static let blocked = "Blocked"

    // actions
    public static let actOpenUrl = "open-url"
    public static let actBack = "back"
    public static let actForward = "forward"
    public static let actReload = "reload"
    public static let actReadPage = "read-page"
    public static let actReadTitle = "read-title"
    public static let actReadUrl = "read-url"
    public static let actReadLinks = "read-links"
    public static let actSearchWeb = "search-web"
    public static let actScroll = "scroll"
    public static let actFocus = "focus"
    public static let actExtractSummary = "extract-summary"
    public static let actStop = "stop-control"
    public static let actClickFill = "click-fill"
    public static let actDownload = "download"

    // permission keys (Settings → Browser → Permissions)
    public static let permOpenLinks = "open-links"
    public static let permReadContent = "read-page-content"
    public static let permClickFill = "click-fill-forms"
    public static let permDownloads = "downloads"

    public static let actions: [String] = [
        actOpenUrl, actBack, actForward, actReload, actReadPage, actReadTitle, actReadUrl, actReadLinks,
        actSearchWeb, actScroll, actFocus, actExtractSummary, actStop,
    ]

    /// The four per-action permissions of Settings → Browser (exact labels and defaults).
    public static let permissionDefs: [(key: String, label: String, description: String, def: String)] = [
        (permOpenLinks, "Open URLs", "Let Solar open links and run web searches in the Solar Browser window.", "allow"),
        (permReadContent, "Read page content", "Let Solar read the page title, URL, text and links.", "ask"),
        (permClickFill, "Click & fill forms", "Let Solar click controls and fill in forms on the page.", "ask"),
        (permDownloads, "Downloads", "Let Solar start downloads from the page.", "ask"),
    ]

    public static func actionLabel(_ action: String?) -> String {
        switch (action ?? "").trimmingCharacters(in: .whitespaces).lowercased() {
        case actOpenUrl: return "Open URL"
        case actBack: return "Back"
        case actForward: return "Forward"
        case actReload: return "Reload"
        case actReadPage: return "Read page"
        case actReadTitle: return "Read title"
        case actReadUrl: return "Read URL"
        case actReadLinks: return "Read links"
        case actSearchWeb: return "Search web"
        case actScroll: return "Scroll"
        case actFocus: return "Focus"
        case actExtractSummary: return "Extract summary"
        case actStop: return "Stop control"
        default:
            let raw = action ?? ""
            return raw.trimmingCharacters(in: .whitespaces).isEmpty ? "Browser action" : raw
        }
    }

    /* ------------------------------------------------------------------ permissions */

    public static func parseMode(_ value: String?) -> AgentPermission {
        switch (value ?? "").trimmingCharacters(in: .whitespaces).lowercased() {
        case AgentEngine.permAsk: return .ask
        case AgentEngine.permOff: return .off
        default: return .allow
        }
    }

    public static func toModeValue(_ p: AgentPermission) -> String {
        p == .ask ? AgentEngine.permAsk : (p == .off ? AgentEngine.permOff : AgentEngine.permAllow)
    }

    public static func modeLabel(_ value: String?) -> String {
        switch parseMode(value) {
        case .ask: return "Ask"
        case .off: return "Off"
        default: return "Allow"
        }
    }

    public static func permissionLabel(_ key: String) -> String {
        permissionDefs.first(where: { $0.key == key })?.label ?? key
    }

    public static func permissionDescription(_ key: String) -> String {
        permissionDefs.first(where: { $0.key == key })?.description ?? ""
    }

    private static func rawSetting(_ s: AppSettings?, _ key: String) -> String? {
        switch key {
        case permOpenLinks: return s?.browserPermissionOpenLinks
        case permReadContent: return s?.browserPermissionReadContent
        case permClickFill: return s?.browserPermissionClickFill
        case permDownloads: return s?.browserPermissionDownloads
        default: return nil
        }
    }

    private static func writeSetting(_ s: inout AppSettings, _ key: String, _ value: String) {
        switch key {
        case permOpenLinks: s.browserPermissionOpenLinks = value
        case permReadContent: s.browserPermissionReadContent = value
        case permClickFill: s.browserPermissionClickFill = value
        case permDownloads: s.browserPermissionDownloads = value
        default: break
        }
    }

    private static func defaultFor(_ key: String) -> String {
        permissionDefs.first(where: { $0.key == key })?.def ?? AgentEngine.permAllow
    }

    /// The effective Allow | Ask | Off mode of one Browser action permission.
    public static func getPermission(_ settings: AppSettings?, _ key: String) -> AgentPermission {
        var raw = rawSetting(settings, key)
        if raw == nil || raw!.trimmingCharacters(in: .whitespaces).isEmpty { raw = defaultFor(key) }
        return parseMode(raw)
    }

    public static func getPermissionValue(_ settings: AppSettings?, _ key: String) -> String {
        toModeValue(getPermission(settings, key))
    }

    public static func setPermission(_ settings: inout AppSettings, _ key: String, _ value: String) {
        writeSetting(&settings, key, toModeValue(parseMode(value)))
    }

    /// Which permission row governs an action (nil = navigation/scroll/focus only needs the master switch).
    public static func permissionKeyForAction(_ action: String?) -> String? {
        switch (action ?? "").trimmingCharacters(in: .whitespaces).lowercased() {
        case actOpenUrl, actSearchWeb: return permOpenLinks
        case actReadPage, actReadTitle, actReadUrl, actReadLinks, actExtractSummary: return permReadContent
        case "click", "fill", "click-fill", actClickFill: return permClickFill
        case "download", "downloads", actDownload: return permDownloads
        default: return nil
        }
    }

    /* ------------------------------------------------------------------ domain rules */

    /// Normalizes a user-typed domain: lowercase, no scheme, no path, no leading www.
    public static func normalizeDomain(_ input: String?) -> String {
        var s = (input ?? "").trimmingCharacters(in: .whitespaces).lowercased()
        if s.isEmpty { return "" }
        if let scheme = s.range(of: "://") { s = String(s[scheme.upperBound...]) }
        if let cut = s.firstIndex(where: { $0 == "/" || $0 == "?" || $0 == "#" }) { s = String(s[..<cut]) }
        if let at = s.lastIndex(of: "@") { s = String(s[s.index(after: at)...]) }
        if let colon = s.firstIndex(of: ":") { s = String(s[..<colon]) }
        if s.hasPrefix("www.") { s = String(s.dropFirst(4)) }
        return s.trimmingCharacters(in: CharacterSet(charactersIn: "."))
    }

    /// A valid domain has at least one dot, a TLD and only host characters (no spaces).
    public static func isValidDomain(_ input: String?) -> Bool {
        let d = normalizeDomain(input)
        if d.count < 3 || !d.contains(".") || d.contains(" ") || d.hasPrefix(".") || d.hasSuffix(".") { return false }
        for label in d.components(separatedBy: ".") {
            if label.isEmpty || label.count > 63 { return false }
        }
        guard let dot = d.lastIndex(of: ".") else { return false }
        let tld = String(d[d.index(after: dot)...])
        return tld.count >= 2 && tld.allSatisfy { $0.isLetter }
    }

    private static func hostMatches(_ host: String, _ domain: String) -> Bool {
        if host.isEmpty || domain.isEmpty { return false }
        return host == domain || host.hasSuffix("." + domain)
    }

    public static func isDomainListed(_ host: String?, _ list: [String]?) -> Bool {
        let h = normalizeDomain(host)
        if h.isEmpty || list == nil { return false }
        for raw in list! {
            let d = normalizeDomain(raw)
            if !d.isEmpty && hostMatches(h, d) { return true }
        }
        return false
    }

    private static func urlHost(_ s: String?) -> String? {
        guard let s = s, s.contains("://"), let url = URL(string: s.trimmingCharacters(in: .whitespaces)), let h = url.host, !h.isEmpty else {
            return nil
        }
        return h
    }

    public static func isBlockedDomain(_ settings: AppSettings?, _ urlOrHost: String?) -> Bool {
        var host = normalizeDomain(urlOrHost)
        if host.isEmpty { return false }
        if let h = urlHost(urlOrHost) { host = normalizeDomain(h) }
        return isDomainListed(host, settings?.browserBlockedDomains)
    }

    public static func isAllowedDomain(_ settings: AppSettings?, _ urlOrHost: String?) -> Bool {
        var host = normalizeDomain(urlOrHost)
        if let h = urlHost(urlOrHost) { host = normalizeDomain(h) }
        return isDomainListed(host, settings?.browserAllowedDomains)
    }

    private static let suspiciousMarkers = [
        "malware", "phishing", "phish", "trojan", "ransomware", "cryptogift", "free-gift-card", "virus-download",
    ]

    /// Safe browsing heuristic used when Safe browsing protection is on.
    public static func isSuspiciousUrl(_ url: String?) -> Bool {
        guard let url = url, !url.trimmingCharacters(in: .whitespaces).isEmpty,
              let u = URLComponents(string: url.trimmingCharacters(in: .whitespaces)) else { return false }
        if let user = u.user, !user.isEmpty { return true } // http://trusted@evil.example style tricks
        let host = (u.host ?? "").lowercased()
        for m in suspiciousMarkers where host.contains(m) { return true }
        return false
    }

    /* ------------------------------------------------------------------ policy */

    /// Full URL policy: normalize → Strict HTTPS → blocklist → safe browsing → allowlist →
    /// per-action permission (Allow / Ask / Off). `force` bypasses Ask only.
    public static func checkUrl(_ settings: AppSettings?, _ url: String?, permissionKey: String = permOpenLinks, force: Bool = false) -> BrowserPolicy {
        let s = settings ?? AppSettings()
        let normalized = BrowserURL.normalizeUrl(url)
        guard !normalized.isEmpty, let components = URLComponents(string: normalized),
              let scheme = components.scheme?.lowercased(), scheme == "http" || scheme == "https" else {
            return BrowserPolicy(decision: blocked, reason: "That does not look like a web address.", url: "", permissionKey: permissionKey)
        }
        if s.browserStrictHttps && scheme != "https" {
            return BrowserPolicy(decision: blocked, reason: "Strict HTTPS is on — only HTTPS pages can open.", url: normalized, permissionKey: permissionKey)
        }
        let host = normalizeDomain(components.host)
        if host.isEmpty {
            return BrowserPolicy(decision: blocked, reason: "That address has no valid domain.", url: normalized, permissionKey: permissionKey)
        }
        if isDomainListed(host, s.browserBlockedDomains) {
            return BrowserPolicy(decision: blocked, reason: "Blocked domain: \(host). Remove it from the blocklist in Settings → Browser to allow it.", url: normalized, permissionKey: permissionKey)
        }
        if s.browserSafeBrowsing && isSuspiciousUrl(normalized) {
            return BrowserPolicy(decision: blocked, reason: "Safe browsing blocked this address as suspicious.", url: normalized, permissionKey: permissionKey)
        }
        if !s.browserAllowedDomains.isEmpty && !isDomainListed(host, s.browserAllowedDomains) {
            return BrowserPolicy(decision: blocked, reason: "Only allowed domains can open — add \(host) in Settings → Browser.", url: normalized, permissionKey: permissionKey)
        }
        if !permissionKey.isEmpty {
            let mode = getPermission(s, permissionKey)
            if mode == .off {
                return BrowserPolicy(decision: blocked, reason: "\(permissionLabel(permissionKey)) is turned off in Settings → Browser.", url: normalized, permissionKey: permissionKey)
            }
            if mode == .ask && !force {
                return BrowserPolicy(decision: asked, reason: "\(permissionLabel(permissionKey)) needs your approval.", url: normalized, permissionKey: permissionKey)
            }
        }
        return BrowserPolicy(decision: allowed, reason: "", url: normalized, permissionKey: permissionKey)
    }

    /// Non-URL actions: master switch + the action's permission row.
    public static func checkAction(_ settings: AppSettings?, _ action: String?, force: Bool = false) -> BrowserPolicy {
        let s = settings ?? AppSettings()
        if !s.browserControlEnabled {
            return BrowserPolicy(decision: blocked, reason: "Browser Control is turned off in Settings → Browser.", url: "", permissionKey: "")
        }
        guard let key = permissionKeyForAction(action) else {
            return BrowserPolicy(decision: allowed, reason: "", url: "", permissionKey: "")
        }
        let mode = getPermission(s, key)
        if mode == .off {
            return BrowserPolicy(decision: blocked, reason: "\(permissionLabel(key)) is turned off in Settings → Browser.", url: "", permissionKey: key)
        }
        if mode == .ask && !force {
            return BrowserPolicy(decision: asked, reason: "\(permissionLabel(key)) needs your approval.", url: "", permissionKey: key)
        }
        return BrowserPolicy(decision: allowed, reason: "", url: "", permissionKey: key)
    }

    /// Short readable summary: the first sentences of the page text, trimmed to `maxChars`.
    public static func summarize(_ text: String?, maxChars: Int = 420) -> String {
        let clean = (text ?? "").replacingOccurrences(of: "\r", with: "").trimmingCharacters(in: .whitespacesAndNewlines)
        if clean.isEmpty { return "" }
        let lines = clean.components(separatedBy: "\n").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
        let joined = lines.joined(separator: " ")
        if joined.count <= maxChars { return joined }
        let slice = String(joined.prefix(maxChars))
        if let dot = slice.lastIndex(where: { $0 == "." || $0 == "!" || $0 == "?" }) {
            let pos = slice.distance(from: slice.startIndex, to: dot)
            if pos >= maxChars / 3 {
                return String(slice[..<dot]).trimmingCharacters(in: .whitespaces) + String(slice[dot])
            }
        }
        if let space = slice.lastIndex(of: " ") {
            return String(slice[..<space]).trimmingCharacters(in: CharacterSet(charactersIn: " ,;")) + "…"
        }
        return slice.trimmingCharacters(in: CharacterSet(charactersIn: " ,;")) + "…"
    }

    /* ------------------------------------------------------------------ activity log */

    @discardableResult
    public static func addLog(_ data: inout AppData, _ action: String, _ target: String, _ decision: String, _ detail: String = "", max: Int = 120) -> BrowserLogEntry {
        let entry = BrowserLogEntry(timestamp: Date(), action: action, target: target, decision: decision, detail: detail)
        data.browserLog.insert(entry, at: 0)
        if data.browserLog.count > max { data.browserLog.removeLast(data.browserLog.count - max) }
        return entry
    }

    /// Settings → Browser → Clear browsing data on macOS: removes the WebKit website data store's
    /// cache folders for Solar's bundle id. Chats, settings and the activity log stay untouched.
    public static func clearBrowsingData(cacheDirs: [URL]? = nil) -> Int {
        var removed = 0
        let fm = FileManager.default
        let dirs: [URL]
        if let cacheDirs = cacheDirs {
            dirs = cacheDirs
        } else {
            let caches = fm.urls(for: .cachesDirectory, in: .userDomainMask).first
            let appSupport = AppPaths.dataDir
            dirs = [
                caches?.appendingPathComponent("com.ranfeld.solar.mac", isDirectory: true),
                appSupport.appendingPathComponent("WebKit", isDirectory: true),
                AppPaths.cacheDir.appendingPathComponent("browser", isDirectory: true),
            ].compactMap { $0 }
        }
        for dir in dirs where fm.fileExists(atPath: dir.path) {
            if let items = try? fm.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil) {
                for item in items {
                    if (try? fm.removeItem(at: item)) != nil { removed += 1 }
                }
            }
        }
        return removed
    }
}
