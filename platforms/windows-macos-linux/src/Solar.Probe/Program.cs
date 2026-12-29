using Solar.Core;
using System.Diagnostics;
using System.Text.RegularExpressions;
using Solar.Core.Models;
using Solar.Core.Services;

// Live network probe: exercises the real cloud routes the shipped app uses, from this sandbox.
Console.WriteLine("Solar live probe — " + DateTime.Now.ToString("u"));
var root = FindRoot();
var cache = Path.Combine(root, "_tmp", "probe-cache");

// 0) 5.1.0 — live Stock Market probe (Explore → Stock Market card): keyless Yahoo Finance chart API
if (args.Contains("market"))
{
    using var marketEngine = new MarketEngine();
    var msw = Stopwatch.StartNew();
    var msnap = await marketEngine.GetAsync();
    Console.WriteLine($"market: {(msnap.Live ? "LIVE" : "OFFLINE")} {msw.ElapsedMilliseconds} ms source={msnap.Source} quotes={msnap.Quotes.Count} error='{msnap.Error}'");
    foreach (var q in msnap.Quotes)
        Console.WriteLine($"  {q.Key,-7} {q.Symbol,-8} {q.Name,-10} price={q.Price:0.##} prev={q.PreviousClose:0.##} change={q.Change:+0.##;-0.##} ({q.ChangePercent:+0.00;-0.00}%) spark={q.Spark.Count} pts @ {q.QuoteTime:o} -> {q.QuoteUrl}");
    return;
}

// 1) Weather (Open-Meteo)
try
{
    var sw = Stopwatch.StartNew();
    var weather = await new WeatherEngine().GetAsync("New York");
    var (label, _) = WeatherEngine.DescribeCode(weather.Current.WeatherCode, weather.Current.IsDay);
    Console.WriteLine($"weather: OK {sw.ElapsedMilliseconds} ms — {weather.PlaceName}: {weather.Current.TempC:0.0}°C, {label}, humidity {weather.Current.Humidity}%, wind {weather.Current.WindKmh:0.0} km/h, hours {weather.Hours.Count}, days {weather.Days.Count}, AQI {(weather.Air is null ? "n/a" : weather.Air.UsAqi.ToString("0") + " " + weather.Air.Category)}");
}
catch (Exception ex) { Console.WriteLine("weather: FAIL — " + ex.Message); }

// 2) News (real publisher feeds)
try
{
    var sw = Stopwatch.StartNew();
    var news = await new NewsEngine(null, cache).FetchAsync("top", "europe", 12);
    Console.WriteLine($"news: {(news.Live ? "OK" : "OFFLINE")} {sw.ElapsedMilliseconds} ms — {news.Articles.Count} stories from {news.FeedsOk}/{news.FeedsQueried} feeds; first: {(news.Articles.FirstOrDefault()?.Publisher)} — {news.Articles.FirstOrDefault()?.Title}");
}
catch (Exception ex) { Console.WriteLine("news: FAIL — " + ex.Message); }

// 3) AI chat cascade (free routes; identity scrubbed)
try
{
    var sw = Stopwatch.StartNew();
    var ai = new AiEngine { StreamDelayMs = 0 };
    var r = await ai.ChatAsync(new[] { new ChatMessage { Role = ChatRole.User, Content = "Say hello to Mohammed in one short, warm sentence." } });
    Console.WriteLine($"chat: {(r.Ok ? "OK" : "FAIL")} {(r.Offline ? "(OFFLINE fallback)" : "")} {sw.ElapsedMilliseconds} ms route={r.Route} — {TextUtil.Truncate(r.Text.Replace("\n", " "), 160)}");
    foreach (var banned in new[] { "kilo", "ovh", "pollinations", "upstage", "solar mini", "nemotron", "laguna" })
        if (r.Text.Contains(banned, StringComparison.OrdinalIgnoreCase)) Console.WriteLine("  !! identity leak: " + banned);
}
catch (Exception ex) { Console.WriteLine("chat: FAIL — " + ex.Message); }

