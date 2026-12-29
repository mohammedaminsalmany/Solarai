using System.Text.Json;
using Solar.Core.Data;
using Solar.Core.Models;
using Solar.Core.Services;

namespace Solar.Shots;

/// <summary>Deterministic demo state for the screenshot harness (the real app uses live services).</summary>
public static class ShotData
{
    public static WeatherSnapshot NewYorkWeather(DateTime now)
    {
        var snap = new WeatherSnapshot
        {
            PlaceName = "New York", Admin = "New York", Country = "United States", Lat = 40.71, Lon = -74.01,
            FetchedAt = now, Live = true, Source = "Open-Meteo",
            Current = new WeatherCurrent { TempC = 7.2, FeelsC = 5.0, Humidity = 63, WindKmh = 12.9, WindDir = 270, PrecipMm = 0, Uv = 1.4, WeatherCode = 2, IsDay = true, PressureHpa = 1016, LocalTime = now },
        };
        int startHour = now.Hour;
        int[] temps = { 7, 6, 6, 5, 5, 6, 7, 8, 9, 10, 11, 11, 11, 10, 10, 9, 8, 7, 6, 6, 5, 5, 4, 4 };
        int[] codes = { 2, 1, 1, 0, 0, 1, 2, 2, 3, 3, 2, 1, 1, 2, 2, 3, 3, 2, 1, 0, 0, 1, 2, 2 };
        double[] precip = { 0, 0, 0, 0, 5, 5, 10, 10, 15, 20, 20, 25, 25, 20, 15, 15, 10, 10, 5, 5, 0, 0, 0, 0 };
        for (int i = 0; i < 24; i++)
        {
            var t = new DateTime(now.Year, now.Month, now.Day, now.Hour, 0, 0).AddHours(i);
            bool day = t.Hour >= 7 && t.Hour < 17;
            snap.Hours.Add(new HourlyPoint { Time = t, TempC = temps[i], Code = codes[i], PrecipProb = precip[i], WindKmh = 9 + (i % 5) * 1.5, WindDir = (270 + i * 8) % 360, IsDay = day });
        }
        double[] max = { 9.4, 10.0, 10.0, 10.6, 11.1, 12.2, 12.8 };
        double[] min = { 2.2, 2.2, 2.2, 2.8, 2.8, 3.3, 3.9 };
        int[] dcodes = { 2, 61, 2, 0, 1, 2, 3 };
        double[] dprecip = { 25, 70, 20, 5, 10, 15, 30 };
        string[] names = { "Today", "Tomorrow" };
        for (int i = 0; i < 7; i++)
        {
            var d = now.Date.AddDays(i);
            snap.Days.Add(new DailyPoint
            {
                Date = d, MaxC = max[i], MinC = min[i], Code = dcodes[i], PrecipProb = dprecip[i], Uv = i == 0 ? 1.6 : 2.1,
                Sunrise = i == 0 ? "7:14 AM" : d.ToString("h:mm tt"), Sunset = i == 0 ? "4:31 PM" : d.ToString("h:mm tt").Replace("AM", "PM"),
            });
        }
        snap.Air = new AirQuality { UsAqi = 42, Pm25 = 9.8, Pm10 = 18, EuropeanAqi = 31, Category = "Good" };
        return snap;
    }

