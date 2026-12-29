// Solar for macOS 6.0.0 — Native multi-provider AI cascade for Solar.
// Live-verified strongest free routes first (live-probed 2026-12-28), retries with short backoff on
// 429/5xx/timeouts, per-route health tracking & cooldowns, generous token budgets for coding,
// identity scrubbing on every reply, and truthful error reporting (never a fake "I can't").
// All provider names stay strictly inside this service. Parity with Solar for Windows 6.0.0 AiEngine.cs.
import Foundation

public struct ProviderRoute: Sendable, Hashable {
    public let id: String
    public let url: String
    public let model: String
    public let restMs: Int
    public let reasoningExclude: Bool
    public let maxTokens: Int
    public let timeoutMs: Int

    public init(_ id: String, _ url: String, _ model: String, _ restMs: Int,
                _ reasoningExclude: Bool = false, _ maxTokens: Int = 3000, _ timeoutMs: Int = 45_000) {
        self.id = id
        self.url = url
        self.model = model
        self.restMs = restMs
        self.reasoningExclude = reasoningExclude
        self.maxTokens = maxTokens
        self.timeoutMs = timeoutMs
    }
}

public struct ChatResult: Sendable {
    public let ok: Bool
    public let text: String
    public let offline: Bool
    public let error: String?
    public let route: String?

    public init(ok: Bool, text: String, offline: Bool = false, error: String? = nil, route: String? = nil) {
        self.ok = ok
        self.text = text
        self.offline = offline
        self.error = error
        self.route = route
    }
}

/// 6.0.0 — per-request brain options: generous token budget and long coding timeouts.
public struct ChatOptions: Sendable {
    public var maxTokens: Int
    public var timeoutMs: Int
    public var temperature: Double
    public var coding: Bool
    public var perMessageCharLimit: Int
    public var totalCharLimit: Int

    public init(maxTokens: Int = 3000, timeoutMs: Int = 0, temperature: Double = 0.6, coding: Bool = false,
                perMessageCharLimit: Int = 6000, totalCharLimit: Int = 26000) {
        self.maxTokens = maxTokens
        self.timeoutMs = timeoutMs
        self.temperature = temperature
        self.coding = coding
        self.perMessageCharLimit = perMessageCharLimit
        self.totalCharLimit = totalCharLimit
    }

    /// The upgraded Solar AI Brain default — generous enough for rich, complete answers.
    public static let standard = ChatOptions()
    /// Coding Studio budget: 8,192 output tokens and up to 90 s per route so multi-file code never truncates.
    public static let forCoding = ChatOptions(maxTokens: 8192, timeoutMs: 90_000, temperature: 0.25,
                                              coding: true, perMessageCharLimit: 24_000, totalCharLimit: 96_000)
}

public struct VisionResult: Sendable {
    public let ok: Bool
    public let text: String
    public let error: String?
    public let ms: Int64

    public init(ok: Bool, text: String, error: String? = nil, ms: Int64 = 0) {
        self.ok = ok
        self.text = text
        self.error = error
        self.ms = ms
    }
}

public struct VisionEndpoint: Sendable {
    public let id: String
    public let url: String
    public let model: String
    public let maxTokens: Int
    public let timeoutMs: Int
}

public final class AiEngine: @unchecked Sendable {
    public static let kiloUrl = "https://api.kilo.ai/api/gateway/chat/completions"
    public static let ovhUrl = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions"

