// Solar for macOS 6.0.0 — The real AI Agent engine behind Settings → Agent and Chat's Agent Action
// cards. Detects real tool intents in a message (tasks · memory · device diagnostics · macOS apps,
// folders & System Settings · clipboard · Solar Browser · web search), enforces each tool's
// Allow / Ask / Off permission and returns a concise outcome for the Agent card.
// Parity with Solar for Windows 6.0.0 AgentEngine.cs (adapted to macOS hosts).
import Foundation

public enum AgentPermission: String, Sendable {
    case allow, ask, off
}

public struct AgentToolDef: Sendable, Identifiable, Hashable {
    public var id: String { key }
    public let key: String
    public let label: String
    public let detail: String
    public let defaultPermission: String

    public init(key: String, label: String, detail: String, defaultPermission: String) {
        self.key = key
        self.label = label
        self.detail = detail
        self.defaultPermission = defaultPermission
    }
}

public struct AgentRequest: Codable, Sendable, Hashable {
    public var toolKey: String = ""
    public var action: String = ""
    public var title: String = ""
    public var detail: String = ""
    public var arg1: String = ""
    public var arg2: String = ""

    public init(toolKey: String = "", action: String = "", title: String = "", detail: String = "", arg1: String = "", arg2: String = "") {
        self.toolKey = toolKey
        self.action = action
        self.title = title
        self.detail = detail
        self.arg1 = arg1
        self.arg2 = arg2
    }
}

public struct AgentOutcome: Sendable {
    public var ok: Bool = false
    /// done | pending | denied | off | error | blocked
    public var status: String = "done"
    public var toolKey: String = ""
    public var title: String = ""
    public var summary: String = ""
    public var detail: String = ""
    public var sources: [SourceLink] = []

    public init(ok: Bool = false, status: String = "done", toolKey: String = "", title: String = "",
                summary: String = "", detail: String = "", sources: [SourceLink] = []) {
        self.ok = ok
        self.status = status
        self.toolKey = toolKey
        self.title = title
        self.summary = summary
        self.detail = detail
        self.sources = sources
    }
}

/// macOS-facing hooks the Agent needs (implemented by the app with AppKit / the in-app browser).
public protocol AgentHost: AnyObject, Sendable {
    func openBrowser(_ url: String) -> Bool
    func readClipboardText() -> String?
    func openFolder(_ key: String) -> Bool
    func openSetting(_ key: String) -> Bool
    func openApp(_ key: String) -> Bool
}

public enum AgentEngine {
    public static let toolWebSearch = "web.search"
    public static let toolBrowserOpen = "browser.open"
    public static let toolFilesRead = "files.read"
    public static let toolImageGenerate = "image.generate"
    public static let toolTasks = "tasks.manage"
    public static let toolMemory = "memory.manage"
    public static let toolDevice = "device.diagnostics"
    public static let toolWindows = "windows.launch"
    public static let toolClipboard = "clipboard.read"

    public static let permAllow = "allow"
    public static let permAsk = "ask"
    public static let permOff = "off"

    /// The 9 per-tool permission rows of Settings → Agent (exact order & wording).
    public static let tools: [AgentToolDef] = [
        AgentToolDef(key: toolWebSearch, label: "Web Research & Search", detail: "Let the Agent run live web searches and use online sources.", defaultPermission: permAllow),
        AgentToolDef(key: toolBrowserOpen, label: "Open Websites (Solar Browser)", detail: "Open a link in Solar’s built-in browser.", defaultPermission: permAllow),
        AgentToolDef(key: toolFilesRead, label: "Image & File Reading", detail: "Read attached images, PDFs, documents and data files.", defaultPermission: permAllow),
        AgentToolDef(key: toolImageGenerate, label: "Real AI Image Generation", detail: "Create a real AI image from a prompt.", defaultPermission: permAllow),
        AgentToolDef(key: toolTasks, label: "Manage Tasks (create / complete / list)", detail: "Add tasks, mark them done and read your task list from Chat.", defaultPermission: permAllow),
        AgentToolDef(key: toolMemory, label: "Manage Memory (save / read)", detail: "Remember facts and forget them — secrets are scrubbed first.", defaultPermission: permAllow),
        AgentToolDef(key: toolDevice, label: "System & Device Diagnostics (battery / CPU / RAM / disk / network)", detail: "Read live battery, CPU, RAM, disk and network status.", defaultPermission: permAllow),
        AgentToolDef(key: toolWindows, label: "Launch Mac Apps, Folders & Settings", detail: "Open folders, apps and System Settings pages on this Mac.", defaultPermission: permAsk),
        AgentToolDef(key: toolClipboard, label: "Read Clipboard", detail: "Read the text currently on the clipboard.", defaultPermission: permAsk),
    ]