    /// <summary>5.1.0 — deterministic OFFLINE fallback for the Explore Stock Market card. Only used
    /// when the live MarketEngine probe from the sandbox fails; the snapshot is marked Live=false
    /// so the UI never presents these numbers as live quotes.</summary>
    public static MarketSnapshot SampleMarkets(DateTime now)
    {
        var list = new List<MarketQuote>();
        void Add(string key, string symbol, string name, double prev, double price, int points, double wave)
        {
            var spark = new List<double>(points);
            for (int i = 0; i < points; i++)
            {
                double t = points <= 1 ? 1 : i / (double)(points - 1);
                double baseVal = prev + (price - prev) * t;
                double noise = Math.Sin(t * Math.PI * 3.0 + key.Length) * prev * wave
                               + Math.Sin(t * Math.PI * 7.0 + key.Length * 1.7) * prev * wave * 0.45;
                spark.Add(Math.Round(baseVal + (i == points - 1 ? 0 : noise), 2));
            }
            list.Add(new MarketQuote
            {
                Key = key, Symbol = symbol, Name = name, Price = price, PreviousClose = prev, Change = price - prev,
                ChangePercent = prev > 0 ? (price - prev) / prev * 100 : 0, Spark = spark, QuoteTime = now, Currency = "USD",
                QuoteUrl = MarketEngine.QuotePageUrl(symbol),
            });
        }
        Add("sp500", "^GSPC", "S&P 500", 7378.44, 7430.93, 43, 0.0018);
        Add("nasdaq", "^IXIC", "NASDAQ", 25029.00, 25187.15, 43, 0.0024);
        Add("dow", "^DJI", "Dow Jones", 50106.50, 50539.15, 43, 0.0015);
        Add("aapl", "AAPL", "Apple", 342.43, 345.67, 43, 0.0030);
        Add("nvda", "NVDA", "NVIDIA", 140.81, 141.83, 43, 0.0040);
        Add("btc", "BTC-USD", "Bitcoin", 49297.47, 50233.69, 48, 0.0055);
        return new MarketSnapshot { Quotes = list, FetchedAt = now, Live = false, Source = MarketEngine.SourceName, Error = "" };
    }

    /// <summary>6.0.0 — deterministic offline fallback FX fixture (used only if the live probe fails).</summary>
    public static FxSnapshot SampleFx(DateTime now)
    {
        var list = new List<FxQuote>();
        void Add(string key, string symbol, string name, string baseCur, string quoteCur, double prev, double price, int points, double wave)
        {
            var spark = new List<double>(points);
            for (int i = 0; i < points; i++)
            {
                double t = points <= 1 ? 1 : i / (double)(points - 1);
                double baseVal = prev + (price - prev) * t;
                double noise = Math.Sin(t * Math.PI * 3.0 + key.Length) * prev * wave
                               + Math.Sin(t * Math.PI * 7.0 + key.Length * 1.7) * prev * wave * 0.45;
                spark.Add(Math.Round(baseVal + (i == points - 1 ? 0 : noise), 5));
            }
            list.Add(new FxQuote
            {
                Key = key, Symbol = symbol, Name = name, Base = baseCur, Quote = quoteCur, Price = price, PreviousClose = prev,
                Change = price - prev, HasChange = true, ChangePercent = prev > 0 ? (price - prev) / prev * 100 : 0,
                Spark = spark, QuoteTime = now, Source = MarketEngine.SourceName, QuoteUrl = MarketEngine.QuotePageUrl(symbol),
            });
        }
        Add("eurusd", "EURUSD=X", "EUR/USD", "EUR", "USD", 1.0704, 1.0670, 44, 0.0012);
        Add("gbpusd", "GBPUSD=X", "GBP/USD", "GBP", "USD", 1.2796, 1.2758, 44, 0.0012);
        Add("usdjpy", "JPY=X", "USD/JPY", "USD", "JPY", 161.80, 162.67, 44, 0.0010);
        Add("usdchf", "CHF=X", "USD/CHF", "USD", "CHF", 0.8625, 0.8651, 44, 0.0010);
        Add("usdcad", "CAD=X", "USD/CAD", "USD", "CAD", 1.4341, 1.4372, 44, 0.0009);
        Add("usdaud", "AUDUSD=X", "USD/AUD", "USD", "AUD", 1.5423, 1.5370, 44, 0.0014);
        return new FxSnapshot { Quotes = list, FetchedAt = now, Live = false, Source = MarketEngine.SourceName, Error = "" };
    }

    public static string SampleMarkdown => string.Join("\n", new[]
    {
        "Here is a structured reply for your request.",
        "",
        "## Summary",
        "",
        "- First point about your request",
        "- Second point with `inline code`",
        "- Third point to keep in mind",
        "",
        "- [x] Finished step",
        "- [ ] Open step",
        "",
        "> A quoted line from the source.",
        "",
        "| Item | Value |",
        "| --- | --- |",
        "| Status | Ready |",
        "| Units | 1 |",
        "",
        "```javascript",
        "// Solar fixture code",
        "const solar = 'ready';",
        "function greet(name) {",
        "  return solar + ' ' + name;",
        "}",
        "```",
        "",
        "Let me know if you would like more detail.",
    });