    /// 6.0.0 — rebuilt AI Brain cascade, live-probed 2026-12-28 (three prompts each: coding · reasoning ·
    /// general knowledge). Solar Mini 4.5 is the strongest fast free model (completes multi-file apps in
    /// 2–4 s), OpenRouter's free router is the second full-strength path, Auto Free and Nemotron follow,
    /// then OVH's free DeepSeek / GPT-OSS / Mistral burst routes and Pollinations as the last resort.
    public static let providers: [ProviderRoute] = [
        ProviderRoute("kilo-solar", kiloUrl, "upstage/solar-mini-4-5-free", 20000, true, 8192, 45000),
        ProviderRoute("kilo-openrouter", kiloUrl, "openrouter/free", 30000, true, 8192, 90000),
        ProviderRoute("kilo-auto", kiloUrl, "kilo-auto/free", 20000, true, 8192, 90000),
        ProviderRoute("kilo-super", kiloUrl, "nvidia/nemotron-3.5-super-vl:free", 20000, true, 8192, 90000),
        ProviderRoute("kilo-lightning", kiloUrl, "nvidia/nemotron-3.5-lightning:free", 30000, true, 8192, 90000),
        ProviderRoute("ovh-deepseek", ovhUrl, "DeepSeek-V4.1-Flash-1017", 45000, false, 8192, 45000),
        ProviderRoute("ovh-gptoss", ovhUrl, "gpt-oss-120b", 45000, false, 8192, 45000),
        ProviderRoute("ovh-mistral", ovhUrl, "Mistral-Small-3.2-24B-Instruct-2506", 45000, false, 4096, 45000),
        ProviderRoute("pollinations", "https://text.pollinations.ai/openai", "openai", 60000, false, 4096, 60000),
    ]

    public static let visionEndpoints: [VisionEndpoint] = [
        VisionEndpoint(id: "v-ovh-qv", url: ovhUrl, model: "qwen3-vl-30b-a3b", maxTokens: 900, timeoutMs: 16000),
        VisionEndpoint(id: "v-k1-or", url: kiloUrl, model: "openrouter/free", maxTokens: 900, timeoutMs: 14000),
        VisionEndpoint(id: "v-ovh-q38", url: ovhUrl, model: "Qwen3.8-27B", maxTokens: 900, timeoutMs: 16000),
        VisionEndpoint(id: "v-ovh-nom", url: ovhUrl, model: "nemotron3-omni-30b", maxTokens: 900, timeoutMs: 16000),
        VisionEndpoint(id: "v-ovh-q25", url: ovhUrl, model: "Qwen2.5-VL-72B-Instruct", maxTokens: 900, timeoutMs: 16000),
        VisionEndpoint(id: "v-k2-or", url: "https://ai-gateway.kilo.ai/api/v1/chat/completions", model: "openrouter/free", maxTokens: 900, timeoutMs: 14000),
    ]

    private let session: URLSession
    private let lock = NSLock()
    private var cooldown: [String: Date] = [:]
    private var visionCooldown: [String: Date] = [:]
    private let routes: [ProviderRoute]

    /// Delay between streamed token chunks (0 disables delay — used by tests).
    public var streamDelayMs: Int = 14
    /// Minimum timeout floor for a single route attempt.
    public var requestTimeoutMs: Int = 30_000
    /// 6.0.0 — short exponential backoff before a retry of a timed-out / 5xx route.
    public var retryBackoffMs: Int = 350
    public var allRoutes: [ProviderRoute] { routes }

    public init() {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 8
        config.timeoutIntervalForResource = 180
        config.httpAdditionalHeaders = ["User-Agent": "SolarMac/6.0 (Macintosh; macOS)"]
        self.session = URLSession(configuration: config)
        self.routes = AiEngine.providers
    }

    public static func buildSystemPrompt(custom: String? = nil, coding: Bool = false) -> String {
        SolarPrompts.buildSystemPrompt(custom: custom, coding: coding)
    }

    public static func sanitize(_ text: String?) -> String {
        TextUtil.sanitizeProviderNames(text)
    }

    /* ------------------------------------------------------------------ health */

    private func isCooling(_ map: [String: Date], _ id: String, _ now: Date) -> Bool {
        if let until = map[id] { return until > now }
        return false
    }

    private func cool(_ id: String, seconds: TimeInterval, map: Bool = false) {
        lock.lock()
        defer { lock.unlock() }
        let until = Date().addingTimeInterval(seconds)
        if map {
            visionCooldown[id] = until
        } else {
            cooldown[id] = until
        }
    }

