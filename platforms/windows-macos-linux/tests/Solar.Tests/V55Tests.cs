using System.Diagnostics;
using System.IO.Compression;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Avalonia;
using Avalonia.Controls;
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
using Solar.Setup.Views;
using Xunit;

namespace Solar.Tests;

/// <summary>
/// Solar 6.1.0 acceptance tests — Mohammed's 2026-12-28 request ([#13591]):
///   “Use these libraries to extend and improve your user interface.”
/// Verified here:
///  1. AmbientSurface (mesh + deterministic dot grain) — subtle, theme-aware, non-hit-test, mounted
///     behind the empty Chat canvas, Welcome, launch splash and Setup backdrop.
///  2. PageEnterController / SpringEaseOut — spring-eased (monotonic, no overshoot) page-enter on
///     MainWindow.Navigate (soft opacity + 10 px settle), static once settled, zero hover movement.
///  3. MotionCraft.CardReveal — staggered, capped reveal used by Explore news row, History cards, Tasks.
///  4. LaunchLogoOverlay upgrades — breathing halo + specular sheen sweep, 5.4.0 timeline invariants kept.
///  5. Button.cta shear sheen template + primary CTA classes (Welcome, Setup Install Solar / Launch Solar,
///     BrowserWindow retry, Explore retries).
///  6. Ui.Tabular (tnum) applied to Weather, Market, Tasks donut, History caption, Settings counters.
///  7. Settings → About Solar minimal brand footer strip.
///  8. News scrim + publisher pill, History chips, Markdown code header pill + Copy→Copied morph,
///     tinted blockquote rule, polished approval card.
///  9. Packaging: deps ↔ payload 1:1, RT_MANIFEST 1,597 / 1,891 B in both PE binaries and carved
///     payload, version 6.1.0 everywhere.
/// </summary>
public class V55Tests
{
    private static string Seen()
    {
        var dir = TestEnv.TempDir("v55seen");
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

    private static MainWindow ShowWindow(double width = 1060, double height = 700)
    {
        var win = new MainWindow { Width = width, Height = height };
        win.Show();
        Wait(450);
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
        Wait(160);
    }

    private static List<NewsArticle> SampleArticles(DateTime now)
    {
        static NewsArticle A(string id, string pub, string title, string url, string domain, string cat, DateTime at) => new()
        {
            Id = id, Publisher = pub, Title = title, Summary = "", Url = url, Domain = domain, Category = cat, Region = "global",
            Published = at, ImageUrl = null, FeedId = pub.ToLowerInvariant(),
        };
        return new List<NewsArticle>
        {
            A("a1", "BBC", "Global talks end with a new climate finance framework", "https://www.bbc.com/news/a1", "bbc.com", "top", now.AddHours(-1)),
            A("a2", "Reuters", "Markets steady as central banks signal a slower path", "https://www.reuters.com/markets/a2", "reuters.com", "business", now.AddHours(-2)),
            A("a3", "The Verge", "Chipmakers unveil on-device AI for laptops", "https://www.theverge.com/ai/a3", "theverge.com", "technology", now.AddHours(-3)),
            A("a4", "NHK", "New rail link cuts regional travel times in half", "https://www3.nhk.or.jp/story/a4", "www3.nhk.or.jp", "world", now.AddHours(-4)),
        };
    }

    private static NewsBatch SampleBatch(DateTime now)
    {
        var articles = SampleArticles(now);
        var reporting = articles.GroupBy(a => a.Publisher).Select(g => (new FeedDef(g.Key.ToLower(), g.Key, g.Key, g.First().Domain ?? "", g.First().Url, "top", "global", "", "en", true), g.Count())).ToList();
        return new NewsBatch(articles, 12, 7, reporting, now, true);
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

    private static WeatherSnapshot SampleWeather(DateTime now) => new()
    {
        PlaceName = "New York", Admin = "New York", Country = "United States", FetchedAt = now, Live = true, Source = "Open-Meteo",
        Current = new WeatherCurrent { TempC = 7.2, FeelsC = 5.0, Humidity = 63, WindKmh = 12.9, WindDir = 270, Uv = 1.4, WeatherCode = 2, IsDay = true },
        Air = new AirQuality { UsAqi = 42, Pm25 = 9.8, Category = "Good" },
    };

    /* ================================================================== 1. Atmospheric surfaces */

    [AvaloniaFact]
    public void AmbientSurface_IsSubtleThemeAware_Deterministic_AndNonInteractive()
    {
        // low, tasteful peak alphas (never visual noise)
        Assert.InRange(AmbientSurface.LightMeshOpacity, 0.03, 0.06);
        Assert.InRange(AmbientSurface.DarkMeshOpacity, 0.06, 0.09);
        Assert.InRange(AmbientSurface.LightGrainOpacity, 0.03, 0.06);
        Assert.InRange(AmbientSurface.DarkGrainOpacity, 0.05, 0.09);
        Assert.Equal(26.0, AmbientSurface.DefaultDotSpacing);
        Assert.Equal(0.85, AmbientSurface.DefaultDotRadius);

        // deterministic dot lattice (no RNG: same answer every call, sane density)
        int dots = AmbientSurface.GrainDotCount(856, 600);
        Assert.Equal(dots, AmbientSurface.GrainDotCount(856, 600));
        Assert.InRange(dots, 200, 1200);
        var g1 = AmbientSurface.GrainGeometry(300, 200, 26, 0.85);
        var g2 = AmbientSurface.GrainGeometry(300, 200, 26, 0.85);
        Assert.NotNull(g1);
        Assert.Same(g1, g2); // cached per size/spacing

        // the control itself: non-hit-test, clipped, never Focusable
        var s = new AmbientSurface();
        Assert.Equal("ambient-surface", s.Tag as string);
        Assert.False(s.IsHitTestVisible);
        Assert.True(s.ClipToBounds);
        Assert.False(s.Focusable);

        // theme-aware by default (follows Palette), pinnable for Setup
        Palette.Set(false);
        s.UsePaletteTheme = true;
        Assert.False(s.EffectiveDark);
        Palette.Set(true);
        Assert.True(s.EffectiveDark);
        var pinned = new AmbientSurface { UsePaletteTheme = false, DarkMode = false };
        Assert.False(pinned.EffectiveDark);
        Palette.Set(false);
        Assert.True(Source("src/Solar.Desktop/Theme/AmbientSurface.cs").Contains("class AmbientSurface"));
        Assert.Contains("AmbientSurface", Source("src/Solar.Setup/Solar.Setup.csproj"));
    }

    [AvaloniaFact]
    public void AmbientSurface_MountedBehindEmptyChat_Welcome_LaunchSplash_AndSetup()
    {
        Seen();
        var win = ShowWindow();

        // ---- 1. empty Chat canvas: visible on the greeting, hidden once there are messages
        var cv = win.ViewAs<ChatView>("chat")!;
        var surf = Assert.IsType<AmbientSurface>(cv.AmbientSurfaceControl);
        Assert.Equal("chat-ambient-surface", surf.Tag as string);
        Assert.True(surf.IsEffectivelyVisible, "ambient surface behind the empty Chat canvas");
        Assert.False(surf.IsHitTestVisible);
        Assert.True(surf.RenderCount >= 1, "the surface paints");
        // it sits beneath the breathing glow in the chat canvas
        var canvas = Descendants<Grid>(cv).First(g => (g.Tag as string) == "chat-canvas");
        int surfIdx = canvas.Children.IndexOf(surf);
        int glowIdx = canvas.Children.IndexOf((Control)cv.AmbientGlowControl!);
        Assert.True(surfIdx >= 0 && glowIdx > surfIdx, $"surface ({surfIdx}) paints beneath the glow ({glowIdx})");

        win.Sh.Data.Conversations.Add(new Conversation
        {
            Id = "v55-chat", Title = "V55 chat", UpdatedAt = DateTime.Now,
            Messages = { new ChatMessage { Role = ChatRole.User, Content = "hello", At = DateTime.Now } },
        });
        win.OpenConversation("v55-chat");
        Wait(300);
        Assert.False(surf.IsVisible, "the ambient surface is reserved for the empty state");
        win.NewChatClicked();
        Wait(350);
        var cvNew = win.ViewAs<ChatView>("chat")!;
        Assert.True(((AmbientSurface)cvNew.AmbientSurfaceControl!).IsVisible, "surface returns on the empty chat canvas");

        // ---- 2. Welcome screen
        win.ShowWelcome(firstLaunch: false);
        Wait(350);
        var welcome = win.Welcome!;
        Assert.NotNull(welcome.AmbientBackdrop);
        Assert.Equal("welcome-ambient-surface", welcome.AmbientBackdrop.Tag as string);
        Assert.Same(welcome.AmbientBackdrop, welcome.Children[0]);
        Assert.False(welcome.AmbientBackdrop.IsHitTestVisible);
        win.DismissWelcome("close");
        Wait(400);

        // ---- 3. launch splash paints the ambient backdrop
        win.ShowLaunchLogoFrame(0.50);
        Wait(120);
        var logo = win.LaunchLogo!;
        Assert.True(logo.AmbientEnabled);
        Assert.True(logo.AmbientIntensity > 0);
        Assert.Contains("AmbientSurface.Paint", Source("src/Solar.Desktop/Views/LaunchLogoOverlay.cs"));
        win.DismissLaunchLogo();
        Wait(120);

        // ---- 4. Setup backdrop (pinned Light even while Dark palette is active)
        Palette.Set(true);
        var setup = new SetupWindow { AutoStartMusic = false };
        setup.Show();
        Wait(150);
        Assert.Equal("setup-ambient-surface", setup.AmbientBackdrop.Tag as string);
        Assert.False(setup.AmbientBackdrop.UsePaletteTheme);
        Assert.False(setup.AmbientBackdrop.EffectiveDark);
        Assert.False(setup.AmbientBackdrop.IsHitTestVisible);
        setup.Close();
        Palette.Set(false);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. Page-enter spring transition */

    [Fact]
    public void SpringEaseOut_IsMonotonic_NeverOvershoots_AndReachesOne()
    {
        Assert.Equal(0, MotionCraft.SpringEaseOut(0));
        Assert.Equal(1, MotionCraft.SpringEaseOut(1));
        double prev = 0;
        for (double t = 0.02; t <= 1.0001; t += 0.02)
        {
            double v = MotionCraft.SpringEaseOut(t);
            Assert.True(v >= prev - 1e-12, $"monotonic at {t:0.00}: {prev:0.0000} → {v:0.0000}");
            Assert.InRange(v, 0.0, 1.0); // critically damped: zero overshoot, zero jitter
            prev = v;
        }
        Assert.True(MotionCraft.SpringEaseOut(0.5) > 0.5, "fast settle: half-way through the curve is already past half");
    }

    [AvaloniaFact]
    public void PageEnter_OnNavigate_IsSpringEased_SettlesStatic_WithZeroHoverMovement()
    {
        Seen();
        var win = ShowWindow();
        int before = win.PageTransitions.PlayCount;

        win.Navigate("tasks");
        var view = win.CurrentView!;
        Assert.True(win.PageTransitions.PlayCount > before, "Navigate plays the page-enter transition");
        Assert.Equal("tasks", win.PageTransitions.LastKey);
        Assert.Same(view, win.PageTransitions.Target);
        Assert.True(win.PageTransitions.InFlight);
        Assert.True(view.Opacity < 0.05, $"starts soft: opacity {view.Opacity}");
        var tt = Assert.IsType<TranslateTransform>(view.RenderTransform);
        Assert.InRange(tt.Y, 1, MotionCraft.PageEnterOffsetY + 0.01); // subtle vertical settle, never a jump
        Assert.Equal(MotionCraft.PageEnterDurationMs, win.PageTransitions.DurationMs);

        // mid-flight: opacity rises, offset shrinks, never overshoots
        Wait(140);
        double midOpacity = view.Opacity;
        Assert.True(midOpacity > 0.2 && midOpacity < 1.0, $"mid-flight opacity {midOpacity:0.00}");
        if (view.RenderTransform is TranslateTransform midTt) Assert.InRange(midTt.Y, 0, MotionCraft.PageEnterOffsetY);

        // settled: fully static page, transform cleared
        Wait(520);
        Assert.False(win.PageTransitions.InFlight);
        Assert.Equal(1.0, view.Opacity, 2);
        Assert.Null(view.RenderTransform);
        Assert.Equal(0, win.PageTransitions.LastOffsetY);

        var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.Contains("_pageTransitions.Play(view, ws)", main);
        Assert.Contains("public PageEnterController PageTransitions", main);
        Assert.DoesNotContain("SolarAnimations.FadeIn(view, 160)", main); // 4.6 fade replaced by the 5.5 spring page-enter

        // zero hover movement preserved: HoverLift stays a no-op
        var anim = Source("src/Solar.Desktop/Theme/SolarAnimations.cs");
        int idx = anim.IndexOf("public static void HoverLift", StringComparison.Ordinal);
        Assert.True(idx >= 0);
        Assert.Contains("intentionally empty", anim.Substring(idx, 260));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 3. Staggered card reveal */

    [Fact]
    public void RevealDelay_IsStaggered_AndCapped()
    {
        Assert.Equal(0, MotionCraft.RevealDelay(0));
        Assert.Equal(24, MotionCraft.RevealDelay(1));
        Assert.Equal(96, MotionCraft.RevealDelay(4));
        Assert.Equal(MotionCraft.CardRevealMaxDelayMs, MotionCraft.RevealDelay(50));
        Assert.Equal(0, MotionCraft.RevealDelay(-3));
        Assert.True(MotionCraft.CardRevealStepMs > 0 && MotionCraft.CardRevealMaxDelayMs <= 240);
    }

    [AvaloniaFact]
    public void StaggeredCardReveal_PlaysOnExploreNewsRow_HistoryCards_AndTasksRows()
    {
        Seen();
        var now = new DateTime(2026, 12, 28, 12, 0, 0);
        var win = ShowWindow();
        win.Sh.SeededNews = SampleBatch(now);
        win.Sh.SeededWeather = SampleWeather(now);
        win.Sh.SeededMarkets = SampleMarkets(now);
        win.Sh.NewsCategory = "top";

        int before = MotionCraft.RevealCount;
        win.Navigate("explore");
        Wait(800);
        var ex = win.ViewAs<ExploreView>("explore")!;
        var cards = Descendants<Border>(ex).Where(b => (b.Tag as string) == "explore-news-card").ToList();
        Assert.Equal(4, cards.Count);
        Assert.True(MotionCraft.RevealCount >= before + 4, "Explore news cards use MotionCraft.CardReveal");
        Assert.All(cards, c => Assert.Equal(1.0, c.Opacity, 2)); // settled by now
        Assert.All(cards, c => Assert.Null(c.RenderTransform));

        // Tasks rows: staggered reveal + settled static cards
        for (int i = 0; i < 4; i++)
            win.Sh.Data.Tasks.Add(new TodoTask { Title = "V55 task " + i, Priority = (TaskPriority)(i % 3) });
        int beforeTasks = MotionCraft.RevealCount;
        win.Navigate("tasks");
        Wait(800);
        var tv = win.ViewAs<TasksView>("tasks")!;
        Assert.True(MotionCraft.RevealCount >= beforeTasks + 4, "Tasks rows use MotionCraft.CardReveal");

        // History cards: staggered reveal
        win.Sh.Data.Conversations.Add(new Conversation { Id = "v55-h1", Title = "V55 history", UpdatedAt = now, CreatedAt = now });
        int beforeHistory = MotionCraft.RevealCount;
        win.Navigate("history");
        Wait(700);
        var hv = win.ViewAs<HistoryView>("history")!;
        hv.RefreshList();
        Wait(600);
        Assert.True(MotionCraft.RevealCount >= beforeHistory + 1, "History cards use MotionCraft.CardReveal");

        Assert.Contains("MotionCraft.CardReveal", Source("src/Solar.Desktop/Views/ExploreView.cs"));
        Assert.Contains("MotionCraft.CardReveal", Source("src/Solar.Desktop/Views/HistoryView.cs"));
        Assert.Contains("MotionCraft.CardReveal", Source("src/Solar.Desktop/Views/TasksView.cs"));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 4. Launch splash upgrades */

    [AvaloniaFact]
    public void LaunchLogoOverlay_UpgradedBreathingHalo_AndSpecularSheen_KeepTimelineInvariants()
    {
        var overlay = new LaunchLogoOverlay { AmbientEnabled = true };
        // 5.4.0 timeline invariants preserved
        overlay.SetAnimationProgress(0.05);
        double sweep05 = overlay.RingSweep, glow05 = overlay.GlowProgress, emb05 = overlay.EmblemReveal;
        overlay.SetAnimationProgress(0.50);
        Assert.True(overlay.RingSweep >= sweep05);
        Assert.True(overlay.GlowProgress >= glow05);
        Assert.True(overlay.EmblemReveal >= emb05);
        // 6.1.0: specular sheen sweeps across the emblem glass during t = 0.34..0.72
        double sheenBefore = overlay.SheenX;
        Assert.True(overlay.SheenProgress > 0);
        Assert.True(overlay.SheenOpacity > 0);
        overlay.SetAnimationProgress(0.62);
        Assert.True(overlay.SheenX > sheenBefore, "specular sheen travels left → right");
        overlay.SetAnimationProgress(0.78);
        Assert.Equal(1.0, overlay.EmblemScale, 2);
        Assert.Equal(1.0, overlay.WordmarkReveal, 2);
        Assert.True(overlay.HaloBreathPhase > 0.3);
        Assert.InRange(overlay.HaloBreath, 0, 1);
        Assert.True(overlay.HaloRadius > LaunchLogoOverlay.RingRadius);
        Assert.True(overlay.HaloOpacity >= 0);
        overlay.SetAnimationProgress(0.95);
        Assert.True(overlay.OverlayOpacity < 1 && overlay.OverlayOpacity > 0);
        // paint deterministically in both themes through a headless window
        var win = new Window { Width = 600, Height = 420, Content = overlay };
        win.Show();
        Wait(80);
        Palette.Set(true);
        overlay.SetAnimationProgress(0.55);
        win.InvalidateVisual();
        Wait(60);
        Palette.Set(false);
        win.Close();
        Assert.Equal(1400, LaunchLogoOverlay.DefaultDurationMs);
        var src = Source("src/Solar.Desktop/Views/LaunchLogoOverlay.cs");
        Assert.Contains("HaloBreath", src);
        Assert.Contains("SheenProgress", src);
        Assert.Contains("AmbientSurface.Paint", src);
    }

    /* ================================================================== 5. CTA sheen + labels */

    [AvaloniaFact]
    public void CtaSheen_OnPrimaryButtons_AndSetupLabels()
    {
        // both App.axaml files carry the Button.cta template with the inner top-highlight sheen
        foreach (var file in new[] { "src/Solar.Desktop/App.axaml", "src/Solar.Setup/App.axaml" })
        {
            var ax = Source(file);
            Assert.Contains("Button.cta", ax);
            Assert.Contains("Name=\"sheen\"", ax);
            Assert.Contains("#3DFFFFFF", ax);
            Assert.Contains("#00FFFFFF", ax);
        }

        // a primary Ui.Btn automatically carries the cta class; secondary buttons do not
        var primary = Ui.Btn("Go", () => { }, primary: true);
        Assert.Contains("cta", primary.Classes);
        Assert.Contains("solar", primary.Classes);
        var secondary = Ui.Btn("Cancel", () => { });
        Assert.DoesNotContain("cta", secondary.Classes);

        // Welcome “Get started” + Setup “Install Solar” / “Launch Solar”
        Seen();
        var win = ShowWindow();
        win.ShowWelcome(firstLaunch: false);
        Wait(300);
        var welcome = win.Welcome!;
        Assert.Contains("cta", welcome.PrimaryButton.Classes);
        win.DismissWelcome("close");
        Wait(300);
        win.Close();

        var setup = new SetupWindow { AutoStartMusic = false };
        setup.Show();
        Wait(150);
        setup.ShowStep(SetupStep.Options);
        Wait(200);
        var installBtn = Buttons(setup).FirstOrDefault(b => Joined(b).Contains("Install Solar"));
        Assert.NotNull(installBtn);
        Assert.Contains("cta", installBtn!.Classes);
        setup.ShowStep(SetupStep.Done);
        Wait(200);
        var launchBtn = Buttons(setup).FirstOrDefault(b => Joined(b).Contains("Launch Solar"));
        Assert.NotNull(launchBtn);
        Assert.Contains("cta", launchBtn!.Classes);
        setup.Close();
        Dispatcher.UIThread.RunJobs();

        // BrowserWindow retry + Explore empty-state CTAs are primary (cta)
        Assert.Contains("Ui.Btn(\"Try again\", () => _ = LoadAsync(url, false), primary: true", Source("src/Solar.Desktop/Views/BrowserView.cs"));
        Assert.Contains("\"explore-news-empty-refresh\"", Source("src/Solar.Desktop/Views/ExploreView.cs"));
        Assert.Contains("primary: true, icon: \"i-refresh\"", Source("src/Solar.Desktop/Views/ExploreView.cs"));
    }

    /* ================================================================== 6. Tabular numerals */

    [AvaloniaFact]
    public void TabularNums_AppliedAcrossMetricsAndCounters()
    {
        var probe = Ui.T("1,234.56%", 12, Brushes.Black);
        Assert.False(Ui.IsTabular(probe));
        Ui.Tabular(probe);
        Assert.True(Ui.IsTabular(probe));
        Assert.Contains(probe.FontFeatures!, f => string.Equals(f.Tag, "tnum", StringComparison.OrdinalIgnoreCase));

        Seen();
        var now = new DateTime(2026, 12, 28, 12, 0, 0);
        var win = ShowWindow();
        win.Sh.SeededNews = SampleBatch(now);
        win.Sh.SeededWeather = SampleWeather(now);
        win.Sh.SeededMarkets = SampleMarkets(now);
        win.Sh.NewsCategory = "top";
        win.Navigate("explore");
        Wait(800);
        var ex = win.ViewAs<ExploreView>("explore")!;

        // Stock market: prices + percent badges
        var prices = Descendants<TextBlock>(ex).Where(t => (t.Tag as string) == "market-price").ToList();
        Assert.NotEmpty(prices);
        Assert.All(prices, p => Assert.True(Ui.IsTabular(p), "market price uses tabular numerals"));
        var changes = Descendants<Border>(ex).Where(b => (b.Tag as string) == "market-change").ToList();
        Assert.NotEmpty(changes);
        Assert.All(changes, c => Assert.True(Ui.IsTabular((TextBlock)c.Child!), "market change badge uses tabular numerals"));

        // Weather metrics: big temperature, hi/lo line, tiles
        var weatherCard = ex.WeatherCardInstance!;
        var weatherTexts = Descendants<TextBlock>(weatherCard).ToList();
        Assert.True(weatherTexts.Count(t => Ui.IsTabular(t)) >= 8, "Weather metrics use tabular numerals");
        foreach (var tile in Descendants<Border>(weatherCard).Where(b => (b.Tag as string) == "weather-tile"))
            Assert.True(Ui.IsTabular(Descendants<TextBlock>(tile).Last()), "weather tile value uses tabular numerals");

        // Tasks completion donut percent
        for (int i = 0; i < 3; i++) win.Sh.Data.Tasks.Add(new TodoTask { Title = "Tab " + i });
        win.Navigate("tasks");
        Wait(700);
        var tv = win.ViewAs<TasksView>("tasks")!;
        Assert.True(Descendants<TextBlock>(tv).Any(t => t.Text != null && t.Text.EndsWith("%") && Ui.IsTabular(t)), "Tasks completion % uses tabular numerals");

        // History count caption
        win.Navigate("history");
        Wait(600);
        var hv = win.ViewAs<HistoryView>("history")!;
        hv.RefreshList();
        Wait(400);
        var histCaption = Descendants<TextBlock>(hv).First(t => (t.Tag as string) == "history-count-label");
        Assert.True(Ui.IsTabular(histCaption));

        // Settings counters (browser log count)
        win.Navigate("settings");
        Wait(500);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("browser");
        Wait(500);
        var logCount = Descendants<TextBlock>(sv).FirstOrDefault(t => (t.Tag as string) == "browser-log-count");
        Assert.NotNull(logCount);
        Assert.True(Ui.IsTabular(logCount!));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 7. About brand footer */

    [AvaloniaFact]
    public void AboutSolar_HasMinimalBrandFooterStrip()
    {
        Seen();
        var win = ShowWindow();
        win.Navigate("settings");
        Wait(500);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("about");
        Wait(500);
        var strip = Descendants<TextBlock>(sv).FirstOrDefault(t => (t.Tag as string) == "about-brand-strip");
        Assert.NotNull(strip);
        Assert.Equal("Solar · Ranfeld R&D Group · Manhattan, New York", strip!.Text);
        Assert.Equal(11.5, strip.FontSize);
        Assert.Equal(HorizontalAlignment.Center, strip.HorizontalAlignment);
        Assert.NotNull(Descendants<Border>(sv).FirstOrDefault(b => (b.Tag as string) == "about-brand-rule"));
        Assert.Contains("Solar 6.1.0", Joined(sv));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 8. Cards/markdown/approval craft */

    [AvaloniaFact]
    public void NewsScrimPill_HistoryChips_MarkdownCodeMorph_Quote_AndApprovalCard_Polished()
    {
        Seen();
        var now = new DateTime(2026, 12, 28, 12, 0, 0);
        var win = ShowWindow();
        win.Sh.SeededNews = SampleBatch(now);
        win.Sh.SeededWeather = SampleWeather(now);
        win.Sh.SeededMarkets = SampleMarkets(now);
        win.Sh.NewsCategory = "top";
        win.Navigate("explore");
        Wait(800);
        var ex = win.ViewAs<ExploreView>("explore")!;

        // ---- Explore news card: bottom gradient scrim + publisher pill inside the 220×278 image
        var cards = Descendants<Border>(ex).Where(b => (b.Tag as string) == "explore-news-card").ToList();
        Assert.Equal(4, cards.Count);
        var card0 = cards[0];
        var scrim = Descendants<Border>(card0).FirstOrDefault(b => (b.Tag as string) == "explore-news-scrim");
        Assert.NotNull(scrim);
        Assert.False(scrim!.IsHitTestVisible);
        var scrimBrush = Assert.IsType<LinearGradientBrush>(scrim.Background);
        Assert.Equal(0, scrimBrush.GradientStops[0].Color.A);
        Assert.True(scrimBrush.GradientStops[^1].Color.A >= 170, "scrim darkens toward the bottom for readability");
        var pill = Descendants<Border>(card0).FirstOrDefault(b => (b.Tag as string) == "explore-news-publisher-pill");
        Assert.NotNull(pill);
        Assert.Contains("BBC", Joined(pill!));
        var imgHost = Descendants<Border>(card0).First(b => (b.Tag as string) == "explore-news-image");
        Assert.Contains(pill!, Descendants<Border>(imgHost)); // the pill rides ON the image
        Assert.Equal(125, imgHost.Bounds.Height, 1);
        var headline = Descendants<TextBlock>(card0).First(t => (t.Tag as string) == "explore-news-headline");
        Assert.Equal(17.5, headline.LineHeight, 2);
        Assert.Equal(3, headline.MaxLines);

        // live status pill: pulse dot on the Market live chip (opacity breath only)
        var liveChip = Descendants<Border>(ex).FirstOrDefault(b => (b.Tag as string) == "explore-market-live-chip");
        var live = Assert.IsType<LiveStatusPill>(liveChip);
        Assert.IsType<PulseDot>(live.Pulse);
        live.SetPhase(0.0); double b0 = live.Pulse.Breath; double o0 = live.Pulse.DotOpacity;
        live.SetPhase(0.5); double b1 = live.Pulse.Breath; double o1 = live.Pulse.DotOpacity;
        Assert.True(b1 > b0 && o1 > o0, "pulse breathes opacity");
        Assert.InRange(live.Pulse.DotOpacity, 0.55, 1.0);
        Assert.InRange(live.Pulse.HaloOpacity, 0.0, 0.27);
        var weatherChip = Descendants<Border>(ex).FirstOrDefault(b => (b.Tag as string) == "explore-weather-live-chip");
        Assert.IsType<LiveStatusPill>(weatherChip);

        // sparkline: tighter 1.5 px stroke + 3-stop gradient fade + halo end dot
        var spark = Descendants<SparklineChart>(ex).First();
        Assert.Equal(1.5, spark.StrokeWidth);
        Assert.Contains("0.58", Source("src/Solar.Desktop/Views/NativeCharts.cs"));

        // ---- History chips
        win.Sh.Data.Conversations.Add(new Conversation
        {
            Id = "v55-h", Title = "V55 history", UpdatedAt = now.AddMinutes(-20), CreatedAt = now.AddMinutes(-30),
            Messages = { new ChatMessage { Role = ChatRole.User, Content = "a", At = now.AddMinutes(-20) }, new ChatMessage { Role = ChatRole.Assistant, Content = "b", At = now.AddMinutes(-19) } },
        });
        win.Navigate("history");
        Wait(700);
        var hv = win.ViewAs<HistoryView>("history")!;
        hv.RefreshList();
        Wait(500);
        var hCard = Descendants<Border>(hv).First(b => (b.Tag as string) == "history-card");
        var countChip = Descendants<Border>(hCard).FirstOrDefault(b => (b.Tag as string) == "history-card-count-chip");
        var timeChip = Descendants<Border>(hCard).FirstOrDefault(b => (b.Tag as string) == "history-card-time-chip");
        Assert.NotNull(countChip); Assert.NotNull(timeChip);
        Assert.Contains("2 messages", Joined(countChip!));
        Assert.Contains("updated", Joined(timeChip!));
        Assert.NotNull(Descendants<Button>(hCard).FirstOrDefault(b => (b.Tag as string) == "chat-row-menu")); // aligned ⋯ menu

        // ---- Markdown: code header pill + quote tint + Copy→Copied morph
        var mdWin = new Window { Width = 640, Height = 520, Content = new MarkdownView("```javascript\nconst solar = 'ready';\n```\n\n> A quoted line from the source.", 13.5) };
        mdWin.Show();
        Wait(150);
        var langPill = Descendants<Border>(mdWin).FirstOrDefault(b => (b.Tag as string) == "code-lang-pill");
        Assert.NotNull(langPill);
        Assert.Contains("JAVASCRIPT", Joined(langPill!));
        Assert.NotNull(Descendants<Border>(mdWin).FirstOrDefault(b => (b.Tag as string) == "code-head-rule"));
        var quote = Descendants<Border>(mdWin).FirstOrDefault(b => (b.Tag as string) == "md-quote");
        Assert.NotNull(quote);
        Assert.NotEqual(Brushes.Transparent, quote!.Background);
        // the quoted line lives in a SelectableTextBlock's inline runs
        var quoteRuns = Descendants<SelectableTextBlock>(quote).SelectMany(s => s.Inlines!.OfType<Avalonia.Controls.Documents.Run>()).ToList();
        Assert.Contains("A quoted line from the source.", string.Join("", quoteRuns.Select(r => r.Text)));
        var copyBtn = Buttons(mdWin).First(b => (b.Tag as string) == "code-copy-btn");
        Click(mdWin, copyBtn);
        Wait(220);
        Assert.Equal("code-copy-copied", copyBtn.Tag as string);
        Assert.Contains("Copied", Joined(copyBtn));
        var mdSrc = Source("src/Solar.Desktop/Views/MarkdownView.cs");
        Assert.Contains("DispatcherTimer.RunOnce", mdSrc);
        Assert.Contains("TimeSpan.FromMilliseconds(1500)", mdSrc); // morphs back to Copy
        mdWin.Close();

        // ---- approval card polish: coral surface, left accent rule, PERMISSION REQUIRED eyebrow
        win.NewChatClicked();
        Wait(350);
        var chat = win.ViewAs<ChatView>("chat")!;
        var conv = new Conversation { Id = "v55-approval", Title = "Agent tools", CreatedAt = DateTime.Now, UpdatedAt = DateTime.Now };
        var msg = new ChatMessage
        {
            Role = ChatRole.Assistant, At = DateTime.Now, Content = "",
            Agent = new AgentCard
            {
                Kind = "approval", Status = "pending", ToolKey = AgentEngine.ToolBrowserOpen, Action = "browser.open",
                Title = "Open a link", Detail = "Open https://example.com in Solar Browser", Payload = "",
            },
        };
        conv.Messages.Add(msg);
        win.Sh.Data.Conversations.Insert(0, conv);
        win.Sh.Data.ActiveChatId = conv.Id;
        chat.ReloadConversation();
        Wait(350);
        var approval = Descendants<Border>(chat).FirstOrDefault(b => (b.Tag as string) == "agent-approval-card");
        Assert.NotNull(approval);
        Assert.NotNull(Descendants<TextBlock>(approval!).FirstOrDefault(t => (t.Tag as string) == "agent-approval-eyebrow"));
        Assert.Contains("PERMISSION REQUIRED", Joined(approval!));
        Assert.Contains("Allow once", Joined(approval!));
        Assert.Contains("Deny", Joined(approval!));
        Assert.NotNull(Buttons(approval!).FirstOrDefault(b => (b.Tag as string) == "agent-card-approve" && b.Classes.Contains("cta")));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 9. Packaging + version */

    [Fact]
    public void Packaging_PayloadMatchesPublishedFolder_1To1_DepsMatchesPayload_And_RtManifestInBothPeBinariesAndCarvedPayload_And_Version_5_5_0()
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

        // ---- payload.zip ↔ published desktop folder 1:1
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

        // ---- Solar.exe inside the carved payload carries the same RT_MANIFEST (1,891 B)
        var solarExeInZip = ReadEntry("Solar.exe");
        Assert.Equal(Convert.ToHexString(SHA256.HashData(File.ReadAllBytes(Path.Combine(diskDir, "Solar.exe")))), Convert.ToHexString(SHA256.HashData(solarExeInZip)));
        var manifestInZip = V452Tests.ReadManifestFromPe(solarExeInZip);
        Assert.Equal(1891, Encoding.UTF8.GetByteCount(manifestInZip));
        Assert.Equal(solarManifest, manifestInZip);

        // ---- deps.json ↔ payload.zip 1:1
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
        var undeclared = entries.Where(n => n.EndsWith(".dll", StringComparison.OrdinalIgnoreCase) && !declared.Contains(n) && !declared.Contains(n[(n.LastIndexOf('/') + 1)..])).ToList();
        Assert.True(undeclared.Count == 0, "payload assemblies not declared in deps.json:\n  " + string.Join("\n  ", undeclared));
        Assert.Contains("Solar/6.1.0", depsText);
        Assert.Contains("Solar.Core/6.1.0", depsText);

        // ---- version 6.1.0 everywhere
        Assert.Equal("6.1.0", AppInfo.Version);
        Assert.Equal("6.1.0.0", AppInfo.VersionQuad);
        Assert.Equal("Solar-Setup-6.1.0.exe", AppInfo.SetupName);
        Assert.Contains("<Version>6.1.0</Version>", Source("src/Solar.Desktop/Solar.Desktop.csproj"));
        Assert.Contains("<FileVersion>6.1.0.0</FileVersion>", Source("src/Solar.Desktop/Solar.Desktop.csproj"));
        Assert.Contains("<Version>6.1.0</Version>", Source("src/Solar.Core/Solar.Core.csproj"));
        Assert.Contains("<Version>6.1.0.0</Version>", Source("src/Solar.Setup/Solar.Setup.csproj"));
        Assert.Contains("<AssemblyName>Solar-Setup-6.1.0</AssemblyName>", Source("src/Solar.Setup/Solar.Setup.csproj"));
        Assert.Contains("Solar-Setup-6.1.0", Source("src/Solar.Setup/Ui.cs"));
        Assert.Contains("6.1.0", Source("NOTES.md"));
        Assert.Contains("5.5.0", Source("design-refs-5.5.0.md"));
    }
}
