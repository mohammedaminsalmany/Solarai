using System.Globalization;
using System.Net;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using SkiaSharp;

namespace Solar.Core.Services;

/// <summary>Result of one real AI image generation attempt. Bytes are always a raster image (PNG / JPEG / WebP) — never SVG or text.</summary>
public sealed record GeneratedImageResult(bool Ok, byte[]? Bytes = null, string Mime = "", int Width = 0, int Height = 0, string Route = "", string? Error = null, long Ms = 0);

/// <summary>Stores generated raster images on disk so chat history stays light and images survive restarts.</summary>
public static class ImageStore
{
    public static string Save(string messageId, byte[] bytes, string mime)
    {
        Directory.CreateDirectory(AppPaths.ImagesDir);
        var ext = mime switch
        {
            "image/png" => "png",
            "image/webp" => "webp",
            _ => "jpg",
        };
        var safe = Regex.Replace(string.IsNullOrWhiteSpace(messageId) ? Guid.NewGuid().ToString("N") : messageId, @"[^\w\-]", "_");
        var path = Path.Combine(AppPaths.ImagesDir, $"solar-image-{safe}.{ext}");
        File.WriteAllBytes(path, bytes);
        return path;
    }

    /// <summary>Reads bytes back from a "file:&lt;path&gt;" marker or a data:image/... URL.</summary>
    public static byte[]? ReadBytes(string? markup)
    {
        if (string.IsNullOrWhiteSpace(markup)) return null;
        var m = markup.Trim();
        try
        {
            if (m.StartsWith("data:image", StringComparison.OrdinalIgnoreCase))
            {
                var comma = m.IndexOf(',');
                if (comma <= 0) return null;
                return Convert.FromBase64String(m[(comma + 1)..]);
            }
            if (m.StartsWith("file:", StringComparison.OrdinalIgnoreCase))
            {
                var path = m[5..];
                return File.Exists(path) ? File.ReadAllBytes(path) : null;
            }
        }
        catch (Exception) { }
        return null;
    }

    public static string SuggestFileName(string? prompt, string mime)
    {
        var ext = mime == "image/png" ? "png" : mime == "image/webp" ? "webp" : "jpg";
        var words = Regex.Replace((prompt ?? "").ToLowerInvariant(), @"[^a-z0-9\s]", " ");
        words = Regex.Replace(words, @"\s+", "-").Trim('-');
        if (words.Length > 40) words = words[..40].Trim('-');
        if (words.Length == 0) words = "solar-image";
        return $"{words}.{ext}";
    }
}

/// <summary>
/// Solar 4.2.0 — real AI raster image generation (no SVG). Walks a chain of keyless, watermark-free
/// endpoints and returns the first valid PNG / JPEG / WebP of at least 512 px per side:
///   1. hf          — anonymous Gradio Spaces (Z-Image-Turbo → official Z-Image-Turbo → FLUX.1-schnell)
///   2. ovh         — anonymous OpenAI-compatible SDXL endpoint (1024 px b64 PNG)
///   3. pollinations— image.pollinations.ai direct prompt URL (JPEG; 1 image / 45 s per network)
///   4. raphael     — guest 640 px WebP endpoint (2 anonymous images / day)
///   5. nebula      — queued 1024 px job API
/// Provider and model names never leave this service (diagnostics only).
/// </summary>
public sealed class ImageEngine : IDisposable
{
    public const int MinSide = 512;
    public const int MaxImageBytes = 12_000_000;
    public const int MaxPromptChars = 700;
    public const string CreatingLabel = "Creating image…";

    /// <summary>Route order (diagnostics/tests only — never surfaced in the UI).</summary>
    public static readonly string[] Routes = { "hf", "ovh", "pollinations", "raphael", "nebula" };

    private const string HfZImageBase = "https://mrfakename-z-image-turbo.hf.space";
    private const string HfZImageApi = "generate_image";
    private const string HfTongyiBase = "https://tongyi-mai-z-image-turbo.hf.space";
    private const string HfTongyiApi = "generate";
    private const string HfFluxBase = "https://black-forest-labs-flux-1-schnell.hf.space";
    private const string HfFluxApi = "infer";
    private const string OvhUrl = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/images/generations";
    private const string OvhModel = "stabilityai/stable-diffusion-xl-base-1.0";
    private const string PollinationsBase = "https://image.pollinations.ai/prompt/";
    private const string RaphaelBase = "https://raphael.app";
    private const string RaphaelUrl = "https://raphael.app/api/generate-image";
    private const string NebulaBase = "https://nebula.thetempleofdoom.com/api/v1";

    private const string UserAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Solar-Desktop/4.2";
    private const int HfPostTimeoutMs = 20_000;
    private const int HfWaitTimeoutMs = 55_000;
    private const int OvhTimeoutMs = 55_000;
    private const int PollinationsTimeoutMs = 60_000;
    private const int RaphaelTimeoutMs = 95_000;
    private const int NebulaSubmitTimeoutMs = 45_000;
    private const int DownloadTimeoutMs = 45_000;

    private readonly HttpClient _http;
    private readonly Dictionary<string, DateTime> _cooldown = new();

    /// <summary>Total time budget for one GenerateAsync call across all routes.</summary>
    public int TotalBudgetMs { get; set; } = 180_000;

    /// <summary>4.6.0 — diagnostics log written for every attempt: %LOCALAPPDATA%\Solar\image-gen.log on Windows.</summary>
    public static string LogPath
    {
        get
        {
            try
            {
                var dir = Path.GetDirectoryName(CrashLog.LogPath);
                return Path.Combine(string.IsNullOrEmpty(dir) ? AppPaths.DataDir : dir!, "image-gen.log");
            }
            catch (Exception) { return Path.Combine(AppPaths.DataDir, "image-gen.log"); }
        }
    }

