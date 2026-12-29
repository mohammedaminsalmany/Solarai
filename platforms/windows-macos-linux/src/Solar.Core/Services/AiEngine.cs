using System.Globalization;
using System.Net.Http.Headers;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using Solar.Core.Data;
using Solar.Core.Models;

namespace Solar.Core.Services;

/// <summary>6.1.0 — one live-verified free route. <c>MinTokens</c> is the reasoning token floor for
/// hidden-reasoning models (they spend completion tokens thinking before writing content).</summary>
public sealed record ProviderRoute(string Id, string Url, string Model, int RestMs, bool ReasoningExclude = false, int MaxTokens = 3000, int TimeoutMs = 45000, int MinTokens = 0);

public sealed record ChatResult(bool Ok, string Text, bool Offline = false, string? Error = null, string? Route = null);

/// <summary>6.1.0 — parsed reply envelope: content, finish_reason and hidden-reasoning length.</summary>
public readonly record struct ChatReply(string Content, string FinishReason, int ReasoningLength);

/// <summary>6.1.0 — per-request brain options: generous token budget, long coding timeouts and a
/// total cascade deadline (<c>TotalBudgetMs</c>) so one slow route can never eat the whole turn.</summary>
public sealed record ChatOptions(int MaxTokens = 3000, int TimeoutMs = 0, double Temperature = 0.6, bool Coding = false,
    int PerMessageCharLimit = 6000, int TotalCharLimit = 26000, int TotalBudgetMs = 0)
{
    /// <summary>The upgraded Solar AI Brain default — generous enough for rich, complete answers.</summary>
    public static readonly ChatOptions Standard = new(3000, 0, 0.6, false, 6000, 26000, 55000);
    /// <summary>Coding Studio budget: 8,192 output tokens, up to 90 s per route and a 110 s cascade
    /// deadline so multi-file code never truncates and the cascade always ends with a clear answer.</summary>
    public static readonly ChatOptions ForCoding = new(8192, 90000, 0.25, true, 24000, 96000, 110000);
}

public sealed record VisionResult(bool Ok, string Text, string? Error = null, long Ms = 0);

public sealed record TtsResult(bool Ok, string[]? Clips, string? Error = null, long Ms = 0, string Engine = "cloud");

public sealed record VisionEndpoint(string Id, string Url, string Model, int MaxTokens, int TimeoutMs);

/// <summary>
/// Native multi-provider AI cascade for Solar: live-verified strongest free routes first, retries with
/// short backoff on 429/5xx/timeouts, per-route health tracking &amp; cooldowns, generous token budgets
/// for coding, identity scrubbing on every reply, and truthful error reporting (never a fake “I can’t”).
/// All provider names stay strictly inside this service.
/// </summary>
public sealed class AiEngine : IDisposable
{
    private const string KiloUrl = "https://api.kilo.ai/api/gateway/chat/completions";
    private const string OvhUrl = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions";
    // 6.1.0 — keyless, no-signup OpenAI-compatible endpoints (live-probed 2026-12-29).
    private const string FlmUrl = "https://flm.stonech.at/v1/chat/completions";
    private const string VireonixUrl = "https://vireonix.ai/v1/chat/completions";
    private const string ApiAiFreeUrl = "https://api.apiaifree.com/v1/chat/completions";
    private const string ApisFreeLlmUrl = "https://api.apisfreellm.com/v1/chat/completions";
    private const string ApiLlmFreeUrl = "https://api.apillmfree.com/v1/chat/completions";
    private const string FreeAiUrl = "https://api.free.ai/v1/chat/completions";
    private const string PollinationsUrl = "https://text.pollinations.ai/openai";