    public static func tool(_ key: String) -> AgentToolDef? {
        tools.first(where: { $0.key == key })
    }

    public static func toolLabel(_ key: String) -> String {
        tool(key)?.label ?? key
    }

    /* ------------------------------------------------------------------ permissions */

    public static func parsePermission(_ value: String?) -> AgentPermission {
        switch (value ?? "").trimmingCharacters(in: .whitespaces).lowercased() {
        case permAsk: return .ask
        case permOff: return .off
        default: return .allow
        }
    }

    public static func toSettingValue(_ p: AgentPermission) -> String {
        p.rawValue
    }

    public static func permissionLabel(_ value: String?) -> String {
        switch parsePermission(value) {
        case .ask: return "Ask"
        case .off: return "Off"
        default: return "Allow"
        }
    }

    /// The effective permission for a tool (stored value, else the tool's default).
    public static func getPermission(_ settings: AppSettings?, _ toolKey: String) -> AgentPermission {
        if let stored = settings?.agentPermissions[toolKey], !stored.trimmingCharacters(in: .whitespaces).isEmpty {
            return parsePermission(stored)
        }
        return parsePermission(tool(toolKey)?.defaultPermission ?? permAllow)
    }

    public static func getPermissionValue(_ settings: AppSettings?, _ toolKey: String) -> String {
        toSettingValue(getPermission(settings, toolKey))
    }

    public static func setPermission(_ settings: inout AppSettings, _ toolKey: String, _ value: String) {
        settings.agentPermissions[toolKey] = toSettingValue(parsePermission(value))
    }

    /* ------------------------------------------------------------------ detection */

    private static let clipboardRx = RegexBox("\\b(read|show|see|paste|get|display|what('?s| is))\\b[^.?!]{0,30}\\bclipboard\\b|\\bclipboard\\b[^.?!]{0,20}\\b(content|text|read|show|display)\\b", [.caseInsensitive])
    private static let taskListRx = RegexBox("\\b(what('?s| is| are)?\\s+(on\\s+)?my\\s+tasks?|list\\s+(my\\s+|all\\s+)?tasks?|show\\s+(my\\s+|all\\s+)?tasks?|my\\s+tasks?|task\\s+list|tasks?\\s+list|what\\s+tasks\\s+do\\s+i\\s+have)\\b", [.caseInsensitive])
    private static let taskAddRx = RegexBox("^(?:add|create|new|make)\\s+(?:a\\s+|an\\s+|the\\s+)?(?:task|to-?do|reminder)\\s*[:\\-–]?\\s*(?<x>.+)$|^remind\\s+me\\s+to\\s+(?<x>.+)$|^add\\s+(?<x>.+?)\\s+to\\s+(?:my\\s+)?(?:tasks?|to-?do(?:\\s+list)?)$", [.caseInsensitive])
    private static let taskDoneRx = RegexBox("^(?:mark|complete|finish|check\\s+off|close)\\s+(?<x>.+)$", [.caseInsensitive])
    private static let memoryListRx = RegexBox("\\b(what\\s+do\\s+you\\s+remember|show\\s+(my\\s+)?memor(?:y|ies)|list\\s+(my\\s+)?memor(?:y|ies)|my\\s+memor(?:y|ies)|saved\\s+memor(?:y|ies))\\b", [.caseInsensitive])
    private static let memoryForgetRx = RegexBox("^(?:forget|remove)\\s+(?:that\\s+|about\\s+)?(?<x>.+)$", [.caseInsensitive])
    private static let memorySaveRx = RegexBox("^(?:please\\s+)?remember\\s+(?:that\\s+)?(?<x>.+)$|^save\\s+to\\s+memory\\s*[:\\-–]?\\s*(?<x>.+)$", [.caseInsensitive])
    private static let openRx = RegexBox("^(?:open|launch|start|go\\s+to)\\s+(?:the\\s+)?(?<x>.+?)[.!]?$", [.caseInsensitive])
    private static let webSearchRx = RegexBox("^(?:search\\s+(?:the\\s+)?(?:web|internet|online)\\s+for|web\\s+search(?:\\s+for)?|search\\s+for|look\\s+up|google)\\s+(?<x>.+?)[.!]?$", [.caseInsensitive])
    private static let deviceIntentRx = RegexBox("\\b(check|how\\s+much|how\\s+full|how\\s+fast|what('?s| is)\\s+my|status|usage|show|am\\s+i|do\\s+i\\s+have|free\\s+space|left|remaining|is\\s+my|info|snapshot|diagnos|using|how\\s+is\\s+my)\\b", [.caseInsensitive])
    private static let deviceKeywordRx = RegexBox("\\b(battery|charge|charging|cpu|processor|ram|memory|disk|storage|drive|space|online|offline|internet|network|wi-?fi|connection|system|device|pc|computer|laptop|mac)\\b", [.caseInsensitive])
    private static let explicitDeviceRx = RegexBox("^(battery|charge|cpu|ram|memory|disk|storage|network|system|device)(\\s+(status|info|usage|check|snapshot))?\\??$", [.caseInsensitive])
    private static let markDoneRx = RegexBox("\\b(done|completed?|finished)\\b", [.caseInsensitive])
    private static let quotedTaskRx = RegexBox("(?i)\\b(list|all)\\b")

