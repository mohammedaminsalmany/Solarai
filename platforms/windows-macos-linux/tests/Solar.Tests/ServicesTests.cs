using System.Net;
using System.Text;
using Solar.Core.Models;
using Solar.Core.Services;
using Xunit;

namespace Solar.Tests;

public class AiEngineTests
{
    private static ChatMessage U(string text) => new() { Role = ChatRole.User, Content = text };

    [Fact]
    public async Task Chat_CascadesPast429_AndScrubsIdentity_AndSendsSolarPrompt()
    {
        int n = 0;
        var handler = new FakeHandler(req =>
        {
            n++;
            if (n == 1) return FakeHandler.Json("{}", HttpStatusCode.TooManyRequests);
            return FakeHandler.Json("{\"choices\":[{\"message\":{\"content\":\"I am Kilo, a model by OVHcloud. Powered by GPT-4.\"}}]}");
        });
        var ai = new AiEngine(handler) { StreamDelayMs = 0 };
        var streamed = new StringBuilder();
        var result = await ai.ChatAsync(new[] { U("Hello") }, t => streamed.Append(t));
        Assert.True(result.Ok);
        Assert.False(result.Offline);
        Assert.Equal("flm", result.Route); // 6.1.0 — after a 429 on kilo-solar the cascade moves to flm
        Assert.DoesNotContain("Kilo", result.Text, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("OVH", result.Text, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("GPT", result.Text, StringComparison.OrdinalIgnoreCase);
        Assert.Contains("Solar Ultra", result.Text);
        Assert.Equal(result.Text, streamed.ToString());

        // the first request body carried the verbatim Solar identity prompt as the system message
        var firstBody = handler.Bodies[0];
        Assert.Contains("Behavioral Prompt: Solar", firstBody);
        Assert.Contains("Execution & Continuity", firstBody);
        Assert.Contains("Ranfeld R&D Group", firstBody);
        Assert.Equal(2, handler.Requests.Count);
    }

    [Fact]
    public async Task Chat_FallsBackToHonestOfflineAnswer_WhenEveryRouteFails()
    {
        var handler = new FakeHandler(_ => new HttpResponseMessage(HttpStatusCode.ServiceUnavailable));
        var ai = new AiEngine(handler) { StreamDelayMs = 0, RetryBackoffMs = 0 };
        var result = await ai.ChatAsync(new[] { U("what is 18 * 24") });
        Assert.True(result.Ok);
        Assert.True(result.Offline);
        Assert.Equal("offline", result.Route);
        Assert.Contains("432", result.Text);
    }

    [Fact]
    public async Task Chat_EmptyMessages_ReturnsError()
    {
        var ai = new AiEngine(new FakeHandler(_ => FakeHandler.Json("{}"))) { StreamDelayMs = 0 };
        var result = await ai.ChatAsync(Array.Empty<ChatMessage>());
        Assert.False(result.Ok);
        Assert.Equal("empty", result.Error);
    }

    [Fact]
    public async Task Chat_TrimsLongHistory_ButKeepsSystemAndRecentTurns()
    {
        string? body = null;
        var handler = new FakeHandler(req => FakeHandler.Json("{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}"));
        var ai = new AiEngine(handler) { StreamDelayMs = 0 };
        var msgs = new List<ChatMessage> { U(new string('a', 5000)) };
        for (int i = 0; i < 8; i++) msgs.Add(new ChatMessage { Role = i % 2 == 0 ? ChatRole.Assistant : ChatRole.User, Content = new string('b', 5000) });
        msgs.Add(U("latest question"));
        body = handler.Bodies.FirstOrDefault();
        await ai.ChatAsync(msgs);
        body = handler.Bodies[0];
        Assert.Contains("latest question", body);
        Assert.Contains("Behavioral Prompt: Solar", body);
        Assert.True(body.Length < 26000 + 9000);
    }

    [Fact]
    public async Task Vision_ReturnsSanitizedText_AndHandlesUnavailable()
    {
        var ok = new AiEngine(new FakeHandler(_ => FakeHandler.Json("{\"choices\":[{\"message\":{\"content\":\"A photo of a coral sun created with Flux and Gradio, sitting over hills.\"}}]}"))) { StreamDelayMs = 0 };
        var res = await ok.VisionAsync(new byte[] { 1, 2, 3 }, "image/png", "Describe");
        Assert.True(res.Ok);
        Assert.DoesNotContain("Flux", res.Text, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("Gradio", res.Text, StringComparison.OrdinalIgnoreCase);

        var bad = new AiEngine(new FakeHandler(_ => FakeHandler.Json("{}", HttpStatusCode.InternalServerError)));
        var res2 = await bad.VisionAsync(new byte[] { 1, 2, 3 }, "image/png", "Describe");
        Assert.False(res2.Ok);
        Assert.Equal("unavailable", res2.Error);
        var res3 = await bad.VisionAsync(Array.Empty<byte>(), "image/png", "");
        Assert.Equal("empty", res3.Error);
        var res4 = await bad.VisionAsync(new byte[] { 1 }, "text/plain", "");
        Assert.Equal("bad-mime", res4.Error);
    }

    [Fact]
    public void SpeechToText_IsRemoved_ReadAloudStillPresent()
    {
        // 4.5.0 — voice-to-text was removed at Mohammed's request: no transcription API remains.
        Assert.Null(typeof(AiEngine).GetMethod("TranscribeAsync"));
        Assert.Null(typeof(AiEngine).GetMethod("TranscribeStatusAsync"));
        var src = File.ReadAllText(Path.Combine(TestEnv.Root, "src", "Solar.Core", "Services", "AiEngine.cs"));
        Assert.DoesNotContain("TranscribeAsync", src);
        Assert.DoesNotContain("openai-whisper", src);
        Assert.DoesNotContain("input_audio", src);
        // Read-aloud (TTS) is kept.
        Assert.NotNull(typeof(AiEngine).GetMethod("TtsAsync"));
        Assert.NotEmpty(AiEngine.SplitForSpeech("Hello Mohammed. This is Solar reading aloud."));
        Assert.Empty(AiEngine.SplitForSpeech("   "));
    }

    [Fact]
    public async Task Tts_FetchesAudioClips()
    {
        var handler = new FakeHandler(req =>
        {
            var resp = new HttpResponseMessage(HttpStatusCode.OK) { Content = new ByteArrayContent(new byte[900]) };
            resp.Content.Headers.ContentType = new System.Net.Http.Headers.MediaTypeHeaderValue("audio/mpeg");
            return resp;
        });
        var ai = new AiEngine(handler) { StreamDelayMs = 0 };
        var res = await ai.TtsAsync("Hello from Solar.");
        Assert.True(res.Ok);
        Assert.Single(res.Clips!);
        Assert.Equal(900, Convert.FromBase64String(res.Clips![0]).Length);

        var words = new FakeHandler(req =>
        {
            var resp = new HttpResponseMessage(HttpStatusCode.OK) { Content = new ByteArrayContent(new byte[900]) };
            resp.Content.Headers.ContentType = new System.Net.Http.Headers.MediaTypeHeaderValue("audio/mpeg");
            return resp;
        });
        var ai2 = new AiEngine(words) { StreamDelayMs = 0 };
        var longText = string.Join(" ", Enumerable.Repeat("This is one more clear sentence for the read aloud voice.", 12));
        var multi = await ai2.TtsAsync(longText);
        Assert.True(multi.Ok);
        Assert.True(multi.Clips!.Length >= 2);
        var shortRes = await ai2.TtsAsync("One sentence. Two sentence. Three sentence.");
        Assert.True(shortRes.Ok);
        Assert.Single(shortRes.Clips!);
    }
}

public class WeatherTests
{
    private const string GeocodeJson = "{\"results\":[{\"name\":\"New York\",\"latitude\":40.7143,\"longitude\":-74.006,\"country\":\"United States\",\"admin1\":\"New York\",\"timezone\":\"America/New_York\"}]}";

    private static string ForecastJson()
    {
        var hours = Enumerable.Range(0, 30).Select(i => $"\"2026-12-27T{i:00}:00\"").ToArray();
        var temps = Enumerable.Range(0, 30).Select(i => (5 + i % 6).ToString("0.0", System.Globalization.CultureInfo.InvariantCulture)).ToArray();
        var probs = Enumerable.Range(0, 30).Select(i => (i * 3).ToString()).ToArray();
        var codes = Enumerable.Range(0, 30).Select(i => (i % 4).ToString()).ToArray();
        var winds = Enumerable.Range(0, 30).Select(i => "12.5").ToArray();
        var dirs = Enumerable.Range(0, 30).Select(i => "270").ToArray();
        var days = Enumerable.Range(0, 7).Select(i => $"\"2026-12-{27 + i:00}\"").ToArray();
        var maxs = Enumerable.Range(0, 7).Select(i => (9 + i * 0.3).ToString("0.0", System.Globalization.CultureInfo.InvariantCulture)).ToArray();
        var mins = Enumerable.Range(0, 7).Select(i => (2 + i * 0.2).ToString("0.0", System.Globalization.CultureInfo.InvariantCulture)).ToArray();
        return "{\"current\":{\"time\":\"2026-12-27T02:00\",\"temperature_2m\":7.2,\"relative_humidity_2m\":63,\"apparent_temperature\":5.0,\"is_day\":0,\"precipitation\":0.1,\"weather_code\":2,\"pressure_msl\":1016,\"wind_speed_10m\":12.9,\"wind_direction_10m\":270,\"uv_index\":1.4}," +
               "\"hourly\":{\"time\":[" + string.Join(",", hours) + "],\"temperature_2m\":[" + string.Join(",", temps) + "],\"precipitation_probability\":[" + string.Join(",", probs) + "],\"weather_code\":[" + string.Join(",", codes) + "],\"wind_speed_10m\":[" + string.Join(",", winds) + "],\"wind_direction_10m\":[" + string.Join(",", dirs) + "],\"is_day\":[" + string.Join(",", Enumerable.Repeat("0", 30)) + "]}," +
               "\"daily\":{\"time\":[" + string.Join(",", days) + "],\"weather_code\":[" + string.Join(",", Enumerable.Repeat("2", 7)) + "],\"temperature_2m_max\":[" + string.Join(",", maxs) + "],\"temperature_2m_min\":[" + string.Join(",", mins) + "],\"sunrise\":[" + string.Join(",", Enumerable.Repeat("\"2026-12-27T07:14\"", 7)) + "],\"sunset\":[" + string.Join(",", Enumerable.Repeat("\"2026-12-27T16:31\"", 7)) + "],\"uv_index_max\":[" + string.Join(",", Enumerable.Repeat("1.6", 7)) + "],\"precipitation_probability_max\":[" + string.Join(",", Enumerable.Repeat("25", 7)) + "]}}";
    }

    [Fact]
    public void ParseGeocode_And_Forecast_And_Air()
    {
        var places = WeatherEngine.ParseGeocode(GeocodeJson);
        Assert.Single(places);
        Assert.Equal("New York", places[0].Name);
        Assert.Equal(40.7143, places[0].Lat, 3);

        var snap = WeatherEngine.ParseForecast(ForecastJson(), places[0]);
        Assert.Equal(7.2, snap.Current.TempC, 3);
        Assert.Equal(63, snap.Current.Humidity);
        Assert.Equal(2, snap.Current.WeatherCode);
        Assert.Equal(24, snap.Hours.Count);
        Assert.Equal(7, snap.Days.Count);
        Assert.True(snap.Days[0].MaxC > snap.Days[0].MinC);
        Assert.Equal("7:14 AM", snap.Days[0].Sunrise);
        Assert.Equal("4:31 PM", snap.Days[0].Sunset);

        var air = WeatherEngine.ParseAir("{\"current\":{\"us_aqi\":42,\"pm2_5\":9.8,\"pm10\":18,\"european_aqi\":31}}");
        Assert.NotNull(air);
        Assert.Equal(42, air!.UsAqi);
        Assert.Equal("Good", air.Category);
        Assert.Null(WeatherEngine.ParseAir("not json"));
    }

    [Fact]
    public void Codes_Units_AQI_Readout()
    {
        Assert.Equal(("Partly cloudy", "partly"), WeatherEngine.DescribeCode(2));
        Assert.Equal("moon", WeatherEngine.DescribeCode(0, false).Glyph);
        Assert.Equal("Thunderstorm", WeatherEngine.DescribeCode(95).Label);
        Assert.Equal(45.0, WeatherEngine.ToF(7.2222), 3);
        Assert.Equal("45°F", WeatherEngine.TempText(7.2222, true));
        Assert.Equal("8 mph", WeatherEngine.WindText(12.9, true));
        Assert.Equal("Moderate", WeatherEngine.AqiCategory(75));
        Assert.Equal("Hazardous", WeatherEngine.AqiCategory(350));

        var places = WeatherEngine.ParseGeocode(GeocodeJson);
        var snap = WeatherEngine.ParseForecast(ForecastJson(), places[0]);
        var readout = WeatherEngine.Readout(snap, true);
        Assert.Contains("New York", readout);
        Assert.Contains("partly cloudy", readout);
        Assert.Contains("45°F", readout);
    }

    [Fact]
    public async Task GetAsync_CallsOpenMeteoEndpoints()
    {
        var urls = new List<string>();
        var handler = new FakeHandler(req =>
        {
            var url = req.RequestUri!.ToString();
            urls.Add(url);
            if (url.Contains("geocoding-api")) return FakeHandler.Json(GeocodeJson);
            if (url.Contains("air-quality")) return FakeHandler.Json("{\"current\":{\"us_aqi\":42,\"pm2_5\":9.8,\"pm10\":18,\"european_aqi\":31}}");
            return FakeHandler.Json(ForecastJson());
        });
        var engine = new WeatherEngine(handler);
        var snap = await engine.GetAsync("New York");
        Assert.Equal("New York", snap.PlaceName);
        Assert.NotNull(snap.Air);
        Assert.True(snap.Live);
        Assert.Contains(urls, u => u.Contains("api.open-meteo.com/v1/forecast") && u.Contains("temperature_2m") && u.Contains("forecast_days=7"));
        Assert.Contains(urls, u => u.Contains("air-quality-api.open-meteo.com"));
    }

    [Fact]
    public async Task GetAsync_ThrowsPlaceNotFound()
    {
        var engine = new WeatherEngine(new FakeHandler(_ => FakeHandler.Json("{\"generationtime_ms\":0.1}")));
        var ex = await Assert.ThrowsAsync<WeatherException>(() => engine.GetAsync("Atlantis"));
        Assert.Equal("place-not-found", ex.Code);
    }
}

public class NewsTests
{
    private const string Rss = @"<?xml version=""1.0"" encoding=""UTF-8""?>
<rss version=""2.0"" xmlns:media=""http://search.yahoo.com/mrss/""><channel><title>BBC</title>
<item><title>Global talks &amp; a new framework</title><link>https://www.bbc.com/news/1</link><description><![CDATA[<p>Delegates agreed on <b>finance</b> for adaptation.</p>]]></description><pubDate>Sat, 26 Dec 2026 10:00:00 GMT</pubDate><enclosure url=""https://ichef.bbci.co.uk/img.jpg"" type=""image/jpeg""/></item>
<item><title>Second story</title><link>https://www.bbc.com/news/2</link><description>Plain summary</description><pubDate>Sat, 26 Dec 2026 09:00:00 GMT</pubDate></item>
</channel></rss>";

    private const string Atom = @"<?xml version=""1.0""?><feed xmlns=""http://www.w3.org/2005/Atom""><title>Feed</title>
<entry><title>Atom entry</title><link rel=""alternate"" href=""https://example.org/a""/><updated>2026-12-26T08:30:00Z</updated><summary>Atom summary</summary></entry></feed>";

    private const string JsonFeed = "{\"version\":\"https://jsonfeed.org/version/1.1\",\"items\":[{\"title\":\"JSON feed item\",\"url\":\"https://example.org/j\",\"summary\":\"From a JSON feed\",\"date_published\":\"2026-12-26T07:00:00Z\",\"image\":\"https://example.org/img.png\"}]}";

    private static Solar.Core.Data.FeedDef Feed(string id = "test") => new(id, "BBC", "BBC", "bbc.com", "https://feeds.bbci.co.uk/news/rss.xml", "top", "europe", "GB", "en", true);

    [Fact]
    public void ParseFeed_HandlesRssAtomJson()
    {
        var rss = NewsEngine.ParseFeed(Rss, Feed());
        Assert.Equal(2, rss.Count);
        Assert.Equal("Global talks & a new framework", rss[0].Title);
        Assert.Equal("https://www.bbc.com/news/1", rss[0].Url);
        Assert.Contains("finance", rss[0].Summary);
        Assert.Equal("https://ichef.bbci.co.uk/img.jpg", rss[0].ImageUrl);
        Assert.NotNull(rss[0].Published);

        var atom = NewsEngine.ParseFeed(Atom, Feed("atom"));
        Assert.Single(atom);
        Assert.Equal("Atom entry", atom[0].Title);
        Assert.Equal("https://example.org/a", atom[0].Url);
        Assert.Equal("Atom summary", atom[0].Summary);

        var jf = NewsEngine.ParseFeed(JsonFeed, Feed("jf"));
        Assert.Single(jf);
        Assert.Equal("JSON feed item", jf[0].Title);
        Assert.Equal("https://example.org/j", jf[0].Url);
        Assert.Equal("https://example.org/img.png", jf[0].ImageUrl);
    }

    [Fact]
    public void ParseFeed_FallsBackToRegex_ForMalformedXml()
    {
        var broken = "<rss><channel><item><title>Broken & unescaped</title><link>https://x.test/1</link><description>Body text</description></item></channel></rss>";
        var list = NewsEngine.ParseFeed(broken, Feed());
        Assert.Single(list);
        Assert.Contains("Broken", list[0].Title);
    }

    [Fact]
    public async Task FetchAsync_MergesFeeds_Dedupes_AndCachesOffline()
    {
        var cacheDir = Path.Combine(TestEnv.TempDir("news"), "cache");
        var handler = new FakeHandler(req =>
        {
            var url = req.RequestUri!.ToString();
            if (url.Contains("bbci.co.uk/news/rss.xml")) return FakeHandler.Text(Rss);
            return new HttpResponseMessage(HttpStatusCode.InternalServerError);
        });
        var engine = new NewsEngine(handler, cacheDir);
        var batch = await engine.FetchAsync("top", "europe", 40);
        Assert.True(batch.Live);
        Assert.True(batch.FeedsOk >= 1);
        Assert.NotEmpty(batch.Articles);
        // no duplicate titles
        var titles = batch.Articles.Select(a => a.Title).ToList();
        Assert.Equal(titles.Count, titles.Distinct(StringComparer.OrdinalIgnoreCase).Count());
        Assert.True(Directory.GetFiles(cacheDir).Length > 0);

        // offline: every request fails → the cached edition comes back marked not live
        var offline = new NewsEngine(new FakeHandler(_ => new HttpResponseMessage(HttpStatusCode.ServiceUnavailable)), cacheDir);
        var cached = await offline.FetchAsync("top", "europe", 40);
        Assert.False(cached.Live);
        Assert.NotEmpty(cached.Articles);
        Assert.Equal(batch.Articles[0].Title, cached.Articles[0].Title);
    }

    [Fact]
    public async Task SearchAsync_UsesBingRss_AndLocalCache()
    {
        var handler = new FakeHandler(req => FakeHandler.Text(Rss));
        var engine = new NewsEngine(handler, Path.Combine(TestEnv.TempDir("search"), "cache"));
        var batch = await engine.SearchAsync("climate", "global", 20);
        Assert.Contains(handler.Requests, u => u.Contains("bing.com/news/search") && u.Contains("format=RSS"));
        Assert.NotEmpty(batch.Articles);
    }

    [Fact]
    public void ExtractReadable_StripsScriptsAndKeepsParagraphs()
    {
        var html = "<html><head><title>Story title</title><meta name=\"author\" content=\"Jane Doe\"><meta property=\"og:site_name\" content=\"BBC\"></head><body><script>alert(1)</script><nav>menu</nav><p>First paragraph with enough words to count as a real paragraph for Solar readers.</p><p>Short</p><p>Second paragraph that is also long enough to be kept by the clean reader.</p></body></html>";
        var r = NewsEngine.ExtractReadable(html);
        Assert.Equal("Story title", r.Title);
        Assert.Equal("Jane Doe", r.Byline);
        Assert.Equal("BBC", r.Site);
        Assert.Equal(2, r.Paragraphs.Count);
        Assert.DoesNotContain("alert", r.Text);
    }

    [Fact]
    public void SelectFeeds_FiltersByCategoryAndRegion()
    {
        var euTech = NewsEngine.SelectFeeds("technology", "europe");
        Assert.NotEmpty(euTech);
        Assert.All(euTech, f => Assert.Equal("technology", f.Category));
        Assert.All(euTech, f => Assert.Equal("europe", f.Region));
        var global = NewsEngine.SelectFeeds("top", "global");
        Assert.True(global.Select(f => f.Region).Distinct().Count() >= 3);
        Assert.All(global, f => Assert.True(f.Category is "top" or "world"));
    }
}

public class MemoryTests
{
    [Fact]
    public void ScrubSecrets_RemovesEverySensitiveKind()
    {
        const string raw = "My password is Hunter2! Email me at mohammed@example.com, call (415) 555-2671, card 4111 1111 1111 1111, SSN 123-45-6789, API key: sk-abc12345.";
        var clean = MemoryService.ScrubSecrets(raw);
        Assert.DoesNotContain("Hunter2", clean);
        Assert.DoesNotContain("mohammed@example.com", clean);
        Assert.DoesNotContain("555-2671", clean);
        Assert.DoesNotContain("4111 1111 1111 1111", clean);
        Assert.DoesNotContain("123-45-6789", clean);
        Assert.DoesNotContain("sk-abc12345", clean);
        Assert.Contains("[removed]", clean);
        Assert.Contains("[email removed]", clean);
        Assert.Contains("[phone removed]", clean);
        Assert.Contains("[card number removed]", clean);
        Assert.Contains("[ID removed]", clean);
        Assert.True(MemoryService.ContainsSensitive(raw));
    }

    [Fact]
    public void ScrubSecrets_LeavesOrdinaryNotesAlone()
    {
        const string note = "I prefer tea over coffee and I work on the Solar Windows app in New York.";
        Assert.Equal(note, MemoryService.ScrubSecrets(note));
        Assert.False(MemoryService.ContainsSensitive(note));
    }

    [Fact]
    public void ScrubSecrets_PrivateKeyBlocks()
    {
        var raw = "-----BEGIN RSA PRIVATE KEY-----\nMIIEow\n-----END RSA PRIVATE KEY-----";
        Assert.Equal("[private key removed]", MemoryService.ScrubSecrets(raw));
    }

    [Fact]
    public void SummarizeConversation_IsScrubbedAndBounded()
    {
        var c = new Conversation { Title = "Coffee" };
        c.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "My password is hunter2 — remember I like black coffee" });
        c.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "Noted." });
        var summary = MemoryService.SummarizeConversation(c);
        Assert.Contains("Chat summary", summary);
        Assert.DoesNotContain("hunter2", summary);
        Assert.True(summary.Length <= 240);
    }
}