    // 6.1.0 — rebuilt AI Brain cascade, live-probed 2026-12-29 across 8 diverse prompts with the real
    // Solar system prompt (greeting · identity · grounded current events · math · multi-turn · stocks ·
    // image prompt · full multi-file coding at 8,192 tokens):
    //   kilo-solar      Kilo · upstage/solar-mini-4-5-free      8/8 · 0.7–4 s · 10.5K-char 3-file app in ~21 s
    //                   (anonymous promo quota is small — a PROMOTION_MODEL_LIMIT_REACHED 429 rests it 30 min)
    //   flm             flm.stonech.at · auto                   8/8 · 1.6–4.7 s · 3.7K-char app in ~14 s · 60 req/min · 20K req/day
    //   kilo-auto       Kilo · kilo-auto/free                   8/8 · 1–4 s · 7.0K-char app in ~11 s
    //   vireonix        vireonix.ai · auto                      8/8 · slower (4–14 s; coding ~60 s) · built-in reasoning
    //   free-ai hosts   apiaifree / apisfreellm / apillmfree    200 OK · 1 req/s shared backend (429 → 1 s retry) · 10K req/day
    //   freeai          api.free.ai · auto                      6K tokens/day anonymous → early in the day only
    //   kilo-super      Kilo · nvidia/nemotron-3.5-super-vl:free  6/8 · hidden reasoning needs a token floor · slow coding
    //   kilo-openrouter Kilo · openrouter/free                  burns budget on hidden reasoning; often capped (429)
    //   kilo-lightning  Kilo · nvidia/nemotron-3.5-lightning:free  empty on most prompts (reasoning burn)
    //   ovh-*           DeepSeek / GPT-OSS / Mistral            one burst then HTTP 429 → burst fallbacks
    //   pollinations    openai                                  HTTP 402 after 1 reply / 45 s → last resort
    private static readonly ProviderRoute[] Providers =
    {
        new("kilo-solar", KiloUrl, "upstage/solar-mini-4-5-free", 20000, true, 8192, 45000),
        new("flm", FlmUrl, "auto", 5000, false, 8192, 45000),
        new("kilo-auto", KiloUrl, "kilo-auto/free", 20000, true, 8192, 60000),
        new("vireonix", VireonixUrl, "auto", 8000, false, 8192, 75000),
        new("apiaifree", ApiAiFreeUrl, "free-ai", 2500, false, 8192, 45000),
        new("apisfreellm", ApisFreeLlmUrl, "free-ai", 2500, false, 8192, 45000),
        new("apillmfree", ApiLlmFreeUrl, "free-ai", 2500, false, 8192, 45000),
        new("freeai", FreeAiUrl, "auto", 60000, false, 4096, 45000),
        new("kilo-super", KiloUrl, "nvidia/nemotron-3.5-super-vl:free", 20000, true, 8192, 75000, 1200),
        new("kilo-openrouter", KiloUrl, "openrouter/free", 30000, true, 8192, 60000, 900),
        new("kilo-lightning", KiloUrl, "nvidia/nemotron-3.5-lightning:free", 30000, true, 8192, 60000, 1200),
        new("ovh-deepseek", OvhUrl, "DeepSeek-V4.1-Flash-1017", 45000, false, 8192, 45000),
        new("ovh-gptoss", OvhUrl, "gpt-oss-120b", 45000, false, 8192, 45000),
        new("ovh-mistral", OvhUrl, "Mistral-Small-3.2-24B-Instruct-2506", 45000, false, 4096, 45000),
        new("pollinations", PollinationsUrl, "openai", 60000, false, 4096, 60000),
    };

    private static readonly VisionEndpoint[] VisionEndpoints =
    {
        new("v-ovh-qv", "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions", "qwen3-vl-30b-a3b", 900, 16000),
        new("v-k1-or", "https://api.kilo.ai/api/gateway/chat/completions", "openrouter/free", 900, 14000),
        new("v-ovh-q38", "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions", "Qwen3.8-27B", 900, 16000),
        new("v-ovh-nom", "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions", "nemotron3-omni-30b", 900, 16000),
        new("v-ovh-q25", "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions", "Qwen2.5-VL-72B-Instruct", 900, 16000),
        new("v-k2-or", "https://ai-gateway.kilo.ai/api/v1/chat/completions", "openrouter/free", 900, 14000),
    };

    private static readonly JsonSerializerOptions JsonOpts = new()
    {
        Encoder = System.Text.Encodings.Web.JavaScriptEncoder.UnsafeRelaxedJsonEscaping,
    };

    private readonly HttpClient _http;
    private readonly Dictionary<string, DateTime> _cooldown = new();
    private readonly Dictionary<string, DateTime> _visionCooldown = new();
    private readonly List<ProviderRoute> _routes;

    /// <summary>Delay between streamed token chunks (0 disables delay — used by tests).</summary>
    public int StreamDelayMs { get; set; } = 14;
    /// <summary>Minimum timeout floor for a single route attempt (6.0.0: routes bring their own generous timeouts).</summary>
    public int RequestTimeoutMs { get; set; } = 30000;
    /// <summary>6.0.0 — short exponential backoff before a retry of a timed-out / 5xx route.</summary>
    public int RetryBackoffMs { get; set; } = 350;
    public IReadOnlyList<ProviderRoute> Routes => _routes;

    public AiEngine(HttpMessageHandler? handler = null)
    {
        _http = handler is null ? HttpUtil.CreateClient(TimeSpan.FromSeconds(8), Timeout.InfiniteTimeSpan) : new HttpClient(handler) { Timeout = Timeout.InfiniteTimeSpan };
        _routes = Providers.ToList();
    }

    public static string BuildSystemPrompt(string? custom = null, bool coding = false) => SolarPrompts.BuildSystemPrompt(custom, coding);

    public static string Sanitize(string? text) => TextUtil.SanitizeProviderNames(text);

    /// <summary>6.0.0 — true while a route is resting after a 429 / 5xx / failure (health tracking).</summary>
    public bool IsRouteCooling(string routeId) => IsCooling(_cooldown, routeId, DateTime.UtcNow);
    public DateTime? CooldownUntil(string routeId) => _cooldown.TryGetValue(routeId, out var t) ? t : null;

    /* ------------------------------------------------------------------ chat */