    private readonly List<string> _diag = new();
    private string? _failureSummary;

    /// <summary>4.6.0 — the lines logged by the last GenerateAsync call (diagnostics / tests).</summary>
    public IReadOnlyList<string> LastDiagnostics { get { lock (_diag) return _diag.ToArray(); } }

    /// <summary>4.6.0 — short per-route failure summary of the last failed call (e.g. "hf: timeout · ovh: http 429").</summary>
    public string LastFailureSummary => _failureSummary ?? "";

    private void Diag(string line)
    {
        var stamped = $"[{DateTime.Now:HH:mm:ss}] {line}";
        lock (_diag) _diag.Add(stamped);
        try
        {
            var path = LogPath;
            var dir = Path.GetDirectoryName(path);
            if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
            try
            {
                var info = new FileInfo(path);
                if (info.Exists && info.Length > 256 * 1024) File.WriteAllText(path, "");
            }
            catch (Exception) { }
            File.AppendAllText(path, stamped + Environment.NewLine, Encoding.UTF8);
        }
        catch (Exception) { }
    }

    public ImageEngine(HttpMessageHandler? handler = null)
    {
        if (handler is null)
        {
            var h = HttpUtil.CreateHandler(TimeSpan.FromSeconds(10));
            h.AutomaticDecompression = DecompressionMethods.GZip | DecompressionMethods.Deflate | DecompressionMethods.Brotli;
            _http = new HttpClient(h) { Timeout = Timeout.InfiniteTimeSpan };
        }
        else
        {
            _http = new HttpClient(handler) { Timeout = Timeout.InfiniteTimeSpan };
        }
        _http.DefaultRequestHeaders.UserAgent.ParseAdd(UserAgent);
    }

    /* ------------------------------------------------------------------ intent + prompt */

    private static readonly Regex CommandStartRx = new(
        @"(?i)^\s*(?:please\s+|hey\s+solar[,:]?\s+|solar[,:]?\s+|can\s+you\s+|could\s+you\s+|would\s+you\s+|will\s+you\s+|i\s+want\s+you\s+to\s+|i'?d\s+like\s+you\s+to\s+)?(?:generate|create|make|draw|design|sketch|paint|produce|render|illustrate|imagine|show\s+me|give\s+me|build)\b",
        RegexOptions.Compiled);

    private static readonly Regex DrawStartRx = new(
        @"(?i)^\s*(?:please\s+|hey\s+solar[,:]?\s+|solar[,:]?\s+|can\s+you\s+|could\s+you\s+|would\s+you\s+)?(?:draw|sketch|paint|illustrate)\b",
        RegexOptions.Compiled);

    private static readonly Regex ImageNounRx = new(
        @"(?i)\b(image|images|picture|pictures|photo|photos|photograph|photograph[s]?|photorealistic|illustration|illustrations|artwork|art|painting|drawing|sketch|poster|wallpaper|portrait|landscape|logo|emblem|icon|rendering|graphic|concept\s+art|scene)\b",
        RegexOptions.Compiled);

    private static readonly Regex QuestionRx = new(
        @"(?i)\b(describe|explain|analy[sz]e|read|translate|summari[sz]e|what('s|\s+is)\s+in|what\s+does|ocr|extract\s+text|how\s+do\s+i|how\s+to)\b",
        RegexOptions.Compiled);

    /// <summary>
    /// True when a chat message asks Solar to create a picture ("generate an image…", "create a picture…",
    /// "draw a cat…", "make a photo of…", "show me an illustration of…"). Image prompts — including
    /// ones that mention SVG — are answered with a REAL AI raster image, never SVG markup.
    /// </summary>
    public static bool IsImageIntent(string? prompt)
    {
        var t = (prompt ?? "").Trim();
        if (t.Length == 0) return false;
        if (t.StartsWith("/search ", StringComparison.OrdinalIgnoreCase)) return false;
        // Questions about an existing attachment or how to do something are regular chat
        if (QuestionRx.IsMatch(t)) return false;
        if (DrawStartRx.IsMatch(t)) return true;
        if (CommandStartRx.IsMatch(t) && ImageNounRx.IsMatch(t)) return true;
        if (Regex.IsMatch(t, @"(?i)^\s*(?:a|an)\s+(?:photo|photograph|picture|image|painting|drawing|illustration)\s+of\b")) return true;
        if (Regex.IsMatch(t, @"(?i)\b(show\s+me|give\s+me|imagine)\b.*\b(photo|photograph|picture|image|painting|drawing|illustration|artwork|wallpaper)\b")) return true;
        return false;
    }

