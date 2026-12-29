// Solar for macOS 6.0.0 — Coding Studio engine. Detects coding / app-building requests, drives the
// upgraded AI Brain with the strict multi-file output contract (<<<TITLE>>> · <<<SUMMARY>>> ·
// <<<FILE:name>>> … <<<END>>>), parses the files robustly (file blocks · JSON map · fenced blocks ·
// single HTML document), saves projects under ~/Library/Application Support/Solar/Projects/{id}/,
// checks syntax (tags / braces / JSON), bundles a live preview document (with the
// window.webkit.messageHandlers.solarConsole bridge) and exports a .zip.
// Parity with Solar for Windows 6.0.0 CodingEngine.cs.
import Foundation

public struct CodingParseResult: Sendable {
    public var files: [CodingFile]
    public var title: String
    public var summary: String
}

public struct CodingRunResult: Sendable {
    public var ok: Bool
    public var project: CodingProject?
    public var error: String?
    public var raw: String?
    public var route: String

    public init(ok: Bool, project: CodingProject? = nil, error: String? = nil, raw: String? = nil, route: String = "") {
        self.ok = ok
        self.project = project
        self.error = error
        self.raw = raw
        self.route = route
    }
}

public struct PreviewOutline: Sendable {
    public var title: String
    public var outline: [String]
    public var stats: String
}

public enum CodingEngine {
    public static let webEntryOrder = ["index.html", "index.htm"]
    /// The real bundled preview written under {Projects}/{id}/_preview and loaded in the Coding Studio.
    public static let previewSubdir = "_preview"
    public static let previewVirtualHost = "solar-preview.local"

    private static let fileBlockRx = RegexBox("<<<FILE:\\s*(?<name>[^>\\r\\n]+?)\\s*>>>\\r?\\n?(?<body>.*?)<<<END(?::[^>]*)?>>>", [.dotMatchesLineSeparators])
    private static let titleRx = RegexBox("<<<TITLE:\\s*(?<v>[^>\\r\\n]+?)\\s*>>>")
    private static let summaryRx = RegexBox("<<<SUMMARY:\\s*(?<v>[^>\\r\\n]+?)\\s*>>>")
    private static let fenceRx = RegexBox("```(?<lang>[A-Za-z0-9#+.\\-]*)\\s*\\r?\\n(?<code>.*?)```", [.dotMatchesLineSeparators])
    private static let fileMarkerRx = RegexBox("<<<FILE:\\s*([^>\\r\\n]+?)\\s*>>>")

    private static let buildVerbRx = RegexBox("\\b(build|create|make|write|code|develop|design|generate|scaffold|program|implement|craft|fix|debug|refactor|complete|finish|rewrite|improve|convert|clone)\\b", [.caseInsensitive])
    private static let codeNounRx = RegexBox("\\b(code|coding|program|script|app|apps|application|website|web\\s?site|web\\s?app|web\\s?page|landing\\s?page|game|calculator|dashboard|tool|component|widget|portfolio|to-?do(?:\\s+app)?|timer|stopwatch|clock|converter|editor|viewer|tracker|planner|form|api|server|bot|extension|plugin|interface|ui|html5?|css3?|js|javascript|ts|typescript|python|py|py3|c#|csharp|java|kotlin|swift|sql|json|xml|react|vue|angular|node\\.?js|regex|algorithm|function|class|method|endpoint|database|canvas|svg|markdown)\\b", [.caseInsensitive])
    private static let langRx = RegexBox("\\b(html5?|css3?|js|ts|py|py3|python|typescript|c#|csharp|\\.net|kotlin|swift|rust|golang|php|ruby|sql|react|vue|angular|node\\.?js|canvas|svg|json|xml|markdown|java)\\b", [.caseInsensitive])
    private static let searchLeadRx = RegexBox("^(?:/search\\b|search\\s+(?:the\\s+)?(?:web|internet|online)\\s+for\\b|search\\s+for\\b|web\\s+search\\b|google\\b)", [.caseInsensitive])
    private static let fixCodeRx = RegexBox("\\b(fix|debug|complete|finish|refactor|rewrite|optimi[sz]e|review|check)\\s+(this|my|the)\\s+(code|bug|error|script|function|program|app|website)\\b", [.caseInsensitive])
    private static let pastedCodeVerbRx = RegexBox("\\b(fix|debug|complete|finish|refactor|rewrite|optimi[sz]e|convert|explain|review|check)\\b", [.caseInsensitive])
    private static let codeCmdRx = RegexBox("^(?:please\\s+)?(?:can\\s+you\\s+|could\\s+you\\s+|i\\s+want\\s+(?:you\\s+)?to\\s+)?(?:code|program)\\b", [.caseInsensitive])
    private static let wantRx = RegexBox("\\b(i\\s+(?:want|need)|give\\s+me|let'?s\\s+(?:build|make|create))\\b", [.caseInsensitive])

    private static let titleVerbRx = RegexBox("^(?:please\\s+)?(?:(?:can|could|would)\\s+you\\s+)?(?:build|create|make|write|code|develop|design|generate|implement|craft|program|fix|debug)\\b\\s*", [.caseInsensitive])
    private static let titleMeRx = RegexBox("^(?:me|us)\\s+", [.caseInsensitive])
    private static let titleArticleRx = RegexBox("^(?:a|an|the|some)\\s+", [.caseInsensitive])
    private static let titleAdjRx = RegexBox("^(?:complete|full|simple|modern|beautiful|interactive|responsive|polished|runnable|working|small|nice|awesome|basic|clean|entire|whole|new)\\s+", [.caseInsensitive])
    private static let titleClauseRx = RegexBox("\\s+(?:with|using|in|for|that|which|where|from|by|and\\s+with)\\b", [.caseInsensitive])
    private static let cleanTitleRx = RegexBox("[\\r\\n\"`*#<>]+")
    private static let badFileCharsRx = RegexBox("[<>:\"|?*\\x00-\\x1F]")
    private static let innerFenceRx = RegexBox("^```[A-Za-z0-9#+.\\-]*\\n(.*?)\\n?```$", [.dotMatchesLineSeparators])
    private static let rawHtmlRx = RegexBox("<!DOCTYPE\\s+html|<html[\\s>]", [.caseInsensitive, .dotMatchesLineSeparators])
    private static let wsRx = RegexBox("\\s+")