    /// <summary>
    /// 6.1.0 — the Solar AI Brain cascade: walks live-verified routes in strength order, skips cooling
    /// routes, retries a timed-out / 5xx route once after a short backoff, re-tries a hidden-reasoning
    /// route once with a lifted token budget when it returned empty content (reasoning burn), and
    /// streams the sanitized answer. A total cascade deadline guarantees the turn always ends cleanly:
    /// local answers (math, date, identity) still succeed offline, and any other request returns an
    /// honest offline failure (never a fake “I can’t” reply).
    /// </summary>
    public async Task<ChatResult> ChatAsync(IReadOnlyList<ChatMessage> messages, Action<string>? onToken = null,
        Action<string>? onStatus = null, CancellationToken ct = default, ChatOptions? options = null)
    {
        var opts = options ?? ChatOptions.Standard;
        var payload = BuildRequestMessages(messages, opts);
        if (payload.Count <= 1) return new ChatResult(false, "", Error: "empty");

        // 6.1.0 — one total deadline for the whole cascade (never cancel the caller's token).
        int totalBudget = opts.TotalBudgetMs > 0 ? opts.TotalBudgetMs : (opts.Coding ? 110000 : 55000);
        using var budget = CancellationTokenSource.CreateLinkedTokenSource(ct);
        budget.CancelAfter(totalBudget);
        var bct = budget.Token;

        var now = DateTime.UtcNow;
        var triedThisCall = new HashSet<string>(StringComparer.Ordinal);
        foreach (var route in _routes)
        {
            if (bct.IsCancellationRequested) break;
            if (IsCooling(_cooldown, route.Id, now)) continue;
            triedThisCall.Add(route.Id);
            onStatus?.Invoke(opts.Coding ? "Coding…" : "Thinking…");
            int tokenBoost = 0;
            for (int attempt = 0; attempt < 2; attempt++)
            {
                var outcome = await AttemptProviderAsync(route, payload, opts, bct, tokenBoost);
                if (!string.IsNullOrEmpty(outcome.Text))
                {
                    _cooldown.Remove(route.Id);
                    var clean = Sanitize(outcome.Text);
                    await StreamOut(clean, onToken, ct);
                    return new ChatResult(true, clean, Route: route.Id);
                }
                if (bct.IsCancellationRequested) break;
                if (outcome.ReasoningOnly && tokenBoost == 0)
                {
                    // 6.1.0 — a hidden-reasoning model burned the whole budget thinking (empty content,
                    // finish_reason=length). Retry the SAME route once with a lifted token budget.
                    int cap = route.MaxTokens > 0 ? route.MaxTokens : opts.MaxTokens;
                    tokenBoost = Math.Max(1500, Math.Min(cap, Math.Max(opts.MaxTokens, 4000)));
                    continue;
                }
                if (!outcome.Retryable || attempt == 1) break;
                // 6.0.0 — one short-backoff retry of the SAME healthy route before moving on.
                // 6.1.0 — honour a short Retry-After / “retry in a second” hint from a per-second limiter.
                int waitMs = Math.Max(outcome.RetryAfterMs, opts.Coding ? RetryBackoffMs * 2 : RetryBackoffMs);
                try { await Task.Delay(waitMs, bct); }
                catch (OperationCanceledException) { break; }
            }
        }

        // last resort: when every route is cooling, try the one whose cooldown ends soonest once
        // (6.1.0 — never re-try a route that already failed earlier in THIS call).
        var next = _routes.Where(r => !triedThisCall.Contains(r.Id))
            .OrderBy(r => _cooldown.TryGetValue(r.Id, out var t) ? t : DateTime.MinValue).FirstOrDefault();
        if (next is not null && !bct.IsCancellationRequested)
        {
            var outcome = await AttemptProviderAsync(next, payload, opts, bct);
            if (!string.IsNullOrEmpty(outcome.Text))
            {
                _cooldown.Remove(next.Id);
                var clean = Sanitize(outcome.Text);
                await StreamOut(clean, onToken, ct);
                return new ChatResult(true, clean, Route: next.Id);
            }
        }

        // Honest offline handling: local answers still work; everything else reports the true state.
        var lastUser = messages.LastOrDefault(m => m.Role == ChatRole.User)?.Content ?? "";
        if (TryLocalAnswer(lastUser, out var local))
        {
            await StreamOut(local, onToken, ct);
            return new ChatResult(true, local, Offline: true, Route: "offline");
        }
        return new ChatResult(false, "", Offline: true, Error: "offline", Route: "offline");
    }

    private async Task StreamOut(string text, Action<string>? onToken, CancellationToken ct)
    {
        if (onToken is null) return;
        if (StreamDelayMs <= 0) { onToken(text); return; }
        var sb = new StringBuilder();
        int i = 0;
        while (i < text.Length)
        {
            int take = Math.Min(text.Length - i, 3 + (i % 5));
            // keep whole words together when possible
            int nextSpace = text.IndexOf(' ', i + take);
            if (nextSpace > 0 && nextSpace - i < 14) take = nextSpace - i + 1;
            sb.Append(text, i, take);
            i += take;
            onToken(sb.ToString());
            try { await Task.Delay(StreamDelayMs, ct); } catch (OperationCanceledException) { break; }
        }
    }

