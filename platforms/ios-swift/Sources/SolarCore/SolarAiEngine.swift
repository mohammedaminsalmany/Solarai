// Solar for iOS 1.0.0 — the live key-free AI cascade: the latest verified 13-route order
// (flm · kilo-solar · kilo-auto · apiaifree · apisfreellm · apillmfree · freeai · kilo-super ·
// kilo-openrouter · kilo-lightning · ovh-deepseek · ovh-gptoss · ovh-mistral), SSE streaming
// with a JSON fallback, <think> stripping, reasoning capture for the collapsible
// "Thought for X.Xs" pill, retry-after handling, per-route cooldowns, provider-name sanitizing
// and the English-only / Other-Language Refusal rules.
import Foundation

public struct AiRoute: Sendable, Hashable {
    public let id: String
    public let url: String
    public let model: String
    public let restMs: Int
    public let reasoning: Bool
    public let reasoningParam: Bool
    public let reasoningExclude: Bool
    public let maxTokens: Int
    public let timeoutMs: Int
    public let minTokens: Int

    public init(_ id: String, _ url: String, _ model: String, _ restMs: Int,
                reasoning: Bool = false, reasoningParam: Bool = false, reasoningExclude: Bool = false,
                maxTokens: Int = 4096, timeoutMs: Int = 45_000, minTokens: Int = 0) {
        self.id = id
        self.url = url
        self.model = model
        self.restMs = restMs
        self.reasoning = reasoning
        self.reasoningParam = reasoningParam
        self.reasoningExclude = reasoningExclude
        self.maxTokens = maxTokens
        self.timeoutMs = timeoutMs
        self.minTokens = minTokens
    }
}

public enum SolarRoutes {
    public static let kiloUrl = "https://api.kilo.ai/api/gateway/chat/completions"
    public static let ovhUrl = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions"

    /// The 13 verified live routes, in cascade order.
    public static let all: [AiRoute] = [
        AiRoute("flm", "https://flm.stonech.at/v1/chat/completions", "auto", 5000, maxTokens: 8192, timeoutMs: 24000),
        AiRoute("kilo-solar", kiloUrl, "upstage/solar-mini-4-5-free", 20000, reasoningExclude: true, maxTokens: 8192, timeoutMs: 24000),
        AiRoute("kilo-auto", kiloUrl, "kilo-auto/free", 20000, reasoning: true, reasoningParam: true, maxTokens: 8192, timeoutMs: 32000),
        AiRoute("apiaifree", "https://api.apiaifree.com/v1/chat/completions", "free-ai", 2500, maxTokens: 8192, timeoutMs: 24000),
        AiRoute("apisfreellm", "https://api.apisfreellm.com/v1/chat/completions", "free-ai", 2500, maxTokens: 8192, timeoutMs: 24000),
        AiRoute("apillmfree", "https://api.apillmfree.com/v1/chat/completions", "free-ai", 2500, maxTokens: 8192, timeoutMs: 24000),
        AiRoute("freeai", "https://api.free.ai/v1/chat/completions", "auto", 60000, maxTokens: 4096, timeoutMs: 24000),
        AiRoute("kilo-super", kiloUrl, "nvidia/nemotron-3.5-super-vl:free", 20000, reasoning: true, reasoningParam: true, maxTokens: 8192, timeoutMs: 30000, minTokens: 1200),
        AiRoute("kilo-openrouter", kiloUrl, "openrouter/free", 30000, reasoning: true, reasoningParam: true, maxTokens: 8192, timeoutMs: 30000, minTokens: 900),
        AiRoute("kilo-lightning", kiloUrl, "nvidia/nemotron-3.5-lightning:free", 30000, reasoning: true, reasoningParam: true, maxTokens: 8192, timeoutMs: 30000, minTokens: 1200),
        AiRoute("ovh-deepseek", ovhUrl, "DeepSeek-V4.1-Flash-1017", 45000, reasoning: true, maxTokens: 8192, timeoutMs: 24000),
        AiRoute("ovh-gptoss", ovhUrl, "gpt-oss-120b", 45000, reasoning: true, maxTokens: 8192, timeoutMs: 24000),
        AiRoute("ovh-mistral", ovhUrl, "Mistral-Small-3.2-24B-Instruct-2506", 45000, maxTokens: 4096, timeoutMs: 24000)
    ]

    public static let routeIds: [String] = all.map(\.id)
    public static let deepFirst: [String] = ["kilo-auto", "kilo-openrouter"]

