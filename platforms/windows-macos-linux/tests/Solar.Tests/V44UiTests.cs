using System.Net;
using System.Text;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Headless;
using Avalonia.Headless.XUnit;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Media.Transformation;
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
/// Solar 4.4.0 acceptance tests — Mohammed's report [#12714]:
///  1. no oversized UI / cards sinking behind the display (default window 1060×700, compact proportions,
///     every workspace fits at 1060×700 and 1440×900 with header + composer always on screen);
///  2. the + attach button is on the LEFT of the chat composer, Send pill on the RIGHT (no mic since 4.5.0);
///  3. the crash when opening sites is fixed (writable %LOCALAPPDATA%\Solar\WebView2 user data folder,
///     SemaphoreSlim + cancellation init gate, every call guarded, URL validation, global crash log,
///     clean fallback to the native reader — never a crash);
///  4. default small window 1060×700 centered (MinWidth 760 × MinHeight 520, resizable);
///  5. NO hover movement on cards/buttons (background/border tint only, zero X/Y/scale transforms);
///  6. mobile-style loading pill INSIDE the response card (animated TypingDots + live status label)
///     and mobile-style flat 24 px response card;
///  7. mobile AI brain: smart search gating (greetings/explaining/coding/translation never search;
///     live news/prices/scores do), clean query builder, grounded AI context, 6-route cascade
///     (Solar Mini 4.5 → Kilo Auto → Nemotron 3.5 Super → Laguna → Olala → Pollinations), no raw
///     search link dumps, crisp anti-bloat answer guidance;
///  8. powerhouse systems still present (523 feeds, weather card, image gen, connectors, memory, ideas, tasks);
///  9. authentic Windows 11 Fluent Min/Max/Restore/Close geometry (covered in V4UiTests) + Snap Layouts preserved.
/// </summary>
public class V44UiTests
{
    private static string Fresh()
    {
        var dir = TestEnv.TempDir("v44");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        TestEnv.MarkIntroSeen(dir);
        Solar.Desktop.Services.NewsMedia.Reset();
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
        var sw = System.Diagnostics.Stopwatch.StartNew();
        do { Dispatcher.UIThread.RunJobs(); Thread.Sleep(8); } while (sw.ElapsedMilliseconds < ms);
        Dispatcher.UIThread.RunJobs();
    }

    private static MainWindow ShowWindow(double? width = null, double? height = null)
    {
        var win = new MainWindow();
        if (width is not null) win.Width = width.Value;
        if (height is not null) win.Height = height.Value;
        win.Show();
        Wait(450);
        return win;
    }

    private static Rect ScreenRect(Control c, Visual root)
    {
        // 4.7.0 — the interface is scaled to 90% via a layout transform, so measure BOTH corners
        // in root coordinates instead of adding the unscaled Bounds width/height.
        var p = c.TranslatePoint(new Point(0, 0), root) ?? new Point(double.NaN, double.NaN);
        var q = c.TranslatePoint(new Point(c.Bounds.Width, c.Bounds.Height), root) ?? new Point(double.NaN, double.NaN);
        return new Rect(p.X, p.Y, q.X - p.X, q.Y - p.Y);
    }

    /// <summary>True when a control carries any non-identity X/Y/scale movement transform (hover lift/scale/press).</summary>
    private static bool HasMovement(Control c)
    {
        switch (c.RenderTransform)
        {
            case null: return false;
            case TransformOperations ops: return !ops.IsIdentity;
            case ScaleTransform s: return Math.Abs(s.ScaleX - 1) > 0.0001 || Math.Abs(s.ScaleY - 1) > 0.0001;
            case TranslateTransform t: return Math.Abs(t.X) > 0.0001 || Math.Abs(t.Y) > 0.0001;
            case TransformGroup g: return g.Children.Any(ch => ch is ScaleTransform ss && (Math.Abs(ss.ScaleX - 1) > 0.0001 || Math.Abs(ss.ScaleY - 1) > 0.0001) || ch is TranslateTransform tt && (Math.Abs(tt.X) > 0.0001 || Math.Abs(tt.Y) > 0.0001));
            default: return false;
        }
    }

    /* ================================================================== 1 + 4. default window */