    /// <summary>Turns a chat request into a crisp image prompt: strips the command, article, medium words and any "svg"/"vector" tokens.</summary>
    public static string CleanImagePrompt(string? prompt)
    {
        var original = Regex.Replace((prompt ?? "").Trim(), @"\s+", " ");
        if (original.Length == 0) return "";
        var t = original;
        t = Regex.Replace(t, @"(?i)^\s*(?:please\s+|hey\s+solar[,:]?\s+|solar[,:]?\s+|can\s+you\s+|could\s+you\s+|would\s+you\s+|will\s+you\s+|i\s+want\s+you\s+to\s+|i'?d\s+like\s+you\s+to\s+)", "");
        t = Regex.Replace(t, @"(?i)^(?:generate|create|make|draw|design|sketch|paint|produce|render|illustrate|imagine|show\s+me|give\s+me|build)\b[\s,:-]*", "");
        t = Regex.Replace(t, @"(?i)^(?:(?:me|us)\s+)?(?:(?:a|an|the)\s+)?(?:(?:real|realistic|photorealistic|high[- ]quality|high[- ]res|hd|4k|ai|digital|detailed|happy|little|small|big|large|cute|beautiful|calm|simple|modern|minimal|svg|vector)\s+)*(?:image|images|picture|pictures|photo|photos|photograph|illustration|artwork|painting|drawing|sketch|poster|wallpaper|portrait|render|rendering|graphic|icon|logo|emblem)?\s*(?:of|for|about|showing|with|depicting)?\s*", "");
        t = Regex.Replace(t, @"(?i)\b(svg|vector\s+graphic|vector\s+art|vector)\b", "");
        t = Regex.Replace(t, @"\s+", " ").Trim().Trim('"', '“', '”', '‘', '’', '\'', '.', ',', ';');
        if (t.Length == 0) t = Regex.Replace(Regex.Replace(original, @"(?i)\b(svg|vector)\b", ""), @"\s+", " ").Trim();
        if (t.Length == 0) t = original;
        return t.Length > MaxPromptChars ? t[..MaxPromptChars].Trim() : t;
    }

    /* ------------------------------------------------------------------ bytes validation */

    /// <summary>Sniffs a raster image by magic bytes. Returns null for HTML, JSON, SVG text, etc.</summary>
    public static string? SniffMime(byte[]? b)
    {
        if (b is null || b.Length < 16) return null;
        if (b[0] == 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47 && b[4] == 0x0D && b[5] == 0x0A && b[6] == 0x1A && b[7] == 0x0A) return "image/png";
        if (b[0] == 0xFF && b[1] == 0xD8 && b[2] == 0xFF) return "image/jpeg";
        if (b[0] == (byte)'R' && b[1] == (byte)'I' && b[2] == (byte)'F' && b[3] == (byte)'F' && b[8] == (byte)'W' && b[9] == (byte)'E' && b[10] == (byte)'B' && b[11] == (byte)'P') return "image/webp";
        return null;
    }

    public static bool TryReadDimensions(byte[] bytes, out int width, out int height)
    {
        width = height = 0;
        try
        {
            using var bmp = SKBitmap.Decode(bytes);
            if (bmp is null) return false;
            width = bmp.Width;
            height = bmp.Height;
            return width > 0 && height > 0;
        }
        catch (Exception)
        {
            return false;
        }
    }

    /// <summary>Validates real raster image bytes: known magic, 1 KB–12 MB, both sides ≥ 512 px. Rejects SVG/text with null.</summary>
    public static GeneratedImageResult? ValidateImageBytes(byte[]? bytes, string route)
    {
        if (bytes is null || bytes.Length < 1024 || bytes.Length > MaxImageBytes) return null;
        var mime = SniffMime(bytes);
        if (mime is null) return null;
        if (!TryReadDimensions(bytes, out var w, out var h)) return null;
        if (w < MinSide || h < MinSide) return null;
        return new GeneratedImageResult(true, bytes, mime, w, h, route);
    }

    /* ------------------------------------------------------------------ parsers (pure, unit-tested) */

    /// <summary>Pulls the finished image URL out of a Gradio SSE reply — only the data line after `event: complete`.</summary>
    public static string? GradioImageUrlFromSse(string? sse)
    {
        if (string.IsNullOrWhiteSpace(sse)) return null;
        bool complete = false;
        foreach (var raw in sse.Split('\n'))
        {
            var line = raw.Trim();
            if (line.StartsWith("event:", StringComparison.Ordinal))
            {
                complete = line[6..].Trim() == "complete";
                continue;
            }
            if (!complete || !line.StartsWith("data:", StringComparison.Ordinal)) continue;
            var data = line[5..].Trim();
            var url = FirstImageUrl(data);
            if (!string.IsNullOrEmpty(url)) return url;
        }
        // Some spaces answer a plain JSON body (no SSE event framing)
        return FirstImageUrl(sse);
    }

    private static string? FirstImageUrl(string body)
    {
        if (string.IsNullOrWhiteSpace(body)) return null;
        try
        {
            using var doc = JsonDocument.Parse(body);
            var fromJson = JsonFirstImageUrl(doc.RootElement);
            if (!string.IsNullOrEmpty(fromJson)) return fromJson;
        }
        catch (JsonException) { }
        var m = Regex.Match(body, @"""url""\s*:\s*""(https?://[^""]+)""");
        if (m.Success) return m.Groups[1].Value.Replace("\\u0026", "&");
        m = Regex.Match(body, @"""(https?://[^""\s]*(?:/gradio_api/file=|\.(?:png|jpe?g|webp))[^""\s]*)""", RegexOptions.IgnoreCase);
        if (m.Success) return m.Groups[1].Value.Replace("\\u0026", "&");
        return null;
    }

    private static string? JsonFirstImageUrl(JsonElement el)
    {
        switch (el.ValueKind)
        {
            case JsonValueKind.String:
            {
                var s = (el.GetString() ?? "").Trim();
                if ((s.StartsWith("http://", StringComparison.OrdinalIgnoreCase) || s.StartsWith("https://", StringComparison.OrdinalIgnoreCase)) &&
                    (s.Contains("/gradio_api/file=", StringComparison.OrdinalIgnoreCase) || Regex.IsMatch(s, @"\.(png|jpe?g|webp)(\?|$)", RegexOptions.IgnoreCase)))
                    return s;
                return null;
            }
            case JsonValueKind.Object:
                foreach (var p in el.EnumerateObject())
                {
                    if (p.NameEquals("url") && p.Value.ValueKind == JsonValueKind.String)
                    {
                        var u = p.Value.GetString() ?? "";
                        if (u.StartsWith("http://", StringComparison.OrdinalIgnoreCase) || u.StartsWith("https://", StringComparison.OrdinalIgnoreCase)) return u;
                    }
                    var nested = JsonFirstImageUrl(p.Value);
                    if (!string.IsNullOrEmpty(nested)) return nested;
                }
                return null;
            case JsonValueKind.Array:
                foreach (var item in el.EnumerateArray())
                {
                    var nested = JsonFirstImageUrl(item);
                    if (!string.IsNullOrEmpty(nested)) return nested;
                }
                return null;
            default:
                return null;
        }
    }

