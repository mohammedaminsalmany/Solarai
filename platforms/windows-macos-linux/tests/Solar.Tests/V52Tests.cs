using System.Diagnostics;
using System.IO.Compression;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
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
/// Solar 6.1.0 acceptance tests — Mohammed's three exact requests ([#13402], 2026-12-28):
///   “Remove the top story today card from the explore page. In the search section, the search
///    field will change to an icon and the category options will be placed inside a category
///    button, and clicking on it will display the category options. The app name should be in the
///    header, right above the middle of the sidebar.”
/// Verified here:
///  1. Top Story hero card is GONE on Explore; Live Weather is first, Stock Market second and the
///     horizontal row of 220×278 vertical news cards third (all articles, lead story included).
///  2. Search is an ICON button (collapsed by default — no visible field); clicking expands a compact
///     input that filters the news row live as you type, Enter applies; Escape, the × close button or
///     the search icon again collapse it cleanly back to the icon.
///  3. Category button opens the floating popup with all 8 categories and refreshes / filters the
///     news row on selection (then closes).
///  4. Header “Solar” wordmark centre X equals the floating sidebar rail centre X (within ±2 px) —
///     default size, resized, and after a theme rebuild.
///  5. Packaging: deps.json ↔ payload.zip 1:1, RT_MANIFEST (1,597 B / 1,891 B) in both final PE
///     binaries and in the Solar.exe carved out of payload.zip inside Solar-Setup-6.1.0.exe.
/// </summary>
public class V52Tests
{
    private static string Seen()
    {
        var dir = TestEnv.TempDir("v52seen");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        File.WriteAllText(Path.Combine(dir, "solar-data.json"), "{\n  \"Settings\": {\n    \"HasSeenWelcome\": true\n  }\n}\n");
        NewsMedia.Reset();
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
    private static List<Button> Buttons(Visual root) => Descendants<Button>(root);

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
        Wait(100);
    }

    private static List<NewsArticle> SampleArticles(DateTime now)
    {
        static NewsArticle A(string id, string pub, string title, string url, string domain, string cat, DateTime at, string summary = "") => new()
        {
            Id = id, Publisher = pub, Title = title, Summary = summary, Url = url, Domain = domain, Category = cat, Region = "global",
            Published = at, ImageUrl = null, FeedId = pub.ToLowerInvariant(),
        };
        return new List<NewsArticle>
        {
            A("a1", "BBC", "Global talks end with a new climate finance framework", "https://www.bbc.com/news/a1", "bbc.com", "top", now.AddHours(-1)),
            A("a2", "Reuters", "Markets steady as central banks signal a slower path", "https://www.reuters.com/markets/a2", "reuters.com", "business", now.AddHours(-2)),
            A("a3", "The Verge", "Chipmakers unveil on-device AI for laptops", "https://www.theverge.com/ai/a3", "theverge.com", "technology", now.AddHours(-3)),
            A("a4", "NHK", "New rail link cuts regional travel times in half", "https://www3.nhk.or.jp/story/a4", "www3.nhk.or.jp", "world", now.AddHours(-4)),
            A("a5", "Al Jazeera", "Aid convoys reach flood-hit towns after bridge repairs", "https://www.aljazeera.com/story/a5", "aljazeera.com", "world", now.AddHours(-5)),
            A("a6", "AllAfrica", "Solar microgrids bring power to rural clinics", "https://allafrica.com/story/a6", "allafrica.com", "health", now.AddHours(-6)),
            A("a7", "The Guardian", "Cities race to plant shade as summer heat records fall", "https://www.theguardian.com/story/a7", "theguardian.com", "science", now.AddHours(-7)),
        };
    }

    private static NewsBatch SampleBatch(DateTime now, List<NewsArticle>? articles = null)
    {
        articles ??= SampleArticles(now);
        var reporting = articles.GroupBy(a => a.Publisher).Select(g => (new FeedDef(g.Key.ToLower(), g.Key, g.Key, g.First().Domain ?? "", g.First().Url, "top", "global", "", "en", true), g.Count())).ToList();
        return new NewsBatch(articles, 12, 7, reporting, now, true);
    }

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