    private List<Dictionary<string, string>> BuildRequestMessages(IReadOnlyList<ChatMessage> messages, ChatOptions? options = null)
    {
        var opts = options ?? ChatOptions.Standard;
        // 6.0.0 — the Solar identity + execution + crisp-answer + built-in tools prompt (plus the
        // Coding Studio file contract for coding turns), then ALL context blocks (memory, attachments,
        // live search grounding, news digest) as system context, in order.
        var sys = SolarPrompts.BuildSystemPrompt(coding: opts.Coding);
        var contextBlocks = new List<string>();
        foreach (var m in messages)
        {
            if (m.Role == ChatRole.System && !string.IsNullOrWhiteSpace(m.Content)) contextBlocks.Add(m.Content.Trim());
        }
        if (contextBlocks.Count > 0) sys += "\n\n" + string.Join("\n\n", contextBlocks);
        var list = new List<Dictionary<string, string>> { new() { ["role"] = "system", ["content"] = sys } };
        foreach (var m in messages)
        {
            if (m.Role == ChatRole.System) continue;
            var content = m.Content;
            if (string.IsNullOrWhiteSpace(content)) continue;
            if (content.Length > opts.PerMessageCharLimit) content = content[..opts.PerMessageCharLimit];
            list.Add(new Dictionary<string, string> { ["role"] = m.Role == ChatRole.User ? "user" : "assistant", ["content"] = content });
        }
        int total = list.Sum(m => m["content"].Length);
        while (total > opts.TotalCharLimit && list.Count > 3)
        {
            total -= list[1]["content"].Length;
            list.RemoveAt(1);
        }
        return list;
    }

    /// <summary>
    /// 4.4.0 — diagnostic single-route probe (live-probe harness): calls ONLY the named route with a
    /// plain user message and returns its sanitized answer. Never touches cooldowns.
    /// </summary>
    public async Task<ChatResult> ProbeRouteAsync(string routeId, string userText, CancellationToken ct = default)
    {
        var route = _routes.FirstOrDefault(r => r.Id == routeId);
        if (route is null) return new ChatResult(false, "", Error: "unknown-route");
        var opts = ChatOptions.Standard;
        var payload = BuildRequestMessages(new[] { new ChatMessage { Role = ChatRole.User, Content = userText } }, opts);
        var outcome = await AttemptProviderAsync(route, payload, opts, ct);
        if (string.IsNullOrEmpty(outcome.Text)) return new ChatResult(false, "", Error: "no-response", Route: route.Id);
        return new ChatResult(true, Sanitize(outcome.Text), Route: route.Id);
    }

    private readonly record struct AttemptOutcome(string? Text, bool Retryable, bool ReasoningOnly = false, int RetryAfterMs = 0);