    public static string? RaphaelImageUrl(string? body)
    {
        if (string.IsNullOrWhiteSpace(body)) return null;
        var m = Regex.Match(body, @"""url""\s*:\s*""([^""]+)""");
        if (!m.Success) return null;
        var raw = m.Groups[1].Value.Replace("\\/", "/").Trim();
        if (raw.Length == 0) return null;
        if (raw.StartsWith("http://", StringComparison.OrdinalIgnoreCase) || raw.StartsWith("https://", StringComparison.OrdinalIgnoreCase)) return raw;
        return RaphaelBase + (raw.StartsWith("/") ? raw : "/" + raw);
    }

    /// <summary>Maps a prompt to one of Nebula's accepted presets.</summary>
    public static string NebulaPreset(string prompt)
    {
        var l = (prompt ?? "").ToLowerInvariant();
        if (Regex.IsMatch(l, @"\b(portrait|headshot|selfie|face|avatar)\b")) return "portrait";
        if (Regex.IsMatch(l, @"\b(people|group|family|crowd|friends)\b")) return "people_detail";
        if (Regex.IsMatch(l, @"\b(sign|logo|text|lettering|typography|banner|title)\b")) return "sign_text";
        if (Regex.IsMatch(l, @"\b(food|pizza|burger|cake|meal|dish|recipe|fruit|coffee)\b")) return "food";
        if (Regex.IsMatch(l, @"\b(product|bottle|packshot|shoe|watch|phone)\b")) return "product";
        if (Regex.IsMatch(l, @"\b(news|press|editorial|headline)\b")) return "news_hero";
        if (Regex.IsMatch(l, @"\b(illustration|cartoon|anime|drawing|painting|sketch|art|artwork|watercolor)\b")) return "art";
        if (Regex.IsMatch(l, @"\b(illustrat|diagram|infographic)\b")) return "illustration";
        return "photo";
    }

    /// <summary>Parses the retry hint out of a rate-limit answer ("Retry after 36s") or Retry-After header value.</summary>
    public static int RetryAfterSeconds(string? header, string? body)
    {
        if (!string.IsNullOrWhiteSpace(header) && int.TryParse(header.Trim(), NumberStyles.Integer, CultureInfo.InvariantCulture, out var h) && h > 0) return h;
        var raw = body ?? "";
        var m = Regex.Match(raw, @"(?i)retry\s+after\s+(\d+)\s*s");
        if (m.Success && int.TryParse(m.Groups[1].Value, out var s) && s > 0) return s;
        return 0;
    }

    /* ------------------------------------------------------------------ generation */

    /// <summary>Walks the keyless raster image routes in order and returns the first valid PNG/JPEG/WebP.</summary>
    public async Task<GeneratedImageResult> GenerateAsync(string prompt, Action<string>? onStatus = null, CancellationToken ct = default)
    {
        var t0 = Environment.TickCount64;
        _failureSummary = null;
        lock (_diag) _diag.Clear();
        lock (_routeNote) _routeNote.Clear();
        onStatus?.Invoke(CreatingLabel);
        var original = (prompt ?? "").Trim();
        if (original.Length == 0) return new GeneratedImageResult(false, Error: "empty", Ms: 0);
        var cleaned = CleanImagePrompt(original);
        var deadline = DateTime.UtcNow.AddMilliseconds(Math.Max(5_000, TotalBudgetMs));
        var seed = Math.Abs(HashCode.Combine(cleaned, Environment.TickCount)) % 1_000_000 + 1;
        Diag($"start · prompt=\"{TextUtil.Truncate(cleaned, 120)}\" · budget {TotalBudgetMs} ms · {RuntimeInformation.OSDescription}");

        var chain = new (string Id, Func<string, int, DateTime, CancellationToken, Task<GeneratedImageResult?>> Run)[]
        {
            ("hf", HfImageAsync),
            ("ovh", OvhImageAsync),
            ("pollinations", PollinationsImageAsync),
            ("raphael", RaphaelImageAsync),
            ("nebula", NebulaImageAsync),
        };

        var failed = new List<string>();
        foreach (var (id, run) in chain)
        {
            if (ct.IsCancellationRequested) { Diag("cancelled by user"); failed.Add("cancelled"); break; }
            if (DateTime.UtcNow >= deadline) { Diag("budget exhausted before " + id); failed.Add("budget"); break; }
            if (IsCooling(id)) { Diag($"{id}: skipped (cooling down)"); failed.Add(id + ":cooling"); continue; }
            var rt0 = Environment.TickCount64;
            GeneratedImageResult? res = null;
            string? exNote = null;
            try
            {
                res = await run(cleaned, seed, deadline, ct).ConfigureAwait(false);
            }
            catch (OperationCanceledException) when (ct.IsCancellationRequested)
            {
                Diag(id + ": cancelled");
                failed.Add(id + ":cancelled");
                break;
            }
            catch (Exception ex)
            {
                exNote = ex.GetType().Name + ": " + ex.Message;
                Diag($"{id}: exception {exNote}");
                res = null;
            }
            long ms = Environment.TickCount64 - rt0;
            if (res is { Ok: true })
            {
                Diag($"result: OK route={id} {res.Mime} {res.Width}x{res.Height} {res.Bytes?.Length ?? 0} bytes in {ms} ms (total {Environment.TickCount64 - t0} ms)");
                return res with { Ms = Environment.TickCount64 - t0 };
            }
            string why;
            if (exNote is not null) why = exNote;
            else if (_routeNote.TryGetValue(id, out var note)) why = note;
            else why = "no image";
            Diag($"{id}: failed after {ms} ms — {why}");
            failed.Add($"{id}: {why}");
        }
        _failureSummary = failed.Count == 0 ? "no route available" : string.Join(" · ", failed);
        Diag("result: FAILED — " + _failureSummary);
        return new GeneratedImageResult(false, Error: "unavailable", Ms: Environment.TickCount64 - t0);
    }

