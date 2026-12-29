using System.Net;
using System.Text;
using System.Text.Json;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Headless.XUnit;
using Avalonia.Media;
using Avalonia.Threading;
using Avalonia.VisualTree;
using Solar.Core;
using Solar.Core.Data;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Theme;
using Solar.Desktop.Views;
using Xunit;

namespace Solar.Tests;

/// <summary>
/// Solar 6.1.0 acceptance tests — Mohammed's 2026-12-29 request ([#14278]):
///   “The data source is not displayed on stock status cards, currency prices, and weather.
///    In addition, identify, fix, and improve the AI response system. Also discover and fix all bugs.”
/// Verified here:
///  1. ZERO data-source / provider labels on Weather, Stock Market and Currency Prices cards in
///     Explore and in Chat (live + offline + tooltips + footers), and the AI prompt forbids dumping
///     provider names for those cards.
///  2. AI response system: live-probed cascade (kilo-solar → flm → kilo-auto → vireonix → free-ai
///     hosts → freeai → kilo fallbacks → OVH/Pollinations), short 429 retry hints, reasoning-only
///     empty-content boost retry, &lt;think&gt; stripping (reasoning is NEVER shown as the answer),
///     total cascade budget, hard-cap cooldowns.
///  3. CodingEngine: tolerant &lt;&lt;&lt;FILE&gt;&gt;&gt; blocks without &lt;&lt;&lt;END&gt;&gt;&gt;, fence file-names, broken CSS/JS
///     reference repair, truncated-reply continuation and merge, preview inlining with query strings.
///  4. Bug-audit regressions: ProjectsDir doubled path on macOS/Linux, WeatherEngine hourly IsDay,
///     serialized atomic store saves + malformed-backup refusal, Explore stale-refresh guards,
///     ChatView CTS disposal, CodingWindow debounce stop on close, invariant due-date parsing,
///     ImageEngine cooldown lock, evergreen-question search gate, offline wording.
///  5. Version 6.1.0 everywhere + the built Solar-Setup-6.1.0.exe and NOTES section.
/// </summary>
public class V63Tests
{
    private static string Seen()
    {
        var dir = TestEnv.TempDir("v63seen");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        Environment.SetEnvironmentVariable("SOLAR_PROJECTS_DIR", Path.Combine(dir, "Projects"));
        File.WriteAllText(Path.Combine(dir, "solar-data.json"), "{\n  \"Settings\": {\n    \"HasSeenWelcome\": true\n  }\n}\n");
        return dir;
    }

    private static string Source(string relative) => File.ReadAllText(Path.Combine(TestEnv.Root, relative));

    private static List<T> Descendants<T>(Visual root) where T : Visual
    {
        var list = new List<T>();
        void Walk(Visual v)
        {
            if (v is T t) list.Add(t);
            foreach (var c in v.GetVisualChildren()) Walk(c);
        }
        Walk(root);
        return list;
    }

    private static List<TextBlock> Texts(Visual root) => Descendants<TextBlock>(root).Where(t => !string.IsNullOrEmpty(t.Text)).ToList();
    private static string Joined(Visual root) => string.Join("\n", Texts(root).Select(t => t.Text));
    private static Control? ByTag(Visual root, string tag) => Descendants<Control>(root).FirstOrDefault(c => (c.Tag as string) == tag);

    private static void Wait(int ms)
    {
        var sw = System.Diagnostics.Stopwatch.StartNew();
        do { Dispatcher.UIThread.RunJobs(); Thread.Sleep(8); } while (sw.ElapsedMilliseconds < ms);
        Dispatcher.UIThread.RunJobs();
    }

    private static MainWindow ShowWindow(double width = 1180, double height = 800)
    {
        var win = new MainWindow { Width = width, Height = height };
        win.Show();
        Wait(450);
        return win;
    }

    private static readonly string[] ForbiddenLabels =
    {
        "Yahoo", "Open-Meteo", "OpenMeteo", "Frankfurter", "Open ExchangeRate", "CoinGecko", "NWS",
        "Source:", "Powered by", "via ", "Live quotes from", "Live currency rates from",
    };

    private static void AssertNoProviderLabels(string text, string where)
    {
        foreach (var bad in ForbiddenLabels)
            Assert.False(text.Contains(bad, StringComparison.OrdinalIgnoreCase), $"{where} must not show a data-source label: found “{bad}” in:\n{text}");
    }

    private static WeatherSnapshot SampleWeather(DateTime now) => new()
    {
        PlaceName = "New York", Admin = "New York", Country = "United States", FetchedAt = now, Live = true, Source = "Open-Meteo",
        Current = new WeatherCurrent { TempC = 7.2, FeelsC = 5.0, Humidity = 63, WindKmh = 12.9, WindDir = 270, Uv = 1.4, WeatherCode = 2, IsDay = true },
        Air = new AirQuality { UsAqi = 42, Pm25 = 9.8, Category = "Good" },
        Hours = Enumerable.Range(0, 12).Select(i => new HourlyPoint { Time = now.Date.AddHours(14 + i), TempC = 4 + i % 6, PrecipProb = i % 4 * 10, WindKmh = 9 + i % 5, WindDir = (270 + i * 15) % 360, Code = i % 4, IsDay = true }).ToList(),
        Days = Enumerable.Range(0, 5).Select(i => new DailyPoint { Date = now.Date.AddDays(i), MaxC = 9 + i * 0.4, MinC = 2 + i * 0.3, Code = i % 3, PrecipProb = 30 - i * 3, Sunrise = "7:14 AM", Sunset = "4:31 PM" }).ToList(),
    };

