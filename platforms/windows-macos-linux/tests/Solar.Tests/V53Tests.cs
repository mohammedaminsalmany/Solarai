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
using Xunit;
using ShapePath = Avalonia.Controls.Shapes.Path;

namespace Solar.Tests;

/// <summary>
/// Solar 6.1.0 acceptance tests — Mohammed's 2026-12-28 requests ([#13460]):
///   “Add fog effect to all page headers  The browser window should be from Windows 11 and have
///    the ability to adjust its size and still be dependent on the solar app.  The browser control
///    system should also be added and its settings should be available in the settings.”
/// Verified here:
///  1. Every page header (Chat · Explore · Tasks · History · Settings) carries a non-hit-testable
///     vertical fog gradient (header-fog-*) that fades in as content scrolls underneath — crisp in
///     Light (#FFFFFF) and Dark (#0C0C0E).
///  2. The dedicated Windows 11 BrowserWindow is OWNED by MainWindow (Show(this)), resizable
///     (6.1.0: CanResize, MinWidth 680, MinHeight 480, default 1120×740), DWM rounded corners + dark-mode
///     sync + drop shadow, authentic Fluent caption buttons, Snap Layouts hook, remembers bounds,
///     reuses one window, and closes cleanly with MainWindow.
///  3. BrowserControlService enforces Strict HTTPS, safe browsing, blocklist/allowlist, the master
///     switch and Allow | Ask | Off permissions, executes the real capabilities and logs every
///     Allowed / Asked / Denied / Blocked decision; Ask shows an Allow once / Deny card in Chat.
///  4. Settings → Browser renders all five cards (master switches, security + Clear data inline
///     feedback, four Allow|Ask|Off permission pills, domain manager, activity log) in Light + Dark.
///  5. Packaging: deps.json ↔ payload.zip 1:1 and RT_MANIFEST (1,597 B / 1,891 B) in both PE
///     binaries and the payload carved out of Solar-Setup-6.1.0.exe.
/// </summary>
public class V53Tests
{
    private static string Seen()
    {
        var dir = TestEnv.TempDir("v53seen");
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
    private static Color ColorOf(IBrush b) => Assert.IsAssignableFrom<ISolidColorBrush>(b).Color;

    private static void Wait(int ms)
    {
        var sw = Stopwatch.StartNew();
        do { Dispatcher.UIThread.RunJobs(); Thread.Sleep(8); } while (sw.ElapsedMilliseconds < ms);
        Dispatcher.UIThread.RunJobs();
    }

    private static bool WaitUntil(Func<bool> cond, int timeoutMs = 6000)
    {
        var sw = Stopwatch.StartNew();
        while (sw.ElapsedMilliseconds < timeoutMs)
        {
            Dispatcher.UIThread.RunJobs();
            if (cond()) return true;
            Thread.Sleep(25);
        }
        Dispatcher.UIThread.RunJobs();
        return cond();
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
        Wait(120);
    }

    private static void ClickVisible(Window win, Visual target)
    {
        if (target is Control c)
        {
            try { c.BringIntoView(); } catch (Exception) { }
            Wait(260);
        }
        Click(win, target);
    }

    private static Border FogOf(Visual view, string tag)
    {
        var fog = Descendants<Border>(view).FirstOrDefault(b => (b.Tag as string) == tag);
        Assert.True(fog is not null, $"missing fog {tag}");
        return fog!;
    }

    private static void AssertHeaderFog(Border fog, string tag, Color expectedBg)
    {
        Assert.Equal(tag, fog.Tag as string);
        Assert.False(fog.IsHitTestVisible, $"{tag} must not block hit testing");
        Assert.True(fog.Height >= 20, $"{tag} height {fog.Height}");
        Assert.Equal(VerticalAlignment.Top, fog.VerticalAlignment);
        var brush = Assert.IsType<LinearGradientBrush>(fog.Background);
        Assert.True(brush.GradientStops.Count >= 5, $"{tag}: progressive eased ramp ({brush.GradientStops.Count} stops)");
        Assert.Equal(255, brush.GradientStops[0].Color.A); // solid at the header edge
        Assert.Equal(0, brush.GradientStops[^1].Color.A);  // transparent below
        for (int i = 1; i < brush.GradientStops.Count; i++)
            Assert.True(brush.GradientStops[i].Color.A < brush.GradientStops[i - 1].Color.A, $"{tag}: alpha ramps down monotonically");
        Assert.Equal(expectedBg, Color.FromArgb(255, brush.GradientStops[0].Color.R, brush.GradientStops[0].Color.G, brush.GradientStops[0].Color.B));
    }

    /* ================================================================== 1. header fog on every page */

    [AvaloniaFact]
    public void HeaderFog_OnEveryPage_IsNonHitTestableGradient_SolidAtHeader_AndFadesInOnScroll_LightAndDark()
    {
        Seen();
        var now = new DateTime(2026, 12, 28, 12, 0, 0);
        var win = ShowWindow(1060, 700);

        // plenty of content so Tasks / History / Chat actually scroll
        for (int i = 0; i < 16; i++)
            win.Sh.Data.Tasks.Add(new TodoTask { Title = $"Task number {i + 1} for the header fog test", Priority = TaskPriority.Medium, CreatedAt = now.AddMinutes(-i) });
        for (int i = 0; i < 12; i++)
            win.Sh.Data.Conversations.Add(new Conversation { Id = "fog-chat-" + i, Title = $"Saved chat {i + 1}", UpdatedAt = now.AddMinutes(-i) });
        var longConv = new Conversation { Id = "fog-long", Title = "Long chat", UpdatedAt = now };
        longConv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Tell me a long story.", At = now.AddMinutes(-1) });
        longConv.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = string.Join("\n\n", Enumerable.Range(1, 24).Select(n => $"Paragraph {n}: this is a long answer that scrolls under the Chat header.")), At = now });
        win.Sh.Data.Conversations.Insert(0, longConv);
        win.Sh.Save();

        var lightBg = Color.Parse("#FFFFFF");
        var darkBg = Color.Parse("#0C0C0E");

        // ---------- Chat
        win.OpenConversation("fog-long");
        Wait(450);
        var cv = win.ViewAs<ChatView>("chat")!;
        var chatFog = FogOf(win.CurrentView!, "header-fog-chat");
        // 6.1.0 — the Chat canvas is pure white (#FFFFFF), so the Chat header fog matches it.
        AssertHeaderFog(chatFog, "header-fog-chat", Color.Parse("#FFFFFF"));
        // a conversation opens scrolled to the bottom → the fog is fully visible under the header
        Assert.True(chatFog.Opacity > 0.9, "chat fog fades in when messages scroll under the header: " + chatFog.Opacity);
        cv.ScrollMessagesTo(0);
        Wait(250);
        Assert.Equal(0, chatFog.Opacity, 2);
        cv.ScrollMessagesTo(240);
        Wait(250);
        Assert.True(chatFog.Opacity > 0.9, "chat fog fades in when messages scroll under the header: " + chatFog.Opacity);
        Assert.True(chatFog.TranslatePoint(new Point(0, 0), win)!.Value.Y < cv.ComposerShell.TranslatePoint(new Point(0, 0), win)!.Value.Y, "chat fog sits under the header, above the composer");