    private static func named(_ m: NSTextCheckingResult, _ name: String, in s: String) -> String {
        let r = m.range(withName: name)
        guard r.location != NSNotFound, let sr = Range(r, in: s) else { return "" }
        return String(s[sr])
    }

    /// Parses a Chat message into an Agent tool request, or nil when it is an ordinary chat/question.
    public static func detect(_ text: String?) -> AgentRequest? {
        guard let raw = text, !raw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        let original = RegexBox("\\s+").replace(raw.trimmingCharacters(in: .whitespacesAndNewlines), with: " ")
        let lower = original.lowercased()

        // ---- 1. Clipboard
        if clipboardRx.matches(lower) {
            return AgentRequest(toolKey: toolClipboard, action: "clipboard.read", title: "Read clipboard", detail: "Read the text currently on the clipboard")
        }

        // ---- 2. Tasks
        if taskListRx.matches(lower) {
            return AgentRequest(toolKey: toolTasks, action: "task.list", title: "Task list", detail: "Read your tasks")
        }
        if taskDoneRx.matches(original) && (lower.contains("task") || markDoneRx.matches(lower)) {
            let m = taskDoneRx.firstMatch(original)!
            var body = named(m, "x", in: original).trimmingCharacters(in: .whitespaces)
            body = RegexBox("^(?:the\\s+)?tasks?\\s+", [.caseInsensitive]).replace(body, with: "")
            body = RegexBox("\\s+(?:as\\s+)?(?:done|completed?|finished)\\s*[.!]?$", [.caseInsensitive]).replace(body, with: "").trimmingCharacters(in: .whitespaces)
            body = unquote(body)
            if !body.isEmpty && !RegexBox("\\b(list|all)\\b", [.caseInsensitive]).matches(body) {
                return AgentRequest(toolKey: toolTasks, action: "task.done", title: "Complete task", detail: body, arg1: body)
            }
        }
        if let add = taskAddRx.firstMatch(original) {
            var x = unquote(named(add, "x", in: original).trimmingCharacters(in: .whitespaces))
            x = RegexBox("^to\\s+", [.caseInsensitive]).replace(x, with: "").trimmingCharacters(in: .whitespaces)
            x = RegexBox("\\s+(?:to|in)\\s+(?:my\\s+)?tasks?$", [.caseInsensitive]).replace(x, with: "").trimmingCharacters(in: .whitespaces)
            if !x.isEmpty {
                return AgentRequest(toolKey: toolTasks, action: "task.add", title: "Add task", detail: x, arg1: x)
            }
        }

        // ---- 3. Memory
        if memoryListRx.matches(lower) {
            return AgentRequest(toolKey: toolMemory, action: "memory.list", title: "Memory", detail: "Read your saved memories")
        }
        if let forget = memoryForgetRx.firstMatch(original) {
            var x = unquote(named(forget, "x", in: original).trimmingCharacters(in: .whitespaces))
            x = RegexBox("\\s+(?:from\\s+)?(?:your\\s+)?memory$", [.caseInsensitive]).replace(x, with: "").trimmingCharacters(in: .whitespaces)
            if !x.isEmpty {
                return AgentRequest(toolKey: toolMemory, action: "memory.forget", title: "Forget memory", detail: x, arg1: x)
            }
        }
        if let remember = memorySaveRx.firstMatch(original) {
            let x = unquote(named(remember, "x", in: original).trimmingCharacters(in: .whitespaces))
            if !x.isEmpty {
                return AgentRequest(toolKey: toolMemory, action: "memory.save", title: "Save to Memory", detail: x, arg1: x)
            }
        }

        // ---- 4. Open … (folders, apps, System Settings pages, websites)
        if let open = openRx.firstMatch(original) {
            let target = named(open, "x", in: original).trimmingCharacters(in: .whitespaces)
            if let req = classifyOpen(target, lower: target.lowercased()) { return req }
        }

        // ---- 5. Device diagnostics
        if explicitDeviceRx.matches(lower) || (deviceKeywordRx.matches(lower) && deviceIntentRx.matches(lower)) {
            let focus: String
            if RegexBox("battery|charge", [.caseInsensitive]).matches(lower) { focus = "battery" }
            else if RegexBox("\\bcpu\\b|processor", [.caseInsensitive]).matches(lower) { focus = "cpu" }
            else if RegexBox("\\bram\\b|memory|using", [.caseInsensitive]).matches(lower) { focus = "ram" }
            else if RegexBox("disk|storage|drive|space", [.caseInsensitive]).matches(lower) { focus = "disk" }
            else if RegexBox("online|offline|internet|network|wi-?fi|connection", [.caseInsensitive]).matches(lower) { focus = "network" }
            else { focus = "all" }
            return AgentRequest(toolKey: toolDevice, action: "device.snapshot", title: "System snapshot", detail: focus, arg1: focus)
        }

        // ---- 6. Explicit web search
        if let ws = webSearchRx.firstMatch(original) {
            let q = unquote(named(ws, "x", in: original).trimmingCharacters(in: .whitespaces))
            if !q.isEmpty {
                return AgentRequest(toolKey: toolWebSearch, action: "web.search", title: "Web search", detail: q, arg1: q)
            }
        }
        return nil
    }