    private static MarketSnapshot SampleMarkets(DateTime now)
    {
        var snap = new MarketSnapshot { Live = true, FetchedAt = now, Source = MarketEngine.SourceName };
        foreach (var (key, sym, name) in MarketEngine.Tickers)
        {
            double prev = 100 + key.Length * 10;
            double price = prev * (key == "nvda" ? 0.985 : 1.012);
            snap.Quotes.Add(new MarketQuote
            {
                Key = key, Symbol = sym, Name = name, Price = price, PreviousClose = prev, Change = price - prev, ChangePercent = (price - prev) / prev * 100,
                Spark = new List<double> { prev, prev * 1.004, prev * 0.997, price }, QuoteTime = now, Currency = "USD", QuoteUrl = MarketEngine.QuotePageUrl(sym),
            });
        }
        return snap;
    }

    private static FxSnapshot SampleFx(DateTime now, bool noSpark = false)
    {
        var snap = new FxSnapshot { FetchedAt = now, Live = true, Source = "Yahoo Finance · Frankfurter" };
        var defs = new (string Key, string Symbol, string Name, string Base, string Quote, double Price, double Prev)[]
        {
            ("eurusd", "EURUSD=X", "EUR/USD", "EUR", "USD", 1.0670, 1.0704),
            ("gbpusd", "GBPUSD=X", "GBP/USD", "GBP", "USD", 1.2758, 1.2796),
            ("usdjpy", "JPY=X", "USD/JPY", "USD", "JPY", 162.67, 161.80),
            ("usdchf", "CHF=X", "USD/CHF", "USD", "CHF", 0.8651, 0.8625),
            ("usdcad", "CAD=X", "USD/CAD", "USD", "CAD", 1.4372, 1.4341),
            ("usdaud", "AUDUSD=X", "USD/AUD", "USD", "AUD", 1.5370, 1.5423),
        };
        foreach (var d in defs)
        {
            double change = d.Price - d.Prev;
            snap.Quotes.Add(new FxQuote
            {
                Key = d.Key, Symbol = d.Symbol, Name = d.Name, Base = d.Base, Quote = d.Quote,
                Price = d.Price, PreviousClose = d.Prev, Change = change, HasChange = !noSpark && d.Key != "usdaud", ChangePercent = change / d.Prev * 100,
                Spark = noSpark ? new List<double>() : Enumerable.Range(0, 20).Select(i => d.Prev + change * (i / 19.0)).ToList(),
                QuoteTime = now, Source = "Yahoo Finance", QuoteUrl = MarketEngine.QuotePageUrl(d.Symbol),
            });
        }
        return snap;
    }

    /* ================================================================== 1. zero data-source labels */