        // ---------- Explore (seeded)
        var article = new NewsArticle { Id = "f1", Publisher = "BBC", Title = "Header fog story", Url = "https://www.bbc.com/news/fog", Domain = "bbc.com", Category = "top", Region = "global", Published = now.AddHours(-1) };
        win.Sh.SeededNews = new NewsBatch(new List<NewsArticle> { article }, 1, 1, new() { (new FeedDef("bbc", "BBC", "BBC", "bbc.com", "https://bbc.com/rss", "top", "global", "", "en", true), 1) }, now, true);
        win.Sh.SeededWeather = new WeatherSnapshot
        {
            PlaceName = "New York", FetchedAt = now, Live = true,
            Current = new WeatherCurrent { TempC = 6, FeelsC = 4, Humidity = 60, WindKmh = 10, WeatherCode = 2, IsDay = true },
            Days = Enumerable.Range(0, 7).Select(i => new DailyPoint { Date = now.Date.AddDays(i), MaxC = 9, MinC = 2, Code = 1 }).ToList(),
            Hours = Enumerable.Range(0, 24).Select(i => new HourlyPoint { Time = now.Date.AddHours(i), TempC = 5, Code = 1 }).ToList(),
        };
        win.Sh.SeededMarkets = new MarketSnapshot { Live = true, FetchedAt = now };
        foreach (var (key, sym, name) in MarketEngine.Tickers)
            win.Sh.SeededMarkets.Quotes.Add(new MarketQuote { Key = key, Symbol = sym, Name = name, Price = 101, PreviousClose = 100, Change = 1, ChangePercent = 1, Spark = new() { 100, 101 }, QuoteUrl = MarketEngine.QuotePageUrl(sym) });
        win.Navigate("explore");
        Wait(700);
        var ex = win.ViewAs<ExploreView>("explore")!;
        var exFog = FogOf(ex, "header-fog-explore");
        AssertHeaderFog(exFog, "header-fog-explore", lightBg);
        Assert.Equal(0, ex.PageScroll.Offset.Y, 0);
        Assert.Equal(0, exFog.Opacity, 2); // hidden at the top — unscrolled content stays crisp
        ex.PageScroll.Offset = new Vector(0, 260);
        Wait(280);
        Assert.True(exFog.Opacity > 0.9, "explore fog fades in while scrolling: " + exFog.Opacity);

        // ---------- Tasks
        win.Navigate("tasks");
        Wait(500);
        var tv = win.ViewAs<TasksView>("tasks")!;
        var tvFog = FogOf(tv, "header-fog-tasks");
        AssertHeaderFog(tvFog, "header-fog-tasks", lightBg);
        Assert.Equal(0, tvFog.Opacity, 2);
        tv.PageScroll.Offset = new Vector(0, 260);
        Wait(280);
        Assert.True(tvFog.Opacity > 0.9, "tasks fog fades in while scrolling: " + tvFog.Opacity);

        // ---------- History
        // 6.1.0 — the History page now shows its cards in a compact 2-column grid; add enough chats
        // so the grid still overflows and the list scrolls underneath the header fog.
        for (int i = 0; i < 16; i++)
            win.Sh.Data.Conversations.Add(new Conversation { Id = "fog-history-more-" + i, Title = $"Fog history chat {i + 1}", UpdatedAt = now.AddMinutes(-20 - i) });
        win.Navigate("history");
        Wait(650);
        var hv = win.ViewAs<HistoryView>("history")!;
        hv.RefreshList();
        Wait(350);
        var hvFog = FogOf(hv, "header-fog-history");
        AssertHeaderFog(hvFog, "header-fog-history", lightBg);
        Assert.Equal(0, hvFog.Opacity, 2);
        hv.ListScroll.Offset = new Vector(0, 180);
        Wait(280);
        Assert.True(hvFog.Opacity > 0.9, "history fog fades in while scrolling: " + hvFog.Opacity);
        // the legacy top wash is kept for compatibility but invisible (superseded by header-fog-history)
        Assert.Equal("history-fog-top", hv.FogTop.Tag as string);

        // ---------- Settings
        win.Navigate("settings");
        Wait(450);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("browser");
        Wait(520);
        var stFog = FogOf(sv, "header-fog-settings");
        AssertHeaderFog(stFog, "header-fog-settings", lightBg);
        Assert.Equal(0, stFog.Opacity, 2);
        Assert.NotNull(sv.CurrentPageScroll);
        sv.CurrentPageScroll!.Offset = new Vector(0, 240);
        Wait(280);
        Assert.True(stFog.Opacity > 0.9, "settings fog fades in while the tab body scrolls: " + stFog.Opacity);
        // fog sits under the Settings title and over the scrolling page column (not over the options list)
        var fogTop = stFog.TranslatePoint(new Point(0, 0), sv)!.Value.Y;
        var titleBottom = sv.SettingsTitle.TranslatePoint(new Point(0, sv.SettingsTitle.Bounds.Height), sv)!.Value.Y;
        Assert.True(fogTop >= titleBottom - 2 && fogTop < titleBottom + 20, $"settings fog under the title: {fogTop:0} vs title bottom {titleBottom:0}");
        Assert.Equal(1, Grid.GetColumn(stFog));
        Assert.Equal(1, Grid.GetColumn(sv.PageHost));

        // ---------- Dark: the same fogs use #0C0C0E
        win.Sh.Settings.Theme = "dark";
        win.ApplyTheme();
        Wait(520);
        win.Navigate("explore");
        Wait(700);
        var exDark = win.ViewAs<ExploreView>("explore")!;
        var exFogDark = FogOf(exDark, "header-fog-explore");
        AssertHeaderFog(exFogDark, "header-fog-explore", darkBg);
        exDark.PageScroll.Offset = new Vector(0, 260);
        Wait(280);
        Assert.True(exFogDark.Opacity > 0.9);
        win.Navigate("chat");
        Wait(450);
        AssertHeaderFog(FogOf(win.CurrentView!, "header-fog-chat"), "header-fog-chat", Color.Parse("#0B0B0D"));
        win.Navigate("tasks");
        Wait(500);
        AssertHeaderFog(FogOf(win.ViewAs<TasksView>("tasks")!, "header-fog-tasks"), "header-fog-tasks", darkBg);
        win.Navigate("history");
        Wait(600);
        AssertHeaderFog(FogOf(win.ViewAs<HistoryView>("history")!, "header-fog-history"), "header-fog-history", darkBg);
        win.Navigate("settings");
        Wait(420);
        win.ViewAs<SettingsView>("settings")!.OpenPage("browser");
        Wait(520);
        AssertHeaderFog(FogOf(win.ViewAs<SettingsView>("settings")!, "header-fog-settings"), "header-fog-settings", darkBg);

        // ---------- source guarantees: every page builds its fog with the shared Ui.HeaderFog helper
        foreach (var (file, tag) in new[]
                 {
                     ("ChatView.cs", "header-fog-chat"), ("ExploreView.cs", "header-fog-explore"), ("IdeasView.cs", "header-fog-ideas"),
                     ("TasksView.cs", "header-fog-tasks"), ("HistoryView.cs", "header-fog-history"), ("SettingsView.cs", "header-fog-settings"),
                 })
        {
            var src = Source("src/Solar.Desktop/Views/" + file);
            Assert.Contains("Ui.HeaderFog", src);
            Assert.Contains(tag, src);
            Assert.Contains("Ui.AttachHeaderFog", src);
        }
        Assert.Contains("IsHitTestVisible = false", Source("src/Solar.Desktop/Theme/Ui.cs"));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. owned Win11 BrowserWindow */