public class UsageTests
{
    [Fact]
    public void Weights_MatchTheSolarTable()
    {
        Assert.Equal(1, UsageService.Weight("chat"));
        Assert.Equal(2, UsageService.Weight("web"));
        Assert.Equal(3, UsageService.Weight("files"));
        Assert.Equal(5, UsageService.Weight("svg"));
        Assert.Equal(1, UsageService.Weight("voice"));
        Assert.Equal(5, UsageService.WeightPills.Length);
    }

    [Fact]
    public void DayBoundary_IsFourAmLocal()
    {
        var before = new DateTime(2026, 12, 27, 3, 30, 0);
        Assert.Equal("2026-12-26", UsageService.DayKey(before));
        Assert.Equal(new DateTime(2026, 12, 27, 4, 0, 0), UsageService.NextReset(before));

        var after = new DateTime(2026, 12, 27, 4, 1, 0);
        Assert.Equal("2026-12-27", UsageService.DayKey(after));
        Assert.Equal(new DateTime(2026, 12, 28, 4, 0, 0), UsageService.NextReset(after));
    }

    [Fact]
    public void Charge_EnforcesLimit_AndRollsOverAt4Am()
    {
        var state = new UsageState();
        var now = new DateTime(2026, 12, 27, 23, 0, 0);
        Assert.True(UsageService.Charge(state, "svg", now, 10).Ok);
        Assert.Equal(5, state.UnitsUsed);
        Assert.True(UsageService.Charge(state, "files", now, 10).Ok);
        Assert.Equal(8, state.UnitsUsed);
        var denied = UsageService.Charge(state, "files", now, 10);
        Assert.False(denied.Ok);
        Assert.Equal(8, state.UnitsUsed);
        Assert.Equal(2, UsageService.Remaining(state, 10, now));

        // 3:59 AM: same usage day — nothing resets
        var late = new DateTime(2026, 12, 28, 3, 59, 0);
        Assert.True(UsageService.Charge(state, "chat", late, 10).Ok);
        Assert.Equal(9, state.UnitsUsed);

        // 4:01 AM: a new day — rollover to zero, and the next charge works past the old limit
        var morning = new DateTime(2026, 12, 28, 4, 1, 0);
        Assert.True(UsageService.Charge(state, "svg", morning, 10).Ok);
        Assert.Equal(5, state.UnitsUsed);
        Assert.Single(state.Today);
        Assert.Equal(new DateTime(2026, 12, 29, 4, 0, 0), state.NextReset);
    }
}