    /* ------------------------------------------------------------------ intent */

    /// 6.0.0 — true when the message asks Solar to build, code, write, fix or finish software.
    public static func isCodingIntent(_ text: String?) -> Bool {
        let t = (text ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if t.count < 3 { return false }
        let lower = t.lowercased()

        // explicit search / image generation requests keep their own routes.
        if searchLeadRx.matches(lower) { return false }
        if ImageEngine.isImageIntent(t) { return false }

        // "fix this code" / pasted code with a code verb always counts.
        if fixCodeRx.matches(lower) { return true }
        if (t.contains("```") || t.contains("function ") || t.contains("def ") || t.contains("class ")) &&
            pastedCodeVerbRx.matches(lower) { return true }

        // "write HTML/CSS/JS/Python/C#/TypeScript/SQL …" or any build verb + software noun.
        let verb = buildVerbRx.matches(lower)
        if verb && codeNounRx.matches(lower) { return true }
        if verb && langRx.matches(lower) { return true }

        // "code a …", "program a …"
        if codeCmdRx.matches(lower) { return true }

        // "i want a/an … app/website/game"
        if wantRx.matches(lower) && codeNounRx.matches(lower) { return true }

        return false
    }

    /* ------------------------------------------------------------------ prompts */

    public static func buildCodingPrompt(_ userRequest: String, existingContext: String? = nil) -> String {
        var out = "Build the following project completely and return the files in the required format:\n\n"
        out += userRequest.trimmingCharacters(in: .whitespacesAndNewlines) + "\n"
        if let ctx = existingContext, !ctx.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            out += "\nCurrent project files (update, fix or extend them as needed):\n" + ctx + "\n"
        }
        return out
    }

    /* ------------------------------------------------------------------ title */