    /// Deep questions start on the stronger reasoning routes; anything with live context
    /// keeps the default cascade so grounding stays fast.
    public static func ordered(deep: Bool, hasContext: Bool) -> [AiRoute] {
        if !deep || hasContext { return all }
        let first = all.filter { deepFirst.contains($0.id) }
        let rest = all.filter { !deepFirst.contains($0.id) }
        return first + rest
    }

    public static func route(_ id: String) -> AiRoute? { all.first { $0.id == id } }
}

public struct ChatOptions: Sendable {
    public var maxTokens: Int
    public var temperature: Double
    public var budgetMs: Int
    public var deep: Bool?

    public init(maxTokens: Int = 1600, temperature: Double = 0.6, budgetMs: Int = 42000, deep: Bool? = nil) {
        self.maxTokens = maxTokens
        self.temperature = temperature
        self.budgetMs = budgetMs
        self.deep = deep
    }

    public static let standard = ChatOptions()
}

public struct ChatOutcome: Sendable {
    public let ok: Bool
    public let text: String
    public let reasoning: String
    public let route: String
    public let thinkMs: Int
    public let error: String

    public init(ok: Bool, text: String, reasoning: String = "", route: String = "none", thinkMs: Int = 0, error: String = "") {
        self.ok = ok
        self.text = text
        self.reasoning = reasoning
        self.route = route
        self.thinkMs = thinkMs
        self.error = error
    }
}

/// Builds the OpenAI-compatible message list with the Solar identity, language rule and
/// foreign-script handling; detects deep questions and parses retry hints.
public enum SolarBrain {

    public static let perMessageLimit = 3000
    public static let totalLimit = 16000

    public static func buildMessages(history: [AiTurn], context: String? = nil, custom: String? = nil) -> [AiTurn] {
        let lastUser = history.last { $0.role == "user" }?.content ?? ""
        let sys = SolarPrompts.buildSystemPrompt(custom: custom, lastUser: lastUser, context: context)
        var out: [AiTurn] = [AiTurn(role: "system", content: sys)]
        var turns: [AiTurn] = []
        for m in history where (m.role == "user" || m.role == "assistant") && !m.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            var c = m.content
            if c.count > perMessageLimit { c = String(c.prefix(perMessageLimit)) }
            if m.role == "user" && SolarLanguage.hasForeignScript(c) { c += SolarPrompts.foreignReminder }
            turns.append(AiTurn(role: m.role, content: c))
        }
        var total = out.reduce(0) { $0 + $1.content.count } + turns.reduce(0) { $0 + $1.content.count }
        while total > totalLimit && turns.count > 2 {
            let removed = turns.removeFirst()
            total -= removed.content.count
        }
        out.append(contentsOf: turns)
        return out
    }

    private static let deepRegex = try! NSRegularExpression(
        pattern: "\\b(why|how|explain|compare|comparison|difference|differences|versus|vs\\.?|analy[sz]e|analysis|pros and cons|advantages|disadvantages|step[- ]by[- ]step|plan|strategy|reason|evaluate|solve|derive|prove|design|architect|trade-?offs|implications|research|discuss|what happened|latest|news|summari[sz]e|summary|outline|guide|recommend|suggest|write|create|build|make|fix|debug|code|implement|optimi[sz]e)\\b",
        options: [.caseInsensitive])

    public static func isDeepQuestion(_ text: String) -> Bool {
        let s = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if s.isEmpty || s.count < 12 { return false }
        if s.count >= 70 { return true }
        let ns = s as NSString
        return deepRegex.firstMatch(in: s, options: [], range: NSRange(location: 0, length: ns.length)) != nil
    }

    /// Plain text for AVSpeechSynthesizer (drops markdown punctuation, keeps words).
    public static func plainForSpeech(_ text: String) -> String {
        var s = text
        s = s.replacingOccurrences(of: "```[\\s\\S]*?```", with: " code block ", options: .regularExpression)
        s = s.replacingOccurrences(of: "[*_`#>|]", with: "", options: .regularExpression)
        s = s.replacingOccurrences(of: "\\[(.*?)\\]\\((.*?)\\)", with: "$1", options: .regularExpression)
        s = s.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
        return s.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static let shortRetryRegex = try! NSRegularExpression(
        pattern: "retry(?:\\s+(?:in|after))?\\s*(\\d+)\\s*(ms|milliseconds?|s|sec(?:ond)?s?)\\b",
        options: [.caseInsensitive])

    /// Short retry hint in ms parsed from a Retry-After header or a 429 body; 0 when none.
    public static func shortRetryHintMs(retryAfter: String?, body: String?) -> Int {
        if let ra = retryAfter?.trimmingCharacters(in: .whitespaces), let s = Double(ra), s > 0, s <= 10 {
            return Int(s * 1000)
        }
        let text = body ?? ""
        let ns = text as NSString
        if let m = shortRetryRegex.firstMatch(in: text, options: [], range: NSRange(location: 0, length: ns.length)), m.numberOfRanges > 2 {
            let n = Int(ns.substring(with: m.range(at: 1))) ?? 0
            let unit = ns.substring(with: m.range(at: 2)).lowercased()
            let total = unit.hasPrefix("m") ? n : n * 1000
            if total >= 1 && total <= 10000 { return total }
        }
        if text.localizedCaseInsensitiveContains("retry in a second") { return 1200 }
        return 0
    }
}