    /// <summary>Locates the repo root (the folder holding fixtures/) from the running binary.</summary>
    public static string FindRoot()
    {
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        while (dir is not null && !Directory.Exists(Path.Combine(dir.FullName, "fixtures"))) dir = dir.Parent;
        return dir?.FullName ?? Directory.GetCurrentDirectory();
    }

    public const string AiImageFileName = "solar-image-image-chat.png";

    public static List<Conversation> SampleConversations(DateTime now, WeatherSnapshot weather, string? imagesDir = null)
    {
        var hello = new Conversation
        {
            Id = "hello", Title = "Hello Solar", CreatedAt = now.AddMinutes(-12), UpdatedAt = now.AddMinutes(-10), Pinned = true,
            Messages =
            {
                new ChatMessage { Role = ChatRole.User, Content = "Hello Solar — what can you do?", At = now.AddMinutes(-12) },
                new ChatMessage
                {
                    Role = ChatRole.Assistant, Content = SampleMarkdown, At = now.AddMinutes(-11),
                    Sources = new()
                    {
                        new SourceRef { Publisher = "BBC", Title = "How AI assistants are changing everyday work", Url = "https://www.bbc.com/news/technology", Domain = "bbc.com" },
                        new SourceRef { Publisher = "Reuters", Title = "The quiet rise of private on-device AI", Url = "https://www.reuters.com/technology", Domain = "reuters.com" },
                    },
                },
            },
        };

        var weatherChat = new Conversation
        {
            Id = "weather-chat", Title = "What’s the weather like today?", CreatedAt = now.AddMinutes(-35), UpdatedAt = now.AddMinutes(-33),
            Messages =
            {
                new ChatMessage { Role = ChatRole.User, Content = "What’s the weather like today? What should I wear?", At = now.AddMinutes(-35) },
                new ChatMessage
                {
                    Role = ChatRole.Assistant, At = now.AddMinutes(-34), Weather = weather,
                    Content = "It’s partly cloudy and cool in New York right now, around 45°F — highs near 49°F and lows near 36°F today.\n\nA jacket will feel right. Bring an umbrella if you’re out late — there’s a 25% chance of showers.",
                },
            },
        };

        // 4.2.0 — a REAL AI-generated raster image (1024×1024 PNG produced live by the image engine:
        // Z-Image-Turbo via the anonymous Gradio Space route, saved to fixtures/ai-generated.png).
        var imagePath = Path.Combine(imagesDir ?? AppPaths.ImagesDir, AiImageFileName);
        var imageChat = new Conversation
        {
            Id = "image-chat", Title = "Generate an image of a quiet winter morning", CreatedAt = now.AddMinutes(-55), UpdatedAt = now.AddMinutes(-54),
            Messages =
            {
                new ChatMessage { Role = ChatRole.User, Content = "Generate an image of a quiet winter morning, soft light, photorealistic", At = now.AddMinutes(-55) },
                new ChatMessage
                {
                    Role = ChatRole.Assistant, At = now.AddMinutes(-54), ArtKind = "image",
                    ArtPrompt = "a quiet winter morning, soft light, photorealistic", ArtMarkup = "file:" + imagePath,
                    Content = "Here’s your image — **a quiet winter morning, soft light, photorealistic**.\n\nCreated at 1024×1024 px as a real AI image. Use **Save image…** to keep it on this PC, or **Regenerate** for a fresh take.",
                },
            },
        };

        var newsChat = new Conversation
        {
            Id = "news-chat", Title = "Summarize today’s top news", CreatedAt = now.AddMinutes(-70), UpdatedAt = now.AddMinutes(-69),
            Messages =
            {
                new ChatMessage { Role = ChatRole.User, Content = "Summarize the top news stories today and tell me what matters.", At = now.AddMinutes(-70) },
                new ChatMessage
                {
                    Role = ChatRole.Assistant, At = now.AddMinutes(-69),
                    Content = "Here are today’s top stories from across Solar’s global sources:\n\n1. **Global talks end with a new climate finance framework** — BBC · 2h ago\n   Negotiators agreed on a financing package to help vulnerable countries adapt.\n2. **Markets steady as central banks signal a slower path** — Reuters · 3h ago\n   Investors weighed softer inflation data against cautious rate guidance.\n3. **Chipmakers unveil on-device AI for laptops** — The Verge · 4h ago\n   New silicon promises private assistants that run without the cloud.\n\nPulled live from 8 sources just now — open **News** for the full edition.",
                    Sources = new()
                    {
                        new SourceRef { Publisher = "BBC", Title = "Global talks end with a new climate finance framework", Url = "https://www.bbc.com/news", Domain = "bbc.com" },
                        new SourceRef { Publisher = "Reuters", Title = "Markets steady as central banks signal a slower path", Url = "https://www.reuters.com/markets", Domain = "reuters.com" },
                        new SourceRef { Publisher = "The Verge", Title = "Chipmakers unveil on-device AI for laptops", Url = "https://www.theverge.com/ai", Domain = "theverge.com" },
                    },
                },
            },
        };

        return new List<Conversation> { hello, weatherChat, imageChat, newsChat };
    }

