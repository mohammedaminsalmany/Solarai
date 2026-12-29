// Solar for macOS 6.0.0 — Real AI raster image generation (no SVG). Walks a chain of keyless,
// watermark-free endpoints and returns the first valid PNG / JPEG / WebP of at least 512 px per side:
//   1. hf          — anonymous Gradio Spaces (Z-Image-Turbo → official Z-Image-Turbo → FLUX.1-schnell)
//   2. ovh         — anonymous OpenAI-compatible SDXL endpoint (1024 px b64 PNG)
//   3. pollinations— image.pollinations.ai direct prompt URL (JPEG)
//   4. raphael     — guest 640 px WebP endpoint
//   5. nebula      — queued 1024 px job API
// Provider and model names never leave this service (diagnostics only).
// Parity with Solar for Windows 6.0.0 ImageEngine.cs.
import Foundation
import ImageIO
import CoreGraphics

public enum ImageStore {
    public static func save(messageId: String, bytes: Data, mime: String) -> String {
        let fm = FileManager.default
        try? fm.createDirectory(at: AppPaths.imagesDir, withIntermediateDirectories: true)
        let ext: String
        switch mime {
        case "image/png": ext = "png"
        case "image/webp": ext = "webp"
        default: ext = "jpg"
        }
        let rawId = messageId.isEmpty ? UUID().uuidString.replacingOccurrences(of: "-", with: "") : messageId
        let safe = RegexBox("[^\\w\\-]").replace(rawId, with: "_")
        let path = AppPaths.imagesDir.appendingPathComponent("solar-image-\(safe).\(ext)")
        try? bytes.write(to: path, options: .atomic)
        return path.path
    }

    /// Reads bytes back from a "file:<path>" marker or a data:image/... URL.
    public static func readBytes(_ markup: String?) -> Data? {
        guard let m = markup?.trimmingCharacters(in: .whitespaces), !m.isEmpty else { return nil }
        if m.lowercased().hasPrefix("data:image") {
            guard let comma = m.firstIndex(of: ",") else { return nil }
            let b64 = String(m[m.index(after: comma)...])
            return Data(base64Encoded: b64)
        }
        if m.lowercased().hasPrefix("file:") {
            let path = String(m.dropFirst(5))
            return try? Data(contentsOf: URL(fileURLWithPath: path))
        }
        return nil
    }

    public static func suggestFileName(_ prompt: String?, mime: String) -> String {
        let ext = mime == "image/png" ? "png" : (mime == "image/webp" ? "webp" : "jpg")
        var words = RegexBox("[^a-z0-9\\s]").replace((prompt ?? "").lowercased(), with: " ")
        words = RegexBox("\\s+").replace(words, with: "-")
        words = words.trimmingCharacters(in: CharacterSet(charactersIn: "-"))
        if words.count > 40 { words = String(words.prefix(40)).trimmingCharacters(in: CharacterSet(charactersIn: "-")) }
        if words.isEmpty { words = "solar-image" }
        return "\(words).\(ext)"
    }
}

public final class ImageEngine: @unchecked Sendable {
    public static let minSide = 512
    public static let maxImageBytes = 12_000_000
    public static let maxPromptChars = 700
    public static let creatingLabel = "Creating image…"
    public static let routes = ["hf", "ovh", "pollinations", "raphael", "nebula"]

    private static let hfZImageBase = "https://mrfakename-z-image-turbo.hf.space"
    private static let hfZImageApi = "generate_image"
    private static let hfTongyiBase = "https://tongyi-mai-z-image-turbo.hf.space"
    private static let hfTongyiApi = "generate"
    private static let hfFluxBase = "https://black-forest-labs-flux-1-schnell.hf.space"
    private static let hfFluxApi = "infer"
    private static let ovhUrl = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/images/generations"
    private static let ovhModel = "stabilityai/stable-diffusion-xl-base-1.0"
    private static let pollinationsBase = "https://image.pollinations.ai/prompt/"
    private static let raphaelBase = "https://raphael.app"
    private static let raphaelUrl = "https://raphael.app/api/generate-image"
    private static let nebulaBase = "https://nebula.thetempleofdoom.com/api/v1"
    private static let userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Solar-Desktop/6.0"

    private let session: URLSession
    private let lock = NSLock()
    private var cooldown: [String: Date] = [:]
    private var routeNote: [String: String] = [:]
    private var diag: [String] = []
    private var failureSummary: String?

    /// Total time budget for one generate() call across all routes.
    public var totalBudgetMs: Int = 180_000

    public init() {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 10
        config.timeoutIntervalForResource = 200
        config.httpAdditionalHeaders = ["User-Agent": ImageEngine.userAgent]
        self.session = URLSession(configuration: config)
    }

    public var lastDiagnostics: [String] {
        lock.lock()
        defer { lock.unlock() }
        return diag
    }

    public var lastFailureSummary: String {
        lock.lock()
        defer { lock.unlock() }
        return failureSummary ?? ""
    }

    private static var logURL: URL { AppPaths.dataDir.appendingPathComponent("image-gen.log") }

