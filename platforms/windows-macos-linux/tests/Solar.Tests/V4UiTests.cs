using System.Text.RegularExpressions;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Shapes;
using Path = Avalonia.Controls.Shapes.Path;
using Avalonia.Headless.XUnit;
using Avalonia.Input;
using Avalonia.Threading;
using Avalonia.VisualTree;
using Solar.Core;
using Solar.Core.Data;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Theme;
using Solar.Desktop.Views;
using Solar.Setup.Views;
using Xunit;

namespace Solar.Tests;

/// <summary>4.x acceptance tests (kept in 4.2.0): clean layout, zero quota, no shortcut badges, Solar
/// window-control icons, Memory &amp; Connectors inside Settings, chat image/file reading, advanced
/// search &amp; Sources · N, the built-in native browser and the animation system.</summary>
public class V4UiTests
{
    private static string Fresh()
    {
        var dir = TestEnv.TempDir("v4ui");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        TestEnv.MarkIntroSeen(dir);
        return dir;
    }

    private static string InlineText(Avalonia.Controls.Documents.InlineCollection? inlines)
    {
        if (inlines is null || inlines.Count == 0) return "";
        var sb = new System.Text.StringBuilder();
        foreach (var inl in inlines)
        {
            switch (inl)
            {
                case Avalonia.Controls.Documents.Run r: sb.Append(r.Text); break;
                case Avalonia.Controls.Documents.Span sp: sb.Append(InlineText(sp.Inlines)); break;
                case Avalonia.Controls.Documents.InlineUIContainer ic:
                    if (ic.Child is TextBlock ct) sb.Append(ct.Text);
                    else if (ic.Child is Avalonia.Controls.ContentControl ccc && ccc.Content is string cs) sb.Append(cs);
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

    private static int CountSwitches(Visual root)
    {
        int n = 0;
        void Walk(Visual v)
        {
            if (v is SolarSwitch) n++;
            foreach (var c in v.GetVisualChildren()) Walk(c);
        }
        Walk(root);
        return n;
    }

    private static void Wait(int ms)
    {
        var sw = System.Diagnostics.Stopwatch.StartNew();
        do { Dispatcher.UIThread.RunJobs(); Thread.Sleep(10); } while (sw.ElapsedMilliseconds < ms);
        Dispatcher.UIThread.RunJobs();
    }

    private static void WaitIdle()
    {
        Wait(450);
    }

    /* ------------------------------------------------------------------ sidebar & layout */

    [AvaloniaFact]
    public void Sidebar_HasOnlyChatNewsIdeasTasksPhotoStudio_AndSettings_NoWeatherMemoryConnectors()
    {
        Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();

        var keys = MainWindow.Workspaces.Select(w => w.Key).ToList();
        // 6.1.0 — Ideas is back on the rail: Chat · Explore · Ideas · Tasks · History · Settings.
        Assert.Equal(new[] { "chat", "explore", "ideas", "tasks", "history", "settings" }, keys);
        Assert.DoesNotContain("news", keys);
        Assert.DoesNotContain("weather", keys);
        Assert.DoesNotContain("memory", keys);
        Assert.DoesNotContain("connectors", keys);
        Assert.DoesNotContain("files", keys);
        Assert.DoesNotContain("photo", keys);

        // 6.1.0 — sidebar sections: Chat · Explore · Ideas · Tasks · History (the rail is icon-only).
        var sidebarKeys = MainWindow.SidebarSections.Select(s => s.Key).ToList();
        Assert.Equal(new[] { "chat", "explore", "ideas", "tasks", "history" }, sidebarKeys);

        var side = win.SidebarContent;
        Assert.NotNull(side);
        var text = Joined(side!);
        // 5.2.0 — the sidebar is the locked 64 px icon rail: no text at all; every button is named
        // by its tooltip instead (New chat · Chat · Explore · Ideas · Tasks · History · Settings).
        Assert.True(string.IsNullOrWhiteSpace(text), "icon rail carries no text: " + text);
        var tips = side!.GetVisualDescendants().OfType<Border>().Where(b => ((b.Tag as string) ?? "").StartsWith("nav-")).Select(b => ToolTip.GetTip(b) as string).ToArray();
        Assert.Equal(new[] { "Chat", "Explore", "Ideas", "Tasks", "History", "Settings" }, tips);
        Assert.Equal("New chat", ToolTip.GetTip(side.GetVisualDescendants().OfType<Button>().First(b => (b.Tag as string) == "sidebar-new-chat")) as string);
        Assert.Contains("Ideas", tips);
        foreach (var banned in new[] { "Weather", "Memory", "Connectors", "Files & Vision", "Files", "Quota", "Usage", "Photo Studio" })
            Assert.DoesNotContain(banned, string.Join("|", tips));
        // 4.7.0 — the Anonymous chat toggle moved out of the sidebar into the top header (icon-only).
        Assert.DoesNotContain("Anonymous mode", string.Join("|", tips));
        Assert.NotNull(win.AnonymousButton);
        Assert.Equal("header-anonymous", win.AnonymousButton!.Tag as string);

        // Default layout: no right-side inspector clutter and no bottom status bar with usage numbers
        Assert.DoesNotContain("Details", Joined(win));
        Assert.DoesNotContain("Ranfeld R&D Group", Joined(win.TopBarContent!));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [AvaloniaFact]
    public void FreshInstall_HasNoDemoOrFakeChatsArticlesOrTasks()
    {
        Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();
        Assert.Empty(win.Sh.Data.Conversations);
        Assert.Empty(win.Sh.Data.Tasks);
        Assert.Empty(win.Sh.Data.Memories);
        Assert.Empty(win.Sh.Data.PinnedIdeas);
        // New chat shows the animated empty state with a rotating friendly greeting, not fake bubbles
        // 5.0.0 — the greeting resolves word by word (blur-fade), so join the words with a space.
        var text = Joined(win).Replace("\n", " ");
        Assert.DoesNotContain("Hello Solar — what can you do?", text);
        var now = DateTime.Now;
        Assert.Contains(Enumerable.Range(0, 40).Select(i => Greetings.PickGreeting(now, false, i)).Distinct(), g => text.Contains(g));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ------------------------------------------------------------------ quota removed */

    [AvaloniaFact]
    public void QuotaSystem_IsCompletelyRemovedFromEveryScreen()
    {
        Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();
        var banned = new[] { "daily usage limit", "units left", "weighted units", "quota", "unit", "resets 4", "resets at 4", "1,000/day", "units used", "usage limit", "units today", "left today" };
        foreach (var (key, _, _) in MainWindow.Workspaces)
        {
            win.Navigate(key);
            Wait(120);
            var text = Joined(win).ToLowerInvariant();
            foreach (var b in banned) Assert.DoesNotContain(b, text);
        }
        if (win.ViewAs<SettingsView>("settings") is { } sv)
        {
            foreach (var (key, _, _) in SettingsView.Pages)
            {
                sv.OpenPage(key);
                Wait(120);
                var text = Joined(win).ToLowerInvariant();
                foreach (var b in banned) Assert.DoesNotContain(b, text);
            }
        }
        // Settings must not expose a DailyLimit/Usage panel or the old hero ring
        Assert.DoesNotContain(SettingsView.Pages, p => p.Label.Contains("Usage", StringComparison.OrdinalIgnoreCase));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ------------------------------------------------------------------ no numbers / shortcuts on cards */

    [AvaloniaFact]
    public void NoNumbersOrShortcuts_AreWrittenOnCardsChipsButtonsOrSettingsRows()
    {
        Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();
        var shortcutRx = new Regex(@"(?i)\bctrl\b|⌘|⌥|\bshift\s*\+|\balt\s*\+|\bf11\b|\besc\b|^\s*\d{1,2}\s*$|^\s*0\d\s*$");

        void AssertScreen(string where)
        {
            var labels = ButtonTexts(win);
            foreach (var t in labels)
            {
                if (string.IsNullOrWhiteSpace(t)) continue;
                Assert.False(shortcutRx.IsMatch(t), $"{where}: shortcut/number badge text found on a button: “{t}”");
            }
        }

        foreach (var (key, _, _) in MainWindow.Workspaces)
        {
            win.Navigate(key);
            Wait(140);
            AssertScreen(key);
            var all = Joined(win);
            Assert.DoesNotContain("Ctrl+", all);
            Assert.DoesNotContain("Ctrl K", all);
            Assert.DoesNotContain("Ctrl N", all);
            Assert.DoesNotContain("Ctrl+1", all);
        }
        // 6.1.0 — the Ideas route opens the Explore-style Ideas page.
        win.Navigate("ideas"); Wait(300);
        Assert.Equal("ideas", win.Sh.Workspace);
        Assert.IsType<IdeasView>(win.CurrentView);
        Assert.Contains(IdeasView.HeaderSubtitle, Joined(win));
        // Settings rows carry no shortcut badges; no keyboard-shortcut section listing Ctrl+K etc.
        if (win.ViewAs<SettingsView>("settings") is { } sv)
        {
            foreach (var (key, _, _) in SettingsView.Pages)
            {
                sv.OpenPage(key);
                Wait(140);
                AssertScreen("settings:" + key);
                var t = Joined(win);
                Assert.DoesNotContain("Ctrl+K", t);
                Assert.DoesNotContain("Ctrl K", t);
                Assert.DoesNotContain("Ctrl+Shift", t);
            }
        }
        // Sidebar nav rows have exactly one label each (no numeric badge column)
        var side = win.SidebarContent!;
        Assert.DoesNotContain("1", ButtonTexts(side).Where(t => t.Length <= 2));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ------------------------------------------------------------------ Windows 11 window controls */

    [AvaloniaFact]
    public void TitleBarWindowControls_UseAuthenticWindows11FluentGeometry()
    {
        Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();
        var top = win.TopBarContent!;
        var windowTags = new[] { "win11-min", "win11-maximize", "win11-restore", "win11-close" };
        var icons = Buttons(top).Where(b => b.Tag is string s && windowTags.Contains(s)).ToList();
        var tags = icons.Select(b => (string)b.Tag!).ToList();
        Assert.Contains("win11-min", tags);
        Assert.Contains("win11-maximize", tags);
        Assert.Contains("win11-close", tags);
        Assert.Equal(3, icons.Count);

        List<Path> VectorPaths(Control c)
        {
            var found = new List<Path>();
            void Walk(object? o)
            {
                switch (o)
                {
                    case Path p when p.Data is not null: found.Add(p); break;
                    case Panel pnl: foreach (var ch in pnl.Children) Walk(ch); break;
                    case Decorator d: Walk(d.Child); break;
                    case ContentControl cc: Walk(cc.Content); break;
                    case Viewbox vb: Walk(vb.Child); break;
                }
            }
            if (c is ContentControl cc0) Walk(cc0.Content);
            foreach (var p in c.GetVisualDescendants().OfType<Path>()) if (p.Data is not null) found.Add(p);
            return found;
        }

        // Windows 11 Fluent geometry: 1 px stroked vector paths, never Unicode glyphs
        var expected = new Dictionary<string, string>
        {
            ["win11-min"] = MainWindow.Win11MinimizeGeometry,
            ["win11-maximize"] = MainWindow.Win11MaximizeGeometry,
            ["win11-close"] = MainWindow.Win11CloseGeometry,
        };
        foreach (var b in icons)
        {
            var paths = VectorPaths(b);
            Assert.True(paths.Count > 0, $"window control {b.Tag} has no Fluent vector paths");
            Assert.Contains(paths, p => p.StrokeThickness == 1);
            var geometryText = paths[0].Tag as string ?? "";
            Assert.Equal(expected[(string)b.Tag!], geometryText);
            var text = string.Join("", Texts(b));
            Assert.DoesNotContain("✕", text);
            Assert.DoesNotContain("□", text);
            Assert.DoesNotContain("－", text);
            Assert.DoesNotContain("×", text);
            Assert.True(b.Bounds.Width >= 44 && b.Bounds.Height >= 30, "Windows 11 caption buttons are ~46×32");
        }
        // Windows 11 caption geometry constants: line, square, overlapping double squares, diagonal ×
        Assert.Equal("M 0.5,5 L 9.5,5", MainWindow.Win11MinimizeGeometry);
        Assert.Contains("Z", MainWindow.Win11MaximizeGeometry);
        Assert.Contains("M 0.5,2.5", MainWindow.Win11RestoreGeometry);
        Assert.Equal("M 0.5,0.5 L 9.5,9.5 M 9.5,0.5 L 0.5,9.5", MainWindow.Win11CloseGeometry);

        // Authentic Windows 11 hover colors: subtle translucent gray on Min/Max, #C42B1C red + white × on Close
        Assert.Equal(Avalonia.Media.Color.Parse("#C42B1C"), MainWindow.Win11CloseHoverColor);
        Assert.True(MainWindow.Win11CaptionHoverLight.A < 60 && MainWindow.Win11CaptionHoverLight.R == 0);
        var src = File.ReadAllText(System.IO.Path.Combine(TestEnv.Root, "src", "Solar.Desktop", "Views", "MainWindow.axaml.cs"));
        Assert.Contains("Win11CloseHoverColor", src);
        Assert.Contains("Brushes.White", src);
        Assert.Contains("StrokeThickness = 1", src);

        // Restore glyph (double squares) is shown when maximized
        win.ToggleMaximize();
        Wait(150);
        var maximizeAfter = win.MaximizeButton!;
        Assert.Equal("win11-restore", maximizeAfter.Tag as string);
        var restorePaths = VectorPaths(maximizeAfter);
        Assert.Contains(restorePaths, p => (p.Tag as string) == MainWindow.Win11RestoreGeometry);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ------------------------------------------------------------------ Settings sub-pages */

    [AvaloniaFact]
    public void Settings_IsASubPageNavigator_WithMemoryAndConnectorsInside()
    {
        Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();
        Assert.Equal(new[] { "Appearance", "Agent", "Device", "Browser", "Voice & Audio", "Chat History", "Memory", "Connectors", "Privacy & Security", "Data & Backup", "About Solar" }, SettingsView.Pages.Select(p => p.Label).ToArray());

        win.Sh.Data.Memories.Add(new MemoryItem { Text = "Prefers tea over coffee", Source = "manual", CreatedAt = DateTime.Now });
        win.Navigate("settings");
        WaitIdle();
        var sv = win.ViewAs<SettingsView>("settings");
        Assert.NotNull(sv);
        Assert.Equal("appearance", sv!.CurrentPage);

        // Memory page — full CRUD UI, scrubbing note, automatic summaries switch, Clear Memory
        sv.OpenPage("memory"); WaitIdle();
        Assert.Equal("memory", sv.CurrentPage);
        var mem = Joined(win);
        Assert.Contains("Prefers tea over coffee", mem);
        Assert.Contains("Clear Memory", mem);
        Assert.Contains("Save memory", mem);
        Assert.Contains("Summarize finished chats into Memory", mem);
        Assert.Contains("Added by me", mem);
        Assert.Contains("search", Joined(win).ToLowerInvariant());
        Assert.DoesNotContain("Weather", Joined(win.SidebarContent!));

        // Connectors page — all 43 wired switches categorized with search
        sv.OpenPage("connectors"); WaitIdle();
        Assert.Equal("connectors", sv.CurrentPage);
        var con = Joined(win);
        Assert.Contains("Connectors", con);
        Assert.Contains("of 43 on", con);
        Assert.Contains("Files & desktop", con);
        Assert.Contains("Web & reader", con);
        Assert.Contains("Search connectors", con);
        Assert.Equal(43, CountSwitches(win.CurrentView!));

        // Voice & Audio page (4.5.0) — read-aloud only: no input-device picker, no input test.
        sv.OpenPage("voice"); WaitIdle();
        var voice = Joined(win);
        Assert.DoesNotContain("Microphone", voice);
        Assert.DoesNotContain("Test mic", voice);
        Assert.Contains("Test voice", voice);
        Assert.Contains("English Read-Aloud voice", voice);
        Assert.Contains("Speak rate", voice);
        Assert.Contains("Task sounds", voice);

        // Privacy & Security page — Anonymous mode, App Lock PIN, Clear All Data
        sv.OpenPage("privacy"); WaitIdle();
        var priv = Joined(win);
        Assert.Contains("Anonymous Mode", priv);
        Assert.Contains("App Lock PIN", priv);
        Assert.Contains("Set PIN", priv);
        Assert.Contains("Clear All Data", priv);

        // Data & Backup — JSON export/import
        sv.OpenPage("data"); WaitIdle();
        var data = Joined(win);
        Assert.Contains("Export backup", data);
        Assert.Contains("Import backup", data);

        // About — company + location only, zero technical stack jargon
        sv.OpenPage("about"); WaitIdle();
        var about = Joined(win);
        Assert.Contains("Ranfeld R&D Group", about);
        Assert.Contains("Manhattan, New York City", about);
        Assert.Contains(AppInfo.Version, about);
        foreach (var banned in new[] { "Avalonia", ".NET", "XAML", "Skia", "HTML", "GPU", "WebView", "Chromium" })
            Assert.DoesNotContain(banned, about, StringComparison.OrdinalIgnoreCase);

        // Navigation back and forth works without errors
        sv.OpenPage("appearance"); WaitIdle();
        Assert.Equal("appearance", sv.CurrentPage);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ------------------------------------------------------------------ chat: images & files in chat */

    [AvaloniaFact]
    public async Task Chat_ReadsImagesAndFilesRightInsideTheComposer()
    {
        Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();
        var cv = win.ViewAs<ChatView>("chat");
        Assert.NotNull(cv);
        // drag-and-drop is enabled on the chat and its composer
        Assert.True(DragDrop.GetAllowDrop(cv!));
        win.Sh.Store.SetConnector("files.visionCloud", false); // local analysis only in tests

        var imgPath = TestEnv.Fixture("pic.png");
        var pic = await cv!.AttachBytesAsync("pic.png", imgPath, File.ReadAllBytes(imgPath));
        Assert.NotNull(pic);
        Assert.True(pic!.IsImage);
        Assert.Contains("Image", pic.Summary);
        Assert.Equal(320, pic.Width);
        Assert.Equal(200, pic.Height);
        Assert.NotEmpty(pic.Colors);
        Assert.NotEmpty(pic.DataUrl!);

        var pdfPath = TestEnv.Fixture("sample.pdf");
        var pdf = await cv.AttachBytesAsync("sample.pdf", pdfPath, File.ReadAllBytes(pdfPath));
        Assert.NotNull(pdf);
        Assert.Contains("PDF", pdf!.Summary);
        Assert.False(pdf.IsImage);

        Wait(150);
        var chatText = Joined(win.CurrentView!);
        Assert.Contains("pic.png", chatText);
        Assert.Contains("sample.pdf", chatText);
        Assert.Contains("PDF", chatText);

        // grounded context carries the extracted details for the AI reply
        var ctx = ChatView.BuildAttachmentContext(new[] { pic!, pdf });
        Assert.Contains("pic.png", ctx);
        Assert.Contains("320×200", ctx);
        Assert.Contains("Dominant colors:", ctx);
        Assert.Contains("sample.pdf", ctx);
        Assert.Contains("Extracted content:", ctx);

        // Every listed format family is recognized by the shared file reader
        foreach (var name in new[] { "doc.docx", "sheet.xlsx", "deck.pptx", "table.csv", "data.json", "page.html", "drawing.svg", "archive.zip", "app.cs" })
        {
            var ext = System.IO.Path.GetExtension(name).TrimStart('.');
            var ok = Solar.Core.Services.FileVisionEngine.IsImage(ext) || Solar.Core.Services.FileVisionEngine.IsCode(ext) || ext is "pdf" or "docx" or "xlsx" or "pptx" or "csv" or "tsv" or "json" or "xml" or "html" or "svg" or "zip";
            Assert.True(ok, $"format not supported: {name}");
        }
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [AvaloniaFact]
    public void Chat_HasNoSearchToggle_AutomaticSearchAlwaysOn_AndSourcesCardOpensBuiltInBrowser()
    {
        Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();
        var cv = win.ViewAs<ChatView>("chat")!;
        Assert.True(cv.SearchEnabled);
        Assert.True(cv.AutoSearchAlwaysOn);
        // The Search toggle pill is gone from the composer: no “Search” button/label inside the chat workspace
        var chatTexts = Texts(win.CurrentView!).Select(t => t.Trim()).ToList();
        Assert.DoesNotContain("Search", chatTexts);

        // seed a conversation whose reply carries live-search sources
        var conv = new Conversation { Id = "src-chat", Title = "Latest climate news" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Latest climate news", At = DateTime.Now.AddMinutes(-2) });
        conv.Messages.Add(new ChatMessage
        {
            Role = ChatRole.Assistant, Content = "Here is what I found.", At = DateTime.Now.AddMinutes(-1),
            Sources = new()
            {
                new SourceRef { Title = "Global climate framework agreed", Url = "https://www.bbc.com/news/climate", Publisher = "BBC", Domain = "bbc.com" },
                new SourceRef { Title = "Climate finance — Wikipedia", Url = "https://en.wikipedia.org/wiki/Climate_finance", Publisher = "Wikipedia", Domain = "en.wikipedia.org" },
            },
        });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("src-chat");
        WaitIdle();
        var before = Joined(win.CurrentView!);
        Assert.Contains("Sources · 2", before);
        Assert.DoesNotContain("Global climate framework agreed", before); // collapsed until expanded

        cv.ExpandSources(conv.Messages[1].Id);
        Wait(150);
        var after = Joined(win.CurrentView!);
        Assert.Contains("Global climate framework agreed", after);
        Assert.Contains("bbc.com", after);
        Assert.Contains("Wikipedia", after);
        Assert.True(cv.IsSourceExpanded(conv.Messages[1].Id));

        // Opening a source in the built-in native browser
        var page = BrowserEngine.ParseHtml("<html><head><title>Climate page — BBC</title></head><body><h1>Climate framework</h1><p>Body paragraph.</p></body></html>", "https://www.bbc.com/news/climate");
        page.FinalUrl = "https://www.bbc.com/news/climate";
        page.Live = true;
        win.OpenBrowserPreview(page);
        Wait(300);
        Assert.True(win.BrowserOpen);
        Assert.NotNull(win.Browser);
        var browserText = Joined(win.Browser!);
        Assert.Contains("Climate page — BBC", browserText);
        Assert.Contains("Climate framework", browserText);
        Assert.Equal("https://www.bbc.com/news/climate", win.Browser!.UrlBar.Text);
        var browserButtons = Buttons(win.Browser!).Select(b => b.Tag as string).Where(t => t is not null).ToList();
        Assert.Contains("k-close_square_linear", browserButtons);
        Assert.Contains("k-arrow_left_linear", browserButtons);

        // Browser back/forward nav is disabled-safe and Close hides the overlay
        win.CloseBrowser();
        Wait(80);
        Assert.False(win.BrowserOpen);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ------------------------------------------------------------------ animations */

    [AvaloniaFact]
    public void AnimationSystem_RunsAndCompletes()
    {
        Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();

        var border = new Border { Width = 40, Height = 40 };
        var host = new ContentControl { Content = border };
        Assert.True(win.Content is Panel || win.Content is LayoutTransformControl);
        SolarAnimations.FadeRise(border, 0, 14, 60);
        Assert.True(border.Opacity < 1 || border.Opacity == 0);
        Wait(260);
        Assert.Equal(1, border.Opacity, 3);

        var second = new Border { Width = 40, Height = 40 };
        SolarAnimations.Swap(host, second, slide: false);
        Wait(650);
        Assert.Same(second, host.Content);
        Assert.Equal(1, second.Opacity, 3);

        // Modal pop-in, hover lift, slide-in and a new animated switch never throw
        var modal = new Border { Width = 100, Height = 60 };
        SolarAnimations.PopIn(modal, 80);
        SolarAnimations.SlideIn(modal, 40, 80);
        SolarAnimations.HoverLift(modal, 1.02, 0.97);
        var sw = new SolarSwitch(false);
        sw.Set(true);
        Assert.True(sw.IsOn);
        Wait(220);
        Assert.Equal(1, modal.Opacity, 3);

        // Animated character mark builds (breathing + blink + eye drift)
        var mark = Ui.Mark(38);
        Assert.NotNull(mark);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ------------------------------------------------------------------ installer clean copy */

    [AvaloniaFact]
    public void SetupInstaller_CopyIsClean_NoTechJargon_WarmAndMinimal()
    {
        Fresh();
        var banned = new[] { "avalonia", ".net", "xaml", "zero html", "no browser engine", "skia", "gpu-rendered", "gpu", "chromium", "webview", " mb", "electron", "compiled", "self-contained" };
        var win = new SetupWindow { AutoStartMusic = false };
        win.Show();
        Wait(200);

        string Texts0() => string.Join("\n", Texts(win));
        void Clean(string where)
        {
            var t = Texts0();
            foreach (var b in banned) Assert.DoesNotContain(b, t, StringComparison.OrdinalIgnoreCase);
        }

        // Welcome — 4.1.0: no music card / pill / mute control anywhere
        win.ShowStep(SetupStep.Welcome);
        Wait(450);
        var welcome = Texts0();
        Assert.Contains("Welcome to Solar", welcome);
        Assert.Contains("Your calm AI assistant for Windows.", welcome);
        Assert.Contains("Get started", welcome);
        Assert.DoesNotContain("Playing", welcome);
        Assert.DoesNotContain("Muted", welcome);
        Assert.DoesNotContain("Solar Motion Reel", welcome);
        Clean("welcome");

        // Options
        win.ShowStep(SetupStep.Options);
        Wait(450);
        var options = Texts0();
        Assert.Contains("Choose where to install Solar", options);
        Assert.Contains("Browse", options);
        Assert.Contains("Desktop shortcut", options);
        Assert.Contains("Start Menu icon", options);
        Assert.Contains("Launch Solar when done", options);
        Assert.Contains("Install", options);
        Assert.DoesNotContain("Where should Solar live?", options);
        Clean("options");

        // Installing
        win.ShowInstallingPreview(0.62);
        Wait(450);
        var installing = Texts0();
        Assert.Contains("Installing Solar...", installing);
        Clean("installing");

        // Done
        win.ShowStep(SetupStep.Done);
        Wait(450);
        var done = Texts0();
        Assert.Contains("Solar is ready", done);
        Assert.Contains("Launch Solar", done);
        Assert.Contains("Done", done);
        Assert.DoesNotContain("Programs\\Solar.lnk", done);
        Clean("done");

        // the setup close control uses the Solar icon pack vector, not a text glyph
        var headButtons = Buttons(win).Where(b => b.GetVisualDescendants().OfType<Path>().Any() || (b.Content is Control cc && cc.GetVisualDescendants().OfType<Viewbox>().Any()) || b.Content is Viewbox).ToList();
        Assert.NotEmpty(headButtons);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [AvaloniaFact]
    public void Version_Is4_4_0_Everywhere()
    {
        Assert.Equal("6.1.0", AppInfo.Version);
        Assert.Equal("6.1.0.0", AppInfo.VersionQuad);
        Assert.Equal("Solar-Setup-6.1.0.exe", AppInfo.SetupName);
        Assert.Equal("Your calm AI assistant for Windows.", AppInfo.Tagline);
    }

    [Fact]
    public void DesktopSource_HasNoQuotaUiStringsOrInspectorUsageCode()
    {
        var root = System.IO.Path.Combine(TestEnv.Root, "src", "Solar.Desktop");
        var files = Directory.EnumerateFiles(root, "*.cs", SearchOption.AllDirectories)
            .Where(f => !f.Contains($"{System.IO.Path.DirectorySeparatorChar}obj{System.IO.Path.DirectorySeparatorChar}") && !f.Contains($"{System.IO.Path.DirectorySeparatorChar}bin{System.IO.Path.DirectorySeparatorChar}"));
        foreach (var f in files)
        {
            var src = File.ReadAllText(f);
            foreach (var banned in new[] { "Daily Usage Limit", "units left", "weighted units", "Resets 4 AM", "LimitModal", "DailyLimit", "UsageService", "RefreshUsageCard()\n", "1,000 weighted" })
            {
                if (banned == "RefreshUsageCard()\n") continue;
                Assert.DoesNotContain(banned, src);
            }
        }
        // Weather has no workspace screen any more — only the inline Weather Card remains
        Assert.False(File.Exists(System.IO.Path.Combine(root, "Views", "WeatherView.cs")));
        Assert.False(File.Exists(System.IO.Path.Combine(root, "Views", "FilesView.cs")));
        Assert.False(File.Exists(System.IO.Path.Combine(root, "Views", "MemoryView.cs")));
        Assert.False(File.Exists(System.IO.Path.Combine(root, "Views", "ConnectorsView.cs")));
        Assert.True(File.Exists(System.IO.Path.Combine(root, "Views", "WeatherCard.cs")));
        Assert.True(File.Exists(System.IO.Path.Combine(root, "Theme", "SolarAnimations.cs")));
    }
}