// 4) Vision (cloud, keyless)
try
{
    var pic = Path.Combine(root, "fixtures", "pic.png");
    if (File.Exists(pic))
    {
        var sw = Stopwatch.StartNew();
        var none = await FileVisionEngine.AnalyzeAsync("pic.png", File.ReadAllBytes(pic), null, false);
        var vision = await new AiEngine().VisionAsync(File.ReadAllBytes(pic), "image/png", "Describe this image in one short sentence.");
        Console.WriteLine($"vision: {(vision.Ok ? "OK" : "FAIL")} {sw.ElapsedMilliseconds} ms — {TextUtil.Truncate(vision.Text.Replace("\n", " "), 140)} (local: {none.Summary})");
    }
}
catch (Exception ex) { Console.WriteLine("vision: FAIL — " + ex.Message); }

// 5) Read-aloud cloud TTS
try
{
    var sw = Stopwatch.StartNew();
    var tts = await new AiEngine { StreamDelayMs = 0 }.TtsAsync("Hello Mohammed, Solar is ready.", 1.0);
    Console.WriteLine($"tts: {(tts.Ok ? "OK" : "FAIL")} {sw.ElapsedMilliseconds} ms — clips {tts.Clips?.Length ?? 0}, bytes {(tts.Clips is { Length: > 0 } ? Convert.FromBase64String(tts.Clips[0]).Length : 0)}");
}
catch (Exception ex) { Console.WriteLine("tts: FAIL — " + ex.Message); }

// 7) Advanced multi-engine search (DuckDuckGo HTML, Bing RSS, Google News RSS, Wikipedia, Hacker News)
try
{
    var sw = Stopwatch.StartNew();
    var report = await new SearchEngine().SearchAsync("latest climate finance news", 6);
    Console.WriteLine($"search: {(report.Live ? "OK" : "FAIL")} {sw.ElapsedMilliseconds} ms — engines ok {string.Join(", ", report.EnginesOk)} / {report.EnginesTried.Count}; {report.Items.Count} ranked results");
    foreach (var it in report.Items.Take(4))
        Console.WriteLine($"  - [{string.Join("+", it.Engines)}] {it.Title} ({it.Domain}) {it.Url}");
}
catch (Exception ex) { Console.WriteLine("search: FAIL — " + ex.Message); }

// 7b) per-engine diagnostics for search
try
{
    using var h = HttpUtil.CreateHandler(TimeSpan.FromSeconds(6));
    h.AutomaticDecompression = System.Net.DecompressionMethods.GZip | System.Net.DecompressionMethods.Deflate | System.Net.DecompressionMethods.Brotli;
    using var hc = new HttpClient(h) { Timeout = TimeSpan.FromSeconds(9) };
    hc.DefaultRequestHeaders.UserAgent.ParseAdd("Mozilla/5.0 (Windows NT 10.0; Win64; x64) Solar-Desktop/4.0");
    hc.DefaultRequestHeaders.AcceptLanguage.ParseAdd("en-US,en;q=0.9");
    foreach (var (name, url, parse) in new (string, string, Func<string, List<SearchResultItem>>)[]
    {
        ("Google News", SearchEngine.GoogleNewsRssUrl("climate finance"), SearchEngine.ParseGoogleNewsRss),
        ("Hacker News", SearchEngine.HackerNewsApiUrl("climate finance"), SearchEngine.ParseHackerNewsJson),
    })
    {
        try
        {
            var sw = Stopwatch.StartNew();
            var res = await hc.GetAsync(url);
            var text = await res.Content.ReadAsStringAsync();
            var items = parse(text);
            Console.WriteLine($"  engine {name}: HTTP {(int)res.StatusCode} {sw.ElapsedMilliseconds} ms len={text.Length} parsed={items.Count} first={(items.FirstOrDefault()?.Title ?? "-")}");
        }
        catch (Exception ex) { Console.WriteLine($"  engine {name}: EX {ex.GetType().Name}: {ex.Message}"); }
    }
}
catch (Exception ex) { Console.WriteLine("  engine diag FAIL: " + ex.Message); }