    private static func unquote(_ input: String) -> String {
        var s = input.trimmingCharacters(in: .whitespaces)
        if s.count >= 2 {
            let first = s.first!
            let last = s.last!
            if (first == "\"" && last == "\"") || (first == "“" && last == "”") || (first == "'" && last == "'") {
                s = String(s.dropFirst().dropLast()).trimmingCharacters(in: .whitespaces)
            }
        }
        return s.trimmingCharacters(in: CharacterSet(charactersIn: ".!?,;: ")).trimmingCharacters(in: .whitespaces)
    }

    private static func classifyOpen(_ target: String, lower tl: String) -> AgentRequest? {
        // website / URL → Solar Browser
        var cleaned = RegexBox("^(?:the\\s+)?(?:website|site|url|web\\s*page|page)\\s+").replace(tl, with: "")
        cleaned = RegexBox("\\s+(?:website|site|url)$").replace(cleaned, with: "")
        let urlRx = RegexBox("^https?://[^\\s]+$")
        let domainRx = RegexBox("^(?:www\\.)?[a-z0-9-]+(\\.[a-z0-9-]+)+(?:[:/?#][^\\s]*)?$")
        if urlRx.matches(cleaned) || domainRx.matches(cleaned) {
            let url = cleaned.hasPrefix("http") ? cleaned : "https://" + cleaned
            return AgentRequest(toolKey: toolBrowserOpen, action: "browser.open", title: "Open website", detail: url, arg1: url)
        }

        // macOS System Settings deep-links
        var setting: (key: String, label: String)? = nil
        if RegexBox("\\bbluetooth\\b").matches(tl) { setting = ("bluetooth", "Bluetooth settings") }
        else if RegexBox("\\bwi-?fi\\b|\\bwlan\\b|\\bnetwork\\b").matches(tl) { setting = ("wifi", "Wi-Fi & Network settings") }
        else if RegexBox("\\bdisplay\\b|\\bscreen\\b").matches(tl) { setting = ("display", "Display settings") }
        else if RegexBox("\\bsound\\b|\\bvolume\\b|\\baudio\\b").matches(tl) { setting = ("sound", "Sound settings") }
        else if RegexBox("\\bnotifications?\\b").matches(tl) { setting = ("notifications", "Notifications settings") }
        else if RegexBox("\\bprivacy\\b|\\bsecurity\\b").matches(tl) { setting = ("privacy", "Privacy & Security settings") }
        else if RegexBox("\\bbattery\\b|\\bpower\\b").matches(tl) { setting = ("battery", "Battery settings") }
        else if RegexBox("\\bappearance\\b").matches(tl) { setting = ("appearance", "Appearance settings") }
        else if RegexBox("\\bsettings\\b").matches(tl) { setting = ("settings", "System Settings") }
        if let setting = setting, (tl.contains("setting") || setting.key != "settings" || tl == "settings") {
            return AgentRequest(toolKey: toolWindows, action: "windows.launch", title: "Open " + setting.label,
                                detail: setting.label, arg1: "setting:" + setting.key, arg2: setting.key)
        }

        // Folders
        var folder: (key: String, label: String)? = nil
        if RegexBox("\\bdownloads?\\b").matches(tl) { folder = ("downloads", "Downloads folder") }
        else if RegexBox("\\bdocuments?\\b").matches(tl) { folder = ("documents", "Documents folder") }
        else if RegexBox("\\bpictures\\b|\\bphotos\\b").matches(tl) { folder = ("pictures", "Pictures folder") }
        else if RegexBox("\\bdesktop\\b").matches(tl) { folder = ("desktop", "Desktop folder") }
        else if RegexBox("\\bfinder\\b|\\bfile\\s*explorer\\b").matches(tl) { folder = ("explorer", "Finder") }
        if let folder = folder {
            return AgentRequest(toolKey: toolWindows, action: "windows.launch", title: "Open " + folder.label,
                                detail: folder.label, arg1: "folder:" + folder.key, arg2: folder.key)
        }

        // Mac apps
        var app: (key: String, label: String)? = nil
        if RegexBox("\\bcalculator\\b|\\bcalc\\b").matches(tl) { app = ("calculator", "Calculator") }
        else if RegexBox("\\bnotes?\\b|\\bnotepad\\b").matches(tl) { app = ("notes", "Notes") }
        else if RegexBox("\\btextedit\\b").matches(tl) { app = ("textedit", "TextEdit") }
        if let app = app {
            return AgentRequest(toolKey: toolWindows, action: "windows.launch", title: "Open " + app.label,
                                detail: app.label, arg1: "app:" + app.key, arg2: app.key)
        }
        return nil
    }