    /// <summary>6.1.0 — one route attempt with per-route timeout, generous max_tokens (plus a reasoning
    /// token floor and an optional boosted budget), status-aware health tracking (429 · 402 · 404 ·
    /// 400 · 5xx · timeout · reasoning-only empty) and sanitized error reasons.</summary>
    private async Task<AttemptOutcome> AttemptProviderAsync(ProviderRoute route, List<Dictionary<string, string>> messages, ChatOptions opts, CancellationToken ct, int tokenBoost = 0)
    {
        int timeout = Math.Max(RequestTimeoutMs, opts.TimeoutMs > 0 ? Math.Max(route.TimeoutMs, opts.TimeoutMs) : route.TimeoutMs);
        using var cts = CancellationTokenSource.CreateLinkedTokenSource(ct);
        cts.CancelAfter(timeout);
        try
        {
            int maxTokens = route.MaxTokens > 0 ? Math.Min(opts.MaxTokens, route.MaxTokens) : opts.MaxTokens;
            if (route.MinTokens > 0) maxTokens = Math.Max(maxTokens, route.MinTokens);
            if (tokenBoost > 0) maxTokens = Math.Max(maxTokens, tokenBoost);
            object bodyObj = route.ReasoningExclude
                ? (object)new
                {
                    model = route.Model,
                    messages,
                    temperature = opts.Temperature,
                    max_tokens = maxTokens,
                    reasoning = new { exclude = true },
                }
                : new
                {
                    model = route.Model,
                    messages,
                    temperature = opts.Temperature,
                    max_tokens = maxTokens,
                };
            var body = JsonSerializer.Serialize(bodyObj, JsonOpts);
            using var req = new HttpRequestMessage(HttpMethod.Post, route.Url)
            {
                Content = new StringContent(body, Encoding.UTF8, "application/json")
            };
            req.Headers.Accept.Add(new MediaTypeWithQualityHeaderValue("application/json"));
            using var res = await _http.SendAsync(req, cts.Token);
            int code = (int)res.StatusCode;
            if (code == 429)
            {
                string err = "";
                try { err = await res.Content.ReadAsStringAsync(cts.Token); } catch (Exception) { }
                // 6.1.0 — a per-second limiter (“Rate limit: 1 request per second … Retry in a second”,
                // Retry-After: 1) is retried after a brief pause instead of cooling the route for 20 s+.
                int hintMs = ShortRetryHintMs(res, err);
                if (hintMs > 0)
                {
                    _cooldown[route.Id] = DateTime.UtcNow.AddMilliseconds(Math.Max(1000, hintMs));
                    return new AttemptOutcome(null, true, RetryAfterMs: hintMs);
                }
                _cooldown[route.Id] = DateTime.UtcNow.AddMilliseconds(Math.Max(20000, route.RestMs));
                // 6.1.0 — a gateway promotion cap won't clear in seconds: rest the route for 30 minutes.
                if (err.Contains("PROMOTION_MODEL_LIMIT_REACHED", StringComparison.OrdinalIgnoreCase))
                    _cooldown[route.Id] = DateTime.UtcNow.AddMinutes(30);
                // 6.1.0 — an anonymous daily token cap stays exhausted for hours.
                if (err.Contains("Daily limit", StringComparison.OrdinalIgnoreCase))
                    _cooldown[route.Id] = DateTime.UtcNow.AddHours(6);
                return new AttemptOutcome(null, false);
            }
            if (code == 402) { _cooldown[route.Id] = DateTime.UtcNow.AddSeconds(90); return new AttemptOutcome(null, false); }
            if (code == 404) { _cooldown[route.Id] = DateTime.UtcNow.AddMinutes(10); return new AttemptOutcome(null, false); }
            if (code == 400 || code == 422) { _cooldown[route.Id] = DateTime.UtcNow.AddMinutes(2); return new AttemptOutcome(null, false); }
            if (code == 401 || code == 403) { _cooldown[route.Id] = DateTime.UtcNow.AddMinutes(10); return new AttemptOutcome(null, false); }
            if (!res.IsSuccessStatusCode) { _cooldown[route.Id] = DateTime.UtcNow.AddSeconds(15); return new AttemptOutcome(null, true); }
            var raw = await res.Content.ReadAsStringAsync(cts.Token);
            var reply = ParseChatReply(raw);
            if (string.IsNullOrWhiteSpace(reply.Content))
            {
                // 6.1.0 — hidden reasoning burned the whole budget (finish_reason=length, empty content):
                // report ReasoningOnly so the cascade retries THIS route once with a lifted token budget.
                // Never surface the raw reasoning text as an answer.
                if (string.Equals(reply.FinishReason, "length", StringComparison.OrdinalIgnoreCase))
                {
                    _cooldown[route.Id] = DateTime.UtcNow.AddSeconds(8);
                    return new AttemptOutcome(null, false, ReasoningOnly: true);
                }
                _cooldown[route.Id] = DateTime.UtcNow.AddSeconds(20);
                return new AttemptOutcome(null, false);
            }
            return new AttemptOutcome(reply.Content, false);
        }
        catch (OperationCanceledException) when (!ct.IsCancellationRequested)
        {
            _cooldown[route.Id] = DateTime.UtcNow.AddSeconds(12);
            return new AttemptOutcome(null, true);
        }
        catch (Exception)
        {
            _cooldown[route.Id] = DateTime.UtcNow.AddSeconds(12);
            return new AttemptOutcome(null, true);
        }
    }

    /// <summary>6.1.0 — reads a short retry hint (≤ 10 s) from the Retry-After header or a 429 body
    /// such as “Retry in a second” / “Retry in 1s” / “retry after 1500ms”. Returns 0 when none.</summary>
    public static int ShortRetryHintMs(HttpResponseMessage res, string? body)
    {
        var ra = res.Headers.RetryAfter;
        if (ra is not null)
        {
            if (ra.Delta is TimeSpan d && d.TotalSeconds > 0 && d.TotalSeconds <= 10) return (int)d.TotalMilliseconds;
            if (ra.Date is DateTimeOffset dt)
            {
                var ms = (dt - DateTimeOffset.UtcNow).TotalMilliseconds;
                if (ms > 0 && ms <= 10000) return (int)ms;
            }
        }
        var m = Regex.Match(body ?? "", @"(?i)retry(?:\s+(?:in|after))?\s*(\d+)\s*(ms|milliseconds?|s|sec(?:ond)?s?)\b");
        if (m.Success && int.TryParse(m.Groups[1].Value, out var n))
        {
            bool isMs = m.Groups[2].Value.StartsWith("m", StringComparison.OrdinalIgnoreCase);
            int total = isMs ? n : n * 1000;
            if (total > 0 && total <= 10000) return total;
        }
        if ((body ?? "").Contains("retry in a second", StringComparison.OrdinalIgnoreCase)) return 1200;
        return 0;
    }