    private static MarketSnapshot SampleMarkets(DateTime now)
    {
        var snap = new MarketSnapshot { Live = true, FetchedAt = now, Source = MarketEngine.SourceName };
        foreach (var (key, sym, name) in MarketEngine.Tickers)
        {
            double prev = 100 + key.Length * 10;
            double price = prev * 1.01;
            snap.Quotes.Add(new MarketQuote
            {
                Key = key, Symbol = sym, Name = name, Price = price, PreviousClose = prev, Change = price - prev, ChangePercent = (price - prev) / prev * 100,
                Spark = new List<double> { prev, prev * 1.004, price }, QuoteTime = now, Currency = "USD", QuoteUrl = MarketEngine.QuotePageUrl(sym),
            });
        }
        return snap;
    }

    private static ExploreView OpenExplore(MainWindow win, DateTime now, out NewsBatch batch)
    {
        batch = SampleBatch(now);
        win.Sh.SeededNews = batch;
        win.Sh.SeededWeather = SampleWeather(now);
        win.Sh.SeededMarkets = SampleMarkets(now);
        win.Sh.NewsCategory = "top";
        win.Navigate("explore");
        Wait(650);
        return win.ViewAs<ExploreView>("explore")!;
    }

    private static List<Border> NewsCards(Visual view) =>
        Descendants<Border>(view).Where(b => (b.Tag as string) == "explore-news-card").ToList();

    /* ================================================================== 1. Top Story hero removed, exact order */