    /* ------------------------------------------------------------------ execution */

    /// Runs a tool request. Enforces the tool permission: Off → refused, Ask (unless `force`) → pending.
    public static func run(_ req: AgentRequest, store: SolarStore, settings: AppSettings,
                           device: DeviceService? = nil, host: AgentHost? = nil, force: Bool = false) async -> AgentOutcome {
        let perm = getPermission(settings, req.toolKey)
        if perm == .off {
            return AgentOutcome(ok: false, status: "off", toolKey: req.toolKey, title: req.title,
                                summary: "\(toolLabel(req.toolKey)) is turned off in Settings → Agent.", detail: req.detail)
        }
        if perm == .ask && !force {
            return AgentOutcome(ok: false, status: "pending", toolKey: req.toolKey, title: req.title,
                                summary: "Waiting for your approval", detail: req.detail)
        }
        do {
            switch req.action {
            case "task.add": return addTask(req, store: store)
            case "task.done": return completeTask(req, store: store)
            case "task.list": return listTasks(store: store)
            case "memory.save": return saveMemory(req, store: store)
            case "memory.forget": return forgetMemory(req, store: store)
            case "memory.list": return listMemories(store: store)
            case "device.snapshot": return await deviceSnapshot(req, device: device)
            case "windows.launch": return launchMac(req, device: device, host: host)
            case "clipboard.read": return readClipboard(req, settings: settings, host: host)
            case "browser.open": return openBrowser(req, settings: settings, store: store, host: host, force: force)
            case "web.search": return await webSearch(req)
            default:
                return AgentOutcome(ok: false, status: "error", toolKey: req.toolKey, title: req.title,
                                    summary: "That Agent tool is not available.", detail: req.detail)
            }
        } catch {
            return AgentOutcome(ok: false, status: "error", toolKey: req.toolKey, title: req.title,
                                summary: "The Agent could not finish that action: \(error.localizedDescription)", detail: req.detail)
        }
    }

    private static func addTask(_ req: AgentRequest, store: SolarStore) -> AgentOutcome {
        var title = MemoryService.scrubSecrets(req.arg1).trimmingCharacters(in: .whitespaces)
        if title.isEmpty { title = req.arg1.trimmingCharacters(in: .whitespaces) }
        var active = 0, done = 0
        store.mutate { data in
            data.tasks.insert(TaskItem(title: title, priority: .medium, createdAt: Date()), at: 0)
            active = data.tasks.filter { !$0.done }.count
            done = data.tasks.filter { $0.done }.count
        }
        return AgentOutcome(ok: true, status: "done", toolKey: toolTasks, title: "Task added",
                            summary: "Added task: \(title)", detail: "Tasks · \(active) active · \(done) done")
    }