    private func clearCooldown(_ id: String) {
        lock.lock()
        cooldown.removeValue(forKey: id)
        lock.unlock()
    }

    public func isRouteCooling(_ routeId: String) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return isCooling(cooldown, routeId, Date())
    }

    public func cooldownUntil(_ routeId: String) -> Date? {
        lock.lock()
        defer { lock.unlock() }
        return cooldown[routeId]
    }

    /* ------------------------------------------------------------------ chat */

    /// 6.0.0 — the Solar AI Brain cascade: walks live-verified routes in strength order, skips cooling
    /// routes, retries a timed-out / 5xx route once after a short backoff, and streams the sanitized
    /// answer. When no route answers: local answers (math, date, identity) still succeed offline, and
    /// any other request returns an honest offline failure (never a fake "I can't" reply).
    public func chat(messages: [ChatMessage],
                     onToken: (@Sendable (String) -> Void)? = nil,
                     onStatus: (@Sendable (String) -> Void)? = nil,
                     options: ChatOptions? = nil) async -> ChatResult {
        let opts = options ?? .standard
        let payload = buildRequestMessages(messages, options: opts)
        if payload.count <= 1 { return ChatResult(ok: false, text: "", error: "empty") }

        let now = Date()
        for route in routes {
            lock.lock()
            let cooling = isCooling(cooldown, route.id, now)
            lock.unlock()
            if cooling { continue }
            onStatus?(opts.coding ? "Coding…" : "Thinking…")
            for attempt in 0..<2 {
                let outcome = await attemptProvider(route, messages: payload, options: opts)
                if !Task.isCancelled {
                    if let text = outcome.text, !text.isEmpty {
                        clearCooldown(route.id)
                        let clean = AiEngine.sanitize(text)
                        await streamOut(clean, onToken: onToken)
                        return ChatResult(ok: true, text: clean, route: route.id)
                    }
                    if !outcome.retryable || attempt == 1 { break }
                    try? await Task.sleep(nanoseconds: UInt64(max(0, opts.coding ? retryBackoffMs * 2 : retryBackoffMs)) * 1_000_000)
                } else {
                    return ChatResult(ok: false, text: "", error: "cancelled")
                }
            }
        }

        // last resort: the route whose cooldown ends soonest, once
        lock.lock()
        let next = routes.min { a, b in (cooldown[a.id] ?? .distantPast) < (cooldown[b.id] ?? .distantPast) }
        lock.unlock()
        if let next = next, !Task.isCancelled {
            let outcome = await attemptProvider(next, messages: payload, options: opts)
            if let text = outcome.text, !text.isEmpty {
                clearCooldown(next.id)
                let clean = AiEngine.sanitize(text)
                await streamOut(clean, onToken: onToken)
                return ChatResult(ok: true, text: clean, route: next.id)
            }
        }

        // Honest offline handling: local answers still work; everything else reports the true state.
        let lastUser = messages.last(where: { $0.role == .user })?.content ?? ""
        if let local = AiEngine.tryLocalAnswer(lastUser) {
            await streamOut(local, onToken: onToken)
            return ChatResult(ok: true, text: local, offline: true, route: "offline")
        }
        return ChatResult(ok: false, text: "", offline: true, error: "offline", route: "offline")
    }

    private func streamOut(_ text: String, onToken: (@Sendable (String) -> Void)?) async {
        guard let onToken = onToken else { return }
        if streamDelayMs <= 0 { onToken(text); return }
        var i = text.startIndex
        var chunkIndex = 0
        while i < text.endIndex && !Task.isCancelled {
            var take = min(3 + (chunkIndex % 5), text.distance(from: i, to: text.endIndex))
            let tentativeEnd = text.index(i, offsetBy: take)
            if let space = text[tentativeEnd...].firstIndex(of: " "),
               text.distance(from: i, to: space) < 14 {
                take = text.distance(from: i, to: space) + 1
            }
            let end = text.index(i, offsetBy: take)
            onToken(String(text[..<end]))
            i = end
            chunkIndex += 1
            try? await Task.sleep(nanoseconds: UInt64(streamDelayMs) * 1_000_000)
        }
    }

    public static func buildRequestMessages(_ messages: [ChatMessage], options: ChatOptions? = nil) -> [(role: String, content: String)] {
        let opts = options ?? .standard
        // 6.0.0 — the Solar identity + execution + crisp-answer + built-in tools prompt (plus the
        // Coding Studio file contract for coding turns), then ALL context blocks (memory, attachments,
        // live search grounding, news digest) as system context, in order.
        var sys = SolarPrompts.buildSystemPrompt(coding: opts.coding)
        let contextBlocks = messages
            .filter { $0.role == .system && !$0.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
            .map { $0.content.trimmingCharacters(in: .whitespacesAndNewlines) }
        if !contextBlocks.isEmpty {
            sys += "\n\n" + contextBlocks.joined(separator: "\n\n")
        }
        var list: [(role: String, content: String)] = [(role: "system", content: sys)]
        for m in messages where m.role != .system {
            if m.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { continue }
            var content = m.content
            if content.count > opts.perMessageCharLimit {
                content = String(content.prefix(opts.perMessageCharLimit))
            }
            list.append((role: m.role == .user ? "user" : "assistant", content: content))
        }
        var total = list.reduce(0) { $0 + $1.content.count }
        while total > opts.totalCharLimit && list.count > 3 {
            total -= list[1].content.count
            list.remove(at: 1)
        }
        return list
    }

    private func buildRequestMessages(_ messages: [ChatMessage], options: ChatOptions?) -> [(role: String, content: String)] {
        AiEngine.buildRequestMessages(messages, options: options)
    }

    /// Diagnostic single-route probe (live-probe harness): calls ONLY the named route with a plain
    /// user message and returns its sanitized answer. Never touches cooldowns.
    public func probeRoute(_ routeId: String, userText: String) async -> ChatResult {
        guard let route = routes.first(where: { $0.id == routeId }) else {
            return ChatResult(ok: false, text: "", error: "unknown-route")
        }
        let payload = buildRequestMessages([ChatMessage(role: .user, content: userText)], options: .standard)
        let outcome = await attemptProvider(route, messages: payload, options: .standard)
        guard let text = outcome.text, !text.isEmpty else {
            return ChatResult(ok: false, text: "", error: "no-response", route: route.id)
        }
        return ChatResult(ok: true, text: AiEngine.sanitize(text), route: route.id)
    }

    private struct AttemptOutcome: Sendable {
        let text: String?
        let retryable: Bool
    }

    /// 6.0.0 — one route attempt with per-route timeout, generous max_tokens, status-aware health
    /// tracking (429 · 402 · 404 · 400 · 5xx · timeout · empty).
    private func attemptProvider(_ route: ProviderRoute, messages: [(role: String, content: String)],
                                 options opts: ChatOptions) async -> AttemptOutcome {
        let timeout = max(requestTimeoutMs, opts.timeoutMs > 0 ? max(route.timeoutMs, opts.timeoutMs) : route.timeoutMs)
        var body: [String: Any] = [
            "model": route.model,
            "messages": messages.map { ["role": $0.role, "content": $0.content] },
            "temperature": opts.temperature,
            "max_tokens": route.maxTokens > 0 ? min(opts.maxTokens, route.maxTokens) : opts.maxTokens,
        ]
        if route.reasoningExclude {
            body["reasoning"] = ["exclude": true]
        }
        guard let bodyData = try? JSONSerialization.data(withJSONObject: body) else {
            return AttemptOutcome(text: nil, retryable: false)
        }
        guard let url = URL(string: route.url) else { return AttemptOutcome(text: nil, retryable: false) }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = TimeInterval(timeout) / 1000.0
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.httpBody = bodyData

        do {
            let (data, response) = try await session.data(for: request)
            let code = (response as? HTTPURLResponse)?.statusCode ?? 0
            switch code {
            case 429:
                cool(route.id, seconds: TimeInterval(max(20000, route.restMs)) / 1000.0)
                return AttemptOutcome(text: nil, retryable: false)
            case 402:
                cool(route.id, seconds: 120)
                return AttemptOutcome(text: nil, retryable: false)
            case 404:
                cool(route.id, seconds: 600)
                return AttemptOutcome(text: nil, retryable: false)
            case 400, 422:
                cool(route.id, seconds: 120)
                return AttemptOutcome(text: nil, retryable: false)
            case 401, 403:
                cool(route.id, seconds: 600)
                return AttemptOutcome(text: nil, retryable: false)
            case 200..<300:
                break
            default:
                cool(route.id, seconds: 15)
                return AttemptOutcome(text: nil, retryable: true)
            }
            let raw = String(data: data, encoding: .utf8) ?? ""
            let text = AiEngine.parseChatContent(raw)
            if let text = text, !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return AttemptOutcome(text: text, retryable: false)
            }
            // Reasoning models can burn the whole budget on hidden thinking and return an empty
            // answer (finish_reason=length). Cool the route briefly and move on immediately.
            cool(route.id, seconds: 20)
            return AttemptOutcome(text: nil, retryable: false)
        } catch is CancellationError {
            return AttemptOutcome(text: nil, retryable: false)
        } catch {
            if Task.isCancelled { return AttemptOutcome(text: nil, retryable: false) }
            cool(route.id, seconds: 12)
            return AttemptOutcome(text: nil, retryable: true)
        }
    }

    public static func parseChatContent(_ json: String) -> String? {
        guard let data = json.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let choices = root["choices"] as? [[String: Any]],
              let choice = choices.first,
              let msg = choice["message"] as? [String: Any] else { return nil }
        var content = ""
        if let c = msg["content"] as? String {
            content = c
        } else if let parts = msg["content"] as? [[String: Any]] {
            for part in parts {
                if let text = part["text"] as? String { content += text }
            }
        }
        if content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, let reasoning = msg["reasoning"] as? String {
            content = reasoning
        }
        let trimmed = content.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }

    /* ------------------------------------------------------------------ offline answers */

    private static let modelRx = RegexBox("\\b(what|which)\\s+(ai\\s+)?(language\\s+)?model\\b", [.caseInsensitive])
    private static let makerRx = RegexBox("who\\s+(made|built|developed|created|owns)\\s+you|what\\s+(company|group)\\s+(made|developed|owns)", [.caseInsensitive])
    private static let basedRx = RegexBox("where\\s+are\\s+you\\s+(based|located)", [.caseInsensitive])
    private static let whoAreYouRx = RegexBox("\\bwho\\s+are\\s+you\\b", [.caseInsensitive])
    private static let greetingRx = RegexBox("^(hi|hello|hey|salam|good\\s+(morning|afternoon|evening))\\b", [.caseInsensitive])
    private static let timeRx = RegexBox("\\bwhat(time|date|day)\\b|what('s| is)? the (time|date|day)|what time is it|what day is it|today's date|what is today", [.caseInsensitive])
    private static let mathLeadRx = RegexBox("^(what\\s+is|what's|whats|calculate|compute|solve|how much is)\\s+", [.caseInsensitive])
    private static let pctRx = RegexBox("^([\\d.]+)\\s*%\\s*of\\s*([\\d.]+)$", [.caseInsensitive])
    private static let mathAllowedRx = RegexBox("^[\\d\\s.,+\\-*/^%()x×÷]+$")
    private static let mathFuncRx = RegexBox("^(sqrt|abs|round|sin|cos|tan|log)\\s*\\(.+\\)$", [.caseInsensitive])

    /// 6.0.0 — true when the prompt can be answered locally with zero network (identity,
    /// greeting, arithmetic, date/time).
    public static func tryLocalAnswer(_ prompt: String, now: Date = Date()) -> String? {
        let t = prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        let lower = t.lowercased()

        if modelRx.matches(lower) || lower.contains("what model do you use") || lower.contains("powered by") {
            return "Solar Ultra."
        }
        if makerRx.matches(lower) || lower.contains("your developer") {
            return "The Ranfeld R&D Group."
        }
        if basedRx.matches(lower) || lower.contains("where do you live") {
            return "Manhattan, New York City."
        }
        if whoAreYouRx.matches(lower) {
            return "I am Solar, an AI."
        }
        if lower.contains("what can you do") || lower.contains("your capabilities") {
            return """
            - Answer questions and write with you
            - Summarize today’s news and read pages
            - Live weather for any place
            - Read files, PDFs, documents and photos
            - Create real AI images from a prompt
            - Build complete websites, apps and scripts in Coding Studio
            - Keep memories, tasks and ideas on this Mac
            """
        }
        if greetingRx.matches(lower) {
            return "Hello! How can I help you today?"
        }
        if let mathAnswer = trySolveMath(t) {
            return mathAnswer
        }
        if timeRx.matches(lower) {
            let f = DateFormatter()
            f.locale = Locale(identifier: "en_US_POSIX")
            if lower.contains("time") && !lower.contains("date") {
                f.dateFormat = "HH:mm"
                return "It’s \(f.string(from: now)) local time."
            }
            f.dateFormat = "EEEE, MMMM d, yyyy"
            return "Today is \(f.string(from: now))."
        }
        return nil
    }

    /// Local, honest fallback when every live route is unreachable.
    public static func offlineAnswer(_ prompt: String, now: Date = Date()) -> String {
        if let answer = tryLocalAnswer(prompt, now: now) { return answer }
        return "All live Solar routes are unreachable right now, so this is an offline reply. I can still do local math, dates and times while the connection is back — try “what is 18 × 24” or “what time is it?”."
    }

    public static func trySolveMath(_ prompt: String) -> String? {
        var q = prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        while let last = q.last, "?.!".contains(last) { q.removeLast() }
        q = mathLeadRx.replace(q, with: "").trimmingCharacters(in: .whitespaces)
        if let m = pctRx.firstMatch(q) {
            let a = pctRx.group(m, 1, in: q)
            let b = pctRx.group(m, 2, in: q)
            if let p = Double(a), let whole = Double(b) {
                return "\(a)% of \(b) = \(fmt(p * whole / 100))"
            }
        }
        let isAllowed = mathAllowedRx.matches(q) || mathFuncRx.matches(q)
        if !isAllowed { return nil }
        if !q.contains(where: { $0.isNumber }) { return nil }
        var expr = q.replacingOccurrences(of: "×", with: "*")
            .replacingOccurrences(of: "÷", with: "/")
            .replacingOccurrences(of: "x", with: "*")
            .replacingOccurrences(of: ",", with: ".")
        expr = expr.replacingOccurrences(of: " ", with: "")
        if let val = MathEval.tryEvaluate(expr) {
            return "\(q) = \(fmt(val))"
        }
        return nil
    }

    private static func fmt(_ v: Double) -> String {
        if abs(v - v.rounded()) < 1e-9 { return String(Int64(v.rounded())) }
        var s = String(format: "%.8f", v)
        while s.hasSuffix("0") { s.removeLast() }
        if s.hasSuffix(".") { s.removeLast() }
        return s
    }

    /* ------------------------------------------------------------------ vision */

    public func vision(imageBytes: Data, mime: String, prompt: String? = nil) async -> VisionResult {
        if imageBytes.isEmpty { return VisionResult(ok: false, text: "", error: "empty") }
        if !mime.lowercased().hasPrefix("image/") { return VisionResult(ok: false, text: "", error: "bad-mime") }
        let t0 = Date()
        let dataUrl = "data:\(mime);base64,\(imageBytes.base64EncodedString())"
        var p = (prompt ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if p.isEmpty {
            p = "Describe this image accurately in a short paragraph: the main subject, setting, colors, any visible text, and mood."
        }
        p = TextUtil.truncate(p, 960)

        for ep in AiEngine.visionEndpoints {
            lock.lock()
            let cooling = isCooling(visionCooldown, ep.id, Date())
            lock.unlock()
            if cooling { continue }
            if let text = await attemptVision(ep, dataUrl: dataUrl, prompt: p) {
                let clean = AiEngine.sanitize(text)
                return VisionResult(ok: true, text: String(clean.prefix(4000)), ms: msSince(t0))
            }
        }
        return VisionResult(ok: false, text: "", error: "unavailable", ms: msSince(t0))
    }

    private func attemptVision(_ ep: VisionEndpoint, dataUrl: String, prompt: String) async -> String? {
        let body: [String: Any] = [
            "model": ep.model,
            "max_tokens": ep.maxTokens,
            "temperature": 0.2,
            "messages": [[
                "role": "user",
                "content": [
                    ["type": "text", "text": prompt],
                    ["type": "image_url", "image_url": ["url": dataUrl]],
                ] as [[String: Any]],
            ] as [String: Any]],
        ]
        guard let data = try? JSONSerialization.data(withJSONObject: body),
              let url = URL(string: ep.url) else { return nil }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = TimeInterval(ep.timeoutMs) / 1000.0
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.httpBody = data
        do {
            let (responseData, response) = try await session.data(for: request)
            let code = (response as? HTTPURLResponse)?.statusCode ?? 0
            if code == 429 {
                cool(ep.id, seconds: 45, map: true)
                return nil
            }
            guard (200..<300).contains(code) else {
                cool(ep.id, seconds: 20, map: true)
                return nil
            }
            let raw = String(data: responseData, encoding: .utf8) ?? ""
            if let text = AiEngine.parseChatContent(raw), text.count >= 12 { return text }
            return nil
        } catch {
            return nil
        }
    }

    private func msSince(_ date: Date) -> Int64 {
        Int64(Date().timeIntervalSince(date) * 1000)
    }

    /* ------------------------------------------------------------------ read aloud helper */

    /// Splits reply text into speech-sized chunks (≤ max chars, at sentence boundaries).
    public static func splitForSpeech(_ text: String?, max: Int = 170) -> [String] {
        let clean = TextUtil.normalizeWhitespace(TextUtil.stripMarkdownToPlain(text))
        if clean.isEmpty { return [] }
        var chunks: [String] = []
        var current = ""
        let parts = splitSentences(clean)
        for var s in parts {
            if s.count > max {
                if !current.isEmpty { chunks.append(current.trimmingCharacters(in: .whitespaces)); current = "" }
                var rest = s
                while rest.count > max {
                    let head = String(rest.prefix(max))
                    let cutIdx = head.lastIndex(of: " ")
                    let cut = cutIdx.map { head.distance(from: head.startIndex, to: $0) } ?? max
                    let useCut = cut < 60 ? max : cut
                    chunks.append(String(rest.prefix(useCut)).trimmingCharacters(in: .whitespaces))
                    rest = String(rest.dropFirst(useCut)).trimmingCharacters(in: .whitespaces)
                }
                s = rest
            }
            if current.count + 1 + s.count > max {
                if !current.isEmpty { chunks.append(current.trimmingCharacters(in: .whitespaces)) }
                current = s
            } else {
                current += current.isEmpty ? s : " " + s
            }
        }
        if !current.isEmpty { chunks.append(current.trimmingCharacters(in: .whitespaces)) }
        return Array(chunks.prefix(14))
    }

    private static func splitSentences(_ text: String) -> [String] {
        var result: [String] = []
        var current = ""
        for ch in text {
            current.append(ch)
            if ".!?;:".contains(ch) {
                result.append(current.trimmingCharacters(in: .whitespaces))
                current = ""
            }
        }
        if !current.trimmingCharacters(in: .whitespaces).isEmpty {
            result.append(current.trimmingCharacters(in: .whitespaces))
        }
        return result
    }
}