    public static func titleFromPrompt(_ prompt: String?) -> String {
        var t = (prompt ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        t = titleVerbRx.replace(t, with: "")
        t = titleMeRx.replace(t, with: "")
        t = titleArticleRx.replace(t, with: "")
        for _ in 0..<4 {
            let next = titleAdjRx.replace(t, with: "")
            if next == t { break }
            t = next
        }
        // stop at the first clause boundary
        var cut = t
        if let m = titleClauseRx.firstMatch(t), let r = Range(m.range, in: t) {
            cut = String(t[..<r.lowerBound])
        }
        cut = cut.trimmingCharacters(in: CharacterSet(charactersIn: " .,!?:;\"'"))
        var words = cut.components(separatedBy: " ").filter { !$0.isEmpty }
        if words.count > 5 { words = Array(words.prefix(5)) }
        if words.isEmpty { return "Solar Project" }
        let title = words.map { w -> String in
            guard let first = w.first else { return w }
            let rest = String(w.dropFirst())
            let isAllUpper = !rest.isEmpty && rest.allSatisfy { $0.isUppercase }
            return String(first).uppercased() + (isAllUpper ? rest.lowercased() : rest)
        }.joined(separator: " ")
        let clipped = title.count > 48 ? String(title.prefix(48)).trimmingCharacters(in: .whitespaces) : title
        return clipped.isEmpty ? "Solar Project" : clipped
    }

    public static func cleanTitle(_ raw: String?, fallback: String) -> String {
        var t = cleanTitleRx.replace(raw ?? "", with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
        t = t.trimmingCharacters(in: CharacterSet(charactersIn: ":-. "))
        if t.count > 48 { t = String(t.prefix(48)).trimmingCharacters(in: .whitespaces) }
        return t.count >= 2 ? t : fallback
    }

    /* ------------------------------------------------------------------ files & languages */

    public static func normalizeFileName(_ raw: String?) -> String {
        var n = (raw ?? "").trimmingCharacters(in: CharacterSet(charactersIn: "`\"' "))
        n = n.replacingOccurrences(of: "\\", with: "/")
        while n.hasPrefix("./") { n = String(n.dropFirst(2)) }
        while n.hasPrefix("/") { n.removeFirst() }
        let parts = n.components(separatedBy: "/")
            .filter { !$0.isEmpty && $0 != "." && $0 != ".." && !$0.contains(":") }
            .map { part -> String in
                let cleaned = badFileCharsRx.replace(part, with: "-")
                return cleaned.trimmingCharacters(in: .whitespaces)
            }
            .filter { !$0.isEmpty }
        n = parts.joined(separator: "/")
        if n.isEmpty { n = "file.txt" }
        if n.count > 90 {
            let ext = (n as NSString).pathExtension
            let keep = 90 - ext.count
            let base = String(n.prefix(max(1, keep)))
            n = ext.isEmpty ? base : base + "." + ext
        }
        return n
    }

    public static func fileLanguage(_ fileName: String?) -> String {
        let ext = ((fileName ?? "") as NSString).pathExtension.lowercased()
        switch ext {
        case "html", "htm": return "html"
        case "css": return "css"
        case "js", "mjs", "cjs", "jsx": return "javascript"
        case "ts", "tsx": return "typescript"
        case "json": return "json"
        case "py": return "python"
        case "cs": return "csharp"
        case "sql": return "sql"
        case "md", "markdown": return "markdown"
        case "svg": return "svg"
        case "xml": return "xml"
        case "java": return "java"
        case "kt": return "kotlin"
        case "swift": return "swift"
        case "php": return "php"
        case "rb": return "ruby"
        case "sh": return "bash"
        default: return "plaintext"
        }
    }

    public static func chipForFile(_ fileName: String?) -> String {
        switch fileLanguage(fileName) {
        case "html": return "HTML"
        case "css": return "CSS"
        case "javascript": return "JS"
        case "typescript": return "TS"
        case "json": return "JSON"
        case "python": return "Python"
        case "csharp": return "C#"
        case "sql": return "SQL"
        case "markdown": return "MD"
        case "svg": return "SVG"
        case "xml": return "XML"
        case "java": return "Java"
        case "kotlin": return "Kotlin"
        case "swift": return "Swift"
        case "php": return "PHP"
        case "ruby": return "Ruby"
        case "bash": return "SH"
        default:
            let ext = ((fileName ?? "") as NSString).pathExtension.uppercased()
            return ext.isEmpty ? "TXT" : ext
        }
    }

    /// 6.0.0 — language chips shown on the finished Coding card, e.g. HTML · CSS · JS · 3 files.
    public static func chips(_ project: CodingProject) -> [String] {
        var chips: [String] = []
        for f in project.files {
            let c = chipForFile(f.name)
            if !chips.contains(c) { chips.append(c) }
        }
        chips.append(project.files.count == 1 ? "1 file" : "\(project.files.count) files")
        return chips
    }

    /* ------------------------------------------------------------------ parsing */

    private static func namedGroup(_ m: NSTextCheckingResult, _ name: String, in s: String) -> String {
        let r = m.range(withName: name)
        guard r.location != NSNotFound, let sr = Range(r, in: s) else { return "" }
        return String(s[sr])
    }

    /// 6.0.0 — parses whatever the AI Brain returned into clean CodingFile entries. Handles the
    /// <<<FILE:name>>> contract, a JSON file map, fenced code blocks and a single raw HTML document.
    public static func parse(_ raw: String?, prompt: String? = nil) -> CodingParseResult {
        let text = raw ?? ""
        var files: [CodingFile] = []
        var title: String?
        var summary: String?

        if let tm = titleRx.firstMatch(text) { title = namedGroup(tm, "v", in: text) }
        if let sm = summaryRx.firstMatch(text) { summary = namedGroup(sm, "v", in: text) }

        // 1) the primary <<<FILE:name>>> … <<<END>>> contract
        for m in fileBlockRx.allMatches(text) {
            addFile(&files, name: namedGroup(m, "name", in: text), body: namedGroup(m, "body", in: text))
        }

        // 2) JSON file map fallback ({"index.html": "...", ...} or {"files": [...]})
        if files.isEmpty { parseJsonFiles(text, into: &files) }

        // 3) fenced code-block fallback
        if files.isEmpty {
            var htmlN = 0, cssN = 0, jsN = 0, pyN = 0, csN = 0, sqlN = 0, jsonN = 0, otherN = 0
            for m in fenceRx.allMatches(text) {
                let lang = namedGroup(m, "lang", in: text).trimmingCharacters(in: .whitespaces).lowercased()
                let code = namedGroup(m, "code", in: text)
                if code.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { continue }
                let name: String
                switch lang {
                case "html", "htm":
                    name = htmlN == 0 ? "index.html" : "page\(htmlN).html"
                    htmlN += 1
                case "css":
                    name = cssN == 0 ? "styles.css" : "styles\(cssN).css"
                    cssN += 1
                case "js", "javascript":
                    name = jsN == 0 ? "app.js" : "script\(jsN).js"
                    jsN += 1
                case "ts", "typescript": name = "app.ts"
                case "python", "py":
                    name = pyN == 0 ? "main.py" : "script\(pyN).py"
                    pyN += 1
                case "csharp", "cs", "c#":
                    name = csN == 0 ? "Program.cs" : "Class\(csN).cs"
                    csN += 1
                case "sql":
                    name = sqlN == 0 ? "query.sql" : "query\(sqlN).sql"
                    sqlN += 1
                case "json":
                    name = jsonN == 0 ? "data.json" : "data\(jsonN).json"
                    jsonN += 1
                case "svg": name = "image.svg"
                case "markdown", "md": name = "README.md"
                default:
                    name = otherN == 0 ? "code.txt" : "code\(otherN).txt"
                    otherN += 1
                }
                addFile(&files, name: name, body: code)
            }
        }

        // 4) raw HTML document fallback
        if files.isEmpty && rawHtmlRx.matches(text) {
            let lower = text.lowercased()
            var start = lower.range(of: "<!doctype")
            if start == nil { start = lower.range(of: "<html") }
            let end = lower.range(of: "</html>", options: .backwards)
            let html: String
            if let start = start {
                if let end = end, end.upperBound > start.lowerBound {
                    html = String(text[start.lowerBound..<end.upperBound])
                } else {
                    html = String(text[start.lowerBound...])
                }
            } else {
                html = text
            }
            addFile(&files, name: "index.html", body: html)
        }

        // summary fallback: first meaningful sentence outside the blocks
        if summary == nil || summary!.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            var outside = summaryRx.replace(text, with: "")
            outside = titleRx.replace(outside, with: "")
            outside = fileBlockRx.replace(outside, with: "")
            outside = fenceRx.replace(outside, with: " ")
            outside = outside.replacingOccurrences(of: "```", with: " ")
            outside = wsRx.replace(outside, with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
            if outside.count > 4 {
                summary = outside.count > 160 ? String(outside.prefix(157)).trimmingCharacters(in: .whitespaces) + "…" : outside
            }
        }
        let fallbackTitle = titleFromPrompt(prompt)
        let finalTitle = cleanTitle(title, fallback: fallbackTitle)
        let names = files.prefix(6).map { $0.name }.joined(separator: ", ")
        let finalSummary: String
        if let s = summary, !s.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            finalSummary = wsRx.replace(s.trimmingCharacters(in: .whitespacesAndNewlines), with: " ")
        } else {
            finalSummary = "Built \(files.count) \(files.count == 1 ? "file" : "files") — \(names)"
        }
        return CodingParseResult(files: files, title: finalTitle, summary: finalSummary)
    }

    private static func addFile(_ files: inout [CodingFile], name rawName: String, body: String) {
        let name = normalizeFileName(rawName)
        var content = body.replacingOccurrences(of: "\r\n", with: "\n")
        content = content.trimmingCharacters(in: CharacterSet(charactersIn: "\n"))
        // strip an accidental wrapping markdown fence inside a file block
        if let m = innerFenceRx.firstMatch(content) {
            content = namedGroup(m, 1, in: content).trimmingCharacters(in: CharacterSet(charactersIn: "\n"))
        }
        if content.isEmpty { return }
        if let idx = files.firstIndex(where: { $0.name.lowercased() == name.lowercased() }) {
            // keep the longest version when the same file is emitted twice
            if content.count > files[idx].content.count { files[idx].content = content }
            return
        }
        files.append(CodingFile(name: name, content: content, language: fileLanguage(name), updatedAt: Date()))
    }

    private static func parseJsonFiles(_ text: String, into files: inout [CodingFile]) {
        guard let start = text.firstIndex(of: "{"), let end = text.lastIndex(of: "}"), end > start else { return }
        let json = String(text[start...end])
        guard let data = json.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return }
        if let fEl = root["files"] {
            if let dict = fEl as? [String: Any] {
                for (name, value) in dict {
                    if let body = value as? String { addFile(&files, name: name, body: body) }
                }
            } else if let arr = fEl as? [[String: Any]] {
                for item in arr {
                    let name = (item["name"] as? String) ?? (item["path"] as? String)
                    let content = (item["content"] as? String) ?? (item["code"] as? String)
                    if let name = name, !name.trimmingCharacters(in: .whitespaces).isEmpty, let content = content {
                        addFile(&files, name: name, body: content)
                    }
                }
            }
            return
        }
        let fileKeyRx = RegexBox("[/\\\\.][A-Za-z0-9]{1,8}$")
        for (name, value) in root {
            if let body = value as? String, fileKeyRx.matches(name) {
                addFile(&files, name: name, body: body)
            }
        }
    }