// 8) Built-in native browser fetch + HTML → blocks parser
try
{
    var sw = Stopwatch.StartNew();
    var page = await new BrowserEngine().FetchAsync("https://en.wikipedia.org/wiki/Climate_finance");
    var page2 = page;
    var (kind, blocks) = (page2.FinalUrl, page2.Blocks);
    Console.WriteLine($"browser: {(page2.Live ? "OK" : "FAIL")} {sw.ElapsedMilliseconds} ms — {kind} title=\"{TextUtil.Truncate(page2.Title, 60)}\" blocks={blocks.Count} ({string.Join(",", blocks.GroupBy(b => b.Kind).Select(g => g.Key + ":" + g.Count()).Take(8))}) bytes={page2.Bytes}");
    if (page2.Error is not null) Console.WriteLine("  browser note: " + page2.Error);
}
catch (Exception ex) { Console.WriteLine("browser: FAIL — " + ex.Message); }

// 9) News media cache — real favicons + thumbnails decoded and cached with SkiaSharp (4.1.0)
try
{
    var media = new NewsMediaCache(null, Path.Combine(cache, "news-media"));
    var sw = Stopwatch.StartNew();
    var fav = await media.GetFaviconAsync("bbc.com");
    var fav2 = await media.GetFaviconAsync("reuters.com");
    var fav3 = await media.GetFaviconAsync("theguardian.com");
    byte[]? fakeThumb = null;
    using (var bmp = new SkiaSharp.SKBitmap(320, 200))
    {
        for (int y = 0; y < 200; y++) for (int x = 0; x < 320; x++) bmp.SetPixel(x, y, new SkiaSharp.SKColor((byte)(x * 0.8), (byte)(y * 1.2), 140));
        using var img = SkiaSharp.SKImage.FromBitmap(bmp);
        using var data = img.Encode(SkiaSharp.SKEncodedImageFormat.Jpeg, 85);
        fakeThumb = data.ToArray();
    }
    var fitted = NewsMediaCache.DecodeAndFit(fakeThumb!, 128);
    Console.WriteLine($"newsmedia: {(fav != null && fav2 != null && fav3 != null ? "OK" : "PARTIAL")} {sw.ElapsedMilliseconds} ms — favicons bbc={fav?.Length ?? 0}B reuters={fav2?.Length ?? 0}B guardian={fav3?.Length ?? 0}B network={media.NetworkHits} disk={media.DiskHits}; thumb 320x200→fit128 {fitted?.Length ?? 0}B");
}
catch (Exception ex) { Console.WriteLine("newsmedia: FAIL — " + ex.Message); }

// 10) Real AI image generation (4.2.0) — live raster image, never SVG
try
{
    var img = new ImageEngine();
    var sw = Stopwatch.StartNew();
    var res = await img.GenerateAsync("a quiet winter morning landscape, soft light, photorealistic");
    if (res.Ok && res.Bytes is not null)
    {
        var ext = res.Mime == "image/png" ? "png" : res.Mime == "image/webp" ? "webp" : "jpg";
        var outPath = Path.Combine(root, "_tmp", "live-probe-image." + ext);
        File.WriteAllBytes(outPath, res.Bytes);
        Console.WriteLine($"image: OK {sw.ElapsedMilliseconds} ms route={res.Route} {res.Mime} {res.Width}x{res.Height} {res.Bytes.Length} bytes -> {outPath}");
    }
    else Console.WriteLine($"image: FAIL {sw.ElapsedMilliseconds} ms error={res.Error}");
}
catch (Exception ex) { Console.WriteLine("image: FAIL — " + ex.Message); }


