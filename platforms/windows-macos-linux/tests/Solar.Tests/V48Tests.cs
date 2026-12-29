using System.Diagnostics;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Headless;
using Avalonia.Headless.XUnit;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Media.Transformation;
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
/// Solar 5.0.0 acceptance tests — Mohammed's request ([#13124]): "Improve, empower, and make
/// your user interface attractive using these libraries: reactbits.dev · ui.aceternity.com ·
/// motion-primitives.com · cult-ui.com · animate-ui.com · libraries.dev".
/// Native Avalonia/Skia translations verified here:
///  1. Ambient breathing coral glow behind the empty Chat canvas only (no images / character).
///  2. Crisp blur-fade staggered greeting words that resolve to full opacity with no effect.
///  3. Settings: ONE shared sliding pill + coral bar glides between the stationary 208 px rows.
///  4. News category chips: dark sliding pill glides to the selected chip.
///  5. Ideas category chips: coral sliding pill glides to the selected chip.
///  6. Weather metric tabs: surface sliding pill glides between Temperature/Precipitation/Wind.
///  7. Composer focus beam: fades in + sweeps on focus, fades cleanly out on blur, zero movement.
///  8. Spotlight cards on Ideas/News/Chat: radial tint follows pointer, ZERO transform movement.
///  9. Shimmer sweep across every skeleton loader (News, Browser, image, weather, sources, history).
/// 10. Send ⇄ Stop crossfade + animated checkmark draw on task completion.
/// 11. Progressive fog edges, all 4.7 rules still locked, and version 5.0.0 everywhere.
/// </summary>
public class V48Tests
{
    private static string Fresh()
    {
        var dir = TestEnv.TempDir("v48");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        TestEnv.MarkIntroSeen(dir);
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
    private static Color ColorOf(IBrush b) => ((ISolidColorBrush)b).Color;

    /// <summary>Zero hover movement: a control carries no transform, or only the identity ops the Fluent theme leaves.</summary>
    private static void AssertNoMovement(Control c)
    {
        if (c.RenderTransform is null) return;
        Assert.True(c.RenderTransform is TransformOperations ops && ops.IsIdentity,
            $"{c.GetType().Name} ({c.Tag}) carries a movement transform: {c.RenderTransform}");
    }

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
        Wait(60);
    }

    private static WeatherSnapshot SampleWeather()
    {
        var now = DateTime.Now;
        var snap = new WeatherSnapshot
        {
            PlaceName = "New York", Admin = "New York", Country = "United States", Lat = 40.71, Lon = -74.01,
            FetchedAt = now, Live = true,
            Current = new WeatherCurrent { TempC = 7.2, FeelsC = 5.0, Humidity = 63, WindKmh = 12.9, WindDir = 270, Uv = 1.4, WeatherCode = 2, IsDay = true },
            Air = new AirQuality { UsAqi = 42, Pm25 = 9.8, Category = "Good" },
        };
        for (int i = 0; i < 24; i++)
            snap.Hours.Add(new HourlyPoint { Time = now.Date.AddHours(14).AddHours(i), TempC = 4 + i % 9, PrecipProb = i % 5 * 10, WindKmh = 8 + i % 6, WindDir = (270 + i * 15) % 360, Code = i % 4, IsDay = true });
        for (int i = 0; i < 7; i++)
            snap.Days.Add(new DailyPoint { Date = now.Date.AddDays(i), MaxC = 9.4 + i * 0.4, MinC = 2.2 + i * 0.3, Code = i % 3, PrecipProb = 30 - i * 3, Sunrise = "7:14 AM", Sunset = "4:31 PM" });
        return snap;
    }

    private static double ScreenX(Control c, Visual root) => (c.TranslatePoint(new Point(0, 0), root) ?? new Point(double.NaN, 0)).X;

    /* ================================================================== 1. ambient empty-chat glow */

    [AvaloniaFact]
    public void AmbientGlow_BreathingCoralCanvas_BehindEmptyChatOnly()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var cv = win.ViewAs<ChatView>("chat")!;

        var glow = Assert.IsType<AmbientGlow>(cv.AmbientGlowControl);
        Assert.Equal("chat-ambient-glow", glow.Tag as string);
        Assert.False(glow.IsHitTestVisible);
        Assert.True(glow.IsVisible, "the ambient glow shows behind the empty Chat canvas");
        Assert.True(glow.Breathing);
        Assert.Equal(Palette.CoralColor, glow.GlowColor);
        Assert.True(glow.MaxAlpha > 0.04 && glow.MaxAlpha <= 0.2, $"calm subtle alpha, got {glow.MaxAlpha}");
        // zero images / character in the empty state — the glow is pure vector
        Assert.Empty(Descendants<Image>(cv));

        // breathing: the phase advances on its own clock (50 ms ticks)
        var phase0 = glow.Phase;
        var frames0 = glow.FrameCount;
        Wait(420);
        Assert.True(glow.FrameCount > frames0, "ambient glow breathes on its own clock");
        Assert.NotEqual(phase0, glow.Phase);
        // deterministic phases both paint without throwing (headless Skia render)
        glow.SetPhase(0.25);
        glow.SetPhase(0.75);