    private readonly Dictionary<string, string> _routeNote = new();

    private void Note(string route, string note)
    {
        lock (_routeNote) _routeNote[route] = note;
    }

    private bool IsCooling(string id) { lock (_cooldown) return _cooldown.TryGetValue(id, out var until) && until > DateTime.UtcNow; }

    private void Cool(string id, int seconds)
    {
        if (seconds <= 0) return;
        var until = DateTime.UtcNow.AddSeconds(Math.Min(seconds, 86_400));
        // 6.1.0 — cooldown map is thread-safe (two chats can generate images at the same time).
        lock (_cooldown)
            if (!_cooldown.TryGetValue(id, out var cur) || until > cur) _cooldown[id] = until;
    }

    private static int RemainingMs(DateTime deadline) => (int)Math.Max(1, (deadline - DateTime.UtcNow).TotalMilliseconds);

    private async Task<GeneratedImageResult?> DownloadAndValidateAsync(string url, string route, CancellationToken ct)
    {
        using var cts = CancellationTokenSource.CreateLinkedTokenSource(ct);
        cts.CancelAfter(Math.Min(DownloadTimeoutMs, TotalBudgetMs));
        using var req = new HttpRequestMessage(HttpMethod.Get, url);
        req.Headers.Accept.ParseAdd("image/*,*/*;q=0.8");
        using var res = await _http.SendAsync(req, HttpCompletionOption.ResponseContentRead, cts.Token).ConfigureAwait(false);
        if (!res.IsSuccessStatusCode) return null;
        var bytes = await res.Content.ReadAsByteArrayAsync(cts.Token).ConfigureAwait(false);
        return ValidateImageBytes(bytes, route);
    }

    /* ---------- 1) Hugging Face anonymous Gradio Spaces ---------- */

    private async Task<GeneratedImageResult?> HfImageAsync(string prompt, int seed, DateTime deadline, CancellationToken ct)
    {
        if (IsCooling("hf")) { Note("hf", "cooling down"); return null; }
        // 4.6.0 — one cooldown per Space: an exhausted ZeroGPU quota on one Space never disables the others.
        var spaces = new (string Key, string Base, string Api, object[] Data, int WaitMs)[]
        {
            ("hf:zimage", HfZImageBase, HfZImageApi, new object[] { prompt, 1024, 1024, 9, seed % 1000, true }, HfWaitTimeoutMs),
            ("hf:tongyi", HfTongyiBase, HfTongyiApi, new object[] { prompt, "1024x1024 ( 1:1 )", seed % 1000, 8, 3.0, true, Array.Empty<object>() }, HfWaitTimeoutMs),
            ("hf:flux", HfFluxBase, HfFluxApi, new object[] { prompt, 0, true, 1024, 1024, 4 }, 30_000),
        };
        var notes = new List<string>();
        foreach (var (key, spaceBase, api, data, waitMs) in spaces)
        {
            if (ct.IsCancellationRequested || DateTime.UtcNow >= deadline) break;
            if (IsCooling(key)) { notes.Add(key + " cooling"); continue; }
            var attempt = await HfSpaceGenerateAsync(key, spaceBase, api, data, waitMs, deadline, ct).ConfigureAwait(false);
            if (attempt.Result is not null) return attempt.Result;
            if (attempt.QuotaExceeded) { Cool(key, 30 * 60); notes.Add(key + " quota"); }
            else notes.Add(key + " " + (attempt.Note ?? "no image"));
            if (attempt.QuotaExceeded) Note("hf", string.Join(", ", notes.Skip(notes.Count - 1)));
        }
        if (notes.Count > 0) Note("hf", string.Join(", ", notes));
        return null;
    }