/// Live AI cascade. One instance is shared by the app; route health is tracked in memory.
public final class SolarAiEngine: @unchecked Sendable {

    public static let userAgent = "Solar/1.0.0 (iOS; iPhone)"

    private let session: URLSession
    private let lock = NSLock()
    private var cooldown: [String: Date] = [:]

    public init() {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 40
        config.timeoutIntervalForResource = 60
        config.httpAdditionalHeaders = ["User-Agent": SolarAiEngine.userAgent]
        self.session = URLSession(configuration: config)
    }

    // MARK: - Cooldown bookkeeping

    private func cooldownUntil(_ id: String) -> Date? {
        lock.lock(); defer { lock.unlock() }
        return cooldown[id]
    }

    private func setCooldown(_ id: String, ms: Int) {
        guard ms > 0 else { return }
        lock.lock()
        let until = Date().addingTimeInterval(Double(ms) / 1000.0)
        if let cur = cooldown[id], cur > until { lock.unlock(); return }
        cooldown[id] = until
        lock.unlock()
    }

    private func clearCooldown(_ id: String) {
        lock.lock(); cooldown.removeValue(forKey: id); lock.unlock()
    }

    public func isCooling(_ id: String) -> Bool {
        guard let until = cooldownUntil(id) else { return false }
        return until > Date()
    }

    // MARK: - Chat cascade

    private struct Attempt {
        let text: String
        let reasoning: String
        var retryable = false
        var retryAfterMs = 0
        var reasoningOnly = false
        var cooldownMs = 0
    }

    /// Runs the 13-route cascade with streaming tokens. Returns the sanitized answer.
    public func chat(history: [AiTurn],
                     context: String? = nil,
                     custom: String? = nil,
                     opts: ChatOptions = .standard,
                     onStatus: @Sendable (String) -> Void = { _ in },
                     onToken: @Sendable (String) -> Void = { _ in }) async -> ChatOutcome {
        let started = Date()
        let payload = SolarBrain.buildMessages(history: history, context: context, custom: custom)
        if payload.count <= 1 { return ChatOutcome(ok: false, text: "", error: "empty") }
        let lastUser = history.last { $0.role == "user" }?.content ?? ""
        let deep = opts.deep ?? SolarBrain.isDeepQuestion(lastUser)
        let order = SolarRoutes.ordered(deep: deep, hasContext: context != nil)
        let deadline = started.addingTimeInterval(Double(opts.budgetMs) / 1000.0)
        var tried = Set<String>()

        for route in order {
            if Task.isCancelled { return ChatOutcome(ok: false, text: "", error: "cancelled") }
            if Date() >= deadline { break }
            if isCooling(route.id) { continue }
            tried.insert(route.id)
            onStatus("Thinking…")

            var tries = 0
            var boosted = false
            var tokenBoost = 0
            while tries < 2 && Date() < deadline {
                let remainingMs = Int(deadline.timeIntervalSinceNow * 1000)
                if remainingMs <= 1500 { break }
                let res = await attempt(route, messages: payload, opts: opts, timeoutMs: min(route.timeoutMs, remainingMs),
                                        tokenBoost: tokenBoost, onToken: onToken, onStatus: onStatus)
                if Task.isCancelled { return ChatOutcome(ok: false, text: "", error: "cancelled") }
                if !res.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    clearCooldown(route.id)
                    let clean = SolarSanitizer.sanitize(res.text)
                    if !clean.isEmpty {
                        let thinkMs = max(1, Int(Date().timeIntervalSince(started) * 1000))
                        return ChatOutcome(ok: true, text: clean, reasoning: SolarSanitizer.sanitizeReasoning(res.reasoning),
                                           route: route.id, thinkMs: thinkMs)
                    }
                }
                if res.reasoningOnly && !boosted {
                    boosted = true
                    let cap = route.maxTokens > 0 ? route.maxTokens : 4096
                    tokenBoost = max(2000, min(cap, 5000))
                    continue
                }
                if res.cooldownMs > 0 { setCooldown(route.id, ms: res.cooldownMs) }
                if res.retryable {
                    tries += 1
                    if tries < 2 {
                        let delayMs = min(max(res.retryAfterMs, 350), 3000)
                        try? await Task.sleep(nanoseconds: UInt64(delayMs) * 1_000_000)
                    }
                } else {
                    break
                }
            }
        }