    /* ------------------------------------------------------------------ generation */

    /// 6.0.0 — asks the AI Brain for a complete multi-file project, parses the files, checks them
    /// and saves the project under ~/Library/Application Support/Solar/Projects/{id}/.
    public static func generate(ai: AiEngine, prompt: String,
                                onStatus: (@Sendable (String) -> Void)? = nil) async -> CodingRunResult {
        onStatus?("Planning architecture…")
        let messages = [ChatMessage(role: .user, content: buildCodingPrompt(prompt))]
        let status = AtomicStatus("Planning architecture…")
        let result = await ai.chat(messages: messages, onToken: { partial in
            guard let next = statusFromPartial(partial) else { return }
            if status.swapIfChanged(next) { onStatus?(next) }
        }, onStatus: nil, options: .forCoding)

        guard result.ok, !result.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            return CodingRunResult(ok: false, project: nil, error: result.error ?? "offline", raw: nil, route: result.route ?? "")
        }

        onStatus?("Checking files & syntax…")
        // 6.0.0 — zero UI-thread work: parsing, syntax/bracket/JSON checks, project assembly and
        // disk writes all run on a background detached task.
        let raw = result.text
        let route = result.route ?? ""
        let statusCallback = onStatus
        return await Task.detached(priority: .userInitiated) { () -> CodingRunResult in
            let parsed = parse(raw, prompt: prompt)
            if parsed.files.isEmpty {
                return CodingRunResult(ok: false, project: nil, error: "The AI returned no files for this project.", raw: raw, route: route)
            }
            var project = CodingProject()
            project.title = parsed.title
            project.prompt = prompt.trimmingCharacters(in: .whitespacesAndNewlines)
            project.summary = parsed.summary
            project.files = parsed.files
            project.entryFile = chooseEntry(parsed.files)
            project.language = chips(project).filter { !$0.hasSuffix("file") && !$0.hasSuffix("files") }.joined(separator: " · ")
            project.createdAt = Date()
            project.updatedAt = Date()
            do { _ = try saveProject(project) } catch { /* disk write failure is non-fatal */ }
            statusCallback?("Ready")
            return CodingRunResult(ok: true, project: project, error: nil, raw: raw, route: route)
        }.value
    }

    /// 6.0.0 — the Coding Studio AI quick-edit: sends the current project files + the user's
    /// change request to the AI Brain, parses the returned files, merges them into the project and
    /// saves everything back to disk.
    public static func quickEdit(ai: AiEngine, project: CodingProject, request: String,
                                 onStatus: (@Sendable (String) -> Void)? = nil) async -> CodingRunResult {
        if project.files.isEmpty && request.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return CodingRunResult(ok: false, project: project, error: "empty")
        }
        onStatus?("Reading project…")
        var ctx = ""
        for f in project.files {
            ctx += "<<<FILE:\(f.name)>>>\n\(f.content)\n<<<END>>>\n"
        }
        let messages = [ChatMessage(role: .user, content: buildCodingPrompt(request, existingContext: ctx))]
        let status = AtomicStatus("Editing project…")
        onStatus?(status.value)
        let result = await ai.chat(messages: messages, onToken: { partial in
            guard let next = statusFromPartial(partial) else { return }
            let labelled = "Updating: " + next
            if status.swapIfChanged(labelled) { onStatus?(labelled) }
        }, onStatus: nil, options: .forCoding)

        guard result.ok, !result.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            return CodingRunResult(ok: false, project: project, error: result.error ?? "offline", raw: nil, route: result.route ?? "")
        }
        let raw = result.text
        let route = result.route ?? ""
        let baseProject = project
        let statusCallback = onStatus
        return await Task.detached(priority: .userInitiated) { () -> CodingRunResult in
            var updatedProject = baseProject
            let parsed = parse(raw, prompt: request)
            if parsed.files.isEmpty {
                return CodingRunResult(ok: false, project: updatedProject, error: "The AI did not return updated files.", raw: raw, route: route)
            }
            var updated = 0, added = 0
            for nf in parsed.files {
                if let idx = updatedProject.files.firstIndex(where: { $0.name.lowercased() == nf.name.lowercased() }) {
                    updatedProject.files[idx].content = nf.content
                    updatedProject.files[idx].updatedAt = Date()
                    updated += 1
                } else {
                    updatedProject.files.append(nf)
                    added += 1
                }
            }
            updatedProject.summary = parsed.summary
            updatedProject.updatedAt = Date()
            if updatedProject.entryFile.isEmpty || !updatedProject.files.contains(where: { $0.name == updatedProject.entryFile }) {
                updatedProject.entryFile = chooseEntry(updatedProject.files)
            }
            updatedProject.language = chips(updatedProject).filter { !$0.hasSuffix("file") && !$0.hasSuffix("files") }.joined(separator: " · ")
            do { _ = try saveProject(updatedProject) } catch { /* non-fatal */ }
            statusCallback?("Updated \(updated) · added \(added)")
            return CodingRunResult(ok: true, project: updatedProject, error: nil, raw: raw, route: route)
        }.value
    }

    private static func statusFromPartial(_ partial: String) -> String? {
        if partial.isEmpty { return nil }
        let files = fileMarkerRx.allMatches(partial)
        guard let last = files.last else { return "Planning architecture…" }
        var name = fileMarkerRx.group(last, 1, in: partial).trimmingCharacters(in: .whitespaces)
        if let slash = name.lastIndex(of: "/") { name = String(name[name.index(after: slash)...]) }
        let lastStart = Range(last.range, in: partial)?.lowerBound ?? partial.startIndex
        let endStart = partial.range(of: "<<<END", options: .backwards)?.lowerBound ?? partial.startIndex
        let closed = endStart > lastStart
        return closed ? "Finishing \(name)…" : "Writing \(name)…"
    }

    public static func chooseEntry(_ files: [CodingFile]) -> String {
        for candidate in ["index.html", "index.htm", "main.py", "app.js", "main.js", "Program.cs", "index.js", "styles.css"] {
            if let hit = files.first(where: { $0.name.lowercased() == candidate.lowercased() || $0.name.lowercased().hasSuffix("/" + candidate.lowercased()) }) {
                return hit.name
            }
        }
        if let html = files.first(where: { $0.language == "html" }) { return html.name }
        return files.first?.name ?? ""
    }

    /* ------------------------------------------------------------------ disk */

    public static func projectDir(_ id: String) -> URL {
        AppPaths.projectsDir.appendingPathComponent(id, isDirectory: true)
    }

    /// 6.0.0 — writes every project file to ~/Library/Application Support/Solar/Projects/{id}/.
    @discardableResult
    public static func saveProject(_ project: CodingProject) throws -> URL {
        let dir = projectDir(project.id)
        let fm = FileManager.default
        try fm.createDirectory(at: dir, withIntermediateDirectories: true)
        for f in project.files {
            let name = normalizeFileName(f.name)
            let path = dir.appendingPathComponent(name)
            try fm.createDirectory(at: path.deletingLastPathComponent(), withIntermediateDirectories: true)
            try f.content.write(to: path, atomically: true, encoding: .utf8)
        }
        return dir
    }

    /// 6.0.0 — reloads the file contents of a project from its saved folder on disk.
    public static func reloadFromDisk(_ project: inout CodingProject) {
        let dir = projectDir(project.id)
        let fm = FileManager.default
        guard fm.fileExists(atPath: dir.path) else { return }
        for i in project.files.indices {
            let path = dir.appendingPathComponent(normalizeFileName(project.files[i].name))
            if let text = try? String(contentsOf: path, encoding: .utf8) {
                project.files[i].content = text
            }
        }
    }

    /// 6.0.0 — exports the project as a .zip (default: ~/Documents/Solar/Projects/{Title}.zip).
    public static func exportZip(_ project: CodingProject, path: String? = nil) throws -> URL {
        let target: URL
        if let path = path, !path.isEmpty {
            target = URL(fileURLWithPath: path)
        } else {
            let safe = normalizeFileName(project.title.isEmpty ? "Solar-Project" : project.title)
                .replacingOccurrences(of: "/", with: "-")
            let base = safe.isEmpty ? "Solar-Project" : safe
            let folder = AppPaths.documents.appendingPathComponent("Solar", isDirectory: true)
                .appendingPathComponent("Projects", isDirectory: true)
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            target = folder.appendingPathComponent(base + ".zip")
        }
        try FileManager.default.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
        let entries = project.files.map { (name: normalizeFileName($0.name), data: Data($0.content.utf8)) }
        let archive = ZipWriter.archive(entries: entries)
        try archive.write(to: target, options: .atomic)
        return target
    }

    /* ------------------------------------------------------------------ checks & preview */

    private static let htmlTagRx = RegexBox("<(/?)([A-Za-z][A-Za-z0-9\\-]*)([^>]*)>")
    private static let cssBlockRx = RegexBox("\\{")
    private static let consoleCallRx = RegexBox("console\\.(log|warn|error|info)\\s*\\(")
    private static let refRx = RegexBox("(?:href|src)\\s*=\\s*[\"'](?!https?:|data:|#|mailto:)([^\"']+)[\"']")
    private static let linkTagRx = RegexBox("<link\\b[^>]*href\\s*=\\s*[\"'](?<href>[^\"']+)[\"'][^>]*>", [.caseInsensitive])
    private static let scriptTagRx = RegexBox("<script\\b[^>]*src\\s*=\\s*[\"'](?<src>[^\"']+)[\"'][^>]*>\\s*</script>", [.caseInsensitive])
    private static let externalUrlRx = RegexBox("^(?:https?:|//|data:)")

    private static let voidTags: Set<String> = ["meta", "link", "img", "br", "hr", "input", "source", "area", "base", "col", "embed", "param", "track", "wbr", "!doctype"]
    private static let optionalTags: Set<String> = ["p", "li", "dd", "dt", "option", "thead", "tbody", "tfoot", "tr", "td", "th", "colgroup", "rt", "rp"]

    /// 6.0.0 — cheap, honest syntax / balance check for one file (tags, braces, brackets, JSON).
    public static func checkFile(_ file: CodingFile) -> (ok: Bool, message: String) {
        let content = file.content
        let lang = fileLanguage(file.name)
        let lines = content.components(separatedBy: "\n").count
        switch lang {
        case "json":
            if let data = content.data(using: .utf8), (try? JSONSerialization.jsonObject(with: data)) != nil {
                return (true, "JSON valid · \(lines) lines")
            }
            return (false, "JSON invalid — check the brackets, quotes and commas")
        case "html":
            let matches = htmlTagRx.allMatches(content)
            var stack: [String] = []
            var count = 0
            var bad = false
            var issue = ""
            for m in matches {
                let closing = htmlTagRx.group(m, 1, in: content) == "/"
                let name = htmlTagRx.group(m, 2, in: content).lowercased()
                let attrs = htmlTagRx.group(m, 3, in: content).trimmingCharacters(in: .whitespaces)
                let selfClosing = attrs.hasSuffix("/") || voidTags.contains(name)
                if !closing && !selfClosing {
                    if optionalTags.contains(name) {
                        while let top = stack.last, optionalTags.contains(top), top != name { stack.removeLast() }
                    }
                    stack.append(name)
                    count += 1
                } else if closing {
                    count += 1
                    if stack.isEmpty {
                        bad = true
                        issue = "unexpected </\(name)>"
                    } else if stack.last == name {
                        stack.removeLast()
                    } else {
                        // only tolerate auto-closable (optional) tags sitting above the matching open tag
                        var above: [String] = []
                        var found = false
                        for t in stack.reversed() {
                            if t == name { found = true; break }
                            above.append(t)
                        }
                        if found && above.allSatisfy({ optionalTags.contains($0) }) {
                            for _ in 0...(above.count) { if !stack.isEmpty { stack.removeLast() } }
                        } else {
                            bad = true
                            issue = "unexpected </\(name)> (expected </\(stack.last ?? "")>)"
                        }
                    }
                }
            }
            if !bad, let top = stack.last {
                bad = true
                issue = "unclosed <\(top)>"
            }
            return bad ? (false, "HTML — \(issue)") : (true, "HTML structure balanced · \(count) tags")
        case "css":
            let (ok, issue) = balanced(content, lang: "css")
            let blocks = cssBlockRx.count(content)
            return ok ? (true, "CSS braces balanced · \(blocks) blocks") : (false, "CSS — \(issue)")
        case "javascript", "typescript":
            let (ok, issue) = balanced(content, lang: "js")
            let logs = consoleCallRx.count(content)
            let name = lang == "typescript" ? "TypeScript" : "JavaScript"
            return ok ? (true, "\(name) brackets balanced · \(logs) console calls") : (false, "\(name) — \(issue)")
        case "python", "csharp", "java", "kotlin", "swift", "php", "ruby", "sql":
            let (ok, issue) = balanced(content, lang: lang)
            return ok ? (true, "\(chipForFile(file.name)) brackets balanced · \(lines) lines") : (false, "\(chipForFile(file.name)) — \(issue)")
        default:
            return (true, "\(chipForFile(file.name)) · \(lines) lines")
        }
    }

    /// Bracket/brace/paren balance ignoring strings and comments (single-line // and #, block /* */).
    private static func balanced(_ code: String, lang: String) -> (ok: Bool, issue: String) {
        var stack: [(ch: Character, line: Int)] = []
        var line = 1
        var inStr = false
        var inLineComment = false
        var inBlockComment = false
        var quote: Character = "\0"
        let hashComments = ["python", "ruby", "bash"].contains(lang)
        let chars = Array(code)
        var i = 0
        while i < chars.count {
            let c = chars[i]
            let next: Character = i + 1 < chars.count ? chars[i + 1] : "\0"
            if c == "\n" {
                line += 1
                inLineComment = false
                if inStr && quote != "`" { inStr = false }
                i += 1
                continue
            }
            if inLineComment { i += 1; continue }
            if inBlockComment {
                if c == "*" && next == "/" { inBlockComment = false; i += 2; continue }
                i += 1
                continue
            }
            if inStr {
                if c == "\\" { i += 2; continue }
                if c == quote { inStr = false }
                i += 1
                continue
            }
            if c == "/" && next == "/" { inLineComment = true; i += 2; continue }
            if hashComments && c == "#" { inLineComment = true; i += 1; continue }
            if c == "/" && next == "*" { inBlockComment = true; i += 2; continue }
            if c == "\"" || c == "'" || c == "`" { inStr = true; quote = c; i += 1; continue }
            if c == "(" || c == "[" || c == "{" {
                stack.append((c, line))
                i += 1
                continue
            }
            if c == ")" || c == "]" || c == "}" {
                let want: Character = c == ")" ? "(" : (c == "]" ? "[" : "{")
                guard let open = stack.popLast() else {
                    return (false, "unexpected '\(c)' at line \(line)")
                }
                if open.ch != want {
                    return (false, "mismatched '\(c)' at line \(line) (opened '\(open.ch)' at line \(open.line))")
                }
            }
            i += 1
        }
        if let open = stack.last {
            return (false, "unclosed '\(open.ch)' from line \(open.line)")
        }
        return (true, "")
    }

    /// 6.0.0 — the Console / Output drawer rows of Coding Studio: per-file checks, resolved
    /// links, console-call count, save location and preview bundle status.
    public static func consoleChecks(_ project: CodingProject) -> [String] {
        var lines: [String] = []
        for f in project.files {
            let (ok, msg) = checkFile(f)
            lines.append((ok ? "✓ " : "⚠ ") + f.name + " — " + msg)
        }
        let entry = project.files.first(where: { $0.name.lowercased() == project.entryFile.lowercased() })
            ?? project.files.first(where: { $0.language == "html" })
        if let entry = entry {
            var refs: [String] = []
            for m in refRx.allMatches(entry.content) {
                var r = refRx.group(m, 1, in: entry.content)
                while r.hasPrefix(".") || r.hasPrefix("/") { r.removeFirst() }
                if r.isEmpty { continue }
                let target = project.files.contains(where: {
                    $0.name.lowercased() == r.lowercased() || $0.name.lowercased().hasSuffix("/" + r.lowercased())
                })
                refs.append(target ? "✓ \(r) linked" : "⚠ \(r) missing")
            }
            if !refs.isEmpty { lines.append(contentsOf: refs) }
        }
        let js = project.files.first(where: { $0.language == "javascript" })
        let totalLines = project.files.reduce(0) { $0 + $1.content.components(separatedBy: "\n").count }
        if let js = js {
            let logs = consoleCallRx.count(js.content)
            lines.append("ℹ \(project.files.count) files · \(totalLines) lines total · \(logs) console calls")
        }
        lines.append("Saved to " + projectDir(project.id).path)
        let previewName = project.entryFile.isEmpty ? (project.files.first?.name ?? "—") : project.entryFile
        lines.append("Preview ready · \(previewName) (inline CSS + JS)")
        return lines
    }

    /// 6.0.0 — builds the single-file preview document: the entry HTML with every local
    /// stylesheet inlined as <style> and every local script as inline <script>, plus the console bridge.
    public static func buildPreviewHtml(_ project: CodingProject) -> String {
        let entry = project.files.first(where: { $0.name.lowercased() == project.entryFile.lowercased() })
            ?? project.files.first(where: { $0.language == "html" })
        guard let entry = entry else {
            var body = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>\(HtmlEntities.escape(project.title))</title>"
            body += "<style>body{font-family:system-ui,sans-serif;margin:24px;background:#0f1115;color:#e8e8ec}pre{background:#171a21;padding:16px;border-radius:12px;overflow:auto;font-size:13px;line-height:1.55}h1{font-size:18px}</style></head><body>"
            body += "<h1>\(HtmlEntities.escape(project.title))</h1>"
            for f in project.files {
                body += "<h2>\(HtmlEntities.escape(f.name))</h2><pre><code>\(HtmlEntities.escape(f.content))</code></pre>"
            }
            body += "</body></html>"
            return body
        }

        var html = entry.content
        let dir = (entry.name as NSString).deletingLastPathComponent.replacingOccurrences(of: "\\", with: "/")

        func find(_ href: String) -> String? {
            var clean = href.components(separatedBy: CharacterSet(charactersIn: "?#")).first ?? href
            while clean.hasPrefix(".") || clean.hasPrefix("/") { clean.removeFirst() }
            if !dir.isEmpty && clean.lowercased().hasPrefix(dir.lowercased() + "/") {
                clean = String(clean.dropFirst(dir.count + 1))
            }
            return project.files.first(where: {
                $0.name.lowercased() == clean.lowercased() || $0.name.lowercased().hasSuffix("/" + clean.lowercased())
            })?.content
        }

        // inline local stylesheets
        html = linkTagRx.replace(html) { m, existing in
            let href = namedGroup(m, "href", in: html)
            if externalUrlRx.matches(href) { return existing }
            guard let css = find(href) else { return existing }
            return "<style>\n" + css + "\n</style>"
        }
        // inline local scripts
        html = scriptTagRx.replace(html) { m, existing in
            let src = namedGroup(m, "src", in: html)
            if externalUrlRx.matches(src) { return existing }
            guard let js = find(src) else { return existing }
            return "<script>\n" + js + "\n</script>"
        }
        // inject a small console bridge so console.log/warn/error reach Solar's Console drawer
        let bridge = """
        <script>(function(){const send=function(k){return function(){try{const a=[].slice.call(arguments).map(function(x){try{return typeof x==='object'?JSON.stringify(x):String(x)}catch(e){return String(x)}}).join(' ');window.webkit&&window.webkit.messageHandlers&&window.webkit.messageHandlers.solarConsole&&window.webkit.messageHandlers.solarConsole.postMessage(JSON.stringify({solarConsole:k,text:a}))}catch(e){}}};console.log=send('log');console.warn=send('warn');console.error=send('error');window.addEventListener('error',function(e){try{window.webkit&&window.webkit.messageHandlers&&window.webkit.messageHandlers.solarConsole&&window.webkit.messageHandlers.solarConsole.postMessage(JSON.stringify({solarConsole:'error',text:(e.message||'Script error')+' @ '+(e.lineno||0)}))}catch(_){}});})();</script>
        """
        if let headRange = html.range(of: "<head", options: .caseInsensitive) {
            if let close = html[headRange.lowerBound...].firstIndex(of: ">") {
                html.insert(contentsOf: bridge, at: html.index(after: close))
            } else {
                html = bridge + html
            }
        } else {
            html = bridge + html
        }
        return html
    }

    /// 6.0.0 — writes the real bundled preview document to
    /// {Projects}/{id}/_preview/index.html (inlined CSS + JS + console bridge).
    public static func writePreviewBundle(_ project: CodingProject, html: String? = nil) throws -> (folder: URL, indexPath: URL) {
        let folder = projectDir(project.id).appendingPathComponent(previewSubdir, isDirectory: true)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let indexPath = folder.appendingPathComponent("index.html")
        let doc = html ?? buildPreviewHtml(project)
        try doc.write(to: indexPath, atomically: true, encoding: .utf8)
        return (folder, indexPath)
    }

    /// 6.0.0 — snapshot of the project's files for safe background preview/check builds.
    public static func snapshot(_ project: CodingProject) -> CodingProject {
        var copy = CodingProject(id: project.id, title: project.title, prompt: project.prompt,
                                 summary: project.summary, language: project.language,
                                 entryFile: project.entryFile, createdAt: project.createdAt,
                                 updatedAt: project.updatedAt, files: [], messageId: project.messageId)
        copy.files = project.files.map { CodingFile(name: $0.name, content: $0.content, language: $0.language, updatedAt: $0.updatedAt) }
        return copy
    }

    private static let titleTagRx = RegexBox("<title[^>]*>(.*?)</title>", [.caseInsensitive, .dotMatchesLineSeparators])
    private static let outlineRx = RegexBox("<(h1|h2|h3|button|label|p)[^>]*>(.*?)</\\1>", [.caseInsensitive, .dotMatchesLineSeparators])
    private static let tagStripRx = RegexBox("<[^>]+>")
    private static let buttonRx = RegexBox("<button\\b", [.caseInsensitive])
    private static let inputRx = RegexBox("<(?:input|select|textarea)\\b", [.caseInsensitive])
    private static let divRx = RegexBox("<div\\b", [.caseInsensitive])

    /// 6.0.0 — native fallback preview outline (document title, top headings and a structural summary).
    public static func previewOutline(_ project: CodingProject) -> PreviewOutline {
        let entry = project.files.first(where: { $0.name.lowercased() == project.entryFile.lowercased() })
            ?? project.files.first(where: { $0.language == "html" })
        var docTitle = project.title
        var outline: [String] = []
        if let entry = entry, entry.language == "html" {
            let html = entry.content
            if let tm = titleTagRx.firstMatch(html) {
                let raw = wsRx.replace(titleTagRx.group(tm, 1, in: html), with: " ").trimmingCharacters(in: .whitespaces)
                docTitle = HtmlEntities.decode(raw)
            }
            for m in outlineRx.allMatches(html) {
                let tag = outlineRx.group(m, 1, in: html).lowercased()
                let stripped = tagStripRx.replace(outlineRx.group(m, 2, in: html), with: " ")
                let txt = HtmlEntities.decode(wsRx.replace(stripped, with: " ").trimmingCharacters(in: .whitespaces))
                if txt.isEmpty || txt.count > 70 { continue }
                if outline.count < 8 { outline.append("\(tag.uppercased()) · \(txt)") }
            }
            let buttons = buttonRx.count(html)
            let inputs = inputRx.count(html)
            let divs = divRx.count(html)
            outline.append("Buttons \(buttons) · Inputs \(inputs) · Containers \(divs)")
        } else if let entry = entry {
            for line in entry.content.components(separatedBy: "\n").map({ $0.trimmingCharacters(in: .whitespaces) }).filter({ !$0.isEmpty }).prefix(8) {
                outline.append(line.count > 76 ? String(line.prefix(73)) + "…" : line)
            }
        }
        let totalLines = project.files.reduce(0) { $0 + $1.content.components(separatedBy: "\n").count }
        let totalChars = project.files.reduce(0) { $0 + $1.content.count }
        let stats = "\(project.files.count) files · \(totalLines) lines · \(totalChars) chars"
        return PreviewOutline(title: docTitle, outline: outline, stats: stats)
    }
}

extension HtmlEntities {
    public static func escape(_ text: String) -> String {
        text.replacingOccurrences(of: "&", with: "&amp;")
            .replacingOccurrences(of: "<", with: "&lt;")
            .replacingOccurrences(of: ">", with: "&gt;")
            .replacingOccurrences(of: "\"", with: "&quot;")
    }
}

/// Tiny thread-safe status box used by the streaming callbacks of CodingEngine.
final class AtomicStatus: @unchecked Sendable {
    private let lock = NSLock()
    private var storage: String

    init(_ value: String) { storage = value }

    var value: String {
        lock.lock()
        defer { lock.unlock() }
        return storage
    }

    func swapIfChanged(_ next: String) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        if storage == next { return false }
        storage = next
        return true
    }
}
