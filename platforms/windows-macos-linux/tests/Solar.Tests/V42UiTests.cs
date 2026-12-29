using System.Net;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Text;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Headless;
using Avalonia.Headless.XUnit;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Media.Imaging;
using Avalonia.Threading;
using Avalonia.VisualTree;
using Solar.Core;
using Solar.Core.Data;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Services;
using Solar.Desktop.Theme;
using Solar.Desktop.Views;
using SkiaSharp;
using Xunit;

namespace Solar.Tests;

/// <summary>
/// Solar 4.2.0 acceptance tests — the 5 exact requests from Mohammed:
///  1. Settings options bar locked directly below the "Settings" title (never moves between tabs).
///  2. Real In-App Browser (WebView2 on Windows, native reader fallback) with editable URL bar;
///     every link from Chat, Sources · N and News opens inside Solar.
///  3. Full-width, large, spacious Chat response cards.
///  4. Real AI raster image generation — SVG generation completely removed.
///  5. Real Windows 11 Snap Layouts support (WM_NCHITTEST → HTMAXBUTTON, WM_GETMINMAXINFO math).
/// </summary>
public class V42UiTests
{
    private static string Fresh()
    {
        var dir = TestEnv.TempDir("v42ui");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        TestEnv.MarkIntroSeen(dir);
        NewsMedia.Reset();
        return dir;
    }

    private static string InlineText(Avalonia.Controls.Documents.InlineCollection? inlines)
    {
        if (inlines is null || inlines.Count == 0) return "";
        var sb = new StringBuilder();
        foreach (var inl in inlines)
        {
            switch (inl)
            {
                case Avalonia.Controls.Documents.Run r: sb.Append(r.Text); break;
                case Avalonia.Controls.Documents.Span sp: sb.Append(InlineText(sp.Inlines)); break;
                case Avalonia.Controls.Documents.InlineUIContainer ic:
                    if (ic.Child is TextBlock ct) sb.Append(ct.Text);
                    else if (ic.Child is ContentControl ccc && ccc.Content is string cs) sb.Append(cs);
                    break;
            }
        }
        return sb.ToString();
    }

    private static List<string> Texts(Visual root)
    {
        var list = new List<string>();
        void Walk(Visual v)
        {
            if (v is TextBlock tb)
            {
                if (!string.IsNullOrEmpty(tb.Text)) list.Add(tb.Text);
                var it = InlineText(tb.Inlines);
                if (!string.IsNullOrEmpty(it)) list.Add(it);
            }
            foreach (var c in v.GetVisualChildren()) Walk(c);
        }
        Walk(root);
        return list;
    }

    private static string Joined(Visual root) => string.Join("\n", Texts(root));

    private static List<Button> Buttons(Visual root)
    {
        var list = new List<Button>();
        void Walk(Visual v)
        {
            if (v is Button b) list.Add(b);
            foreach (var c in v.GetVisualChildren()) Walk(c);
        }
        Walk(root);
        return list;
    }

    private static List<string> ButtonTexts(Visual root)
    {
        var texts = new List<string>();
        foreach (var b in Buttons(root))
        {
            if (b.Content is string s && !string.IsNullOrWhiteSpace(s)) texts.Add(s.Trim());
            foreach (var t in Texts(b)) texts.Add(t.Trim());
        }
        return texts;
    }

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

    private static void Wait(int ms)
    {
        var sw = System.Diagnostics.Stopwatch.StartNew();
        do { Dispatcher.UIThread.RunJobs(); Thread.Sleep(10); } while (sw.ElapsedMilliseconds < ms);
        Dispatcher.UIThread.RunJobs();
    }

    private static void WaitIdle() => Wait(450);

    private static string Source(string relative) => File.ReadAllText(Path.Combine(TestEnv.Root, relative));

    private static string Between(string text, string start, string end)
    {
        int a = text.IndexOf(start, StringComparison.Ordinal);
        Assert.True(a >= 0, $"marker not found: {start}");
        int b = text.IndexOf(end, a, StringComparison.Ordinal);
        Assert.True(b > a, $"marker not found: {end}");
        return text[a..b];
    }

    private static void Click(Window win, Visual target)
    {
        var pt = target.TranslatePoint(new Point(target.Bounds.Width / 2, target.Bounds.Height / 2), win);
        Assert.NotNull(pt);
        win.MouseDown(pt!.Value, MouseButton.Left, RawInputModifiers.None);
        win.MouseUp(pt.Value, MouseButton.Left, RawInputModifiers.None);
        Wait(200);
    }

    private static byte[] ImageBytes(int w, int h, SKEncodedImageFormat fmt)
    {
        using var bmp = new SKBitmap(w, h);
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                bmp.SetPixel(x, y, new SKColor((byte)(x * 255 / Math.Max(1, w - 1)), (byte)(y * 255 / Math.Max(1, h - 1)), (byte)((x + y) % 256)));
        using var img = SKImage.FromBitmap(bmp);
        using var data = img.Encode(fmt, 88);
        return data.ToArray();
    }

    private static HttpResponseMessage BytesResponse(byte[] bytes, string mime)
    {
        return new HttpResponseMessage(HttpStatusCode.OK)
        {
            Content = new ByteArrayContent(bytes) { Headers = { ContentType = new MediaTypeHeaderValue(mime) } },
        };
    }

    /* ================================================================== 1. Settings options bar locked */