    private func log(_ line: String) {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "HH:mm:ss"
        let stamped = "[\(f.string(from: Date()))] \(line)"
        lock.lock()
        diag.append(stamped)
        lock.unlock()
        let url = ImageEngine.logURL
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        if let attrs = try? FileManager.default.attributesOfItem(atPath: url.path),
           let size = attrs[.size] as? Int, size > 256 * 1024 {
            try? "".write(to: url, atomically: true, encoding: .utf8)
        }
        if let handle = try? FileHandle(forWritingTo: url) {
            handle.seekToEndOfFile()
            handle.write(Data((stamped + "\n").utf8))
            try? handle.close()
        } else {
            try? (stamped + "\n").write(to: url, atomically: true, encoding: .utf8)
        }
    }

    private func note(_ route: String, _ text: String) {
        lock.lock()
        routeNote[route] = text
        lock.unlock()
    }

    private func noteFor(_ route: String) -> String? {
        lock.lock()
        defer { lock.unlock() }
        return routeNote[route]
    }

    private func isCooling(_ id: String) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        if let until = cooldown[id] { return until > Date() }
        return false
    }

    private func cool(_ id: String, seconds: Int) {
        if seconds <= 0 { return }
        lock.lock()
        let until = Date().addingTimeInterval(TimeInterval(min(seconds, 86_400)))
        if cooldown[id] == nil || until > cooldown[id]! { cooldown[id] = until }
        lock.unlock()
    }

    /* ------------------------------------------------------------------ intent + prompt */

    private static let commandStartRx = RegexBox("^\\s*(?:please\\s+|hey\\s+solar[,:]?\\s+|solar[,:]?\\s+|can\\s+you\\s+|could\\s+you\\s+|would\\s+you\\s+|will\\s+you\\s+|i\\s+want\\s+you\\s+to\\s+|i'?d\\s+like\\s+you\\s+to\\s+)?(?:generate|create|make|draw|design|sketch|paint|produce|render|illustrate|imagine|show\\s+me|give\\s+me|build)\\b", [.caseInsensitive])
    private static let drawStartRx = RegexBox("^\\s*(?:please\\s+|hey\\s+solar[,:]?\\s+|solar[,:]?\\s+|can\\s+you\\s+|could\\s+you\\s+|would\\s+you\\s+)?(?:draw|sketch|paint|illustrate)\\b", [.caseInsensitive])
    private static let imageNounRx = RegexBox("\\b(image|images|picture|pictures|photo|photos|photograph|photographs|photorealistic|illustration|illustrations|artwork|art|painting|drawing|sketch|poster|wallpaper|portrait|landscape|logo|emblem|icon|rendering|graphic|concept\\s+art|scene)\\b", [.caseInsensitive])
    private static let questionRx = RegexBox("\\b(describe|explain|analy[sz]e|read|translate|summari[sz]e|what('s|\\s+is)\\s+in|what\\s+does|ocr|extract\\s+text|how\\s+do\\s+i|how\\s+to)\\b", [.caseInsensitive])
    private static let articleImageRx = RegexBox("^\\s*(?:a|an)\\s+(?:photo|photograph|picture|image|painting|drawing|illustration)\\s+of\\b", [.caseInsensitive])
    private static let showMeRx = RegexBox("\\b(show\\s+me|give\\s+me|imagine)\\b.*\\b(photo|photograph|picture|image|painting|drawing|illustration|artwork|wallpaper)\\b", [.caseInsensitive])

    /// True when a chat message asks Solar to create a picture.
    public static func isImageIntent(_ prompt: String?) -> Bool {
        let t = (prompt ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if t.isEmpty { return false }
        if t.lowercased().hasPrefix("/search ") { return false }
        if questionRx.matches(t) { return false }
        if drawStartRx.matches(t) { return true }
        if commandStartRx.matches(t) && imageNounRx.matches(t) { return true }
        if articleImageRx.matches(t) { return true }
        if showMeRx.matches(t) { return true }
        return false
    }

    private static let cleanLeadRx = RegexBox("^\\s*(?:please\\s+|hey\\s+solar[,:]?\\s+|solar[,:]?\\s+|can\\s+you\\s+|could\\s+you\\s+|would\\s+you\\s+|will\\s+you\\s+|i\\s+want\\s+you\\s+to\\s+|i'?d\\s+like\\s+you\\s+to\\s+)", [.caseInsensitive])
    private static let cleanVerbRx = RegexBox("^(?:generate|create|make|draw|design|sketch|paint|produce|render|illustrate|imagine|show\\s+me|give\\s+me|build)\\b[\\s,:-]*", [.caseInsensitive])
    private static let cleanMediumRx = RegexBox("^(?:(?:me|us)\\s+)?(?:(?:a|an|the)\\s+)?(?:(?:real|realistic|photorealistic|high[- ]quality|high[- ]res|hd|4k|ai|digital|detailed|happy|little|small|big|large|cute|beautiful|calm|simple|modern|minimal|svg|vector)\\s+)*(?:image|images|picture|pictures|photo|photos|photograph|illustration|artwork|painting|drawing|sketch|poster|wallpaper|portrait|render|rendering|graphic|icon|logo|emblem)?\\s*(?:of|for|about|showing|with|depicting)?\\s*", [.caseInsensitive])
    private static let vectorRx = RegexBox("\\b(svg|vector\\s+graphic|vector\\s+art|vector)\\b", [.caseInsensitive])
    private static let wsRx = RegexBox("\\s+")

    /// Turns a chat request into a crisp image prompt.
    public static func cleanImagePrompt(_ prompt: String?) -> String {
        let original = wsRx.replace((prompt ?? "").trimmingCharacters(in: .whitespacesAndNewlines), with: " ")
        if original.isEmpty { return "" }
        var t = original
        t = cleanLeadRx.replace(t, with: "")
        t = cleanVerbRx.replace(t, with: "")
        t = cleanMediumRx.replace(t, with: "")
        t = vectorRx.replace(t, with: "")
        t = wsRx.replace(t, with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
        t = t.trimmingCharacters(in: CharacterSet(charactersIn: "\"“”‘’'.,;"))
        if t.isEmpty {
            t = wsRx.replace(vectorRx.replace(original, with: ""), with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if t.isEmpty { t = original }
        return t.count > maxPromptChars ? String(t.prefix(maxPromptChars)).trimmingCharacters(in: .whitespaces) : t
    }

    /* ------------------------------------------------------------------ bytes validation */

    /// Sniffs a raster image by magic bytes. Returns nil for HTML, JSON, SVG text, etc.
    public static func sniffMime(_ data: Data?) -> String? {
        guard let b = data, b.count >= 16 else { return nil }
        let bytes = [UInt8](b.prefix(16))
        if bytes[0] == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47 && bytes[4] == 0x0D && bytes[5] == 0x0A && bytes[6] == 0x1A && bytes[7] == 0x0A {
            return "image/png"
        }
        if bytes[0] == 0xFF && bytes[1] == 0xD8 && bytes[2] == 0xFF { return "image/jpeg" }
        if bytes[0] == 0x52 && bytes[1] == 0x49 && bytes[2] == 0x46 && bytes[3] == 0x46 && bytes[8] == 0x57 && bytes[9] == 0x45 && bytes[10] == 0x42 && bytes[11] == 0x50 {
            return "image/webp"
        }
        return nil
    }

    public static func readDimensions(_ data: Data) -> (width: Int, height: Int)? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
              let props = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
              let w = props[kCGImagePropertyPixelWidth] as? NSNumber,
              let h = props[kCGImagePropertyPixelHeight] as? NSNumber else { return nil }
        let width = w.intValue
        let height = h.intValue
        return width > 0 && height > 0 ? (width, height) : nil
    }

    /// Validates real raster image bytes: known magic, 1 KB–12 MB, both sides ≥ 512 px. Rejects SVG/text with nil.
    public static func validateImageBytes(_ data: Data?, route: String) -> GeneratedImageResult? {
        guard let data = data, data.count >= 1024, data.count <= maxImageBytes else { return nil }
        guard let mime = sniffMime(data) else { return nil }
        guard let dims = readDimensions(data), dims.width >= minSide, dims.height >= minSide else { return nil }
        return GeneratedImageResult(ok: true, bytes: data, mime: mime, width: dims.width, height: dims.height, route: route)
    }

    /* ------------------------------------------------------------------ parsers */

    /// Pulls the finished image URL out of a Gradio SSE reply — only the data line after `event: complete`.
    public static func gradioImageUrlFromSse(_ sse: String?) -> String? {
        guard let sse = sse, !sse.isEmpty else { return nil }
        var complete = false
        for raw in sse.components(separatedBy: "\n") {
            let line = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            if line.hasPrefix("event:") {
                complete = String(line.dropFirst(6)).trimmingCharacters(in: .whitespaces) == "complete"
                continue
            }
            if !complete || !line.hasPrefix("data:") { continue }
            let data = String(line.dropFirst(5)).trimmingCharacters(in: .whitespaces)
            if let url = firstImageUrl(data) { return url }
        }
        // Some spaces answer a plain JSON body (no SSE event framing)
        return firstImageUrl(sse)
    }

    private static func firstImageUrl(_ body: String) -> String? {
        if body.isEmpty { return nil }
        if let data = body.data(using: .utf8),
           let obj = try? JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed]) {
            if let url = jsonFirstImageUrl(obj) { return url }
        }
        let rx1 = RegexBox("\"url\"\\s*:\\s*\"(https?://[^\"]+)\"")
        if let m = rx1.firstMatch(body) {
            return rx1.group(m, 1, in: body).replacingOccurrences(of: "\\u0026", with: "&")
        }
        let rx2 = RegexBox("\"(https?://[^\"\\s]*(?:/gradio_api/file=|\\.(?:png|jpe?g|webp))[^\"\\s]*)\"", [.caseInsensitive])
        if let m = rx2.firstMatch(body) {
            return rx2.group(m, 1, in: body).replacingOccurrences(of: "\\u0026", with: "&")
        }
        return nil
    }

    private static func jsonFirstImageUrl(_ value: Any) -> String? {
        if let s = value as? String {
            let t = s.trimmingCharacters(in: .whitespacesAndNewlines)
            let l = t.lowercased()
            if (l.hasPrefix("http://") || l.hasPrefix("https://")) &&
                (l.contains("/gradio_api/file=") || RegexBox("\\.(png|jpe?g|webp)(\\?|$)", [.caseInsensitive]).matches(t)) {
                return t
            }
            return nil
        }
        if let dict = value as? [String: Any] {
            for (k, v) in dict {
                if k == "url", let u = v as? String {
                    let l = u.lowercased()
                    if l.hasPrefix("http://") || l.hasPrefix("https://") { return u }
                }
                if let nested = jsonFirstImageUrl(v) { return nested }
            }
            return nil
        }
        if let arr = value as? [Any] {
            for item in arr {
                if let nested = jsonFirstImageUrl(item) { return nested }
            }
        }
        return nil
    }

    public static func raphaelImageUrl(_ body: String?) -> String? {
        guard let body = body, !body.isEmpty else { return nil }
        let rx = RegexBox("\"url\"\\s*:\\s*\"([^\"]+)\"")
        guard let m = rx.firstMatch(body) else { return nil }
        let raw = rx.group(m, 1, in: body).replacingOccurrences(of: "\\/", with: "/").trimmingCharacters(in: .whitespaces)
        if raw.isEmpty { return nil }
        let l = raw.lowercased()
        if l.hasPrefix("http://") || l.hasPrefix("https://") { return raw }
        return raphaelBase + (raw.hasPrefix("/") ? raw : "/" + raw)
    }

    /// Maps a prompt to one of Nebula's accepted presets.
    public static func nebulaPreset(_ prompt: String) -> String {
        let l = (prompt ?? "").lowercased()
        if RegexBox("\\b(portrait|headshot|selfie|face|avatar)\\b").matches(l) { return "portrait" }
        if RegexBox("\\b(people|group|family|crowd|friends)\\b").matches(l) { return "people_detail" }
        if RegexBox("\\b(sign|logo|text|lettering|typography|banner|title)\\b").matches(l) { return "sign_text" }
        if RegexBox("\\b(food|pizza|burger|cake|meal|dish|recipe|fruit|coffee)\\b").matches(l) { return "food" }
        if RegexBox("\\b(product|bottle|packshot|shoe|watch|phone)\\b").matches(l) { return "product" }
        if RegexBox("\\b(news|press|editorial|headline)\\b").matches(l) { return "news_hero" }
        if RegexBox("\\b(illustration|cartoon|anime|drawing|painting|sketch|art|artwork|watercolor)\\b").matches(l) { return "art" }
        if RegexBox("\\b(illustrat|diagram|infographic)\\b").matches(l) { return "illustration" }
        return "photo"
    }

    /// Parses the retry hint out of a rate-limit answer ("Retry after 36s") or Retry-After header value.
    public static func retryAfterSeconds(_ header: String?, _ body: String?) -> Int {
        if let h = header?.trimmingCharacters(in: .whitespaces), let v = Int(h), v > 0 { return v }
        let raw = body ?? ""
        let rx = RegexBox("(?i)retry\\s+after\\s+(\\d+)\\s*s")
        if let m = rx.firstMatch(raw), let v = Int(rx.group(m, 1, in: raw)), v > 0 { return v }
        return 0
    }

    /* ------------------------------------------------------------------ generation */

    private func msSince(_ date: Date) -> Int64 {
        Int64(Date().timeIntervalSince(date) * 1000)
    }

    private func remainingMs(_ deadline: Date) -> Int {
        max(1, Int(deadline.timeIntervalSinceNow * 1000))
    }

    /// Walks the keyless raster image routes in order and returns the first valid PNG/JPEG/WebP.
    public func generate(prompt: String, onStatus: (@Sendable (String) -> Void)? = nil) async -> GeneratedImageResult {
        let t0 = Date()
        lock.lock()
        failureSummary = nil
        diag.removeAll()
        routeNote.removeAll()
        lock.unlock()
        onStatus?(ImageEngine.creatingLabel)
        let original = prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        if original.isEmpty { return GeneratedImageResult(ok: false, error: "empty", ms: 0) }
        let cleaned = ImageEngine.cleanImagePrompt(original)
        let deadline = Date().addingTimeInterval(TimeInterval(max(5000, totalBudgetMs)) / 1000)
        let seed = abs((cleaned.hashValue ^ Int(Date().timeIntervalSince1970)) % 1_000_000) + 1
        log("start · prompt=\"\(TextUtil.truncate(cleaned, 120))\" · budget \(totalBudgetMs) ms · macOS")

        var failed: [String] = []
        let chain: [(String, (String, Int, Date) async throws -> GeneratedImageResult?)] = [
            ("hf", hfImage),
            ("ovh", ovhImage),
            ("pollinations", pollinationsImage),
            ("raphael", raphaelImage),
            ("nebula", nebulaImage),
        ]
        for (id, run) in chain {
            if Task.isCancelled {
                log("cancelled by user")
                failed.append("cancelled")
                break
            }
            if Date() >= deadline {
                log("budget exhausted before " + id)
                failed.append("budget")
                break
            }
            if isCooling(id) {
                log("\(id): skipped (cooling down)")
                failed.append(id + ":cooling")
                continue
            }
            let rt0 = Date()
            var res: GeneratedImageResult?
            var exNote: String?
            do {
                res = try await run(cleaned, seed, deadline)
            } catch {
                exNote = error.localizedDescription
                log("\(id): exception \(exNote ?? "")")
                res = nil
            }
            let ms = msSince(rt0)
            if let r = res, r.ok, let bytes = r.bytes {
                log("result: OK route=\(id) \(r.mime) \(r.width)x\(r.height) \(bytes.count) bytes in \(ms) ms (total \(msSince(t0)) ms)")
                return GeneratedImageResult(ok: true, bytes: bytes, mime: r.mime, width: r.width, height: r.height, route: r.route, error: nil, ms: msSince(t0))
            }
            let why: String
            if let exNote = exNote { why = exNote }
            else if let n = noteFor(id) { why = n }
            else { why = "no image" }
            log("\(id): failed after \(ms) ms — \(why)")
            failed.append("\(id): \(why)")
        }
        let summary = failed.isEmpty ? "no route available" : failed.joined(separator: " · ")
        lock.lock()
        failureSummary = summary
        lock.unlock()
        log("result: FAILED — " + summary)
        return GeneratedImageResult(ok: false, error: "unavailable", ms: msSince(t0))
    }

    private func downloadAndValidate(_ urlString: String, route: String) async -> GeneratedImageResult? {
        guard let url = URL(string: urlString) else { return nil }
        var request = URLRequest(url: url)
        request.timeoutInterval = 45
        request.setValue("image/*,*/*;q=0.8", forHTTPHeaderField: "Accept")
        do {
            let (data, response) = try await session.data(for: request)
            guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else { return nil }
            return ImageEngine.validateImageBytes(data, route: route)
        } catch {
            return nil
        }
    }

    /* ---------- 1) Hugging Face anonymous Gradio Spaces ---------- */

    private func hfImage(_ prompt: String, _ seed: Int, _ deadline: Date) async throws -> GeneratedImageResult? {
        if isCooling("hf") { note("hf", "cooling down"); return nil }
        let spaces: [(key: String, base: String, api: String, data: [Any], waitMs: Int)] = [
            ("hf:zimage", ImageEngine.hfZImageBase, ImageEngine.hfZImageApi, [prompt, 1024, 1024, 9, seed % 1000, true], 55_000),
            ("hf:tongyi", ImageEngine.hfTongyiBase, ImageEngine.hfTongyiApi, [prompt, "1024x1024 ( 1:1 )", seed % 1000, 8, 3.0, true, [] as [Any]], 55_000),
            ("hf:flux", ImageEngine.hfFluxBase, ImageEngine.hfFluxApi, [prompt, 0, true, 1024, 1024, 4], 30_000),
        ]
        var notes: [String] = []
        for space in spaces {
            if Task.isCancelled || Date() >= deadline { break }
            if isCooling(space.key) { notes.append(space.key + " cooling"); continue }
            let attempt = await hfSpaceGenerate(spaceKey: space.key, base: space.base, api: space.api,
                                                data: space.data, waitMs: space.waitMs, deadline: deadline)
            if let result = attempt.result { return result }
            if attempt.quotaExceeded {
                cool(space.key, seconds: 30 * 60)
                notes.append(space.key + " quota")
            } else {
                notes.append(space.key + " " + (attempt.note ?? "no image"))
            }
        }
        if !notes.isEmpty { note("hf", notes.joined(separator: ", ")) }
        return nil
    }

    private struct HfAttempt {
        let result: GeneratedImageResult?
        let quotaExceeded: Bool
        let note: String?
    }

    private func hfSpaceGenerate(spaceKey: String, base: String, api: String, data: [Any],
                                 waitMs: Int, deadline: Date) async -> HfAttempt {
        let callUrl = "\(base)/gradio_api/call/\(api)"
        do {
            var eventId = ""
            let bodyData = try JSONSerialization.data(withJSONObject: ["data": data])
            guard let url = URL(string: callUrl) else { return HfAttempt(result: nil, quotaExceeded: false, note: "bad url") }
            var request = URLRequest(url: url)
            request.httpMethod = "POST"
            request.timeoutInterval = TimeInterval(min(20_000, remainingMs(deadline))) / 1000
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.setValue("application/json", forHTTPHeaderField: "Accept")
            request.httpBody = bodyData
            let (rawData, response) = try await session.data(for: request)
            let code = (response as? HTTPURLResponse)?.statusCode ?? 0
            let raw = String(data: rawData, encoding: .utf8) ?? ""
            if code == 429 { return HfAttempt(result: nil, quotaExceeded: true, note: "quota") }
            let quotaRx = RegexBox("(?i)(quota|zerogpu|exceeded|limit)")
            if !(200..<300).contains(code) {
                return HfAttempt(result: nil, quotaExceeded: quotaRx.matches(raw), note: "http \(code)")
            }
            if let obj = try? JSONSerialization.jsonObject(with: rawData) as? [String: Any],
               let eid = obj["event_id"] as? String {
                eventId = eid
            }
            if eventId.isEmpty {
                if let direct = ImageEngine.gradioImageUrlFromSse(raw) {
                    let dl = await downloadAndValidate(direct, route: "hf")
                    return HfAttempt(result: dl, quotaExceeded: false, note: direct)
                }
                if quotaRx.matches(raw) { return HfAttempt(result: nil, quotaExceeded: true, note: "quota") }
                return HfAttempt(result: nil, quotaExceeded: false, note: "no event id")
            }

            guard let sseUrl = URL(string: "\(callUrl)/\(eventId)") else {
                return HfAttempt(result: nil, quotaExceeded: false, note: "bad url")
            }
            var sseRequest = URLRequest(url: sseUrl)
            sseRequest.timeoutInterval = TimeInterval(min(waitMs, remainingMs(deadline))) / 1000
            sseRequest.setValue("text/event-stream", forHTTPHeaderField: "Accept")
            let (sseData, sseResponse) = try await session.data(for: sseRequest)
            let sseCode = (sseResponse as? HTTPURLResponse)?.statusCode ?? 0
            if !(200..<300).contains(sseCode) {
                return HfAttempt(result: nil, quotaExceeded: false, note: "sse http \(sseCode)")
            }
            let sse = String(data: sseData, encoding: .utf8) ?? ""
            guard let url = ImageEngine.gradioImageUrlFromSse(sse) else {
                let quota = quotaRx.matches(sse)
                log("\(spaceKey): SSE without image — \(TextUtil.truncate(sse.replacingOccurrences(of: "\n", with: " "), 160))")
                return HfAttempt(result: nil, quotaExceeded: quota,
                                 note: quota ? "quota" : (sse.contains("event: error") ? "space error" : "no image url"))
            }
            let dl = await downloadAndValidate(url, route: "hf")
            return HfAttempt(result: dl, quotaExceeded: false, note: dl == nil ? "download rejected" : nil)
        } catch is CancellationError {
            return HfAttempt(result: nil, quotaExceeded: false, note: "cancelled")
        } catch {
            if Task.isCancelled { return HfAttempt(result: nil, quotaExceeded: false, note: "cancelled") }
            log("\(spaceKey): \(error.localizedDescription)")
            return HfAttempt(result: nil, quotaExceeded: false, note: error.localizedDescription)
        }
    }

    /* ---------- 2) anonymous OpenAI-compatible SDXL endpoint ---------- */

    private func ovhImage(_ prompt: String, _ seed: Int, _ deadline: Date) async throws -> GeneratedImageResult? {
        if isCooling("ovh") { return nil }
        for attempt in 1...2 {
            if Task.isCancelled || Date() >= deadline { return nil }
            do {
                guard let url = URL(string: ImageEngine.ovhUrl) else { return nil }
                let body: [String: Any] = [
                    "model": ImageEngine.ovhModel,
                    "prompt": prompt,
                    "size": "1024x1024",
                    "n": 1,
                    "response_format": "b64_json",
                ]
                var request = URLRequest(url: url)
                request.httpMethod = "POST"
                request.timeoutInterval = TimeInterval(min(55_000, remainingMs(deadline))) / 1000
                request.setValue("application/json", forHTTPHeaderField: "Content-Type")
                request.setValue("application/json", forHTTPHeaderField: "Accept")
                request.httpBody = try JSONSerialization.data(withJSONObject: body)
                let (rawData, response) = try await session.data(for: request)
                let http = response as? HTTPURLResponse
                let code = http?.statusCode ?? 0
                let raw = String(data: rawData, encoding: .utf8) ?? ""
                if code == 429 {
                    let wait = ImageEngine.retryAfterSeconds(http?.value(forHTTPHeaderField: "Retry-After"), raw)
                    cool("ovh", seconds: wait > 0 ? wait : 30 * 60)
                    note("ovh", "rate limited (429)")
                    log("ovh: 429 — " + TextUtil.truncate(raw.replacingOccurrences(of: "\n", with: " "), 160))
                    return nil
                }
                if !(200..<300).contains(code) {
                    log("ovh: http \(code) — \(TextUtil.truncate(raw.replacingOccurrences(of: "\n", with: " "), 160))")
                    if code >= 500 { continue }
                    cool("ovh", seconds: 300)
                    note("ovh", "http \(code)")
                    return nil
                }
                if let obj = try? JSONSerialization.jsonObject(with: rawData) as? [String: Any],
                   let arr = obj["data"] as? [[String: Any]],
                   let b64 = arr.first?["b64_json"] as? String,
                   let bytes = Data(base64Encoded: b64),
                   let valid = ImageEngine.validateImageBytes(bytes, route: "ovh") {
                    return valid
                }
                note("ovh", "rejected image data")
                if attempt == 1 { try? await Task.sleep(nanoseconds: 1_200_000_000) }
            } catch is CancellationError {
                return nil
            } catch {
                if Task.isCancelled { return nil }
                log("ovh: \(error.localizedDescription)")
                note("ovh", error.localizedDescription)
                if attempt == 1 { try? await Task.sleep(nanoseconds: 1_200_000_000) }
            }
        }
        if noteFor("ovh") == nil { note("ovh", "no image") }
        return nil
    }

    /* ---------- 3) image.pollinations.ai direct URL ---------- */

    private func pollinationsImage(_ prompt: String, _ seed: Int, _ deadline: Date) async throws -> GeneratedImageResult? {
        if isCooling("pollinations") { note("pollinations", "cooling down"); return nil }
        let encoded = prompt.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? prompt
        for attempt in 1...2 {
            do {
                let urlString = "\(ImageEngine.pollinationsBase)\(encoded)?width=1024&height=1024&nologo=true&seed=\(seed + attempt - 1)"
                guard let url = URL(string: urlString) else { return nil }
                var request = URLRequest(url: url)
                request.timeoutInterval = TimeInterval(min(60_000, remainingMs(deadline))) / 1000
                request.setValue("image/jpeg,image/png,image/webp,image/*;q=0.8", forHTTPHeaderField: "Accept")
                let (data, response) = try await session.data(for: request)
                let http = response as? HTTPURLResponse
                let code = http?.statusCode ?? 0
                let media = http?.value(forHTTPHeaderField: "Content-Type") ?? ""
                if !(200..<300).contains(code) {
                    let raw = String(data: data, encoding: .utf8) ?? ""
                    log("pollinations: http \(code) attempt \(attempt) — \(TextUtil.truncate(raw.replacingOccurrences(of: "\n", with: " "), 140))")
                    if code == 402 || code == 429 {
                        let wait = ImageEngine.retryAfterSeconds(http?.value(forHTTPHeaderField: "Retry-After"), raw)
                        cool("pollinations", seconds: wait > 0 ? wait + 1 : 60)
                        note("pollinations", "rate limited (\(code))")
                        return nil
                    }
                    if code >= 500 && attempt == 1 && Date().addingTimeInterval(4) < deadline {
                        try? await Task.sleep(nanoseconds: 2_500_000_000)
                        continue
                    }
                    note("pollinations", "http \(code)")
                    return nil
                }
                if !media.lowercased().hasPrefix("image/") {
                    note("pollinations", "not an image (\(media))")
                    return nil
                }
                let valid = ImageEngine.validateImageBytes(data, route: "pollinations")
                if valid == nil {
                    log("pollinations: rejected \(data.count) bytes \(media)")
                    note("pollinations", "rejected image bytes")
                }
                return valid
            } catch is CancellationError {
                return nil
            } catch {
                if Task.isCancelled { return nil }
                log("pollinations: \(error.localizedDescription)")
                note("pollinations", error.localizedDescription)
                return nil
            }
        }
        return nil
    }

    /* ---------- 4) raphael.app guest endpoint ---------- */

    private func raphaelImage(_ prompt: String, _ seed: Int, _ deadline: Date) async throws -> GeneratedImageResult? {
        if isCooling("raphael") { return nil }
        do {
            guard let url = URL(string: ImageEngine.raphaelUrl) else { return nil }
            let payload: [String: Any] = [
                "prompt": prompt,
                "entry_type": "ai-image",
                "aspect": "1:1",
                "isSafeContent": true,
                "autoTranslate": false,
                "model_id": "raphael-basic",
                "number_of_images": 1,
                "highQuality": false,
                "fastMode": false,
                "size": "1:1",
                "quality": "low",
                "resolution": "1K",
                "client_request_id": UUID().uuidString,
            ]
            var request = URLRequest(url: url)
            request.httpMethod = "POST"
            request.timeoutInterval = TimeInterval(min(95_000, remainingMs(deadline))) / 1000
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.setValue("*/*", forHTTPHeaderField: "Accept")
            request.setValue(ImageEngine.raphaelBase, forHTTPHeaderField: "Origin")
            request.setValue(ImageEngine.raphaelBase + "/", forHTTPHeaderField: "Referer")
            request.httpBody = try JSONSerialization.data(withJSONObject: payload)
            let (rawData, response) = try await session.data(for: request)
            let code = (response as? HTTPURLResponse)?.statusCode ?? 0
            let raw = String(data: rawData, encoding: .utf8) ?? ""
            if code == 429 {
                let now = Date()
                let cal = Calendar.current
                let tomorrow = cal.startOfDay(for: now).addingTimeInterval(86_400)
                cool("raphael", seconds: max(60, Int(tomorrow.timeIntervalSince(now))))
                note("raphael", "daily limit (429)")
                log("raphael: 429 — " + TextUtil.truncate(raw.replacingOccurrences(of: "\n", with: " "), 140))
                return nil
            }
            if !(200..<300).contains(code) {
                log("raphael: http \(code) — \(TextUtil.truncate(raw.replacingOccurrences(of: "\n", with: " "), 140))")
                if code >= 400 && code < 500 { cool("raphael", seconds: 600) }
                note("raphael", "http \(code)")
                return nil
            }
            guard let imageUrl = ImageEngine.raphaelImageUrl(raw) else {
                log("raphael: no image url — " + TextUtil.truncate(raw, 140))
                note("raphael", "no image url")
                return nil
            }
            let dl = await downloadAndValidate(imageUrl, route: "raphael")
            if dl == nil { note("raphael", "download rejected") }
            return dl
        } catch is CancellationError {
            return nil
        } catch {
            if Task.isCancelled { return nil }
            log("raphael: \(error.localizedDescription)")
            note("raphael", error.localizedDescription)
            return nil
        }
    }

    /* ---------- 5) nebula queued job API ---------- */

    private func nebulaImage(_ prompt: String, _ seed: Int, _ deadline: Date) async throws -> GeneratedImageResult? {
        if isCooling("nebula") { return nil }
        do {
            var jobId = ""
            var imageUrl = ""
            guard let submitUrl = URL(string: "\(ImageEngine.nebulaBase)/generate") else { return nil }
            var request = URLRequest(url: submitUrl)
            request.httpMethod = "POST"
            request.timeoutInterval = TimeInterval(min(45_000, remainingMs(deadline))) / 1000
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.setValue("application/json", forHTTPHeaderField: "Accept")
            request.httpBody = try JSONSerialization.data(withJSONObject: [
                "prompt": prompt, "preset": ImageEngine.nebulaPreset(prompt), "wait": false,
            ])
            let (rawData, response) = try await session.data(for: request)
            let http = response as? HTTPURLResponse
            let code = http?.statusCode ?? 0
            let raw = String(data: rawData, encoding: .utf8) ?? ""
            if code == 429 {
                let wait = ImageEngine.retryAfterSeconds(http?.value(forHTTPHeaderField: "Retry-After"), raw)
                cool("nebula", seconds: wait > 0 ? wait : 60)
                note("nebula", "rate limited (429)")
                log("nebula: 429 — " + TextUtil.truncate(raw.replacingOccurrences(of: "\n", with: " "), 140))
                return nil
            }
            if !(200..<300).contains(code) {
                log("nebula: submit http \(code) — \(TextUtil.truncate(raw.replacingOccurrences(of: "\n", with: " "), 120))")
                note("nebula", "http \(code)")
                return nil
            }
            if let obj = try? JSONSerialization.jsonObject(with: rawData) as? [String: Any] {
                let status = (obj["status"] as? String) ?? ""
                if status == "failed" || status == "error" { note("nebula", "job failed"); return nil }
                if status == "done" { imageUrl = readNebulaUrl(obj) }
                jobId = (obj["job_id"] as? String) ?? ""
            } else {
                note("nebula", "bad json")
                return nil
            }
            if imageUrl.isEmpty {
                if jobId.isEmpty { note("nebula", "no job id"); return nil }
                // 4.6.0 — poll for at most 70 s (or the remaining budget, whichever is shorter).
                var pollUntil = Date().addingTimeInterval(70)
                if deadline < pollUntil { pollUntil = deadline }
                while Date() < pollUntil {
                    if Task.isCancelled { return nil }
                    guard let jobUrl = URL(string: "\(ImageEngine.nebulaBase)/jobs/\(jobId)?wait=20") else { return nil }
                    var pollRequest = URLRequest(url: jobUrl)
                    pollRequest.timeoutInterval = 30
                    pollRequest.setValue("application/json", forHTTPHeaderField: "Accept")
                    let (pollData, pollResponse) = try await session.data(for: pollRequest)
                    let pollCode = (pollResponse as? HTTPURLResponse)?.statusCode ?? 0
                    if !(200..<300).contains(pollCode) {
                        note("nebula", "poll http \(pollCode)")
                        return nil
                    }
                    if let obj = try? JSONSerialization.jsonObject(with: pollData) as? [String: Any] {
                        let status = (obj["status"] as? String) ?? ""
                        if status == "done" {
                            imageUrl = readNebulaUrl(obj)
                            if !imageUrl.isEmpty { break }
                        } else if status == "failed" || status == "error" {
                            note("nebula", "job failed")
                            return nil
                        }
                    }
                    try? await Task.sleep(nanoseconds: 1_500_000_000)
                }
            }
            if imageUrl.isEmpty { note("nebula", "still queued when the wait ended"); return nil }
            let dl = await downloadAndValidate(imageUrl, route: "nebula")
            if dl == nil { note("nebula", "download rejected") }
            return dl
        } catch is CancellationError {
            return nil
        } catch {
            if Task.isCancelled { return nil }
            log("nebula: \(error.localizedDescription)")
            note("nebula", error.localizedDescription)
            return nil
        }
    }

    private func readNebulaUrl(_ root: [String: Any]) -> String {
        if let u = root["image_url"] as? String, !u.trimmingCharacters(in: .whitespaces).isEmpty { return u }
        if let u = root["download_url"] as? String, !u.trimmingCharacters(in: .whitespaces).isEmpty { return u }
        return ""
    }
}