    public static List<NewsArticle> SampleArticles(DateTime now)
    {
        var list = new List<NewsArticle>
        {
            New("cbs-1", "CBS News", "World leaders agree on a new climate finance framework", "Negotiators closed two weeks of talks with a financing package aimed at helping vulnerable countries adapt to extreme weather.", "top", "americas", now.AddHours(-1), "cbsnews.com", "https://picsum.photos/seed/solar-climate/480/300"),
            New("bbc-1", "BBC", "Global talks end with a new climate finance framework", "Delegates from more than 190 countries backed a fund that will scale up support for adaptation projects over the next decade.", "top", "europe", now.AddHours(-2), "bbc.com", "https://picsum.photos/seed/solar-summit/480/300"),
            New("guardian-1", "The Guardian", "Cities race to plant shade as summer heat records fall", "Municipal programmes are turning car parks and schoolyards into tree-lined cool corridors.", "top", "europe", now.AddHours(-2.5), "theguardian.com", "https://picsum.photos/seed/solar-shade/480/300"),
            New("nhk-1", "NHK", "New rail link cuts regional travel times in half", "The line opens to passengers next month after a decade of construction.", "top", "apac", now.AddHours(-3), "www3.nhk.or.jp", "https://picsum.photos/seed/solar-rail/480/300"),
            New("scmp-1", "South China Morning Post", "Chipmakers unveil on-device AI for laptops", "New silicon promises private assistants that run without the cloud.", "technology", "apac", now.AddHours(-4), "scmp.com", "https://picsum.photos/seed/solar-chip/480/300"),
            New("jazeera-1", "Al Jazeera", "Aid convoys reach flood-hit towns after bridge repairs", "Engineers restored the main crossing overnight, allowing supplies to move in.", "world", "mena", now.AddHours(-5), "aljazeera.com", "https://picsum.photos/seed/solar-aid/480/300"),
            New("jpost-1", "The Jerusalem Post", "Researchers map ancient trade routes with satellite imagery", "The survey found dozens of previously unrecorded desert stops.", "science", "mena", now.AddHours(-6), "jpost.com", null),
            New("allafrica-1", "AllAfrica", "Solar microgrids bring power to rural clinics", "Health centres report safer night care after the first month of operation.", "health", "africa", now.AddHours(-7), "allafrica.com", "https://picsum.photos/seed/solar-grid/480/300"),
            New("reuters-1", "Reuters", "Markets steady as central banks signal a slower path", "Investors weighed softer inflation data against cautious rate guidance.", "business", "americas", now.AddHours(-3.4), "reuters.com", "https://picsum.photos/seed/solar-markets/480/300"),
        };
        return list;

        static NewsArticle New(string id, string pub, string title, string summary, string cat, string reg, DateTime at, string dom, string? imageUrl) => new()
        {
            Id = id, Publisher = pub, Title = title, Summary = summary, Category = cat, Region = reg, Published = at, Domain = dom, ImageUrl = imageUrl, FeedId = pub.ToLowerInvariant().Replace(' ', '-'),
            Url = $"https://www.{dom}/story/{id}",
        };
    }