    private static List<ShapePath> VectorPaths(Visual root) => Descendants<ShapePath>(root).ToList();

    [AvaloniaFact]
    public void BrowserWindow_IsOwned_ResizableWin11Chrome_WithSnapLayouts_ControlStatusDot_RemembersBounds_AndClosesWithMain()
    {
        var dir = Seen();
        var win = ShowWindow(1060, 700);

        // ---- opens as a dedicated owned window (Show(this)) with the default size
        win.OpenBrowser("https://example.com/article");
        Wait(400);
        Assert.True(win.BrowserOpen);
        var bw = win.BrowserWindowInstance;
        Assert.NotNull(bw);
        Assert.Same(bw, win.Browser!.HostWindow);
        Assert.True(win.Browser.Standalone);
        Assert.Same(win, bw!.Owner);
        Assert.Contains("example.com", bw.Title);
        Assert.EndsWith("Solar Browser", bw.Title);
        Assert.Contains("example.com", bw.TitleText.Text ?? "");
        Assert.Equal("browser-window-title", bw.TitleText.Tag as string);

        // ---- resizable Windows 11 window geometry
        Assert.True(bw.CanResize);
        // 6.1.0 — larger browser window: MinWidth 680, MinHeight 480, default 1120×740.
        Assert.Equal(680, bw.MinWidth);
        Assert.Equal(480, bw.MinHeight);
        Assert.Equal(1120, bw.Width, 1);
        Assert.Equal(740, bw.Height, 1);
        Assert.Equal(WindowStartupLocation.CenterOwner, bw.WindowStartupLocation);
        Assert.True(bw.ExtendClientAreaToDecorationsHint);
        Assert.Equal(Avalonia.Platform.ExtendClientAreaChromeHints.NoChrome, bw.ExtendClientAreaChromeHints);
        Assert.Equal(0.90, BrowserWindow.UiScale, 3);

        // ---- authentic Windows 11 Fluent caption buttons (— □ ×)
        Assert.Equal("browser-titlebar", bw.TitleBarControl.Tag as string);
        Assert.NotNull(bw.MinimizeButton);
        Assert.NotNull(bw.MaximizeButton);
        Assert.NotNull(bw.CloseButton);
        Assert.Equal("browser-win11-min", bw.MinimizeButton!.Tag as string);
        Assert.Equal("browser-win11-max", bw.MaximizeButton!.Tag as string);
        Assert.Equal("browser-win11-close", bw.CloseButton!.Tag as string);
        Assert.Equal("Minimize", ToolTip.GetTip(bw.MinimizeButton) as string);
        Assert.Equal("Maximize", ToolTip.GetTip(bw.MaximizeButton) as string);
        Assert.Equal("Close", ToolTip.GetTip(bw.CloseButton) as string);
        Assert.Contains(VectorPaths(bw.MinimizeButton), p => (p.Tag as string) == MainWindow.Win11MinimizeGeometry);
        Assert.Contains(VectorPaths(bw.MaximizeButton), p => (p.Tag as string) == MainWindow.Win11MaximizeGeometry);
        Assert.Contains(VectorPaths(bw.CloseButton), p => (p.Tag as string) == MainWindow.Win11CloseGeometry);
        // maximize → restore glyph swaps
        bw.WindowState = WindowState.Maximized;
        Wait(200);
        Assert.Contains(VectorPaths(bw.MaximizeButton), p => (p.Tag as string) == MainWindow.Win11RestoreGeometry);
        bw.WindowState = WindowState.Normal;
        Wait(200);

        // ---- compact address bar / toolbar / SSL lock / progress / Browser Control status dot + Stop
        var bv = win.Browser!;
        Assert.NotNull(bv.UrlBar);
        Assert.Equal("https://example.com/article", bv.UrlBar.Text);
        var tags = Buttons(bv).Select(b => b.Tag as string).Where(t => t is not null).ToList();
        foreach (var expected in new[] { "k-arrow_left_linear", "browser-forward", "i-refresh", "browser-copy-link", "browser-open-external", "browser-control-stop" })
            Assert.Contains(expected, tags);
        Assert.NotNull(bv.ProgressBar);
        Assert.NotNull(bv.ControlStatusPill);
        Assert.NotNull(bv.ControlDot);
        Assert.Equal("browser-control-dot", bv.ControlDot!.Tag as string);
        Assert.False(bv.ControlStatusVisible);
        bv.SetControlled(true);
        Assert.True(bv.ControlStatusVisible);
        Assert.True(bv.IsControlled);
        bw.View.StopControl();
        Assert.False(bv.ControlStatusVisible);
        Assert.False(bv.IsControlled);

        // ---- reuses the same window instead of spawning duplicates
        win.OpenBrowser("https://example.org/next");
        Wait(300);
        Assert.Same(bw, win.BrowserWindowInstance);
        Assert.Equal("https://example.org/next", win.Browser!.CurrentUrl);

        // ---- remembers size & position when enabled (Settings → Browser, default ON)
        Assert.True(win.Sh.Settings.BrowserRememberBounds);
        bw.Width = 1234;
        bw.Height = 728;
        Wait(250);
        win.CloseBrowser();
        Wait(250);
        Assert.False(win.BrowserOpen);
        Assert.Equal(1234, win.Sh.Settings.BrowserWindowWidth, 1);
        Assert.Equal(728, win.Sh.Settings.BrowserWindowHeight, 1);
        Assert.NotNull(win.Sh.Settings.BrowserWindowX);
        Assert.NotNull(win.Sh.Settings.BrowserWindowY);
        // persisted to solar-data.json
        var savedJson = File.ReadAllText(Path.Combine(dir, "solar-data.json"));
        Assert.Contains("\"BrowserWindowWidth\": 1234", savedJson);
        Assert.Contains("\"BrowserWindowHeight\": 728", savedJson);
        Assert.Contains("\"BrowserWindowX\"", savedJson);

        // ---- pure bounds resolution: saved position → Manual startup at that exact point
        var resolved = BrowserWindow.ResolveStartupBounds(new AppSettings { BrowserRememberBounds = true, BrowserWindowWidth = 1234, BrowserWindowHeight = 728, BrowserWindowX = 140, BrowserWindowY = 96 });
        Assert.Equal(1234, resolved.Width, 1);
        Assert.Equal(728, resolved.Height, 1);
        Assert.Equal(WindowStartupLocation.Manual, resolved.Location);
        Assert.Equal(new PixelPoint(140, 96), resolved.Position);
        var fallback = BrowserWindow.ResolveStartupBounds(new AppSettings { BrowserRememberBounds = false, BrowserWindowWidth = 1234, BrowserWindowHeight = 728, BrowserWindowX = 140, BrowserWindowY = 96 });
        Assert.Equal(BrowserWindow.DefaultWindowWidth, fallback.Width);
        Assert.Equal(BrowserWindow.DefaultWindowHeight, fallback.Height);
        Assert.Equal(WindowStartupLocation.CenterOwner, fallback.Location);
        Assert.Null(fallback.Position);
        // minimums clamp tiny legacy values
        var tiny = BrowserWindow.ResolveStartupBounds(new AppSettings { BrowserRememberBounds = true, BrowserWindowWidth = 100, BrowserWindowHeight = 100 });
        Assert.Equal(BrowserWindow.DefaultWindowWidth, tiny.Width);
        Assert.Equal(BrowserWindow.DefaultWindowHeight, tiny.Height);

        // ---- reopens at the remembered size (and the saved position → Manual startup)
        win.Sh.Settings.BrowserWindowX = 140;
        win.Sh.Settings.BrowserWindowY = 96;
        win.Sh.Save();
        win.OpenBrowser("https://example.com/second");
        Wait(400);
        var bw2 = win.BrowserWindowInstance!;
        Assert.NotSame(bw, bw2);
        Assert.Equal(1234, bw2.Width, 1);
        Assert.Equal(728, bw2.Height, 1);
        Assert.Equal(WindowStartupLocation.Manual, bw2.WindowStartupLocation);
        // resizing works: width / height can be adjusted freely down to the minimums
        bw2.Width = 900;
        bw2.Height = 560;
        Wait(200);
        Assert.Equal(900, bw2.Width, 1);
        Assert.Equal(560, bw2.Height, 1);

        // ---- Remember off → bounds are NOT persisted
        win.Sh.Settings.BrowserRememberBounds = false;
        win.Sh.Settings.BrowserWindowWidth = 1111;
        win.Sh.Settings.BrowserWindowHeight = 666;
        win.CloseBrowser();
        Wait(200);
        win.OpenBrowser("https://example.com/third");
        Wait(350);
        var bw3 = win.BrowserWindowInstance!;
        Assert.Equal(1120, bw3.Width, 1); // remembered size ignored when the switch is off
        Assert.Equal(740, bw3.Height, 1);
        win.Sh.Settings.BrowserRememberBounds = true;

        // ---- source guarantees: Show(this) ownership, shared Win11Frame (DWM + Snap Layouts), caption glyphs, WebView2 hardening
        var src = Source("src/Solar.Desktop/Views/BrowserWindow.cs");
        var chromeSrc = Source("src/Solar.Desktop/Views/Win11Chrome.cs");
        Assert.Contains("new Win11Frame(", src);
        Assert.Contains("_win11Frame.Apply(", src);
        Assert.Contains("DwmSetWindowAttribute", chromeSrc);
        Assert.Contains("DWMWA_WINDOW_CORNER_PREFERENCE", chromeSrc);
        Assert.Contains("DWMWA_USE_IMMERSIVE_DARK_MODE", chromeSrc);
        Assert.Contains("DWMWA_NCRENDERING_POLICY", chromeSrc);
        Assert.Contains("Win32Properties.AddWndProcHookCallback", chromeSrc);
        Assert.Contains("SnapLayout.NcHitTest", chromeSrc);
        Assert.Contains("WM_GETMINMAXINFO", chromeSrc);
        Assert.Contains("MainWindow.Win11Glyph", src);
        Assert.Contains("WindowStartupLocation = WindowStartupLocation.CenterOwner", src);
        Assert.Contains("CanResize = true", src);
        var mainSrc = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.Contains("bw.Show(this);", mainSrc);
        Assert.Contains("bw.Closed += ", mainSrc);
        Assert.Contains("bw.CloseFromOwner()", mainSrc); // closes cleanly with MainWindow
        Assert.Contains("_browserWindow?.ApplyTheme()", mainSrc);

        // ---- theme sync: Light → Dark re-colours the owned BrowserWindow (DWM title bar too) and keeps the page
        win.CloseBrowser();
        Wait(200);
        win.OpenBrowserPreview(new BrowserPage
        {
            Url = "https://example.com/theme", FinalUrl = "https://example.com/theme", Title = "Theme page", Live = true,
            Blocks = new List<BrowserBlock> { new() { Kind = "code", Text = "Theme body text." } },
        });
        Wait(350);
        var bwTheme = win.BrowserWindowInstance!;
        Assert.Contains("Theme page", Joined(win.Browser!));
        Assert.Contains("Theme body text.", Joined(win.Browser!));
        Assert.Equal(ColorOf(Palette.Light.Bg), ColorOf(bwTheme.Background));
        win.Sh.Settings.Theme = "dark";
        win.ApplyTheme();
        Wait(520);
        Assert.Equal(Color.Parse("#0C0C0E"), ColorOf(bwTheme.Background));
        Assert.Contains("Theme page", Joined(win.Browser!));
        Assert.Contains("Theme body text.", Joined(win.Browser!));
        Assert.Equal("browser-titlebar", bwTheme.TitleBarControl.Tag as string);
        win.Sh.Settings.Theme = "light";
        win.ApplyTheme();
        Wait(520);
        Assert.Equal(ColorOf(Palette.Light.Bg), ColorOf(bwTheme.Background));
        Assert.Contains("Theme body text.", Joined(win.Browser!));

        // ---- closes cleanly when Solar itself closes
        win.Close();
        Wait(300);
        Assert.False(bwTheme.IsVisible);
        Assert.Null(win.BrowserWindowInstance);
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 3. BrowserControlService */

    private sealed class FakeControlHost : IBrowserControlHost
    {
        public bool IsAvailable { get; set; } = true;
        public string ActiveUrl { get; set; } = "https://example.com/page";
        public string ActiveTitle { get; set; } = "Example Domain";
        public bool IsLoading => false;
        public bool IsControlled { get; private set; }
        public List<string> Calls { get; } = new();
        public int ReadCalls;
        public int LinkCalls;
        public bool BackResult = true, ForwardResult = true, ScrollResult = true, FocusResult = true;
        public void SetControlled(bool active) { IsControlled = active; Calls.Add("controlled:" + active); }
        public void ControlNavigate(string url) { ActiveUrl = url; Calls.Add("nav:" + url); }
        public bool ControlBack() { Calls.Add("back"); return BackResult; }
        public bool ControlForward() { Calls.Add("forward"); return ForwardResult; }
        public bool ControlReload() { Calls.Add("reload"); return true; }
        public void ControlStop() { Calls.Add("stop"); }
        public Task<string> ReadTextAsync(CancellationToken ct = default)
        {
            ReadCalls++; Calls.Add("read");
            return Task.FromResult("Example Domain\nThis domain is for use in illustrative examples. It is a long page with several sentences. " + new string('x', 900));
        }
        public Task<List<BrowserLink>> ReadLinksAsync(CancellationToken ct = default)
        {
            LinkCalls++; Calls.Add("links");
            return Task.FromResult(new List<BrowserLink> { new() { Text = "More information", Href = "https://iana.org/domains/example" }, new() { Text = "IANA", Href = "https://iana.org" } });
        }
        public bool ScrollPage(int dx, int dy) { Calls.Add($"scroll:{dx},{dy}"); return ScrollResult; }
        public bool FocusPage() { Calls.Add("focus"); return FocusResult; }
    }

    [Fact]
    public async Task BrowserControlService_EnforcesHttps_SafeBrowsing_BlockAllowLists_AllowAskOff_ExecutesCapabilities_AndLogs()
    {
        var settings = new AppSettings();
        var data = new AppData();
        var host = new FakeControlHost();

        // ---- sensible defaults from the brief
        Assert.True(settings.BrowserControlEnabled);
        Assert.True(settings.BrowserOpenLinksInSolar);
        Assert.True(settings.BrowserRememberBounds);
        Assert.True(settings.BrowserStrictHttps);
        Assert.True(settings.BrowserSafeBrowsing);
        Assert.Equal("allow", BrowserControlService.GetPermissionValue(settings, BrowserControlService.PermOpenLinks));
        Assert.Equal("ask", BrowserControlService.GetPermissionValue(settings, BrowserControlService.PermReadContent));
        Assert.Equal("ask", BrowserControlService.GetPermissionValue(settings, BrowserControlService.PermClickFill));
        Assert.Equal("ask", BrowserControlService.GetPermissionValue(settings, BrowserControlService.PermDownloads));

        // ---- open url (Allow) → navigates, marks control active, logs Allowed
        var r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActOpenUrl, Target = "https://example.com/article" }, settings, data, host);
        Assert.True(r.Ok);
        Assert.Equal(BrowserControlService.Allowed, r.Decision);
        Assert.Equal("https://example.com/article", host.ActiveUrl);
        Assert.True(host.IsControlled);
        Assert.Contains("nav:https://example.com/article", host.Calls);
        Assert.Single(data.BrowserLog);
        Assert.Equal(BrowserControlService.Allowed, data.BrowserLog[0].Decision);
        Assert.Equal(BrowserControlService.ActOpenUrl, data.BrowserLog[0].Action);
        Assert.Equal("https://example.com/article", data.BrowserLog[0].Target);
        Assert.True(data.BrowserLog[0].Timestamp > DateTime.MinValue);

