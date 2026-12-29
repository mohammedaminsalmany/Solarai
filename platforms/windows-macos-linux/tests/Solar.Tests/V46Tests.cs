using System.Net;
using System.Text;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Headless;
using Avalonia.Headless.XUnit;
using Avalonia.Input;
using Avalonia.Interactivity;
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
/// Solar 4.7.0 acceptance tests — Mohammed's Windows 11 test of 4.5.2 ([#12994]), all 13 items:
///  1. Interface hard-locked to 90% everywhere; the zoom control removed (old saved values ignored).
///  2. Equal-size cards across Ideas, News, Weather tiles and full-width Settings sections.
///  3. Windows 11 native frame: SystemDecorations Full + DWM rounded corners/shadow + all 8 resize
///     edges (HT*) + HTMAXBUTTON (Snap Layouts) + HTCLIENT caption buttons + HTCAPTION drag strip.
///  4. Keyboard shortcuts fire in the tunnel phase (Ctrl+K/N/B/,, Ctrl+Shift+A, Ctrl+1–5, F11, Esc).
///  5. Anonymous chat toggle moved to the top header: icon-only, right next to Minimize.
///  6. Shimmer skeleton loading everywhere: News, In-App Browser, AI image, Weather, Sources, Chat History.
///  7. Cards, buttons and tab chips fill their FULL container range (no corner-hugging).
///  8. Page jump fixed: in-place fades, no late scroll restores, sidebar recoloured in place,
///     streaming only auto-scrolls when the reader is already at the bottom.
///  9. Strictly ONE sidebar element in the whole visual tree (counted after every navigation/toggle).
/// 10. AI image generation: per-Space cooldowns, retries, image-gen.log diagnostics, concise
///     error + Retry button (never silent).
/// 11. News cards open the OFFICIAL website directly in the In-App Browser — no summary text,
///     no reader, no prompt.
/// 12. First-launch intro rebuilt from real 90%-scale desktop screenshots & desktop features.
/// 13. Version 4.7.0 everywhere.
/// </summary>
public class V46Tests
{
    private static string Fresh()
    {
        var dir = TestEnv.TempDir("v46");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        TestEnv.MarkIntroSeen(dir);
        NewsMedia.Reset();
        return dir;
    }

    private static string Source(string relative) => File.ReadAllText(Path.Combine(TestEnv.Root, relative));
    private static string RepoRoot => TestEnv.Root;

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
    private static List<Button> Buttons(Visual root) => Descendants<Button>(root).ToList();