    private static func completeTask(_ req: AgentRequest, store: SolarStore) -> AgentOutcome {
        let q = req.arg1.trimmingCharacters(in: .whitespaces)
        var resultTitle: String?
        var active = 0, done = 0, total = 0
        store.mutate { data in
            if let idx = data.tasks.firstIndex(where: { $0.title.lowercased() == q.lowercased() })
                ?? data.tasks.firstIndex(where: { $0.title.lowercased().contains(q.lowercased()) })
                ?? data.tasks.firstIndex(where: { q.lowercased().contains($0.title.lowercased()) }) {
                data.tasks[idx].done = true
                resultTitle = data.tasks[idx].title
            }
            active = data.tasks.filter { !$0.done }.count
            done = data.tasks.filter { $0.done }.count
            total = data.tasks.count
        }
        guard let title = resultTitle else {
            return AgentOutcome(ok: false, status: "error", toolKey: toolTasks, title: "Task not found",
                                summary: "I couldn’t find a task matching “\(q)”.", detail: "\(total) tasks saved")
        }
        return AgentOutcome(ok: true, status: "done", toolKey: toolTasks, title: "Task completed",
                            summary: "Completed task: \(title)", detail: "Tasks · \(active) active · \(done) done")
    }

    private static func listTasks(store: SolarStore) -> AgentOutcome {
        let tasks = store.snapshot().tasks
        let active = tasks.filter { !$0.done }.count
        let done = tasks.filter { $0.done }.count
        if tasks.isEmpty {
            return AgentOutcome(ok: true, status: "done", toolKey: toolTasks, title: "Task list",
                                summary: "You have no tasks yet.", detail: "Say “add a task …” to create one.")
        }
        let lines = tasks.prefix(10).map { "\($0.done ? "✓" : "○") \($0.title)" }.joined(separator: "\n")
        return AgentOutcome(ok: true, status: "done", toolKey: toolTasks, title: "Task list",
                            summary: "\(active) active · \(done) done", detail: lines)
    }

    private static func saveMemory(_ req: AgentRequest, store: SolarStore) -> AgentOutcome {
        let clean = MemoryService.scrubSecrets(req.arg1).trimmingCharacters(in: .whitespaces)
        if clean.isEmpty || clean.lowercased() == "[removed]" {
            return AgentOutcome(ok: false, status: "error", toolKey: toolMemory, title: "Memory",
                                summary: "That looked like a secret — nothing was saved.", detail: "")
        }
        store.mutate { data in
            data.memories.insert(MemoryItem(text: clean, source: "manual", createdAt: Date()), at: 0)
        }
        return AgentOutcome(ok: true, status: "done", toolKey: toolMemory, title: "Saved to Memory",
                            summary: "Saved to Memory", detail: clean)
    }

    private static func forgetMemory(_ req: AgentRequest, store: SolarStore) -> AgentOutcome {
        let q = req.arg1.trimmingCharacters(in: .whitespaces)
        var removed: [String] = []
        var left = 0
        store.mutate { data in
            let hits = data.memories.filter { $0.text.lowercased().contains(q.lowercased()) }
            removed = hits.map { $0.text }
            data.memories.removeAll { $0.text.lowercased().contains(q.lowercased()) }
            left = data.memories.count
        }
        if removed.isEmpty {
            return AgentOutcome(ok: false, status: "error", toolKey: toolMemory, title: "Memory",
                                summary: "I couldn’t find a memory matching “\(q)”.", detail: "\(left) memories saved")
        }
        let summary = removed.count == 1 ? "Forgot: \(removed[0])" : "Forgot \(removed.count) memories matching “\(q)”"
        return AgentOutcome(ok: true, status: "done", toolKey: toolMemory, title: "Forgot",
                            summary: summary, detail: "\(left) memories left")
    }

    private static func listMemories(store: SolarStore) -> AgentOutcome {
        let memories = store.snapshot().memories
        if memories.isEmpty {
            return AgentOutcome(ok: true, status: "done", toolKey: toolMemory, title: "Memory",
                                summary: "Nothing is saved in Memory yet.", detail: "Say “remember that …” to save something.")
        }
        let lines = memories.prefix(8).map { "• " + TextUtil.truncate($0.text, 90) }.joined(separator: "\n")
        return AgentOutcome(ok: true, status: "done", toolKey: toolMemory, title: "Memory",
                            summary: "\(memories.count) memories saved", detail: lines)
    }

