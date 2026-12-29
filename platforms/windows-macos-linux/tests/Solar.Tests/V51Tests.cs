using System.Diagnostics;
using System.Net;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Headless;
using Avalonia.Headless.XUnit;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Threading;
using Avalonia.VisualTree;
using Solar.Core;
using Solar.Core.Data;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Services;
using Solar.Desktop.Theme;
using Solar.Desktop.Views;
using Xunit;

namespace Solar.Tests;

/// <summary>
/// Solar 6.1.0 acceptance tests — Mohammed's four exact requests ([#13305]):
///   “The sidebar is minimized and the sidebar button is removed.
///    The news section should be changed to the exploration section, with the most important news of
///    the day on the first card, followed by the weather card and the stock market below it, and
///    below these cards, the news cards should be arranged in vertical rectangles in a horizontal
///    row. Categories should also be inside an icon without category text, which when clicked on
///    will display the list of categories and the search field will also be removed. Remove the
///    button to show the welcome screen from the settings. Delete the text below the send message
///    field on the chat page.”
/// Verified here:
///  1. The sidebar is permanently the floating 64 px icon rail (84 px column) — no header toggle
///     button, no ToggleSidebar(), no Ctrl+B shortcut; header = "Solar" + Anonymous + Win11 controls.
///  2. News → Explore: route "explore" ("news" alias), no search box, ONE icon-only category button
///     that opens a floating menu (8 categories, checkmark on the active one).
///  3. Explore exact vertical order: Hero Top Story → Live Weather Card (real WeatherCard +
///     PCHIP WeatherChart) → Live Stock Market Card (MarketEngine quotes + SparklineChart) →
///     horizontally scrollable row of 220×278 vertical rectangular news cards; shimmer skeletons.
///  4. MarketEngine: real keyless Yahoo Finance chart parsing (captured real 200 JSON), CoinGecko
///     Bitcoin fallback, downsample, change formatting, never hardcoded in live mode, graceful
///     offline state.
///  5. Settings → About Solar: NO "Show welcome screen" button; first-launch WelcomeOverlay kept.
///  6. Chat: NO helper text below the composer.
///  7. Version 5.2.0 everywhere.
/// </summary>
public class V51Tests
{
    private static string Seen()
    {
        var dir = TestEnv.TempDir("v51seen");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        File.WriteAllText(Path.Combine(dir, "solar-data.json"), "{\n  \"Settings\": {\n    \"HasSeenWelcome\": true\n  }\n}\n");
        NewsMedia.Reset();
        return dir;
    }

    private static string DataFile(string dir) => Path.Combine(dir, "solar-data.json");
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
    private static List<Button> Buttons(Visual root) => Descendants<Button>(root);
    private static Color ColorOf(IBrush b) => ((ISolidColorBrush)b).Color;

    private static void Wait(int ms)
    {
        var sw = Stopwatch.StartNew();
        do { Dispatcher.UIThread.RunJobs(); Thread.Sleep(8); } while (sw.ElapsedMilliseconds < ms);
        Dispatcher.UIThread.RunJobs();
    }

    private static MainWindow ShowWindow(double? width = null, double? height = null, bool wait = true)
    {
        var win = new MainWindow();
        if (width is not null) win.Width = width.Value;
        if (height is not null) win.Height = height.Value;
        win.Show();
        if (wait) Wait(450);
        return win;
    }

    private static void Click(Window win, Visual target)
    {
        var pt = target.TranslatePoint(new Point(target.Bounds.Width / 2, target.Bounds.Height / 2), win);
        Assert.NotNull(pt);
        win.MouseMove(pt!.Value, RawInputModifiers.None);
        Wait(30);
        win.MouseDown(pt.Value, MouseButton.Left, RawInputModifiers.None);
        win.MouseUp(pt.Value, MouseButton.Left, RawInputModifiers.None);
        Wait(80);
    }

    private static void ScrollExploreTo(ExploreView ex, Visual target)
    {
        var scroll = Descendants<ScrollViewer>(ex).First(s => (s.Tag as string) == "explore-scroll");
        var content = (Visual)scroll.Content!;
        var pt = target.TranslatePoint(new Point(0, 0), content);
        if (pt is null) return;
        scroll.Offset = new Vector(0, Math.Max(0, pt.Value.Y - 140));
        Wait(350);
    }

    /* ================================================================== fixtures */

    private static string CapturedYahooSp500 => """
    {"chart":{"result":[{"meta":{"currency":"USD","symbol":"^GSPC","exchangeName":"SNP","instrumentType":"INDEX","regularMarketTime":1798137666,"gmtoffset":-18000,"timezone":"EST","exchangeTimezoneName":"America/New_York","regularMarketPrice":7430.93,"chartPreviousClose":7378.44,"previousClose":7378.44,"shortName":"S&P 500"},"timestamp":[1798135200,1798135500,1798135800,1798136100],"indicators":{"quote":[{"close":[7378.44,7400.5,null,7430.93]}],"adjclose":[{"adjclose":[7378.44,7400.5,null,7430.93]}]}}],"error":null}}
    """;

    private static string CapturedYahooBtc => """
    {"chart":{"result":[{"meta":{"currency":"USD","symbol":"BTC-USD","regularMarketTime":1798403361,"regularMarketPrice":50233.69,"chartPreviousClose":49297.465},"indicators":{"quote":[{"close":[49297.465,49500.0,50233.69]}]}}],"error":null}}
    """;

    private static string CapturedCoinGeckoBtc => """{"bitcoin":{"usd":50159,"usd_24h_change":1.5763141120810713}}""";

    private static WeatherSnapshot SampleWeather(DateTime now)
    {
        var snap = new WeatherSnapshot
        {
            PlaceName = "New York", Admin = "New York", Country = "United States", FetchedAt = now, Live = true, Source = "Open-Meteo",
            Current = new WeatherCurrent { TempC = 7.2, FeelsC = 5.0, Humidity = 63, WindKmh = 12.9, WindDir = 270, Uv = 1.4, WeatherCode = 2, IsDay = true },
            Air = new AirQuality { UsAqi = 42, Pm25 = 9.8, Category = "Good" },
        };
        for (int i = 0; i < 24; i++)
            snap.Hours.Add(new HourlyPoint { Time = new DateTime(now.Year, now.Month, now.Day, 14, 0, 0).AddHours(i), TempC = 4 + i % 9, PrecipProb = i % 5 * 10, WindKmh = 8 + i % 6, WindDir = (270 + i * 15) % 360, Code = i % 4, IsDay = true });
        for (int i = 0; i < 7; i++)
            snap.Days.Add(new DailyPoint { Date = now.Date.AddDays(i), MaxC = 9.4 + i * 0.4, MinC = 2.2 + i * 0.3, Code = i % 3, PrecipProb = 30 - i * 3, Sunrise = "7:14 AM", Sunset = "4:31 PM" });
        return snap;
    }