    /// <summary>Source domains + thumbnail URLs the screenshot harness prefetches into the news-media cache.</summary>
    public static readonly string[] SampleDomains = { "cbsnews.com", "bbc.com", "theguardian.com", "www3.nhk.or.jp", "scmp.com", "aljazeera.com", "jpost.com", "allafrica.com", "reuters.com", "apple.com", "theverge.com", "nytimes.com", "cnbc.com", "bloomberg.com", "wsj.com", "techcrunch.com", "ft.com" };

    public static NewsBatch MakeBatch(DateTime now, List<NewsArticle>? articles = null)
    {
        articles ??= SampleArticles(now);
        var reporting = articles.GroupBy(a => a.Publisher).Select(g => (new FeedDef(g.Key.ToLower(), g.Key, g.Key, g.First().Domain ?? "", g.First().Url, "top", "global", "", "en", true), g.Count())).ToList();
        return new NewsBatch(articles, 28, 8, reporting, now, true);
    }

    public static ReaderContent SampleReader(NewsArticle a, DateTime now) => new(
        a.Title, "Samira Haddad", a.Publisher,
        new List<string>
        {
            "Delegates from more than 190 countries closed two weeks of talks on Friday with a new financing framework aimed at helping vulnerable countries adapt to a warming climate.",
            "The agreement sets a ten-year roadmap for contributions, with an independent review every two years so that pledges can be measured against actual needs on the ground.",
            "Negotiators described the final hours as difficult but constructive. Small island states pressed for a faster timetable, while larger contributors asked for clearer rules on how the money would be tracked.",
            "“This is not the end of the work — it is the starting line,” one lead negotiator told reporters after the session. “The test will be whether communities see the difference within the next two years.”",
            "Early reaction from climate groups was cautious but positive. Analysts said the framework’s success would depend on how quickly the first projects are approved and whether the review mechanism can hold contributors to their schedules.",
        },
        string.Join("\n\n", new[]
        {
            "Delegates from more than 190 countries closed two weeks of talks on Friday with a new financing framework aimed at helping vulnerable countries adapt to a warming climate.",
            "The agreement sets a ten-year roadmap for contributions, with an independent review every two years so that pledges can be measured against actual needs on the ground.",
            "“This is not the end of the work — it is the starting line,” one lead negotiator told reporters after the session.",
        }));

    public static Conversation SearchChat(DateTime now)
    {
        var msg = new ChatMessage
        {
            Role = ChatRole.Assistant, At = now.AddMinutes(-8),
            Content = "Here is what I found across the live web:\n\n- **Climate finance framework agreed** — delegates from more than 190 countries backed a ten-year financing roadmap.\n- **Markets steady** as central banks signal a slower path on rates.\n- **On-device AI for laptops** — new chips promise private assistants that run without the cloud.\n\nThe sources below were gathered from DuckDuckGo, Bing, Google News, Wikipedia and Hacker News.",
            Sources = new()
            {
                new SourceRef { Publisher = "BBC", Title = "Global talks end with a new climate finance framework", Url = "https://www.bbc.com/news/articles/climate-framework", Domain = "bbc.com" },
                new SourceRef { Publisher = "Reuters", Title = "Markets steady as central banks signal a slower path", Url = "https://www.reuters.com/markets/rates-steady", Domain = "reuters.com" },
                new SourceRef { Publisher = "Wikipedia", Title = "Climate finance", Url = "https://en.wikipedia.org/wiki/Climate_finance", Domain = "en.wikipedia.org" },
                new SourceRef { Publisher = "The Verge", Title = "Chipmakers unveil on-device AI for laptops", Url = "https://www.theverge.com/ai/on-device-chips", Domain = "theverge.com" },
                new SourceRef { Publisher = "Hacker News", Title = "Show HN: A native Windows assistant with zero WebView", Url = "https://news.ycombinator.com/item?id=42100001", Domain = "news.ycombinator.com" },
            },
        };
        return new Conversation
        {
            Id = "search-chat", Title = "Latest climate and tech news", CreatedAt = now.AddMinutes(-9), UpdatedAt = now.AddMinutes(-8),
            Messages =
            {
                new ChatMessage { Role = ChatRole.User, Content = "Search the latest news about climate finance and on-device AI", At = now.AddMinutes(-9) },
                msg,
            },
        };
    }