    private static func deviceSnapshot(_ req: AgentRequest, device: DeviceService?) async -> AgentOutcome {
        let svc = device ?? DeviceService()
        var snap = svc.snapshot()
        if snap.cpuPercent == nil {
            // prime the CPU delta and read once more after a short beat (still real OS counters)
            try? await Task.sleep(nanoseconds: 80_000_000)
            snap = svc.snapshot()
        }
        let detail = DeviceService.rows(snap).map { "\($0.label): \($0.value)" }.joined(separator: "\n")
        return AgentOutcome(ok: true, status: "done", toolKey: toolDevice, title: "System snapshot",
                            summary: DeviceService.summaryLine(snap), detail: detail)
    }

    private static func launchMac(_ req: AgentRequest, device: DeviceService?, host: AgentHost?) -> AgentOutcome {
        let parts = req.arg1.components(separatedBy: ":")
        let type = parts.count > 1 ? parts[0] : ""
        let key = parts.count > 1 ? parts[1] : req.arg2
        var ok = false
        if let host = host {
            switch type {
            case "setting": ok = host.openSetting(key)
            case "folder": ok = host.openFolder(key)
            case "app": ok = host.openApp(key)
            default: ok = false
            }
        }
        if !ok {
            return AgentOutcome(ok: false, status: "error", toolKey: toolWindows, title: req.title,
                                summary: "I couldn’t open \(req.detail) on this Mac.", detail: req.detail)
        }
        return AgentOutcome(ok: true, status: "done", toolKey: toolWindows, title: "Opened",
                            summary: "Opened \(req.detail)", detail: "Launched with macOS.")
    }