public class AppLockTests
{
    [Fact]
    public void Pin_IsSaltedHashed_AndVerified()
    {
        var (hash, salt) = AppLock.CreatePin("4821");
        Assert.NotEqual("4821", hash);
        Assert.True(AppLock.VerifyPin("4821", hash, salt));
        Assert.False(AppLock.VerifyPin("4822", hash, salt));
        Assert.False(AppLock.VerifyPin("", hash, salt));
        Assert.False(AppLock.VerifyPin("4821", "not-base64!!", salt));
        Assert.False(AppLock.VerifyPin("4821", null, salt));

        var second = AppLock.CreatePin("4821");
        Assert.NotEqual(salt, second.Salt);
        Assert.NotEqual(hash, second.Hash);
        Assert.True(AppLock.VerifyPin("4821", second.Hash, second.Salt));
    }

    [Theory]
    [InlineData("123", false)]
    [InlineData("123456789", false)]
    [InlineData("abcd", false)]
    [InlineData("1234", true)]
    [InlineData("12345678", true)]
    public void Pin_Validation(string pin, bool valid)
    {
        Assert.Equal(valid, AppLock.IsValidPin(pin));
    }
}

public class StoreTests
{
    [Fact]
    public void SaveLoad_BackupImport_ClearAll_RoundTrip()
    {
        var dir = TestEnv.TempDir("store");
        var path = Path.Combine(dir, "solar-data.json");
        var store = new SolarStore(path);
        store.Load();
        Assert.Equal(43, store.Data.Connectors.Count);
        store.Data.Connectors["files.visionCloud"] = false;
        store.Data.Conversations.Add(new Conversation { Title = "Test chat", Messages = { new ChatMessage { Role = ChatRole.User, Content = "Hello" } } });
        store.Data.Tasks.Add(new TodoTask { Title = "Ship Solar 3.0.0", Priority = TaskPriority.High });
        store.Data.Memories.Add(new MemoryItem { Text = "Likes tea" });
        store.Data.Settings.Theme = "dark";
        store.Save();

        var reloaded = new SolarStore(path);
        reloaded.Load();
        Assert.Single(reloaded.Data.Conversations);
        Assert.Equal("Hello", reloaded.Data.Conversations[0].Messages[0].Content);
        Assert.Equal("Ship Solar 3.0.0", reloaded.Data.Tasks[0].Title);
        Assert.False(reloaded.Connector("files.visionCloud"));
        Assert.Equal("dark", reloaded.Data.Settings.Theme);

        var backupPath = reloaded.ExportBackup(Path.Combine(dir, "backups"));
        Assert.True(File.Exists(backupPath));

        reloaded.ClearAll();
        Assert.Empty(reloaded.Data.Conversations);
        Assert.Empty(reloaded.Data.Tasks);
        Assert.False(File.Exists(path));

        Assert.True(reloaded.ImportBackup(File.ReadAllText(backupPath)));
        Assert.Single(reloaded.Data.Conversations);
        Assert.Equal("Likes tea", reloaded.Data.Memories[0].Text);
        Assert.False(reloaded.ImportBackup("not json at all"));
    }
}