    public static BrowserPage SampleBrowserPage()
    {
        var html = @"<html><head><title>Global talks end with a new climate finance framework — BBC News</title>
<meta name=""description"" content=""Delegates from more than 190 countries backed a fund that will scale up support for adaptation projects over the next decade."">
</head><body>
<nav>Home | World | Business | Sign in</nav>
<h1>Global talks end with a new climate finance framework</h1>
<p>Delegates from more than 190 countries closed two weeks of talks on Friday with a new <b>financing framework</b> aimed at helping vulnerable countries adapt to a warming climate. The agreement sets a <i>ten-year roadmap</i> for contributions.</p>
<p>Read the full background on <a href=""https://en.wikipedia.org/wiki/Climate_finance"">climate finance</a> and follow live reaction.</p>
<h2>What the deal includes</h2>
<ul><li>A ten-year roadmap for contributions, reviewed every two years.</li><li>An independent review panel so pledges can be measured against real needs.</li><li>Faster approval for small island states.</li></ul>
<blockquote>“This is not the end of the work — it is the starting line,” one lead negotiator told reporters.</blockquote>
<h2>Key figures</h2>
<table><tr><th>Item</th><th>Detail</th></tr><tr><td>Contributing countries</td><td>190+</td></tr><tr><td>Review cycle</td><td>Every two years</td></tr><tr><td>First projects</td><td>2027</td></tr></table>
<h2>Reaction</h2>
<p>Early reaction from climate groups was cautious but positive. Analysts said the framework’s success would depend on how quickly the first projects are approved.</p>
</body></html>";
        var page = BrowserEngine.ParseHtml(html, "https://www.bbc.com/news/articles/climate-framework");
        page.FinalUrl = "https://www.bbc.com/news/articles/climate-framework";
        page.Url = page.FinalUrl;
        page.Live = true;
        page.Bytes = html.Length;
        page.FetchedAt = new DateTime(2026, 12, 27, 2, 28, 0);
        return page;
    }