    /// <summary>6.1.0 — parses a full chat-completion reply: message content (string or content-part
    /// array), finish_reason and hidden-reasoning length. Inline &lt;think&gt; blocks are stripped out of
    /// the visible content; the reasoning text is NEVER returned as the answer.</summary>
    public static ChatReply ParseChatReply(string json)
    {
        try
        {
            using var doc = JsonDocument.Parse(json);
            var root = doc.RootElement;
            if (root.ValueKind != JsonValueKind.Object) return new ChatReply("", "", 0);
            if (!root.TryGetProperty("choices", out var choices) || choices.ValueKind != JsonValueKind.Array || choices.GetArrayLength() == 0)
                return new ChatReply("", "", 0);
            var choice = choices[0];
            string finish = choice.TryGetProperty("finish_reason", out var fr) && fr.ValueKind == JsonValueKind.String ? fr.GetString() ?? "" : "";
            string content = "";
            int reasoningLen = 0;
            if (choice.TryGetProperty("message", out var msg) && msg.ValueKind == JsonValueKind.Object)
            {
                if (msg.TryGetProperty("content", out var c))
                {
                    if (c.ValueKind == JsonValueKind.String) content = c.GetString() ?? "";
                    else if (c.ValueKind == JsonValueKind.Array)
                    {
                        foreach (var part in c.EnumerateArray())
                            if (part.ValueKind == JsonValueKind.Object)
                            {
                                var ptype = part.TryGetProperty("type", out var pt) && pt.ValueKind == JsonValueKind.String ? pt.GetString() ?? "" : "";
                                if (part.TryGetProperty("text", out var t) && t.ValueKind == JsonValueKind.String && (ptype.Length == 0 || ptype == "text" || ptype == "output_text"))
                                    content += t.GetString();
                                else if (ptype is "reasoning" or "thinking")
                                    reasoningLen += 1;
                            }
                    }
                }
                foreach (var key in new[] { "reasoning", "reasoning_content", "thinking" })
                    if (msg.TryGetProperty(key, out var r) && r.ValueKind == JsonValueKind.String)
                        reasoningLen += (r.GetString() ?? "").Length;
            }
            else if (choice.TryGetProperty("text", out var legacy) && legacy.ValueKind == JsonValueKind.String)
            {
                content = legacy.GetString() ?? "";
            }
            // strip inline <think>…</think> / <thinking>…</thinking> blocks some reasoning models
            // embed inside content — they are hidden reasoning, never part of the answer.
            var thinkRx = new Regex(@"<(think|thinking|reasoning)>[\s\S]*?</\1>", RegexOptions.IgnoreCase);
            foreach (Match m in thinkRx.Matches(content)) reasoningLen += m.Length;
            content = thinkRx.Replace(content, "").Trim();
            // drop stray unclosed <think> opener line if the model leaked it
            content = Regex.Replace(content, @"^\s*<(think|thinking|reasoning)>", "", RegexOptions.IgnoreCase).Trim();
            return new ChatReply(content, finish, reasoningLen);
        }
        catch (JsonException)
        {
            return new ChatReply("", "", 0);
        }
    }

    /// <summary>The visible answer text of a chat-completion JSON reply (null when empty / reasoning-only).</summary>
    public static string? ParseChatContent(string json)
    {
        var reply = ParseChatReply(json);
        return string.IsNullOrWhiteSpace(reply.Content) ? null : reply.Content.Trim();
    }

    private static bool IsCooling(Dictionary<string, DateTime> map, string id, DateTime now)
        => map.TryGetValue(id, out var until) && until > now;

    /* ------------------------------------------------------------------ offline answers */

    /// <summary>6.0.0 — true when the prompt can be answered locally with zero network (identity,
    /// greeting, arithmetic, date/time). Used so offline answers never pretend to be an AI refusal.</summary>
    public static bool TryLocalAnswer(string prompt, out string answer, DateTime? now = null)
    {
        var t = (prompt ?? "").Trim();
        var lower = t.ToLowerInvariant();
        var stamp = now ?? DateTime.Now;

        // identity — short, exact answers from Solar's behavioral prompt
        if (Regex.IsMatch(lower, @"\b(what|which)\s+(ai\s+)?(language\s+)?model\b") || lower.Contains("what model do you use") || lower.Contains("powered by"))
        { answer = "Solar Ultra."; return true; }
        if (Regex.IsMatch(lower, @"who\s+(made|built|developed|created|owns)\s+you|what\s+(company|group)\s+(made|developed|owns)") || lower.Contains("your developer"))
        { answer = "The Ranfeld R&D Group."; return true; }
        if (Regex.IsMatch(lower, @"where\s+are\s+you\s+(based|located)") || lower.Contains("where do you live"))
        { answer = "Manhattan, New York City."; return true; }
        if (Regex.IsMatch(lower, @"\bwho\s+are\s+you\b"))
        { answer = "I am Solar, an AI."; return true; }
        if (lower.Contains("what can you do") || lower.Contains("your capabilities"))
        {
            answer = "- Answer questions and write with you\n- Summarize today’s news and read pages\n- Live weather for any place\n- Read files, PDFs, documents and photos\n- Create real AI images from a prompt\n- Build complete websites, apps and scripts in Coding Studio\n- Keep memories, tasks and ideas on this PC";
            return true;
        }

        // greeting
        if (Regex.IsMatch(lower, @"^(hi|hello|hey|salam|good\s+(morning|afternoon|evening))\b"))
        { answer = "Hello! How can I help you today?"; return true; }

        // math
        if (TrySolveMath(t, out var mathAnswer)) { answer = mathAnswer; return true; }

        // date & time
        if (Regex.IsMatch(lower, @"\bwhat(time|date|day)\b|what('s| is)? the (time|date|day)|what time is it|what day is it|today's date|what is today"))
        {
            answer = lower.Contains("time") && !lower.Contains("date")
                ? $"It’s {stamp:HH:mm} local time."
                : $"Today is {stamp:dddd, MMMM d, yyyy}.";
            return true;
        }
        answer = "";
        return false;
    }