    [AvaloniaFact]
    public void Explore_WeatherStockFxCards_ShowZeroDataSourceLabels_LiveOrOffline()
    {
        Seen();
        var win = ShowWindow(1180, 820);
        var now = new DateTime(2026, 12, 29, 12, 0, 0);
        win.Sh.SeededWeather = SampleWeather(now);
        win.Sh.SeededMarkets = SampleMarkets(now);
        win.Sh.SeededFx = SampleFx(now);
        win.Sh.SeededNews = new NewsBatch(new List<NewsArticle>
        {
            new() { Id = "n1", Title = "Markets edge higher", Summary = "Summary", Url = "https://example.com/news/1", Publisher = "Example News", Domain = "example.com", FeedId = "example", Category = "top", Region = "global", Published = now },
        }, 1, 1, new(), now, true);
        win.Navigate("explore");
        Wait(600);
        var ex = win.ViewAs<ExploreView>("explore")!;

        var weather = (Border)ByTag(ex, "explore-weather-card")!;
        var market = (Border)ByTag(ex, "explore-market-card")!;
        var fxCard = (Border)ByTag(ex, "explore-fx-card")!;

        // ---- Weather card: "Live · updated …" only, never a provider name
        var wText = Joined(weather);
        AssertNoProviderLabels(wText, "Explore Weather card");
        Assert.Contains("Live", wText);
        Assert.Contains("updated 12:00 PM", wText);
        Assert.NotNull(ByTag(ex, "explore-weather-live-chip"));

        // ---- Stock Market card: live chip + footer carry no source
        var mText = Joined(market);
        AssertNoProviderLabels(mText, "Explore Stock Market card");
        Assert.Contains("Stock Market", mText);
        Assert.Contains("Live", mText);
        Assert.Contains("updated 12:00 PM", mText);
        Assert.Contains("Live quotes · tap a ticker to open its quote page", mText);
        var mFooter = ByTag(ex, "explore-market-footer");
        Assert.NotNull(mFooter);
        AssertNoProviderLabels(mFooter is Visual v ? Joined(v) : mFooter!.ToString() ?? "", "market footer");

        // ---- Currency Prices card: live chip + footer carry no source
        var fText = Joined(fxCard);
        AssertNoProviderLabels(fText, "Explore Currency Prices card");
        Assert.Contains("Currency Prices", fText);
        Assert.Contains("updated 12:00 PM", fText);
        Assert.Contains("Live currency rates · tap a pair to open its quote page", fText);
        Assert.NotNull(ByTag(ex, "explore-fx-live-chip"));
        // every tile tooltip is clean as well
        foreach (var tile in Descendants<Border>(fxCard).Where(b => ((b.Tag as string) ?? "").StartsWith("explore-fx-tile-")))
        {
            var tip = ToolTip.GetTip(tile) as string ?? "";
            AssertNoProviderLabels(tip, "FX tile tooltip");
        }

        // ---- a fallback snapshot without sparklines shows the neutral “Latest rate” note, not q.Source
        win.Sh.SeededFx = SampleFx(now, noSpark: true);
        win.Navigate("chat");
        Wait(120);
        win.Navigate("explore");
        Wait(450);
        var ex2 = win.ViewAs<ExploreView>("explore")!;
        var fx2 = (Border)ByTag(ex2, "explore-fx-card")!;
        AssertNoProviderLabels(Joined(fx2), "Explore FX card (fallback)");
        Assert.Contains("Latest rate", Joined(fx2));

        // ---- offline states are honest and label-free too
        win.Sh.SeededMarkets = new MarketSnapshot { Live = false, FetchedAt = now, Error = "Market data could not be reached right now." };
        win.Sh.SeededFx = new FxSnapshot { Live = false, FetchedAt = now, Error = "Currency prices could not be reached right now." };
        win.Sh.SeededWeather = new WeatherSnapshot { FetchedAt = now, Live = false, PlaceName = "New York", Current = new WeatherCurrent { TempC = 4, WeatherCode = 0 } };
        win.Navigate("chat");
        Wait(120);
        win.Navigate("explore");
        Wait(450);
        var ex3 = win.ViewAs<ExploreView>("explore")!;
        foreach (var tag in new[] { "explore-weather-card", "explore-market-card", "explore-fx-card" })
        {
            var card = (Border)ByTag(ex3, tag)!;
            AssertNoProviderLabels(Joined(card), "Explore offline " + tag);
        }

        // ---- source guarantees: no snap.Source / q.Source rendered anywhere in the card builders
        var exSrc = Source("src/Solar.Desktop/Views/ExploreView.cs");
        Assert.DoesNotContain("snap.Source", exSrc);
        Assert.DoesNotContain("q.Source", exSrc);
        Assert.DoesNotContain("Live · Open-Meteo", exSrc);
        Assert.DoesNotContain("Live quotes from", exSrc);
        Assert.DoesNotContain("Live currency rates from", exSrc);
        Assert.Contains("Live quotes · tap a ticker to open its quote page", exSrc);
        Assert.Contains("tap a pair to open its quote page", exSrc);
        var wcSrc = Source("src/Solar.Desktop/Views/WeatherCard.cs");
        Assert.DoesNotContain(".Source", wcSrc); // no source field rendered in WeatherCard

        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [AvaloniaFact]
    public void Chat_InlineStockWeatherCards_ShowZeroDataSourceLabels_AndPromptForbidsDumpingProviders()
    {
        Seen();
        var win = ShowWindow(1180, 800);
        var cv = win.ViewAs<ChatView>("chat")!;
        var now = new DateTime(2026, 12, 29, 12, 0, 0);
        var snap = SampleMarkets(now);
        var conv = new Conversation { Id = "v63-labels", Title = "Markets" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "How are the stock markets doing today?", At = DateTime.Now.AddMinutes(-3) });
        conv.Messages.Add(new ChatMessage
        {
            Role = ChatRole.Assistant, Content = "Here’s the live market check:", Market = snap, Weather = SampleWeather(now), At = DateTime.Now.AddMinutes(-2),
        });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("v63-labels");
        Wait(500);

        var card = Descendants<Border>(cv).First(b => (b.Tag as string) == "response-card");
        var text = Joined(card);
        AssertNoProviderLabels(text, "Chat inline Stock Market card");
        Assert.Contains("Stock Market", text);
        Assert.Contains("Live", text);
        Assert.Contains("Live quotes · tap a ticker to open its quote page", text);
        foreach (var tile in Descendants<Border>(card).Where(b => ((b.Tag as string) ?? "").StartsWith("chat-market-tile-")))
            AssertNoProviderLabels(ToolTip.GetTip(tile) as string ?? "", "chat market tile tooltip");

        var chatSrc = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.DoesNotContain("snap.Source", chatSrc);
        Assert.DoesNotContain("Live quotes from ", chatSrc);
        Assert.DoesNotContain("live market check — {snap.Source}", chatSrc);
        Assert.Contains("Here’s the live market check:", chatSrc);

        // ---- the AI prompt explicitly forbids naming the data providers behind Weather/Stocks/FX
        var sp = SolarPrompts.BuildSystemPrompt();
        Assert.Contains("Data sources stay invisible", sp);
        Assert.Contains("Yahoo Finance", sp); // named only as a forbidden example in the prompt
        Assert.Contains("Open-Meteo", sp);
        Assert.Contains("never name the provider", sp);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. AI response system */

    [Fact]
    public async Task AiBrain_6_1_0_Routes_ShortRetryHints_ReasoningBoost_HardCaps_And_Budget()
    {
        var ai = new AiEngine { StreamDelayMs = 0, RetryBackoffMs = 0 };
        // live-probed 6.1.0 order: fastest/strongest first, keyless no-signup hosts next, burst routes last
        Assert.Equal(new[] { "kilo-solar", "flm", "kilo-auto", "vireonix", "apiaifree", "apisfreellm", "apillmfree", "freeai", "kilo-super", "kilo-openrouter", "kilo-lightning", "ovh-deepseek", "ovh-gptoss", "ovh-mistral", "pollinations" },
            ai.Routes.Select(r => r.Id).ToArray());
        Assert.Contains("flm.stonech.at", ai.Routes[1].Url);
        Assert.Contains("vireonix.ai", ai.Routes[3].Url);
        Assert.Contains("apiaifree.com", ai.Routes[4].Url);
        Assert.Contains("free.ai", ai.Routes[7].Url);
        Assert.True(ChatOptions.Standard.TotalBudgetMs >= 45000);
        Assert.True(ChatOptions.ForCoding.TotalBudgetMs >= 100000);
        // reasoning token floors protect hidden-reasoning models
        Assert.True(ai.Routes[8].MinTokens >= 1000);
        Assert.True(ai.Routes[9].MinTokens >= 800);
        Assert.True(ai.Routes[10].MinTokens >= 1000);

        // ---- ShortRetryHintMs parses header + body hints
        Assert.Equal(1200, AiEngine.ShortRetryHintMs(new HttpResponseMessage(HttpStatusCode.TooManyRequests), "Rate limit: 1 request per second and 2 parallel requests per IP address. Retry in a second."));
        Assert.Equal(2000, AiEngine.ShortRetryHintMs(new HttpResponseMessage(HttpStatusCode.TooManyRequests), "{\"error\":\"Retry in 2s\"}"));
        Assert.Equal(1500, AiEngine.ShortRetryHintMs(new HttpResponseMessage(HttpStatusCode.TooManyRequests), "retry after 1500ms"));
        var withHeader = new HttpResponseMessage((HttpStatusCode)429);
        withHeader.Headers.RetryAfter = new System.Net.Http.Headers.RetryConditionHeaderValue(TimeSpan.FromSeconds(3));
        Assert.Equal(3000, AiEngine.ShortRetryHintMs(withHeader, ""));
        Assert.Equal(0, AiEngine.ShortRetryHintMs(new HttpResponseMessage((HttpStatusCode)429), "API rate limit exceeded"));
        Assert.Equal(0, AiEngine.ShortRetryHintMs(new HttpResponseMessage((HttpStatusCode)429), "Retry after 45s")); // > 10 s = the normal cooldown path

        // ---- a per-second 429 is retried on the SAME route after the hint (no failover)
        int n = 0;
        var perSecond = new FakeHandler(_ =>
        {
            n++;
            if (n == 1) return FakeHandler.Json("{\"error\":{\"message\":\"Rate limit: 1 request per second and 2 parallel requests per IP address. Retry in 40ms.\"}}", HttpStatusCode.TooManyRequests);
            return FakeHandler.Json("{\"choices\":[{\"message\":{\"content\":\"Fast retry ok.\"}}]}");
        });
        var aiFast = new AiEngine(perSecond) { StreamDelayMs = 0, RetryBackoffMs = 0 };
        var rf = await aiFast.ChatAsync(new[] { new ChatMessage { Role = ChatRole.User, Content = "hello" } });
        Assert.True(rf.Ok);
        Assert.Equal("kilo-solar", rf.Route);
        Assert.Equal(2, perSecond.Requests.Count);
        Assert.Equal("Fast retry ok.", rf.Text);

        // ---- reasoning-only empty content (finish_reason=length): NEVER shown as the answer; the SAME
        //      route is retried once with a lifted token budget and the real answer streams
        int k = 0;
        var burn = new FakeHandler(_ =>
        {
            k++;
            if (k == 1)
                return FakeHandler.Json("{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"\",\"reasoning\":\"The user greeted me. I should reply politely and concisely.\"}}]}");
            return FakeHandler.Json("{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\"Hello! How can I help you today?\"}}]}");
        });
        var aiBurn = new AiEngine(burn) { StreamDelayMs = 0, RetryBackoffMs = 0 };
        var rb = await aiBurn.ChatAsync(new[] { new ChatMessage { Role = ChatRole.User, Content = "hello" } });
        Assert.True(rb.Ok);
        Assert.Equal("kilo-solar", rb.Route);
        Assert.Equal(2, burn.Requests.Count);
        Assert.Equal("Hello! How can I help you today?", rb.Text);
        Assert.DoesNotContain("greeted me", rb.Text);
        using (var d1 = JsonDocument.Parse(burn.Bodies[0])) using (var d2 = JsonDocument.Parse(burn.Bodies[1]))
            Assert.True(d2.RootElement.GetProperty("max_tokens").GetInt32() > d1.RootElement.GetProperty("max_tokens").GetInt32(), "the reasoning retry must lift max_tokens");

        // ---- PROMOTION_MODEL_LIMIT_REACHED rests the route 30 min and the next call starts at flm
        var promo = new FakeHandler(req => req.RequestUri!.Host.Contains("kilo.ai")
            ? FakeHandler.Json("{\"error\":{\"code\":\"PROMOTION_MODEL_LIMIT_REACHED\",\"message\":\"Sign up for free to continue… Or come back later.\"}}", (HttpStatusCode)429)
            : FakeHandler.Json("{\"error\":\"rate limited\"}", (HttpStatusCode)429));
        var aiPromo = new AiEngine(promo) { StreamDelayMs = 0, RetryBackoffMs = 0 };
        var rp = await aiPromo.ChatAsync(new[] { new ChatMessage { Role = ChatRole.User, Content = "Write a long story about dragons" } });
        Assert.False(rp.Ok);
        Assert.Equal("offline", rp.Route);
        Assert.True(aiPromo.IsRouteCooling("kilo-solar"));
        Assert.True(aiPromo.CooldownUntil("kilo-solar") > DateTime.UtcNow.AddMinutes(25));
        Assert.True(promo.Requests[0].Contains("api.kilo.ai"));
        Assert.True(promo.Requests[1].Contains("flm.stonech.at")); // the cooled kilo-solar is skipped; flm is next
        promo.Requests.Clear();
        await aiPromo.ChatAsync(new[] { new ChatMessage { Role = ChatRole.User, Content = "Write another long story about dragons" } });
        Assert.True(promo.Requests[0].Contains("flm.stonech.at"), "after kilo-solar cools, flm is the first tried route: " + promo.Requests[0]);

        // ---- a Daily limit 429 cools for hours
        var daily = new FakeHandler(_ => FakeHandler.Json("{\"error\":\"Daily limit reached\"}", (HttpStatusCode)429));
        var aiDaily = new AiEngine(daily) { StreamDelayMs = 0, RetryBackoffMs = 0 };
        await aiDaily.ChatAsync(new[] { new ChatMessage { Role = ChatRole.User, Content = "Write a long story about dragons" } });
        Assert.True(aiDaily.CooldownUntil("kilo-solar") > DateTime.UtcNow.AddHours(5));

        // ---- total cascade deadline: a hanging handler never hangs the UI (budget 400 ms → honest offline)
        var slow = new SlowHandler(TimeSpan.FromSeconds(20));
        var aiSlow = new AiEngine(slow) { StreamDelayMs = 0, RetryBackoffMs = 0 };
        var sw = System.Diagnostics.Stopwatch.StartNew();
        var rs = await aiSlow.ChatAsync(new[] { new ChatMessage { Role = ChatRole.User, Content = "Write a long story about dragons" } },
            options: ChatOptions.Standard with { TotalBudgetMs = 400 });
        sw.Stop();
        Assert.False(rs.Ok);
        Assert.Equal("offline", rs.Route);
        Assert.True(sw.ElapsedMilliseconds < 5000, "cascade must stop at its total budget, took " + sw.ElapsedMilliseconds + " ms");
        Assert.Equal(1, slow.Calls); // one in-flight attempt, no serial 45 s route timeouts
    }

    private sealed class SlowHandler : HttpMessageHandler
    {
        private readonly TimeSpan _delay;
        public int Calls;
        public SlowHandler(TimeSpan delay) => _delay = delay;
        protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            Interlocked.Increment(ref Calls);
            await Task.Delay(_delay, cancellationToken);
            return new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent("{\"choices\":[{\"message\":{\"content\":\"late\"}}]}", Encoding.UTF8, "application/json") };
        }
    }

    [Fact]
    public void AiBrain_ParseChatReply_StripsThinkBlocks_AndNeverSurfacesHiddenReasoning()
    {
        // reasoning-only reply: content empty, hidden reasoning present, finish_reason=length
        var r1 = AiEngine.ParseChatReply("{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"\",\"reasoning\":\"SECRET CHAIN OF THOUGHT\"}}]}");
        Assert.Equal("", r1.Content);
        Assert.Equal("length", r1.FinishReason);
        Assert.True(r1.ReasoningLength >= 22);
        Assert.Null(AiEngine.ParseChatContent("{\"choices\":[{\"message\":{\"content\":\"\",\"reasoning\":\"SECRET CHAIN OF THOUGHT\"}}]}"));

        // inline <think> blocks embedded in content are stripped; the visible answer remains
        var r2 = AiEngine.ParseChatReply("{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\"<think>hidden plan</think>Visible answer.\"}}]}");
        Assert.Equal("Visible answer.", r2.Content);
        Assert.True(r2.ReasoningLength >= 12);
        Assert.Equal("Answer body", AiEngine.ParseChatContent("{\"choices\":[{\"message\":{\"content\":\"<thinking>step 1\\nstep 2</thinking>\\nAnswer body\"}}]}"));

        // content arrays (OpenAI content parts) are joined; reasoning parts are counted, not shown
        var r3 = AiEngine.ParseChatReply("{\"choices\":[{\"message\":{\"content\":[{\"type\":\"reasoning\",\"text\":\"secret\"},{\"type\":\"text\",\"text\":\"Part A \"},{\"type\":\"text\",\"text\":\"Part B\"}]}}]}");
        Assert.Equal("Part A Part B", r3.Content);
        Assert.True(r3.ReasoningLength > 0);

        // malformed / empty JSON never throws
        Assert.Equal("", AiEngine.ParseChatReply("not json").Content);
        Assert.Equal("", AiEngine.ParseChatReply("{}").Content);
        Assert.Null(AiEngine.ParseChatContent("{\"choices\":[]}"));

        var src = Source("src/Solar.Core/Services/AiEngine.cs");
        Assert.Contains("ParseChatReply", src);
        Assert.Contains("ReasoningOnly", src);
        Assert.DoesNotContain("if (string.IsNullOrWhiteSpace(content) && msg.TryGetProperty(\"reasoning\"", src); // the old reasoning-as-answer fallback is gone
    }

    /* ================================================================== 3. CodingEngine parser */

    [Fact]
    public void CodingEngine_6_1_0_TolerantBlocks_FenceNames_BrokenRefs_And_QueryStringPreview()
    {
        // ---- a <<<FILE:>>> block that never closes with <<<END>>> is still recovered
        var truncated = "<<<TITLE:Calc>>>\n<<<SUMMARY:Simple calc>>>\n<<<FILE:index.html>>>\n<!DOCTYPE html><html><head><link rel=\"stylesheet\" href=\"styles.css\"></head><body><h1>Calc</h1><script src=\"app.js\"></script></body></html>";
        var p1 = CodingEngine.Parse(truncated, "build a calculator");
        Assert.Single(p1.Files);
        Assert.Equal("index.html", p1.Files[0].Name);
        Assert.Equal("Calc", p1.Title);
        Assert.Contains("<h1>Calc</h1>", p1.Files[0].Content);
        Assert.DoesNotContain("<<<END", p1.Files[0].Content);

        // ---- fenced blocks whose info string IS a file name (```index.html / ```styles.css)
        var fenced = "```index.html\n<!DOCTYPE html><html><head><link rel=\"stylesheet\" href=\"styles.css\"></head><body><div id=\"app\"></div><script src=\"app.js\"></script></body></html>\n```\n```styles.css\nbody { margin: 0; }\n```\n```app.js\nconsole.log('hi');\n```";
        var p2 = CodingEngine.Parse(fenced, "build a page");
        Assert.Equal(3, p2.Files.Count);
        Assert.Contains(p2.Files, f => f.Name == "index.html");
        Assert.Contains(p2.Files, f => f.Name == "styles.css");
        Assert.Contains(p2.Files, f => f.Name == "app.js");

        // ---- broken local references are repaired: HTML links styles.css/app.js but the model named the files style.css/script.js
        var broken = "<<<FILE:index.html>>>\n<!DOCTYPE html><html><head><link rel=\"stylesheet\" href=\"./styles.css?v=2\"></head><body><script src=\"app.js\"></script></body></html>\n<<<END>>>\n<<<FILE:style.css>>>\nbody { color: red; }\n<<<END>>>\n<<<FILE:script.js>>>\nconsole.log('fixed');\n<<<END>>>";
        var p3 = CodingEngine.Parse(broken, "build a page");
        Assert.Contains(p3.Files, f => f.Name == "styles.css");
        Assert.Contains(p3.Files, f => f.Name == "app.js");
        Assert.DoesNotContain(p3.Files, f => f.Name == "style.css");
        Assert.Equal("index.html", CodingEngine.ChooseEntry(p3.Files));
        var project = new CodingProject { Id = "v63-refs", Title = "Refs", EntryFile = CodingEngine.ChooseEntry(p3.Files), Files = p3.Files };
        var html = CodingEngine.BuildPreviewHtml(project);
        Assert.Contains("body { color: red; }", html);
        Assert.Contains("console.log('fixed');", html);
        Assert.DoesNotContain("href=\"./styles.css?v=2\"", html);
        Assert.DoesNotContain("src=\"app.js\"", html);
        var checks = CodingEngine.ConsoleChecks(project);
        Assert.Contains(checks, c => c.Contains("styles.css linked") && c.StartsWith("✓"));
        Assert.Contains(checks, c => c.Contains("app.js linked") && c.StartsWith("✓"));
        Assert.DoesNotContain(checks, c => c.Contains("missing"));

        // ---- continuation helpers
        Assert.True(CodingEngine.NeedsContinuation(truncated));
        Assert.False(CodingEngine.NeedsContinuation("<<<FILE:index.html>>>\n<html></html>\n<<<END>>>"));
        Assert.True(CodingEngine.NeedsContinuation("Sure! Here is an overview of your app in prose."));
        Assert.False(CodingEngine.NeedsContinuation("<!DOCTYPE html><html><body>single file</body></html>"));
        Assert.Equal("<div>hello</div>", CodingEngine.JoinContinuation("<div>hel", "lo</div>"));
        Assert.Equal("<<<END>>>\n<<<FILE:app.js>>>", CodingEngine.JoinContinuation("<<<END>>>\n", "<<<FILE:app.js>>>"));
    }

    [Fact]
    public async Task CodingEngine_GenerateAsync_ContinuesTruncatedReply_AndMergesFiles()
    {
        var dir = TestEnv.TempDir("v63coding");
        Environment.SetEnvironmentVariable("SOLAR_PROJECTS_DIR", Path.Combine(dir, "Projects"));
        int n = 0;
        var handler = new FakeHandler(_ =>
        {
            n++;
            if (n == 1)
            {
                // cut off mid-file (no <<<END>>> for app.js)
                const string first = "<<<TITLE:Counter>>>\n<<<SUMMARY:A simple counter.>>>\n<<<FILE:index.html>>>\n<!DOCTYPE html><html><head><link rel=\"stylesheet\" href=\"styles.css\"></head><body><button id=\"b\">0</button><script src=\"app.js\"></script></body></html>\n<<<END>>>\n<<<FILE:styles.css>>>\nbutton { padding: 8px; }\n<<<END>>>\n<<<FILE:app.js>>>\nlet n = 0;\ndocument.getElementById('b').addEventListener('click', () => { n++;";
                return FakeHandler.Json(JsonSerializer.Serialize(new { choices = new[] { new { finish_reason = "length", message = new { content = first } } } }));
            }
            return FakeHandler.Json(JsonSerializer.Serialize(new { choices = new[] { new { finish_reason = "stop", message = new { content = " document.getElementById('b').textContent = n; });\n<<<END>>>" } } } }));
        });
        using var ai = new AiEngine(handler) { StreamDelayMs = 0, RetryBackoffMs = 0 };
        using var cts = new CancellationTokenSource(TimeSpan.FromSeconds(40));
        var res = await CodingEngine.GenerateAsync(ai, "Build a counter with index.html, styles.css and app.js", null, cts.Token);
        Assert.True(res.Ok, res.Error);
        Assert.Equal(2, handler.Requests.Count); // one continuation call
        Assert.Contains("Continue the project", handler.Bodies[1]);
        var files = res.Project!.Files;
        Assert.Equal(3, files.Count);
        var js = files.First(f => f.Name == "app.js");
        Assert.Contains("let n = 0;", js.Content);
        Assert.Contains("textContent = n; });", js.Content);
        Assert.DoesNotContain("<<<END", js.Content); // the terminator is the block boundary, not file content
        Assert.Contains("addEventListener('click'", js.Content);
        Assert.DoesNotContain("<<<FILE", js.Content);
    }

    /* ================================================================== 4. bug-audit regressions */

    [Fact]
    public async Task Audit_6_1_0_BugFixes_RegressionGuards()
    {
        // ---- ProjectsDir: Windows %LOCALAPPDATA%\Solar\Projects vs macOS/Linux DataDir\Projects (no doubled “Solar/Solar”)
        Assert.Equal(Path.Combine(@"C:\Users\m\AppData\Local", "Solar", "Projects"), AppPaths.ProjectsDirFor(true, @"C:\Users\m\AppData\Local", @"C:\Users\m\AppData\Roaming\Solar"));
        var macDir = AppPaths.ProjectsDirFor(false, Path.Combine("/home/m", "Library", "Application Support", "Solar"), Path.Combine("/home/m", "Library", "Application Support", "Solar"));
        Assert.Equal(Path.Combine("/home/m", "Library", "Application Support", "Solar", "Projects"), macDir);
        Assert.DoesNotContain(Path.Combine("Solar", "Solar"), macDir);
        var linuxDir = AppPaths.ProjectsDirFor(false, "/home/m/.config/Solar", "/home/m/.config/Solar");
        Assert.Equal(Path.Combine("/home/m/.config/Solar", "Projects"), linuxDir);
        Assert.DoesNotContain(Path.Combine("Solar", "Solar"), linuxDir);

        // ---- WeatherEngine.ParseForecast hourly IsDay: missing is_day array defaults to daytime (was always false)
        var place = new PlaceSuggestion("New York", "New York", "United States", 40.7, -74.0, "America/New_York");
        var forecastJson = "{\"current\":{\"time\":\"2026-12-29T09:00\",\"temperature_2m\":4.1,\"apparent_temperature\":1.0,\"relative_humidity_2m\":60,\"wind_speed_10m\":8,\"wind_direction_10m\":200,\"weather_code\":1,\"is_day\":1},\"hourly\":{\"time\":[\"2026-12-29T09:00\",\"2026-12-29T10:00\"],\"temperature_2m\":[4.1,5.0],\"precipitation_probability\":[10,20],\"weather_code\":[1,2],\"wind_speed_10m\":[8,9],\"wind_direction_10m\":[200,210]},\"daily\":{\"time\":[\"2026-12-29\"],\"temperature_2m_max\":[8],\"temperature_2m_min\":[1],\"weather_code\":[2],\"precipitation_probability_max\":[20],\"uv_index_max\":[2],\"sunrise\":[\"2026-12-29T07:15\"],\"sunset\":[\"2026-12-29T16:35\"]}}";
        var snap = WeatherEngine.ParseForecast(forecastJson, place);
        Assert.Equal(2, snap.Hours.Count);
        Assert.All(snap.Hours, h => Assert.True(h.IsDay, "missing is_day must default to daytime"));
        Assert.Equal("New York", snap.PlaceName);

        // ---- SolarStore: serialized atomic Save never corrupts the file; malformed backups are refused
        var storeDir = TestEnv.TempDir("v63store");
        var storePath = Path.Combine(storeDir, "solar-data.json");
        var store = new SolarStore(storePath);
        store.Load();
        store.Data.Settings.Theme = "dark";
        await Task.WhenAll(Enumerable.Range(0, 24).Select(_ => Task.Run(() => store.Save())));
        using (var doc = JsonDocument.Parse(File.ReadAllText(storePath))) Assert.Equal(JsonValueKind.Object, doc.RootElement.ValueKind);
        var reloaded = new SolarStore(storePath);
        reloaded.Load();
        Assert.Equal("dark", reloaded.Data.Settings.Theme);
        Assert.False(Directory.GetFiles(storeDir, "*.tmp").Any(), "no temp file is left behind");
        Assert.False(store.ImportBackup("not json at all"));
        Assert.False(store.ImportBackup("{\"Settings\": 12345}"));
        Assert.False(store.ImportBackup("[]"));
        Assert.Equal("dark", store.Data.Settings.Theme); // a refused import leaves the live data untouched

        // ---- Explore: per-section refresh version guards + configured region
        var exSrc = Source("src/Solar.Desktop/Views/ExploreView.cs");
        Assert.Contains("_weatherLoadVersion", exSrc);
        Assert.Contains("_marketLoadVersion", exSrc);
        Assert.Contains("_fxLoadVersion", exSrc);
        Assert.Contains("await Sh.News.FetchAsync(category, Sh.NewsRegion, 40)", exSrc);
        Assert.Contains("if (version != _weatherLoadVersion) return;", exSrc);
        Assert.Contains("if (version != _fxLoadVersion) return;", exSrc);

        // ---- ChatView: previous CTS disposed + coding throttle stopped + unexpected errors logged
        var chatSrc = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.Contains("_cts?.Dispose();", chatSrc);
        Assert.Contains("_codingThrottle.Stop()", chatSrc);
        Assert.Contains("CrashLog.Write(\"ChatView.SendAsync\"", chatSrc);

        // ---- CodingWindow stops the highlight debounce on Closed
        var cwSrc = Source("src/Solar.Desktop/Views/CodingWindow.cs");
        var closedIdx = cwSrc.IndexOf("Closed += (_, _) =>", StringComparison.Ordinal);
        Assert.True(closedIdx > 0);
        Assert.Contains("_highlightDebounce.Stop();", cwSrc.Substring(closedIdx, Math.Min(500, cwSrc.Length - closedIdx)));

        // ---- Tasks: Due field parsed invariantly first
        var tasksSrc = Source("src/Solar.Desktop/Views/TasksView.cs");
        Assert.Contains("TryParseExact", tasksSrc);
        Assert.Contains("\"yyyy-MM-dd\"", tasksSrc);

        // ---- ImageEngine: cooldown map is thread-safe
        var imgSrc = Source("src/Solar.Core/Services/ImageEngine.cs");
        Assert.Contains("lock (_cooldown)", imgSrc);

        // ---- SearchBrain: evergreen questions skip the search round-trip; live/factual ones still search
        foreach (var p in new[] { "What is a variable?", "How does TCP work?", "Why is the sky blue?", "Define entropy", "Explain how recursion works", "How do I make a cake?" })
            Assert.False(SearchBrain.ShouldRunWebSearch(p), "should NOT search: " + p);
        foreach (var p in new[] { "What is the latest news on the Mars mission?", "Who won the game today?", "What is the price of Bitcoin right now?", "What is the capital of France?", "What is the Eiffel Tower?", "Who is the CEO of OpenAI in 2026?", "What's the weather in Tokyo tomorrow?" })
            Assert.True(SearchBrain.ShouldRunWebSearch(p), "should search: " + p);

        // ---- offline wording is grammatical
        Assert.Contains("while you’re offline", AiEngine.OfflineAnswer("tell me a joke about quantum gravity"));
    }

    /* ================================================================== 5. version + packaging */

    [Fact]
    public void Version_6_1_0_Everywhere_And_Installer_Notes()
    {
        Assert.Equal("6.1.0", AppInfo.Version);
        Assert.Equal("6.1.0.0", AppInfo.VersionQuad);
        Assert.Equal("Solar-Setup-6.1.0.exe", AppInfo.SetupName);
        Assert.Contains("<Version>6.1.0</Version>", Source("src/Solar.Desktop/Solar.Desktop.csproj"));
        Assert.Contains("<FileVersion>6.1.0.0</FileVersion>", Source("src/Solar.Desktop/Solar.Desktop.csproj"));
        Assert.Contains("<Version>6.1.0</Version>", Source("src/Solar.Core/Solar.Core.csproj"));
        Assert.Contains("<Version>6.1.0.0</Version>", Source("src/Solar.Setup/Solar.Setup.csproj"));
        Assert.Contains("<AssemblyName>Solar-Setup-6.1.0</AssemblyName>", Source("src/Solar.Setup/Solar.Setup.csproj"));
        Assert.Contains("Solar-Setup-6.1.0", Source("src/Solar.Setup/Ui.cs"));
        Assert.Contains("avares://Solar-Setup-6.1.0/", Source("src/Solar.Setup/Views/SetupWindow.axaml"));
        Assert.Contains("6.1.0", Source("NOTES.md"));
        var downloads = Path.GetFullPath(Path.Combine(TestEnv.Root, "..", "..", "downloads"));
        Assert.True(File.Exists(Path.Combine(downloads, "Solar-Setup-6.1.0.exe")), "Solar-Setup-6.1.0.exe missing at " + Path.Combine(downloads, "Solar-Setup-6.1.0.exe"));
    }
}