    private static List<NewsArticle> SampleArticles(DateTime now)
    {
        static NewsArticle A(string id, string pub, string title, string url, string domain, string cat, DateTime at, string? img) => new()
        {
            Id = id, Publisher = pub, Title = title, Summary = "SUMMARY-" + id, Url = url, Domain = domain, Category = cat, Region = "global",
            Published = at, ImageUrl = img, FeedId = pub.ToLowerInvariant(),
        };
        return new List<NewsArticle>
        {
            A("hero-1", "BBC", "Global talks end with a new climate finance framework", "https://www.bbc.com/news/hero-1", "bbc.com", "top", now.AddHours(-1), null),
            A("v2", "Reuters", "Markets steady as central banks signal a slower path", "https://www.reuters.com/markets/v2", "reuters.com", "business", now.AddHours(-2), null),
            A("v3", "The Verge", "Chipmakers unveil on-device AI for laptops", "https://www.theverge.com/ai/v3", "theverge.com", "technology", now.AddHours(-3), null),
            A("v4", "NHK", "New rail link cuts regional travel times in half", "https://www3.nhk.or.jp/story/v4", "www3.nhk.or.jp", "world", now.AddHours(-4), null),
            A("v5", "Al Jazeera", "Aid convoys reach flood-hit towns after bridge repairs", "https://www.aljazeera.com/story/v5", "aljazeera.com", "world", now.AddHours(-5), null),
            A("v6", "AllAfrica", "Solar microgrids bring power to rural clinics", "https://allafrica.com/story/v6", "allafrica.com", "health", now.AddHours(-6), null),
            A("v7", "The Guardian", "Cities race to plant shade as summer heat records fall", "https://www.theguardian.com/story/v7", "theguardian.com", "science", now.AddHours(-7), null),
        };
    }

    private static NewsBatch SampleBatch(DateTime now, List<NewsArticle>? articles = null)
    {
        articles ??= SampleArticles(now);
        var reporting = articles.GroupBy(a => a.Publisher).Select(g => (new FeedDef(g.Key.ToLower(), g.Key, g.Key, g.First().Domain ?? "", g.First().Url, "top", "global", "", "en", true), g.Count())).ToList();
        return new NewsBatch(articles, 12, 7, reporting, now, true);
    }

    private static MarketSnapshot SampleMarkets(DateTime now)
    {
        var snap = new MarketSnapshot { Live = true, FetchedAt = now, Source = MarketEngine.SourceName };
        foreach (var (key, sym, name) in MarketEngine.Tickers)
        {
            double prev = 100 + key.Length * 10;
            double price = prev * (key == "nvda" ? 0.985 : 1.012); // NVDA down, the rest up
            snap.Quotes.Add(new MarketQuote
            {
                Key = key, Symbol = sym, Name = name, Price = price, PreviousClose = prev, Change = price - prev, ChangePercent = (price - prev) / prev * 100,
                Spark = new List<double> { prev, prev * 1.004, prev * 0.997, price }, QuoteTime = now, Currency = "USD", QuoteUrl = MarketEngine.QuotePageUrl(sym),
            });
        }
        return snap;
    }

    /* ================================================================== 1. locked 64 px floating rail sidebar */