    private async Task<(GeneratedImageResult? Result, bool QuotaExceeded, string? Note)> HfSpaceGenerateAsync(string spaceKey, string spaceBase, string api, object[] data, int waitMs, DateTime deadline, CancellationToken ct)
    {
        var callUrl = $"{spaceBase}/gradio_api/call/{api}";
        try
        {
            string eventId = "";
            using (var cts = CancellationTokenSource.CreateLinkedTokenSource(ct))
            {
                cts.CancelAfter(Math.Min(HfPostTimeoutMs, RemainingMs(deadline)));
                var body = JsonSerializer.Serialize(new { data });
                using var req = new HttpRequestMessage(HttpMethod.Post, callUrl) { Content = new StringContent(body, Encoding.UTF8, "application/json") };
                req.Headers.Accept.ParseAdd("application/json");
                using var res = await _http.SendAsync(req, cts.Token).ConfigureAwait(false);
                var raw = await res.Content.ReadAsStringAsync(cts.Token).ConfigureAwait(false);
                if ((int)res.StatusCode == 429) return (null, true, "quota");
                if (!res.IsSuccessStatusCode) return (null, Regex.IsMatch(raw, @"(?i)(quota|zerogpu|exceeded|limit)"), "http " + (int)res.StatusCode);
                try
                {
                    using var doc = JsonDocument.Parse(raw);
                    if (doc.RootElement.TryGetProperty("event_id", out var eid)) eventId = eid.GetString() ?? "";
                }
                catch (JsonException) { }
                if (eventId.Length == 0)
                {
                    var direct = GradioImageUrlFromSse(raw);
                    if (direct is not null) return (await DownloadAndValidateAsync(direct, "hf", ct).ConfigureAwait(false), false, direct);
                    if (Regex.IsMatch(raw, @"(?i)(quota|zerogpu|exceeded|limit)")) return (null, true, "quota");
                }
            }
            if (eventId.Length == 0) return (null, false, "no event id");

            string sse;
            using (var cts = CancellationTokenSource.CreateLinkedTokenSource(ct))
            {
                cts.CancelAfter(Math.Min(waitMs, RemainingMs(deadline)));
                using var req = new HttpRequestMessage(HttpMethod.Get, $"{callUrl}/{eventId}");
                req.Headers.Accept.ParseAdd("text/event-stream");
                using var res = await _http.SendAsync(req, cts.Token).ConfigureAwait(false);
                if (!res.IsSuccessStatusCode) return (null, false, "sse http " + (int)res.StatusCode);
                sse = await res.Content.ReadAsStringAsync(cts.Token).ConfigureAwait(false);
            }
            var url = GradioImageUrlFromSse(sse);
            if (url is null)
            {
                var quota = Regex.IsMatch(sse, @"(?i)(quota|zerogpu|exceeded|limit)");
                Diag($"{spaceKey}: SSE without image — {TextUtil.Truncate(sse.Replace("\n", " ").Replace("\r", ""), 160)}");
                return (null, quota, quota ? "quota" : (sse.Contains("event: error") ? "space error" : "no image url"));
            }
            var dl = await DownloadAndValidateAsync(url, "hf", ct).ConfigureAwait(false);
            return (dl, false, dl is null ? "download rejected" : null);
        }
        catch (OperationCanceledException) when (ct.IsCancellationRequested) { throw; }
        catch (OperationCanceledException)
        {
            Diag($"{spaceKey}: timed out waiting for the image");
            return (null, false, "timeout");
        }
        catch (Exception ex)
        {
            Diag($"{spaceKey}: {ex.GetType().Name}: {ex.Message}");
            return (null, false, ex.GetType().Name);
        }
    }

    /* ---------- 2) anonymous OpenAI-compatible SDXL endpoint ---------- */

    private async Task<GeneratedImageResult?> OvhImageAsync(string prompt, int seed, DateTime deadline, CancellationToken ct)
    {
        if (IsCooling("ovh")) return null;
        for (int attempt = 1; attempt <= 2; attempt++)
        {
            if (ct.IsCancellationRequested || DateTime.UtcNow >= deadline) return null;
            try
            {
                using var cts = CancellationTokenSource.CreateLinkedTokenSource(ct);
                cts.CancelAfter(Math.Min(OvhTimeoutMs, RemainingMs(deadline)));
                var body = JsonSerializer.Serialize(new
                {
                    model = OvhModel,
                    prompt,
                    size = "1024x1024",
                    n = 1,
                    response_format = "b64_json",
                });
                using var req = new HttpRequestMessage(HttpMethod.Post, OvhUrl) { Content = new StringContent(body, Encoding.UTF8, "application/json") };
                req.Headers.Accept.ParseAdd("application/json");
                using var res = await _http.SendAsync(req, cts.Token).ConfigureAwait(false);
                var raw = await res.Content.ReadAsStringAsync(cts.Token).ConfigureAwait(false);
                if ((int)res.StatusCode == 429)
                {
                    var wait = RetryAfterSeconds(res.Headers.RetryAfter?.ToString(), raw);
                    Cool("ovh", wait > 0 ? wait : 30 * 60);
                    Note("ovh", "rate limited (429)");
                    Diag("ovh: 429 — " + TextUtil.Truncate(raw.Replace("\n", " "), 160));
                    return null;
                }
                if (!res.IsSuccessStatusCode)
                {
                    Diag($"ovh: http {(int)res.StatusCode} — {TextUtil.Truncate(raw.Replace("\n", " "), 160)}");
                    if ((int)res.StatusCode >= 500) continue;
                    Cool("ovh", 5 * 60);
                    Note("ovh", "http " + (int)res.StatusCode);
                    return null;
                }
                try
                {
                    using var doc = JsonDocument.Parse(raw);
                    if (doc.RootElement.TryGetProperty("data", out var arr) && arr.ValueKind == JsonValueKind.Array && arr.GetArrayLength() > 0 &&
                        arr[0].TryGetProperty("b64_json", out var b64) && b64.ValueKind == JsonValueKind.String)
                    {
                        var bytes = Convert.FromBase64String(b64.GetString() ?? "");
                        var valid = ValidateImageBytes(bytes, "ovh");
                        if (valid is not null) return valid;
                    }
                }
                catch (Exception ex) { Diag("ovh: parse " + ex.Message); }
                Note("ovh", "rejected image data");
                if (attempt == 1) await Task.Delay(1200, ct).ConfigureAwait(false);
            }
            catch (OperationCanceledException) when (ct.IsCancellationRequested) { throw; }
            catch (OperationCanceledException)
            {
                Diag("ovh: timed out");
                Note("ovh", "timeout");
                if (attempt == 1) await Task.Delay(1200, ct).ConfigureAwait(false);
            }
            catch (Exception ex)
            {
                Diag($"ovh: {ex.GetType().Name}: {ex.Message}");
                Note("ovh", ex.GetType().Name);
                if (attempt == 1) await Task.Delay(1200, ct).ConfigureAwait(false);
            }
        }
        if (!_routeNote.ContainsKey("ovh")) Note("ovh", "no image");
        return null;
    }