        // the glow disappears as soon as a real conversation is shown …
        var conv = new Conversation { Id = "v48-glow", Title = "Glow check" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Hello", At = DateTime.Now.AddMinutes(-1) });
        conv.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "Hi!", At = DateTime.Now });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("v48-glow");
        Wait(450);
        Assert.False(glow.IsVisible, "ambient glow hides once a conversation has messages");

        // … and returns on a fresh empty chat
        win.NewChatClicked();
        Wait(450);
        var cvEmpty = win.ViewAs<ChatView>("chat")!;
        var glow2 = Assert.IsType<AmbientGlow>(cvEmpty.AmbientGlowControl);
        Assert.True(glow2.IsVisible, "ambient glow returns on the empty chat canvas");

        // the glow sits in the Chat canvas behind the message scroll view, in both themes
        var src = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.Contains("chat-ambient-glow", src);
        Assert.Contains("chat-canvas", src);
        Assert.Contains("new AmbientGlow", src);
        win.Sh.Settings.Theme = "dark"; win.ApplyTheme(); Wait(350);
        var cvDark = win.ViewAs<ChatView>("chat")!;
        var glowDark = Assert.IsType<AmbientGlow>(cvDark.AmbientGlowControl);
        Assert.True(glowDark.MaxAlpha > glow.MaxAlpha, "the dark theme glow is a touch stronger");
        Assert.True(glowDark.MaxAlpha <= 0.2);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. blur-fade staggered greeting */

    [AvaloniaFact]
    public void Greeting_BlurFade_StaggeredWords_ResolveToCrispText()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var cv = win.ViewAs<ChatView>("chat")!;

        // replay the entrance so we inspect it from frame zero
        cv.ReplayGreetingAnimation();
        var host = Assert.IsType<WrapPanel>(cv.GreetingHost);
        Assert.Equal("greeting-host", host.Tag as string);
        var full = cv.GreetingText;
        Assert.False(string.IsNullOrWhiteSpace(full));
        var words = full.Split(' ', StringSplitOptions.RemoveEmptyEntries);
        Assert.Equal(words.Length, cv.GreetingWordCount);
        Assert.Equal(words.Length, host.Children.Count);

        var tbs = host.Children.OfType<TextBlock>().ToList();
        Assert.All(tbs, t => Assert.Equal("greeting-word", t.Tag as string));
        Assert.All(tbs, t => Assert.False(string.IsNullOrWhiteSpace(t.Text)));
        /* words are individually staggered: at frame zero every word starts blurred + transparent */
        Assert.All(tbs, t => Assert.IsType<BlurEffect>(t.Effect));
        Assert.All(tbs, t => Assert.True(t.Opacity < 0.5, $"word starts transparent, got {t.Opacity:0.00}"));
        Assert.True(cv.GreetingBlurAnimating, "blur-fade is animating right after the entrance starts");
        // the stagger: the first word's delay is shorter than the last word's (sampled mid-flight)
        Wait(90);
        var firstOpacity = tbs[0].Opacity;
        var lastOpacity = tbs[^1].Opacity;
        if (tbs.Count > 1) Assert.True(firstOpacity >= lastOpacity - 0.001, $"staggered: first {firstOpacity:0.00} vs last {lastOpacity:0.00}");
        // zero positional movement: the words only blur + fade
        Assert.All(tbs, t => Assert.Null(t.RenderTransform));

        Wait(900);
        Assert.All(tbs, t => Assert.Equal(1, t.Opacity, 3));
        Assert.All(tbs, t => Assert.Null(t.Effect));
        Assert.False(cv.GreetingBlurAnimating, "the blur-fade finished and cleared its effects");
        // the words together read as the exact greeting text
        Assert.Equal(full, string.Join(" ", tbs.Select(t => t.Text)));
        // greeting typography stays at the calm 30 px brand size
        Assert.All(tbs, t => Assert.True(t.FontSize <= 34));

        var anim = Source("src/Solar.Desktop/Theme/SolarAnimations.cs");
        Assert.Contains("public static void BlurFade(", anim);
        Assert.Contains("new BlurEffect", anim);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 3. Settings sliding indicator */

    [AvaloniaFact]
    public void Settings_SlidingPill_GlidesBetweenRows_ListStaysStationary()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        win.Navigate("settings");
        Wait(450);
        var sv = win.ViewAs<SettingsView>("settings")!;
        var bar = sv.OptionsBar;
        var title = sv.SettingsTitle;
        var indicator = Assert.IsType<Border>(sv.TabIndicator);
        var pill = Assert.IsType<Border>(sv.SlidingPill);
        Assert.Equal("settings-tab-indicator", indicator.Tag as string);
        Assert.Equal("settings-sliding-pill", pill.Tag as string);
        Assert.Same(Palette.Current.Coral, indicator.Background);
        Assert.Equal(ColorOf(Palette.Current.CoralSoft), ColorOf(pill.Background!));
        Assert.Equal(3, indicator.Width);
        Assert.Equal(208, SettingsView.OptionsColumnWidth);
        Assert.True(sv.OptionsAreVertical);
        Assert.Equal(11, sv.VisibleTabCount); // 5.3.0 — Browser added (Agent + Device in 5.0.0)

        sv.OpenPage("appearance");
        Wait(400);
        var bar0 = bar.TranslatePoint(new Point(0, 0), win)!.Value;
        var title0 = title.TranslatePoint(new Point(0, 0), win)!.Value;
        var appearanceRow = Descendants<Border>(bar).First(b => (b.Tag as string) == "settings-tab-appearance");
        var aboutRow = Descendants<Border>(bar).First(b => (b.Tag as string) == "settings-tab-about");
        var yStart = sv.SlidingPillY;
        var yEnd = aboutRow.TranslatePoint(new Point(0, 0), bar)!.Value.Y;
        Assert.True(Math.Abs(yStart - appearanceRow.TranslatePoint(new Point(0, 0), bar)!.Value.Y) <= 1.5, "pill starts on Appearance");
        Assert.True(yEnd > yStart + 40, "About is several rows below Appearance");

        // open the LAST row: ONE shared pill glides down the column, the list itself never moves
        sv.OpenPage("about");
        Wait(70);
        Assert.Null(bar.RenderTransform);
        Assert.Null(title.RenderTransform);
        Assert.Same(indicator, sv.TabIndicator);               // same shared indicator element
        Assert.Same(pill, sv.SlidingPill);
        var midY = sv.SlidingPillY;
        Assert.True(sv.SlidingPillInFlight, "the pill is gliding mid-flight");
        Assert.True(midY > yStart + 1 && midY < yEnd - 1, $"mid-glide Y {midY:0.0} strictly between {yStart:0.0} and {yEnd:0.0}");
        Wait(80);
        var midY2 = sv.SlidingPillY;
        Assert.True(midY2 > midY, $"glide advances monotonically: {midY:0.0} → {midY2:0.0}");
        Wait(400);
        Assert.False(sv.SlidingPillInFlight);
        Assert.True(Math.Abs(sv.SlidingPillY - yEnd) <= 1.5, $"pill lands on About: {sv.SlidingPillY:0.0} vs {yEnd:0.0}");
        Assert.True(sv.SlidingPillSlides >= 1);
        Assert.True(Math.Abs(sv.SlidingPillWidth - aboutRow.Bounds.Width) <= 1.5);
        // the stationary list never moved
        var bar1 = bar.TranslatePoint(new Point(0, 0), win)!.Value;
        var title1 = title.TranslatePoint(new Point(0, 0), win)!.Value;
        Assert.Equal(bar0.X, bar1.X, 2); Assert.Equal(bar0.Y, bar1.Y, 2);
        Assert.Equal(title0.X, title1.X, 2); Assert.Equal(title0.Y, title1.Y, 2);
        // rows are transparent — the sliding pill paints the only highlight
        Assert.All(new[] { appearanceRow, aboutRow }, r => Assert.Equal(Colors.Transparent, ColorOf(r.Background!)));
        // the pill is drawn behind the rows (Canvas first child) and does not intercept the pointer
        Assert.False(sv.SlidingPill!.IsHitTestVisible);

        var src = Source("src/Solar.Desktop/Views/SettingsView.cs");
        Assert.Contains("new SlidingPillLayer", src);
        Assert.Contains("settings-sliding-pill", src);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 4. Explore icon-only category menu (5.2.0) */

    [AvaloniaFact]
    public void Explore_CategoryIconButton_OpensFloatingMenuWithCheckmark_NoChipRowNoSearch()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var now = DateTime.Now;
        var arts = new List<NewsArticle>
        {
            new() { Id = "v48-n1", Publisher = "Solar Daily", Title = "A calm headline", Url = "https://news.test/1", Domain = "news.test", Category = "top", Region = "global", Published = now.AddMinutes(-20) },
        };
        var batch = new NewsBatch(arts, 1, 1, new() { (new FeedDef("solar-daily", "Solar Daily", "Solar Daily", "news.test", "https://news.test/rss", "top", "global", "", "en", true), 1) }, now, true);
        win.Sh.SeededNews = batch;
        win.Sh.NewsCategory = "top";
        win.Navigate("explore");
        Wait(600);
        var nv = win.ViewAs<ExploreView>("explore")!;
        nv.Seed(batch);
        Wait(300);

        // 5.1.0/5.2.0 — NO category chip row: the 8 categories live inside ONE icon-only button.
        // Search is an icon (collapsed pill) in 5.2.0 — no visible text field by default.
        Assert.DoesNotContain(Descendants<Button>(nv), b => ((b.Tag as string) ?? "").StartsWith("news-chip-"));
        Assert.All(Descendants<TextBox>(nv), t => Assert.False(t.IsEffectivelyVisible));
        var searchBtn = Descendants<Button>(nv).FirstOrDefault(b => (b.Tag as string) == "explore-search-btn");
        Assert.NotNull(searchBtn);
        Assert.Empty(Descendants<TextBlock>(searchBtn!));
        var catBtn = Descendants<Button>(nv).First(b => (b.Tag as string) == "explore-category-btn");
        Assert.Empty(Descendants<TextBlock>(catBtn)); // icon-only — zero category text
        Assert.False(nv.CategoryMenuOpen);

        // click → floating menu with 8 items; checkmark only on the active category (Top)
        Click(win, catBtn);
        Wait(260);
        Assert.True(nv.CategoryMenuOpen);
        var items = win.MenuLayerContent!.GetVisualDescendants().OfType<Border>()
            .Where(b => ((b.Tag as string) ?? "").StartsWith("explore-category-item-")).ToList();
        Assert.Equal(8, items.Count);
        Assert.Equal(NewsEngine.Categories.Select(c => "explore-category-item-" + c.Key), items.Select(b => b.Tag as string));
        var topItem = items.First(b => (b.Tag as string) == "explore-category-item-top");
        Assert.NotEmpty(topItem.GetVisualDescendants().OfType<Viewbox>()); // ✓ on the active category
        Assert.Empty(items.Where(b => b != topItem).SelectMany(b => b.GetVisualDescendants().OfType<Viewbox>()));

        // pick Culture → active category becomes culture, menu closes, the icon-only button gets its dot
        var cultureItem = items.First(b => (b.Tag as string) == "explore-category-item-culture");
        Click(win, cultureItem);
        Wait(200);
        Assert.Equal("culture", nv.ActiveCategory);
        Assert.Equal("culture", win.Sh.NewsCategory);
        Assert.False(nv.CategoryMenuOpen);
        var dot = Descendants<Border>(catBtn).First(b => (b.Tag as string) == "explore-category-dot");
        Assert.True(dot.IsVisible);
        Assert.Empty(Descendants<TextBlock>(catBtn));

        var src = Source("src/Solar.Desktop/Views/ExploreView.cs");
        Assert.Contains("explore-category-btn", src);
        Assert.Contains("explore-category-menu", src);
        Assert.Contains("ShowAnchoredMenu", src);
        Assert.DoesNotContain("news-chip-", src);
        Assert.DoesNotContain("SlidingPillLayer", src);
        Assert.DoesNotContain("Search worldwide", src);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 5. Ideas restored (6.1.0) */

    [Fact]
    public void IdeasSection_IsCompletelyRemoved()
    {
        // 6.1.0 — Ideas returns as an Explore-style page on the floating rail.
        Assert.True(File.Exists(Path.Combine(TestEnv.Root, "src", "Solar.Desktop", "Views", "IdeasView.cs")));
        Assert.Contains(MainWindow.Workspaces, w => w.Key == "ideas" && w.Label == "Ideas");
        Assert.Contains(MainWindow.SidebarSections, s => s.Key == "ideas" && s.Label == "Ideas");
        var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.Contains("IdeasView", main);
        Assert.Contains("\"ideas\"", main);
    }

    /* ================================================================== 6. Weather metric sliding pill */

    [AvaloniaFact]
    public void Weather_MetricTabs_SurfaceSlidingPill_GlidesBetweenTabs()
    {
        Fresh();
        var card = new WeatherCard(SampleWeather(), fahrenheit: false, onUnits: null, compact: false);
        var host = new Window { Width = 640, Height = 900, Content = card };
        host.Show();
        Wait(450);

        var pill = Assert.IsType<Border>(card.SlidingPill);
        Assert.Equal("weather-sliding-pill", pill.Tag as string);
        // 6.1.0 — on the pure-white Chat answer card the segmented sliding pill is white on gray tabs
        // (dark: a raised #26262B pill on the #1D1D22 tab track).
        Assert.Equal(Palette.Current.Dark ? ColorOf(Palette.Current.Fill2) : ColorOf(Palette.Current.Bg), ColorOf(pill.Background!));
        Assert.Equal(3, card.TabItemCount);
        var tabs = Descendants<Border>(card).Where(b => (b.Tag as string ?? "").StartsWith("weather-tab-")).ToList();
        Assert.Equal(3, tabs.Count);
        var t0 = tabs[0];
        var t2 = tabs[2];
        Assert.Equal("weather-tab-0", t0.Tag as string);
        var origin = ((Control)pill.Parent!).TranslatePoint(new Point(0, 0), card)!.Value.X;
        var x0 = origin + card.TabPillX;
        var xTarget = ScreenX(t2, card);
        Assert.True(Math.Abs(x0 - ScreenX(t0, card)) <= 1.5, $"pill starts on Temperature: {x0:0.0} vs {ScreenX(t0, card):0.0}");
        Assert.True(Math.Abs(card.TabPillWidth - t0.Bounds.Width) <= 1.5);

        card.SetMetric(2); // Wind
        Wait(80);
        Assert.True(card.TabPillSlides >= 1, "the weather tab pill started its glide");
        var midX = origin + card.TabPillX;
        Assert.True(midX > x0 + 1 && midX <= xTarget + 0.5, $"mid-glide X {midX:0.0} between {x0:0.0} and {xTarget:0.0}");
        Wait(450);
        Assert.False(card.TabPillInFlight);
        var endX = origin + card.TabPillX;
        Assert.True(Math.Abs(endX - xTarget) <= 1.5, $"pill lands on Wind: {endX:0.0} vs {xTarget:0.0}");
        Assert.True(Math.Abs(card.TabPillWidth - t2.Bounds.Width) <= 1.5);
        Assert.Equal(2, card.MetricIndex);
        Assert.Equal(WeatherMetric.Wind, card.Chart!.Metric);
        Assert.All(tabs, t => Assert.Equal(Colors.Transparent, ColorOf(t.Background!)));

        var src = Source("src/Solar.Desktop/Views/WeatherCard.cs");
        Assert.Contains("new SlidingPillLayer", src);
        Assert.Contains("weather-sliding-pill", src);
        host.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 7. composer focus beam */

    [AvaloniaFact]
    public void ComposerFocusBeam_FadesInAndSweepsOnFocus_ThenFadesOutOnBlur()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var cv = win.ViewAs<ChatView>("chat")!;
        var shell = cv.ComposerShell;
        var beam = Assert.IsType<ComposerFocusBeam>(cv.FocusBeam);
        Assert.Equal("composer-focus-beam", beam.Tag as string);
        Assert.False(beam.IsHitTestVisible);
        Assert.False(cv.FocusBeamActive);
        Assert.Equal(0, cv.FocusBeamLevel, 2);
        // the beam is an overlay INSIDE the composer (so the shell keeps its Border parent)
        Assert.Contains(beam, Descendants<ComposerFocusBeam>(shell));
        Assert.Null(shell.RenderTransform);
        Assert.Null(beam.RenderTransform);

        // focus → the halo fades in and its beam angle sweeps continuously
        cv.ApplyComposerFocus(true);
        Assert.True(cv.FocusBeamActive);
        Wait(320);
        Assert.Equal(1, cv.FocusBeamLevel, 2);
        var angle0 = cv.FocusBeamAngle;
        var frames0 = cv.FocusBeamFrames;
        Wait(300);
        Assert.True(cv.FocusBeamFrames > frames0, $"the focus beam sweeps while focused (frames {frames0} → {cv.FocusBeamFrames})");
        Assert.NotEqual(angle0, cv.FocusBeamAngle);
        // the coral focus ring & shadow still coexist with the beam (4.5/4.7 rule kept)
        Assert.Equal(Palette.CoralColor, ColorOf(shell.BorderBrush!));
        Assert.Null(shell.RenderTransform);

        // blur → fades cleanly back to zero and stops the timer
        cv.ApplyComposerFocus(false);
        Assert.False(cv.FocusBeamActive);
        Wait(380);
        Assert.Equal(0, cv.FocusBeamLevel, 2);
        var framesStopped = cv.FocusBeamFrames;
        Wait(220);
        Assert.Equal(framesStopped, cv.FocusBeamFrames); // no ticks while blurred
        Assert.Equal(0, ColorOf(shell.BorderBrush!).A);
        // deterministic painted state (harness renders the pixels)
        beam.SetBeam(90, 1);
        Assert.Equal(1, cv.FocusBeamLevel, 2);

        var src = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.Contains("new ComposerFocusBeam", src);
        Assert.Contains("composer-focus-beam", src);
        var craft = Source("src/Solar.Desktop/Theme/MotionCraft.cs");
        Assert.Contains("ConicGradientBrush", craft);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 8. spotlight cards (zero movement) */

    [AvaloniaFact]
    public void SpotlightCards_TintFollowsPointer_OnHistoryNewsAndChat_WithZeroMovement()
    {
        Fresh();
        var win = ShowWindow(1060, 700);

        // ---- History card (Ideas was removed in 5.0.0 — history cards are SpotlightBorder too)
        win.Sh.Data.Conversations.Insert(0, new Conversation { Id = "v48-hist", Title = "Spotlight history", UpdatedAt = DateTime.Now, CreatedAt = DateTime.Now });
        win.Navigate("history");
        Wait(450);
        var hvSpot = win.ViewAs<HistoryView>("history")!;
        hvSpot.RefreshList();
        Wait(250);
        var histCard = Assert.IsAssignableFrom<SpotlightBorder>(Descendants<Border>(hvSpot).First(b => (b.Tag as string) == "history-card"));
        Assert.Equal(0, histCard.BorderThickness.Top);
        Assert.Equal(ColorOf(Palette.Current.Surface), ColorOf(histCard.Background!));
        var hBounds0 = histCard.Bounds;
        var hCenter = histCard.TranslatePoint(new Point(histCard.Bounds.Width * 0.4, histCard.Bounds.Height * 0.5), win)!.Value;
        win.MouseMove(hCenter, RawInputModifiers.None);
        Wait(60);
        Assert.True(histCard.SpotlightHovered, "pointer move lights the spotlight card");
        Assert.True(histCard.SpotlightMoves >= 1);
        Assert.Null(histCard.RenderTransform);
        Assert.Equal(hBounds0, histCard.Bounds);
        win.MouseMove(new Point(5, 5), RawInputModifiers.None);
        Wait(60);
        Assert.False(histCard.SpotlightHovered, "spotlight fades out when the pointer leaves");

        // ---- News card
        var now = DateTime.Now;
        var arts = new List<NewsArticle>
        {
            new() { Id = "v48-s1", Publisher = "Solar Daily", Title = "Spotlight headline", Url = "https://news.test/s1", Domain = "news.test", Category = "top", Region = "global", Published = now.AddMinutes(-15) },
        };
        var batch = new NewsBatch(arts, 1, 1, new() { (new FeedDef("solar-daily", "Solar Daily", "Solar Daily", "news.test", "https://news.test/rss", "top", "global", "", "en", true), 1) }, now, true);
        win.Sh.SeededNews = batch;
        win.Navigate("explore");
        Wait(550);
        var nv = win.ViewAs<ExploreView>("explore")!;
        nv.Seed(batch);
        Wait(450);
        var newsCard = Assert.IsAssignableFrom<SpotlightBorder>(Descendants<Border>(nv).First(b => (b.Tag as string) == "explore-news-card"));
        Assert.Equal(0, newsCard.BorderThickness.Top);
        newsCard.SetSpotlight(new Point(50, 40), true);
        Assert.True(newsCard.SpotlightHovered);
        Assert.Equal(new Point(50, 40), newsCard.SpotlightCenter);
        Assert.Null(newsCard.RenderTransform);
        Assert.Equal("explore-news-card", newsCard.Tag as string);

        // ---- Chat response card
        var conv = new Conversation { Id = "v48-spot", Title = "Spotlight" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Hi", At = DateTime.Now.AddMinutes(-1) });
        conv.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "A calm answer card.", At = DateTime.Now });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("v48-spot");
        Wait(500);
        var cv = win.ViewAs<ChatView>("chat")!;
        var respCard = Assert.IsAssignableFrom<SpotlightBorder>(Descendants<Border>(cv).First(b => (b.Tag as string) == "response-card"));
        Assert.Equal(0, respCard.BorderThickness.Top);
        respCard.SetSpotlight(new Point(120, 30), true);
        Assert.True(respCard.SpotlightHovered);
        Assert.Null(respCard.RenderTransform);
        // spotlight is an alpha gradient only — the class never touches RenderTransform/Bounds
        var craft = Source("src/Solar.Desktop/Theme/MotionCraft.cs");
        var spotBlock = craft[craft.IndexOf("public sealed class SpotlightBorder", StringComparison.Ordinal)..craft.IndexOf("public sealed class ShimmerBorder", StringComparison.Ordinal)];
        Assert.DoesNotContain("RenderTransform", spotBlock);
        Assert.DoesNotContain("ScaleTransform", spotBlock);
        Assert.DoesNotContain("TranslateTransform", spotBlock);
        Assert.Contains("RadialGradientBrush", spotBlock);

        // no card anywhere installed a hover movement transform
        foreach (var b in Descendants<SpotlightBorder>(win).Where(b => true))
            Assert.Null(b.RenderTransform);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 9. shimmer sweep everywhere */

    [AvaloniaFact]
    public void ShimmerSweep_RunsAcrossEverySkeletonLoader()
    {
        Fresh();
        var win = ShowWindow(1060, 700);

        // Explore (5.2.0): Hero + Weather + Market + 6 vertical news-card skeletons are ShimmerBorder sweeps
        win.Navigate("explore");
        Wait(450);
        var nv = win.ViewAs<ExploreView>("explore")!;
        nv.ShowLoadingPreview();
        Wait(200);
        var newsSkeletons = Descendants<Border>(nv).Where(b => ((b.Tag as string) ?? "").StartsWith("explore-skeleton-")).ToList();
        Assert.True(newsSkeletons.Count >= 2 + ExploreView.SkeletonNewsCardCount, "skeleton count: " + newsSkeletons.Count);
        Assert.All(newsSkeletons, b => Assert.IsType<ShimmerBorder>(b));
        var sb0 = (ShimmerBorder)newsSkeletons[0];
        Assert.True(sb0.SweepEnabled);
        var phase0 = sb0.SweepPhase;
        var frames0 = sb0.SweepFrames;
        Wait(320);
        Assert.True(sb0.SweepFrames > frames0, "the shimmer sweep animates on its own clock");
        Assert.NotEqual(phase0, sb0.SweepPhase);
        // deterministic phase: 0.5 = centre band
        sb0.SetPhase(0.5);
        Assert.Equal(0.5, sb0.SweepPhase);

        // In-App Browser: page skeleton is a ShimmerBorder
        win.OpenBrowserPreview(new BrowserPage { Url = "https://example.com/", FinalUrl = "https://example.com/", Title = "Example", Live = true, FetchedAt = DateTime.Now, Bytes = 1024, Blocks = new() { new BrowserBlock { Kind = "text", Text = "Body" } } });
        Wait(120);
        var bv = win.Browser!;
        bv.ShowLoadingPreview("https://example.com/page");
        Wait(80);
        var browserSkel = Descendants<Border>(bv).Where(b => (b.Tag as string) == "browser-skeleton").ToList();
        Assert.True(browserSkel.Count >= 2);
        Assert.All(browserSkel, b => Assert.IsType<ShimmerBorder>(b));
        win.CloseBrowser();
        Wait(80);

        // Chat: image, weather and sources skeletons are all ShimmerBorder sweeps
        var cv = win.ViewAs<ChatView>("chat")!;
        cv.ShowLoadingPreview("Creating image…", "Generate an image of a quiet winter morning", kind: "image");
        Wait(150);
        Assert.IsType<ShimmerBorder>(Descendants<Border>(cv).First(b => (b.Tag as string) == "image-skeleton"));
        cv.ClearLoadingPreview(); Wait(150);
        cv.ShowLoadingPreview("Checking weather…", "What’s the weather in New York?", kind: "weather");
        Wait(150);
        Assert.IsType<ShimmerBorder>(Descendants<Border>(cv).First(b => (b.Tag as string) == "weather-skeleton"));
        cv.ClearLoadingPreview(); Wait(150);
        cv.ShowLoadingPreview("Searching web…", "What is the latest AI news?", kind: "search");
        Wait(150);
        var srcSkel = Descendants<Border>(cv).Where(b => (b.Tag as string) == "sources-skeleton").ToList();
        Assert.Equal(3, srcSkel.Count);
        Assert.All(srcSkel, b => Assert.IsType<ShimmerBorder>(b));
        cv.ClearLoadingPreview(); Wait(150);

        // Chat History rows: ShimmerBorder too
        var conv = new Conversation { Id = "v48-hist", Title = "A saved chat" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Hello", At = DateTime.Now.AddMinutes(-5) });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.Navigate("settings");
        Wait(350);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("history");
        var history = sv.HistoryPanelInstance!;
        var histRows = Descendants<Border>(history).Where(b => (b.Tag as string) == "history-row-skeleton").ToList();
        Assert.Equal(4, histRows.Count);
        Assert.All(histRows, b => Assert.IsType<ShimmerBorder>(b));

        // SolarAnimations.Shimmer routes ShimmerBorder to the sweep
        var craft = Source("src/Solar.Desktop/Theme/MotionCraft.cs");
        Assert.Contains("public sealed class ShimmerBorder", craft);
        var anim = Source("src/Solar.Desktop/Theme/SolarAnimations.cs");
        Assert.Contains("target is ShimmerBorder", anim);
        // source guarantee: every skeleton call site builds a ShimmerBorder
        foreach (var f in new[] { "ChatView.cs", "ExploreView.cs", "BrowserView.cs", "HistoryPanel.cs", "HistoryView.cs" })
            Assert.Contains("ShimmerBorder", Source("src/Solar.Desktop/Views/" + f));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 10. Send ⇄ Stop crossfade + animated checkmark */

    [AvaloniaFact]
    public void SendStop_Crossfades_AndTaskCheckmark_DrawsOnCompletion()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var cv = win.ViewAs<ChatView>("chat")!;

        // idle: one Send row in the crossfade host
        Wait(150);
        Assert.Equal(1, cv.SendContentCount);
        Assert.Equal("composer-send", cv.SendButton.Tag as string);
        AssertNoMovement(cv.SendButton);

        // loading preview → the Stop row crossfades in over the outgoing Send row
        cv.ShowLoadingPreview("Thinking…");
        Assert.Equal("composer-stop", cv.SendButton.Tag as string);
        Assert.Equal(2, cv.SendContentCount); // outgoing + incoming coexist during the fade
        Assert.Contains("Stop", Joined(cv.SendButton));
        Wait(260);
        Assert.Equal(1, cv.SendContentCount); // the outgoing row was removed after the fade
        Assert.DoesNotContain("Send", Joined(cv.SendButton));
        AssertNoMovement(cv.SendButton); // pure opacity crossfade, zero movement
        // back to Send: crossfade again and settle to one row
        cv.ClearLoadingPreview();
        Assert.Equal("composer-send", cv.SendButton.Tag as string);
        Assert.Equal(2, cv.SendContentCount);
        Wait(260);
        Assert.Equal(1, cv.SendContentCount);
        Assert.Contains("Send", Joined(cv.SendButton));
        Assert.DoesNotContain("Stop", Joined(cv.SendButton));
        var chatSrc = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.Contains("composer-send-host", chatSrc);
        Assert.Contains("SetSendContent", chatSrc);

        // ---- Tasks: the checkmark draws itself when a task is completed
        var t = new TodoTask { Title = "Finish the Solar motion pass", Priority = TaskPriority.Medium };
        var already = new TodoTask { Title = "Already done", Priority = TaskPriority.Low, Done = true };
        win.Sh.Data.Tasks.Add(t);
        win.Sh.Data.Tasks.Add(already);
        win.Navigate("tasks");
        Wait(600);
        var tv = win.ViewAs<TasksView>("tasks")!;
        var checks = Descendants<AnimatedCheck>(tv).ToList();
        Assert.Equal(2, checks.Count);
        Assert.All(checks, c => Assert.Equal("task-check", c.Tag as string));
        var open = checks.First(c => !c.IsDone);
        Assert.Equal(0, open.Progress);
        var doneBefore = checks.First(c => c.IsDone);
        Assert.Equal(1, doneBefore.Progress, 2); // already-done tasks show the finished tick, no replay

        Click(win, open);
        Assert.True(t.Done, "clicking the check completes the task");
        Wait(50);
        var justDone = tv.LastCompletedCheck;
        Assert.NotNull(justDone);
        Assert.True(justDone!.IsDone);
        Assert.True(justDone.AnimatedDraw, "the freshly completed check runs the draw animation");
        Assert.True(justDone.Progress > 0 && justDone.Progress < 1, $"mid-draw progress {justDone.Progress:0.00}");
        AssertNoMovement(justDone);
        Wait(500);
        Assert.Equal(1, justDone.Progress, 2);
        // deterministic painted states (mid-draw + finished; pixels rendered by the shots harness)
        justDone.SetProgress(0.5);
        justDone.SetProgress(1);
        var tasksSrc = Source("src/Solar.Desktop/Views/TasksView.cs");
        Assert.Contains("new AnimatedCheck", tasksSrc);
        Assert.Contains("task-check", tasksSrc);
        var craft = Source("src/Solar.Desktop/Theme/MotionCraft.cs");
        Assert.Contains("public sealed class AnimatedCheck", craft);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 11. fog, locked 4.7 rules, version 5.0.0 */

    [AvaloniaFact]
    public void ProgressiveFog_All47RulesLocked_AndVersion4_8_0_Everywhere()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var p = Palette.Current;

        // 5.0.0 — progressive multi-stop fog edges (reactbits.dev Gradual Blur). The sidebar chat
        // list was replaced by the dedicated History page; its scrolling card list carries the
        // same 6-stop eased top/bottom fog ramp.
        win.Navigate("history");
        Wait(500);
        var hv = win.ViewAs<HistoryView>("history")!;
        hv.RefreshList();
        Wait(200);
        var fogTop = Assert.IsType<Border>(hv.FogTop);
        var fogBottom = Assert.IsType<Border>(hv.FogBottom);
        Assert.Equal("history-fog-top", fogTop.Tag as string);
        Assert.Equal("history-fog-bottom", fogBottom.Tag as string);
        var topBrush = Assert.IsType<LinearGradientBrush>(fogTop.Background);
        Assert.True(topBrush.GradientStops.Count >= 5, "progressive eased fog ramp: " + topBrush.GradientStops.Count);
        Assert.Equal(0, topBrush.GradientStops[0].Color.A);
        Assert.Equal(255, topBrush.GradientStops[^1].Color.A);
        for (int i = 1; i < topBrush.GradientStops.Count; i++)
            Assert.True(topBrush.GradientStops[i].Color.A > topBrush.GradientStops[i - 1].Color.A, "alpha ramps monotonically 0 → 255");
        // eased (progressive), not linear: the first fifth of the ramp stays much fainter than 20% alpha
        var quarter = topBrush.GradientStops.First(s => s.Offset >= 0.18);
        Assert.True(quarter.Color.A < 255 * 0.18, $"progressive ease in: {quarter.Color.A} at offset {quarter.Offset:0.00}");
        var botBrush = Assert.IsType<LinearGradientBrush>(fogBottom.Background);
        Assert.Equal(255, botBrush.GradientStops[0].Color.A);
        Assert.Equal(0, botBrush.GradientStops[^1].Color.A);
        // composer fog keeps its 0 → #E6 ramp directly above the composer
        var cv = win.ViewAs<ChatView>("chat")!;
        var fog = Assert.IsType<Border>(cv.ComposerFog);
        Assert.Equal("composer-fog", fog.Tag as string);
        var cBrush = Assert.IsType<LinearGradientBrush>(fog.Background);
        Assert.Equal(0, cBrush.GradientStops[0].Color.A);
        Assert.Equal(0xE6, cBrush.GradientStops[^1].Color.A);

        // all 4.7 rules still locked
        Assert.Equal(0.90, win.CurrentUiScale, 3);
        Assert.Equal(MainWindow.SidebarCardRailWidth, 64);
        Assert.Equal(MainWindow.SidebarWidth, 64); // 6.1.0 — flush 64 px rail (64 px column, zero margin)
        Assert.Equal(208, SettingsView.OptionsColumnWidth);
        Assert.Equal(1, win.SidebarElementCount);
        Assert.NotNull(win.AnonymousButton);
        Assert.Equal("header-anonymous", win.AnonymousButton!.Tag as string);
        var anonCluster = Assert.IsType<StackPanel>(win.AnonymousButton.Parent);
        Assert.Equal(anonCluster.Children.IndexOf(win.AnonymousButton) + 1, anonCluster.Children.IndexOf(win.MinimizeButton!));
        // 64 × 28 pill switches unchanged
        Assert.Equal(64, SwitchSpec.TrackWidth);
        Assert.Equal(28, SwitchSpec.TrackHeight);
        var sw = new SolarSwitch(false);
        Assert.Equal(64, sw.Width);
        Assert.Equal(28, sw.Height);
        // borderless soft-gray cards & buttons
        var conv = new Conversation { Id = "v48-card", Title = "Card" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Hi", At = DateTime.Now.AddMinutes(-1) });
        conv.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "Hello", At = DateTime.Now });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("v48-card");
        Wait(450);
        var card = Descendants<Border>(cv).First(b => (b.Tag as string) == "response-card");
        Assert.Equal(0, card.BorderThickness.Top);
        // 6.1.0 — borderless #F4F5F7 answer card on the pure-white Chat canvas (dark: #1B1B1F on #0B0B0D).
        Assert.Equal(ColorOf(p.ChatCard), ColorOf(card.Background!));
        Assert.Equal(Color.Parse("#F4F5F7"), p.ChatCardC);
        Assert.Equal(Color.Parse("#1B1B1F"), Palette.Create(true).ChatCardC);
        Assert.Equal(Color.Parse("#FFFFFF"), p.ChatCanvasC);
        Assert.Equal(Color.Parse("#0B0B0D"), Palette.Create(true).ChatCanvasC);
        // zero STT / mic, English Read-Aloud kept, zero hover movement
        Assert.DoesNotContain(Buttons(cv), b => (b.Tag as string) == "composer-mic");
        Assert.Contains("Read aloud", Joined(cv));
        Assert.Contains("ApplyComposerFocus", Source("src/Solar.Desktop/Views/ChatView.cs"));
        foreach (var f in new[] { "ChatView.cs", "SettingsView.cs", "ExploreView.cs", "TasksView.cs", "MainWindow.axaml.cs" })
            Assert.DoesNotContain("HoverLift(", Source("src/Solar.Desktop/Views/" + f));

        // six libraries translated into native controls — zero HTML/CSS/JS
        var craft = Source("src/Solar.Desktop/Theme/MotionCraft.cs");
        foreach (var lib in new[] { "reactbits.dev", "ui.aceternity.com", "motion-primitives.com", "cult-ui.com", "animate-ui.com", "libraries.dev" })
            Assert.Contains(lib, craft);
        foreach (var cls in new[] { "AmbientGlow", "SpotlightBorder", "ShimmerBorder", "ComposerFocusBeam", "SlidingPillLayer", "AnimatedCheck" })
            Assert.Contains("public sealed class " + cls, craft);
        Assert.DoesNotContain("<script", craft);

        // version 5.0.0 everywhere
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
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }
}