        // Last resort: the untried route whose cooldown ends soonest.
        let next = SolarRoutes.all.filter { !tried.contains($0.id) }.min { (cooldownUntil($0.id) ?? .distantPast) < (cooldownUntil($1.id) ?? .distantPast) }
        if let next, Date() < deadline.addingTimeInterval(-1.5) {
            let remainingMs = Int(deadline.timeIntervalSinceNow * 1000)
            let res = await attempt(next, messages: payload, opts: opts, timeoutMs: min(next.timeoutMs, remainingMs), tokenBoost: 0,
                                    onToken: onToken, onStatus: onStatus)
            if !res.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                clearCooldown(next.id)
                let clean = SolarSanitizer.sanitize(res.text)
                if !clean.isEmpty {
                    let thinkMs = max(1, Int(Date().timeIntervalSince(started) * 1000))
                    return ChatOutcome(ok: true, text: clean, reasoning: SolarSanitizer.sanitizeReasoning(res.reasoning), route: next.id, thinkMs: thinkMs)
                }
            }
        }
        let thinkMs = max(1, Int(Date().timeIntervalSince(started) * 1000))
        return ChatOutcome(ok: false, text: "", route: "none", thinkMs: thinkMs, error: "unreachable")
    }

    /// Diagnostic single-route probe (live harness): never touches cooldowns.
    public func probe(routeId: String, prompt: String) async -> ChatOutcome {
        guard let route = SolarRoutes.route(routeId) else { return ChatOutcome(ok: false, text: "", error: "unknown-route") }
        let payload = SolarBrain.buildMessages(history: [AiTurn(role: "user", content: prompt)])
        let started = Date()
        let res = await attempt(route, messages: payload, opts: .standard, timeoutMs: route.timeoutMs, tokenBoost: 0,
                                onToken: { _ in }, onStatus: { _ in }, recordCooldown: false)
        let text = SolarSanitizer.sanitize(res.text)
        if text.isEmpty { return ChatOutcome(ok: false, text: "", error: "no-response", route: route.id) }
        return ChatOutcome(ok: true, text: text, reasoning: SolarSanitizer.sanitizeReasoning(res.reasoning), route: route.id,
                           thinkMs: max(1, Int(Date().timeIntervalSince(started) * 1000)))
    }

    // MARK: - One route attempt (SSE stream with JSON fallback)

    private func attempt(_ route: AiRoute, messages: [AiTurn], opts: ChatOptions, timeoutMs: Int, tokenBoost: Int,
                         onToken: @Sendable (String) -> Void, onStatus: @Sendable (String) -> Void,
                         recordCooldown: Bool = true) async -> Attempt {
        let requested = opts.maxTokens > 0 ? opts.maxTokens : 1600
        var maxTokens = route.maxTokens > 0 ? min(requested, route.maxTokens) : requested
        if route.minTokens > 0 { maxTokens = max(maxTokens, route.minTokens) }
        if tokenBoost > 0 { maxTokens = max(maxTokens, tokenBoost) }

        var body: [String: Any] = [
            "model": route.model,
            "messages": messages.map { ["role": $0.role, "content": $0.content] },
            "temperature": opts.temperature,
            "max_tokens": maxTokens,
            "stream": true
        ]
        if route.reasoningExclude { body["reasoning"] = ["exclude": true] }
        else if route.reasoningParam { body["reasoning"] = ["exclude": false] }

        guard let bodyData = try? JSONSerialization.data(withJSONObject: body), let url = URL(string: route.url) else {
            return Attempt(text: "", reasoning: "")
        }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = TimeInterval(max(1500, timeoutMs)) / 1000.0
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue(SolarAiEngine.userAgent, forHTTPHeaderField: "User-Agent")
        request.httpBody = bodyData

        func cool(_ ms: Int) -> Attempt {
            if recordCooldown { setCooldown(route.id, ms: ms) }
            return Attempt(text: "", reasoning: "", cooldownMs: ms)
        }

        do {
            let (bytes, response) = try await session.bytes(for: request)
            let http = response as? HTTPURLResponse
            let code = http?.statusCode ?? 0
            let contentType = (http?.value(forHTTPHeaderField: "Content-Type") ?? "").lowercased()
            let retryAfter = http?.value(forHTTPHeaderField: "Retry-After")

            if code != 200 {
                var raw = ""
                for try await line in bytes.lines { raw += line; if raw.count > 4000 { break } }
                switch code {
                case 429:
                    let hint = SolarBrain.shortRetryHintMs(retryAfter: retryAfter, body: raw)
                    var cd: Int
                    if hint > 0 { cd = max(1000, hint) }
                    else if raw.contains("PROMOTION_MODEL_LIMIT_REACHED") || raw.contains("PROMOTION_MODEL_LIMIT_EXCEEDED") { cd = 30 * 60_000 }
                    else if raw.localizedCaseInsensitiveContains("Daily limit") { cd = 6 * 3_600_000 }
                    else { cd = max(20000, route.restMs) }
                    if PromiseCooldown.isPermanentLimit(raw) { cd = max(cd, 6 * 3_600_000) }
                    var a = cool(cd)
                    a.retryable = hint > 0
                    a.retryAfterMs = hint
                    return a
                case 402: return cool(90_000)
                case 404: return cool(600_000)
                case 400, 422: return cool(raw.localizedCaseInsensitiveContains("limit") ? 600_000 : 120_000)
                case 401, 403: return cool(600_000)
                default:
                    var a = cool(15_000)
                    a.retryable = true
                    return a
                }
            }

            // ---- Successful HTTP response: SSE stream or plain JSON ----
            var content = ""
            var reasoning = ""
            var finish = ""
            var sawSSE = false
            var thinkingAnnounced = false

            if contentType.contains("text/event-stream") {
                sawSSE = true
                for try await line in bytes.lines {
                    if Task.isCancelled { break }
                    guard line.hasPrefix("data:") else { continue }
                    let payload = String(line.dropFirst(5)).trimmingCharacters(in: .whitespaces)
                    if payload == "[DONE]" { break }
                    let chunk = SolarReplyParser.parseSSEChunk(payload)
                    if !chunk.reasoning.isEmpty { reasoning += chunk.reasoning }
                    if !chunk.content.isEmpty {
                        content += chunk.content
                        if !thinkingAnnounced { thinkingAnnounced = true; onStatus("Writing…") }
                        let stripped = SolarReplyParser.stripThink(content)
                        onToken(stripped.content)
                    }
                    if !chunk.finish.isEmpty { finish = chunk.finish }
                }
            } else {
                var raw = ""
                for try await line in bytes.lines { raw += line }
                let parsed = SolarReplyParser.parse(raw)
                content = parsed.content
                reasoning = parsed.reasoning
                finish = parsed.finish
                if !content.isEmpty {
                    onStatus("Writing…")
                    onToken(SolarSanitizer.sanitize(content))
                }
            }

            let stripped = SolarReplyParser.stripThink(content)
            let finalText = stripped.content.trimmingCharacters(in: .whitespacesAndNewlines)
            let allReasoning = [reasoning, stripped.reasoning].filter { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }.joined(separator: "\n\n")

            if !finalText.isEmpty {
                return Attempt(text: finalText, reasoning: allReasoning)
            }
            if finish.localizedCaseInsensitiveContains("length") || !allReasoning.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || sawSSE {
                return Attempt(text: "", reasoning: allReasoning, reasoningOnly: true, cooldownMs: 8_000)
            }
            return cool(20_000)
        } catch is CancellationError {
            return Attempt(text: "", reasoning: "")
        } catch {
            if Task.isCancelled { return Attempt(text: "", reasoning: "") }
            var a = cool(12_000)
            a.retryable = true
            return a
        }
    }
}

/// Small pure helper: permanent daily limits linger longer than ordinary rate limits.
public enum PromiseCooldown {
    public static func isPermanentLimit(_ body: String) -> Bool {
        let lower = body.lowercased()
        return lower.contains("daily limit") || lower.contains("quota exceeded") || lower.contains("limit reached")
    }
}