    private static void Wait(int ms)
    {
        var sw = System.Diagnostics.Stopwatch.StartNew();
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

    private static Rect ScreenRect(Control c, Visual root)
    {
        // 4.7.0 — the UI is scaled 90% by a layout transform: measure BOTH corners in root space.
        var p = c.TranslatePoint(new Point(0, 0), root) ?? new Point(double.NaN, double.NaN);
        var q = c.TranslatePoint(new Point(c.Bounds.Width, c.Bounds.Height), root) ?? new Point(double.NaN, double.NaN);
        return new Rect(p.X, p.Y, q.X - p.X, q.Y - p.Y);
    }

    private static void Click(Window win, Visual target)
    {
        var pt = target.TranslatePoint(new Point(target.Bounds.Width / 2, target.Bounds.Height / 2), win);
        Assert.NotNull(pt);
        win.MouseDown(pt!.Value, MouseButton.Left, RawInputModifiers.None);
        win.MouseUp(pt.Value, MouseButton.Left, RawInputModifiers.None);
        Wait(220);
    }

    private static Color ColorOf(IBrush b) => ((ISolidColorBrush)b).Color;

    private static WeatherSnapshot SampleWeather()
    {
        var now = new DateTime(2026, 12, 27, 14, 0, 0);
        var snap = new WeatherSnapshot
        {
            PlaceName = "New York", Admin = "New York", Country = "United States", Lat = 40.71, Lon = -74.01,
            FetchedAt = now, Live = true,
            Current = new WeatherCurrent { TempC = 7.2, FeelsC = 5.0, Humidity = 63, WindKmh = 12.9, WindDir = 270, Uv = 1.4, WeatherCode = 2, IsDay = true },
            Air = new AirQuality { UsAqi = 42, Pm25 = 9.8, Category = "Good" },
        };
        for (int i = 0; i < 24; i++)
        {
            var t = now.Date.AddHours(14).AddHours(i);
            snap.Hours.Add(new HourlyPoint { Time = t, TempC = 4 + i % 9, PrecipProb = i % 5 * 10, WindKmh = 8 + i % 6, WindDir = (270 + i * 15) % 360, Code = i % 4, IsDay = t.Hour >= 7 && t.Hour < 17 });
        }
        for (int i = 0; i < 7; i++)
            snap.Days.Add(new DailyPoint { Date = now.Date.AddDays(i), MaxC = 9.4 + i * 0.4, MinC = 2.2 + i * 0.3, Code = i % 3, PrecipProb = 30 - i * 3, Sunrise = "7:14 AM", Sunset = "4:31 PM" });
        return snap;
    }

    /* ================================================================== 1. 90% scale locked, zoom removed */

    [AvaloniaFact]
    public void UiScale_IsLockedAt90Percent_Globally_AndZoomControlIsRemoved()
    {
        Fresh();
        Assert.Equal(0.90, AppInfo.UiScale, 3);
        var win = ShowWindow(1060, 700);

        // The whole window (title bar + sidebar + every workspace) sits inside one LayoutTransformControl.
        var ltc = Descendants<LayoutTransformControl>(win).FirstOrDefault();
        Assert.NotNull(ltc);
        var st = Assert.IsType<ScaleTransform>(ltc!.LayoutTransform);
        Assert.Equal(0.90, st.ScaleX, 3);
        Assert.Equal(0.90, st.ScaleY, 3);
        Assert.Equal(0.90, win.CurrentUiScale, 3);

        // Any legacy saved zoom value is ignored — the workspace is never scaled again.
        win.Sh.Settings.Zoom = 1.4;
        win.UpdateZoom();
        Assert.Equal(0.90, win.CurrentUiScale, 3);
        Assert.Null(win.CurrentView!.RenderTransform);

        // Settings → Appearance has no zoom slider / row any more.
        win.Navigate("settings");
        Wait(450);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("appearance");
        Wait(450);
        Assert.DoesNotContain("zoom", Joined(sv.PageHost), StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain(Descendants<Slider>(sv.PageHost), _ => true);
        var settingsSrc = Source("src/Solar.Desktop/Views/SettingsView.cs");
        Assert.DoesNotContain("Interface zoom", settingsSrc);
        Assert.DoesNotContain("Sh.Settings.Zoom", settingsSrc);
        Assert.DoesNotContain("zoomSlider", settingsSrc);
        win.Close();
        Dispatcher.UIThread.RunJobs();

        // A legacy solar-data.json with Zoom 1.4 still opens at the locked 90%.
        var dir = TestEnv.TempDir("v46zoom");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        File.WriteAllText(Path.Combine(dir, "solar-data.json"),
            "{\n  \"Settings\": { \"Theme\": \"light\", \"Zoom\": 1.4, \"HasSeenIntroVideo\": true }\n}\n");
        NewsMedia.Reset();
        var win2 = ShowWindow(1060, 700);
        Assert.Equal(0.90, win2.CurrentUiScale, 3);
        Assert.Equal(0.90, ((ScaleTransform)Descendants<LayoutTransformControl>(win2).First().LayoutTransform!).ScaleX, 3);
        win2.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. Equal-size cards */

    [AvaloniaFact]
    public void Cards_AreEqualSize_OnNewsWeather_AndSettingsSectionsFillTheWidth()
    {
        Fresh();
        var win = ShowWindow(1060, 700);

        // 6.1.0 — Ideas is back on the sidebar rail as an Explore-style page with equal-height cards.
        win.Navigate("ideas");
        Wait(400);
        Assert.Equal("ideas", win.Sh.Workspace);
        var iv = Assert.IsType<IdeasView>(win.CurrentView);
        var ideaCards = Descendants<Border>(iv).Where(b => ((b.Tag as string) ?? "").StartsWith("idea-card-")).ToList();
        Assert.Equal(IdeasData.Cards.Length, ideaCards.Count);
        Assert.All(ideaCards, c => Assert.Equal(IdeasView.CardHeight, c.Bounds.Height, 1));
        Assert.Single(ideaCards.Select(c => Math.Round(c.Bounds.Width)).Distinct());

        // ---- Explore (5.2.0): no Top Story hero card — all articles sit in the horizontal row of
        //      equal-height vertical rectangular cards (220 × 278). No summary text is rendered.
        var arts = new List<NewsArticle>
        {
            new() { Id = "n1", Publisher = "Solar Daily", Title = "A short headline", Summary = "SHORT-SUMMARY-ONE.", Url = "https://news.test/1", Domain = "news.test", Category = "top", Region = "global", Published = DateTime.Now.AddMinutes(-30) },
            new() { Id = "n2", Publisher = "Solar Daily", Title = "A much longer headline that wraps onto a second line to prove equal heights", Summary = "LONG-SUMMARY-TWO should never be displayed on the card at all.", Url = "https://news.test/2", Domain = "news.test", Category = "top", Region = "global", Published = DateTime.Now.AddMinutes(-60) },
            new() { Id = "n3", Publisher = "Solar Daily", Title = "Third headline", Summary = "THIRD-SUMMARY.", Url = "https://news.test/3", Domain = "news.test", Category = "top", Region = "global", Published = DateTime.Now.AddMinutes(-90) },
        };
        var batch = new NewsBatch(arts, 1, 1, new() { (new FeedDef("solar-daily", "Solar Daily", "Solar Daily", "news.test", "https://news.test/rss", "top", "global", "", "en", true), 3) }, DateTime.Now, true);
        win.Sh.SeededNews = batch;
        win.Navigate("explore");
        Wait(600);
        var nv = win.ViewAs<ExploreView>("explore")!;
        nv.Seed(batch);
        Wait(450);
        var verticalCards = Descendants<Border>(nv).Where(b => (b.Tag as string) == "explore-news-card").ToList();
        Assert.Equal(3, verticalCards.Count); // 3 articles → 3 vertical cards (5.2.0: no hero card)
        Assert.All(verticalCards, c => Assert.Equal(ExploreView.VerticalCardHeight, c.Bounds.Height, 1));
        Assert.All(verticalCards, c => Assert.Equal(ExploreView.VerticalCardWidth, c.Bounds.Width, 1));
        Assert.Single(verticalCards.Select(c => Math.Round(c.Bounds.Width)).Distinct());
        Assert.Empty(Descendants<Border>(nv).Where(b => (b.Tag as string) == "explore-hero-card"));
        var newsText = Joined(nv);
        Assert.DoesNotContain("SHORT-SUMMARY-ONE", newsText);
        Assert.DoesNotContain("LONG-SUMMARY-TWO", newsText);
        Assert.DoesNotContain("THIRD-SUMMARY", newsText);
        Assert.DoesNotContain("Read in Solar", newsText);
        // the news cards sit in a horizontally scrollable horizontal row (vertical rectangles)
        var rowPanel = Descendants<StackPanel>(nv).FirstOrDefault(sp => (sp.Tag as string) == "explore-news-row");
        Assert.NotNull(rowPanel);
        Assert.Equal(Orientation.Horizontal, rowPanel!.Orientation);
        var rowScroller = Descendants<ScrollViewer>(nv).FirstOrDefault(sc => (sc.Tag as string) == "explore-news-scroller");
        Assert.NotNull(rowScroller);
        Assert.Equal(ScrollBarVisibility.Auto, rowScroller!.HorizontalScrollBarVisibility);

        // ---- Weather detail tiles: equal widths filling the card.
        var conv = new Conversation { Id = "v46-weather", Title = "Weather" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Weather in New York?", At = DateTime.Now.AddMinutes(-2) });
        conv.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "Partly cloudy.", At = DateTime.Now.AddMinutes(-1), Weather = SampleWeather() });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.Sh.Data.ActiveChatId = conv.Id;
        win.Navigate("chat");
        Wait(500);
        var cv = win.ViewAs<ChatView>("chat")!;
        cv.ReloadConversation();
        Wait(500);
        var tiles = Descendants<Border>(cv).Where(b => (b.Tag as string) == "weather-tile").ToList();
        Assert.True(tiles.Count >= 4, $"weather tiles: {tiles.Count}");
        var tw = tiles.Select(t => Math.Round(t.Bounds.Width, 1)).Distinct().ToList();
        Assert.Single(tw);

        // ---- Settings: the section card spans the FULL page width (no corner-hugging narrow card).
        win.Navigate("settings");
        Wait(450);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("appearance");
        Wait(450);
        var pageBorder = Descendants<ScrollViewer>(sv.PageHost).First().Content as Border;
        Assert.NotNull(pageBorder);
        var sectionCard = pageBorder!.Child as StackPanel is { } sp && sp.Children.Count > 0 ? sp.Children[0] as Border : null;
        Assert.NotNull(sectionCard);
        Assert.True(sectionCard!.Bounds.Width >= sv.PageHost.Bounds.Width - 60,
            $"settings section card {sectionCard.Bounds.Width:0} vs page host {sv.PageHost.Bounds.Width:0}");
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 3. Windows 11 frame + all 8 resize edges */

    [Fact]
    public void SnapLayout_CoversAll8ResizeEdges_MaxButton_ClientButtons_Caption_AndMaximizedState()
    {
        long Pack(int x, int y) => ((long)(ushort)(short)x & 0xFFFF) | (((long)(ushort)(short)y & 0xFFFF) << 16);

        Assert.Equal(6, SnapLayout.ResizeBorderPx);
        Assert.Equal(8, SnapLayout.ResizeEdges.Length);
        Assert.Equal(10, SnapLayout.HTLEFT);
        Assert.Equal(11, SnapLayout.HTRIGHT);
        Assert.Equal(12, SnapLayout.HTTOP);
        Assert.Equal(15, SnapLayout.HTBOTTOM);
        Assert.Equal(13, SnapLayout.HTTOPLEFT);
        Assert.Equal(14, SnapLayout.HTTOPRIGHT);
        Assert.Equal(16, SnapLayout.HTBOTTOMLEFT);
        Assert.Equal(17, SnapLayout.HTBOTTOMRIGHT);
        Assert.Equal(9, SnapLayout.HTMAXBUTTON);
        Assert.Equal(1, SnapLayout.HTCLIENT);
        Assert.Equal(2, SnapLayout.HTCAPTION);

        var window = new SnapRect(100, 100, 900, 700);      // 800 × 600 screen px
        var caption = new SnapRect(100, 100, 900, 144);     // 44 px title bar
        var maxBtn = new SnapRect(790, 108, 830, 138);
        var closeBtn = new SnapRect(860, 108, 896, 138);
        var anonBtn = new SnapRect(744, 108, 784, 138);
        var clients = new List<SnapRect> { anonBtn, closeBtn };

        int Hit(int x, int y, bool max = false, bool canResize = true, bool win = true, bool fs = false)
            => SnapLayout.NcHitTest(Pack(x, y), window, maxBtn, caption, clients, win, fs, max, canResize);

        // 4 edge handles
        Assert.Equal(SnapLayout.HTLEFT, Hit(100, 300));
        Assert.Equal(SnapLayout.HTLEFT, Hit(105, 300));     // inside the 6 px border
        Assert.Equal(SnapLayout.HTRIGHT, Hit(899, 300));
        Assert.Equal(SnapLayout.HTRIGHT, Hit(894, 300));
        Assert.Equal(SnapLayout.HTTOP, Hit(500, 100));
        Assert.Equal(SnapLayout.HTTOP, Hit(500, 105));
        Assert.Equal(SnapLayout.HTBOTTOM, Hit(500, 699));
        Assert.Equal(SnapLayout.HTBOTTOM, Hit(500, 694));
        // 4 corner handles
        Assert.Equal(SnapLayout.HTTOPLEFT, Hit(100, 100));
        Assert.Equal(SnapLayout.HTTOPRIGHT, Hit(899, 100));
        Assert.Equal(SnapLayout.HTBOTTOMLEFT, Hit(100, 699));
        Assert.Equal(SnapLayout.HTBOTTOMRIGHT, Hit(899, 699));
        // just past the border is no longer a resize zone
        Assert.Equal(0, Hit(107, 300));
        Assert.Equal(0, Hit(892, 300));

        // maximize/restore → HTMAXBUTTON (Snap Layouts flyout)
        Assert.Equal(SnapLayout.HTMAXBUTTON, Hit(810, 123));
        // interactive caption buttons → HTCLIENT (never swallowed as caption)
        Assert.Equal(SnapLayout.HTCLIENT, Hit(764, 123));
        Assert.Equal(SnapLayout.HTCLIENT, Hit(878, 123));
        // the empty drag strip → HTCAPTION (native drag, double-click maximize, Aero Snap)
        Assert.Equal(SnapLayout.HTCAPTION, Hit(400, 122));
        // plain client area → 0 (let Avalonia handle it)
        Assert.Equal(0, Hit(500, 400));

        // maximized: no resize edges (caption, max button and client buttons still work)
        Assert.Equal(0, Hit(100, 300, max: true));
        Assert.Equal(SnapLayout.HTMAXBUTTON, Hit(810, 123, max: true));
        Assert.Equal(SnapLayout.HTCAPTION, Hit(400, 122, max: true));
        Assert.Equal(SnapLayout.HTCLIENT, Hit(878, 123, max: true));
        // canResize=false / fullscreen / non-Windows: never a resize handle
        Assert.Equal(0, Hit(100, 300, canResize: false));
        Assert.Equal(0, Hit(100, 300, fs: true));
        Assert.Equal(0, Hit(100, 300, win: false));

        // source: standard resizable frame + DWM rounded corners/shadow + hook wired for every case
        var xaml = Source("src/Solar.Desktop/Views/MainWindow.axaml");
        Assert.Contains("SystemDecorations=\"Full\"", xaml);
        Assert.Contains("CanResize=\"True\"", xaml);
        Assert.Contains("ExtendClientAreaToDecorationsHint=\"True\"", xaml);
        Assert.Contains("ExtendClientAreaChromeHints=\"NoChrome\"", xaml);
        var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.Contains("DwmSetWindowAttribute", main);
        Assert.Contains("ApplyWin11Chrome", main);
        Assert.Contains("DWMWA_WINDOW_CORNER_PREFERENCE", main);
        Assert.Contains("DWMWA_USE_IMMERSIVE_DARK_MODE", main);
        Assert.Contains("WS_THICKFRAME", main);
        Assert.Contains("WS_CAPTION", main);
        Assert.Contains("SnapLayout.NcHitTest(lParam.ToInt64()", main);
        Assert.Contains("HTCAPTION", Source("src/Solar.Core/Services/SnapLayout.cs"));
        Assert.Contains("HTTOPRIGHT", Source("src/Solar.Core/Services/SnapLayout.cs"));
        Assert.Contains("ScreenRectOf(TopBarHost)", main);
        Assert.Contains("ScreenRectOf(b)", main);
    }

    [AvaloniaFact]
    public void MainWindow_IsResizable_HasFullFrame_AndEveryCaptionButtonIsExposed()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        Assert.True(win.CanResize);
        Assert.Equal(760, win.MinWidth);
        Assert.Equal(520, win.MinHeight);
        Assert.NotNull(win.MaximizeButton);
        Assert.NotNull(win.MinimizeButton);
        Assert.NotNull(win.CloseButton);
        Assert.NotNull(win.AnonymousButton);
        Assert.Equal("win11-maximize", win.MaximizeButton!.Tag as string);
        Assert.Equal("win11-min", win.MinimizeButton!.Tag as string);
        Assert.Equal("win11-close", win.CloseButton!.Tag as string);
        // Maximize / restore still swaps the authentic Windows 11 Fluent glyph.
        win.ToggleMaximize();
        Wait(180);
        Assert.Equal(WindowState.Maximized, win.WindowState);
        Assert.Equal("win11-restore", win.MaximizeButton.Tag as string);
        win.ToggleMaximize();
        Wait(180);
        Assert.Equal(WindowState.Normal, win.WindowState);
        Assert.Equal("win11-maximize", win.MaximizeButton.Tag as string);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 4. Keyboard shortcuts */

    [AvaloniaFact]
    public void KeyboardShortcuts_FireThroughTheTunnel_EvenWhileTypingInTheComposer()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var cv = win.ViewAs<ChatView>("chat")!;
        cv.ComposerInput.Focus();
        Wait(120);

        // Plain typing is never hijacked (a bare "K" in the composer does not open the palette).
        win.KeyPress(Key.K, RawInputModifiers.None);
        Wait(80);
        Assert.False(win.ModalOpen);

        // Ctrl+K → command palette; Escape closes it.
        win.KeyPress(Key.K, RawInputModifiers.Control);
        Wait(150);
        Assert.True(win.ModalOpen, "Ctrl+K should open the command palette");
        win.KeyPress(Key.Escape, RawInputModifiers.None);
        Wait(120);
        Assert.False(win.ModalOpen, "Escape should close the command palette");

        // Ctrl+, → Settings.
        win.KeyPress(Key.OemComma, RawInputModifiers.Control);
        Wait(250);
        Assert.Equal("settings", win.Sh.Workspace);

        // 6.1.0 — Ctrl+1..6 → Chat · Explore · Ideas · Tasks · History · Settings.
        win.KeyPress(Key.D2, RawInputModifiers.Control); Wait(200);
        Assert.Equal("explore", win.Sh.Workspace);
        win.KeyPress(Key.D3, RawInputModifiers.Control); Wait(200);
        Assert.Equal("ideas", win.Sh.Workspace);
        win.KeyPress(Key.D4, RawInputModifiers.Control); Wait(200);
        Assert.Equal("tasks", win.Sh.Workspace);
        win.KeyPress(Key.D5, RawInputModifiers.Control); Wait(200);
        Assert.Equal("history", win.Sh.Workspace);
        win.KeyPress(Key.D6, RawInputModifiers.Control); Wait(200);
        Assert.Equal("settings", win.Sh.Workspace);
        win.KeyPress(Key.D1, RawInputModifiers.Control); Wait(250);
        Assert.Equal("chat", win.Sh.Workspace);

        // Ctrl+N → New chat while the composer has focus.
        cv = win.ViewAs<ChatView>("chat")!;
        cv.ComposerInput.Focus();
        Wait(120);
        win.KeyPress(Key.N, RawInputModifiers.Control);
        Wait(250);
        Assert.Equal("chat", win.Sh.Workspace);
        Assert.Null(win.Sh.Data.ActiveChatId);

        // 5.2.0 — Ctrl+B is gone: the sidebar is permanently the floating 64 px rail and the key does nothing.
        Assert.True(win.SidebarVisible);
        Assert.Equal(MainWindow.SidebarRailWidth, win.SidebarColumnWidth);
        win.KeyPress(Key.B, RawInputModifiers.Control);
        Wait(450);
        Assert.Equal(MainWindow.SidebarRailWidth, win.SidebarColumnWidth);
        Assert.True(win.SidebarVisible);

        // Ctrl+Shift+A → Anonymous chat on/off.
        Assert.False(win.Sh.Anonymous);
        win.KeyPress(Key.A, RawInputModifiers.Control | RawInputModifiers.Shift);
        Wait(350);
        Assert.True(win.Sh.Anonymous);
        win.KeyPress(Key.A, RawInputModifiers.Control | RawInputModifiers.Shift);
        Wait(350);
        Assert.False(win.Sh.Anonymous);

        // F11 → full screen and back.
        win.KeyPress(Key.F11, RawInputModifiers.None);
        Wait(180);
        Assert.Equal(WindowState.FullScreen, win.WindowState);
        win.KeyPress(Key.F11, RawInputModifiers.None);
        Wait(180);
        Assert.Equal(WindowState.Normal, win.WindowState);

        // Escape closes the in-app browser.
        win.OpenBrowser("https://example.com/");
        Wait(200);
        Assert.True(win.BrowserOpen);
        win.KeyPress(Key.Escape, RawInputModifiers.None);
        Wait(200);
        Assert.False(win.BrowserOpen);

        // The window registers the handler in the TUNNEL phase on the window root.
        var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.Contains("AddHandler(KeyDownEvent, OnWindowKeyDownTunnel, RoutingStrategies.Tunnel);", main);
        Assert.Contains("\"Ctrl+K\"", main);
        Assert.DoesNotContain("\"Ctrl+B\"", main);
        Assert.Contains("\"Ctrl+Shift+A\"", main);
        Assert.Contains("\"F11\"", main);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 5. Anonymous button in top header */

    [AvaloniaFact]
    public void AnonymousButton_IsIconOnly_InTheTopHeader_NextToMinimize_AndTogglesAnonymousChat()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var anon = win.AnonymousButton;
        Assert.NotNull(anon);
        Assert.Equal("header-anonymous", anon!.Tag as string);
        Assert.Contains("Anonymous chat", ToolTip.GetTip(anon) as string ?? "");

        // icon only — no text label inside
        Assert.IsType<Viewbox>(anon.Content);
        Assert.Empty(Texts(anon));

        // right next to the Windows 11 Minimize button, in the top header cluster
        var cluster = Assert.IsType<StackPanel>(anon.Parent);
        int ia = cluster.Children.IndexOf(anon);
        int im = cluster.Children.IndexOf(win.MinimizeButton!);
        Assert.True(ia >= 0 && im >= 0, "anonymous + minimize in the same header cluster");
        Assert.Equal(im, ia + 1);
        Assert.Equal(Orientation.Horizontal, cluster.Orientation);
        Assert.Contains(anon, Descendants<Button>(win.TopBarContent!));

        // the sidebar no longer carries the Anonymous toggle
        Assert.DoesNotContain("Anonymous", Joined(win.SidebarContent!), StringComparison.OrdinalIgnoreCase);

        // click → anonymous chat on, the button glows coral (#FF6D4D)
        Click(win, anon);
        Wait(350);
        Assert.True(win.Sh.Anonymous);
        Assert.Contains("Anonymous chat", ToolTip.GetTip(win.AnonymousButton!) as string ?? "");
        var activeIcon = Assert.IsType<Viewbox>(win.AnonymousButton!.Content);
        var canvas = Assert.IsType<Canvas>(activeIcon.Child);
        var stroke = canvas.Children.OfType<Avalonia.Controls.Shapes.Path>().First().Stroke;
        Assert.Equal(ColorOf(Palette.Current.Coral), ColorOf(stroke!));
        Assert.Equal(ColorOf(Palette.Current.CoralSoft), ColorOf(win.AnonymousButton.Background!));

        // click again → back to normal chats, tint removed
        Click(win, win.AnonymousButton!);
        Wait(350);
        Assert.False(win.Sh.Anonymous);
        Assert.Equal("Anonymous chat", ToolTip.GetTip(win.AnonymousButton!) as string);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 6. Skeletons everywhere */

    [AvaloniaFact]
    public void ShimmerSkeletons_ExistFor_News_Browser_AiImage_Weather_Search_And_ChatHistory()
    {
        Fresh();
        var win = ShowWindow(1060, 700);

        // Explore (5.2.0): shimmer skeletons for Weather + Market + 6 vertical news cards (no hero)
        win.Navigate("explore");
        Wait(250);
        var nv = win.ViewAs<ExploreView>("explore")!;
        nv.ShowLoadingPreview();
        Wait(200);
        Assert.DoesNotContain(Descendants<Border>(nv), b => (b.Tag as string) == "explore-skeleton-hero");
        foreach (var tag in new[] { "explore-skeleton-weather", "explore-skeleton-market" })
            Assert.Contains(Descendants<Border>(nv), b => (b.Tag as string) == tag);
        Assert.Equal(ExploreView.SkeletonNewsCardCount, Descendants<Border>(nv).Count(b => (b.Tag as string) == "explore-skeleton-news-card"));

        // In-App Browser: page-shaped shimmer skeleton while loading (no network involved)
        win.OpenBrowserPreview(new BrowserPage { Url = "https://example.com/", FinalUrl = "https://example.com/", Title = "Example", Live = true, FetchedAt = DateTime.Now, Bytes = 1024, Blocks = new() { new BrowserBlock { Kind = "text", Text = "Body" } } });
        Wait(120);
        var bv = win.Browser!;
        bv.ShowLoadingPreview("https://example.com/page");
        Wait(80);
        Assert.Contains(Descendants<Border>(bv), b => (b.Tag as string) == "browser-skeleton");
        Assert.True(bv.ProgressVisible);
        win.CloseBrowser();
        Wait(80);

        // Chat: shimmer placeholder for AI image generation
        var cv = win.ViewAs<ChatView>("chat")!;
        cv.ShowLoadingPreview("Creating image…", "Generate an image of a quiet winter morning", kind: "image");
        Wait(200);
        Assert.Contains(Descendants<Border>(cv), b => (b.Tag as string) == "image-skeleton");
        cv.ClearLoadingPreview();
        Wait(120);

        // Chat: compact weather-card skeleton while live Open-Meteo data is fetched
        cv.ShowLoadingPreview("Checking weather…", "What’s the weather in New York?", kind: "weather");
        Wait(200);
        Assert.Contains(Descendants<Border>(cv), b => (b.Tag as string) == "weather-skeleton");
        cv.ClearLoadingPreview();
        Wait(120);

        // Chat: shimmer source rows while searching
        cv.ShowLoadingPreview("Searching web…", "What is the latest AI news?", kind: "search");
        Wait(200);
        Assert.Contains(Descendants<Border>(cv), b => (b.Tag as string) == "sources-skeleton");
        cv.ClearLoadingPreview();
        Wait(120);

        // Chat History (Settings → History): subtle shimmer rows during load/refresh
        var conv = new Conversation { Id = "v46-hist", Title = "A saved chat" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Hello", At = DateTime.Now.AddMinutes(-5) });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.Sh.Save();
        win.Navigate("settings");
        Wait(350);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("history");
        var history = sv.HistoryPanelInstance!;
        Assert.True(history.ShowingSkeleton, "the chat history shows shimmer rows while loading");
        var histList = Assert.IsType<StackPanel>(history.Children[^1]);
        Assert.Equal(4, histList.Children.OfType<Border>().Count(b => (b.Tag as string) == "history-row-skeleton"));
        Wait(420);
        Assert.False(history.ShowingSkeleton);
        Assert.DoesNotContain(histList.Children.OfType<Border>(), b => (b.Tag as string) == "history-row-skeleton");
        Assert.Contains("A saved chat", Joined(history));

        // source guarantees: every skeleton is driven by SolarAnimations.Shimmer
        var chatSrc = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.Contains("BuildImageSkeleton", chatSrc);
        Assert.Contains("BuildWeatherSkeleton", chatSrc);
        Assert.Contains("BuildSourcesSkeleton", chatSrc);
        Assert.Contains("SolarAnimations.Shimmer", chatSrc);
        Assert.Contains("browser-skeleton", Source("src/Solar.Desktop/Views/BrowserView.cs"));
        Assert.Contains("SolarAnimations.Shimmer", Source("src/Solar.Desktop/Views/BrowserView.cs"));
        Assert.Contains("history-row-skeleton", Source("src/Solar.Desktop/Views/HistoryPanel.cs"));
        // 5.0.0 — the History page carries its own shimmer skeleton cards (the sidebar list is gone).
        win.Navigate("history");
        Wait(350);
        var hv = win.ViewAs<HistoryView>("history")!;
        hv.ShowSkeletonPreview();
        Wait(120);
        Assert.Equal(HistoryView.SkeletonRows, Descendants<Border>(hv).Count(b => (b.Tag as string) == "history-skeleton"));
        Assert.Contains("history-skeleton", Source("src/Solar.Desktop/Views/HistoryView.cs"));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 7. Full-width cards & buttons */

    [AvaloniaFact]
    public void CardsAndButtons_FillTheirFullRange_OnSettingsTabsIdeasNewsAndChat()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        win.Navigate("settings");
        Wait(450);
        var sv = win.ViewAs<SettingsView>("settings")!;
        Wait(250);

        // 4.7.0 — the Settings options are a fixed VERTICAL list on the left: all 8 rows have the
        // same width, are stacked top-to-bottom, and sit beside (not above) the page.
        sv.OpenPage("appearance");
        Wait(250);
        var tabs = Descendants<Border>(sv.OptionsBar).Where(b => (b.Tag as string ?? "").StartsWith("settings-tab-") && (b.Tag as string) != "settings-tab-indicator").ToList();
        Assert.Equal(SettingsView.Pages.Length, tabs.Count);
        Assert.Equal(11, tabs.Count); // 5.3.0 — Browser added (Agent + Device in 5.0.0)
        Assert.Single(tabs.Select(t => Math.Round(t.Bounds.Width)).Distinct());
        var ys = tabs.Select(t => (t.TranslatePoint(new Point(0, 0), sv.OptionsBar) ?? new Point(0, 0)).Y).ToList();
        for (int i = 1; i < ys.Count; i++) Assert.True(ys[i] > ys[i - 1] + 10, "settings options stack vertically");
        Assert.All(tabs, t => Assert.True(t.Bounds.Width >= 150, $"option row width {t.Bounds.Width:0}"));
        double tabsRight = (sv.OptionsBar.TranslatePoint(new Point(sv.OptionsBar.Bounds.Width, 0), sv) ?? new Point(0, 0)).X;
        double pageLeft = (sv.PageHost.TranslatePoint(new Point(0, 0), sv) ?? new Point(0, 0)).X;
        Assert.True(tabsRight <= pageLeft + 1, $"vertical options list ends at {tabsRight:0} vs page {pageLeft:0}");

        // The Settings page content fills the full page width.
        var scroll = Descendants<ScrollViewer>(sv.PageHost).First();
        Assert.True(scroll.Bounds.Width >= sv.PageHost.Bounds.Width - 2, $"page scroll {scroll.Bounds.Width:0} vs host {sv.PageHost.Bounds.Width:0}");

        // Chat response card fills the chat column.
        var conv = new Conversation { Id = "v46-fill", Title = "Fill check" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Hello there", At = DateTime.Now.AddMinutes(-1) });
        conv.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "A steady, full-width answer that proves the card spans the whole chat column.", At = DateTime.Now });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.Navigate("chat");
        Wait(350);
        win.OpenConversation("v46-fill");
        Wait(450);
        var cv = win.ViewAs<ChatView>("chat")!;
        var card = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "response-card");
        Assert.NotNull(card);
        Assert.True(card!.Bounds.Width >= cv.Bounds.Width - 60, $"response card {card.Bounds.Width:0} vs chat {cv.Bounds.Width:0}");
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 8. Page jump fixed */

    [AvaloniaFact]
    public void PageJump_IsGone_InPlaceFades_NoSidebarRebuild_NoLateScrollRestore()
    {
        Fresh();
        var win = ShowWindow(1060, 700);

        // Navigating never rebuilds the sidebar — the exact same sidebar element stays in place
        // (so its chat-list scroll position is kept), only the row highlights recolour.
        var sidebarBefore = win.SidebarContent;
        Assert.NotNull(sidebarBefore);
        win.Navigate("explore");
        Wait(200);
        win.Navigate("tasks");
        Wait(200);
        Assert.Same(sidebarBefore, win.SidebarContent);
        var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.DoesNotContain("if (changed || force) BuildSidebar();", main);
        Assert.Contains("UpdateSidebarActive();", main);

        // 6.1.0 — workspace switches use the spring-eased page-enter (soft opacity + subtle 10 px
        // settle over 340 ms, zero jitter); once settled the page carries no transform at full opacity.
        Wait(520);
        Assert.Null(win.CurrentView!.RenderTransform);
        Assert.Equal(1, win.CurrentView!.Opacity, 2);

        // Settings: a new tab opens at the top in the same frame (no delayed scroll restore);
        // the page content never carries a transform after switching tabs.
        win.Navigate("settings");
        Wait(450);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("connectors");
        Wait(50);
        var scroll = Descendants<ScrollViewer>(sv.PageHost).First();
        Assert.Equal(0, scroll.Offset.Y, 1);
        Assert.Null(sv.PageHost.RenderTransform);
        sv.OpenPage("appearance");
        Wait(50);
        scroll = Descendants<ScrollViewer>(sv.PageHost).First();
        Assert.Equal(0, scroll.Offset.Y, 1);
        Assert.Null(sv.PageHost.RenderTransform);
        var settingsSrc = Source("src/Solar.Desktop/Views/SettingsView.cs");
        Assert.Contains("SolarAnimations.FadeIn(_pageHost", settingsSrc);
        Assert.DoesNotContain("_scrollMemory", settingsSrc);
        Assert.DoesNotContain("Dispatcher.UIThread.Post(() => { try { _pageScroll.Offset", settingsSrc);

        // Streaming follows only when the reader is at the bottom (AutoScrollToEnd).
        var chatSrc = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.Contains("AutoScrollToEnd()", chatSrc);
        Assert.Contains("if (gap <= 160) ScrollToEnd();", chatSrc);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 9. Strictly ONE sidebar */

    [AvaloniaFact]
    public void Sidebar_ExistsExactlyOnce_InTheWholeVisualTree_AfterEveryAction()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        void AssertOne(string stage)
        {
            Assert.Equal(1, win.SidebarElementCount);
            Assert.Equal(1, Descendants<Control>(win).Count(c => (c.Tag as string) == "solar-sidebar"));
        }
        AssertOne("startup");
        foreach (var ws in new[] { "explore", "tasks", "history", "settings", "chat" })
        {
            win.Navigate(ws);
            Wait(200);
            AssertOne("navigate " + ws);
        }
        // 5.2.0 — the rail is locked: navigating, rebuilding and the theme toggle never duplicate it.
        Assert.Equal(MainWindow.SidebarRailWidth, win.SidebarColumnWidth);
        Assert.True(win.SidebarMinimized);
        win.ToggleTheme();
        Wait(450);
        AssertOne("theme toggled");
        win.ToggleTheme();
        Wait(450);
        AssertOne("theme back");
        win.Sh.ToggleAnonymous();
        Wait(450);
        AssertOne("anonymous on");
        win.Sh.ToggleAnonymous();
        Wait(450);
        AssertOne("anonymous off");
        win.RebuildAll();
        Wait(450);
        AssertOne("RebuildAll");
        // The XAML declares exactly one SidebarHost.
        var xaml = Source("src/Solar.Desktop/Views/MainWindow.axaml");
        Assert.Equal(1, xaml.Split("x:Name=\"SidebarHost\"").Length - 1);
        Assert.Contains("ClipToBounds=\"True\"", xaml);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 10. AI image generation */

    [Fact]
    public async Task ImageEngine_LogsEveryFailureToImageGenLog_WithPerRouteDiagnostics()
    {
        Fresh();
        var handler = new FakeHandler(_ => new HttpResponseMessage(HttpStatusCode.InternalServerError));
        var engine = new ImageEngine(handler) { TotalBudgetMs = 20_000 };
        var res = await engine.GenerateAsync("draw a cat astronaut");
        Assert.False(res.Ok);
        Assert.Equal("unavailable", res.Error);

        // Every route was tried and recorded with a concise reason.
        Assert.NotEmpty(engine.LastDiagnostics);
        var summary = engine.LastFailureSummary;
        Assert.Contains("hf", summary);
        Assert.Contains("ovh", summary);
        Assert.Contains("pollinations", summary);
        Assert.Contains("raphael", summary);
        Assert.Contains("nebula", summary);

        // %LOCALAPPDATA%\Solar\image-gen.log receives the diagnostics.
        Assert.EndsWith("image-gen.log", ImageEngine.LogPath);
        Assert.True(File.Exists(ImageEngine.LogPath), "image-gen.log should exist: " + ImageEngine.LogPath);
        var log = File.ReadAllText(ImageEngine.LogPath);
        Assert.Contains("start ·", log);
        Assert.Contains("result: FAILED", log);
        Assert.Contains("ovh: failed", log);

        // No route silently swallows failures: each route sets a reason note.
        var src = Source("src/Solar.Core/Services/ImageEngine.cs");
        Assert.Contains("image-gen.log", src);
        Assert.Contains("LastFailureSummary", src);
        Assert.Contains("LastDiagnostics", src);
        Assert.Contains("for (int attempt = 1; attempt <= 2; attempt++)", src);   // Pollinations retry
        Assert.Contains("\"hf:zimage\"", src);                                     // per-Space cooldown keys
        Assert.Contains("\"hf:tongyi\"", src);
        Assert.Equal(5, ImageEngine.Routes.Length);
    }

    [AvaloniaFact]
    public void Chat_ImageFailure_ShowsConciseErrorAndRetryButton_NeverSilent()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var conv = new Conversation { Id = "v46-imgfail", Title = "Image fail" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Generate an image of a red fox in snow", At = DateTime.Now.AddMinutes(-1) });
        conv.Messages.Add(new ChatMessage
        {
            Role = ChatRole.Assistant, At = DateTime.Now,
            Content = "I couldn’t create that image right now. Press **Retry** to try again.",
            ArtKind = "image-failed",
            ArtError = ChatView.ImageFailureMessage("hf: quota · ovh: timeout"),
        });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.Navigate("chat");
        Wait(350);
        win.OpenConversation("v46-imgfail");
        Wait(500);
        var cv = win.ViewAs<ChatView>("chat")!;
        var failedCard = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "image-failed-card");
        Assert.NotNull(failedCard);
        var text = Joined(failedCard!);
        Assert.Contains("Image not created", text);
        Assert.Contains("hf: quota", text);
        Assert.Contains("ovh: timeout", text);
        Assert.Contains("image-gen.log", text);
        var retry = Descendants<Button>(failedCard!).FirstOrDefault(b => (b.Tag as string) == "image-retry");
        Assert.NotNull(retry);
        Assert.Contains("Retry", Joined(retry!));
        var chatSrc = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.Contains("assistant.ArtError = ImageFailureMessage(Sh.Image.LastFailureSummary);", chatSrc);
        Assert.Contains("ChatView.ImageGeneration", chatSrc);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 11. News card → official site, no summary */

    [AvaloniaFact]
    public void NewsCard_Click_OpensTheOfficialSiteDirectly_WithNoSummaryText_AndNoPromptOrReader()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var article = new NewsArticle
        {
            Id = "v46-n1", Publisher = "Solar Daily", Title = "Official site story headline for the browser check",
            Summary = "SUMMARY-TEXT-MUST-NOT-APPEAR anywhere on the card or before the site.",
            Url = "https://news.test/story/official-1", Category = "top", Region = "global",
            Published = DateTime.Now.AddHours(-1), Domain = "news.test", FeedId = "solar-daily",
        };
        var batch = new NewsBatch(new List<NewsArticle> { article }, 1, 1,
            new() { (new FeedDef("solar-daily", "Solar Daily", "Solar Daily", "news.test", "https://news.test/rss", "top", "global", "", "en", true), 1) },
            DateTime.Now, true);
        win.Sh.SeededNews = batch;
        win.Navigate("explore");
        Wait(450);
        var nv = win.ViewAs<ExploreView>("explore")!;
        nv.Seed(batch);
        Wait(450);

        var viewText = Joined(nv);
        Assert.Contains(article.Title, viewText);
        Assert.DoesNotContain("SUMMARY-TEXT-MUST-NOT-APPEAR", viewText);
        Assert.DoesNotContain("Read in Solar", viewText);
        Assert.DoesNotContain(Buttons(nv), b => Joined(b).Contains("Read in Solar"));

        var title = Descendants<TextBlock>(nv).First(t => t.Text == article.Title);
        Click(win, title);
        Wait(250);

        // The In-App Browser is open on the OFFICIAL URL — with no permission prompt and no summary panel.
        Assert.True(win.BrowserOpen);
        Assert.NotNull(win.Browser);
        Assert.Equal("https://news.test/story/official-1", win.Browser!.CurrentUrl);
        Assert.Equal("https://news.test/story/official-1", win.Browser.UrlBar.Text);
        var browserText = Joined(win.Browser);
        Assert.DoesNotContain("Open this page?", browserText);
        Assert.DoesNotContain("SUMMARY-TEXT-MUST-NOT-APPEAR", browserText);

        // Native reader fallback never prints the page's meta description (summary) either.
        var page = new BrowserPage
        {
            Url = "https://news.test/story/official-1", FinalUrl = "https://news.test/story/official-1",
            Title = "Official page title", Description = "META-DESCRIPTION-SUMMARY-SHOULD-BE-HIDDEN",
            Live = true, FetchedAt = DateTime.Now, Bytes = 2048,
            Blocks = new List<BrowserBlock> { new() { Kind = "text", Text = "The official page body text." } },
        };
        win.OpenBrowserPreview(page);
        Wait(250);
        var previewText = Joined(win.Browser!);
        Assert.Contains("Official page title", previewText);
        Assert.Contains("The official page body text.", previewText);
        Assert.DoesNotContain("META-DESCRIPTION-SUMMARY-SHOULD-BE-HIDDEN", previewText);
        win.CloseBrowser();
        Wait(100);

        // Source: no reader path, no summary snippet, official open paths wired.
        var newsSrc = Source("src/Solar.Desktop/Views/ExploreView.cs");
        Assert.DoesNotContain("OpenReader", newsSrc);
        Assert.DoesNotContain("RenderReader", newsSrc);
        Assert.DoesNotContain("Read in Solar", newsSrc);
        Assert.Contains("Win.OpenBrowserOfficial(url)", newsSrc);
        Assert.DoesNotContain("TextUtil.Truncate(a.Summary", newsSrc);
        var browserSrc = Source("src/Solar.Desktop/Views/BrowserView.cs");
        Assert.DoesNotContain("page.Description", browserSrc);
        Assert.Contains("OpenOfficial", browserSrc);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 12. Desktop intro video (removed in 5.0.0) */

    [Fact]
    public void DesktopIntroReel_IsRemoved_In4_9_0_ReplacedByNativeWelcomeScreen()
    {
        // 5.0.0 — the motion video, its poster, its WebView2 host and its generator script are gone.
        Assert.False(File.Exists(Path.Combine(RepoRoot, "src", "Solar.Desktop", "Assets", "solar-intro.mp4")));
        Assert.False(File.Exists(Path.Combine(RepoRoot, "src", "Solar.Desktop", "Assets", "solar-intro-poster.jpg")));
        Assert.False(File.Exists(Path.Combine(RepoRoot, "src", "Solar.Desktop", "Views", "IntroVideoHost.cs")));
        Assert.False(File.Exists(Path.Combine(RepoRoot, "src", "Solar.Desktop", "Views", "IntroVideoOverlay.cs")));
        Assert.False(File.Exists(Path.Combine(RepoRoot, "make_desktop_intro.py")));
        // The native Android-style Welcome screen took its place.
        Assert.True(File.Exists(Path.Combine(RepoRoot, "src", "Solar.Desktop", "Views", "WelcomeOverlay.cs")));
        Assert.Contains("WelcomeOverlay", Source("src/Solar.Desktop/Views/MainWindow.axaml.cs"));
        Assert.DoesNotContain("IntroVideoOverlay", Source("src/Solar.Desktop/Views/MainWindow.axaml.cs"));
    }

    private static int IndexOfFrom(byte[] haystack, byte[] needle, int start)
    {
        for (int i = start; i <= haystack.Length - needle.Length; i++)
        {
            bool ok = true;
            for (int j = 0; j < needle.Length; j++) if (haystack[i + j] != needle[j]) { ok = false; break; }
            if (ok) return i;
        }
        return -1;
    }

    private static int IndexOf(byte[] haystack, byte[] needle)
    {
        for (int i = 0; i <= haystack.Length - needle.Length; i++)
        {
            bool ok = true;
            for (int j = 0; j < needle.Length; j++) if (haystack[i + j] != needle[j]) { ok = false; break; }
            if (ok) return i;
        }
        return -1;
    }

    private static uint ReadU32(byte[] b, int i) => (uint)((b[i] << 24) | (b[i + 1] << 16) | (b[i + 2] << 8) | b[i + 3]);

    /* ================================================================== 13. Version 4.7.0 */

    [Fact]
    public void Version_Is4_6_0_Everywhere()
    {
        Assert.Equal("6.1.0", AppInfo.Version);
        Assert.Equal("6.1.0.0", AppInfo.VersionQuad);
        Assert.Equal("Solar-Setup-6.1.0.exe", AppInfo.SetupName);
        Assert.Equal("Solar-Setup-6.1.0", Source("src/Solar.Setup/Solar.Setup.csproj").Split("<AssemblyName>")[1].Split("</AssemblyName>")[0]);
        Assert.Contains("<Version>6.1.0</Version>", Source("src/Solar.Desktop/Solar.Desktop.csproj"));
        Assert.Contains("<Version>6.1.0</Version>", Source("src/Solar.Core/Solar.Core.csproj"));
        Assert.Contains("avares://Solar-Setup-6.1.0/", Source("src/Solar.Setup/Views/SetupWindow.axaml"));
        Assert.Contains("6.1.0", Source("NOTES.md"));
    }
}