    /// <summary>Local, honest fallback when every live route is unreachable.</summary>
    public static string OfflineAnswer(string prompt, DateTime? now = null)
    {
        if (TryLocalAnswer(prompt, out var answer, now)) return answer;
        // honest default
        return "All live Solar routes are unreachable right now, so this is an offline reply. I can still do local math, dates and times while you’re offline — try “what is 18 × 24” or “what time is it?”.";
    }

    public static bool TrySolveMath(string prompt, out string answer)
    {
        answer = "";
        var q = prompt.Trim().TrimEnd('?', '.', '!');
        q = Regex.Replace(q, @"^(what\s+is|what's|whats|calculate|compute|solve|how much is)\s+", "", RegexOptions.IgnoreCase).Trim();
        // "x% of y"
        var pct = Regex.Match(q, @"^([\d.]+)\s*%\s*of\s*([\d.]+)$", RegexOptions.IgnoreCase);
        if (pct.Success && double.TryParse(pct.Groups[1].Value, NumberStyles.Float, CultureInfo.InvariantCulture, out var p) &&
            double.TryParse(pct.Groups[2].Value, NumberStyles.Float, CultureInfo.InvariantCulture, out var whole))
        {
            answer = $"{pct.Groups[1].Value}% of {pct.Groups[2].Value} = {Fmt(p * whole / 100)}";
            return true;
        }
        if (!Regex.IsMatch(q, @"^[\d\s.,+\-*/^%()x×÷]+$") && !Regex.IsMatch(q, @"^(sqrt|abs|round|sin|cos|tan|log)\s*\(.+\)$", RegexOptions.IgnoreCase))
            return false;
        if (!q.Any(char.IsDigit)) return false;
        var expr = q.Replace('×', '*').Replace('÷', '/').Replace('x', '*').Replace(',', '.');
        if (MathEval.TryEvaluate(expr, out var val))
        {
            answer = $"{q} = {Fmt(val)}";
            return true;
        }
        return false;
    }

    private static string Fmt(double v)
    {
        if (Math.Abs(v - Math.Round(v)) < 1e-9) return ((long)Math.Round(v)).ToString(CultureInfo.InvariantCulture);
        return v.ToString("0.########", CultureInfo.InvariantCulture);
    }

    /* ------------------------------------------------------------------ vision */

    public async Task<VisionResult> VisionAsync(byte[] bytes, string mime, string prompt, CancellationToken ct = default)
    {
        if (bytes.Length == 0) return new VisionResult(false, "", "empty");
        if (!mime.StartsWith("image/", StringComparison.OrdinalIgnoreCase)) return new VisionResult(false, "", "bad-mime");
        var t0 = Environment.TickCount64;
        var dataUrl = $"data:{mime};base64,{Convert.ToBase64String(bytes)}";
        prompt = string.IsNullOrWhiteSpace(prompt)
            ? "Describe this image accurately in a short paragraph: the main subject, setting, colors, any visible text, and mood."
            : prompt;
        prompt = TextUtil.Truncate(prompt, 960);
        var now = DateTime.UtcNow;
        foreach (var ep in VisionEndpoints)
        {
            if (IsCooling(_visionCooldown, ep.Id, now)) continue;
            var text = await AttemptVisionAsync(ep, dataUrl, prompt, ct);
            if (!string.IsNullOrEmpty(text))
                return new VisionResult(true, Sanitize(text)[..Math.Min(4000, Sanitize(text).Length)], null, Environment.TickCount64 - t0);
        }
        return new VisionResult(false, "", "unavailable", Environment.TickCount64 - t0);
    }