    [AvaloniaFact]
    public void Settings_OptionsList_IsAVerticalFixedLeftList_AndNeverMovesBetweenCategories()
    {
        Fresh();
        var win = new MainWindow { Width = 1440, Height = 900 };
        win.Show();
        WaitIdle();
        win.Navigate("settings");
        WaitIdle();
        var sv = win.ViewAs<SettingsView>("settings")!;
        var bar = sv.OptionsBar;
        var title = sv.SettingsTitle;

        // 4.7.0 — the options are a VERTICAL list (not horizontal tabs).
        Assert.Equal(11, sv.VisibleTabCount); // 5.3.0 — Browser added (Agent + Device in 5.0.0)
        Assert.True(sv.OptionsAreVertical);
        Assert.Equal(Orientation.Vertical, sv.OptionsListOrientation);
        var tabRow = Descendants<StackPanel>(bar).FirstOrDefault(sp => sp.Orientation == Orientation.Vertical && sp.Children.Count == SettingsView.Pages.Length);
        Assert.NotNull(tabRow);
        foreach (var page in SettingsView.Pages)
            Assert.Contains(Descendants<Border>(bar), b => (b.Tag as string) == "settings-tab-" + page.Key);

        // Fixed on the left of the page host: title spans the top (row 0); body row 1 holds the
        // options list (col 0) and the page host (col 1).
        var titleHost = Descendants<Border>(sv).First(b => (b.Tag as string) == "settings-title");
        var barHost = Descendants<Border>(sv).First(b => (b.Tag as string) == "settings-options-bar");
        Assert.Equal(0, Grid.GetRow(titleHost));
        Assert.Same(barHost, bar);
        Assert.Equal(0, Grid.GetColumn(barHost));
        Assert.Equal(1, Grid.GetColumn(sv.PageHost));
        Assert.Contains("Settings", Joined(title));

        var tabs = Descendants<Border>(bar).Where(b => (b.Tag as string ?? "").StartsWith("settings-tab-") && (b.Tag as string) != "settings-tab-indicator").ToList();
        Assert.Equal(11, tabs.Count); // 5.3.0 — Browser added (Agent + Device in 5.0.0)
        // stacked vertically: every next row starts lower; same left edge and same full width.
        var ys = tabs.Select(t => (t.TranslatePoint(new Point(0, 0), win) ?? new Point(0, 0)).Y).ToList();
        var xs = tabs.Select(t => (t.TranslatePoint(new Point(0, 0), win) ?? new Point(0, 0)).X).ToList();
        for (int i = 1; i < ys.Count; i++) Assert.True(ys[i] > ys[i - 1] + 10, $"settings option {i} is not below option {i - 1}");
        Assert.Single(xs.Select(x => Math.Round(x)).Distinct());
        Assert.Single(tabs.Select(t => Math.Round(t.Bounds.Width)).Distinct());
        Assert.True(tabs[0].Bounds.Width >= 150, $"option row width {tabs[0].Bounds.Width:0}");
        // the list sits to the LEFT of the page host
        var barRight = (bar.TranslatePoint(new Point(bar.Bounds.Width, 0), win) ?? new Point(0, 0)).X;
        var pageLeft = (sv.PageHost.TranslatePoint(new Point(0, 0), win) ?? new Point(0, 0)).X;
        Assert.True(barRight <= pageLeft + 1, $"options list ends at {barRight:0} vs page {pageLeft:0}");

        // Switch through every category: before, mid-transition and after, the title and the
        // vertical options list keep the exact same position and carry no render transform.
        var positions = new List<(double TitleX, double TitleY, double BarX, double BarY, double BarW, double BarH)>();
        foreach (var tab in new[] { "appearance", "voice", "history", "connectors", "memory", "privacy", "data", "about", "appearance", "history", "connectors" })
        {
            sv.OpenPage(tab);
            Wait(70); // mid-transition
            Assert.Null(bar.RenderTransform);
            Assert.Null(title.RenderTransform);
            var midTitle = title.TranslatePoint(new Point(0, 0), win)!.Value;
            var midBar = bar.TranslatePoint(new Point(0, 0), win)!.Value;
            Wait(360);
            Assert.Null(bar.RenderTransform);
            Assert.Null(title.RenderTransform);
            var t = title.TranslatePoint(new Point(0, 0), win)!.Value;
            var b = bar.TranslatePoint(new Point(0, 0), win)!.Value;
            Assert.Equal(midTitle.X, t.X, 2);
            Assert.Equal(midTitle.Y, t.Y, 2);
            Assert.Equal(midBar.X, b.X, 2);
            Assert.Equal(midBar.Y, b.Y, 2);
            positions.Add((t.X, t.Y, b.X, b.Y, bar.Bounds.Width, bar.Bounds.Height));
        }
        Assert.Single(positions.Select(p => Math.Round(p.TitleX, 1)).Distinct());
        Assert.Single(positions.Select(p => Math.Round(p.TitleY, 1)).Distinct());
        Assert.Single(positions.Select(p => Math.Round(p.BarX, 1)).Distinct());
        Assert.Single(positions.Select(p => Math.Round(p.BarY, 1)).Distinct());
        Assert.Single(positions.Select(p => Math.Round(p.BarW, 1)).Distinct());
        Assert.Single(positions.Select(p => Math.Round(p.BarH, 1)).Distinct());
        Assert.True(bar.Bounds.Height > 250 && bar.Bounds.Width < 260, $"vertical options list {bar.Bounds.Width:0}×{bar.Bounds.Height:0}");
        Assert.Equal("connectors", sv.CurrentPage);

        // 5.0.0 — the rows stay transparent; ONE shared sliding soft-coral pill + coral indicator
        // bar (motion-primitives.com AnimatedBackground) rides behind the active row, zero outline.
        var active = tabs.First(t => (t.Tag as string) == "settings-tab-connectors");
        Assert.Equal(Colors.Transparent, ((ISolidColorBrush)active.Background!).Color);
        Assert.Equal(0, active.BorderThickness.Top);
        var pill = Assert.IsType<Border>(sv.SlidingPill);
        Assert.Equal("settings-sliding-pill", pill.Tag as string);
        Assert.Equal(((ISolidColorBrush)Palette.Current.CoralSoft).Color, ((ISolidColorBrush)pill.Background!).Color);
        var indicator = Assert.IsType<Border>(sv.TabIndicator);
        Assert.Equal("settings-tab-indicator", indicator.Tag as string);
        Assert.Equal(((ISolidColorBrush)Palette.Current.Coral).Color, ((ISolidColorBrush)indicator.Background!).Color);
        // the sliding pill landed exactly on the active Connectors row.
        var activeY = active.TranslatePoint(new Point(0, 0), bar)!.Value.Y;
        Assert.True(Math.Abs(sv.SlidingPillY - activeY) <= 1.5, $"sliding pill Y {sv.SlidingPillY:0.0} vs connectors row {activeY:0.0}");
        Assert.True(Math.Abs(sv.SlidingPillWidth - active.Bounds.Width) <= 1.5, "sliding pill spans the active row width");
        var inactive = tabs.First(t => (t.Tag as string) == "settings-tab-appearance");
        Assert.Equal(Colors.Transparent, ((ISolidColorBrush)inactive.Background!).Color);

        // Only the page content is animated (the page host is the animated element)
        var src = Source("src/Solar.Desktop/Views/SettingsView.cs");
        Assert.Contains("settings-options-bar", src);
        Assert.Contains("Orientation.Vertical", src);
        Assert.Contains("SolarAnimations.FadeIn(_pageHost", src);
        Assert.DoesNotContain("SlideIn(_pageHost", src);
        Assert.DoesNotContain("UpdateTabIndicator", src);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. In-App Browser */

    [AvaloniaFact]
    public void Browser_HasEditableUrlBar_AllToolbarControls_AndFallsBackToNativeReaderOnLinux()
    {
        Fresh();
        var win = new MainWindow { Width = 1440, Height = 900 };
        win.Show();
        WaitIdle();

        var page = BrowserEngine.ParseHtml("<html><head><title>Example page</title></head><body><h1>Hello Solar</h1><p>Body text.</p></body></html>", "https://example.com/page");
        page.FinalUrl = "https://example.com/page";
        page.Live = true;
        page.Bytes = 4321;
        win.OpenBrowserPreview(page);
        Wait(450);
        Assert.True(win.BrowserOpen);
        var bv = win.Browser!;

        // Headless/Linux never has WebView2 — the native block reader renders cleanly
        if (!OperatingSystem.IsWindows())
        {
            Assert.False(BrowserView.WebView2HostSupportedHere);
            Assert.False(bv.UsingWebView2);
            Assert.Equal("native", bv.EngineMode);
        }
        Assert.Contains("Hello Solar", Joined(bv));

        // Editable URL/search bar (real TextBox) shows the page address
        Assert.Same(bv.UrlBar, Descendants<TextBox>(bv).First(t => (t.Tag as string) == "browser-address-bar"));
        Assert.Equal("https://example.com/page", bv.UrlBar.Text);
        Assert.Contains(Descendants<Border>(bv), b => (b.Tag as string) == "browser-url-pill");

        // Full toolbar: Close, Back, Forward, Refresh/Stop, Copy link, Open externally
        var tags = Buttons(bv).Select(b => b.Tag as string).Where(t => t is not null).ToList();
        foreach (var expected in new[] { "k-close_square_linear", "k-arrow_left_linear", "browser-forward", "i-refresh", "browser-copy-link", "browser-open-external" })
            Assert.Contains(expected, tags);
        Assert.Contains(Buttons(bv), b => ToolTip.GetTip(b) as string == "Copy link");
        Assert.Contains(Buttons(bv), b => ToolTip.GetTip(b) as string == "Open externally");

        // Loading progress bar exists, hidden at rest; Refresh ⇄ Stop toggles while loading
        Assert.NotNull(bv.ProgressBar);
        Assert.False(bv.ProgressVisible);
        bv.PreviewLoadingState(true);
        Assert.True(bv.ProgressVisible);
        Assert.True(bv.IsLoading);
        Assert.Equal("i-stop", bv.RefreshStopButton.Tag as string);
        Assert.Equal("Stop loading", ToolTip.GetTip(bv.RefreshStopButton));
        bv.RefreshOrStop(); // stops (no network)
        Wait(60);
        Assert.False(bv.IsLoading);
        Assert.False(bv.ProgressVisible);
        Assert.Equal("i-refresh", bv.RefreshStopButton.Tag as string);
        Assert.Equal("Refresh", ToolTip.GetTip(bv.RefreshStopButton));

        // Typing any URL or search terms + Enter (SubmitAddress) navigates inside the in-app browser
        // (browser.confirm is on by default → an Allow once card shows instead of any network fetch)
        bv.UrlBar.Text = "example.org/next";
        bv.SubmitAddress();
        Wait(120);
        Assert.Equal("https://example.org/next", bv.CurrentUrl);
        Assert.Equal("https://example.org/next", bv.UrlBar.Text);
        Assert.Contains("Open this page?", Joined(bv));

        bv.UrlBar.Text = "cats";
        bv.SubmitAddress();
        Wait(120);
        Assert.Contains("google.com/search", bv.CurrentUrl);
        Assert.Contains("cats", bv.CurrentUrl);

        // Back returns to the previous in-app page
        bv.PreviewLoadingState(false);
        bv.GoBack();
        Wait(120);
        Assert.Equal("https://example.org/next", bv.CurrentUrl);

        // The browser engine still exposes the real WebView2 path on Windows and falls back cleanly
        var browserSrc = Source("src/Solar.Desktop/Views/BrowserView.cs");
        Assert.Contains("Microsoft.Web.WebView2", File.ReadAllText(Path.Combine(TestEnv.Root, "src", "Solar.Desktop", "Solar.Desktop.csproj")));
        Assert.Contains("new WebView2Host", browserSrc);
        Assert.Contains("EnsureWebView2Async", browserSrc);
        Assert.Contains("await LoadAsync(normalized, false)", browserSrc);      // fallback to native reader
        Assert.Contains("OperatingSystem.IsWindows()", browserSrc);
        Assert.Contains("SubmitAddress", browserSrc);
        Assert.Contains("Open externally", browserSrc);
        var hostSrc = Source("src/Solar.Desktop/Views/WebView2Host.cs");
        Assert.Contains("NativeControlHost", hostSrc);
        Assert.Contains("CoreWebView2Environment.CreateAsync", hostSrc);
        Assert.Contains("CreateCoreWebView2ControllerAsync", hostSrc);
        Assert.Contains("CreateWindowExW", hostSrc);
        Assert.Contains("NewWindowRequested", hostSrc);
        Assert.Contains("OperatingSystem.IsWindows()", hostSrc);
        Assert.Contains("WebView2RuntimeNotFoundException", hostSrc);

        win.CloseBrowser();
        Wait(100);
        Assert.False(win.BrowserOpen);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [AvaloniaFact]
    public void Links_FromChat_SourcesAndNews_AllOpenInsideTheInAppBrowser()
    {
        Fresh();
        var win = new MainWindow { Width = 1440, Height = 900 };
        win.Show();
        WaitIdle();

        // --- Chat: markdown links and bare URLs open in Solar's in-app browser
        var conv = new Conversation { Id = "links-chat", Title = "Link test" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Read the docs", At = DateTime.Now.AddMinutes(-2) });
        conv.Messages.Add(new ChatMessage
        {
            Role = ChatRole.Assistant, At = DateTime.Now.AddMinutes(-1),
            Content = "Read more at [Solar docs](https://example.com/docs) and visit https://example.org/plain for details.",
        });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("links-chat");
        Wait(700);
        var mdLink = Descendants<TextBlock>(win.CurrentView!).FirstOrDefault(t => t.Text == "Solar docs");
        Assert.NotNull(mdLink);
        Assert.NotNull(mdLink!.Cursor);
        Click(win, mdLink);
        Assert.True(win.BrowserOpen);
        Assert.Equal("https://example.com/docs", win.Browser!.CurrentUrl);
        win.CloseBrowser();
        Wait(150);

        var bareLink = Descendants<TextBlock>(win.CurrentView!).FirstOrDefault(t => t.Text == "https://example.org/plain");
        Assert.NotNull(bareLink);
        Click(win, bareLink!);
        Assert.True(win.BrowserOpen);
        Assert.Equal("https://example.org/plain", win.Browser!.CurrentUrl);
        win.CloseBrowser();
        Wait(150);

        // --- Advanced Search Sources · N: clicking a source opens the in-app browser
        var srcChat = new Conversation { Id = "src-chat", Title = "Sources test" };
        srcChat.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Latest climate news", At = DateTime.Now.AddMinutes(-2) });
        srcChat.Messages.Add(new ChatMessage
        {
            Role = ChatRole.Assistant, Content = "Here is what I found.", At = DateTime.Now.AddMinutes(-1),
            Sources = new()
            {
                new SourceRef { Title = "Global climate framework agreed", Url = "https://www.bbc.com/news/climate", Publisher = "BBC", Domain = "bbc.com" },
            },
        });
        win.Sh.Data.Conversations.Insert(0, srcChat);
        win.OpenConversation("src-chat");
        Wait(600);
        var cv = win.ViewAs<ChatView>("chat")!;
        cv.ExpandSources(srcChat.Messages[1].Id);
        Wait(350);
        var sourceItem = Descendants<Border>(win.CurrentView!).FirstOrDefault(b => (ToolTip.GetTip(b) as string ?? "").Contains("https://www.bbc.com/news/climate"));
        Assert.NotNull(sourceItem);
        Click(win, sourceItem!);
        Assert.True(win.BrowserOpen);
        Assert.Equal("https://www.bbc.com/news/climate", win.Browser!.CurrentUrl);
        win.CloseBrowser();
        Wait(150);

        // --- News: clicking an article card opens the in-app browser (never an external browser)
        var article = new NewsArticle
        {
            Id = "local-1", Publisher = "Solar Daily", Title = "A local test headline for the in-app browser",
            Summary = "Summary of the test story.", Url = "https://news.test/story/local-1", Category = "top", Region = "global",
            Published = DateTime.Now.AddHours(-1), Domain = "news.test", FeedId = "solar-daily",
        };
        var batch = new NewsBatch(new List<NewsArticle> { article }, 1, 1,
            new() { (new FeedDef("solar-daily", "Solar Daily", "Solar Daily", "news.test", "https://news.test/rss", "top", "global", "", "en", true), 1) },
            DateTime.Now, true);
        win.Navigate("explore");
        Wait(300);
        var nv = win.ViewAs<ExploreView>("explore")!;
        nv.Seed(batch);
        Wait(500);
        var newsTitle = Descendants<TextBlock>(win.CurrentView!).FirstOrDefault(t => t.Text == article.Title);
        Assert.NotNull(newsTitle);
        // 5.2.0 — the news cards live in the third section (below Weather + Market): scroll them into view
        var exScroll = Descendants<ScrollViewer>(nv).FirstOrDefault(s => (s.Tag as string) == "explore-scroll");
        if (exScroll is not null)
        {
            var sp = newsTitle!.TranslatePoint(new Point(0, 0), (Visual)exScroll.Content!);
            if (sp is not null) { exScroll.Offset = new Vector(0, Math.Max(0, sp.Value.Y - 140)); Wait(350); }
        }
        Click(win, newsTitle!);
        Assert.True(win.BrowserOpen);
        Assert.Equal("https://news.test/story/local-1", win.Browser!.CurrentUrl);

        // The only Process.Start in the desktop app is the optional secondary "Open externally"
        var desktop = Path.Combine(TestEnv.Root, "src", "Solar.Desktop");
        foreach (var f in Directory.EnumerateFiles(desktop, "*.cs", SearchOption.AllDirectories))
        {
            if (f.Contains($"{Path.DirectorySeparatorChar}obj{Path.DirectorySeparatorChar}") || f.Contains($"{Path.DirectorySeparatorChar}bin{Path.DirectorySeparatorChar}")) continue;
            var src = File.ReadAllText(f);
            int idx = 0;
            while ((idx = src.IndexOf("Process.Start", idx, StringComparison.Ordinal)) >= 0)
            {
                Assert.EndsWith("BrowserView.cs", f);
                idx += 5;
            }
        }
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 3. Full-width response cards */

    [AvaloniaFact]
    public void Chat_ResponseCards_FillTheEntireChatColumn_AndWidenFluidly()
    {
        Fresh();
        var win = new MainWindow { Width = 1440, Height = 900 };
        win.Show();
        WaitIdle();
        var conv = new Conversation { Id = "wide-chat", Title = "Wide reply" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Explain the plan", At = DateTime.Now.AddMinutes(-1) });
        conv.Messages.Add(new ChatMessage
        {
            Role = ChatRole.Assistant, At = DateTime.Now,
            Content = "## Plan overview\n\nHere is a long reply with a full-width table:\n\n| Step | Owner | Status |\n| --- | --- | --- |\n| 1 | Solar | Ready |\n| 2 | You | Next |\n\n- First point with a long sentence that would previously have been wrapped in a narrow centered column.\n- Second point.\n\n```csharp\nvar width = \"full\";\n```",
        });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("wide-chat");
        Wait(700);
        var cv = win.ViewAs<ChatView>("chat")!;
        Assert.True(cv.ResponseCardsFullWidth);
        Assert.True(double.IsPositiveInfinity(cv.ResponseMaxWidth));

        var card = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "response-card");
        Assert.NotNull(card);
        Assert.Equal(HorizontalAlignment.Stretch, card!.HorizontalAlignment);
        double chatWidth = cv.Bounds.Width;
        double cardWidth1 = card.Bounds.Width;
        // Fills the whole chat column minus the 20 px padding on each side (4.4.0 compact layout)
        Assert.InRange(chatWidth - cardWidth1, 36, 44);
        Assert.True(cardWidth1 > 1000, $"response card {cardWidth1} px should be far wider than the old 840 px column");
        // 6.1.0 — the user question bubble is the right-aligned soft sky-blue pill (CornerRadius 24).
        var userBubble = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "user-bubble");
        Assert.NotNull(userBubble);
        Assert.Equal(HorizontalAlignment.Right, userBubble!.HorizontalAlignment);
        Assert.Equal(24, userBubble.CornerRadius.TopLeft);
        Assert.Equal(Color.Parse("#B7DEFB"), ((ISolidColorBrush)Palette.Current.UserBubble).Color);
        Assert.True(userBubble.Bounds.Width < cardWidth1 / 2);

        // 5.2.0 — the sidebar is permanently the floating 64 px rail, so the card already gets the
        // full width; a wider window grows the card further (fluid, no fixed column cap).
        Assert.Equal(MainWindow.SidebarRailWidth, win.SidebarColumnWidth);
        win.Width = 1900;
        Wait(450);
        var card3 = Descendants<Border>(cv).First(b => (b.Tag as string) == "response-card");
        Assert.True(card3.Bounds.Width > cardWidth1 + 200, $"card should grow with the window: {card3.Bounds.Width} vs {cardWidth1}");

        // No narrow readable-column cap on the message scroll any more
        var src = Source("src/Solar.Desktop/Views/ChatView.cs");
        var messageScroll = Between(src, "// ---------------- message scroll", "// ---------------- composer");
        Assert.DoesNotContain("MaxWidth", messageScroll);
        Assert.DoesNotContain("ReadableWidth", messageScroll);
        Assert.Contains("Tag = \"response-card\"", src);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 4. Real AI images, no SVG */

    [Fact]
    public void SvgGeneration_IsCompletelyRemoved_AndImageIntentIsDetected()
    {
        // SVG generation code files are gone
        Assert.False(File.Exists(Path.Combine(TestEnv.Root, "src", "Solar.Desktop", "Views", "SvgView.cs")));
        Assert.False(File.Exists(Path.Combine(TestEnv.Root, "src", "Solar.Core", "Services", "PosterArt.cs")));
        var chatSrc = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.DoesNotContain("PosterArt", chatSrc);
        Assert.DoesNotContain("SvgView", chatSrc);
        Assert.DoesNotContain("Copy SVG", chatSrc);
        Assert.DoesNotContain("ArtIntent", chatSrc);
        Assert.DoesNotContain("Draw an SVG poster", chatSrc);
        Assert.Contains("ImageEngine.IsImageIntent(text)", chatSrc);
        Assert.Contains("Sh.Image.GenerateAsync", chatSrc);
        Assert.Contains("Save image…", chatSrc);
        Assert.Contains("Copy image", chatSrc);
        Assert.DoesNotContain("Draw an SVG poster", Source("src/Solar.Core/Data/Greetings.cs"));
        Assert.DoesNotContain("SVG", Source("src/Solar.Core/Data/IdeasData.cs"));
        Assert.DoesNotContain("Draw SVG", Source("src/Solar.Core/Services/AiEngine.cs"));

        // Intent detection: real image requests → true
        foreach (var p in new[]
        {
            "generate an image of a cat astronaut on the moon",
            "create a picture of a sunset over the ocean",
            "draw a cat wearing sunglasses",
            "make a photo of a golden retriever puppy",
            "show me an illustration of a mountain lake at sunrise",
            "design an image of a calm notes app icon",
            "draw an SVG poster for a quiet winter morning",   // SVG is never generated — a real raster image is
            "Generate an image of a quiet winter morning, soft light, photorealistic",
        })
            Assert.True(ImageEngine.IsImageIntent(p), $"should be an image intent: {p}");

        // ... and normal chat / questions stay chat
        foreach (var p in new[]
        {
            "What's the weather like today? What should I wear?",
            "Summarize today's top news stories and tell me what matters.",
            "Describe this image and suggest a caption: pic.png",
            "Explain recursion to a child",
            "How do I make a photo frame at home?",
            "Write a short poem about the sea",
            "/search best coffee grinder",
        })
            Assert.False(ImageEngine.IsImageIntent(p), $"should NOT be an image intent: {p}");

        // Prompt cleaning strips the command, article, medium words and any "svg"/"vector"
        Assert.Equal("a quiet winter morning", ImageEngine.CleanImagePrompt("Draw an SVG poster for a quiet winter morning"));
        Assert.Equal("a golden retriever puppy on a beach", ImageEngine.CleanImagePrompt("Generate an image of a golden retriever puppy on a beach"));
        Assert.Equal("a sunset over the ocean", ImageEngine.CleanImagePrompt("make a photo of a sunset over the ocean"));
        Assert.Equal("cat wearing sunglasses", ImageEngine.CleanImagePrompt("Please draw a cat wearing sunglasses"));
        Assert.DoesNotContain("svg", ImageEngine.CleanImagePrompt("Create an SVG picture of a lighthouse at night"), StringComparison.OrdinalIgnoreCase);
        Assert.Equal("a calm notes app icon, minimal and modern", ImageEngine.CleanImagePrompt("Design an image of a calm notes app icon, minimal and modern"));
        Assert.True(ImageEngine.CleanImagePrompt("").Length == 0);
    }

    [Fact]
    public void ImageEngine_ValidatesOnlyRealRasterImages_AndParsersReadEachRoute()
    {
        var png = ImageBytes(1024, 1024, SKEncodedImageFormat.Png);
        var jpg = ImageBytes(768, 768, SKEncodedImageFormat.Jpeg);
        var webp = ImageBytes(640, 640, SKEncodedImageFormat.Webp);
        var small = ImageBytes(256, 256, SKEncodedImageFormat.Png);

        Assert.Equal("image/png", ImageEngine.SniffMime(png));
        Assert.Equal("image/jpeg", ImageEngine.SniffMime(jpg));
        Assert.Equal("image/webp", ImageEngine.SniffMime(webp));
        Assert.Null(ImageEngine.SniffMime(Encoding.UTF8.GetBytes("<svg xmlns=\"http://www.w3.org/2000/svg\"><rect width=\"10\" height=\"10\"/></svg>")));
        Assert.Null(ImageEngine.SniffMime(Encoding.UTF8.GetBytes("{\"error\":\"nope\"}")));

        var v1 = ImageEngine.ValidateImageBytes(png, "t");
        Assert.NotNull(v1);
        Assert.Equal(1024, v1!.Width);
        Assert.Equal(1024, v1.Height);
        Assert.Equal("image/png", v1.Mime);
        var v2 = ImageEngine.ValidateImageBytes(jpg, "t");
        Assert.NotNull(v2);
        Assert.Equal(768, v2!.Width);
        Assert.Equal(640, ImageEngine.ValidateImageBytes(webp, "t")!.Width);
        // too small / too little data / SVG text / HTML are all rejected
        Assert.Null(ImageEngine.ValidateImageBytes(small, "t"));
        Assert.Null(ImageEngine.ValidateImageBytes(new byte[200], "t"));
        var svgText = Encoding.UTF8.GetBytes("<svg xmlns=\"http://www.w3.org/2000/svg\">" + new string(' ', 4000) + "</svg>");
        Assert.Null(ImageEngine.ValidateImageBytes(svgText, "t"));
        var html = Encoding.UTF8.GetBytes("<!DOCTYPE html><html><body>not an image</body></html>" + new string(' ', 4000));
        Assert.Null(ImageEngine.ValidateImageBytes(html, "t"));

        // Gradio SSE: only the data line after `event: complete` with a served file URL
        var sse = "event: generating\ndata: null\n\nevent: complete\ndata: [{\"path\":\"/tmp/x/image.png\",\"url\":\"https://space.hf.space/gradio_api/file=/tmp/x/image.png\",\"meta\":{\"_type\":\"gradio.FileData\"}},\"42\"]\n\n";
        Assert.Equal("https://space.hf.space/gradio_api/file=/tmp/x/image.png", ImageEngine.GradioImageUrlFromSse(sse));
        Assert.Null(ImageEngine.GradioImageUrlFromSse("event: error\ndata: {\"error\":\"quota exceeded\"}\n\n"));
        Assert.Null(ImageEngine.GradioImageUrlFromSse(""));
        // plain JSON (non-SSE) reply with a URL also parses
        Assert.Equal("https://space.hf.space/gradio_api/file=/tmp/y.png", ImageEngine.GradioImageUrlFromSse("[{\"url\":\"https://space.hf.space/gradio_api/file=/tmp/y.png\"}]"));

        // Raphael JSON / relative proxy URL resolution
        Assert.Equal("https://cdn.test/a.webp", ImageEngine.RaphaelImageUrl("{\"url\":\"https://cdn.test/a.webp\"}"));
        Assert.Equal("https://raphael.app/api/proxy-image/x.webp", ImageEngine.RaphaelImageUrl("{\"url\":\"\\/api\\/proxy-image\\/x.webp\"}"));
        Assert.Null(ImageEngine.RaphaelImageUrl("{\"error\":\"busy\"}"));

        // Nebula preset mapping (the API validates its preset names)
        Assert.Equal("photo", ImageEngine.NebulaPreset("a quiet winter morning landscape"));
        Assert.Equal("portrait", ImageEngine.NebulaPreset("a portrait of an old fisherman"));
        Assert.Equal("food", ImageEngine.NebulaPreset("a pizza on a wooden table"));
        Assert.Equal("sign_text", ImageEngine.NebulaPreset("a sign that says Solar Cafe"));
        Assert.Equal("art", ImageEngine.NebulaPreset("a watercolor painting of a fox"));

        // Retry-After parsing from header or body
        Assert.Equal(36, ImageEngine.RetryAfterSeconds(null, "{\"error\":{\"message\":\"Free limit reached... Retry after 36s, or get unlimited\"}}"));
        Assert.Equal(12, ImageEngine.RetryAfterSeconds("12", ""));
        Assert.Equal(0, ImageEngine.RetryAfterSeconds(null, "no hint"));
        Assert.Equal(5, ImageEngine.Routes.Length);
        Assert.Equal("Creating image…", ImageEngine.CreatingLabel);
    }

    [Fact]
    public async Task ImageEngine_WalksTheChain_ReturnsRealRasterBytes_AndFallsBackOnErrors()
    {
        var png = ImageBytes(1024, 1024, SKEncodedImageFormat.Png);

        // --- Route 1: anonymous Gradio Space (Z-Image-Turbo) returns a real 1024×1024 PNG
        var hfHandler = new FakeHandler(req =>
        {
            var url = req.RequestUri!.ToString();
            if (req.Method == HttpMethod.Post && url == "https://mrfakename-z-image-turbo.hf.space/gradio_api/call/generate_image")
                return FakeHandler.Json("{\"event_id\":\"evt-1\"}");
            if (url == "https://mrfakename-z-image-turbo.hf.space/gradio_api/call/generate_image/evt-1")
                return FakeHandler.Text("event: complete\ndata: [{\"path\":\"/tmp/x/image.png\",\"url\":\"https://files.test/gradio_api/file=/tmp/x/image.png\",\"meta\":{\"_type\":\"gradio.FileData\"}},\"0\"]\n\n", "text/event-stream");
            if (url == "https://files.test/gradio_api/file=/tmp/x/image.png")
                return BytesResponse(png, "image/png");
            return new HttpResponseMessage(HttpStatusCode.InternalServerError);
        });
        var engine = new ImageEngine(hfHandler) { TotalBudgetMs = 30_000 };
        var res = await engine.GenerateAsync("Generate an image of a quiet winter morning");
        Assert.True(res.Ok, res.Error);
        Assert.Equal("hf", res.Route);
        Assert.Equal("image/png", res.Mime);
        Assert.Equal(1024, res.Width);
        Assert.Equal(1024, res.Height);
        Assert.Equal(png, res.Bytes);
        var postBody = hfHandler.Bodies.First(b => b.Contains("\"data\""));
        Assert.Contains("a quiet winter morning", postBody);
        Assert.DoesNotContain("Generate an image", postBody);
        Assert.Contains("\"data\":[", postBody);   // Gradio {"data":[...]} payload

        // --- Route 2: when the Spaces fail, the OpenAI-compatible SDXL endpoint answers with b64 JSON
        var ovhHandler = new FakeHandler(req =>
        {
            var url = req.RequestUri!.ToString();
            if (url.Contains("hf.space")) return new HttpResponseMessage(HttpStatusCode.InternalServerError);
            if (url == "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/images/generations")
                return FakeHandler.Json("{\"data\":[{\"b64_json\":\"" + Convert.ToBase64String(png) + "\"}]}");
            return new HttpResponseMessage(HttpStatusCode.InternalServerError);
        });
        var ovh = await new ImageEngine(ovhHandler) { TotalBudgetMs = 30_000 }.GenerateAsync("create a picture of a quiet winter morning");
        Assert.True(ovh.Ok, ovh.Error);
        Assert.Equal("ovh", ovh.Route);
        Assert.Equal(1024, ovh.Width);
        Assert.Contains(ovhHandler.Bodies, b => b.Contains("1024x1024") && b.Contains("b64_json"));

        // --- Route 3: Pollinations direct prompt URL (JPEG 768×768) when the first two routes fail
        var jpg = ImageBytes(768, 768, SKEncodedImageFormat.Jpeg);
        var pollinationsHandler = new FakeHandler(req =>
        {
            var url = req.RequestUri!.ToString();
            if (url.StartsWith("https://image.pollinations.ai/prompt/")) return BytesResponse(jpg, "image/jpeg");
            if (url == "https://raphael.app/api/generate-image" || url.Contains("nebula.thetempleofdoom.com")) return new HttpResponseMessage(HttpStatusCode.InternalServerError);
            return new HttpResponseMessage(HttpStatusCode.InternalServerError);
        });
        var pol = await new ImageEngine(pollinationsHandler) { TotalBudgetMs = 30_000 }.GenerateAsync("draw a cat astronaut");
        Assert.True(pol.Ok, pol.Error);
        Assert.Equal("pollinations", pol.Route);
        Assert.Equal("image/jpeg", pol.Mime);
        Assert.Equal(768, pol.Width);
        Assert.Contains(pollinationsHandler.Requests, r => r.StartsWith("https://image.pollinations.ai/prompt/") && r.Contains("nologo=true") && r.Contains("cat"));

        // --- Never fake it: an HTML/SVG answer from every route is rejected → honest failure
        var svgBody = "<svg xmlns=\"http://www.w3.org/2000/svg\"><rect width=\"100\" height=\"100\"/></svg>" + new string(' ', 4000);
        var svgHandler = new FakeHandler(req =>
        {
            var url = req.RequestUri!.ToString();
            if (url.StartsWith("https://image.pollinations.ai/prompt/"))
                return new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent(svgBody, Encoding.UTF8, "image/svg+xml") };
            return new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent(svgBody, Encoding.UTF8, "text/plain") };
        });
        var failed = await new ImageEngine(svgHandler) { TotalBudgetMs = 30_000 }.GenerateAsync("generate an image of a quiet winter morning");
        Assert.False(failed.Ok);
        Assert.Null(failed.Bytes);
        Assert.Equal("unavailable", failed.Error);

        // --- Empty prompt → honest empty error
        var empty = await new ImageEngine(hfHandler).GenerateAsync("   ");
        Assert.False(empty.Ok);
        Assert.Equal("empty", empty.Error);
    }

    [AvaloniaFact]
    public void Chat_RealAiImage_RendersImageCard_WithSaveCopyRegenerate_AndHonestFailure()
    {
        var dir = Fresh();
        var win = new MainWindow { Width = 1440, Height = 900 };
        win.Show();
        WaitIdle();
        var cv = win.ViewAs<ChatView>("chat")!;
        Assert.IsType<ImageEngine>(win.Sh.Image);

        // A real 1024×1024 AI-generated PNG (live Z-Image-Turbo output) saved by the image store
        var fixture = TestEnv.FixtureBytes("ai-generated.png");
        var savedPath = ImageStore.Save("img-msg", fixture, "image/png");
        Assert.True(File.Exists(savedPath));
        Assert.StartsWith(Path.Combine(dir, "images"), savedPath);

        var conv = new Conversation { Id = "image-test", Title = "Generate an image of a quiet winter morning" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Generate an image of a quiet winter morning, soft light, photorealistic", At = DateTime.Now.AddMinutes(-2) });
        var imgMsg = new ChatMessage
        {
            Role = ChatRole.Assistant, At = DateTime.Now.AddMinutes(-1), ArtKind = "image", ArtPrompt = "a quiet winter morning, soft light, photorealistic",
            ArtMarkup = "file:" + savedPath,
            Content = "Here’s your image — **a quiet winter morning**. Created at 1024×1024 px as a real AI image.",
        };
        var failMsg = new ChatMessage
        {
            Role = ChatRole.Assistant, At = DateTime.Now, ArtKind = "image-failed", ArtPrompt = "a lighthouse at night",
            Content = "I couldn’t create that image right now — the image service is busy or unreachable. Press **Regenerate** to try again.",
        };
        conv.Messages.Add(imgMsg);
        conv.Messages.Add(failMsg);
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("image-test");
        Wait(750);

        // the generated image renders as a real Bitmap inside the rounded frame
        var image = Descendants<Image>(cv).FirstOrDefault(i => (i.Tag as string) == "ai-image");
        Assert.NotNull(image);
        Assert.IsType<Bitmap>(image!.Source); // headless drawing stubs pixel size; verify the real fixture dims below
        using (var sk = SKBitmap.Decode(fixture))
        {
            Assert.NotNull(sk);
            Assert.Equal(1024, sk!.Width);
            Assert.Equal(1024, sk.Height);
        }
        Assert.Contains(Descendants<Border>(cv), b => (b.Tag as string) == "ai-image-frame");

        // prompt caption + Save image… / Copy image / Regenerate controls
        var text = Joined(cv);
        Assert.Contains("a quiet winter morning, soft light, photorealistic", text);
        var buttonTexts = ButtonTexts(cv);
        Assert.Contains("Save image…", buttonTexts);
        Assert.Contains("Copy image", buttonTexts);
        Assert.Contains("Regenerate", buttonTexts);
        Assert.DoesNotContain("Copy SVG", buttonTexts);
        Assert.DoesNotContain("SVG", text);

        // the honest failure message shows with Retry via Regenerate and no fake picture
        Assert.Contains("couldn’t create that image right now", text);
        Assert.Single(Descendants<Image>(cv)); // only the real image — the failed one has none

        // Save image writes the exact generated bytes to a chosen path
        var outDir = TestEnv.TempDir("saveimg");
        var outPath = Path.Combine(outDir, "winter.png");
        var written = cv.SaveImageTo(imgMsg, outPath);
        Assert.Equal(outPath, written);
        Assert.Equal(outPath, cv.LastSavedImagePath);
        Assert.Equal(fixture, File.ReadAllBytes(outPath));
        var suggested = ImageStore.SuggestFileName("a quiet winter morning, soft light, photorealistic", "image/png");
        Assert.StartsWith("a-quiet-winter-morning", suggested);
        Assert.EndsWith(".png", suggested);
        Assert.DoesNotContain(" ", suggested);

        // data-URL images also decode (older/alternate markup)
        var dataUrlMsg = new ChatMessage { ArtKind = "image", ArtMarkup = "data:image/png;base64," + Convert.ToBase64String(fixture) };
        Assert.NotNull(ChatView.TryLoadArtBitmap(dataUrlMsg));
        Assert.Null(ChatView.TryLoadArtBitmap(new ChatMessage { ArtKind = "image", ArtMarkup = "file:/does/not/exist.png" }));

        // SVG renderer types are gone from the compiled app
        Assert.Null(Type.GetType("Solar.Desktop.Views.SvgView, Solar"));
        Assert.Null(Type.GetType("Solar.Core.Services.PosterArt, Solar.Core"));

        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 5. Windows 11 Snap Layouts */

    [Fact]
    public void SnapLayout_HitTest_ReturnsHTMaxButton_OnlyInsideTheMaximizeButton()
    {
        Assert.Equal(0x0084u, SnapLayout.WM_NCHITTEST);
        Assert.Equal(0x0024u, SnapLayout.WM_GETMINMAXINFO);
        Assert.Equal(0x00A1u, SnapLayout.WM_NCLBUTTONDOWN);
        Assert.Equal(0x00A2u, SnapLayout.WM_NCLBUTTONUP);
        Assert.Equal(9, SnapLayout.HTMAXBUTTON);

        // lParam packs two signed 16-bit screen coordinates (negative multi-monitor coordinates included)
        long Pack(int x, int y) => ((long)(ushort)(short)x & 0xFFFF) | (((long)(ushort)(short)y & 0xFFFF) << 16);
        Assert.Equal((1200, 40), SnapLayout.ScreenPointFromLParam(Pack(1200, 40)));
        Assert.Equal((-1920, 300), SnapLayout.ScreenPointFromLParam(Pack(-1920, 300)));
        Assert.Equal((500, -12), SnapLayout.ScreenPointFromLParam(Pack(500, -12)));

        // The maximize/restore button's screen rect (Win32 RECT: right/bottom exclusive)
        var rect = new SnapRect(1298, 10, 1338, 42);
        Assert.True(SnapLayout.HitTestMaxButton(1310, 20, rect));
        Assert.True(SnapLayout.HitTestMaxButton(1298, 10, rect));
        Assert.True(SnapLayout.HitTestMaxButton(1337, 41, rect));
        Assert.False(SnapLayout.HitTestMaxButton(1297, 20, rect));
        Assert.False(SnapLayout.HitTestMaxButton(1338, 20, rect));
        Assert.False(SnapLayout.HitTestMaxButton(1320, 42, rect));
        Assert.False(SnapLayout.HitTestMaxButton(1320, 9, rect));
        Assert.False(SnapLayout.HitTestMaxButton(1310, 20, new SnapRect(0, 0, 0, 0)));
        Assert.False(SnapLayout.HitTestMaxButton(1310, 20, new SnapRect(1300, 10, 1200, 42)));

        // WM_NCHITTEST → HTMAXBUTTON inside the button, 0 (not handled) everywhere else
        Assert.Equal(SnapLayout.HTMAXBUTTON, SnapLayout.NcHitTest(Pack(1310, 20), rect));
        Assert.Equal(0, SnapLayout.NcHitTest(Pack(600, 300), rect));
        Assert.Equal(0, SnapLayout.NcHitTest(Pack(1310, 20), rect, isWindows: false));
        Assert.Equal(0, SnapLayout.NcHitTest(Pack(1310, 20), rect, isFullScreen: true));
        Assert.Equal(0, SnapLayout.NcHitTest(Pack(1310, 20), rect, canResize: false));
    }

    [Fact]
    public void SnapLayout_MaximizedBounds_FollowTheMonitorWorkArea_ForEveryTaskbarAndMonitorLayout()
    {
        // bottom taskbar (1040 of 1080 usable)
        Assert.Equal((0, 0, 1920, 1040), SnapLayout.MaximizedBounds(new SnapRect(0, 0, 1920, 1080), new SnapRect(0, 0, 1920, 1040)));
        // top taskbar
        Assert.Equal((0, 40, 1920, 1040), SnapLayout.MaximizedBounds(new SnapRect(0, 0, 1920, 1080), new SnapRect(0, 40, 1920, 1080)));
        // left taskbar
        Assert.Equal((60, 0, 1860, 1080), SnapLayout.MaximizedBounds(new SnapRect(0, 0, 1920, 1080), new SnapRect(60, 0, 1920, 1080)));
        // second monitor to the right with its own taskbar — position is relative to the monitor origin
        Assert.Equal((0, 0, 2560, 1400), SnapLayout.MaximizedBounds(new SnapRect(1920, 0, 4480, 1440), new SnapRect(1920, 0, 4480, 1400)));
        // monitor to the left of the primary (negative origin)
        Assert.Equal((0, 0, 1920, 1040), SnapLayout.MaximizedBounds(new SnapRect(-1920, -200, 0, 880), new SnapRect(-1920, -200, 0, 840)));
        // missing or inconsistent work area → fall back to the full monitor (never clip off-screen)
        Assert.Equal((0, 0, 1920, 1080), SnapLayout.MaximizedBounds(new SnapRect(0, 0, 1920, 1080), new SnapRect(0, 0, 0, 0)));
        Assert.Equal((0, 0, 1920, 1080), SnapLayout.MaximizedBounds(new SnapRect(0, 0, 1920, 1080), new SnapRect(5000, 0, 7000, 800)));
        Assert.Equal((0, 0, 1920, 1080), SnapLayout.MaximizedBounds(new SnapRect(0, 0, 1920, 1080), new SnapRect(-10, 0, 1920, 1080)));
        // degenerate monitor → zeros (nothing written)
        Assert.Equal((0, 0, 0, 0), SnapLayout.MaximizedBounds(new SnapRect(0, 0, 0, 0), new SnapRect(0, 0, 0, 0)));
    }

    [AvaloniaFact]
    public void MainWindow_InstallsSnapLayoutHook_OnWindows_AndExposesTheMaximizeButton()
    {
        Fresh();
        var win = new MainWindow { Width = 1440, Height = 900 };
        win.Show();
        WaitIdle();

        // The custom Solar maximize/restore button exists and is laid out in the top-right cluster
        Assert.NotNull(win.MaximizeButton);
        Assert.Equal("win11-maximize", win.MaximizeButton!.Tag as string);
        Assert.True(win.MaximizeButton.Bounds.Width >= 38 && win.MaximizeButton.Bounds.Height >= 30);
        Assert.True(win.CanResize); // resizing stays enabled

        if (OperatingSystem.IsWindows())
        {
            Assert.True(win.SnapLayoutHookInstalled);
            var rect = win.MaxButtonScreenRect();
            Assert.NotNull(rect);
            Assert.True(rect!.Value.Width > 0 && rect.Value.Height > 0);
            // the center of the real button's screen rect hit-tests as HTMAXBUTTON
            long lParam = ((long)(ushort)(short)((rect.Value.Left + rect.Value.Right) / 2) & 0xFFFF) | (((long)(ushort)(short)((rect.Value.Top + rect.Value.Bottom) / 2) & 0xFFFF) << 16);
            Assert.Equal(SnapLayout.HTMAXBUTTON, SnapLayout.NcHitTest(lParam, rect.Value));
        }
        else
        {
            Assert.False(win.SnapLayoutHookInstalled); // never hooks Win32 on non-Windows
        }

        // Maximize/Restore still toggles and swaps the Windows 11 Fluent glyph between states
        win.ToggleMaximize();
        Wait(150);
        Assert.Equal(WindowState.Maximized, win.WindowState);
        Assert.Equal("win11-restore", win.MaximizeButton!.Tag as string);
        Assert.Equal("Restore", ToolTip.GetTip(win.MaximizeButton));
        win.ToggleMaximize();
        Wait(150);
        Assert.Equal(WindowState.Normal, win.WindowState);
        Assert.Equal("win11-maximize", win.MaximizeButton!.Tag as string);

        // The Win32 hook is wired with every required message and math helper
        var src = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.Contains("Win32Properties.AddWndProcHookCallback(this, SnapWndProc)", src);
        Assert.Contains("case SnapLayout.WM_NCHITTEST:", src);
        Assert.Contains("case SnapLayout.WM_NCLBUTTONDOWN:", src);
        Assert.Contains("case SnapLayout.WM_NCLBUTTONUP:", src);
        Assert.Contains("case SnapLayout.WM_GETMINMAXINFO:", src);
        Assert.Contains("SnapLayout.NcHitTest(lParam.ToInt64()", src);
        Assert.Contains("SnapLayout.MaximizedBounds(monitorRect, workRect)", src);
        Assert.Contains("MonitorFromWindow(hWnd, MONITOR_DEFAULTTONEAREST)", src);
        Assert.Contains("GetMonitorInfoW(monitor, ref info)", src);
        Assert.Contains("if (!OperatingSystem.IsWindows() || _snapHooked) return;", src);
        Assert.Contains("IRenderRoot", src);
        Assert.Contains("MaximizeButton", src);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [Fact]
    public void Version_Is4_4_0_Everywhere()
    {
        Assert.Equal("6.1.0", AppInfo.Version);
        Assert.Equal("6.1.0.0", AppInfo.VersionQuad);
        Assert.Equal("Solar-Setup-6.1.0.exe", AppInfo.SetupName);
        Assert.Equal("Solar-Setup-6.1.0", Source("src/Solar.Setup/Solar.Setup.csproj").Split("<AssemblyName>")[1].Split("</AssemblyName>")[0]);
        Assert.Contains("<Version>6.1.0</Version>", Source("src/Solar.Desktop/Solar.Desktop.csproj"));
        Assert.Contains("Microsoft.Web.WebView2", Source("src/Solar.Desktop/Solar.Desktop.csproj"));
    }
}