// 11) 4.4.0 — every AI text route in the mobile cascade, probed live one by one
try
{
    var probeAi = new AiEngine { StreamDelayMs = 0 };
    foreach (var id in probeAi.Routes.Select(r => r.Id).ToArray())
    {
        var sw = Stopwatch.StartNew();
        var rr = await probeAi.ProbeRouteAsync(id, "Reply with the single word: ROUTE-OK");
        Console.WriteLine($"route {id}: {(rr.Ok ? "OK" : "FAIL")} {sw.ElapsedMilliseconds} ms — {TextUtil.Truncate((rr.Text ?? rr.Error ?? "").Replace("\n", " "), 80)}");
    }
}
catch (Exception ex) { Console.WriteLine("routes: FAIL — " + ex.Message); }

// 12) 4.4.0 — smart search gating (mobile Solar brain)
try
{
    foreach (var p in new[] { "hi", "hello, how are you?", "thanks!", "who are you?", "Explain how photosynthesis works", "Write a kotlin function to reverse a string", "what is 18 * 24", "translate this to Persian: Good morning", "Write a short poem about the sea", "What is the latest news today?", "What is the price of Bitcoin right now?", "Who won the game today?", "What is the latest AI news?" })
        Console.WriteLine($"gate [{(SearchEngine.ShouldAutoSearch(p) ? "SEARCH" : "  AI  ")}] {p}");
}
catch (Exception ex) { Console.WriteLine("gating: FAIL — " + ex.Message); }

// 13) 4.4.0 — live current-events query: smart gate → multi-engine search → grounded AI answer (never a raw link dump)
try
{
    var q = "What is the latest AI news today?";
    var query = SearchEngine.BuildSearchQuery(q);
    var sw = Stopwatch.StartNew();
    var report = await new SearchEngine().SearchAsync(query, 8);
    var ctx = SearchBrain.FormatWebSearchContext(report.Query, report, DateTime.UtcNow);
    var ai = new AiEngine { StreamDelayMs = 0 };
    var r = await ai.ChatAsync(new[] { new ChatMessage { Role = ChatRole.System, Content = ctx }, new ChatMessage { Role = ChatRole.User, Content = q } });
    var text = r.Text ?? "";
    bool rawUrls = text.Contains("http://") || text.Contains("https://");
    bool numberedDump = Regex.IsMatch(text, @"(?m)^\s*\d+\.\s+\*\*");
    Console.WriteLine($"live-news: query='{query}' searchLive={report.Live} items={report.Items.Count} -> AI route={r.Route} offline={r.Offline} {sw.ElapsedMilliseconds} ms, {text.Length} chars, rawUrls={rawUrls}, numberedDump={numberedDump}");
    Console.WriteLine("  reply: " + TextUtil.Truncate(text.Replace("\n", " "), 420));
}
catch (Exception ex) { Console.WriteLine("live-news: FAIL — " + ex.Message); }

// 14) 4.4.0 — smart responses: coding + explanation + concise answer length
try
{
    var ai = new AiEngine { StreamDelayMs = 0 };
    foreach (var (label, prompt) in new[] {
        ("coding", "Write a C# method Reverse(string s) that reverses a string. Reply with only one code block."),
        ("explain", "Explain in two sentences why the sky is blue."),
    })
    {
        var sw = Stopwatch.StartNew();
        var r = await ai.ChatAsync(new[] { new ChatMessage { Role = ChatRole.User, Content = prompt } });
        Console.WriteLine($"{label}: route={r.Route} offline={r.Offline} {sw.ElapsedMilliseconds} ms, {r.Text.Length} chars — {TextUtil.Truncate(r.Text.Replace("\n", " "), 220)}");
    }
}
catch (Exception ex) { Console.WriteLine("smart: FAIL — " + ex.Message); }

static string FindRoot()
{
    var dir = new DirectoryInfo(AppContext.BaseDirectory);
    while (dir is not null && !Directory.Exists(Path.Combine(dir.FullName, "fixtures"))) dir = dir.Parent;
    return dir?.FullName ?? Directory.GetCurrentDirectory();
}