    [AvaloniaFact]
    public void DefaultWindow_IsSmall1060x700Centered_AndResizable()
    {
        Fresh();
        // The XAML itself declares the default small window, centered, resizable, with MinWidth 760 / MinHeight 520.
        var xaml = Source("src/Solar.Desktop/Views/MainWindow.axaml");
        Assert.Contains("Width=\"1060\"", xaml);
        Assert.Contains("Height=\"700\"", xaml);
        Assert.Contains("MinWidth=\"760\"", xaml);
        Assert.Contains("MinHeight=\"520\"", xaml);
        Assert.Contains("WindowStartupLocation=\"CenterScreen\"", xaml);

        var win = ShowWindow();
        Assert.Equal(1060, win.Width);
        Assert.Equal(700, win.Height);
        Assert.Equal(760, win.MinWidth);
        Assert.Equal(520, win.MinHeight);
        Assert.Equal(WindowStartupLocation.CenterScreen, win.WindowStartupLocation);
        Assert.True(win.CanResize);
        Assert.Equal(WindowState.Normal, win.WindowState);

        // A big legacy width request (e.g. an old 1440×900 or maximized save) is not what opens by default:
        // a fresh window stays at the compact centered size.
        Assert.True(win.Bounds.Width <= 1060.5 && win.Bounds.Height <= 700.5, $"window opened at {win.Bounds.Width}×{win.Bounds.Height}");
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 1. everything fits at 1060×700 and 1440×900 */

    [AvaloniaFact]
    public void AllWorkspaces_FitInsideTheDefault1060x700_Window_HeaderAndComposerOnScreen()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        // Seed a small news batch so the layout check never waits on live feeds.
        var seeded = new NewsBatch(new List<NewsArticle>
        {
            new() { Id = "n1", Title = "A calm test headline for the layout check", Summary = "Short summary.", Url = "https://example.com/news", Publisher = "Solar Daily", Domain = "example.com", Category = "top", Region = "global", Published = DateTime.Now.AddMinutes(-30) },
        }, 1, 1, new(), DateTime.Now, true);
        win.Sh.SeededNews = seeded;
        double inv = 1.0 / AppInfo.UiScale;
        foreach (var ws in new[] { "chat", "explore", "tasks", "history", "settings" })
        {
            win.Navigate(ws);
            Wait(260);
            var view = win.CurrentView!;
            // The workspace fills exactly the area inside the window: nothing larger than the screen.
            // 4.7.0 — the whole interface is laid out at 90% (AppInfo.UiScale), so the design-space
            // workspace is 1/0.9 of the window's logical pixels.
            Assert.True(view.Bounds.Width <= 1060 * inv - MainWindow.SidebarWidth + 1, $"{ws} width {view.Bounds.Width} overflows the 1060 window");
            Assert.True(view.Bounds.Height <= 700 * inv - 44 + 1, $"{ws} height {view.Bounds.Height} overflows the 700 window");
            var vr = ScreenRect(view, win);
            Assert.InRange(vr.Right, 790, 1061);
            Assert.InRange(vr.Bottom, 650, 701);
            // No workspace header may sit off-screen or push its content away.
            var topTexts = Texts(view).Where(t => t.FontSize >= 20).ToList();
            foreach (var t in topTexts)
            {
                var r = ScreenRect(t, win);
                Assert.True(r.Top >= -1 && r.Bottom <= 700 + 1, $"{ws}: title '{t.Text}' is off-screen (top {r.Top:0}, bottom {r.Bottom:0})");
                Assert.True(r.Left >= -1 && r.Right <= 1061, $"{ws}: title '{t.Text}' clips off the right edge ({r.Right:0})");
            }
        }

        // Chat: header at the top, composer at the bottom inside the 1060×700 window, a scrollable message area between.
        win.Navigate("chat");
        Wait(260);
        var cv = win.ViewAs<ChatView>("chat")!;
        var shell = cv.ComposerShell;
        var shellRect = ScreenRect(shell, win);
        Assert.True(shellRect.Bottom <= 700 + 1, $"composer shell sinks below the window: bottom {shellRect.Bottom:0}");
        Assert.True(shellRect.Left >= 0 && shellRect.Right <= 1060 + 1, $"composer shell clips horizontally: {shellRect.Left:0}..{shellRect.Right:0}");
        Assert.True(shellRect.Height <= 130, $"composer shell is oversized: {shellRect.Height:0}");
        var bigScroll = Descendants<ScrollViewer>(cv).OrderByDescending(s => s.Bounds.Height).First();
        Assert.True(bigScroll.Bounds.Height >= 250, $"message area too small: {bigScroll.Bounds.Height:0}");
        // 6.1.0 — the Chat screen has no top header anymore: the conversation canvas starts right
        // under the window top bar (44 design px × 0.90 ≈ 39.6 screen px).
        Assert.True(ScreenRect(bigScroll, win).Top >= 38, "message area overlaps the top bar");

        // Response card inside the 1060×700 window fits within the chat column (full width minus compact padding).
        var conv = new Conversation { Id = "fit-chat", Title = "Fit check" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Explain the plan simply.", At = DateTime.Now.AddMinutes(-1) });
        conv.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "## Plan\n\nHere is a short, crisp answer with a table:\n\n| Step | Status |\n| --- | --- |\n| 1 | Ready |\n\n- One point\n- Two points", At = DateTime.Now });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("fit-chat");
        Wait(500);
        var card = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "response-card");
        Assert.NotNull(card);
        var cr = ScreenRect(card!, win);
        Assert.True(cr.Right <= 1060 + 1 && cr.Left >= 0, $"response card clips: {cr.Left:0}..{cr.Right:0}");
        Assert.True(card!.Bounds.Width >= 700, $"response card should still be wide: {card.Bounds.Width:0}");
        Assert.True(cr.Bottom <= 700 + 1, "the response card starts inside the viewport (scrollable, never behind the display)");

        // 1440×900 as well: same guarantee.
        win.Width = 1440; win.Height = 900;
        Wait(350);
        foreach (var ws in new[] { "chat", "explore", "tasks", "history", "settings" })
        {
            win.Navigate(ws);
            Wait(200);
            var v = win.CurrentView!;
            Assert.True(v.Bounds.Width <= 1440 * inv - MainWindow.SidebarWidth + 1 && v.Bounds.Height <= 900 * inv - 44 + 1, $"{ws} overflows 1440×900");
        }
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [AvaloniaFact]
    public void Layout_UsesCompactNativeProportions()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var cv = win.ViewAs<ChatView>("chat")!;
        var shell = cv.ComposerShell;
        Assert.True(shell.MinHeight <= 96 && shell.MinHeight >= 72, $"composer MinHeight {shell.MinHeight}");
        var greeting = Texts(cv).OrderByDescending(t => t.FontSize).First();
        Assert.True(greeting.FontSize <= 34, $"greeting font {greeting.FontSize} is oversized");
        Assert.True(cv.ComposerInput.FontSize <= 14.5, $"composer font {cv.ComposerInput.FontSize}");
        var src = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.Contains("new MarkdownView(m.Content, 13.8", src);
        Assert.Contains("Padding = new Thickness(20, 16)", src);
        Assert.Contains("Spacing = 12", src);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. + button on the LEFT */

    [AvaloniaFact]
    public void Composer_PlusButtonIsOnTheLeft_NoMic_SendOnTheRight()
    {
        Fresh();
        var win = ShowWindow();
        var cv = win.ViewAs<ChatView>("chat")!;
        var shell = cv.ComposerShell;
        var attach = cv.AttachButton!;
        var send = cv.SendButton;
        Assert.NotNull(attach);
        Assert.Equal("composer-attach", attach.Tag as string);
        Assert.Equal("composer-send", send.Tag as string);

        var ar = ScreenRect(attach, shell);
        var sr = ScreenRect(send, shell);
        // 4.5.0 — voice-to-text removed: no mic button exists anywhere in the composer, and the
        // bottom toolbar holds exactly two controls: + (left) and Send (right).
        var shellButtons = Buttons(shell);
        Assert.Equal(2, shellButtons.Count);
        Assert.DoesNotContain(shellButtons, b => (b.Tag as string) == "composer-mic");
        Assert.DoesNotContain(Buttons(cv), b => (b.Tag as string) == "composer-mic");
        Assert.True(ar.Left < shell.Bounds.Width * 0.25, $"+ sits at the left edge ({ar.Left:0})");
        Assert.True(sr.Left > shell.Bounds.Width * 0.70, $"Send sits at the right ({sr.Left:0})");
        Assert.True(ar.Right < sr.Left - 100, "+ and Send anchor opposite sides of the toolbar");
        Assert.True(ar.Top > 40, "+ is inside the bottom toolbar");
        // Order in the bottom row: attach (col 0) · spacer · send (col 2)
        var left = (StackPanel)attach.Parent!;
        var right = (StackPanel)send.Parent!;
        Assert.Single(left.Children);
        Assert.Single(right.Children);
        Assert.Equal(HorizontalAlignment.Left, left.HorizontalAlignment);
        Assert.Equal(HorizontalAlignment.Right, right.HorizontalAlignment);
        Assert.Equal(0, Grid.GetColumn(left));
        Assert.Equal(2, Grid.GetColumn(right));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 3. crash-proof browser */

    [Fact]
    public void WebView2Host_UsesWritableLocalAppDataFolder_AndGuardsEveryCall()
    {
        var expected = Path.Combine(AppPaths.LocalAppData, AppInfo.DataFolderName, "WebView2");
        Assert.Equal(expected, WebView2Host.UserDataFolder);

        // An explicit override (used by tests) still resolves; and %TEMP% fallback exists in source.
        Environment.SetEnvironmentVariable(WebView2Host.UserDataFolderEnvVar, "/tmp/solar-wv2-test");
        Assert.Equal("/tmp/solar-wv2-test", WebView2Host.ResolveUserDataFolder());
        Environment.SetEnvironmentVariable(WebView2Host.UserDataFolderEnvVar, null);
        Assert.Equal(expected, WebView2Host.ResolveUserDataFolder());

        // URL validation: only absolute http/https URLs ever reach CoreWebView2.Navigate.
        Assert.True(WebView2Host.IsValidHttpUrl("https://example.com/path?q=1"));
        Assert.True(WebView2Host.IsValidHttpUrl("http://localhost:8080"));
        Assert.False(WebView2Host.IsValidHttpUrl("javascript:alert(1)"));
        Assert.False(WebView2Host.IsValidHttpUrl("file:///C:/Windows/win.ini"));
        Assert.False(WebView2Host.IsValidHttpUrl("not a url"));
        Assert.False(WebView2Host.IsValidHttpUrl(""));
        Assert.False(WebView2Host.IsValidHttpUrl(null));

        var src = Source("src/Solar.Desktop/Views/WebView2Host.cs");
        // writable user data folder under %LOCALAPPDATA%\Solar\WebView2 (never the read-only app dir)
        Assert.Contains("UserDataFolderName = \"WebView2\"", src);
        Assert.Contains("Path.Combine(AppPaths.LocalAppData, AppInfo.DataFolderName, folderName)", src);
        Assert.Contains("CodingUserDataFolderName = \"WebView2Coding\"", src);
        Assert.Contains("Directory.CreateDirectory(userData)", src);
        Assert.Contains("Path.GetTempPath()", src);
        // per-instance semaphore + cancellation token around EnsureCoreWebView2 / controller creation
        Assert.Contains("SemaphoreSlim _initGate = new(1, 1)", src);
        Assert.Contains("CancellationTokenSource _initCts = new()", src);
        Assert.Contains("_initGate.WaitAsync(InitTimeout", src);
        Assert.Contains("CreateCoreWebView2ControllerAsync(_hwnd)", src);
        Assert.Contains("WaitAsync(InitTimeout, _initCts.Token)", src);
        Assert.Contains("Interlocked.Exchange(ref _initStarted, 1)", src);
        // every WebView2 surface is guarded; all failure kinds handled; validated navigation
        Assert.Contains("catch (WebView2RuntimeNotFoundException)", src);
        Assert.Contains("COMException =>", src);
        Assert.Contains("ObjectDisposedException =>", src);
        Assert.Contains("InvalidOperationException =>", src);
        Assert.Contains("if (!IsValidHttpUrl(url))", src);
        Assert.Contains("core.NewWindowRequested", src);
        Assert.Contains("core.ProcessFailed", src);
        Assert.Contains("catch (Exception)", src);
        // never crashes the app: Ready completes false and Failed fires so BrowserView falls back.
        Assert.Contains("_ready.TrySetResult(false)", src);
        Assert.Contains("Failed?.Invoke", src);
    }

    [Fact]
    public void BrowserView_FallsBackToNativeReader_OnAnyWebView2Failure()
    {
        var src = Source("src/Solar.Desktop/Views/BrowserView.cs");
        Assert.Contains("LastWebViewError", src);
        var onFailed = src[src.IndexOf("private void OnWebFailed(string error)", StringComparison.Ordinal)..];
        onFailed = onFailed[..onFailed.IndexOf("public string? LastWebViewError", StringComparison.Ordinal)];
        // On any failure: disable the WebView2 path, hide its surface, show the native reader, and load the URL natively.
        Assert.Contains("_webFailed = true", onFailed);
        Assert.Contains("_webActive = false", onFailed);
        Assert.Contains("_webHostContainer.IsVisible = false", onFailed);
        Assert.Contains("_scroll.IsVisible = true", onFailed);
        Assert.Contains("_ = LoadAsync(url, false)", onFailed);
        // NavigateCoreAsync also catches unexpected exceptions and falls through to the native reader.
        Assert.Contains("catch (Exception)", src);
        Assert.Contains("await LoadAsync(normalized, false)", src);
        // 5.0.0 — the intro video host (and its WebView2 video playback code) was removed entirely.
        Assert.False(File.Exists(Path.Combine(TestEnv.Root, "src", "Solar.Desktop", "Views", "IntroVideoHost.cs")));
        Assert.False(File.Exists(Path.Combine(TestEnv.Root, "src", "Solar.Desktop", "Views", "IntroVideoOverlay.cs")));
    }

    [Fact]
    public void GlobalCrashGuards_LogToLocalAppDataCrashLog_InsteadOfHardCrashing()
    {
        // Windows: %LOCALAPPDATA%\Solar\crash.log. macOS / Linux: LocalAppData already IS the Solar
        // data folder (~/Library/Application Support/Solar, ~/.config/Solar) — no doubled name.
        var expected = OperatingSystem.IsWindows()
            ? Path.Combine(AppPaths.LocalAppData, AppInfo.DataFolderName, "crash.log")
            : Path.Combine(AppPaths.LocalAppData, "crash.log");
        Assert.Equal(expected, CrashLog.LogPath);
        Assert.EndsWith("crash.log", CrashLog.LogPath);

        CrashLog.Clear();
        CrashLog.InstallGlobalHandlers();
        CrashLog.Write("V44 test", new InvalidOperationException("simulated site failure"));
        CrashLog.Write("V44 extra", null, "no exception");
        var log = CrashLog.ReadTail();
        Assert.Contains("V44 test", log);
        Assert.Contains("InvalidOperationException", log);
        Assert.Contains("simulated site failure", log);
        Assert.Contains("V44 extra", log);
        CrashLog.Clear();

        // Program installs the AppDomain/task handlers before anything else; App hooks the UI dispatcher.
        var prog = Source("src/Solar.Desktop/Program.cs");
        Assert.Contains("CrashLog.InstallGlobalHandlers()", prog);
        var app = Source("src/Solar.Desktop/App.axaml.cs");
        Assert.Contains("Dispatcher.UIThread.UnhandledException", app);
        Assert.Contains("CrashLog.Write(\"Dispatcher.UIThread.UnhandledException\", e.Exception)", app);
        Assert.Contains("e.Handled = true", app);
        var core = Source("src/Solar.Core/Services/CrashLog.cs");
        Assert.Contains("AppDomain.CurrentDomain.UnhandledException", core);
        Assert.Contains("TaskScheduler.UnobservedTaskException", core);
        Assert.Contains("e.SetObserved()", core);
    }

    /* ================================================================== 5. no hover movement */

    [AvaloniaFact]
    public void NoHoverMovement_Anywhere_HoverIsBackgroundTintOnly()
    {
        Fresh();
        // No source file calls HoverLift, and HoverLift itself never touches RenderTransform / Scale / Translate.
        var anim = Source("src/Solar.Desktop/Theme/SolarAnimations.cs");
        var hoverBody = anim[anim.IndexOf("public static void HoverLift", StringComparison.Ordinal)..];
        hoverBody = hoverBody[..hoverBody.IndexOf("public static void HoverTint", StringComparison.Ordinal)];
        Assert.DoesNotContain("ScaleTransform", hoverBody);
        Assert.DoesNotContain("TranslateTransform", hoverBody);
        Assert.DoesNotContain("RenderTransform", hoverBody);
        Assert.DoesNotContain("PointerEntered", hoverBody);

        foreach (var f in new[]
        {
            "src/Solar.Desktop/Theme/Ui.cs", "src/Solar.Desktop/Views/MainWindow.axaml.cs", "src/Solar.Desktop/Views/ExploreView.cs",
            "src/Solar.Desktop/Views/ChatView.cs", "src/Solar.Desktop/Views/TasksView.cs",
            "src/Solar.Desktop/Views/SettingsView.cs", "src/Solar.Desktop/Views/BrowserView.cs",
        })
            Assert.DoesNotContain("HoverLift(", Source(f));

        // Calling HoverLift on a control never installs any transform.
        var probe = new Border { Width = 10, Height = 10 };
        SolarAnimations.HoverLift(probe);
        Assert.Null(probe.RenderTransform);

        // In the live UI no card or button carries a hover movement transform.
        var win = ShowWindow();
        var cv = win.ViewAs<ChatView>("chat")!;
        foreach (var b in Descendants<Button>(cv))
            Assert.False(HasMovement(b), $"button carries a movement transform: {b.Tag}");
        var conv = new Conversation { Id = "hover-chat", Title = "Hover" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Hi", At = DateTime.Now.AddMinutes(-1) });
        conv.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "Hello! How can I help you today?", At = DateTime.Now });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("hover-chat");
        Wait(400);
        foreach (var b in Descendants<Button>(cv)) Assert.False(HasMovement(b), $"button carries a movement transform: {b.Tag}");
        foreach (var border in Descendants<Border>(cv).Where(b => (b.Tag as string) == "response-card"))
            Assert.False(HasMovement(border), "response card carries a movement transform");

        win.Sh.SeededNews = new NewsBatch(new List<NewsArticle>
        {
            new() { Id = "h1", Title = "A calm test headline for the hover check", Summary = "Short summary.", Url = "https://example.com/hover", Publisher = "Solar Daily", Domain = "example.com", Category = "top", Region = "global", Published = DateTime.Now.AddMinutes(-20) },
        }, 1, 1, new(), DateTime.Now, true);
        win.Navigate("explore");
        Wait(1400); // let the staggered entrance fade-rise finish; hover itself adds no transform
        var nv = win.ViewAs<ExploreView>("explore")!;
        foreach (var b in Descendants<Border>(nv)) Assert.False(HasMovement(b), "news card carries a movement transform");
        foreach (var b in Descendants<Button>(nv)) Assert.False(HasMovement(b), $"news button carries a movement transform: {b.Tag}");
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 6. mobile loading pill + response card */

    [AvaloniaFact]
    public void Chat_ShowsMobileLoadingPillInsideTheResponseCard_WithAnimatedDotsAndLiveStatus()
    {
        Fresh();
        var win = ShowWindow();
        var cv = win.ViewAs<ChatView>("chat")!;
        cv.ShowLoadingPreview("Searching web…");
        Wait(250);
        var p = Palette.Current;
        Color C(IBrush b) => ((ISolidColorBrush)b).Color;

        // 6.1.0 — compact soft-gray (#F4F5F7) rounded typing pill (CornerRadius 22, ~40 px tall, zero
        // border, only 3 pulsing gray dots, NO text label) left-aligned on the pure-white Chat canvas.
        var pill = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "loading-pill");
        Assert.NotNull(pill);
        Assert.Equal(C(p.ChatCard), C(pill!.Background!));
        Assert.Equal(Color.Parse("#F4F5F7"), C(p.ChatCard));
        Assert.Equal(22, pill.CornerRadius.TopLeft);
        Assert.Equal(0, pill.BorderThickness.Top);
        Assert.Equal(HorizontalAlignment.Left, pill.HorizontalAlignment);
        Assert.Equal(40, pill.MinHeight);
        Assert.Empty(Descendants<TextBlock>(pill)); // no text label clutter inside
        var dots = Descendants<TypingDots>(pill).FirstOrDefault();
        Assert.NotNull(dots);
        Assert.Equal(3 * TypingDots.DotSize + 2 * TypingDots.DotGap, dots!.Width, 1);
        // While a plain chat reply is loading there is NO response card around the pill.
        Assert.DoesNotContain(Descendants<Border>(cv), b => (b.Tag as string) == "response-card");

        // Dots animate through a shared 1150 ms phase: amplitudes are in 0..1 and differ per dot.
        Assert.InRange(dots.WaveAt(0), 0, 1);
        Assert.InRange(dots.WaveAt(1), 0, 1);
        Assert.InRange(dots.WaveAt(2), 0, 1);
        var light0 = dots.DotColorAt(0, dark: false);
        Assert.True(light0.R >= 0xA6 && light0.R <= 0xC8, $"light dot colour {light0}");
        var dark0 = dots.DotColorAt(0, dark: true);
        Assert.True(dark0.A >= 70 && dark0.A <= 180, $"dark dot alpha {dark0.A}");
        var firstPhase = dots.Phase;
        Wait(120);
        Assert.NotEqual(firstPhase, dots.Phase);

        // 6.1.0 — live status keeps flowing into BusyStatus (no top-of-Chat status capsule anymore).
        cv.ShowLoadingPreview("Thinking…");
        Wait(120);
        Assert.Equal("Thinking…", cv.BusyStatus);
        cv.ShowLoadingPreview("Generating image…");
        Wait(120);
        Assert.Equal("Generating image…", cv.BusyStatus);
        var pill3 = Descendants<Border>(cv).First(b => (b.Tag as string) == "loading-pill");
        Assert.Empty(Descendants<TextBlock>(pill3));
        Assert.DoesNotContain(Descendants<Border>(cv), b => (b.Tag as string) == "response-card");
        Assert.Empty(Descendants<Image>(pill3));

        cv.ClearLoadingPreview();
        Wait(150);
        Assert.DoesNotContain(Descendants<Border>(cv), b => (b.Tag as string) == "loading-pill");

        // Source checks: the status labels the plan names exist in the chat brain.
        var src = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.Contains("SetMode(\"Thinking…\")", src);
        Assert.Contains("\"Searching web…\"", src);
        Assert.Contains("Checking weather…", src);
        Assert.Contains("ImageEngine.CreatingLabel", src);
        Assert.Contains("Tag = \"loading-pill\"", src);
        Assert.Contains("Tag = \"typing-dots\"", src);
        Assert.DoesNotContain("loading-label", src);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [AvaloniaFact]
    public void Chat_ResponseCard_MatchesMobileStyle_FlatRounded24_CompactPadding_NoAvatar_ActionRow()
    {
        Fresh();
        var win = ShowWindow();
        var conv = new Conversation { Id = "style-chat", Title = "Style" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Say hi", At = DateTime.Now.AddMinutes(-1) });
        conv.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "Hello! **Solar** here — how can I help today?", At = DateTime.Now });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("style-chat");
        Wait(500);
        var cv = win.ViewAs<ChatView>("chat")!;
        var card = Descendants<Border>(cv).First(b => (b.Tag as string) == "response-card");
        Assert.Equal(24, card.CornerRadius.TopLeft);
        // 6.1.0 — generous 20×16 padding on the pure-white answer card.
        Assert.Equal(20, card.Padding.Left);
        Assert.Equal(16, card.Padding.Top);
        Assert.Equal(HorizontalAlignment.Stretch, card.HorizontalAlignment);
        Assert.DoesNotContain(Descendants<Image>(card), _ => true); // no AI avatar
        // subtle bottom action row: Reply · Copy · Read aloud · Regenerate
        var labels = Texts(cv).Select(t => t.Text).ToList();
        Assert.Contains("Reply", labels);
        Assert.Contains("Copy", labels);
        Assert.Contains("Read aloud", labels);
        Assert.Contains("Regenerate", labels);
        // Markdown rendered inside the card
        Assert.Contains(Descendants<MarkdownView>(card), _ => true);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 7. mobile AI brain + smart search gating */

    [Fact]
    public void SmartSearchGate_DoesNotSearchGreetings_Explanations_Coding_Math_Translation_OrCreative()
    {
        foreach (var p in new[]
        {
            "hi", "Hello!", "hey there", "hi, how are you?", "Good morning", "thanks!", "ok",
            "Explain how photosynthesis works", "Explain recursion to a child",
            "Write a kotlin function to reverse a string",
            "Write a short poem about the sea", "Tell me a joke",
            "what is 18 * 24", "what is 25% of 50",
            "translate this to Persian: Good morning",
            "Rewrite this sentence more clearly: the meeting was postponed",
            "who are you?", "what model do you use?", "continue", "more",
            "Write a haiku about rain",
        })
            Assert.False(SearchBrain.ShouldRunWebSearch(p), $"should NOT search: {p}");
        Assert.False(SearchBrain.ShouldRunWebSearch(""));
        Assert.False(SearchBrain.ShouldRunWebSearch("   "));
    }

    [Fact]
    public void SmartSearchGate_SearchesLiveNews_Prices_Scores_Entities_AndExplicitSearch()
    {
        foreach (var p in new[]
        {
            "What is the latest news on the Mars mission?",
            "Who won the game today?",
            "/search best coffee grinder",
            "What is the price of Bitcoin right now?",
            "What's the weather in Tokyo tomorrow?",
            "latest version of Windows 11",
            "Who is the CEO of OpenAI in 2026?",
            "What is the capital of France?",
            "What is the Eiffel Tower?",
            "TSLA stock price today",
            "What happened in the election this week?",
            "https://example.com/article",
        })
            Assert.True(SearchBrain.ShouldRunWebSearch(p), $"should search: {p}");

        // Elliptical follow-up inherits the previous live question.
        var history = new List<ChatMessage>
        {
            new() { Role = ChatRole.User, Content = "What is the latest version of Android?" },
            new() { Role = ChatRole.Assistant, Content = "Android 17." },
        };
        Assert.True(SearchBrain.ShouldRunWebSearch("When is it released?", history));
    }

    [Fact]
    public void SearchQueryBuilder_CleansConversationalPrompts_AndKeepsEntities()
    {
        Assert.Equal("latest price of Bitcoin", SearchBrain.BuildSearchQuery("What is the latest price of Bitcoin right now?"));
        Assert.Equal("weather in New York", SearchBrain.BuildSearchQuery("Hey, can you tell me the weather in New York today please?"));
        Assert.Equal("latest Windows 11 version", SearchBrain.BuildSearchQuery("What is the latest version of Windows 11?"));
        Assert.Contains("capital of France", SearchBrain.BuildSearchQuery("What is the capital of France?"));
        // Elliptical follow-up merges the previous user turn.
        var history = new List<ChatMessage> { new() { Role = ChatRole.User, Content = "latest iPhone release date" } };
        var q = SearchBrain.BuildSearchQuery("and its price?", history);
        Assert.Contains("iPhone", q);
        Assert.Contains("price", q);
        Assert.True(q.Length <= 160);
    }

    [Fact]
    public void WebSearchContext_IsGroundedForTheAI_NeverARawBulletDump()
    {
        var report = new SearchReport
        {
            Query = "latest AI news",
            Live = true,
            EnginesOk = { "DuckDuckGo", "Bing" },
            Items =
            {
                new SearchResultItem { Title = "AI summit opens in Paris", Url = "https://www.reuters.com/ai-summit", Snippet = "World leaders met today to discuss AI rules.", Publisher = "Reuters", Domain = "reuters.com", Published = "2026-12-27" },
                new SearchResultItem { Title = "New model released", Url = "https://www.bbc.com/news/model", Snippet = "A new open model was announced.", Publisher = "BBC", Domain = "bbc.com" },
            },
        };
        var ctx = SearchBrain.FormatWebSearchContext("latest AI news", report, new DateTime(2026, 12, 27, 9, 0, 0, DateTimeKind.Utc));
        Assert.Contains("GROUNDING INSTRUCTIONS", ctx);
        Assert.Contains("Today's date is 2026-12-27", ctx);
        Assert.Contains("Do NOT say you cannot access the internet", ctx);
        Assert.Contains("one natural, direct, concise answer", ctx.ToLowerInvariant());
        Assert.Contains("Never dump the results as a bullet list", ctx);
        Assert.Contains("[1] AI summit opens in Paris", ctx);
        Assert.Contains("Source: Reuters", ctx);
        Assert.Contains("https://www.reuters.com/ai-summit", ctx);
        Assert.Contains("Snippet: World leaders met today", ctx);

        // News digest grounding for the top-news intent.
        var articles = new List<NewsArticle>
        {
            new() { Title = "Quiet morning across markets", Publisher = "Reuters", Url = "https://www.reuters.com/markets", Summary = "Markets opened flat.", Published = DateTime.Now.AddHours(-2) },
        };
        var news = SearchBrain.FormatNewsContext(articles, DateTime.Now, 8);
        Assert.Contains("Today's top news", news);
        Assert.Contains("[1] Quiet morning across markets — Reuters", news);
        Assert.Contains("short, natural, intelligent briefing", news);

        // URL extraction for pasted links.
        var urls = SearchBrain.ExtractUrls("check this https://example.com/a?b=1 and www.bbc.com/news and not-a-url");
        Assert.Contains("https://example.com/a?b=1", urls);
        Assert.Contains("https://www.bbc.com/news", urls);
    }

    [Fact]
    public async Task AiEngine_IsTheFullMobileSixRouteCascade_AndSendsContextToTheModel()
    {
        var ai = new AiEngine { StreamDelayMs = 0 };
        var routes = ai.Routes.Select(r => r.Id).ToList();
        // 6.1.0 — live-probed cascade: strongest/fastest first, then the keyless no-signup hosts,
        // then the Kilo/Nemotron fallbacks and OVH/Pollinations last-resort routes.
        Assert.Equal(new[] { "kilo-solar", "flm", "kilo-auto", "vireonix", "apiaifree", "apisfreellm", "apillmfree", "freeai", "kilo-super", "kilo-openrouter", "kilo-lightning", "ovh-deepseek", "ovh-gptoss", "ovh-mistral", "pollinations" }, routes);
        Assert.Equal("upstage/solar-mini-4-5-free", ai.Routes[0].Model);
        Assert.Equal("auto", ai.Routes[1].Model);
        Assert.Contains("flm.stonech.at", ai.Routes[1].Url);
        Assert.Equal("kilo-auto/free", ai.Routes[2].Model);
        Assert.Equal("auto", ai.Routes[3].Model);
        Assert.Contains("vireonix.ai", ai.Routes[3].Url);
        Assert.Equal("free-ai", ai.Routes[4].Model);
        Assert.Equal("auto", ai.Routes[7].Model);
        Assert.Equal("nvidia/nemotron-3.5-super-vl:free", ai.Routes[8].Model);
        Assert.Equal("openrouter/free", ai.Routes[9].Model);
        Assert.Equal("nvidia/nemotron-3.5-lightning:free", ai.Routes[10].Model);
        Assert.Equal("DeepSeek-V4.1-Flash-1017", ai.Routes[11].Model);
        Assert.Equal("gpt-oss-120b", ai.Routes[12].Model);
        Assert.Equal("Mistral-Small-3.2-24B-Instruct-2506", ai.Routes[13].Model);
        Assert.Equal("openai", ai.Routes[14].Model);
        Assert.True(ai.Routes[0].ReasoningExclude);
        Assert.True(ai.Routes[2].ReasoningExclude);
        Assert.True(ai.Routes[8].ReasoningExclude);
        Assert.True(ai.Routes[9].ReasoningExclude);
        Assert.True(ai.Routes[10].ReasoningExclude);

        // The model receives ALL context blocks (memory + grounded search) inside its system prompt,
        // and the crisp anti-bloat guidance is part of the system prompt.
        var handler = new FakeHandler(req => FakeHandler.Json("{\"choices\":[{\"message\":{\"content\":\"Short, direct answer.\"}}]}"));
        var ai2 = new AiEngine(handler) { StreamDelayMs = 0 };
        await ai2.ChatAsync(new[]
        {
            new ChatMessage { Role = ChatRole.System, Content = "Remembered facts — use only when relevant:\nPrefers concise answers" },
            new ChatMessage { Role = ChatRole.System, Content = "GROUNDING INSTRUCTIONS — follow these for this reply:\nSources: [1] Reuters" },
            new ChatMessage { Role = ChatRole.User, Content = "What is the latest AI news?" },
        });
        var body = handler.Bodies[0];
        Assert.Contains("Behavioral Prompt: Solar", body);
        Assert.Contains("Crisp & Proportionate", body);
        Assert.Contains("Remembered facts", body);
        Assert.Contains("GROUNDING INSTRUCTIONS", body);
        Assert.Contains("temperature", body);
        Assert.Contains("max_tokens", body);

        // A 429 on the first route cascades to the next live route (flm), and the
        // reasoning-exclude route sends reasoning.exclude=true to the gateway.
        int n = 0;
        var h2 = new FakeHandler(req => { n++; return n == 1 ? FakeHandler.Json("{}", HttpStatusCode.TooManyRequests) : FakeHandler.Json("{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}"); });
        var r = await new AiEngine(h2) { StreamDelayMs = 0 }.ChatAsync(new[] { new ChatMessage { Role = ChatRole.User, Content = "hello" } });
        Assert.Equal("flm", r.Route);
        Assert.Equal(2, h2.Bodies.Count);
        Assert.Contains("\"reasoning\":{\"exclude\":true}", h2.Bodies[0].Replace(" ", ""));
        Assert.Contains("\"model\":\"auto\"", h2.Bodies[1].Replace(" ", ""));
        var aiSrc = Source("src/Solar.Core/Services/AiEngine.cs");
        Assert.Contains("reasoning = new { exclude = true }", aiSrc);
    }

    [Fact]
    public void ChatView_UsesSmartGating_AIGroundedContext_AndNeverDumpsRawSearchLinks()
    {
        var src = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.Contains("SearchEngine.ShouldAutoSearch(text, history)", src);
        Assert.Contains("SearchEngine.BuildSearchQuery(text, history)", src);
        Assert.Contains("SearchBrain.FormatWebSearchContext(report.Query, report, DateTime.UtcNow)", src);
        Assert.Contains("SearchBrain.FormatNewsContext(batch.Articles, DateTime.Now, 8)", src);
        Assert.Contains("SearchBrain.ExtractUrls(text)", src);
        // The old unconditional search and the raw search bullet dump are gone.
        Assert.DoesNotContain("bool autoSearch = !fromRegenerate;", src);
        Assert.DoesNotContain("Live search found these sources", src);
        Assert.DoesNotContain("report = await Sh.Search.SearchAsync(query, 8, ct);", src);
        // Top news is now summarized by the AI cascade (not a raw list), with a concise digest only as offline fallback.
        Assert.Contains("var newsReply = await Sh.Ai.ChatAsync(newsMessages", src);
        Assert.Contains("Sh.Ai.ChatAsync(aiMessages", src);
        // Search only runs when the smart gate says so (6.1.0 adds explicit “search the web for …”).
        var gateIndex = src.IndexOf("bool wantSearch = !fromRegenerate && (SearchEngine.ShouldAutoSearch(text, history) || ExplicitSearchRx.IsMatch(text));", StringComparison.Ordinal);
        Assert.True(gateIndex > 0, "smart search gate call missing");
        Assert.True(src.IndexOf("if (wantSearch)", gateIndex, StringComparison.Ordinal) > gateIndex);

        // Prompt: crisp-answer guidance and grounding rules are in the system prompt.
        var prompts = Source("src/Solar.Core/Data/SolarPrompts.cs");
        Assert.Contains("CrispAnswerPrompt", prompts);
        Assert.Contains("Answer Style — Crisp & Proportionate", prompts);
        Assert.Contains("never dump raw search results", prompts);
        var sp = SolarPrompts.BuildSystemPrompt();
        Assert.Contains("Behavioral Prompt: Solar", sp);
        Assert.Contains("Execution & Continuity", sp);
        Assert.Contains("Crisp & Proportionate", sp);
        Assert.Contains("Never mention any underlying API, provider, model, backend or vendor name", sp);
    }

    /* ================================================================== 8. powerhouse systems kept */

    [Fact]
    public void PowerhouseSystems_AreAllPresent()
    {
        Assert.Equal(523, Solar.Core.Data.NewsCatalog.Feeds.Length);
        Assert.Equal(43, Solar.Core.Data.ConnectorsData.All.Length);
        Assert.Equal(36, Solar.Core.Data.IdeasData.Cards.Length);
        var chat = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.Contains("Sh.Image.GenerateAsync", chat);
        Assert.Contains("new WeatherCard(", chat);
        Assert.Contains("BuildSourcesCard", chat);
        Assert.Contains("Sh.Browser.FetchAsync", chat);
        Assert.Contains("MemoryService.BuildContext", chat);
        // 4.5.0 — voice-to-text is gone from ChatView; read-aloud TTS is kept.
        Assert.DoesNotContain("StartRecording", chat);
        Assert.DoesNotContain("TranscribeAsync", chat);
        Assert.DoesNotContain("composer-mic", chat);
        Assert.Contains("Sh.Ai.TtsAsync", chat);
        Assert.Contains("ReadAloudAsync", chat);
        Assert.Contains("public async Task<AttachmentInfo?> AttachBytesAsync", chat);
        var settings = Source("src/Solar.Desktop/Views/SettingsView.cs");
        foreach (var page in new[] { "appearance", "voice", "history", "memory", "connectors", "privacy", "data", "about" })
            Assert.Contains($"(\"{page}\"", settings);
        Assert.Contains("HasSeenWelcome", Source("src/Solar.Core/Models/Models.cs"));
        Assert.Contains("ReplayWelcome", Source("src/Solar.Desktop/Views/MainWindow.axaml.cs"));
        Assert.Contains("WelcomeOverlay", Source("src/Solar.Desktop/Views/MainWindow.axaml.cs"));
        Assert.Contains("AppLock", Source("src/Solar.Core/Services/AppLock.cs"));
        Assert.Contains("ToggleAnonymous", Source("src/Solar.Desktop/Views/Shell.cs"));
        Assert.Contains("GenerateAsync", Source("src/Solar.Core/Services/ImageEngine.cs"));
        Assert.Contains("SkeletonNewsCardCount = 6", Source("src/Solar.Desktop/Views/ExploreView.cs"));
    }
}