        // ---- Strict HTTPS blocks plain http://
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActOpenUrl, Target = "http://neverssl.com" }, settings, data, host);
        Assert.Equal(BrowserControlService.Blocked, r.Decision);
        Assert.Equal("blocked", r.Status);
        Assert.Contains("Strict HTTPS", r.Detail);
        Assert.Equal(BrowserControlService.Blocked, data.BrowserLog[0].Decision);
        // Strict HTTPS off → http allowed
        settings.BrowserStrictHttps = false;
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActOpenUrl, Target = "http://neverssl.com" }, settings, data, host);
        Assert.Equal(BrowserControlService.Allowed, r.Decision);
        settings.BrowserStrictHttps = true;

        // ---- blocklist blocks the domain and its subdomains
        settings.BrowserBlockedDomains.Add("evil.test");
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActOpenUrl, Target = "https://evil.test/page" }, settings, data, host);
        Assert.Equal(BrowserControlService.Blocked, r.Decision);
        Assert.Contains("Blocked domain", r.Detail);
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActOpenUrl, Target = "https://cdn.evil.test/page" }, settings, data, host);
        Assert.Equal(BrowserControlService.Blocked, r.Decision);
        Assert.Equal(BrowserControlService.Blocked, data.BrowserLog[0].Decision);
        settings.BrowserBlockedDomains.Clear();

        // ---- allowlist restricts control to those domains
        settings.BrowserAllowedDomains.Add("wikipedia.org");
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActOpenUrl, Target = "https://news.test/story" }, settings, data, host);
        Assert.Equal(BrowserControlService.Blocked, r.Decision);
        Assert.Contains("allowed domains", r.Detail);
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActOpenUrl, Target = "https://en.wikipedia.org/wiki/Solar" }, settings, data, host);
        Assert.Equal(BrowserControlService.Allowed, r.Decision);
        settings.BrowserAllowedDomains.Clear();

        // ---- safe browsing protection blocks suspicious addresses
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActOpenUrl, Target = "https://malware-free-prize.test/download" }, settings, data, host);
        Assert.Equal(BrowserControlService.Blocked, r.Decision);
        Assert.Contains("Safe browsing", r.Detail);
        settings.BrowserSafeBrowsing = false;
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActOpenUrl, Target = "https://malware-free-prize.test/download" }, settings, data, host);
        Assert.Equal(BrowserControlService.Allowed, r.Decision);
        settings.BrowserSafeBrowsing = true;

        // ---- Read page content = Ask → pending + Asked log; no read performed
        int readsBefore = host.ReadCalls;
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActReadPage }, settings, data, host);
        Assert.False(r.Ok);
        Assert.Equal(BrowserControlService.Asked, r.Decision);
        Assert.Equal("pending", r.Status);
        Assert.Equal(readsBefore, host.ReadCalls);
        Assert.Equal(BrowserControlService.Asked, data.BrowserLog[0].Decision);
        // force (the Chat “Allow once” card) → real read
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActReadPage }, settings, data, host, force: true);
        Assert.True(r.Ok);
        Assert.Equal(BrowserControlService.Allowed, r.Decision);
        Assert.Equal(readsBefore + 1, host.ReadCalls);
        Assert.Contains("illustrative examples", r.Text);
        Assert.Equal(BrowserControlService.Allowed, data.BrowserLog[0].Decision);

        // ---- Read page content = Off → blocked even when forced
        BrowserControlService.SetPermission(settings, BrowserControlService.PermReadContent, "off");
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActReadPage }, settings, data, host, force: true);
        Assert.Equal(BrowserControlService.Blocked, r.Decision);
        Assert.Contains("turned off", r.Detail);
        BrowserControlService.SetPermission(settings, BrowserControlService.PermReadContent, "allow");

        // ---- capabilities: title · url · links · summary · search · scroll · focus · back · forward · reload · stop
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActReadTitle }, settings, data, host);
        Assert.True(r.Ok);
        Assert.Equal("Example Domain", r.Detail);
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActReadUrl }, settings, data, host);
        Assert.Equal(host.ActiveUrl, r.Detail);
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActReadLinks }, settings, data, host);
        Assert.True(r.Ok);
        Assert.Equal(2, r.Links.Count);
        Assert.Equal("https://iana.org/domains/example", r.Links[0].Href);
        Assert.Equal(1, host.LinkCalls);
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActExtractSummary }, settings, data, host);
        Assert.True(r.Ok);
        Assert.Contains("Example Domain", r.Text);
        Assert.True(r.Text.Length <= 430, "summary is trimmed: " + r.Text.Length);

        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActSearchWeb, Target = "solar eclipse 2026" }, settings, data, host);
        Assert.True(r.Ok);
        Assert.StartsWith("https://www.google.com/search?q=solar%20eclipse%202026", host.ActiveUrl);
        Assert.Equal(BrowserControlService.Allowed, data.BrowserLog[0].Decision);

        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActScroll, Arg = "0,700" }, settings, data, host);
        Assert.True(r.Ok);
        Assert.Contains("scroll:0,700", host.Calls);
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActFocus }, settings, data, host);
        Assert.True(r.Ok);
        Assert.Contains("focus", host.Calls);
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActBack }, settings, data, host);
        Assert.True(r.Ok);
        Assert.Contains("back", host.Calls);
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActForward }, settings, data, host);
        Assert.True(r.Ok);
        Assert.Contains("forward", host.Calls);
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActReload }, settings, data, host);
        Assert.True(r.Ok);
        Assert.Contains("reload", host.Calls);

        // ---- Stop control releases the browser and is logged
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActStop }, settings, data, host);
        Assert.True(r.Ok);
        Assert.False(host.IsControlled);
        Assert.Equal(BrowserControlService.Allowed, data.BrowserLog[0].Decision);

        // ---- master switch OFF blocks every control action (but Stop still works)
        settings.BrowserControlEnabled = false;
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActOpenUrl, Target = "https://example.com/" }, settings, data, host, force: true);
        Assert.Equal(BrowserControlService.Blocked, r.Decision);
        Assert.Contains("Browser Control is turned off", r.Detail);
        Assert.Equal(BrowserControlService.Blocked, data.BrowserLog[0].Decision);
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActStop }, settings, data, host);
        Assert.True(r.Ok);
        settings.BrowserControlEnabled = true;

        // ---- Open URLs = Off blocks even forced opens
        BrowserControlService.SetPermission(settings, BrowserControlService.PermOpenLinks, "off");
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActOpenUrl, Target = "https://example.com/" }, settings, data, host, force: true);
        Assert.Equal(BrowserControlService.Blocked, r.Decision);
        Assert.Contains("Open URLs is turned off", r.Detail);
        BrowserControlService.SetPermission(settings, BrowserControlService.PermOpenLinks, "allow");

        // ---- Click & fill forms and Downloads default to Ask → pending; Allow executes
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActClickFill, Target = "Accept cookies" }, settings, data, host);
        Assert.Equal(BrowserControlService.Asked, r.Decision);
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActDownload, Target = "https://example.com/file.pdf" }, settings, data, host);
        Assert.Equal(BrowserControlService.Asked, r.Decision);
        BrowserControlService.SetPermission(settings, BrowserControlService.PermClickFill, "allow");
        r = await BrowserControlService.RunAsync(new BrowserControlRequest { Action = BrowserControlService.ActClickFill, Target = "Accept cookies" }, settings, data, host);
        Assert.Equal(BrowserControlService.Allowed, r.Decision);

        // ---- every decision kind is representable and the log can be cleared
        BrowserControlService.AddLog(data, BrowserControlService.ActOpenUrl, "https://denied.test", BrowserControlService.Denied, "Denied by you");
        var decisions = data.BrowserLog.Select(e => e.Decision).Distinct().ToList();
        Assert.Contains(BrowserControlService.Allowed, decisions);
        Assert.Contains(BrowserControlService.Asked, decisions);
        Assert.Contains(BrowserControlService.Blocked, decisions);
        Assert.Contains(BrowserControlService.Denied, decisions);
        BrowserControlService.ClearLog(data);
        Assert.Empty(data.BrowserLog);

        // ---- domain normalisation + validation
        Assert.Equal("wikipedia.org", BrowserControlService.NormalizeDomain("https://www.Wikipedia.org/wiki/X"));
        Assert.True(BrowserControlService.IsValidDomain("example.com"));
        Assert.False(BrowserControlService.IsValidDomain("not a domain"));
        Assert.False(BrowserControlService.IsValidDomain("localhost"));

        // ---- Clear browsing data removes cache / cookies / temp state (never the runtime itself)
        var tmp = TestEnv.TempDir("bvcache");
        var cache = Path.Combine(tmp, "EBWebView", "Default", "Cache");
        Directory.CreateDirectory(cache);
        File.WriteAllText(Path.Combine(cache, "data_0"), "cache");
        File.WriteAllText(Path.Combine(tmp, "EBWebView", "Default", "Cookies"), "cookie");
        File.WriteAllText(Path.Combine(tmp, "keep.txt"), "keep");
        int removed = BrowserControlService.ClearBrowsingData(tmp);
        Assert.True(removed >= 2, "removed items: " + removed);
        Assert.False(Directory.Exists(cache));
        Assert.False(File.Exists(Path.Combine(tmp, "EBWebView", "Default", "Cookies")));
        Assert.True(File.Exists(Path.Combine(tmp, "keep.txt")), "non-browsing files are never touched");
    }

    [Fact]
    public async Task AgentEngine_BrowserOpen_GoesThroughBrowserControlPolicy_AndLogsDecisions()
    {
        var settings = new AppSettings();
        AgentEngine.SetPermission(settings, AgentEngine.ToolBrowserOpen, "allow"); // Agent tool gate out of the way — Browser Control policy decides
        var data = new AppData();
        var host = new FakeAgentHost();
        var req = AgentEngine.Detect("open example.com");
        Assert.NotNull(req);
        Assert.Equal("browser.open", req!.Action);

        // allowed → host opened + Browser Control Activity logged Allowed
        var outcome = await AgentEngine.RunAsync(req, data, settings, null, host, force: true);
        Assert.True(outcome.Ok);
        Assert.Equal("done", outcome.Status);
        Assert.Contains("browser:https://example.com", host.Calls);
        Assert.Single(data.BrowserLog);
        Assert.Equal(BrowserControlService.Allowed, data.BrowserLog[0].Decision);

        // browser Open URLs = Ask and not forced → pending (Chat shows the Allow once / Deny card)
        BrowserControlService.SetPermission(settings, BrowserControlService.PermOpenLinks, "ask");
        outcome = await AgentEngine.RunAsync(req, data, settings, null, host, force: false);
        Assert.Equal("pending", outcome.Status);
        Assert.Equal(BrowserControlService.Asked, data.BrowserLog[0].Decision);

        // blocklist → blocked
        BrowserControlService.SetPermission(settings, BrowserControlService.PermOpenLinks, "allow");
        settings.BrowserBlockedDomains.Add("example.com");
        outcome = await AgentEngine.RunAsync(req, data, settings, null, host, force: true);
        Assert.False(outcome.Ok);
        Assert.Equal("blocked", outcome.Status);
        Assert.Contains("Blocked domain", outcome.Summary);
        Assert.Equal(BrowserControlService.Blocked, data.BrowserLog[0].Decision);

        // Strict HTTPS → an http site is blocked
        settings.BrowserBlockedDomains.Clear();
        var httpReq = new AgentRequest { ToolKey = AgentEngine.ToolBrowserOpen, Action = "browser.open", Title = "Open website", Detail = "http://plain.test", Arg1 = "http://plain.test" };
        outcome = await AgentEngine.RunAsync(httpReq, data, settings, null, host, force: true);
        Assert.Equal("blocked", outcome.Status);
        Assert.Contains("Strict HTTPS", outcome.Summary);
    }

    private sealed class FakeAgentHost : IAgentHost
    {
        public List<string> Calls { get; } = new();
        public bool LaunchSetting(string key) => true;
        public bool OpenFolder(string key) => true;
        public bool OpenApp(string key) => true;
        public bool OpenBrowser(string url) { Calls.Add("browser:" + url); return true; }
        public Task<string?> ReadClipboardAsync() => Task.FromResult<string?>(null);
    }

    /* ================================================================== 4. Settings → Browser */

    [AvaloniaFact]
    public void SettingsBrowser_RendersAllCards_Switches_Segments_Domains_ClearData_ActivityLog_InLightAndDark()
    {
        var dir = Seen();
        var win = ShowWindow(1060, 700);
        win.Navigate("settings");
        Wait(420);
        var sv = win.ViewAs<SettingsView>("settings")!;

        // ---- Browser entry in the vertical Settings navigation (exact label + order after Device)
        var pageDef = Assert.Single(SettingsView.Pages, p => p.Key == "browser");
        Assert.Equal("Browser", pageDef.Label);
        Assert.Equal(new[] { "appearance", "agent", "device", "browser", "voice", "history", "memory", "connectors", "privacy", "data", "about" }, SettingsView.Pages.Select(p => p.Key).ToArray());
        Assert.Equal(11, sv.VisibleTabCount);
        Assert.Contains(Descendants<Border>(sv.OptionsBar), b => (b.Tag as string) == "settings-tab-browser");

        sv.OpenPage("browser");
        Wait(520);
        var text = Joined(sv);
        foreach (var label in new[]
                 {
                     "Browser Control", "Open links in Solar Browser window", "Remember browser window size & position",
                     "Strict HTTPS only", "Safe browsing protection", "Clear browsing data",
                     "Open URLs", "Read page content", "Click & fill forms", "Downloads",
                     "Allowed domains", "Blocked domains", "Browser Control Activity", "Clear log",
                 })
            Assert.Contains(label, text);

        // ---- five cards, borderless soft-gray (#F3F3F5 light)
        foreach (var tag in new[] { "browser-master-card", "browser-security-card", "browser-permissions-card", "browser-domains-card", "browser-activity-card" })
        {
            var card = Descendants<Border>(sv).FirstOrDefault(b => (b.Tag as string) == tag);
            Assert.True(card is not null, "missing card " + tag);
            Assert.Equal(0, card!.BorderThickness.Top);
            Assert.Equal(Color.Parse("#F3F3F5"), ColorOf(card.Background!));
        }

        // ---- switches: exact Android SwitchSpec 64×28, #0061D2 ON, persisted
        foreach (var (tag, defOn) in new[]
                 {
                     ("browser-control-switch", true), ("browser-open-in-window-switch", true), ("browser-remember-bounds-switch", true),
                     ("browser-strict-https-switch", true), ("browser-safe-browsing-switch", true),
                 })
        {
            var sw = Descendants<SolarSwitch>(sv).FirstOrDefault(s => (s.Tag as string) == tag);
            Assert.True(sw is not null, "missing switch " + tag);
            Assert.Equal(SwitchSpec.TrackWidth, sw!.Width);
            Assert.Equal(SwitchSpec.TrackHeight, sw.Height);
            Assert.Equal(64, sw.Width);
            Assert.Equal(28, sw.Height);
            Assert.Equal(defOn, sw.IsOn);
        }
        var controlSw = Descendants<SolarSwitch>(sv).First(s => (s.Tag as string) == "browser-control-switch");
        Click(win, controlSw);
        Wait(120);
        Assert.False(controlSw.IsOn);
        Assert.False(win.Sh.Settings.BrowserControlEnabled);
        Click(win, controlSw);
        Wait(120);
        Assert.True(win.Sh.Settings.BrowserControlEnabled);
        var httpsSw = Descendants<SolarSwitch>(sv).First(s => (s.Tag as string) == "browser-strict-https-switch");
        Click(win, httpsSw);
        Wait(120);
        Assert.False(win.Sh.Settings.BrowserStrictHttps);
        Assert.Contains("\"BrowserStrictHttps\": false", File.ReadAllText(Path.Combine(dir, "solar-data.json")));
        Click(win, httpsSw);
        Wait(120);
        Assert.True(win.Sh.Settings.BrowserStrictHttps);
        var boundsSw = Descendants<SolarSwitch>(sv).First(s => (s.Tag as string) == "browser-remember-bounds-switch");
        Click(win, boundsSw);
        Wait(120);
        Assert.False(win.Sh.Settings.BrowserRememberBounds);
        Click(win, boundsSw);
        Wait(120);
        Assert.True(win.Sh.Settings.BrowserRememberBounds);

        // ---- permission segmented pills: Allow | Ask | Off for all four rows (flat, no hover lift)
        foreach (var (key, expected) in new[] { ("open-links", "allow"), ("read-page-content", "ask"), ("click-fill-forms", "ask"), ("downloads", "ask") })
        {
            foreach (var val in new[] { "allow", "ask", "off" })
            {
                var cell = Descendants<Border>(sv).FirstOrDefault(b => (b.Tag as string) == $"browser-perm-{key}-{val}");
                Assert.True(cell is not null, $"missing pill browser-perm-{key}-{val}");
                Assert.Null(cell!.Transitions); // no hover lift / transition
            }
            Assert.Equal(expected, BrowserControlService.GetPermissionValue(win.Sh.Settings, key));
        }
        var offPill = Descendants<Border>(sv).First(b => (b.Tag as string) == "browser-perm-open-links-off");
        Click(win, offPill);
        Wait(120);
        Assert.Equal(AgentPermission.Off, BrowserControlService.GetPermission(win.Sh.Settings, BrowserControlService.PermOpenLinks));
        Assert.Contains("\"BrowserPermissionOpenLinks\": \"off\"", File.ReadAllText(Path.Combine(dir, "solar-data.json")));
        var allowPill = Descendants<Border>(sv).First(b => (b.Tag as string) == "browser-perm-open-links-allow");
        Click(win, allowPill);
        Wait(120);
        Assert.Equal(AgentPermission.Allow, BrowserControlService.GetPermission(win.Sh.Settings, BrowserControlService.PermOpenLinks));
        var readAsk = Descendants<Border>(sv).First(b => (b.Tag as string) == "browser-perm-read-page-content-ask");
        Click(win, readAsk);
        Wait(120);
        Assert.Equal(AgentPermission.Ask, BrowserControlService.GetPermission(win.Sh.Settings, BrowserControlService.PermReadContent));
        var readAllow = Descendants<Border>(sv).First(b => (b.Tag as string) == "browser-perm-read-page-content-allow");
        Click(win, readAllow);
        Wait(120);
        Assert.Equal(AgentPermission.Allow, BrowserControlService.GetPermission(win.Sh.Settings, BrowserControlService.PermReadContent));
        var readAskAgain = Descendants<Border>(sv).First(b => (b.Tag as string) == "browser-perm-read-page-content-ask");
        Click(win, readAskAgain);
        Wait(100);

        // ---- Allowed / Blocked Domains: add + instant persistence + chip + remove
        var allowInput = Descendants<TextBox>(sv).First(t => (t.Tag as string) == "browser-allow-input");
        allowInput.Text = "https://www.Wikipedia.org/wiki/Solar";
        Wait(60);
        var allowAdd = Buttons(sv).First(b => (b.Tag as string) == "browser-allow-add");
        ClickVisible(win, allowAdd);
        Wait(160);
        Assert.Contains("wikipedia.org", win.Sh.Settings.BrowserAllowedDomains);
        Assert.Contains("\"BrowserAllowedDomains\"", File.ReadAllText(Path.Combine(dir, "solar-data.json")));
        Assert.Contains(Descendants<Border>(sv), b => (b.Tag as string) == "browser-allow-chip-wikipedia.org");
        var allowRemove = Buttons(sv).First(b => (b.Tag as string) == "browser-allow-remove-wikipedia.org");
        ClickVisible(win, allowRemove);
        Wait(160);
        Assert.DoesNotContain("wikipedia.org", win.Sh.Settings.BrowserAllowedDomains);
        Assert.DoesNotContain(Descendants<Border>(sv), b => (b.Tag as string) == "browser-allow-chip-wikipedia.org");

        // invalid domain → inline feedback, nothing added
        Assert.False(sv.AddBrowserDomain("not a domain", false));
        Wait(80);
        var domainFeedback = Descendants<TextBlock>(sv).First(t => (t.Tag as string) == "browser-domain-feedback");
        Assert.True(domainFeedback.IsVisible);
        Assert.Contains("valid domain", domainFeedback.Text ?? "");
        // blocked domain via the input + Enter/Add button
        var blockInput = Descendants<TextBox>(sv).First(t => (t.Tag as string) == "browser-block-input");
        blockInput.Text = "ads.example.net";
        var blockAdd = Buttons(sv).First(b => (b.Tag as string) == "browser-block-add");
        ClickVisible(win, blockAdd);
        Wait(160);
        Assert.Contains("ads.example.net", win.Sh.Settings.BrowserBlockedDomains);
        Assert.Contains(Descendants<Border>(sv), b => (b.Tag as string) == "browser-block-chip-ads.example.net");
        Assert.True(sv.RemoveBrowserDomain("ads.example.net", false));
        Wait(100);
        Assert.Empty(win.Sh.Settings.BrowserBlockedDomains);

        // ---- Clear browsing data: clean inline feedback, zero toast capsules
        var clearBtn = Buttons(sv).First(b => (b.Tag as string) == "browser-clear-data");
        ClickVisible(win, clearBtn);
        Wait(200);
        var clearFeedback = Descendants<TextBlock>(sv).First(t => (t.Tag as string) == "browser-clear-feedback");
        Assert.True(clearFeedback.IsVisible);
        Assert.Contains("cleared", clearFeedback.Text ?? "");

        // ---- Browser Control Activity: rows (Allowed / Asked / Blocked), newest first, Clear log
        Assert.NotNull(sv.BrowserLogList);
        Assert.Contains(Descendants<TextBlock>(sv), t => (t.Tag as string) == "browser-log-empty");
        BrowserControlService.AddLog(win.Sh.Data, BrowserControlService.ActOpenUrl, "https://example.com/news", BrowserControlService.Allowed, "Opened in Solar Browser");
        BrowserControlService.AddLog(win.Sh.Data, BrowserControlService.ActReadPage, "https://example.com/news", BrowserControlService.Asked, "Read page content needs your approval.");
        BrowserControlService.AddLog(win.Sh.Data, BrowserControlService.ActOpenUrl, "http://plain.test", BrowserControlService.Blocked, "Strict HTTPS is on — only HTTPS pages can open.");
        BrowserControlService.AddLog(win.Sh.Data, BrowserControlService.ActOpenUrl, "https://denied.test", BrowserControlService.Denied, "Denied by you");
        win.RefreshBrowserActivity();
        Wait(160);
        var rows = Descendants<Border>(sv).Where(b => (b.Tag as string) == "browser-log-entry").ToList();
        Assert.Equal(4, rows.Count);
        Assert.Contains("Open URL", Joined(rows[0]));
        Assert.Contains("Denied", Joined(rows[0])); // newest first
        Assert.Contains("https://denied.test", Joined(rows[0]));
        Assert.Contains("Blocked", Joined(rows[1]));
        Assert.Contains("Asked", Joined(rows[2]));
        Assert.Contains("Allowed", Joined(rows[3]));
        var logCount = Descendants<TextBlock>(sv).First(t => (t.Tag as string) == "browser-log-count");
        Assert.Contains("4 actions", logCount.Text ?? "");
        var clearLog = Buttons(sv).First(b => (b.Tag as string) == "browser-log-clear");
        ClickVisible(win, clearLog);
        Wait(150);
        Assert.Empty(win.Sh.Data.BrowserLog);
        Assert.Contains(Descendants<TextBlock>(sv), t => (t.Tag as string) == "browser-log-empty");

        // ---- Dark theme: the same page renders with #1A1A1E cards, fog + switches intact
        win.Sh.Settings.Theme = "dark";
        win.ApplyTheme();
        Wait(520);
        win.Navigate("settings");
        Wait(420);
        var svDark = win.ViewAs<SettingsView>("settings")!;
        svDark.OpenPage("browser");
        Wait(520);
        var darkCard = Descendants<Border>(svDark).First(b => (b.Tag as string) == "browser-master-card");
        Assert.Equal(Color.Parse("#1A1A1E"), ColorOf(darkCard.Background!));
        Assert.Equal(5, Descendants<SolarSwitch>(svDark).Count(s => ((s.Tag as string) ?? "").StartsWith("browser-")));
        Assert.Contains("Browser Control", Joined(svDark));
        Assert.Contains("Open URLs", Joined(svDark));
        Assert.Contains("Allowed domains", Joined(svDark));
        var darkFog = FogOf(svDark, "header-fog-settings");
        AssertHeaderFog(darkFog, "header-fog-settings", Color.Parse("#0C0C0E"));
        var darkPill = Descendants<Border>(svDark).First(b => (b.Tag as string) == "browser-perm-downloads-ask");
        Assert.NotNull(darkPill);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 5. Chat Ask → approval card */

    [AvaloniaFact]
    public void Chat_BrowserControlAsk_ShowsApprovalCard_AllowOnceOpensBrowser_DenyLogsDenied()
    {
        var dir = Seen();
        var win = ShowWindow(1060, 700);
        win.Sh.Settings.AgentMode = true;
        AgentEngine.SetPermission(win.Sh.Settings, AgentEngine.ToolBrowserOpen, "allow"); // Agent tool allowed…
        BrowserControlService.SetPermission(win.Sh.Settings, BrowserControlService.PermOpenLinks, "ask"); // …Browser Control asks
        win.Sh.Save();
        win.Navigate("chat");
        Wait(400);
        var cv = win.ViewAs<ChatView>("chat")!;

        // ---- Ask → approval request card in Chat (Allow once / Deny), Browser log Asked
        var send = cv.SendAsync("open example.com");
        Assert.True(WaitUntil(() => send.IsCompleted, 8000));
        Wait(250);
        var conv = win.Sh.ActiveConversation!;
        var assistant = conv.Messages[^1];
        Assert.NotNull(assistant.Agent);
        Assert.Equal("approval", assistant.Agent!.Kind);
        Assert.Equal("pending", assistant.Agent.Status);
        var approvalCard = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "agent-approval-card");
        Assert.NotNull(approvalCard);
        Assert.Contains("Allow once", Joined(approvalCard!));
        Assert.Contains("Deny", Joined(approvalCard!));
        Assert.Equal(BrowserControlService.Asked, win.Sh.Data.BrowserLog[0].Decision);
        Assert.False(win.BrowserOpen);

        // ---- Deny → Denied is logged in the Browser Control Activity
        var denyBtn = Buttons(approvalCard!).First(b => (b.Tag as string) == "agent-card-deny");
        Click(win, denyBtn);
        Assert.True(WaitUntil(() => assistant.Agent!.Status == "denied", 4000));
        Wait(200);
        Assert.Contains(win.Sh.Data.BrowserLog, e => e.Decision == BrowserControlService.Denied);
        Assert.False(win.BrowserOpen);

        // ---- second attempt → Allow once → the owned BrowserWindow opens the URL
        var send2 = cv.SendAsync("open example.com");
        Assert.True(WaitUntil(() => send2.IsCompleted, 8000));
        Wait(250);
        var assistant2 = win.Sh.ActiveConversation!.Messages[^1];
        Assert.Equal("approval", assistant2.Agent!.Kind);
        var approvalCard2 = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "agent-approval-card");
        Assert.NotNull(approvalCard2);
        var allowBtn = Buttons(approvalCard2!).First(b => (b.Tag as string) == "agent-card-approve");
        Click(win, allowBtn);
        Assert.True(WaitUntil(() => win.BrowserOpen, 6000));
        Wait(350);
        Assert.True(win.BrowserOpen);
        Assert.NotNull(win.BrowserWindowInstance);
        Assert.StartsWith("https://example.com", win.Browser!.CurrentUrl);
        Assert.Contains(win.Sh.Data.BrowserLog, e => e.Decision == BrowserControlService.Allowed);
        win.CloseBrowser();
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 6. packaging: deps ↔ payload 1:1 + RT_MANIFEST */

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
    }

    /* ================================================================== 7. version 5.3.0 */

    [Fact]
    public void Version_Is5_3_0_Everywhere()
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
        Assert.Contains("6.1.0", Source("NOTES.md"));
    }
}