    /// <summary>6.0.0 — deterministic Coding Studio project for the Coding card + CodingWindow shots.</summary>
    public static CodingProject SampleCodingProject(DateTime now)
    {
        var html = string.Join("\n", new[]
        {
            "<!DOCTYPE html>",
            "<html lang=\"en\">",
            "<head>",
            "  <meta charset=\"UTF-8\" />",
            "  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\" />",
            "  <title>Interactive Calculator</title>",
            "  <link rel=\"stylesheet\" href=\"styles.css\" />",
            "</head>",
            "<body>",
            "  <main class=\"calculator\" aria-label=\"Calculator\">",
            "    <h1>Interactive Calculator</h1>",
            "    <div class=\"display\" id=\"display\" aria-live=\"polite\">0</div>",
            "    <div class=\"keys\">",
            "      <button class=\"key fn\" data-key=\"clear\">AC</button>",
            "      <button class=\"key op\" data-key=\"/\">÷</button>",
            "      <button class=\"key\" data-key=\"7\">7</button>",
            "      <button class=\"key\" data-key=\"8\">8</button>",
            "      <button class=\"key\" data-key=\"9\">9</button>",
            "      <button class=\"key op\" data-key=\"*\">×</button>",
            "      <button class=\"key\" data-key=\"4\">4</button>",
            "      <button class=\"key\" data-key=\"5\">5</button>",
            "      <button class=\"key\" data-key=\"6\">6</button>",
            "      <button class=\"key op\" data-key=\"-\">−</button>",
            "      <button class=\"key\" data-key=\"1\">1</button>",
            "      <button class=\"key\" data-key=\"2\">2</button>",
            "      <button class=\"key\" data-key=\"3\">3</button>",
            "      <button class=\"key op\" data-key=\"+\">+</button>",
            "      <button class=\"key zero\" data-key=\"0\">0</button>",
            "      <button class=\"key\" data-key=\".\">.</button>",
            "      <button class=\"key eq\" data-key=\"=\">=</button>",
            "    </div>",
            "  </main>",
            "  <script src=\"app.js\"></script>",
            "</body>",
            "</html>",
        });
        var css = string.Join("\n", new[]
        {
            ":root {",
            "  --bg: #0f1115;",
            "  --panel: #171a21;",
            "  --key: #232733;",
            "  --ink: #f5f5f7;",
            "  --muted: #9aa0ad;",
            "  --accent: #ff6d4d;",
            "}",
            "* { box-sizing: border-box; }",
            "body {",
            "  margin: 0;",
            "  min-height: 100vh;",
            "  display: grid;",
            "  place-items: center;",
            "  background: radial-gradient(circle at top, #1b2030, var(--bg) 60%);",
            "  color: var(--ink);",
            "  font-family: system-ui, -apple-system, Segoe UI, sans-serif;",
            "}",
            ".calculator {",
            "  width: 340px;",
            "  padding: 22px;",
            "  border-radius: 26px;",
            "  background: var(--panel);",
            "  box-shadow: 0 30px 70px rgba(0, 0, 0, 0.5);",
            "}",
            "h1 { font-size: 15px; font-weight: 600; color: var(--muted); margin: 0 0 12px; }",
            ".display {",
            "  min-height: 66px;",
            "  display: flex;",
            "  align-items: flex-end;",
            "  justify-content: flex-end;",
            "  font-size: 38px;",
            "  font-weight: 700;",
            "  padding: 8px 10px 14px;",
            "  overflow: hidden;",
            "}",
            ".keys { display: grid; grid-template-columns: repeat(4, 1fr); gap: 10px; }",
            ".key {",
            "  border: 0;",
            "  border-radius: 16px;",
            "  padding: 16px 0;",
            "  font-size: 18px;",
            "  font-weight: 600;",
            "  background: var(--key);",
            "  color: var(--ink);",
            "  cursor: pointer;",
            "  transition: transform 0.08s ease, background 0.15s ease;",
            "}",
            ".key:hover { background: #2c3241; }",
            ".key:active { transform: scale(0.96); }",
            ".key.op { color: var(--accent); }",
            ".key.eq { background: var(--accent); color: #fff; }",
            ".key.zero { grid-column: span 2; }",
        });
        var js = string.Join("\n", new[]
        {
            "const display = document.getElementById('display');",
            "let current = '0';",
            "let previous = null;",
            "let operator = null;",
            "let resetNext = false;",
            "",
            "function render() {",
            "  display.textContent = current;",
            "}",
            "",
            "function compute(a, b, op) {",
            "  if (op === '+') return a + b;",
            "  if (op === '-') return a - b;",
            "  if (op === '*') return a * b;",
            "  if (op === '/') return b === 0 ? NaN : a / b;",
            "  return b;",
            "}",
            "",
            "function input(key) {",
            "  if (key === 'clear') { current = '0'; previous = null; operator = null; resetNext = false; return; }",
            "  if ('0123456789'.includes(key)) {",
            "    current = resetNext || current === '0' ? key : current + key;",
            "    resetNext = false;",
            "    return;",
            "  }",
            "  if (key === '.') {",
            "    if (!current.includes('.')) current += '.';",
            "    return;",
            "  }",
            "  if (key === '=') {",
            "    if (operator !== null && previous !== null) {",
            "      const result = compute(previous, Number(current), operator);",
            "      current = Number.isFinite(result) ? String(Math.round(result * 1e10) / 1e10) : 'Error';",
            "      previous = null; operator = null; resetNext = true;",
            "    }",
            "    return;",
            "  }",
            "  if (previous === null) { previous = Number(current); } else if (operator) { previous = compute(previous, Number(current), operator); current = String(previous); }",
            "  operator = key;",
            "  resetNext = true;",
            "}",
            "",
            "document.querySelectorAll('.key').forEach((btn) => {",
            "  btn.addEventListener('click', () => {",
            "    input(btn.dataset.key);",
            "    render();",
            "  });",
            "});",
            "",
            "window.addEventListener('keydown', (e) => {",
            "  const k = e.key === 'Enter' ? '=' : e.key === 'Escape' ? 'clear' : e.key;",
            "  if ('0123456789+-*/.='.includes(k) || k === 'clear') { input(k); render(); }",
            "});",
            "",
            "console.log('Calculator ready');",
            "render();",
        });
        var project = new CodingProject
        {
            Id = "shot-calc", Title = "Interactive Calculator", Prompt = "Build a calculator app with HTML, CSS and JavaScript",
            Summary = "A dark, polished calculator — 19 keys, keyboard support and safe arithmetic.", Language = "HTML · CSS · JS", EntryFile = "index.html",
            CreatedAt = now.AddMinutes(-3), UpdatedAt = now.AddMinutes(-2),
        };
        project.Files.Add(new CodeFile { Name = "index.html", Content = html, Language = "html", UpdatedAt = now.AddMinutes(-2) });
        project.Files.Add(new CodeFile { Name = "styles.css", Content = css, Language = "css", UpdatedAt = now.AddMinutes(-2) });
        project.Files.Add(new CodeFile { Name = "app.js", Content = js, Language = "javascript", UpdatedAt = now.AddMinutes(-2) });
        return project;
    }