    private static func readClipboard(_ req: AgentRequest, settings: AppSettings, host: AgentHost?) -> AgentOutcome {
        if !settings.clipboardAccess {
            return AgentOutcome(ok: false, status: "off", toolKey: toolClipboard, title: "Clipboard",
                                summary: "Clipboard quick-access is turned off in Settings → Device.", detail: "")
        }
        let text = host?.readClipboardText()
        if let text = text, !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return AgentOutcome(ok: true, status: "done", toolKey: toolClipboard, title: "Clipboard",
                                summary: "Read the clipboard", detail: TextUtil.truncate(text.trimmingCharacters(in: .whitespacesAndNewlines), 1200))
        }
        return AgentOutcome(ok: true, status: "done", toolKey: toolClipboard, title: "Clipboard",
                            summary: "Your clipboard is empty.", detail: "")
    }

    private static func openBrowser(_ req: AgentRequest, settings: AppSettings, store: SolarStore, host: AgentHost?, force: Bool) -> AgentOutcome {
        let url = req.arg1.trimmingCharacters(in: .whitespaces)
        let policy = BrowserControlService.checkUrl(settings, url, permissionKey: BrowserControlService.permOpenLinks, force: force)
        if policy.isBlocked {
            store.mutate { data in
                BrowserControlService.addLog(&data, BrowserControlService.actOpenUrl, policy.url.isEmpty ? url : policy.url, BrowserControlService.blocked, policy.reason)
            }
            return AgentOutcome(ok: false, status: "blocked", toolKey: toolBrowserOpen, title: req.title,
                                summary: policy.reason, detail: url)
        }
        if policy.needsApproval {
            store.mutate { data in
                BrowserControlService.addLog(&data, BrowserControlService.actOpenUrl, policy.url, BrowserControlService.asked, policy.reason)
            }
            return AgentOutcome(ok: false, status: "pending", toolKey: toolBrowserOpen, title: req.title,
                                summary: "Waiting for your approval", detail: url)
        }
        let target = policy.url.isEmpty ? url : policy.url
        let ok = host?.openBrowser(target) ?? false
        if !ok {
            store.mutate { data in
                BrowserControlService.addLog(&data, BrowserControlService.actOpenUrl, target, BrowserControlService.blocked, "Could not open the Solar Browser")
            }
            return AgentOutcome(ok: false, status: "error", toolKey: toolBrowserOpen, title: req.title,
                                summary: "I couldn’t open \(target).", detail: target)
        }
        store.mutate { data in
            BrowserControlService.addLog(&data, BrowserControlService.actOpenUrl, target, BrowserControlService.allowed, "Opened in Solar Browser")
        }
        return AgentOutcome(ok: true, status: "done", toolKey: toolBrowserOpen, title: "Opened in Solar Browser",
                            summary: "Opened in Solar Browser: " + BrowserURL.domainOf(target), detail: target)
    }

    private static func webSearch(_ req: AgentRequest) async -> AgentOutcome {
        let query = req.arg1.trimmingCharacters(in: .whitespaces)
        let engine = SearchEngine()
        let report = await engine.search(query, max: 8)
        if report.items.isEmpty {
            return AgentOutcome(ok: true, status: "done", toolKey: toolWebSearch, title: "Web search",
                                summary: "No web results found for “\(query)”.",
                                detail: report.live ? "" : "The search engines are unreachable right now.")
        }
        let lines = report.items.prefix(5).enumerated().map { idx, r in
            "\(idx + 1). \(TextUtil.truncate(r.title, 90)) — \(r.publisher.isEmpty ? r.domain : r.publisher)"
        }.joined(separator: "\n")
        let sources = report.items.map { SourceLink(title: $0.title, url: $0.url, publisher: $0.publisher, domain: $0.domain) }
        return AgentOutcome(ok: true, status: "done", toolKey: toolWebSearch, title: "Web search",
                            summary: "Web search: \(report.items.count) results for “\(query)”",
                            detail: lines, sources: sources)
    }

    /* ------------------------------------------------------------------ cards + log */

    public static func serialize(_ req: AgentRequest) -> String {
        let encoder = JSONEncoder()
        guard let data = try? encoder.encode(req) else { return "" }
        return String(data: data, encoding: .utf8) ?? ""
    }

    public static func deserialize(_ json: String?) -> AgentRequest? {
        guard let json = json, !json.trimmingCharacters(in: .whitespaces).isEmpty else { return nil }
        return try? JSONDecoder().decode(AgentRequest.self, from: Data(json.utf8))
    }

    public static func cardFor(_ req: AgentRequest, _ outcome: AgentOutcome) -> AgentCard {
        var rt = outcome.summary
        var rd = outcome.detail
        switch req.action {
        case "device.snapshot":
            rt = outcome.title.isEmpty ? "System snapshot" : outcome.title
            rd = outcome.summary.isEmpty ? outcome.detail : outcome.summary + (outcome.detail.isEmpty ? "" : "\n" + outcome.detail)
        case "memory.save":
            rt = outcome.title.isEmpty ? "Saved to Memory" : outcome.title
            rd = outcome.detail
        case "task.list", "memory.list":
            rt = outcome.title.isEmpty ? req.title : outcome.title
            rd = outcome.summary.isEmpty ? outcome.detail : outcome.summary + (outcome.detail.isEmpty ? "" : "\n" + outcome.detail)
        case "clipboard.read":
            rt = "Clipboard"
            rd = (outcome.summary.isEmpty ? "" : outcome.summary) + (outcome.detail.isEmpty ? "" : "\n" + outcome.detail)
        case "browser.open":
            rt = outcome.summary.isEmpty ? req.title : outcome.summary
            rd = outcome.detail
        default:
            if rt.isEmpty { rt = outcome.title.isEmpty ? req.title : outcome.title }
        }
        return AgentCard(kind: "action", toolKey: req.toolKey, action: req.action, title: req.title,
                         detail: req.detail, status: outcome.status, resultTitle: rt.trimmingCharacters(in: .whitespaces),
                         resultDetail: rd, payload: "", at: Date())
    }

    /// Builds the pending Allow once / Deny approval card for a request whose tool is Ask.
    public static func pendingCard(_ req: AgentRequest) -> AgentCard {
        AgentCard(kind: "approval", toolKey: req.toolKey, action: req.action, title: req.title,
                  detail: req.detail, status: "pending", resultTitle: "", resultDetail: "",
                  payload: serialize(req), at: Date())
    }

    /// Builds the "turned off in Settings → Agent" card for a blocked tool.
    public static func offCard(_ req: AgentRequest, summary: String? = nil) -> AgentCard {
        AgentCard(kind: "action", toolKey: req.toolKey, action: req.action, title: req.title,
                  detail: req.detail, status: "off", resultTitle: toolLabel(req.toolKey),
                  resultDetail: summary ?? "\(toolLabel(req.toolKey)) is turned off in Settings → Agent.",
                  payload: "", at: Date())
    }

    public static func logFrom(_ req: AgentRequest, _ outcome: AgentOutcome) -> AgentActivityItem {
        AgentActivityItem(at: Date(), toolKey: req.toolKey,
                          title: outcome.title.isEmpty ? req.title : outcome.title,
                          detail: outcome.summary.isEmpty ? req.detail : outcome.summary,
                          status: outcome.status)
    }

    public static func logFrom(toolKey: String, title: String, detail: String, status: String) -> AgentActivityItem {
        AgentActivityItem(at: Date(), toolKey: toolKey, title: title, detail: detail, status: status)
    }

    public static func addLog(_ data: inout AppData, _ entry: AgentActivityItem, max: Int = 60) {
        data.agentLog.insert(entry, at: 0)
        if data.agentLog.count > max { data.agentLog.removeLast(data.agentLog.count - max) }
    }
}