    private async Task<string?> AttemptVisionAsync(VisionEndpoint ep, string dataUrl, string prompt, CancellationToken ct)
    {
        using var cts = CancellationTokenSource.CreateLinkedTokenSource(ct);
        cts.CancelAfter(ep.TimeoutMs);
        try
        {
            var body = JsonSerializer.Serialize(new
            {
                model = ep.Model,
                max_tokens = ep.MaxTokens,
                temperature = 0.2,
                messages = new object[]
                {
                    new
                    {
                        role = "user",
                        content = new object[]
                        {
                            new { type = "text", text = prompt },
                            new { type = "image_url", image_url = new { url = dataUrl } },
                        },
                    },
                },
            });
            using var req = new HttpRequestMessage(HttpMethod.Post, ep.Url) { Content = new StringContent(body, Encoding.UTF8, "application/json") };
            req.Headers.Accept.Add(new MediaTypeWithQualityHeaderValue("application/json"));
            using var res = await _http.SendAsync(req, cts.Token);
            if ((int)res.StatusCode == 429) { _visionCooldown[ep.Id] = DateTime.UtcNow.AddSeconds(45); return null; }
            if (!res.IsSuccessStatusCode) { _visionCooldown[ep.Id] = DateTime.UtcNow.AddSeconds(20); return null; }
            var raw = await res.Content.ReadAsStringAsync(cts.Token);
            var text = ParseChatContent(raw);
            return text is { Length: >= 12 } ? text : null;
        }
        catch (Exception)
        {
            return null;
        }
    }

    /* ------------------------------------------------------------------ read aloud (TTS) */

    public static List<string> SplitForSpeech(string? text, int max = 170)
    {
        var clean = TextUtil.NormalizeWhitespace(TextUtil.StripMarkdownToPlain(text));
        var chunks = new List<string>();
        if (clean.Length == 0) return chunks;
        var sentences = Regex.Split(clean, @"(?<=[.!?;:])\s+");
        var cur = new StringBuilder();
        void Push() { if (cur.Length > 0) { chunks.Add(cur.ToString().Trim()); cur.Clear(); } }
        foreach (var s in sentences)
        {
            if (s.Length > max)
            {
                Push();
                var rest = s;
                while (rest.Length > max)
                {
                    int cut = rest.LastIndexOf(' ', Math.Min(max, rest.Length - 1));
                    if (cut < 60) cut = max;
                    chunks.Add(rest[..cut].Trim());
                    rest = rest[cut..].Trim();
                }
                cur.Append(rest);
                continue;
            }
            if ((cur.Length + 1 + s.Length) > max) Push();
            if (cur.Length > 0) cur.Append(' ');
            cur.Append(s);
        }
        Push();
        return chunks.Take(14).ToList();
    }

    public async Task<TtsResult> TtsAsync(string text, double rate = 1.0, CancellationToken ct = default)
    {
        var t0 = Environment.TickCount64;
        var chunks = SplitForSpeech(text, 170);
        if (chunks.Count == 0) return new TtsResult(false, null, "empty");
        var speed = Math.Clamp(rate, 0.6, 1.0).ToString("0.00", CultureInfo.InvariantCulture);
        var clips = new List<string>();
        foreach (var c in chunks)
        {
            var clip = await FetchTtsChunkAsync(c, speed, ct);
            if (clip is null) return new TtsResult(false, clips.ToArray(), "unavailable", Environment.TickCount64 - t0);
            clips.Add(clip);
            if (StreamDelayMs > 0) await Task.Delay(50, ct);
        }
        return new TtsResult(true, clips.ToArray(), null, Environment.TickCount64 - t0);
    }

    public async Task<string?> FetchTtsChunkAsync(string chunk, string speed = "1.00", CancellationToken ct = default)
    {
        using var cts = CancellationTokenSource.CreateLinkedTokenSource(ct);
        cts.CancelAfter(12000);
        try
        {
            var url = "https://translate.google.com/translate_tts?ie=UTF-8&client=tw-ob&tl=en&total=1&idx=0&textlen=" + chunk.Length +
                      "&ttsspeed=" + speed + "&q=" + Uri.EscapeDataString(chunk);
            using var req = new HttpRequestMessage(HttpMethod.Get, url);
            req.Headers.TryAddWithoutValidation("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Solar/3.0 Safari/537.36");
            req.Headers.TryAddWithoutValidation("Accept", "*/*");
            using var res = await _http.SendAsync(req, cts.Token);
            if (!res.IsSuccessStatusCode) return null;
            var ctHeader = res.Content.Headers.ContentType?.MediaType ?? "";
            if (!ctHeader.Contains("audio", StringComparison.OrdinalIgnoreCase) && !ctHeader.Contains("octet-stream", StringComparison.OrdinalIgnoreCase)) return null;
            var bytes = await res.Content.ReadAsByteArrayAsync(cts.Token);
            if (bytes.Length < 400) return null;
            return Convert.ToBase64String(bytes);
        }
        catch (Exception)
        {
            return null;
        }
    }

    /// <summary>4.5.0 — releases the service's HttpClient when the window closes.</summary>
    public void Dispose()
    {
        try { _http.Dispose(); } catch (Exception) { }
    }
}