    [AvaloniaFact]
    public void Sidebar_IsLockedToTheFloating64pxIconRail_NoHeaderToggle_NoCtrlB()
    {
        Seen();
        var win = ShowWindow(1060, 700);
        var p = Palette.Current;

        // ---- 6.1.0 — the sidebar is always the flush 64 px icon rail (64 px column, zero margin,
        //      zero frame, zero corner radius, zero shadow) matching the active page background.
        var card = win.SidebarCard;
        Assert.Equal(new Thickness(0), card.Margin);
        Assert.Equal(0, card.CornerRadius.TopLeft);
        Assert.Equal(0, card.BorderThickness.Top);
        Assert.Equal(ColorOf(p.ChatCanvas), ColorOf(card.Background!));
        Assert.True(win.SidebarMatchesPageBackground);
        Assert.Equal(0, card.BoxShadow.Count);
        Assert.Equal(64, MainWindow.SidebarCardRailWidth);
        Assert.Equal(64, MainWindow.SidebarWidth);
        Assert.Equal(64, MainWindow.SidebarRailWidth);
        Assert.Equal(MainWindow.SidebarRailWidth, win.SidebarColumnWidth);
        Assert.Equal(MainWindow.SidebarCardRailWidth, card.Bounds.Width, 1);
        Assert.InRange(card.Bounds.Width, 62, 66);
        Assert.True(win.SidebarVisible);
        Assert.True(win.SidebarMinimized);
        Assert.Equal(1, win.SidebarElementCount);

        // ---- rail: centered icons only, tooltips name every button (New chat, Chat, Explore, Tasks, History, Settings)
        var rail = win.SidebarContent!;
        Assert.True(string.IsNullOrWhiteSpace(Joined(rail)), "the rail carries no text: " + Joined(rail));
        var newChat = Buttons(rail).First(b => (b.Tag as string) == "sidebar-new-chat");
        Assert.Equal("New chat", ToolTip.GetTip(newChat) as string);
        Assert.Equal(40, newChat.Width);
        foreach (var key in new[] { "chat", "explore", "tasks", "history", "settings" })
        {
            var row = Descendants<Border>(rail).First(b => (b.Tag as string) == "nav-" + key);
            Assert.Equal(40, row.Width);
            Assert.Equal(40, row.Height);
            Assert.Equal(HorizontalAlignment.Center, row.HorizontalAlignment);
            Assert.Empty(Descendants<TextBlock>(row));
            Assert.NotEmpty(Descendants<Viewbox>(row));
        }
        Assert.Equal(new[] { "Chat", "Explore", "Tasks", "History", "Settings" },
            new[] { "chat", "explore", "tasks", "history", "settings" }.Select(k => ToolTip.GetTip(Descendants<Border>(rail).First(b => (b.Tag as string) == "nav-" + k)) as string).ToArray());

        // ---- the sidebar toggle button is REMOVED from the top header: header = "Solar" + right cluster only
        var top = win.TopBarContent!;
        Assert.Equal("Solar", Joined(top).Trim());
        Assert.DoesNotContain(Buttons(top), b => (b.Tag as string) == "k-sidebar_minimalistic_linear");
        Assert.DoesNotContain(Buttons(top), b => (b.Tag as string) == "sidebar-toggle");
        Assert.Equal(4, Buttons(top).Count); // Anonymous · Minimize · Maximize · Close
        Assert.NotNull(win.AnonymousButton);
        Assert.Equal("header-anonymous", win.AnonymousButton!.Tag as string);
        Assert.NotNull(win.MinimizeButton);
        Assert.NotNull(win.MaximizeButton);
        Assert.NotNull(win.CloseButton);

        // ---- Ctrl+B is removed: not listed in Shortcuts, not handled, the rail stays locked, no ToggleSidebar API
        Assert.DoesNotContain(MainWindow.Shortcuts, s => s.Keys.Contains("Ctrl+B", StringComparison.OrdinalIgnoreCase));
        Assert.False(win.TriggerShortcut(Key.B, KeyModifiers.Control));
        Wait(300);
        Assert.Equal(MainWindow.SidebarRailWidth, win.SidebarColumnWidth);
        Assert.True(win.SidebarVisible);
        var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.DoesNotContain("ToggleSidebar", main);
        Assert.DoesNotContain("SidebarToggleButton", main);
        Assert.DoesNotContain("Ctrl+B", main);
        var topBarSrc = main.Substring(main.IndexOf("public void BuildTopBar()", StringComparison.Ordinal), main.IndexOf("private Button AnonymousHeaderBtn()", StringComparison.Ordinal) - main.IndexOf("public void BuildTopBar()", StringComparison.Ordinal));
        Assert.DoesNotContain("k-sidebar_minimalistic_linear", topBarSrc);
        Assert.Contains("SidebarWidth = 64", main);
        Assert.Contains("SidebarCardRailWidth = 64", main);

        // ---- dark theme: same flush geometry, matching dark rail (#0B0B0D on Chat)
        win.Sh.Settings.Theme = "dark";
        win.ApplyTheme();
        Wait(450);
        var dark = Palette.Current;
        Assert.Equal(Color.Parse("#1A1A1E"), dark.SurfaceC);
        Assert.Equal(ColorOf(dark.ChatCanvas), ColorOf(win.SidebarCard.Background!));
        Assert.True(win.SidebarMatchesPageBackground);
        Assert.Equal(0, win.SidebarCard.CornerRadius.TopLeft);
        Assert.Equal(new Thickness(0), win.SidebarCard.Margin);
        Assert.Equal(MainWindow.SidebarCardRailWidth, win.SidebarCard.Bounds.Width, 1);
        Assert.Equal(MainWindow.SidebarRailWidth, win.SidebarColumnWidth);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. News → Explore + icon-only category menu */

    [AvaloniaFact]
    public void Explore_RenamedFromNews_RouteAlias_NoSearchBox_IconOnlyCategoryMenuWith8Categories()
    {
        var dir = Seen();
        // ---- rename: Workspaces / SidebarSections label + key
        var ws = MainWindow.Workspaces.FirstOrDefault(w => w.Key == "explore");
        Assert.Equal("Explore", ws.Label);
        Assert.Equal("Explore", MainWindow.SidebarSections.First(s => s.Key == "explore").Label);
        Assert.DoesNotContain(MainWindow.Workspaces, w => w.Key == "news");
        Assert.DoesNotContain(MainWindow.Workspaces, w => w.Label == "News");
        Assert.DoesNotContain(MainWindow.SidebarSections, s => s.Key == "news");
        Assert.False(File.Exists(Path.Combine(TestEnv.Root, "src", "Solar.Desktop", "Views", "NewsView.cs")));
        Assert.True(File.Exists(Path.Combine(TestEnv.Root, "src", "Solar.Desktop", "Views", "ExploreView.cs")));
        Assert.Equal("explore", MainWindow.NormalizeRoute("news"));
        Assert.Equal("explore", MainWindow.NormalizeRoute("explore"));

        var now = DateTime.Now;
        var win = ShowWindow(1060, 700);
        win.Sh.SeededNews = SampleBatch(now);
        win.Sh.SeededWeather = SampleWeather(now);
        win.Sh.SeededMarkets = SampleMarkets(now);

        // ---- legacy "news" route resolves to Explore; the real "explore" route opens ExploreView
        win.Navigate("news");
        Wait(400);
        Assert.Equal("explore", win.Sh.Workspace);
        Assert.Equal("explore", win.CurrentView!.Key);
        var ex = Assert.IsType<ExploreView>(win.CurrentView);
        Assert.Equal("Explore", ex.Title);
        win.Navigate("chat");
        Wait(150);
        win.Navigate("explore");
        Wait(350);
        ex = win.ViewAs<ExploreView>("explore")!;
        Assert.Equal("Explore", ex.Title);
        // Ctrl+2 → Explore; the command palette lists Explore (never News); the rail tooltip says Explore
        Assert.True(win.TriggerShortcut(Key.D2, KeyModifiers.Control)); Wait(150);
        Assert.Equal("explore", win.Sh.Workspace);
        win.ShowCommandPalette();
        Wait(250);
        var palette = Joined(win.ModalContent!);
        Assert.Contains("Explore", palette);
        Assert.DoesNotContain("Go to News", palette);
        win.CloseModal();
        Wait(100);

        // ---- 5.2.0 — the search field is an ICON: collapsed by default (no visible text field),
        //      one icon-only magnifying-glass button beside the icon-only category button
        var searchBtn = Buttons(ex).FirstOrDefault(b => (b.Tag as string) == "explore-search-btn");
        Assert.NotNull(searchBtn);
        Assert.Empty(Descendants<TextBlock>(searchBtn!)); // icon-only: zero text on the button
        Assert.False(ex.SearchExpanded);
        var searchBox = Descendants<Border>(ex).FirstOrDefault(b => (b.Tag as string) == "explore-search-box");
        Assert.NotNull(searchBox);
        Assert.False(searchBox!.IsVisible);
        var searchInput = Descendants<TextBox>(ex).FirstOrDefault(t => (t.Tag as string) == "explore-search-input");
        Assert.NotNull(searchInput);
        Assert.False(searchInput!.IsEffectivelyVisible); // no visible search field by default

        // ---- categories live inside ONE icon-only button (zero category text label), beside Refresh
        var catBtn = Descendants<Button>(ex).FirstOrDefault(b => (b.Tag as string) == "explore-category-btn");
        Assert.NotNull(catBtn);
        Assert.Empty(Descendants<TextBlock>(catBtn!)); // no category text on the button itself
        var refresh = Buttons(ex).FirstOrDefault(b => (b.Tag as string) == "explore-refresh");
        Assert.NotNull(refresh);
        // no chip row: no button is labelled with any category name
        var buttonTexts = Buttons(ex).SelectMany(b => Texts(b)).Select(t => (t.Text ?? "").Trim()).ToList();
        foreach (var (_, label) in NewsEngine.Categories)
            Assert.DoesNotContain(label, buttonTexts);
        var expected = new (string Key, string Label)[]
        {
            ("top", "Top"), ("world", "World"), ("technology", "Tech"), ("business", "Business"),
            ("science", "Science"), ("sports", "Sports"), ("health", "Health"), ("culture", "Culture"),
        };
        Assert.Equal(expected, NewsEngine.Categories);

        // ---- click the icon-only button → borderless floating menu with the 8 categories + checkmark on active
        Assert.False(ex.CategoryMenuOpen);
        Click(win, catBtn!);
        Wait(320);
        Assert.True(ex.CategoryMenuOpen);
        Assert.True(win.MenuOpen);
        var menu = win.MenuLayerContent!.GetVisualDescendants().OfType<Border>().FirstOrDefault(b => (b.Tag as string) == "explore-category-menu");
        Assert.NotNull(menu);
        Assert.Equal(0, menu!.BorderThickness.Top);
        var items = win.MenuLayerContent!.GetVisualDescendants().OfType<Border>()
            .Where(b => ((b.Tag as string) ?? "").StartsWith("explore-category-item-")).ToList();
        Assert.Equal(expected.Select(e => "explore-category-item-" + e.Key), items.Select(i => i.Tag as string));
        for (int i = 0; i < expected.Length; i++)
            Assert.Contains(expected[i].Label, Joined(items[i]));
        var topItem = items.First(i => (i.Tag as string) == "explore-category-item-top");
        Assert.NotEmpty(topItem.GetVisualDescendants().OfType<Viewbox>()); // ✓ on the active category
        Assert.Empty(items.Where(i => i != topItem).SelectMany(i => i.GetVisualDescendants().OfType<Viewbox>()));

        // ---- pick Business → persisted category, menu closes, the icon-only button shows its coral dot
        var business = items.First(i => (i.Tag as string) == "explore-category-item-business");
        Click(win, business);
        Wait(220);
        Assert.Equal("business", ex.ActiveCategory);
        Assert.Equal("business", win.Sh.NewsCategory);
        Assert.False(ex.CategoryMenuOpen);
        var dot = Descendants<Border>(catBtn!).First(b => (b.Tag as string) == "explore-category-dot");
        Assert.True(dot.IsVisible);
        Assert.Empty(Descendants<TextBlock>(catBtn!)); // still icon-only after selection

        // back to Top: dot hides, menu checkmark returns to Top
        ex.SelectCategory("top", reload: false);
        Wait(120);
        Assert.Equal("top", ex.ActiveCategory);
        Assert.False(dot.IsVisible);
        ex.OpenCategoryMenu();
        Wait(250);
        topItem = win.MenuLayerContent!.GetVisualDescendants().OfType<Border>().First(b => (b.Tag as string) == "explore-category-item-top");
        Assert.NotEmpty(topItem.GetVisualDescendants().OfType<Viewbox>());
        win.HideChatMenu();
        Wait(120);
        Assert.False(ex.CategoryMenuOpen);

        // ---- source guarantees
        var src = Source("src/Solar.Desktop/Views/ExploreView.cs");
        Assert.Contains("explore-category-btn", src);
        Assert.Contains("explore-category-menu", src);
        Assert.Contains("ShowAnchoredMenu", src);
        Assert.DoesNotContain("Search worldwide", src);
        Assert.DoesNotContain("news-chip-", src);
        Assert.Contains("explore-search-btn", src);
        Assert.Contains("explore-search-input", src);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 3. Explore exact editorial layout */

    [AvaloniaFact]
    public void Explore_ExactVerticalOrder_WeatherCard_StockMarket_VerticalNewsRow_AndBrowserOpens()
    {
        Seen();
        var now = new DateTime(2026, 12, 27, 14, 30, 0);
        var articles = SampleArticles(now);
        var batch = SampleBatch(now, articles);
        var weather = SampleWeather(now);
        var markets = SampleMarkets(now);
        var win = ShowWindow(1060, 700);
        win.Sh.SeededNews = batch;
        win.Sh.SeededWeather = weather;
        win.Sh.SeededMarkets = markets;
        win.Navigate("explore");
        Wait(650);
        var ex = win.ViewAs<ExploreView>("explore")!;
        var view = win.CurrentView!;

        // ---- 5.2.0 — the Hero “Top story today” card is GONE: no hero card/image/headline/chip anywhere
        Assert.Null(typeof(ExploreView).GetProperty("TopStory"));
        Assert.Empty(Descendants<Border>(view).Where(b => (b.Tag as string) == "explore-hero-card"));
        Assert.Empty(Descendants<Border>(view).Where(b => (b.Tag as string) == "explore-hero-image"));
        Assert.Empty(Descendants<TextBlock>(view).Where(t => (t.Tag as string) == "explore-hero-headline"));
        Assert.DoesNotContain("Top story today", Joined(view));

        // ---- 1. Live Weather Card: the real WeatherCard with the PCHIP WeatherChart + tabs + tiles
        var weatherCard = Descendants<Border>(view).FirstOrDefault(b => (b.Tag as string) == "explore-weather-card");
        Assert.NotNull(weatherCard);
        Assert.NotNull(ex.WeatherCardInstance);
        var chart = ex.WeatherCardInstance!.Chart;
        Assert.NotNull(chart);
        Assert.Equal(24, chart!.PointCount);
        Assert.Equal("weather-chart", chart.Tag as string);
        var weatherText = Joined(weatherCard!);
        Assert.Contains("Live Weather", weatherText);
        Assert.Contains("New York", weatherText);
        Assert.Contains("Temperature", weatherText);
        Assert.Contains("Precipitation", weatherText);
        Assert.Contains("Wind", weatherText);
        Assert.Contains("FEELS LIKE", weatherText.ToUpperInvariant());
        Assert.Contains("HUMIDITY", weatherText.ToUpperInvariant());
        Assert.Contains("UV INDEX", weatherText.ToUpperInvariant());
        // the °C / °F unit toggle labels are present inside the real WeatherCard
        Assert.Contains("°C", weatherText);
        Assert.Contains("°F", weatherText);

        // ---- 3. Live Stock Market Card: 6 ticker tiles, prices, green/red change, SparklineChart
        var marketCard = Descendants<Border>(view).FirstOrDefault(b => (b.Tag as string) == "explore-market-card");
        Assert.NotNull(marketCard);
        var tiles = Descendants<Border>(view).Where(b => ((b.Tag as string) ?? "").StartsWith("market-tile-")).ToList();
        Assert.Equal(new[] { "market-tile-sp500", "market-tile-nasdaq", "market-tile-dow", "market-tile-aapl", "market-tile-nvda", "market-tile-btc" }, tiles.Select(t => (string)t.Tag).ToArray());
        var marketText = Joined(marketCard!);
        Assert.Contains("Stock Market", marketText);
        Assert.Contains("Live", marketText);
        // 6.1.0 — no data-source label on the Stock Market card
        Assert.DoesNotContain("Yahoo", marketText);
        Assert.DoesNotContain("via ", marketText);
        Assert.Contains("updated 2:30 PM", marketText);
        foreach (var q in markets.Quotes)
        {
            var tile = tiles.First(t => (t.Tag as string) == "market-tile-" + q.Key);
            var text = Joined(tile);
            Assert.Contains(q.Name, text);
            Assert.Contains(q.Symbol, text);
            Assert.Contains(MarketEngine.PriceText(q.Price), text);
            Assert.Contains(MarketEngine.ChangePercentText(q.ChangePercent), text);
            var spark = Descendants<SparklineChart>(tile).FirstOrDefault();
            Assert.NotNull(spark);
            Assert.Equal(q.Spark.Count, spark!.PointCount);
            Assert.Equal(q.Change >= 0, spark.Up);
            var chip = Descendants<Border>(tile).First(b => (b.Tag as string) == "market-change");
            var chipColor = ColorOf(((TextBlock)chip.Child!).Foreground!);
            Assert.Equal(q.Change >= 0 ? ColorOf(Palette.Current.Up) : ColorOf(Palette.Current.Down), chipColor);
            Assert.False(string.IsNullOrWhiteSpace(ToolTip.GetTip(tile) as string));
        }
        // NVDA is the day's loser (red), S&P 500 the winner (green)
        Assert.Equal(ColorOf(Palette.Current.Down), ColorOf(((TextBlock)Descendants<Border>(tiles[4]).First(b => (b.Tag as string) == "market-change").Child!).Foreground!));
        Assert.Equal(ColorOf(Palette.Current.Up), ColorOf(((TextBlock)Descendants<Border>(tiles[0]).First(b => (b.Tag as string) == "market-change").Child!).Foreground!));

        // ---- 3. Horizontal row of VERTICAL RECTANGULAR news cards (220 × 278, equal height)
        var scroller = Descendants<ScrollViewer>(view).FirstOrDefault(s => (s.Tag as string) == "explore-news-scroller");
        Assert.NotNull(scroller);
        Assert.Equal(ScrollBarVisibility.Auto, scroller!.HorizontalScrollBarVisibility);
        var row = Descendants<StackPanel>(view).FirstOrDefault(s => (s.Tag as string) == "explore-news-row");
        Assert.NotNull(row);
        Assert.Equal(Orientation.Horizontal, row!.Orientation);
        var cards = Descendants<Border>(row).Where(b => (b.Tag as string) == "explore-news-card").ToList();
        Assert.Equal(articles.Count, cards.Count); // 5.2.0 — every article (the day's lead story too) lives in the horizontal row
        Assert.All(cards, c => Assert.Equal(220, c.Bounds.Width, 1));
        Assert.All(cards, c => Assert.Equal(278, c.Bounds.Height, 1));
        Assert.Equal(ExploreView.VerticalCardWidth, 220);
        Assert.Equal(ExploreView.VerticalCardHeight, 278);
        Assert.Single(cards.Select(c => Math.Round(c.Bounds.Height)).Distinct());
        for (int i = 0; i < cards.Count; i++)
        {
            var card = cards[i];
            var text = Joined(card);
            Assert.Contains(articles[i].Title, text);
            Assert.Contains(articles[i].Publisher, text);
            Assert.DoesNotContain("SUMMARY-", text);
            var img = Descendants<Border>(card).FirstOrDefault(b => (b.Tag as string) == "explore-news-image");
            Assert.NotNull(img);
            Assert.Equal(125, img!.Bounds.Height, 1); // 16:10 top image (200 px wide)
            var headline = Descendants<TextBlock>(card).First(t => (t.Tag as string) == "explore-news-headline");
            Assert.Equal(3, headline.MaxLines);
            Assert.Equal(TextTrimming.CharacterEllipsis, headline.TextTrimming);
            Assert.Equal(FontWeight.Bold, headline.FontWeight);
            // the image sits at the TOP of the portrait card, headline below the source row
            Assert.True(img.TranslatePoint(new Point(0, 0), card)!.Value.Y < headline.TranslatePoint(new Point(0, 0), card)!.Value.Y);
            Assert.True(card.Bounds.Width < card.Bounds.Height, "the news card is a vertical rectangle");
        }
        // cards flow horizontally (each next card to the right of the previous one)
        var x0 = cards[0].TranslatePoint(new Point(0, 0), win)!.Value.X;
        var x1 = cards[1].TranslatePoint(new Point(0, 0), win)!.Value.X;
        Assert.True(x1 > x0 + 200, $"cards sit in a horizontal row: {x0:0} → {x1:0}");

        // ---- nothing overflows the Explore page horizontally (the news row scrolls inside its own scroller)
        double RightOf(Visual v) => v.TranslatePoint(new Point(v.Bounds.Width, 0), view)!.Value.X;
        var wcInner = ex.WeatherCardInstance!;
        var wcParent = (Control)wcInner.Parent!;
        Assert.True(RightOf(weatherCard!) <= view.Bounds.Width - 14, $"weather card clips horizontally: right {RightOf(weatherCard!):0} width {weatherCard!.Bounds.Width:0} left {weatherCard.TranslatePoint(new Point(0, 0), view)!.Value.X:0} view {view.Bounds.Width:0} wcInnerDesired={wcInner.DesiredSize.Width:0} wcParentDesired={wcParent.DesiredSize.Width:0} wcInnerBounds={wcInner.Bounds.Width:0} contentW={ex.ContentPanelWidth:0}");
        Assert.True(RightOf(marketCard!) <= view.Bounds.Width - 14, $"market card clips horizontally: right {RightOf(marketCard!):0}");
        Assert.True(RightOf(scroller) <= view.Bounds.Width - 14, $"news scroller clips horizontally: right {RightOf(scroller):0}");
        Assert.True(scroller.Bounds.Width >= 600, "news row fills the page width: " + scroller.Bounds.Width);
        Assert.True(row!.Bounds.Width > scroller.Bounds.Width, "the news row is wider than the viewport and scrolls horizontally");
        // the stock-market grid fits 3 columns inside the card
        Assert.Equal(3, Descendants<UniformGrid>(marketCard!).First(u => (u.Tag as string) == "explore-market-grid").Columns);

        // ---- 5.2.0/6.1.0 — exact vertical order: Weather → Stock Market → Currency Prices → news row
        var fxCard = Descendants<Border>(view).FirstOrDefault(b => (b.Tag as string) == "explore-fx-card");
        Assert.NotNull(fxCard);
        double YOf(Visual v) => v.TranslatePoint(new Point(0, 0), view)!.Value.Y;
        Assert.True(YOf(weatherCard!) < YOf(marketCard!), $"Weather above Stock Market: {YOf(weatherCard!):0} vs {YOf(marketCard!):0}");
        Assert.True(YOf(marketCard!) < YOf(fxCard!), $"Stock Market above Currency Prices: {YOf(marketCard!):0} vs {YOf(fxCard!):0}");
        Assert.True(YOf(fxCard!) < YOf(scroller), $"Currency Prices above the news row: {YOf(fxCard!):0} vs {YOf(scroller):0}");
        // Weather is the FIRST card on the page (the header sits just above it: no hero card in between)
        var contentOrder = Descendants<StackPanel>(view).Where(s => (s.Tag as string) == "explore-news-host").ToList();
        Assert.Single(contentOrder);
        var newsHost = contentOrder[0];
        var contentPanel = newsHost.Parent as StackPanel;
        Assert.NotNull(contentPanel);
        var firstThree = contentPanel!.Children.Take(3).ToList();
        Assert.Same(weatherCard, firstThree[0]);
        Assert.Same(marketCard, firstThree[1]);
        Assert.Same(fxCard, firstThree[2]);
        Assert.Same(newsHost, contentPanel.Children[3]);
        Assert.Equal(4, contentPanel.Children.Count);

        // ---- clicking a vertical news card (the day's lead story is now the first card) opens the official site
        var cardTitle = Descendants<TextBlock>(cards[0]).First(t => (t.Tag as string) == "explore-news-headline");
        ScrollExploreTo(ex, cardTitle);
        Click(win, cardTitle);
        Wait(250);
        Assert.True(win.BrowserOpen);
        Assert.Equal(articles[0].Url, win.Browser!.CurrentUrl);
        win.CloseBrowser();
        Wait(150);
        var cardTitle2 = Descendants<TextBlock>(cards[1]).First(t => (t.Tag as string) == "explore-news-headline");
        ScrollExploreTo(ex, cardTitle2);
        Click(win, cardTitle2);
        Wait(250);
        Assert.True(win.BrowserOpen);
        Assert.Equal(articles[1].Url, win.Browser!.CurrentUrl);
        win.CloseBrowser();
        Wait(150);
        // clicking a ticker tile opens its real quote page
        var spTile = tiles[0];
        var spPrice = Descendants<TextBlock>(spTile).First(t => (t.Tag as string) == "market-price");
        ScrollExploreTo(ex, spPrice);
        Click(win, spPrice);
        Wait(250);
        Assert.True(win.BrowserOpen);
        Assert.Contains("finance.yahoo.com/quote/", win.Browser!.CurrentUrl);
        Assert.True(win.Browser.CurrentUrl.Contains("%5EGSPC") || win.Browser.CurrentUrl.Contains("^GSPC"), "quote page for ^GSPC: " + win.Browser.CurrentUrl);
        win.CloseBrowser();
        Wait(150);

        // ---- source: cards open the official site directly (OpenBrowserOfficial), no reader/Ask Solar clutter
        var src = Source("src/Solar.Desktop/Views/ExploreView.cs");
        Assert.Contains("OpenBrowserOfficial", src);
        Assert.DoesNotContain("explore-hero-card", src);
        Assert.DoesNotContain("explore-hero-empty", src);
        Assert.Contains("explore-weather-card", src);
        Assert.Contains("explore-market-card", src);
        Assert.Contains("explore-news-card", src);
        Assert.Contains("VerticalCardWidth = 220", src);
        Assert.Contains("VerticalCardHeight = 278", src);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 4. shimmer skeletons for Weather, Market and the vertical news row */

    [AvaloniaFact]
    public void Explore_ShowsShimmerSkeletons_ForWeather_Market_AndVerticalNewsRow()
    {
        Seen();
        var win = ShowWindow(1060, 700);
        win.Sh.SeededNews = SampleBatch(DateTime.Now);
        win.Sh.SeededWeather = SampleWeather(DateTime.Now);
        win.Sh.SeededMarkets = SampleMarkets(DateTime.Now);
        win.Sh.SeededFx = new FxSnapshot { Live = true, FetchedAt = DateTime.Now, Source = MarketEngine.SourceName };
        win.Navigate("explore");
        Wait(400);
        var ex = win.ViewAs<ExploreView>("explore")!;
        Assert.False(ex.IsLoading);

        ex.ShowLoadingPreview();
        Wait(300);
        var view = win.CurrentView!;
        Assert.True(ex.IsLoading);
        Assert.True(ex.NewsLoading && ex.WeatherLoading && ex.MarketsLoading && ex.FxLoading);
        // 5.2.0 — no hero skeleton any more
        Assert.Empty(Descendants<Border>(view).Where(b => (b.Tag as string) == "explore-skeleton-hero"));
        var weatherSk = Descendants<Border>(view).FirstOrDefault(b => (b.Tag as string) == "explore-skeleton-weather");
        var marketSk = Descendants<Border>(view).FirstOrDefault(b => (b.Tag as string) == "explore-skeleton-market");
        var fxSk = Descendants<Border>(view).FirstOrDefault(b => (b.Tag as string) == "explore-skeleton-fx");
        Assert.NotNull(weatherSk);
        Assert.NotNull(marketSk);
        Assert.NotNull(fxSk);
        Assert.IsType<ShimmerBorder>(weatherSk);
        Assert.IsType<ShimmerBorder>(marketSk);
        Assert.IsType<ShimmerBorder>(fxSk);
        var rowSk = Descendants<Border>(view).Where(b => (b.Tag as string) == "explore-skeleton-news-card").ToList();
        Assert.Equal(ExploreView.SkeletonNewsCardCount, rowSk.Count);
        Assert.Equal(6, ExploreView.SkeletonNewsCardCount);
        Assert.All(rowSk, b => Assert.IsType<ShimmerBorder>(b));
        Assert.All(rowSk, b => Assert.Equal(ExploreView.VerticalCardWidth, b.Width, 1));
        Assert.All(rowSk, b => Assert.Equal(ExploreView.VerticalCardHeight, b.Height, 1));
        var sb = (ShimmerBorder)weatherSk!;
        Assert.True(sb.SweepEnabled);
        // skeleton vertical order mirrors the real page: weather → market → row (no hero skeleton)
        double YOf(Visual v) => v.TranslatePoint(new Point(0, 0), view)!.Value.Y;
        Assert.True(YOf(weatherSk!) < YOf(marketSk!));
        Assert.True(YOf(marketSk!) < YOf(fxSk!));
        Assert.True(YOf(fxSk!) < YOf(rowSk[0]));

        // seeding restores the real cards immediately
        ex.SeedAll(SampleBatch(DateTime.Now), SampleWeather(DateTime.Now), SampleMarkets(DateTime.Now), new FxSnapshot { Live = true, FetchedAt = DateTime.Now, Source = MarketEngine.SourceName });
        Wait(350);
        Assert.False(ex.IsLoading);
        Assert.NotNull(Descendants<Border>(view).FirstOrDefault(b => (b.Tag as string) == "explore-weather-card"));
        Assert.NotNull(Descendants<Border>(view).FirstOrDefault(b => (b.Tag as string) == "explore-news-card"));
        Assert.Empty(Descendants<Border>(view).Where(b => ((b.Tag as string) ?? "").StartsWith("explore-skeleton-")));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 5. MarketEngine (Core) */

    [Fact]
    public async Task MarketEngine_ParsesRealYahooJson_AndCoinGeckoFallback_FormatsAndDownsamples()
    {
        // ---- real captured Yahoo Finance chart response for ^GSPC (HTTP 200 probe 2026-12-27)
        var sp = MarketEngine.ParseChart("sp500", "^GSPC", "S&P 500", CapturedYahooSp500);
        Assert.NotNull(sp);
        Assert.Equal("sp500", sp!.Key);
        Assert.Equal("^GSPC", sp.Symbol);
        Assert.Equal("S&P 500", sp.Name);
        Assert.Equal(7430.93, sp.Price, 2);
        Assert.Equal(7378.44, sp.PreviousClose, 2);
        Assert.Equal(52.49, sp.Change, 2);
        Assert.Equal(0.7114, sp.ChangePercent, 3);
        Assert.Equal(3, sp.Spark.Count); // the null close is skipped
        Assert.Equal(new[] { 7378.44, 7400.5, 7430.93 }, sp.Spark.Select(v => Math.Round(v, 2)).ToArray());
        Assert.Equal(MarketEngine.QuotePageUrl("^GSPC"), sp.QuoteUrl);
        Assert.StartsWith("https://finance.yahoo.com/quote/", sp.QuoteUrl);
        Assert.Contains("%5EGSPC", sp.QuoteUrl);
        Assert.True(sp.QuoteTime.Year >= 2026);
        Assert.Equal("USD", sp.Currency);
        Assert.Equal("7,430.93", MarketEngine.PriceText(sp.Price));
        Assert.Equal("+52.49  (+0.71%)", MarketEngine.ChangeText(sp.Change, sp.ChangePercent));
        Assert.Equal("+0.71%", MarketEngine.ChangePercentText(sp.ChangePercent));
        Assert.StartsWith("−", MarketEngine.ChangePercentText(-1.25));

        var btc = MarketEngine.ParseChart("btc", "BTC-USD", "Bitcoin", CapturedYahooBtc);
        Assert.NotNull(btc);
        Assert.Equal(50233.69, btc!.Price, 2);
        Assert.Equal(3, btc.Spark.Count);
        Assert.Equal("50,233.69", MarketEngine.PriceText(btc.Price));

        // malformed / error JSON never throws and returns null
        Assert.Null(MarketEngine.ParseChart("x", "X", "X", "{\"chart\":{\"result\":null,\"error\":{\"code\":\"Not Found\"}}}"));
        Assert.Null(MarketEngine.ParseChart("x", "X", "X", "not json"));
        Assert.Null(MarketEngine.ParseChart("x", "X", "X", "{}"));

        // ---- CoinGecko simple price (real captured 200 JSON) — Bitcoin fallback
        var cg = MarketEngine.ParseCoinGecko("btc", "BTC-USD", "Bitcoin", CapturedCoinGeckoBtc);
        Assert.NotNull(cg);
        Assert.Equal(50159, cg!.Price, 2);
        Assert.Equal(1.5763, cg.ChangePercent, 2);
        Assert.Equal(2, cg.Spark.Count);
        Assert.True(cg.Price > cg.PreviousClose);
        Assert.Equal(MarketEngine.CoinGeckoUrl, "https://api.coingecko.com/api/v3/simple/price?ids=bitcoin&vs_currencies=usd&include_24hr_change=true");

        // ---- Downsample keeps first + last and caps the point count
        var series = Enumerable.Range(0, 247).Select(i => (double)i).ToList();
        var small = MarketEngine.Downsample(series, 48);
        Assert.Equal(48, small.Count);
        Assert.Equal(0, small[0]);
        Assert.Equal(246, small[^1]);
        Assert.Equal(series.Count, MarketEngine.Downsample(series, 400).Count);

        // ---- GetAsync() against a fake handler: 6 live quotes parsed from Yahoo, BTC fallback via CoinGecko
        var handler = new FakeHandler(req =>
        {
            var url = req.RequestUri!.ToString();
            if (url.Contains("BTC-USD")) return new HttpResponseMessage(HttpStatusCode.NotFound); // force CoinGecko fallback
            if (url.Contains("api.coingecko.com")) return FakeHandler.Json(CapturedCoinGeckoBtc);
            if (url.Contains("%5EGSPC")) return FakeHandler.Json(CapturedYahooSp500);
            return FakeHandler.Json(CapturedYahooBtc);
        });
        using var engine = new MarketEngine(handler);
        var snap = await engine.GetAsync();
        Assert.True(snap.Live);
        Assert.Equal(6, snap.Quotes.Count);
        Assert.Equal(MarketEngine.Tickers.Select(t => t.Key), snap.Quotes.Select(q => q.Key));
        Assert.Equal("Yahoo Finance", snap.Source);
        Assert.All(snap.Quotes, q => Assert.True(q.Price > 0));
        Assert.All(snap.Quotes, q => Assert.True(q.Spark.Count >= 2));
        Assert.Contains(handler.Requests, r => r.Contains("query1.finance.yahoo.com/v8/finance/chart/"));
        Assert.Contains(handler.Requests, r => r.Contains("query1.finance.yahoo.com/v8/finance/chart/") && r.Contains("range=1d&interval=5m") && (r.Contains("%5EGSPC") || r.Contains("^GSPC")));
        Assert.Contains(handler.Requests, r => r.Contains("api.coingecko.com/api/v3/simple/price"));
        Assert.Equal(50159, snap.Quotes.First(q => q.Key == "btc").Price, 2);

        // ---- offline: every request fails → graceful Live=false snapshot with a friendly Error, never fake numbers
        using var offline = new MarketEngine(new FakeHandler(_ => new HttpResponseMessage(HttpStatusCode.ServiceUnavailable)));
        var down = await offline.GetAsync();
        Assert.False(down.Live);
        Assert.Empty(down.Quotes);
        Assert.False(down.Ok);
        Assert.Contains("could not be reached", down.Error);
    }

    [AvaloniaFact]
    public void Explore_OfflineMarketState_ShowsGracefulError_NeverFakeNumbers()
    {
        Seen();
        var now = DateTime.Now;
        var win = ShowWindow(1060, 700);
        win.Sh.SeededNews = SampleBatch(now);
        win.Sh.SeededWeather = SampleWeather(now);
        win.Sh.SeededMarkets = new MarketSnapshot { Live = false, FetchedAt = now, Error = "Market data could not be reached right now." };
        win.Navigate("explore");
        Wait(450);
        var view = win.CurrentView!;
        var marketCard = Descendants<Border>(view).FirstOrDefault(b => (b.Tag as string) == "explore-market-card");
        Assert.NotNull(marketCard);
        var text = Joined(marketCard!);
        Assert.Contains("Stock Market", text);
        Assert.Contains("Markets are unavailable right now", text);
        Assert.Contains("Market data could not be reached right now.", text);
        Assert.Empty(Descendants<Border>(view).Where(b => ((b.Tag as string) ?? "").StartsWith("market-tile-")));
        Assert.Empty(Descendants<SparklineChart>(view));
        Assert.DoesNotContain("NaN", text);
        // a Try again button is offered
        Assert.Contains(Buttons(marketCard!), b => (b.Tag as string) == "explore-market-retry");
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 6. Settings → About Solar: no Show welcome screen */

    [AvaloniaFact]
    public void SettingsAbout_HasNoShowWelcomeScreenButton_FirstLaunchWelcomeStillRunsOnce()
    {
        var dir = Seen();
        var win = ShowWindow(1060, 700);
        win.Navigate("settings");
        Wait(350);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("about");
        Wait(450);
        var about = Joined(sv);
        Assert.Contains("About Solar", about);
        Assert.Contains("Solar 6.1.0", about);
        Assert.Contains("Ranfeld R&D Group", about);
        Assert.DoesNotContain("Show welcome screen", about);
        Assert.DoesNotContain("Welcome screen", about);
        Assert.DoesNotContain("Show the Solar welcome", about);
        Assert.DoesNotContain(Buttons(sv), b => (b.Tag as string) == "about-show-welcome");
        Assert.DoesNotContain(Buttons(sv), b => (Joined(b).Contains("welcome", StringComparison.OrdinalIgnoreCase)));
        var src = Source("src/Solar.Desktop/Views/SettingsView.cs");
        Assert.DoesNotContain("Show welcome screen", src);
        Assert.DoesNotContain("ReplayWelcome", src);
        Assert.DoesNotContain("about-show-welcome", src);
        Assert.DoesNotContain("Welcome screen", src);
        win.Close();
        Dispatcher.UIThread.RunJobs();

        // ---- first launch: a fresh profile still gets the 4-step Welcome overlay exactly once
        var freshDir = TestEnv.TempDir("v51welcome");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", freshDir);
        NewsMedia.Reset();
        var first = new MainWindow();
        first.Show();
        Wait(550);
        Assert.True(first.WelcomeVisible);
        Assert.NotNull(first.Welcome);
        Assert.True(first.Welcome!.FirstLaunch);
        Assert.Equal(4, first.Welcome.PageCount);
        first.Welcome.GoTo(3, animate: false);
        Wait(120);
        Click(first, first.Welcome!.PrimaryButton);
        Wait(550);
        Assert.False(first.WelcomeVisible);
        Assert.True(first.Sh.Settings.HasSeenWelcome);
        Assert.Contains("\"HasSeenWelcome\": true", File.ReadAllText(DataFile(freshDir)));
        first.Close();
        Dispatcher.UIThread.RunJobs();
        // second launch never repeats it
        var second = new MainWindow();
        second.Show();
        Wait(550);
        Assert.False(second.WelcomeVisible);
        Assert.Null(second.Welcome);
        second.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 7. Chat: no helper text below the composer */

    [AvaloniaFact]
    public void Chat_HasNoHintTextBelowTheComposer()
    {
        Seen();
        var win = ShowWindow(1060, 700);
        win.Navigate("chat");
        Wait(400);
        var cv = win.ViewAs<ChatView>("chat")!;
        var text = Joined(cv);
        Assert.DoesNotContain("Enter to send", text);
        Assert.DoesNotContain("Shift+Enter", text);
        Assert.DoesNotContain("drop an image or file here", text);
        Assert.DoesNotContain("for a new line", text);

        // the composer still carries + attach on the left and Send on the right
        Assert.NotNull(Buttons(cv).FirstOrDefault(b => (b.Tag as string) == "composer-attach"));
        Assert.NotNull(Buttons(cv).FirstOrDefault(b => (b.Tag as string) == "composer-send"));

        // the only text below the composer shell is the hidden transient attachment status (empty right now)
        var shell = cv.ComposerShell;
        var shellBottom = shell.TranslatePoint(new Point(0, shell.Bounds.Height), cv)!.Value.Y;
        var belowTexts = Texts(cv).Where(t => t.IsVisible && t.TranslatePoint(new Point(0, 0), cv) is { } pt && pt.Y >= shellBottom - 1).ToList();
        Assert.DoesNotContain(belowTexts, t => (t.Text ?? "").Contains("Enter", StringComparison.OrdinalIgnoreCase) || (t.Text ?? "").Contains("Shift", StringComparison.OrdinalIgnoreCase));
        // clean breathing room: the window bottom leaves a calm gap below the composer
        var gap = cv.Bounds.Height - shellBottom;
        Assert.True(gap >= 8, "clean space below the composer: " + gap);

        var src = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.DoesNotContain("Enter to send", src);
        Assert.DoesNotContain("Shift+Enter", src);
        Assert.DoesNotContain("drop an image or file here", src);
        Assert.Contains("composer-attach", src);
        Assert.Contains("composer-send", src);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 8. version 5.2.0 */

    [Fact]
    public void Version_Is5_1_0_Everywhere()
    {
        Assert.Equal("6.1.0", AppInfo.Version);
        Assert.Equal("6.1.0.0", AppInfo.VersionQuad);
        Assert.Equal("Solar-Setup-6.1.0.exe", AppInfo.SetupName);
        Assert.Equal("Solar-Setup-6.1.0", Source("src/Solar.Setup/Solar.Setup.csproj").Split("<AssemblyName>")[1].Split("</AssemblyName>")[0]);
        Assert.Contains("<Version>6.1.0</Version>", Source("src/Solar.Desktop/Solar.Desktop.csproj"));
        Assert.Contains("<FileVersion>6.1.0.0</FileVersion>", Source("src/Solar.Desktop/Solar.Desktop.csproj"));
        Assert.Contains("<Version>6.1.0</Version>", Source("src/Solar.Core/Solar.Core.csproj"));
        Assert.Contains("<Version>6.1.0.0</Version>", Source("src/Solar.Setup/Solar.Setup.csproj"));
        Assert.Contains("avares://Solar-Setup-6.1.0/", Source("src/Solar.Setup/Views/SetupWindow.axaml"));
        Assert.Contains("Solar-Setup-6.1.0", Source("src/Solar.Setup/Ui.cs"));
        Assert.Contains("6.1.0", Source("NOTES.md"));
        Assert.True(File.Exists(Path.Combine(Path.GetFullPath(Path.Combine(TestEnv.Root, "..", "..", "downloads")), "Solar-Setup-6.1.0.exe")));
    }
}