    public static void WriteStore(string dataDir, WeatherSnapshot weather, DateTime now)
    {
        Directory.CreateDirectory(dataDir);
        var imagesDir = Path.Combine(dataDir, "images");
        Directory.CreateDirectory(imagesDir);
        var aiFixture = Path.Combine(FindRoot(), "fixtures", "ai-generated.png");
        if (File.Exists(aiFixture)) File.Copy(aiFixture, Path.Combine(imagesDir, AiImageFileName), true);
        var data = new AppData
        {
            Settings = new AppSettings { Theme = "light", WeatherUnits = "f", WeatherPlace = "New York", SidebarOpen = true, InspectorOpen = false, SearchEnabled = true, HasSeenIntroVideo = true, HasSeenWelcome = true },
            Conversations = SampleConversations(now, weather, imagesDir),
            ActiveChatId = null,
            LastWeather = weather,
            PinnedIdeas = { "i1", "i4" },
            Tasks =
            {
                new TodoTask { Title = "Pick up dry cleaning", Priority = TaskPriority.Medium, Due = now.Date.AddHours(18), CreatedAt = now.AddHours(-5) },
                new TodoTask { Title = "Send the quarterly report to the team", Priority = TaskPriority.High, Due = now.Date.AddDays(1), CreatedAt = now.AddHours(-4) },
                new TodoTask { Title = "Book dentist appointment", Priority = TaskPriority.Low, Due = now.Date.AddDays(4), Done = false, CreatedAt = now.AddHours(-3) },
                new TodoTask { Title = "Call the bank about the new card", Priority = TaskPriority.Medium, Due = now.Date.AddDays(-1), CreatedAt = now.AddHours(-26) },
                new TodoTask { Title = "Morning run — 5 km", Priority = TaskPriority.Low, Due = now.Date, Done = true, CreatedAt = now.AddHours(-9) },
            },
            Memories =
            {
                new MemoryItem { Text = "Prefers black coffee with no sugar in the morning.", Source = "manual", CreatedAt = now.AddDays(-3) },
                new MemoryItem { Text = "Lives in New York and works on the Solar Windows app.", Source = "manual", CreatedAt = now.AddDays(-2) },
                new MemoryItem { Text = "Chat summary — Planned the week around a Wednesday deadline. 6 messages · Help me plan my day · Write the release notes · Suggest a quick dinner", Source = "chat", CreatedAt = now.AddHours(-6) },
            },
            RecentFiles =
            {
                new RecentFile { Name = "pic.png", Path = "/sample/pic.png", Kind = "Image", Size = 1786, At = now.AddMinutes(-20) },
                new RecentFile { Name = "sample.pdf", Path = "/sample/sample.pdf", Kind = "PDF document", Size = 1026, At = now.AddHours(-2) },
                new RecentFile { Name = "budget.xlsx", Path = "/sample/budget.xlsx", Kind = "Excel workbook", Size = 609, At = now.AddDays(-1) },
            },
        };
        foreach (var c in ConnectorsData.All) data.Connectors[c.Id] = c.Default;
        var json = JsonSerializer.Serialize(data, new JsonSerializerOptions { WriteIndented = true, PropertyNameCaseInsensitive = true, Encoder = System.Text.Encodings.Web.JavaScriptEncoder.UnsafeRelaxedJsonEscaping });
        File.WriteAllText(Path.Combine(dataDir, "solar-data.json"), json);
    }
}