    /* ---------- 3) image.pollinations.ai direct URL ---------- */

    private async Task<GeneratedImageResult?> PollinationsImageAsync(string prompt, int seed, DateTime deadline, CancellationToken ct)
    {
        if (IsCooling("pollinations")) { Note("pollinations", "cooling down"); return null; }
        // 4.6.0 — one polite retry when the service answers 503 (busy) before falling through.
        for (int attempt = 1; attempt <= 2; attempt++)
        {
            try
            {
                var url = $"{PollinationsBase}{Uri.EscapeDataString(prompt)}?width=1024&height=1024&nologo=true&seed={seed + attempt - 1}";
                using var cts = CancellationTokenSource.CreateLinkedTokenSource(ct);
                cts.CancelAfter(Math.Min(PollinationsTimeoutMs, RemainingMs(deadline)));
                using var req = new HttpRequestMessage(HttpMethod.Get, url);
                req.Headers.Accept.ParseAdd("image/jpeg,image/png,image/webp,image/*;q=0.8");
                using var res = await _http.SendAsync(req, cts.Token).ConfigureAwait(false);
                var media = res.Content.Headers.ContentType?.MediaType ?? "";
                if (!res.IsSuccessStatusCode)
                {
                    var raw = "";
                    try { raw = await res.Content.ReadAsStringAsync(cts.Token).ConfigureAwait(false); } catch (Exception) { }
                    Diag($"pollinations: http {(int)res.StatusCode} attempt {attempt} — {TextUtil.Truncate(raw.Replace("\n", " "), 140)}");
                    if ((int)res.StatusCode is 402 or 429)
                    {
                        var wait = RetryAfterSeconds(res.Headers.RetryAfter?.ToString(), raw);
                        Cool("pollinations", wait > 0 ? wait + 1 : 60);
                        Note("pollinations", "rate limited (" + (int)res.StatusCode + ")");
                        return null;
                    }
                    if ((int)res.StatusCode >= 500 && attempt == 1 && DateTime.UtcNow.AddSeconds(4) < deadline)
                    {
                        await Task.Delay(2500, ct).ConfigureAwait(false);
                        continue;
                    }
                    Note("pollinations", "http " + (int)res.StatusCode);
                    return null;
                }
                if (!media.StartsWith("image/", StringComparison.OrdinalIgnoreCase)) { Note("pollinations", "not an image (" + media + ")"); return null; }
                var bytes = await res.Content.ReadAsByteArrayAsync(cts.Token).ConfigureAwait(false);
                var valid = ValidateImageBytes(bytes, "pollinations");
                if (valid is null) { Diag($"pollinations: rejected {bytes.Length} bytes {media}"); Note("pollinations", "rejected image bytes"); }
                return valid;
            }
            catch (OperationCanceledException) when (ct.IsCancellationRequested) { throw; }
            catch (OperationCanceledException) { Diag("pollinations: timed out"); Note("pollinations", "timeout"); return null; }
            catch (Exception ex) { Diag($"pollinations: {ex.GetType().Name}: {ex.Message}"); Note("pollinations", ex.GetType().Name); return null; }
        }
        return null;
    }

    /* ---------- 4) raphael.app guest endpoint ---------- */

    private async Task<GeneratedImageResult?> RaphaelImageAsync(string prompt, int seed, DateTime deadline, CancellationToken ct)
    {
        if (IsCooling("raphael")) return null;
        try
        {
            var payload = JsonSerializer.Serialize(new
            {
                prompt,
                entry_type = "ai-image",
                aspect = "1:1",
                isSafeContent = true,
                autoTranslate = false,
                model_id = "raphael-basic",
                number_of_images = 1,
                highQuality = false,
                fastMode = false,
                size = "1:1",
                quality = "low",
                resolution = "1K",
                turnstileToken = (string?)null,
                client_request_id = Guid.NewGuid().ToString(),
            });
            int code;
            string raw;
            using (var cts = CancellationTokenSource.CreateLinkedTokenSource(ct))
            {
                cts.CancelAfter(Math.Min(RaphaelTimeoutMs, RemainingMs(deadline)));
                using var req = new HttpRequestMessage(HttpMethod.Post, RaphaelUrl) { Content = new StringContent(payload, Encoding.UTF8, "application/json") };
                req.Headers.Accept.ParseAdd("*/*");
                req.Headers.TryAddWithoutValidation("Origin", RaphaelBase);
                req.Headers.TryAddWithoutValidation("Referer", RaphaelBase + "/");
                using var res = await _http.SendAsync(req, cts.Token).ConfigureAwait(false);
                code = (int)res.StatusCode;
                raw = await res.Content.ReadAsStringAsync(cts.Token).ConfigureAwait(false);
            }
            if (code == 429)
            {
                var now = DateTime.UtcNow;
                var midnight = now.Date.AddDays(1);
                Cool("raphael", (int)Math.Max(60, (midnight - now).TotalSeconds));
                Note("raphael", "daily limit (429)");
                Diag("raphael: 429 — " + TextUtil.Truncate(raw.Replace("\n", " "), 140));
                return null;
            }
            if (code is < 200 or > 299)
            {
                Diag($"raphael: http {code} — {TextUtil.Truncate(raw.Replace("\n", " "), 140)}");
                if (code is >= 400 and < 500) Cool("raphael", 10 * 60);
                Note("raphael", "http " + code);
                return null;
            }
            var imageUrl = RaphaelImageUrl(raw);
            if (imageUrl is null) { Diag("raphael: no image url — " + TextUtil.Truncate(raw, 140)); Note("raphael", "no image url"); return null; }
            var dl = await DownloadAndValidateAsync(imageUrl, "raphael", ct).ConfigureAwait(false);
            if (dl is null) Note("raphael", "download rejected");
            return dl;
        }
        catch (OperationCanceledException) when (ct.IsCancellationRequested) { throw; }
        catch (OperationCanceledException) { Diag("raphael: timed out"); Note("raphael", "timeout"); return null; }
        catch (Exception ex) { Diag($"raphael: {ex.GetType().Name}: {ex.Message}"); Note("raphael", ex.GetType().Name); return null; }
    }