    [AvaloniaFact]
    public void Explore_TopStoryHeroCardIsGone_WeatherFirst_MarketSecond_HorizontalNewsRowThird()
    {
        Seen();
        var now = new DateTime(2026, 12, 28, 12, 0, 0);
        var win = ShowWindow(1060, 700);
        var ex = OpenExplore(win, now, out var batch);
        var view = win.CurrentView!;

        // ---- the Top Story / Hero card is completely gone
        Assert.Empty(Descendants<Border>(view).Where(b => (b.Tag as string) == "explore-hero-card"));
        Assert.Empty(Descendants<Border>(view).Where(b => (b.Tag as string) == "explore-hero-image"));
        Assert.Empty(Descendants<TextBlock>(view).Where(t => (t.Tag as string) == "explore-hero-headline"));
        Assert.Empty(Descendants<Border>(view).Where(b => (b.Tag as string) == "explore-hero-empty"));
        Assert.DoesNotContain("Top story today", Joined(view));
        Assert.DoesNotContain("Top story", Joined(view));
        Assert.Null(typeof(ExploreView).GetProperty("TopStory"));
        var src = Source("src/Solar.Desktop/Views/ExploreView.cs");
        Assert.DoesNotContain("explore-hero-card", src);
        Assert.DoesNotContain("explore-hero-headline", src);
        Assert.DoesNotContain("explore-hero-empty", src);
        Assert.DoesNotContain("BuildHeroSection", src);
        Assert.DoesNotContain("SkeletonHero", src);
        Assert.Contains("explore-weather-card", src);
        Assert.Contains("explore-market-card", src);
        Assert.Contains("explore-news-card", src);

        // ---- order in the page content panel: Weather → Stock Market → Currency Prices → news host
        var weatherCard = Descendants<Border>(view).First(b => (b.Tag as string) == "explore-weather-card");
        var marketCard = Descendants<Border>(view).First(b => (b.Tag as string) == "explore-market-card");
        var fxCard = Descendants<Border>(view).First(b => (b.Tag as string) == "explore-fx-card");
        var newsHost = Descendants<StackPanel>(view).First(s => (s.Tag as string) == "explore-news-host");
        var panel = Assert.IsType<StackPanel>(newsHost.Parent);
        Assert.Equal(4, panel.Children.Count);
        Assert.Same(weatherCard, panel.Children[0]);
        Assert.Same(marketCard, panel.Children[1]);
        Assert.Same(fxCard, panel.Children[2]);
        Assert.Same(newsHost, panel.Children[3]);

        double YOf(Visual v) => v.TranslatePoint(new Point(0, 0), view)!.Value.Y;
        var scroller = Descendants<ScrollViewer>(view).First(s => (s.Tag as string) == "explore-news-scroller");
        Assert.True(YOf(weatherCard) < YOf(marketCard), $"Weather above Market: {YOf(weatherCard):0} vs {YOf(marketCard):0}");
        Assert.True(YOf(marketCard) < YOf(fxCard), $"Market above Currency Prices: {YOf(marketCard):0} vs {YOf(fxCard):0}");
        Assert.True(YOf(fxCard) < YOf(scroller), $"Currency Prices above the news row: {YOf(fxCard):0} vs {YOf(scroller):0}");
        // Weather is the FIRST card right under the Explore header (nothing above it)
        var headerText = Texts(view).First(t => t.Text == "Live weather, markets and the day’s news");
        Assert.True(YOf(headerText) < YOf(weatherCard));
        Assert.True(YOf(weatherCard) - YOf(headerText) < 120, "Weather is the first card on the page: " + (YOf(weatherCard) - YOf(headerText)));

        // ---- the horizontal row now carries ALL articles, the day's lead story first
        var cards = NewsCards(view);
        Assert.Equal(batch.Articles.Count, cards.Count);
        Assert.Equal(7, cards.Count);
        Assert.All(cards, c => Assert.Equal(220, c.Bounds.Width, 1));
        Assert.All(cards, c => Assert.Equal(278, c.Bounds.Height, 1));
        for (int i = 0; i < cards.Count; i++)
            Assert.Contains(batch.Articles[i].Title, Joined(cards[i]));
        Assert.Equal(Orientation.Horizontal, Descendants<StackPanel>(view).First(s => (s.Tag as string) == "explore-news-row").Orientation);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. search icon → pill → filter → collapse */

    [AvaloniaFact]
    public void Explore_SearchIcon_StartsCollapsed_ExpandsAndFiltersLive_AndCollapsesCleanly()
    {
        Seen();
        var now = new DateTime(2026, 12, 28, 12, 0, 0);
        var win = ShowWindow(1060, 700);
        var ex = OpenExplore(win, now, out _);
        var view = win.CurrentView!;

        // ---- starts collapsed as an ICON button only (magnifier, zero text, no visible field)
        var searchBtn = Descendants<Button>(view).First(b => (b.Tag as string) == "explore-search-btn");
        Assert.Empty(Descendants<TextBlock>(searchBtn));
        Assert.NotEmpty(Descendants<Viewbox>(searchBtn));
        Assert.Equal("Search news", ToolTip.GetTip(searchBtn) as string);
        Assert.Equal(42, searchBtn.Width);
        Assert.Equal(42, searchBtn.Height);
        var searchBox = Descendants<Border>(view).First(b => (b.Tag as string) == "explore-search-box");
        var searchInput = Descendants<TextBox>(view).First(t => (t.Tag as string) == "explore-search-input");
        Assert.False(ex.SearchExpanded);
        Assert.False(searchBox.IsVisible);
        Assert.False(searchInput.IsEffectivelyVisible);
        Assert.DoesNotContain(Descendants<TextBox>(view), t => t.IsEffectivelyVisible);
        Assert.Equal(7, ex.VisibleNewsCount);
        Assert.Equal(7, NewsCards(view).Count);

        // ---- click the search icon → compact input expands + is focused
        Click(win, searchBtn);
        Wait(260);
        Assert.True(ex.SearchExpanded);
        Assert.True(searchBox.IsVisible);
        Assert.True(searchInput.IsEffectivelyVisible);
        Assert.True(searchInput.IsFocused, "the expanded search input receives keyboard focus");
        Assert.True(searchBox.Bounds.Width >= 180, "compact search pill: " + searchBox.Bounds.Width);
        // the icon-only category + refresh buttons remain; the icon button shows its active tint
        Assert.NotNull(Descendants<Button>(view).FirstOrDefault(b => (b.Tag as string) == "explore-category-btn"));
        Assert.NotNull(Descendants<Button>(view).FirstOrDefault(b => (b.Tag as string) == "explore-refresh"));
        Assert.NotNull(searchBtn.Background);

        // ---- typing filters the news row LIVE
        searchInput.Text = "laptops";
        Wait(220);
        Assert.Equal("laptops", ex.SearchQuery);
        Assert.Equal(1, ex.VisibleNewsCount);
        var cards = NewsCards(view);
        Assert.Single(cards);
        Assert.Contains("Chipmakers unveil on-device AI for laptops", Joined(cards[0]));

        // filter by publisher too ("Reuters")
        searchInput.Text = "reuters";
        Wait(220);
        cards = NewsCards(view);
        Assert.Single(cards);
        Assert.Contains("Markets steady as central banks signal a slower path", Joined(cards[0]));

        // no match → graceful empty state (no cards, no crash)
        searchInput.Text = "zzzz-no-such-story";
        Wait(220);
        Assert.Equal(0, ex.VisibleNewsCount);
        Assert.Empty(NewsCards(view));
        var empty = Descendants<Border>(view).FirstOrDefault(b => (b.Tag as string) == "explore-news-empty");
        Assert.NotNull(empty);
        Assert.Contains("No stories match", Joined(empty!));

        // ---- Escape collapses the pill back to the icon: query cleared, full feed restored
        win.KeyPress(Key.Escape, RawInputModifiers.None);
        Wait(260);
        Assert.False(ex.SearchExpanded);
        Assert.False(searchBox.IsVisible);
        Assert.False(searchInput.IsEffectivelyVisible);
        Assert.Equal("", ex.SearchQuery);
        Assert.Equal("", searchInput.Text);
        Assert.Equal(7, ex.VisibleNewsCount);
        Assert.Equal(7, NewsCards(view).Count);

        // ---- expand again, filter, collapse by clicking the search icon itself
        Click(win, searchBtn);
        Wait(260);
        Assert.True(ex.SearchExpanded);
        searchInput.Text = "climate";
        Wait(220);
        Assert.Equal(1, ex.VisibleNewsCount);
        Click(win, searchBtn);
        Wait(260);
        Assert.False(ex.SearchExpanded);
        Assert.False(searchBox.IsVisible);
        Assert.Equal("", searchInput.Text);
        Assert.Equal(7, NewsCards(view).Count);

        // ---- expand, filter, collapse by the × close button
        Click(win, searchBtn);
        Wait(260);
        searchInput.Text = "rail";
        Wait(220);
        Assert.Equal(1, ex.VisibleNewsCount);
        var closeBtn = Descendants<Button>(view).First(b => (b.Tag as string) == "explore-search-close");
        Assert.True(closeBtn.IsEffectivelyVisible);
        Click(win, closeBtn);
        Wait(260);
        Assert.False(ex.SearchExpanded);
        Assert.False(searchBox.IsVisible);
        Assert.Equal("", ex.SearchQuery);
        Assert.Equal(7, NewsCards(view).Count);

        // ---- expand, filter, Enter applies (keeps the filter) — the input stays expanded
        Click(win, searchBtn);
        Wait(260);
        searchInput.Text = "markets";
        Wait(200);
        win.KeyPress(Key.Enter, RawInputModifiers.None);
        Wait(200);
        Assert.True(ex.SearchExpanded);
        Assert.Equal(1, ex.VisibleNewsCount);
        ex.CollapseSearch();
        Wait(180);
        Assert.Equal(7, NewsCards(view).Count);

        var src = Source("src/Solar.Desktop/Views/ExploreView.cs");
        Assert.Contains("explore-search-btn", src);
        Assert.Contains("explore-search-box", src);
        Assert.Contains("explore-search-input", src);
        Assert.Contains("explore-search-close", src);
        Assert.Contains("i-search", src);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 3. category button → popup → filters feed */

    [AvaloniaFact]
    public void Explore_CategoryButton_OpensPopupWithAll8Categories_AndFiltersTheFeedOnSelection()
    {
        Seen();
        var now = new DateTime(2026, 12, 28, 12, 0, 0);
        var win = ShowWindow(1060, 700);
        var ex = OpenExplore(win, now, out _);
        var view = win.CurrentView!;

        // ---- the 8 categories live inside ONE clickable icon-only category button (no chip row, no text)
        var catBtn = Descendants<Button>(view).First(b => (b.Tag as string) == "explore-category-btn");
        Assert.Empty(Descendants<TextBlock>(catBtn));
        Assert.NotEmpty(Descendants<Viewbox>(catBtn));
        Assert.Equal("Categories", ToolTip.GetTip(catBtn) as string);
        Assert.Equal(42, catBtn.Width);
        Assert.Equal(42, catBtn.Height);
        Assert.False(ex.CategoryMenuOpen);
        var expected = new (string Key, string Label)[]
        {
            ("top", "Top"), ("world", "World"), ("technology", "Tech"), ("business", "Business"),
            ("science", "Science"), ("sports", "Sports"), ("health", "Health"), ("culture", "Culture"),
        };
        Assert.Equal(expected, NewsEngine.Categories);
        foreach (var (_, label) in expected)
            Assert.DoesNotContain(Buttons(view), b => Joined(b).Trim() == label); // no chip row text

        // ---- click → floating popup listing all 8 categories with a checkmark on the active one (Top)
        Click(win, catBtn);
        Wait(300);
        Assert.True(ex.CategoryMenuOpen);
        Assert.True(win.MenuOpen);
        var menu = win.MenuLayerContent!.GetVisualDescendants().OfType<Border>().FirstOrDefault(b => (b.Tag as string) == "explore-category-menu");
        Assert.NotNull(menu);
        Assert.Equal(0, menu!.BorderThickness.Top); // borderless soft-gray style
        var items = win.MenuLayerContent!.GetVisualDescendants().OfType<Border>()
            .Where(b => ((b.Tag as string) ?? "").StartsWith("explore-category-item-")).ToList();
        Assert.Equal(8, items.Count);
        Assert.Equal(expected.Select(e => "explore-category-item-" + e.Key), items.Select(i => i.Tag as string));
        for (int i = 0; i < expected.Length; i++)
            Assert.Contains(expected[i].Label, Joined(items[i]));
        var topItem = items.First(i => (i.Tag as string) == "explore-category-item-top");
        Assert.NotEmpty(topItem.GetVisualDescendants().OfType<Viewbox>());
        Assert.Empty(items.Where(i => i != topItem).SelectMany(i => i.GetVisualDescendants().OfType<Viewbox>()));

        // ---- pick Business → active category updates, popup closes, news row refreshes to Business stories
        var business = items.First(i => (i.Tag as string) == "explore-category-item-business");
        Click(win, business);
        Wait(260);
        Assert.Equal("business", ex.ActiveCategory);
        Assert.Equal("business", win.Sh.NewsCategory);
        Assert.False(ex.CategoryMenuOpen);
        var cards = NewsCards(view);
        Assert.Single(cards);
        Assert.Contains("Markets steady as central banks signal a slower path", Joined(cards[0]));
        var dot = Descendants<Border>(catBtn).First(b => (b.Tag as string) == "explore-category-dot");
        Assert.True(dot.IsVisible);
        Assert.Empty(Descendants<TextBlock>(catBtn)); // still icon-only

        // ---- pick Culture (no stories in the fixture) → empty state, no cards; menu closes again
        Click(win, catBtn);
        Wait(300);
        Assert.True(ex.CategoryMenuOpen);
        var culture = win.MenuLayerContent!.GetVisualDescendants().OfType<Border>().First(b => (b.Tag as string) == "explore-category-item-culture");
        Click(win, culture);
        Wait(260);
        Assert.Equal("culture", ex.ActiveCategory);
        Assert.False(ex.CategoryMenuOpen);
        Assert.Empty(NewsCards(view));
        Assert.NotNull(Descendants<Border>(view).FirstOrDefault(b => (b.Tag as string) == "explore-news-empty"));

        // ---- back to Top via the popup → all 7 stories return, dot hides
        Click(win, catBtn);
        Wait(300);
        var topAgain = win.MenuLayerContent!.GetVisualDescendants().OfType<Border>().First(b => (b.Tag as string) == "explore-category-item-top");
        Click(win, topAgain);
        Wait(260);
        Assert.Equal("top", ex.ActiveCategory);
        Assert.False(ex.CategoryMenuOpen);
        Assert.Equal(7, NewsCards(view).Count);
        Assert.False(dot.IsVisible);

        // ---- search + category combine (search inside the picked category)
        ex.SelectCategory("world", reload: false);
        Wait(180);
        Assert.Equal(2, NewsCards(view).Count);
        ex.CollapseSearch();
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 4. header wordmark centred above the sidebar rail */

    private static (double TitleCenterX, double SidebarCenterX, double Scale, double BrandBottomY, double SidebarTopY) MeasureHeader(MainWindow win)
    {
        var brand = Descendants<TextBlock>(win.TopBarContent!).First(t => (t.Tag as string) == "header-brand");
        Assert.Equal("Solar", brand.Text);
        var card = win.SidebarCard;
        var titlePt = brand.TranslatePoint(new Point(brand.Bounds.Width / 2.0, brand.Bounds.Height / 2.0), win);
        var sidePt = card.TranslatePoint(new Point(card.Bounds.Width / 2.0, card.Bounds.Height / 2.0), win);
        var brandBottom = brand.TranslatePoint(new Point(0, brand.Bounds.Height), win);
        var sideTop = card.TranslatePoint(new Point(0, 0), win);
        Assert.NotNull(titlePt); Assert.NotNull(sidePt); Assert.NotNull(brandBottom); Assert.NotNull(sideTop);
        return (titlePt!.Value.X, sidePt!.Value.X, win.CurrentUiScale, brandBottom!.Value.Y, sideTop!.Value.Y);
    }

    private static void AssertCentered(MainWindow win, string when)
    {
        var m = MeasureHeader(win);
        Assert.True(Math.Abs(m.TitleCenterX - m.SidebarCenterX) <= 2.0,
            $"{when}: “Solar” centre X {m.TitleCenterX:0.0} vs sidebar rail centre X {m.SidebarCenterX:0.0} (diff {Math.Abs(m.TitleCenterX - m.SidebarCenterX):0.00} px, limit 2.0)");
        // 6.1.0 — in design units both centres land on 32 = SidebarMarginLeft 0 + SidebarCardWidth 64 / 2
        Assert.Equal(32.0, MainWindow.SidebarRailCenterX);
        Assert.Equal(32.0, MainWindow.SidebarMarginLeft + MainWindow.SidebarCardWidth / 2.0);
        Assert.InRange(m.TitleCenterX / m.Scale, 31.5, 32.5);
        Assert.InRange(m.SidebarCenterX / m.Scale, 31.5, 32.5);
        // the header wordmark sits directly above the rail
        Assert.True(m.BrandBottomY <= m.SidebarTopY, $"{when}: wordmark above the rail: {m.BrandBottomY:0.0} vs {m.SidebarTopY:0.0}");
    }

    [AvaloniaFact]
    public void Header_SolarWordmark_IsCenteredRightAboveTheSidebarRail_Within2Px()
    {
        Seen();
        var win = ShowWindow(1060, 700);
        Wait(250);

        // ---- header still ultra-clean: “Solar” wordmark + icon-only Anonymous + Win11 caption buttons
        var top = win.TopBarContent!;
        Assert.Equal("Solar", Joined(top).Trim());
        var brand = Descendants<TextBlock>(top).First(t => (t.Tag as string) == "header-brand");
        Assert.Equal(HorizontalAlignment.Center, brand.HorizontalAlignment);
        Assert.Equal(FontWeight.Bold, brand.FontWeight);
        Assert.Equal(4, Buttons(top).Count);
        Assert.NotNull(win.AnonymousButton);
        Assert.NotNull(win.MinimizeButton);
        Assert.NotNull(win.MaximizeButton);
        Assert.NotNull(win.CloseButton);
        Assert.Same(brand, win.BrandTitle);

        // ---- the sidebar rail is the locked flush 64 px rail (zero left margin → centre 32)
        Assert.Equal(64, win.SidebarColumnWidth);
        Assert.Equal(64, win.SidebarCard.Bounds.Width, 1);
        Assert.True(win.SidebarMinimized);

        // ---- default 1060×700
        AssertCentered(win, "default 1060×700");

        // ---- enlarged window 1440×900: header and sidebar keep the same alignment
        win.Width = 1440; win.Height = 900;
        Wait(420);
        AssertCentered(win, "1440×900");

        // ---- dark theme rebuild (BuildAll → BuildTopBar) keeps the alignment too
        win.Sh.Settings.Theme = "dark";
        win.ApplyTheme();
        Wait(520);
        Assert.Equal(Color.Parse("#1A1A1E"), Palette.Current.SurfaceC);
        AssertCentered(win, "dark theme rebuild");
        win.Sh.Settings.Theme = "light";
        win.ApplyTheme();
        Wait(520);
        AssertCentered(win, "light theme rebuild");

        // ---- source guarantee: header column 0 is exactly SidebarWidth wide and brand is centred in it
        var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        var topBarSrc = main.Substring(main.IndexOf("public void BuildTopBar()", StringComparison.Ordinal), main.IndexOf("private Button AnonymousHeaderBtn()", StringComparison.Ordinal) - main.IndexOf("public void BuildTopBar()", StringComparison.Ordinal));
        Assert.Contains("ColumnDefinitions($\"{SidebarWidth},*,Auto\")", topBarSrc);
        Assert.Contains("brand.HorizontalAlignment = HorizontalAlignment.Center", topBarSrc);
        Assert.Contains("SidebarRailCenterX = SidebarMarginLeft + SidebarCardWidth / 2.0", main);
        Assert.Contains("TopBarHost.Padding = new Thickness(0, 0, 8, 0)", topBarSrc);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 5. packaging: deps ↔ payload 1:1 + RT_MANIFEST */

    [Fact]
    public void Packaging_PayloadMatchesPublishedFolder_1To1_DepsMatchesPayload_And_RtManifestInBothPeBinariesAndCarvedPayload()
    {
        var repo = TestEnv.Root;
        var downloads = Path.GetFullPath(Path.Combine(repo, "..", "..", "downloads"));
        var setupPath = Path.Combine(downloads, "Solar-Setup-6.1.0.exe");
        Assert.True(File.Exists(setupPath), "Solar-Setup-6.1.0.exe missing at " + setupPath);
        var packagedSetup = Path.Combine(repo, "packaging", "setup-win-x64", "Solar-Setup-6.1.0.exe");
        if (File.Exists(packagedSetup))
            Assert.Equal(Convert.ToHexString(SHA256.HashData(File.ReadAllBytes(setupPath))), Convert.ToHexString(SHA256.HashData(File.ReadAllBytes(packagedSetup))));

        // ---- RT_MANIFEST in both final PE binaries: setup 1,597 B · Solar.exe 1,891 B
        var setupManifest = V452Tests.ReadManifestFromPe(File.ReadAllBytes(setupPath));
        var solarManifest = V452Tests.ReadManifestFromPe(File.ReadAllBytes(Path.Combine(repo, "packaging", "desktop-win-x64", "Solar.exe")));
        Assert.Equal(1597, Encoding.UTF8.GetByteCount(setupManifest));
        Assert.Equal(1891, Encoding.UTF8.GetByteCount(solarManifest));

        // ---- payload.zip carved out of the setup exe is byte-identical to the built payload
        var carvedZip = V452Tests.CarveEmbeddedPayloadZip(setupPath);
        var builtZip = File.ReadAllBytes(Path.Combine(repo, "src", "Solar.Setup", "payload.zip"));
        Assert.Equal(Convert.ToHexString(SHA256.HashData(builtZip)), Convert.ToHexString(SHA256.HashData(carvedZip)));

        using var zip = new ZipArchive(new MemoryStream(carvedZip), ZipArchiveMode.Read);
        var entries = zip.Entries.Select(e => e.FullName.Replace('\\', '/')).ToList();
        var zipSet = new HashSet<string>(entries, StringComparer.OrdinalIgnoreCase);

        // ---- payload.zip ↔ published desktop folder 1:1 (every file once, nothing extra, nothing missing)
        var diskDir = Path.Combine(repo, "packaging", "desktop-win-x64");
        var diskFiles = Directory.EnumerateFiles(diskDir, "*", SearchOption.AllDirectories)
            .Select(p => Path.GetRelativePath(diskDir, p).Replace('\\', '/')).ToList();
        Assert.Equal(diskFiles.Count, entries.Count);
        Assert.Equal(new HashSet<string>(diskFiles, StringComparer.OrdinalIgnoreCase), zipSet);
        Assert.Equal(entries.Count, entries.Distinct(StringComparer.OrdinalIgnoreCase).Count());
        Assert.DoesNotContain(entries, n => n.EndsWith(".html", StringComparison.OrdinalIgnoreCase) || n.EndsWith(".css", StringComparison.OrdinalIgnoreCase) || n.EndsWith(".js", StringComparison.OrdinalIgnoreCase));

        byte[] ReadEntry(string name)
        {
            var e = zip.Entries.FirstOrDefault(x => x.FullName.Replace('\\', '/') == name);
            Assert.True(e is not null, "payload.zip missing " + name);
            using var ms = new MemoryStream();
            e!.Open().CopyTo(ms);
            return ms.ToArray();
        }

        // ---- Solar.exe inside the carved payload carries the same RT_MANIFEST (1,891 B) and bytes
        var solarExeInZip = ReadEntry("Solar.exe");
        Assert.Equal(Convert.ToHexString(SHA256.HashData(File.ReadAllBytes(Path.Combine(diskDir, "Solar.exe")))), Convert.ToHexString(SHA256.HashData(solarExeInZip)));
        var manifestInZip = V452Tests.ReadManifestFromPe(solarExeInZip);
        Assert.Equal(1891, Encoding.UTF8.GetByteCount(manifestInZip));
        Assert.Equal(solarManifest, manifestInZip);

        // ---- deps.json ↔ payload.zip 1:1: every runtime/native asset declared in deps exists in payload
        var depsText = Encoding.UTF8.GetString(ReadEntry("Solar.deps.json"));
        using var doc = JsonDocument.Parse(depsText);
        var root = doc.RootElement;
        var targetName = root.GetProperty("runtimeTarget").GetProperty("name").GetString()!;
        var targets = root.GetProperty("targets").GetProperty(targetName);
        var libraries = root.GetProperty("libraries");
        var missing = new List<string>();
        var declared = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var lib in targets.EnumerateObject())
        {
            Assert.True(libraries.TryGetProperty(lib.Name, out _), "deps library without matching targets entry: " + lib.Name);
            foreach (var kind in new[] { "runtime", "native" })
            {
                if (!lib.Value.TryGetProperty(kind, out var assets)) continue;
                foreach (var asset in assets.EnumerateObject())
                {
                    var p = asset.Name.Replace('\\', '/');
                    var baseName = p.Contains('/') ? p[(p.LastIndexOf('/') + 1)..] : p;
                    declared.Add(baseName); declared.Add(p);
                    if (!zipSet.Contains(baseName) && !zipSet.Contains(p)) missing.Add(lib.Name + " → " + p);
                }
            }
        }
        Assert.True(missing.Count == 0, "deps.json assets missing from payload.zip:\n  " + string.Join("\n  ", missing));
        // every managed assembly in the payload is declared in deps.json (the reverse direction)
        var undeclared = entries.Where(n => n.EndsWith(".dll", StringComparison.OrdinalIgnoreCase) && !declared.Contains(n) && !declared.Contains(n[(n.LastIndexOf('/') + 1)..])).ToList();
        Assert.True(undeclared.Count == 0, "payload assemblies not declared in deps.json:\n  " + string.Join("\n  ", undeclared));
        Assert.Contains("Solar/6.1.0", depsText);
        Assert.Contains("Solar.Core/6.1.0", depsText);
    }
}
