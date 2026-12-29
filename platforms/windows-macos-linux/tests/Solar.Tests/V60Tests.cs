using System.Diagnostics;
using System.IO.Compression;
using System.Net;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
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
/// Solar 6.1.0 acceptance tests — Mohammed's 2026-12-28 real Windows 11 test report ([#13912]):
///   “All modes and features should be enabled by default on the chat page, and the ability to
///    enable or disable them should be removed … The user interface freezes when writing code …
///    Currency prices are also displayed in the Explore section. The code window is displayed by
///    Windows 11 and can be resized. Fixed the issue where the options list was not displayed and
///    went to the back of the page in the browser. Fixed the problem of code not being previewed in
///    the code editor. All features must work and not be demos.”
/// Verified here:
///  1. Every Chat mode ON by default; legacy solar-data.json migrated once; Chat page + `+` menu have
///     zero mode/enable-disable controls (only “Attach file or image”).
///  2. Coding pipeline runs off the UI thread, coalesces live Coding-card updates in place at
///     ≥ 100 ms without rebuilding Chat, debounces + background-tokenizes syntax highlighting with
///     caps/gutter virtualization (5,000 lines stays fast), writes the real _preview/index.html.
///  3. Live MarketEngine FX (Yahoo Finance → Frankfurter → Open ExchangeRate fallback, static parse
///     with real captured payloads + live probe, never fake rates) and the Explore Currency Prices
///     card in the exact Weather → Stock Market → Currency Prices → news-row order.
///  4. Shared Win11Frame/Win11Chrome for BrowserWindow + CodingWindow: DWM rounded corners + dark
///     titlebar, DPI-scaled 8 px border, 8-edge WM_NCHITTEST resize + HTMAXBUTTON Snap Layouts;
///     CodingWindow CanResize, MinWidth 900, MinHeight 600, 1280×800 default, owned by MainWindow.
///  5. WebView2 airspace: browser popovers/menu/suggestions/bookmark cards/download-ask are real
///     top-level Popups (ShouldUseOverlayLayer=false); History/Downloads dock beside the page and
///     the Find bar docks above it — BrowserAirspace audit proves zero overlap with the page host.
///  6. CodingWindow preview: dedicated WebView2Coding profile, queued NavigateToString /
///     NavigateVirtualPreview before ready, virtual host solar-preview.local + _preview/index.html,
///     non-zero visible host bounds, lifecycle log lines + Retry button fallback; Rename popup.
///  7. Zero-demo audit: no demo/mock/coming-soon/TODO UI strings, no dead button handlers.
///  8. Packaging: deps.json ↔ payload.zip 1:1, RT_MANIFEST 1,597 / 1,891 B, version 6.1.0.
/// </summary>
public class V60Tests
{
    private static string Seen()
    {
        var dir = TestEnv.TempDir("v60seen");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        Environment.SetEnvironmentVariable("SOLAR_PROJECTS_DIR", Path.Combine(dir, "Projects"));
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
    private static Control? ByTag(Visual root, string tag) => Descendants<Control>(root).FirstOrDefault(c => (c.Tag as string) == tag);
    private static Color C(IBrush b) => ((ISolidColorBrush)b).Color;

    private static void Wait(int ms)
    {
        var sw = Stopwatch.StartNew();
        do { Dispatcher.UIThread.RunJobs(); Thread.Sleep(8); } while (sw.ElapsedMilliseconds < ms);
        Dispatcher.UIThread.RunJobs();
    }

    private static MainWindow ShowWindow(double width = 1120, double height = 740)
    {
        var win = new MainWindow { Width = width, Height = height };
        win.Show();
        Wait(450);
        return win;
    }

    private static void Click(Window win, Visual target)
    {
        var top = TopLevel.GetTopLevel(target) ?? win;
        var pt = target.TranslatePoint(new Point(target.Bounds.Width / 2, target.Bounds.Height / 2), top);
        Assert.NotNull(pt);
        top.MouseMove(pt!.Value, RawInputModifiers.None);
        Wait(30);
        top.MouseDown(pt.Value, MouseButton.Left, RawInputModifiers.None);
        top.MouseUp(pt.Value, MouseButton.Left, RawInputModifiers.None);
        Wait(200);
    }

    private static string SampleHtml() => "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n  <meta charset=\"UTF-8\" />\n  <title>Interactive Calculator</title>\n  <link rel=\"stylesheet\" href=\"styles.css\" />\n</head>\n<body>\n  <h1>Interactive Calculator</h1>\n  <div id=\"display\">0</div>\n  <script src=\"app.js\"></script>\n</body>\n</html>";
    private static string SampleCss() => "body { margin: 0; background: #0f1115; color: #fff; }\nh1 { font-size: 22px; }";
    private static string SampleJs() => "const display = document.getElementById('display');\nlet current = '';\nfunction render() { display.textContent = current || '0'; }\nconsole.log('Calculator ready');\nrender();";

    private static CodingProject SampleProject(string id = "v60-calc")
    {
        var project = new CodingProject
        {
            Id = id, Title = "Interactive Calculator", Prompt = "Build a calculator app",
            Summary = "A polished dark calculator with working arithmetic.", Language = "HTML · CSS · JS", EntryFile = "index.html",
            CreatedAt = DateTime.Now.AddMinutes(-2), UpdatedAt = DateTime.Now.AddMinutes(-1),
        };
        project.Files.Add(new CodeFile { Name = "index.html", Content = SampleHtml(), Language = "html", UpdatedAt = DateTime.Now });
        project.Files.Add(new CodeFile { Name = "styles.css", Content = SampleCss(), Language = "css", UpdatedAt = DateTime.Now });
        project.Files.Add(new CodeFile { Name = "app.js", Content = SampleJs(), Language = "javascript", UpdatedAt = DateTime.Now });
        CodingEngine.SaveProject(project);
        return project;
    }

    private static FxSnapshot SampleFx(DateTime now, bool live = true)
    {
        var snap = new FxSnapshot { FetchedAt = now, Live = live, Source = live ? "Yahoo Finance" : "Yahoo Finance", Error = live ? "" : "offline" };
        var defs = new (string Key, string Symbol, string Name, string Base, string Quote, double Price, double Prev)[]
        {
            ("eurusd", "EURUSD=X", "EUR/USD", "EUR", "USD", 1.0670, 1.0704),
            ("gbpusd", "GBPUSD=X", "GBP/USD", "GBP", "USD", 1.2758, 1.2796),
            ("usdjpy", "JPY=X", "USD/JPY", "USD", "JPY", 162.67, 161.80),
            ("usdchf", "CHF=X", "USD/CHF", "USD", "CHF", 0.8651, 0.8625),
            ("usdcad", "CAD=X", "USD/CAD", "USD", "CAD", 1.4372, 1.4341),
            ("usdaud", "AUDUSD=X", "USD/AUD", "USD", "AUD", 1.5370, 1.5423),
        };
        foreach (var d in defs)
        {
            double change = d.Price - d.Prev;
            snap.Quotes.Add(new FxQuote
            {
                Key = d.Key, Symbol = d.Symbol, Name = d.Name, Base = d.Base, Quote = d.Quote,
                Price = d.Price, PreviousClose = d.Prev, Change = change, HasChange = true, ChangePercent = change / d.Prev * 100,
                Spark = Enumerable.Range(0, 30).Select(i => d.Prev + (d.Price - d.Prev) * (i / 29.0) + Math.Sin(i * 0.6) * d.Price * 0.0012).ToList(),
                QuoteTime = now, Source = "Yahoo Finance", QuoteUrl = MarketEngine.QuotePageUrl(d.Symbol),
            });
        }
        return snap;
    }

    private static BrowserPage Page(string url, string title, params string[] paragraphs)
    {
        var page = new BrowserPage { Url = url, FinalUrl = url, Title = title, Live = true, FetchedAt = DateTime.Now, Bytes = 4096 };
        foreach (var p in paragraphs) page.Blocks.Add(new BrowserBlock { Kind = "paragraph", Text = p });
        if (paragraphs.Length == 0) page.Blocks.Add(new BrowserBlock { Kind = "paragraph", Text = title + " body text." });
        return page;
    }

    /* ================================================================== 1. Chat: all modes ON, zero toggles */

    [AvaloniaFact]
    public void ChatModes_AllOnByDefault_MigratesLegacy_LegacyOffBecomesOn_AndChatHasZeroToggles_PlusMenuOnlyAttaches()
    {
        Seen();
        // ---- fresh AppSettings defaults: every Chat mode ON out of the box
        var fresh = new AppSettings();
        Assert.True(fresh.AgentMode);
        Assert.True(fresh.SearchEnabled);
        Assert.True(fresh.BrowserControlEnabled);
        Assert.Equal(AgentPermission.Allow, AgentEngine.GetPermission(fresh, AgentEngine.ToolWebSearch));
        Assert.Equal(AgentPermission.Allow, AgentEngine.GetPermission(fresh, AgentEngine.ToolBrowserOpen));
        Assert.Equal(AgentPermission.Allow, AgentEngine.GetPermission(fresh, AgentEngine.ToolFilesRead));
        Assert.Equal(AgentPermission.Allow, AgentEngine.GetPermission(fresh, AgentEngine.ToolImageGenerate));
        Assert.Equal(AgentPermission.Allow, AgentEngine.GetPermission(fresh, AgentEngine.ToolTasks));
        Assert.Equal(AgentPermission.Ask, AgentEngine.GetPermission(fresh, AgentEngine.ToolWindows));
        Assert.Equal(AgentPermission.Ask, AgentEngine.GetPermission(fresh, AgentEngine.ToolClipboard));

        // ---- legacy solar-data.json (5.9.0 and older: Schema 5, modes OFF, permissions off) migrates ON once
        var dir = TestEnv.TempDir("v60migrate");
        var legacy = new AppData { Schema = 5, ModesV6 = false };
        legacy.Settings.HasSeenWelcome = true;
        legacy.Settings.AgentMode = false;
        legacy.Settings.SearchEnabled = false;
        legacy.Settings.BrowserControlEnabled = false;
        legacy.Settings.AgentPermissions[AgentEngine.ToolWebSearch] = AgentEngine.PermOff;
        legacy.Settings.AgentPermissions[AgentEngine.ToolBrowserOpen] = AgentEngine.PermOff;
        legacy.Settings.AgentPermissions[AgentEngine.ToolTasks] = AgentEngine.PermOff;
        legacy.Settings.AgentPermissions[AgentEngine.ToolWindows] = AgentEngine.PermAsk;
        var legacyPath = Path.Combine(dir, "solar-data.json");
        File.WriteAllText(legacyPath, JsonSerializer.Serialize(legacy, new JsonSerializerOptions { WriteIndented = true }));
        var store = new SolarStore(legacyPath);
        store.Load();
        Assert.True(store.Data.Settings.AgentMode);
        Assert.True(store.Data.Settings.SearchEnabled);
        Assert.True(store.Data.Settings.BrowserControlEnabled);
        Assert.Equal(AgentPermission.Allow, AgentEngine.GetPermission(store.Data.Settings, AgentEngine.ToolWebSearch));
        Assert.Equal(AgentPermission.Allow, AgentEngine.GetPermission(store.Data.Settings, AgentEngine.ToolBrowserOpen));
        Assert.Equal(AgentPermission.Allow, AgentEngine.GetPermission(store.Data.Settings, AgentEngine.ToolTasks));
        Assert.Equal(AgentPermission.Ask, AgentEngine.GetPermission(store.Data.Settings, AgentEngine.ToolWindows));
        Assert.True(store.Data.ModesV6);
        Assert.Equal(6, store.Data.Schema);
        // once migrated, a later manual choice is respected (migration never re-runs)
        store.Data.Settings.AgentPermissions[AgentEngine.ToolBrowserOpen] = AgentEngine.PermAsk;
        store.Save();
        var reloaded = new SolarStore(legacyPath);
        reloaded.Load();
        Assert.Equal(AgentPermission.Ask, AgentEngine.GetPermission(reloaded.Data.Settings, AgentEngine.ToolBrowserOpen));

        // ---- live Chat page: ZERO mode toggles / enable-disable switches / chips / selection items
        var win = ShowWindow();
        var cv = win.ViewAs<ChatView>("chat")!;
        var chatTree = Descendants<Control>(cv);
        Assert.DoesNotContain(chatTree, c => c is SolarSwitch);
        Assert.DoesNotContain(chatTree, c => c is ToggleSwitch);
        Assert.DoesNotContain(chatTree, c => c is CheckBox);
        Assert.DoesNotContain(chatTree, c => ((c.Tag as string) ?? "").StartsWith("chat-mode"));
        var chatLabels = Joined(cv);
        Assert.DoesNotContain("Disable", chatLabels);
        Assert.DoesNotContain("Enable", chatLabels);
        Assert.Contains("Agent Mode", Source("src/Solar.Desktop/Views/SettingsView.cs")); // only Settings still documents it

        // + menu: ONLY the plain “Attach file or image” item — zero feature toggles or mode items
        Assert.Equal(new[] { "attach" }, ChatView.ToolsMenuKeys);
        cv.OpenToolsMenu();
        Wait(300);
        Assert.True(cv.ToolsMenuOpen);
        var toolTags = Descendants<Border>(win.MenuLayerContent!).Where(b => ((b.Tag as string) ?? "").StartsWith("chat-tool-")).Select(b => b.Tag as string).ToList();
        Assert.Equal(new[] { "chat-tool-attach" }, toolTags);
        var menuText = Joined(win.MenuLayerContent!);
        Assert.Contains("Attach file or image", menuText);
        foreach (var gone in new[] { "Build code / app", "Generate image", "Search the web", "Check weather", "Check markets", "Open browser", "Add task" })
            Assert.DoesNotContain(gone, menuText);
        win.HideChatMenu();
        Wait(150);

        // automatic routing handles every feature from a plain prompt without any toggle
        Assert.Equal("weather", ChatView.ClassifyIntent("What’s the weather in New York?"));
        Assert.Equal("markets", ChatView.ClassifyIntent("How are the stock markets doing today?"));
        Assert.Equal("markets", ChatView.ClassifyIntent("What is the bitcoin price?"));
        Assert.Equal("tasks", ChatView.ClassifyIntent("add a task: Call the dentist tomorrow at 10"));
        Assert.Equal("browser", ChatView.ClassifyIntent("open example.com"));
        Assert.Equal("image", ChatView.ClassifyIntent("Generate an image of a quiet winter morning"));
        Assert.Equal("search", ChatView.ClassifyIntent("search the web for latest AI news"));
        Assert.Equal("news", ChatView.ClassifyIntent("What’s the top news today?"));
        var chatSrc = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.Contains("public bool SearchEnabled => true;", chatSrc);
        Assert.Contains("public static readonly string[] ToolsMenuKeys = { \"attach\" };", chatSrc);
        Assert.DoesNotContain("Build code / app", chatSrc);
        Assert.DoesNotContain("Generate image of", chatSrc);
        Assert.DoesNotContain("SolarSwitch", chatSrc);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. Zero-freeze coding pipeline */

    [Fact]
    public async Task CodingEngine_GenerateAsync_ParsesAndSavesOffCallerThread_AndWritesPreviewBundle()
    {
        var dir = TestEnv.TempDir("v60engine");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        Environment.SetEnvironmentVariable("SOLAR_PROJECTS_DIR", Path.Combine(dir, "Projects"));
        int callerThread = Environment.CurrentManagedThreadId;
        int readyThread = -1;
        var handler = new FakeHandler(_ => FakeHandler.Json(JsonSerializer.Serialize(new
        {
            choices = new[] { new { message = new { content = "<<<FILE:index.html>>>\n<!DOCTYPE html><html><head><link rel=\"stylesheet\" href=\"styles.css\"></head><body><h1>Hello</h1><script src=\"app.js\"></script></body></html>\n<<<END>>>\n<<<FILE:styles.css>>>\nh1 { color: #ff6d4d; }\n<<<END>>>\n<<<FILE:app.js>>>\nconsole.log('hi');\n<<<END>>>" } } }
        })));
        using var ai = new AiEngine(handler);
        using var cts = new CancellationTokenSource(TimeSpan.FromSeconds(50));
        var res = await CodingEngine.GenerateAsync(ai, "Build a hello page", s => { if (s == "Ready") readyThread = Environment.CurrentManagedThreadId; }, cts.Token);
        Assert.True(res.Ok, res.Error);
        Assert.NotNull(res.Project);
        Assert.Contains("Hello", res.Project!.Files.First(f => f.Name == "index.html").Content);
        Assert.Equal(3, res.Project.Files.Count);
        Assert.True(File.Exists(Path.Combine(CodingEngine.ProjectDir(res.Project.Id), "index.html")));
        // Parse + SaveProject run inside Task.Run (Ready callback fires on a pool thread, never the caller/UI thread)
        Assert.True(readyThread > 0);
        Assert.NotEqual(callerThread, readyThread);

        // preview bundle: real _preview/index.html written on disk with inlined CSS/JS + console bridge
        var (folder, indexPath) = CodingEngine.WritePreviewBundle(res.Project);
        Assert.EndsWith(CodingEngine.PreviewSubdir, folder);
        Assert.True(File.Exists(indexPath));
        var html = File.ReadAllText(indexPath);
        Assert.Contains("<style>", html);
        Assert.Contains("h1 { color: #ff6d4d; }", html);
        Assert.Contains("console.log('hi');", html);
        Assert.Contains("solarConsole", html);
        Assert.DoesNotContain("<link rel=\"stylesheet\"", html);
        Assert.Equal("solar-preview.local", CodingEngine.PreviewVirtualHost);
        Assert.Equal("https://solar-preview.local/index.html", CodingEngine.PreviewVirtualUrl);

        // source guarantees: background work in engine, chat, window, highlighter caps
        var engineSrc = Source("src/Solar.Core/Services/CodingEngine.cs");
        Assert.Contains("await Task.Run(() =>", engineSrc);
        Assert.Contains("ConfigureAwait(false)", engineSrc);
        var chatSrc = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.Contains("Task.Run(() => ProjectCodeText(project))", chatSrc);
        Assert.Contains("Task.Run(() => CodingEngine.ExportZip(project))", chatSrc);
        Assert.DoesNotContain(".GetAwaiter().GetResult()", chatSrc);
        var cwSrc = Source("src/Solar.Desktop/Views/CodingWindow.cs");
        Assert.Contains("Task.Run(() =>", cwSrc);
        Assert.DoesNotContain(".GetAwaiter().GetResult()", cwSrc);
        Assert.DoesNotContain(".Wait()", cwSrc);
        var hlSrc = Source("src/Solar.Core/TextUtil.cs");
        Assert.Contains("MaxHighlightChars", hlSrc);
        Assert.Contains("MaxHighlightTokens", hlSrc);
        Assert.Contains("ConcurrentDictionary<string, Regex>", hlSrc);
    }

    [AvaloniaFact]
    public void ChatCodingCard_CoalescesStatusUpdates_InPlace_At100msPlus_NeverRebuildsChat()
    {
        Seen();
        var win = ShowWindow();
        var conv = new Conversation { Id = "v60-coding", Title = "Coding" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Build a calculator app", At = DateTime.Now.AddMinutes(-1) });
        var assistant = new ChatMessage
        {
            Role = ChatRole.Assistant, At = DateTime.Now, CodeStatus = "coding", CodeTitle = "Calculator",
            CodeSummary = "Planning architecture…",
        };
        conv.Messages.Add(assistant);
        win.Sh.Data.Conversations.Insert(0, conv);
        win.Navigate("chat");
        win.OpenConversation(conv.Id);
        Wait(480);
        var cv = win.ViewAs<ChatView>("chat")!;
        Assert.True(ChatView.CodingStatusThrottleMs >= 100);

        var cardBefore = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "coding-card");
        Assert.NotNull(cardBefore);
        var subBefore = Descendants<TextBlock>(cardBefore!).FirstOrDefault(t => (t.Tag as string) == "coding-subtitle");
        Assert.NotNull(subBefore);
        Assert.Equal("Planning architecture…", subBefore!.Text);

        // rapid-fire statuses: throttled to at most one in-place update per ≥100 ms, only latest shown
        cv.EnqueueCodingStatus(assistant, "Writing index.html…");
        cv.EnqueueCodingStatus(assistant, "Writing styles.css…");
        cv.EnqueueCodingStatus(assistant, "Writing app.js…");
        cv.EnqueueCodingStatus(assistant, "Checking files & syntax…");
        Assert.True(cv.CodingStatusThrottlerRunning);
        Assert.Equal(0, cv.CodingCardInPlaceUpdates);
        Assert.Equal("Planning architecture…", subBefore.Text);
        Wait(190);
        Assert.Equal(1, cv.CodingCardInPlaceUpdates);
        Assert.Equal("Checking files & syntax…", subBefore.Text);
        Assert.False(cv.CodingStatusThrottlerRunning);
        // SAME card instance — the Chat message list was NOT rebuilt while coding
        var cardAfter = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "coding-card");
        Assert.Same(cardBefore, cardAfter);
        var subAfter = Descendants<TextBlock>(cardAfter!).FirstOrDefault(t => (t.Tag as string) == "coding-subtitle");
        Assert.Same(subBefore, subAfter);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 3. CodingWindow debounce / virtualize / preview */

    [AvaloniaFact]
    public void CodingWindow_DebouncesHighlight_StaysFastOnLargeFiles_AndPreviewIsNeverSilent()
    {
        Seen();
        var win = ShowWindow();
        var project = SampleProject("v60-window");
        win.Sh.Data.Projects.Insert(0, project);
        win.Sh.Save();
        var cw = win.OpenCodingProject(project.Id)!;
        Wait(560);
        Assert.NotNull(cw);
        Assert.Equal(150, CodingWindow.HighlightDebounceMs);
        Assert.Equal(150, CodingWindow.HighlightDebounceMs);
        Assert.False(cw.HighlightCapped);
        Assert.False(cw.GutterVirtualized);

        // ---- 5,000-line file: EditorSetText itself must return fast (no tokenizing on UI thread)
        cw.SelectFile("app.js");
        var big = string.Join("\n", Enumerable.Range(0, 5000).Select(i => $"const value{i} = {i}; // generated line {i}"));
        var sw = Stopwatch.StartNew();
        cw.EditorSetText(big);
        sw.Stop();
        Assert.True(sw.ElapsedMilliseconds < 700, $"EditorSetText blocked the UI thread for {sw.ElapsedMilliseconds} ms");
        Assert.True(cw.HighlightPending, "highlight is debounced, not computed synchronously");
        Assert.Equal(5000, cw.EditorLineCount);
        Wait(320);
        Assert.False(cw.HighlightPending);
        Assert.True(cw.HighlightCapped); // > 160k chars / > 2,500 lines → plain single-run mode
        Assert.True(cw.GutterVirtualized);
        Assert.InRange(cw.GutterRenderedLines, 1, 240);
        Assert.InRange(cw.GutterFirstLine, 1, 5000 - cw.GutterRenderedLines + 1);
        Assert.Equal(0, cw.HighlightTokenCount);
        // gutter is virtualized: only ≤ 240 line numbers rendered, not 5,000
        var gutterLines = (cw.LineNumbersText ?? "").Split('\n').Length;
        Assert.Equal(cw.GutterRenderedLines, gutterLines);
        Assert.True(gutterLines <= 240);

        // ---- 600-line file: still highlighted, tokens computed off UI thread, gutter virtualized
        var medium = string.Join("\n", Enumerable.Range(0, 600).Select(i => $"function run{i}() {{ return {i} + 1; }} // line {i}"));
        cw.EditorSetText(medium);
        Assert.True(cw.HighlightPending);
        Wait(320);
        Assert.False(cw.HighlightCapped);
        Assert.True(cw.HighlightTokenCount > 100, "medium file keeps syntax tokens: " + cw.HighlightTokenCount);
        Assert.True(cw.GutterVirtualized);
        Assert.InRange(cw.GutterRenderedLines, 1, 240);

        // ---- debounce coalesces rapid edits (only the final text is tokenized)
        cw.EditorSetText("const a = 1;");
        cw.EditorSetText("const b = 2;\nconst c = 3;");
        cw.EditorSetText("const d = 4;\nconst e = 5;\nconst f = 6;");
        Wait(300);
        Assert.Equal(3, (cw.LineNumbersText ?? "").Split('\n').Length);
        Assert.Equal(3, cw.EditorLineCount);

        // ---- preview NEVER silent: status + URL + fallback with outline (Linux headless native fallback)
        Wait(320);
        Assert.False(cw.PreviewHostActive);
        Assert.False(cw.PreviewHostFailed);
        Assert.True(cw.PreviewFallbackVisible);
        Assert.Contains("solar://preview/", cw.PreviewUrlText);
        Assert.Contains("native preview", cw.PreviewStatus);
        Assert.Contains("Preview", Source("src/Solar.Desktop/Views/CodingWindow.cs"));
        var cwSrc = Source("src/Solar.Desktop/Views/CodingWindow.cs");
        Assert.Contains("Preview initializing", cwSrc);
        Assert.Contains("Preview loaded (virtual host)", Source("src/Solar.Desktop/Views/WebView2Host.cs"));
        Assert.Contains("Preview failed", cwSrc);
        Assert.Contains("Retry preview", cwSrc);
        Assert.Contains("NavigateVirtualPreview", cwSrc);

        // ---- preview WebView2 host profile isolation + queued navigation (never silently dropped)
        var codingProfile = WebView2Host.CodingUserDataFolder;
        Assert.EndsWith(WebView2Host.CodingUserDataFolderName, codingProfile);
        Assert.NotEqual(WebView2Host.UserDataFolder, codingProfile);
        var host = new WebView2Host();
        host.NavigateToString("<html><body>queued</body></html>");
        Assert.True(host.HasPendingOrLoadedPreview);
        host.NavigateVirtualPreview(CodingEngine.PreviewVirtualUrl, CodingEngine.PreviewVirtualHost, Path.Combine(Path.GetTempPath(), "solar-preview-queue"), "<html>fallback</html>");
        Assert.True(host.HasPendingOrLoadedPreview);
        var webSrc = Source("src/Solar.Desktop/Views/WebView2Host.cs");
        Assert.Contains("if (core is null)", webSrc);
        Assert.Contains("_pendingHtml = html;", webSrc);
        Assert.Contains("_pendingVirtualUrl = url;", webSrc);
        Assert.Contains("SetVirtualHostNameToFolderMapping", webSrc);
        Assert.Contains("CoreWebView2HostResourceAccessKind.Allow", webSrc);
        Assert.Contains("CodingUserDataFolderName = \"WebView2Coding\"", webSrc);
        Assert.Contains("UserDataFolderOverride", webSrc);
        Assert.Contains("SizeChanged += (_, e)", cwSrc);
        Assert.Contains("IsVisible = true, MinWidth = 1, MinHeight = 1", cwSrc);

        // ---- CodingWindow popups/overlays use top-level Popup + panes never overlap (CodingAirspace)
        var renBtn = Buttons(cw).FirstOrDefault(b => (b.Tag as string) == "coding-file-rename");
        Assert.NotNull(renBtn);
        renBtn!.RaiseEvent(new RoutedEventArgs(Button.ClickEvent));
        Wait(220);
        Assert.True(cw.RenameOpen);
        Assert.NotNull(cw.RenamePopup);
        Assert.False(cw.RenamePopup!.ShouldUseOverlayLayer);
        Assert.True(BrowserAirspace.IsHwndSafePopup(cw.RenamePopup, cw.RenameCard, cw));
        var audit = cw.AirspaceReport;
        Assert.True(audit.Ok, string.Join("; ", audit.Violations));
        Assert.Contains(audit.Checks, c => c.Contains("rename card"));
        cw.CloseRenameCard();
        Wait(120);
        Assert.False(cw.RenameOpen);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 4. Live FX engine + fallbacks */

    private const string CapturedYahooEurUsd = "{\"chart\":{\"result\":[{\"meta\":{\"currency\":\"USD\",\"symbol\":\"EURUSD=X\",\"regularMarketPrice\":1.0670,\"chartPreviousClose\":1.0704,\"regularMarketTime\":1798480306},\"indicators\":{\"quote\":[{\"close\":[1.0704,1.0690,1.0681,1.0670]}]}}],\"error\":null}}";
    private const string CapturedFrankfurterSeries = "{\"amount\":1.0,\"base\":\"USD\",\"start_date\":\"2026-12-24\",\"end_date\":\"2026-12-28\",\"rates\":{\"2026-12-24\":{\"AUD\":1.5345,\"CAD\":1.4364,\"CHF\":0.8648,\"EUR\":0.93502,\"GBP\":0.78278,\"JPY\":161.95},\"2026-12-28\":{\"AUD\":1.5383,\"CAD\":1.435,\"CHF\":0.86513,\"EUR\":0.93659,\"GBP\":0.78241,\"JPY\":162.57}}}";
    private const string CapturedOpenEr = "{\"result\":\"success\",\"time_last_update_unix\":1798416151,\"base_code\":\"USD\",\"rates\":{\"USD\":1,\"AUD\":1.536095,\"CAD\":1.43,\"CHF\":0.86,\"EUR\":0.936,\"GBP\":0.782,\"JPY\":162.5}}";

    [Fact]
    public void MarketEngine_Fx_ParsesRealCapturedPayloads_AndFormatsRatesHonestly()
    {
        // ---- Yahoo Finance chart parse (real captured EURUSD=X structure)
        var eur = MarketEngine.ParseFxYahoo("eurusd", "EURUSD=X", "EUR/USD", "EUR", "USD", false, CapturedYahooEurUsd);
        Assert.NotNull(eur);
        Assert.Equal("EUR/USD", eur!.Name);
        Assert.Equal("EURUSD=X", eur.Symbol);
        Assert.Equal(1.0670, eur.Price, 4);
        Assert.Equal(1.0704, eur.PreviousClose, 4);
        Assert.True(eur.HasChange);
        Assert.Equal(-0.32, eur.ChangePercent, 2);
        Assert.Equal(4, eur.Spark.Count);
        Assert.Equal("Yahoo Finance", eur.Source);
        Assert.Contains("finance.yahoo.com/quote/EURUSD", eur.QuoteUrl);
        Assert.Equal("1.0670", MarketEngine.FxPriceText(eur.Price));
        Assert.Equal("162.67", MarketEngine.FxPriceText(162.668));
        Assert.Equal("−0.32%", MarketEngine.FxChangePercentText(eur.ChangePercent));

        // ---- Yahoo AUDUSD=X inverted to USD/AUD
        var audRaw = CapturedYahooEurUsd.Replace("EURUSD=X", "AUDUSD=X").Replace("1.0670", "0.6503").Replace("1.0704", "0.6600").Replace("1.0690", "0.6550").Replace("1.0681", "0.6520");
        var aud = MarketEngine.ParseFxYahoo("usdaud", "AUDUSD=X", "USD/AUD", "USD", "AUD", true, audRaw);
        Assert.NotNull(aud);
        Assert.Equal(1.0 / 0.6503, aud!.Price, 4);
        Assert.Equal(1.0 / 0.6600, aud.PreviousClose, 4);
        Assert.True(aud.Change > 0);
        Assert.All(aud.Spark, v => Assert.InRange(v, 1.4, 1.6));

        // ---- Frankfurter time-series fallback: all six pairs, real latest + previous close + spark
        var ff = MarketEngine.ParseFrankfurter(CapturedFrankfurterSeries);
        Assert.True(ff.Live);
        Assert.Equal("Frankfurter", ff.Source);
        Assert.Equal(6, ff.Quotes.Count);
        var ffEur = ff.Quotes.First(q => q.Key == "eurusd");
        Assert.Equal(1.0 / 0.93659, ffEur.Price, 4);
        Assert.Equal(1.0 / 0.93502, ffEur.PreviousClose, 4);
        Assert.True(ffEur.HasChange);
        Assert.True(ffEur.ChangePercent < 0);
        Assert.Equal(2, ffEur.Spark.Count);
        var ffJpy = ff.Quotes.First(q => q.Key == "usdjpy");
        Assert.Equal(162.57, ffJpy.Price, 2);
        Assert.Equal(161.95, ffJpy.PreviousClose, 2);
        Assert.True(ffJpy.HasChange && ffJpy.ChangePercent > 0);
        var ffAud = ff.Quotes.First(q => q.Key == "usdaud");
        Assert.Equal(1.5383, ffAud.Price, 4);
        Assert.Equal(1.5345, ffAud.PreviousClose, 4);

        // ---- Open ExchangeRate last resort: honest rates, NO invented change or spark
        var oe = MarketEngine.ParseOpenExchangeRates(CapturedOpenEr);
        Assert.True(oe.Live);
        Assert.Equal("Open ExchangeRate", oe.Source);
        Assert.Equal(6, oe.Quotes.Count);
        Assert.All(oe.Quotes, q => Assert.False(q.HasChange));
        Assert.All(oe.Quotes, q => Assert.Empty(q.Spark));
        Assert.Equal(162.5, oe.Quotes.First(q => q.Key == "usdjpy").Price, 2);
        Assert.Equal(1.0 / 0.936, oe.Quotes.First(q => q.Key == "eurusd").Price, 4);

        // ---- source-check: real keyless feeds only (Yahoo FX + api.frankfurter.dev + open.er-api.com)
        var src = Source("src/Solar.Core/Services/MarketEngine.cs");
        Assert.Contains("query1.finance.yahoo.com/v8/finance/chart/", src);
        Assert.Contains("https://api.frankfurter.dev/v1/", src);
        Assert.Contains("https://open.er-api.com/v6/latest/USD", src);
        Assert.Contains("EURUSD=X", src);
        Assert.Contains("GBPUSD=X", src);
        Assert.Contains("JPY=X", src);
        Assert.Contains("CHF=X", src);
        Assert.Contains("CAD=X", src);
        Assert.Contains("AUDUSD=X", src);
        Assert.Contains("FrankfurterSeriesUrl", src);
    }

    [Fact]
    public async Task MarketEngine_Fx_Orchestration_OfflineIsHonest_AndFallsBackYahooToFrankfurterToOpenEr()
    {
        // ---- offline: never fake/demo rates — Live=false, zero quotes, real Error
        using (var offline = new MarketEngine(new FakeHandler(_ => new HttpResponseMessage(HttpStatusCode.ServiceUnavailable))))
        {
            var snap = await offline.GetFxAsync();
            Assert.False(snap.Live);
            Assert.False(snap.Ok);
            Assert.Empty(snap.Quotes);
            Assert.False(string.IsNullOrWhiteSpace(snap.Error));
        }

        // ---- Yahoo down → Frankfurter time-series supplies all 6 pairs
        var ffHandler = new FakeHandler(req =>
        {
            var url = req.RequestUri?.ToString() ?? "";
            if (url.Contains("api.frankfurter.dev")) return FakeHandler.Json(CapturedFrankfurterSeries);
            return new HttpResponseMessage(HttpStatusCode.ServiceUnavailable);
        });
        using (var ff = new MarketEngine(ffHandler))
        {
            var snap = await ff.GetFxAsync();
            Assert.True(snap.Live);
            Assert.Equal(6, snap.Quotes.Count);
            Assert.Contains("Frankfurter", snap.Source);
            Assert.All(snap.Quotes, q => Assert.True(q.Source == "Frankfurter" || q.Source == "Yahoo Finance"));
            Assert.Contains(ffHandler.Requests, u => u.Contains("api.frankfurter.dev/v1/") && u.Contains("base=USD") && u.Contains("symbols=EUR,GBP,JPY,CHF,CAD,AUD"));
            Assert.Contains(ffHandler.Requests, u => u.Contains("query1.finance.yahoo.com"));
        }

        // ---- Yahoo + Frankfurter down → Open ExchangeRate last resort (rates only, no fake change)
        var oeHandler = new FakeHandler(req =>
        {
            var url = req.RequestUri?.ToString() ?? "";
            if (url.Contains("open.er-api.com")) return FakeHandler.Json(CapturedOpenEr);
            return new HttpResponseMessage(HttpStatusCode.ServiceUnavailable);
        });
        using (var oe = new MarketEngine(oeHandler))
        {
            var snap = await oe.GetFxAsync();
            Assert.True(snap.Live);
            Assert.Equal(6, snap.Quotes.Count);
            Assert.Contains("Open ExchangeRate", snap.Source);
            Assert.All(snap.Quotes, q => Assert.False(q.HasChange));
        }
    }

    [Fact]
    public async Task MarketEngine_Fx_LiveProbe_ReturnsRealLiveRates()
    {
        using var engine = new MarketEngine();
        using var cts = new CancellationTokenSource(TimeSpan.FromSeconds(55));
        var snap = await engine.GetFxAsync(cts.Token);
        Assert.True(snap.Live, "live FX probe failed: " + snap.Error);
        Assert.True(snap.Ok);
        Assert.Equal(6, snap.Quotes.Count);
        foreach (var q in snap.Quotes)
        {
            Assert.True(q.Price > 0, $"no live price for {q.Name}: {snap.Error}");
            Assert.Contains(q.Key, new[] { "eurusd", "gbpusd", "usdjpy", "usdchf", "usdcad", "usdaud" });
            Assert.Contains(q.Source, snap.Source);
            Assert.True(q.HasChange, $"live previous close missing for {q.Name}");
            Assert.True(q.Spark.Count >= 2, $"live sparkline missing for {q.Name}");
            Assert.False(string.IsNullOrWhiteSpace(q.QuoteUrl));
        }
        Assert.Contains("Yahoo Finance", snap.Source);
        Console.WriteLine($"[FX LIVE] source={snap.Source}; " + string.Join(" | ", snap.Quotes.Select(q => $"{q.Name}={MarketEngine.FxPriceText(q.Price)} ({MarketEngine.FxChangePercentText(q.ChangePercent)})")));
    }

    /* ================================================================== 5. Explore FX card */

    [AvaloniaFact]
    public void ExploreView_RendersCurrencyPricesCard_Order_Weather_Market_Fx_News_RatesPillsSparks_AndClickOpensQuote()
    {
        Seen();
        var win = ShowWindow(1180, 780);
        var now = new DateTime(2026, 12, 28, 12, 0, 0);
        var fx = SampleFx(now);
        win.Sh.SeededNews = new NewsBatch(new List<NewsArticle>
        {
            new() { Id = "n1", Title = "Markets edge higher", Summary = "Summary", Url = "https://example.com/news/1", Publisher = "Example News", Domain = "example.com", FeedId = "example", Category = "top", Region = "global", Published = now },
        }, 1, 1, new(), now, true);
        win.Sh.SeededWeather = new WeatherSnapshot { FetchedAt = now, Live = true, PlaceName = "New York", Current = new WeatherCurrent { TempC = 4, FeelsC = 2, Humidity = 50, WeatherCode = 0 } };
        win.Sh.SeededMarkets = new MarketSnapshot { FetchedAt = now, Live = true, Source = "Yahoo Finance" };
        win.Sh.SeededFx = fx;
        win.Navigate("explore");
        Wait(560);
        var ex = win.ViewAs<ExploreView>("explore")!;

        // ---- order in the content panel: Weather → Stock Market → Currency Prices → news row
        var weather = ByTag(ex, "explore-weather-card") as Border;
        var market = ByTag(ex, "explore-market-card") as Border;
        var fxCard = ByTag(ex, "explore-fx-card") as Border;
        var newsHost = Descendants<StackPanel>(ex).FirstOrDefault(s => (s.Tag as string) == "explore-news-host");
        Assert.NotNull(weather); Assert.NotNull(market); Assert.NotNull(fxCard); Assert.NotNull(newsHost);
        var panel = Assert.IsType<StackPanel>(newsHost!.Parent);
        Assert.Equal(4, panel.Children.Count);
        Assert.Same(weather, panel.Children[0]);
        Assert.Same(market, panel.Children[1]);
        Assert.Same(fxCard, panel.Children[2]);
        Assert.Same(newsHost, panel.Children[3]);
        double YOf(Visual v) => v.TranslatePoint(new Point(0, 0), ex)!.Value.Y;
        Assert.True(YOf(weather!) < YOf(market!));
        Assert.True(YOf(market!) < YOf(fxCard!));
        Assert.True(YOf(fxCard!) < YOf(newsHost));

        // ---- Currency Prices card content: header + live chip + 6 tiles, tabular numerals, change pills, sparklines
        var text = Joined(fxCard!);
        Assert.Contains("Currency Prices", text);
        Assert.DoesNotContain("Yahoo", text); // 6.1.0 — no data-source label on Currency Prices
        Assert.Contains("updated 12:00 PM", text);
        var chip = ByTag(fxCard!, "explore-fx-live-chip");
        Assert.NotNull(chip);
        Assert.Equal(3, Descendants<UniformGrid>(fxCard!).First(g => (g.Tag as string) == "explore-fx-grid").Columns);
        Assert.Equal(6, Descendants<Border>(fxCard!).Count(b => ((b.Tag as string) ?? "").StartsWith("explore-fx-tile-")));
        foreach (var d in new[] { ("eurusd", "EUR/USD", "1.0670"), ("gbpusd", "GBP/USD", "1.2758"), ("usdjpy", "USD/JPY", "162.67"), ("usdchf", "USD/CHF", "0.8651"), ("usdcad", "USD/CAD", "1.4372"), ("usdaud", "USD/AUD", "1.5370") })
        {
            var tile = ByTag(fxCard!, "explore-fx-tile-" + d.Item1);
            Assert.NotNull(tile);
            var tText = Joined(tile!);
            Assert.Contains(d.Item2, tText);
            Assert.Contains(d.Item3, tText);
            var priceTb = Descendants<TextBlock>(tile!).First(tb => (tb.Tag as string) == "fx-price");
            Assert.Equal(d.Item3, priceTb.Text);
            Assert.True(Ui.IsTabular(priceTb), "FX price uses tabular numerals (tnum)");
            var changeTb = Descendants<TextBlock>(ByTag(tile!, "fx-change")!).First();
            Assert.True(Ui.IsTabular(changeTb), "FX change pill uses tabular numerals");
            Assert.StartsWith(d.Item1 is "eurusd" or "gbpusd" or "usdaud" ? "▼" : "▲", changeTb.Text);
            var spark = Descendants<SparklineChart>(tile!).FirstOrDefault();
            Assert.NotNull(spark);
            Assert.True(spark!.PointCount >= 2 && spark.PointCount <= 44);
            var wantColor = d.Item1 is "eurusd" or "gbpusd" or "usdaud" ? Palette.Current.Down : Palette.Current.Up;
            Assert.Equal(C(wantColor), C(changeTb.Foreground!));
        }

        // ---- tap a pair opens its real quote page in Solar Browser
        var eurTile = ByTag(fxCard!, "explore-fx-tile-eurusd")!;
        ScrollIntoView(ex, eurTile);
        Wait(120);
        Click(win, eurTile);
        Wait(360);
        Assert.True(win.BrowserOpen, "tapping the FX tile opens the Solar Browser");
        Assert.Contains("finance.yahoo.com/quote/", win.Browser!.CurrentUrl);
        Assert.Contains("EURUSD", win.Browser.CurrentUrl);
        win.CloseBrowser();
        Wait(160);

        // ---- offline state: honest message + Retry, never fake numbers
        win.Sh.SeededFx = new FxSnapshot { Live = false, FetchedAt = now, Source = "Yahoo Finance", Error = "offline" };
        win.Navigate("chat");
        Wait(160);
        win.Navigate("explore");
        Wait(420);
        var ex2 = win.ViewAs<ExploreView>("explore")!;
        var fxOffline = ByTag(ex2, "explore-fx-card") as Border;
        Assert.NotNull(fxOffline);
        var offText = Joined(fxOffline!);
        Assert.Contains("Currency prices are unavailable", offText);
        Assert.Contains("Try again", offText);
        Assert.NotNull(ByTag(fxOffline!, "explore-fx-retry"));
        Assert.DoesNotContain("1.0670", offText);
        Assert.DoesNotContain("162.67", offText);
        Assert.Equal(0, Descendants<Border>(fxOffline!).Count(b => ((b.Tag as string) ?? "").StartsWith("explore-fx-tile-")));

        // ---- source: zero hardcoded fake rates in ExploreView
        var exSrc = Source("src/Solar.Desktop/Views/ExploreView.cs");
        Assert.Contains("BuildFxSection", exSrc);
        Assert.Contains("explore-fx-card", exSrc);
        Assert.Contains("MarketEngine.FxPriceText", exSrc);
        Assert.Contains("Ui.Tabular", exSrc);
        Assert.DoesNotContain("1.067", exSrc);
        Assert.DoesNotContain("162.67", exSrc);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    private static void ScrollIntoView(ExploreView ex, Control target)
    {
        try
        {
            var scroll = Descendants<ScrollViewer>(ex).FirstOrDefault(s => (s.Tag as string) == "explore-scroll");
            if (scroll?.Content is Visual content)
            {
                var pt = target.TranslatePoint(new Point(0, 0), content);
                if (pt is not null) { scroll.Offset = new Vector(0, Math.Max(0, pt.Value.Y - 140)); Wait(120); }
            }
        }
        catch (Exception) { }
    }

    /* ================================================================== 6. Win11 chrome + airspace */

    [Fact]
    public void Win11Chrome_SharedHelper_BorderDpi_All8ResizeEdges_AndBothWindowsUseIt()
    {
        Assert.InRange(Win11Chrome.ResizeBorderLogicalPx, 6, 8);
        Assert.Equal(8, Win11Chrome.ResizeBorderPhysicalPx(1.0));
        Assert.Equal(10, Win11Chrome.ResizeBorderPhysicalPx(1.25));
        Assert.Equal(12, Win11Chrome.ResizeBorderPhysicalPx(1.5));
        Assert.Equal(16, Win11Chrome.ResizeBorderPhysicalPx(2.0));

        // 8-edge resize hit-testing + HTMAXBUTTON Snap Layouts at 100 % DPI (border 8 px)
        var winRect = new SnapRect(100, 100, 1380, 900);
        int border = Win11Chrome.ResizeBorderPhysicalPx(1.0);
        var maxRect = new SnapRect(1290, 100, 1344, 140);
        var caption = new SnapRect(100, 100, 1380, 144);
        var clientRects = new[] { new SnapRect(1180, 100, 1234, 140), new SnapRect(1344, 100, 1380, 140) };
        int Hit(double x, double y) => SnapLayout.NcHitTest(((long)((((int)y & 0xFFFF) << 16) | ((int)x & 0xFFFF))), winRect, maxRect, caption, clientRects, true, false, false, true, border);
        Assert.Equal(SnapLayout.HTLEFT, Hit(102, 500));
        Assert.Equal(SnapLayout.HTRIGHT, Hit(1378, 500));
        Assert.Equal(SnapLayout.HTTOP, Hit(700, 102));
        Assert.Equal(SnapLayout.HTBOTTOM, Hit(700, 898));
        Assert.Equal(SnapLayout.HTTOPLEFT, Hit(102, 102));
        Assert.Equal(SnapLayout.HTTOPRIGHT, Hit(1378, 102));
        Assert.Equal(SnapLayout.HTBOTTOMLEFT, Hit(102, 898));
        Assert.Equal(SnapLayout.HTBOTTOMRIGHT, Hit(1378, 898));
        Assert.Equal(SnapLayout.HTMAXBUTTON, Hit(1310, 120)); // Snap Layouts flyout + maximize click
        Assert.Equal(SnapLayout.HTCAPTION, Hit(600, 120));     // draggable title bar
        Assert.Equal(0, Hit(700, 500));                        // page content
        Assert.Equal(SnapLayout.HTCLIENT, Hit(1200, 120));     // interactive caption button → client
        // canResize=false disables edge hits
        int HitNoResize(double x, double y) => SnapLayout.NcHitTest(((long)((((int)y & 0xFFFF) << 16) | ((int)x & 0xFFFF))), winRect, maxRect, caption, clientRects, true, false, false, false, border);
        Assert.NotEqual(SnapLayout.HTLEFT, HitNoResize(102, 500));

        // both windows share Win11Frame/Win11Chrome — exactly one DwmSetWindowAttribute implementation
        var chromeSrc = Source("src/Solar.Desktop/Views/Win11Chrome.cs");
        Assert.Contains("DwmSetWindowAttribute", chromeSrc);
        Assert.Contains("DWMWA_WINDOW_CORNER_PREFERENCE", chromeSrc);
        Assert.Contains("DWMWCP_ROUND", chromeSrc);
        Assert.Contains("DWMWA_USE_IMMERSIVE_DARK_MODE", chromeSrc);
        Assert.Contains("SnapLayout.NcHitTest", chromeSrc);
        Assert.Contains("Win32Properties.AddWndProcHookCallback", chromeSrc);
        Assert.Contains("HTMAXBUTTON", chromeSrc);
        Assert.Contains("WM_GETMINMAXINFO", chromeSrc);
        var bwSrc = Source("src/Solar.Desktop/Views/BrowserWindow.cs");
        var cwSrc = Source("src/Solar.Desktop/Views/CodingWindow.cs");
        Assert.Contains("new Win11Frame(", bwSrc);
        Assert.Contains("new Win11Frame(", cwSrc);
        Assert.DoesNotContain("DwmSetWindowAttribute", bwSrc);
        Assert.DoesNotContain("DwmSetWindowAttribute", cwSrc);
        Assert.Contains("CanResize = true", cwSrc);
        Assert.Contains("MinWindowWidth = 900", cwSrc);
        Assert.Contains("MinWindowHeight = 600", cwSrc);
        Assert.Contains("DefaultWindowWidth = 1280", cwSrc);
        Assert.Contains("DefaultWindowHeight = 800", cwSrc);
        Assert.Contains("Show(this)", Source("src/Solar.Desktop/Views/MainWindow.axaml.cs"));
        Assert.Contains("CodingWindow", cwSrc);
        Assert.Equal("CodingWindow", nameof(CodingWindow));
    }

    [AvaloniaFact]
    public void BrowserAirspace_AllPopupsAreHwndSafe_HistoryDownloadsAndFindDockClearOfWebView2()
    {
        Seen();
        var win = ShowWindow(1120, 740);
        win.OpenBrowserPreview(Page("https://example.com/article", "Example Article", "Alpha paragraph text."));
        Wait(500);
        var bw = win.BrowserWindowInstance!;
        var bv = bw.View;
        bw.Width = 1120; bw.Height = 740;
        Wait(260);

        // initial layout is clean (overlay layer hidden + empty; page host has real bounds)
        var baseReport = bw.AirspaceReport;
        Assert.True(baseReport.Ok, string.Join("; ", baseReport.Violations));
        Assert.Contains(baseReport.Checks, c => c.StartsWith("page host bounds"));

        // ---- Site Security popover → real top-level Popup above WebView2
        bv.OpenSiteInfo();
        Wait(260);
        Assert.True(bv.SiteInfoOpen);
        Assert.NotNull(bv.SiteInfoPopup);
        Assert.False(bv.SiteInfoPopup!.ShouldUseOverlayLayer);
        Assert.True(BrowserAirspace.IsHwndSafePopup(bv.SiteInfoPopup, bv.SiteInfoPopover, bw));
        Assert.True(bw.AirspaceReport.Ok, string.Join("; ", bw.AirspaceReport.Violations));
        bv.CloseSiteInfo();
        Wait(120);

        // ---- Omnibox autocomplete suggestions → real top-level Popup above WebView2
        bv.UrlBar.Text = "exam";
        Wait(300);
        Assert.True(bv.SuggestionsOpen);
        Assert.NotNull(bv.SuggestionPopup);
        Assert.False(bv.SuggestionPopup!.ShouldUseOverlayLayer);
        Assert.True(BrowserAirspace.IsHwndSafePopup(bv.SuggestionPopup, bv.SuggestionCard, bw));
        Assert.True(bw.AirspaceReport.Ok, string.Join("; ", bw.AirspaceReport.Violations));
        bv.CloseSuggestions();
        bv.UrlBar.Text = "https://example.com/article";
        Wait(120);

        // ---- ⋯ overflow menu → real top-level Popup above WebView2
        bw.ToggleBrowserMenu(bv.MenuButton);
        Wait(260);
        Assert.True(bw.MenuOpen);
        Assert.NotNull(bw.MenuPopup);
        Assert.False(bw.MenuPopup!.ShouldUseOverlayLayer);
        Assert.Equal(PlacementMode.BottomEdgeAlignedRight, bw.MenuPopup.Placement);
        Assert.True(BrowserAirspace.IsHwndSafePopup(bw.MenuPopup, bw.MenuContent, bw));
        Assert.True(bw.AirspaceReport.Ok, string.Join("; ", bw.AirspaceReport.Violations));
        bw.CloseBrowserMenu();
        Wait(120);

        // ---- bookmark context + rename cards → real top-level Popups
        bv.UrlBar.Text = "https://example.com/article";
        Assert.True(bv.ToggleBookmark());
        Wait(200);
        var bmId = win.Sh.Data.BrowserBookmarks[0].Id;
        bv.OpenBookmarkContext(bmId);
        Wait(220);
        Assert.True(bv.BookmarkContextOpen);
        Assert.False(bv.BookmarkContextPopup!.ShouldUseOverlayLayer);
        Assert.True(BrowserAirspace.IsHwndSafePopup(bv.BookmarkContextPopup, bv.BookmarkContextCard, bw));
        Assert.True(bw.AirspaceReport.Ok, string.Join("; ", bw.AirspaceReport.Violations));
        bv.OpenBookmarkRename(bmId);
        Wait(220);
        Assert.True(bv.BookmarkRenameOpen);
        Assert.False(bv.BookmarkRenamePopup!.ShouldUseOverlayLayer);
        Assert.True(BrowserAirspace.IsHwndSafePopup(bv.BookmarkRenamePopup, bv.BookmarkRenameCard, bw));
        Assert.True(bw.AirspaceReport.Ok, string.Join("; ", bw.AirspaceReport.Violations));
        bv.CloseBookmarkRename();
        Wait(120);

        // ---- History docks beside the page (never over WebView2) and reflows the page column
        double fullPageW = bv.PageHost.Bounds.Width;
        bw.OpenHistoryPanel();
        Wait(360);
        Assert.True(bw.HistoryPanelOpen);
        Assert.NotNull(bw.HistoryPanelControl);
        Assert.True(bw.DockHost.IsVisible);
        Assert.Same(bw.HistoryPanelControl, bw.DockHost.Child);
        var contentRel = (Visual)bw.TabHost.Parent!;
        var pageRect = BrowserAirspace.RectIn(bv.PageHost, contentRel)!.Value;
        var histRect = BrowserAirspace.RectIn(bw.HistoryPanelControl, contentRel)!.Value;
        Assert.False(BrowserAirspace.RectsOverlap(pageRect, histRect), $"History overlaps the page host: {pageRect} vs {histRect}");
        Assert.True(histRect.Left >= pageRect.Right - 0.5, "History sits to the right of the page column");
        Assert.True(bv.PageHost.Bounds.Width < fullPageW - 200, "the WebView2 page column narrows instead of being covered");
        Assert.True(bw.AirspaceReport.Ok, string.Join("; ", bw.AirspaceReport.Violations));
        bw.CloseHistoryPanel();
        Wait(200);
        Assert.False(bw.DockHost.IsVisible);
        Assert.True(Math.Abs(bv.PageHost.Bounds.Width - fullPageW) < 1.5, "page column restored after closing History");
        Assert.True(bw.AirspaceReport.Ok, string.Join("; ", bw.AirspaceReport.Violations));

        // ---- Downloads docks beside the page (never over WebView2)
        bw.OpenDownloadsPanel();
        Wait(360);
        Assert.True(bw.DownloadsPanelOpen);
        Assert.NotNull(bw.DownloadsPanelControl);
        Assert.Same(bw.DownloadsPanelControl, bw.DockHost.Child);
        var dlRect = BrowserAirspace.RectIn(bw.DownloadsPanelControl, contentRel)!.Value;
        pageRect = BrowserAirspace.RectIn(bv.PageHost, contentRel)!.Value;
        Assert.False(BrowserAirspace.RectsOverlap(pageRect, dlRect), "Downloads overlaps the page host");
        Assert.True(dlRect.Left >= pageRect.Right - 0.5);
        Assert.True(bw.AirspaceReport.Ok, string.Join("; ", bw.AirspaceReport.Violations));
        bw.CloseDownloadsPanel();
        Wait(200);
        Assert.False(bw.DockHost.IsVisible);
        Assert.True(bw.AirspaceReport.Ok, string.Join("; ", bw.AirspaceReport.Violations));

        // ---- Find bar docks in its own row ABOVE the page host (never floating over WebView2)
        bv.OpenFindBar();
        Wait(160);
        bv.FindInput.Text = "Alpha";
        Wait(260);
        Assert.True(bv.FindBarVisible);
        var viewRel = (Visual)bv.PageHost.Parent!;
        var findRect = BrowserAirspace.RectIn(bv.FindBarControl, viewRel)!.Value;
        pageRect = BrowserAirspace.RectIn(bv.PageHost, viewRel)!.Value;
        Assert.False(BrowserAirspace.RectsOverlap(pageRect, findRect), $"Find bar overlaps the page host: {findRect} vs {pageRect}");
        Assert.True(findRect.Bottom <= pageRect.Top + 0.5, "Find bar sits above the page host");
        Assert.True(bw.AirspaceReport.Ok, string.Join("; ", bw.AirspaceReport.Violations));
        Assert.Contains(bw.AirspaceReport.Checks, c => c.StartsWith("find-bar:"));
        bv.CloseFindBar();
        Wait(120);
        Assert.True(bw.AirspaceReport.Ok);

        // ---- Download Ask card also lives in a popup (never behind WebView2)
        bv.HandleDownloadEvent(new WebDownloadItem { Ask = true, Url = "https://files.example/a.zip", FileName = "a.zip" });
        Wait(220);
        Assert.True(bv.DownloadAskPending);
        Assert.NotNull(bv.DownloadAskPopup);
        Assert.False(bv.DownloadAskPopup!.ShouldUseOverlayLayer);
        Assert.True(BrowserAirspace.IsHwndSafePopup(bv.DownloadAskPopup, bv.DownloadAskCard, bw));
        Assert.True(bw.AirspaceReport.Ok, string.Join("; ", bw.AirspaceReport.Violations));
        bv.DenyPendingDownload();
        Wait(120);

        // ---- source guards: all floating cards use Popup + ShouldUseOverlayLayer=false; overlay layer stays hidden
        var bvSrc = Source("src/Solar.Desktop/Views/BrowserView.cs");
        var bwSrc = Source("src/Solar.Desktop/Views/BrowserWindow.cs");
        var airSrc = Source("src/Solar.Desktop/Views/BrowserAirspace.cs");
        Assert.Contains("ShouldUseOverlayLayer = false", bvSrc);
        Assert.Contains("ShouldUseOverlayLayer = false", bwSrc);
        Assert.Contains("ShowPopupCard", bvSrc);
        Assert.Contains("ShowPopupCard", bwSrc);
        Assert.DoesNotContain("_overlayCanvas.Children.Add(card)", bvSrc);
        Assert.DoesNotContain("ShowOverlayCard", bvSrc);
        Assert.Contains("_overlay.IsVisible = false", bwSrc);
        Assert.Contains("RectsOverlap", airSrc);
        Assert.Contains("IsHwndSafePopup", airSrc);
        Assert.Contains("Audit(BrowserWindow bw)", airSrc);
        Assert.Contains("Audit(CodingWindow cw)", airSrc);
        Assert.Contains("public BrowserAirspace.AuditResult AirspaceReport", bwSrc);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 7. Zero-demo audit */

    [Fact]
    public void ZeroDemoAudit_NoDemoMockComingSoonTodoUi_NoDeadButtonHandlers_NoFakeExploreData()
    {
        var root = Path.Combine(TestEnv.Root, "src");
        var files = Directory.EnumerateFiles(root, "*.cs", SearchOption.AllDirectories)
            .Where(f => !f.Contains($"{Path.DirectorySeparatorChar}obj{Path.DirectorySeparatorChar}") && !f.Contains($"{Path.DirectorySeparatorChar}bin{Path.DirectorySeparatorChar}"))
            .Where(f => !f.Contains("Solar.Shots")).ToList();
        var axaml = Directory.EnumerateFiles(root, "*.axaml", SearchOption.AllDirectories)
            .Where(f => !f.Contains($"{Path.DirectorySeparatorChar}obj{Path.DirectorySeparatorChar}") && !f.Contains("Solar.Shots")).ToList();
        var hits = new List<string>();
        var bannedLiterals = new[] { "coming soon", "not implemented", "lorem ipsum", "\"demo\"", "\"mock\"", "\"fake\"" };
        var todoRegex = new System.Text.RegularExpressions.Regex(@"(?i)\b(TODO|FIXME|HACK)\b");
        var demoRegex = new System.Text.RegularExpressions.Regex(@"(?i)\b(demo|mock|placeholder)\b");
        foreach (var f in files.Concat(axaml))
        {
            var rel = Path.GetRelativePath(TestEnv.Root, f);
            foreach (var line in File.ReadLines(f))
            {
                var t = line.Trim();
                // comments are not user-facing; only real code / string literals matter for a zero-demo audit
                if (t.StartsWith("//") || t.StartsWith("*") || t.StartsWith("/*") || t.StartsWith("<!--")) continue;
                if (todoRegex.IsMatch(t)) hits.Add($"{rel}: TODO marker → {t}");
                foreach (var banned in bannedLiterals)
                    if (t.ToLowerInvariant().Contains(banned)) hits.Add($"{rel}: banned UI literal '{banned}' → {t}");
                // visible string literals like Text = "Demo", Label("Mock") etc.
                if (System.Text.RegularExpressions.Regex.IsMatch(t, "(?i)(Text|Content|Title|Label|Header)\\s*=\\s*\"[^\"]*\\b(demo|mock|placeholder|coming soon|not implemented)\\b"))
                    hits.Add($"{rel}: demo-like visible text → {t}");
            }
        }
        // "Demo payload" only exists in Solar.Shots fixture generator (not shipped) — verify it isn't in shipped src
        Assert.True(hits.Count == 0, "Zero-demo audit violations:\n  " + string.Join("\n  ", hits.Take(25)));

        // ---- no dead / no-op click handlers on visible buttons
        var noopRegex = new System.Text.RegularExpressions.Regex(@"Ui\.(Btn|IconBtn)\([^;]*?(=>\s*\{\s*\}|\(\)\s*=>\s*\{\s*\})");
        var dead = new List<string>();
        foreach (var f in files)
        {
            var rel = Path.GetRelativePath(TestEnv.Root, f);
            var text = File.ReadAllText(f);
            foreach (System.Text.RegularExpressions.Match m in noopRegex.Matches(text))
                dead.Add($"{rel}: no-op button handler → {m.Value.Trim()}");
        }
        Assert.True(dead.Count == 0, "Dead/no-op button handlers:\n  " + string.Join("\n  ", dead.Take(20)));

        // Shipped Desktop/Core/Setup must not reference demo payload or mock data providers
        var setupSrc = File.ReadAllText(Path.Combine(root, "Solar.Setup", "Views", "SetupWindow.axaml.cs"));
        var mainSrc = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        var exploreSrc = Source("src/Solar.Desktop/Views/ExploreView.cs");
        var marketSrc = Source("src/Solar.Core/Services/MarketEngine.cs");
        Assert.Contains("6.1.0", Source("src/Solar.Core/Models/Models.cs")) ;
        Assert.DoesNotContain("demo payload", setupSrc, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("demo payload", mainSrc, StringComparison.OrdinalIgnoreCase);
        // Explore has zero hardcoded numeric market / FX / weather values — only live fetches or seeded harness data
        Assert.DoesNotContain("1.067", exploreSrc);
        Assert.DoesNotContain("162.67", exploreSrc);
        Assert.DoesNotContain("1.2758", exploreSrc);
        // MarketEngine never returns fabricated values when offline
        Assert.Contains("Live = false", marketSrc);
        Assert.Contains("Error =", marketSrc);
    }

    /* ================================================================== 8. Packaging 6.1.0 */

    [Fact]
    public void Packaging_PayloadMatchesPublishedFolder_1To1_DepsMatchesPayload_RtManifest_And_Version_6_0_0()
    {
        var repo = TestEnv.Root;
        var downloads = Path.GetFullPath(Path.Combine(repo, "..", "..", "downloads"));
        var setupPath = Path.Combine(downloads, "Solar-Setup-6.1.0.exe");
        Assert.True(File.Exists(setupPath), "Solar-Setup-6.1.0.exe missing at " + setupPath);
        var packagedSetup = Path.Combine(repo, "packaging", "setup-win-x64", "Solar-Setup-6.1.0.exe");
        if (File.Exists(packagedSetup))
            Assert.Equal(Convert.ToHexString(SHA256.HashData(File.ReadAllBytes(setupPath))), Convert.ToHexString(SHA256.HashData(File.ReadAllBytes(packagedSetup))));

        var setupManifest = V452Tests.ReadManifestFromPe(File.ReadAllBytes(setupPath));
        var solarExe = Path.Combine(repo, "packaging", "desktop-win-x64", "Solar.exe");
        Assert.True(File.Exists(solarExe), "Solar.exe missing at " + solarExe);
        var solarManifest = V452Tests.ReadManifestFromPe(File.ReadAllBytes(solarExe));
        Assert.Equal(1597, Encoding.UTF8.GetByteCount(setupManifest));
        Assert.Equal(1891, Encoding.UTF8.GetByteCount(solarManifest));

        var carvedZip = V452Tests.CarveEmbeddedPayloadZip(setupPath);
        var builtZip = File.ReadAllBytes(Path.Combine(repo, "src", "Solar.Setup", "payload.zip"));
        Assert.Equal(Convert.ToHexString(SHA256.HashData(builtZip)), Convert.ToHexString(SHA256.HashData(carvedZip)));

        using var zip = new ZipArchive(new MemoryStream(carvedZip), ZipArchiveMode.Read);
        var entries = zip.Entries.Select(e => e.FullName.Replace('\\', '/')).ToList();
        var zipSet = new HashSet<string>(entries, StringComparer.OrdinalIgnoreCase);
        var diskDir = Path.Combine(repo, "packaging", "desktop-win-x64");
        var diskFiles = Directory.EnumerateFiles(diskDir, "*", SearchOption.AllDirectories)
            .Select(p => Path.GetRelativePath(diskDir, p).Replace('\\', '/')).ToList();
        Assert.Equal(diskFiles.Count, entries.Count);
        Assert.Equal(new HashSet<string>(diskFiles, StringComparer.OrdinalIgnoreCase), zipSet);
        Assert.Equal(entries.Count, entries.Distinct(StringComparer.OrdinalIgnoreCase).Count());

        byte[] ReadEntry(string name)
        {
            var e = zip.Entries.FirstOrDefault(x => x.FullName.Replace('\\', '/') == name);
            Assert.True(e is not null, "payload.zip missing " + name);
            using var ms = new MemoryStream();
            e!.Open().CopyTo(ms);
            return ms.ToArray();
        }

        var depsText = Encoding.UTF8.GetString(ReadEntry("Solar.deps.json"));
        using var doc = JsonDocument.Parse(depsText);
        var rootEl = doc.RootElement;
        var targetName = rootEl.GetProperty("runtimeTarget").GetProperty("name").GetString()!;
        var targets = rootEl.GetProperty("targets").GetProperty(targetName);
        var missing = new List<string>();
        var declared = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var lib in targets.EnumerateObject())
        {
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

        Assert.Equal("6.1.0", AppInfo.Version);
        Assert.Equal("6.1.0.0", AppInfo.VersionQuad);
        Assert.Equal("Solar-Setup-6.1.0.exe", AppInfo.SetupName);
        Assert.Contains("<Version>6.1.0</Version>", Source("src/Solar.Desktop/Solar.Desktop.csproj"));
        Assert.Contains("<FileVersion>6.1.0.0</FileVersion>", Source("src/Solar.Desktop/Solar.Desktop.csproj"));
        Assert.Contains("<Version>6.1.0</Version>", Source("src/Solar.Core/Solar.Core.csproj"));
        Assert.Contains("<Version>6.1.0.0</Version>", Source("src/Solar.Setup/Solar.Setup.csproj"));
        Assert.Contains("Solar-Setup-6.1.0", Source("src/Solar.Setup/Ui.cs"));
        Assert.Contains("6.1.0", Source("NOTES.md"));
        // separate old installers untouched
        Assert.True(File.Exists(Path.Combine(downloads, "Solar-Setup-5.9.0.exe")));
    }
}