    /* ---------- 5) nebula queued job API ---------- */

    private async Task<GeneratedImageResult?> NebulaImageAsync(string prompt, int seed, DateTime deadline, CancellationToken ct)
    {
        if (IsCooling("nebula")) return null;
        try
        {
            string jobId = "", imageUrl = "";
            using (var cts = CancellationTokenSource.CreateLinkedTokenSource(ct))
            {
                cts.CancelAfter(Math.Min(NebulaSubmitTimeoutMs, RemainingMs(deadline)));
                var body = JsonSerializer.Serialize(new { prompt, preset = NebulaPreset(prompt), wait = false });
                using var req = new HttpRequestMessage(HttpMethod.Post, $"{NebulaBase}/generate") { Content = new StringContent(body, Encoding.UTF8, "application/json") };
                req.Headers.Accept.ParseAdd("application/json");
                using var res = await _http.SendAsync(req, cts.Token).ConfigureAwait(false);
                var raw = await res.Content.ReadAsStringAsync(cts.Token).ConfigureAwait(false);
                if ((int)res.StatusCode == 429)
                {
                    var wait = RetryAfterSeconds(res.Headers.RetryAfter?.ToString(), raw);
                    Cool("nebula", wait > 0 ? wait : 60);
                    Note("nebula", "rate limited (429)");
                    Diag("nebula: 429 — " + TextUtil.Truncate(raw.Replace("\n", " "), 140));
                    return null;
                }
                if (!res.IsSuccessStatusCode) { Diag($"nebula: submit http {(int)res.StatusCode} — {TextUtil.Truncate(raw.Replace("\n", " "), 120)}"); Note("nebula", "http " + (int)res.StatusCode); return null; }
                try
                {
                    using var doc = JsonDocument.Parse(raw);
                    var root = doc.RootElement;
                    var status = root.TryGetProperty("status", out var st) ? st.GetString() ?? "" : "";
                    if (status is "failed" or "error") { Note("nebula", "job failed"); return null; }
                    if (status == "done") imageUrl = ReadUrl(root);
                    jobId = root.TryGetProperty("job_id", out var jid) ? jid.GetString() ?? "" : "";
                }
                catch (JsonException) { Note("nebula", "bad json"); return null; }
            }
            if (imageUrl.Length == 0)
            {
                if (jobId.Length == 0) { Note("nebula", "no job id"); return null; }
                // 4.6.0 — poll for at most 70 s (or the remaining budget, whichever is shorter).
                var pollUntil = DateTime.UtcNow.AddSeconds(70);
                if (deadline < pollUntil) pollUntil = deadline;
                while (DateTime.UtcNow < pollUntil)
                {
                    if (ct.IsCancellationRequested) return null;
                    using var cts = CancellationTokenSource.CreateLinkedTokenSource(ct);
                    cts.CancelAfter(30_000);
                    using var req = new HttpRequestMessage(HttpMethod.Get, $"{NebulaBase}/jobs/{jobId}?wait=20");
                    req.Headers.Accept.ParseAdd("application/json");
                    using var res = await _http.SendAsync(req, cts.Token).ConfigureAwait(false);
                    if (!res.IsSuccessStatusCode) { Note("nebula", "poll http " + (int)res.StatusCode); return null; }
                    var raw = await res.Content.ReadAsStringAsync(cts.Token).ConfigureAwait(false);
                    try
                    {
                        using var doc = JsonDocument.Parse(raw);
                        var root = doc.RootElement;
                        var status = root.TryGetProperty("status", out var st) ? st.GetString() ?? "" : "";
                        if (status == "done") { imageUrl = ReadUrl(root); if (imageUrl.Length > 0) break; }
                        else if (status is "failed" or "error") { Note("nebula", "job failed"); return null; }
                    }
                    catch (JsonException) { }
                    await Task.Delay(1500, ct).ConfigureAwait(false);
                }
            }
            if (imageUrl.Length == 0) { Note("nebula", "still queued when the wait ended"); return null; }
            var dl = await DownloadAndValidateAsync(imageUrl, "nebula", ct).ConfigureAwait(false);
            if (dl is null) Note("nebula", "download rejected");
            return dl;
        }
        catch (OperationCanceledException) when (ct.IsCancellationRequested) { throw; }
        catch (OperationCanceledException) { Diag("nebula: timed out"); Note("nebula", "timeout"); return null; }
        catch (Exception ex) { Diag($"nebula: {ex.GetType().Name}: {ex.Message}"); Note("nebula", ex.GetType().Name); return null; }
    }

    private static string ReadUrl(JsonElement root)
    {
        if (root.TryGetProperty("image_url", out var u1) && u1.ValueKind == JsonValueKind.String && !string.IsNullOrWhiteSpace(u1.GetString())) return u1.GetString()!;
        if (root.TryGetProperty("download_url", out var u2) && u2.ValueKind == JsonValueKind.String && !string.IsNullOrWhiteSpace(u2.GetString())) return u2.GetString()!;
        return "";
    }

    /// <summary>4.5.0 — releases the service's HttpClient when the window closes.</summary>
    public void Dispose()
    {
        try { _http.Dispose(); } catch (Exception) { }
    }
}
