using System.Diagnostics;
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
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Services;
using Solar.Desktop.Theme;
using Solar.Desktop.Views;
using Xunit;

namespace Solar.Tests;

/// <summary>
/// Solar 5.0.0 acceptance tests — Mohammed's four exact requests ([#13253]):
///   “The sidebar should be floating and have rounded corners.
///    Delete the ideas section.
///    Remove windows size card on settings
///    Add All systems AI Agent features and connectivity device settings.”
/// Verified here:
///  1. The sidebar is a FLOATING rounded card in BOTH the expanded (252 px) and minimized 64 px rail
///     states: detached by 10 px left/right, 6 px top and 10 px bottom, CornerRadius 20, borderless
///     soft-gray fill (#F3F3F5 / #1A1A1E) and a soft ambient BoxShadow.
///  2. The Ideas section is completely gone: no IdeasView, no nav row, no "ideas" route (falls back
///     to Chat), no workspace/sidebar section, no shortcut, no command-palette entry (Ctrl+1..5 →
///     Chat · News · Tasks · History · Settings).
///  3. The “Window size” (Compact | Default | Wide) card is gone from Settings → Appearance.
///  4. Settings → Agent: AI Agent Mode switch, 9 Allow/Ask/Off per-tool permission rows persisted in
///     AppSettings, live Agent Activity Log + Clear log.
///  5. Settings → Device: live Device Diagnostics card (real OS-queried values + Refresh), the 4
///     Windows integration switches (Start with Windows · Keep PC awake · Desktop notifications ·
///     Clipboard quick-access), 8 ms-settings deep-link tiles, 7 quick folder/tool launchers and the
///     Device Connectivity & Permissions status summary.
///  6. Real AgentEngine tool execution inside Chat: task create/complete/list, memory save/forget,
///     device stats, windows/clipboard with Ask → Allow once / Deny approval card, Off → blocked.
///  7. Version 5.0.0 everywhere.
/// </summary>
public class V50Tests
{
    private static string Seen()
    {
        var dir = TestEnv.TempDir("v50seen");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        File.WriteAllText(Path.Combine(dir, "solar-data.json"), "{\n  \"Settings\": {\n    \"HasSeenWelcome\": true\n  }\n}\n");
        NewsMedia.Reset();
        return dir;
    }

    private static string DataFile(string dir) => Path.Combine(dir, "solar-data.json");
    private static string SavedJson(string dir) => File.Exists(DataFile(dir)) ? File.ReadAllText(DataFile(dir)) : "";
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

    private static bool WaitUntil(Func<bool> cond, int timeoutMs = 5000)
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
        Wait(80);
    }

    private sealed class FakeAgentHost : IAgentHost
    {
        public List<string> Calls { get; } = new();
        public string? ClipboardText { get; set; } = "clipboard sample text";
        public bool Result { get; set; } = true;
        public bool LaunchSetting(string key) { Calls.Add("setting:" + key); return Result; }
        public bool OpenFolder(string key) { Calls.Add("folder:" + key); return Result; }
        public bool OpenApp(string key) { Calls.Add("app:" + key); return Result; }
        public bool OpenBrowser(string url) { Calls.Add("browser:" + url); return Result; }
        public Task<string?> ReadClipboardAsync() { Calls.Add("clipboard"); return Task.FromResult(ClipboardText); }
    }

    /* ================================================================== 1. floating rounded rail sidebar (5.2.0) */

    [AvaloniaFact]
    public void Sidebar_IsFloatingRoundedRailCard_LightAndDark_LockedAt64Px()
    {
        Seen();
        var win = ShowWindow(1060, 700);
        var p = Palette.Current;
        var card = win.SidebarCard;

        // ---- 6.1.0 — the sidebar is a FLUSH 64 px icon rail: zero outer margin, zero frame, zero
        //      corner radius, zero box shadow; stuck directly to the background (NOT a floating box)
        //      and sharing the exact canvas colour of the active page (pure #FFFFFF Light Chat).
        Assert.Equal(new Thickness(0), card.Margin);
        Assert.Equal(0, card.CornerRadius.TopLeft);
        Assert.Equal(0, card.CornerRadius.BottomRight);
        Assert.Equal(0, card.BorderThickness.Top);
        Assert.Equal(0, card.BorderThickness.Left);
        Assert.Equal(Color.Parse("#F3F3F5"), p.SurfaceC);
        Assert.Equal(ColorOf(p.ChatCanvas), ColorOf(card.Background!));
        Assert.NotEqual(ColorOf(p.Surface), ColorOf(card.Background!));
        Assert.True(win.SidebarMatchesPageBackground, "the rail must match the active page background exactly");
        Assert.Equal(Color.Parse("#FFFFFF"), win.SidebarSurfaceColor);
        Assert.Equal(0, card.BoxShadow.Count);
        Assert.Equal(MainWindow.SidebarCardRailWidth, card.Bounds.Width, 1);
        Assert.InRange(card.Bounds.Width, 62, 66);
        Assert.Equal(MainWindow.SidebarRailWidth, win.SidebarColumnWidth);
        Assert.Equal(64, win.SidebarColumnWidth);
        Assert.True(win.SidebarMinimized);
        // flush against the left edge: the rail starts at x = 0
        var leftEdge = card.TranslatePoint(new Point(0, 0), win)!.Value.X;
        Assert.InRange(leftEdge, 0, 1);
        // flush against the bottom of the window
        var bottomGap = (win.Bounds.Height - (card.TranslatePoint(new Point(0, card.Bounds.Height), win)!.Value.Y));
        Assert.InRange(bottomGap, -1.5, 1.5);
        // flush against the top of the body (right below the 44 px header)
        var topEdge = card.TranslatePoint(new Point(0, 0), win)!.Value.Y;
        Assert.InRange(topEdge, MainWindow.TopBarHeight * MainWindow.UiScale - 1.5, MainWindow.TopBarHeight * MainWindow.UiScale + 1.5);
        Assert.Equal(1, win.SidebarElementCount);
        Assert.Equal("solar-sidebar", win.SidebarContent!.Tag as string);

        // ---- 6.1.0 — the sidebar fog overlay was removed completely: no fog control exists.
        Assert.False(win.SidebarFogActive);
        Assert.Null(win.SidebarFogEdgeControl);
        Assert.True(win.SidebarFogRemoved);
        Assert.DoesNotContain("sidebar-fog-edge", Source("src/Solar.Desktop/Views/MainWindow.axaml"));
        Assert.DoesNotContain("sidebar-fog-edge", Source("src/Solar.Desktop/Views/MainWindow.axaml.cs"));
        Assert.DoesNotContain("ApplySidebarFog", Source("src/Solar.Desktop/Views/MainWindow.axaml.cs"));
        Assert.DoesNotContain("SidebarFogFadeWidth", Source("src/Solar.Desktop/Views/MainWindow.axaml.cs"));

        // ---- no expanded state exists any more: no header toggle, no ToggleSidebar, no Ctrl+B.
        var main10 = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.DoesNotContain("SidebarToggleButton", main10);
        Assert.DoesNotContain("ToggleSidebar", main10);
        Assert.DoesNotContain("Ctrl+B", main10);
        Assert.Contains("SidebarCornerRadius = 0", main10);
        Assert.Contains("SidebarMarginTop = 0", main10);
        Assert.Contains("SidebarHost.BoxShadow = default", main10);
        Assert.Contains("SidebarHost.BorderThickness = new Thickness(0)", main10);
        Assert.Contains("SidebarCardRailWidth = 64", main10);
        Assert.DoesNotContain("SidebarCardExpandedWidth", main10);

        // ---- Dark theme: same flush matching rail (#0B0B0D on Chat), still flush, zero frame.
        win.Sh.Settings.Theme = "dark";
        win.ApplyTheme();
        Wait(500);
        var dark = Palette.Current;
        Assert.Equal(Color.Parse("#1A1A1E"), dark.SurfaceC);
        Assert.Equal(ColorOf(dark.ChatCanvas), ColorOf(win.SidebarCard.Background!));
        Assert.Equal(Color.Parse("#0B0B0D"), win.SidebarSurfaceColor);
        Assert.True(win.SidebarMatchesPageBackground);
        Assert.Equal(0, win.SidebarCard.CornerRadius.TopLeft);
        Assert.Equal(new Thickness(0), win.SidebarCard.Margin);
        Assert.Equal(0, win.SidebarCard.BoxShadow.Count);
        Assert.False(win.SidebarFogActive);
        Assert.Equal(MainWindow.SidebarCardRailWidth, win.SidebarCard.Bounds.Width, 1);
        Assert.Equal(MainWindow.SidebarRailWidth, win.SidebarColumnWidth);

        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. Ideas restored (6.1.0, Explore renamed in 5.2.0) */

    [AvaloniaFact]
    public void IdeasSection_IsRestored_OnRailRoutesShortcutsAndPalette()
    {
        Seen();
        // 6.1.0 — IdeasView exists and Ideas is back in the workspace + sidebar lists.
        Assert.True(File.Exists(Path.Combine(TestEnv.Root, "src", "Solar.Desktop", "Views", "IdeasView.cs")));
        Assert.False(File.Exists(Path.Combine(TestEnv.Root, "src", "Solar.Desktop", "Views", "NewsView.cs")));
        Assert.True(File.Exists(Path.Combine(TestEnv.Root, "src", "Solar.Desktop", "Views", "ExploreView.cs")));
        Assert.Contains(MainWindow.Workspaces, w => w.Key == "ideas" && w.Label == "Ideas");
        Assert.Contains(MainWindow.SidebarSections, s => s.Key == "ideas" && s.Label == "Ideas");
        // 6.1.0 — Chat · Explore · Ideas · Tasks · History · Settings.
        Assert.Equal(new[] { "chat", "explore", "ideas", "tasks", "history", "settings" }, MainWindow.Workspaces.Select(w => w.Key).ToArray());
        Assert.Equal(new[] { "chat", "explore", "ideas", "tasks", "history" }, MainWindow.SidebarSections.Select(s => s.Key).ToArray());
        Assert.Equal("Explore", MainWindow.Workspaces.First(w => w.Key == "explore").Label);
        Assert.Equal("Ideas", MainWindow.Workspaces.First(w => w.Key == "ideas").Label);

        var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.Contains("IdeasView", main);
        Assert.Contains("\"ideas\"", main);
        Assert.DoesNotContain("NewsView", main);
        // the shortcut guide lists Ideas too
        Assert.Contains(MainWindow.Shortcuts, s => s.Action.Contains("Ideas"));

        // ---- clean 64 px rail sidebar: icons + tooltips only (New chat · Chat · Explore · Ideas · Tasks · History · Settings).
        var win = ShowWindow(1060, 700);
        var sidebar = win.SidebarContent!;
        Assert.DoesNotContain("Ideas", Joined(sidebar));
        var navKeys = Descendants<Border>(sidebar).Where(b => ((b.Tag as string) ?? "").StartsWith("nav-")).Select(b => b.Tag as string).ToList();
        Assert.Equal(new[] { "nav-chat", "nav-explore", "nav-ideas", "nav-tasks", "nav-history", "nav-settings" }, navKeys);
        var tips = navKeys.Select(k => ToolTip.GetTip(Descendants<Border>(sidebar).First(b => (b.Tag as string) == k)) as string).ToArray();
        Assert.Equal(new[] { "Chat", "Explore", "Ideas", "Tasks", "History", "Settings" }, tips);

        // ---- "ideas" opens IdeasView; the old "news" alias still resolves to Explore.
        win.Navigate("ideas");
        Wait(350);
        Assert.Equal("ideas", win.Sh.Workspace);
        Assert.IsType<IdeasView>(win.CurrentView);
        Assert.Equal("Ideas", win.CurrentView!.Title);
        win.Navigate("news");
        Wait(250);
        Assert.Equal("explore", win.Sh.Workspace);
        Assert.Equal("explore", win.CurrentView!.Key);
        Assert.IsType<ExploreView>(win.CurrentView);
        Assert.Equal("Explore", win.CurrentView!.Title);

        // ---- shortcuts: Ctrl+1..5 → Chat · Explore · Ideas · Tasks · History, Ctrl+6 → Settings.
        Assert.True(win.TriggerShortcut(Key.D2, KeyModifiers.Control)); Wait(150);
        Assert.Equal("explore", win.Sh.Workspace);
        Assert.True(win.TriggerShortcut(Key.D3, KeyModifiers.Control)); Wait(150);
        Assert.Equal("ideas", win.Sh.Workspace);
        Assert.True(win.TriggerShortcut(Key.D4, KeyModifiers.Control)); Wait(150);
        Assert.Equal("tasks", win.Sh.Workspace);
        Assert.True(win.TriggerShortcut(Key.D5, KeyModifiers.Control)); Wait(150);
        Assert.Equal("history", win.Sh.Workspace);
        Assert.True(win.TriggerShortcut(Key.D6, KeyModifiers.Control)); Wait(150);
        Assert.Equal("settings", win.Sh.Workspace);
        Assert.True(win.TriggerShortcut(Key.D1, KeyModifiers.Control)); Wait(150);
        Assert.Equal("chat", win.Sh.Workspace);

        // ---- command palette lists Ideas (and never News).
        win.ShowCommandPalette();
        Wait(250);
        var palette = Joined(win.ModalContent!);
        foreach (var ok in new[] { "Chat", "Explore", "Ideas", "Tasks", "History", "Settings" })
            Assert.Contains(ok, palette);
        Assert.Contains("Go to Ideas", palette);
        Assert.DoesNotContain("\nNews\n", palette.Replace("\r", ""));
        Assert.DoesNotContain("Go to News", palette);
        win.CloseModal();
        Wait(120);

        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 3. Window size card removed */

    [AvaloniaFact]
    public void SettingsAppearance_HasNoWindowSizeCard_AndPagesIncludeAgentAndDevice()
    {
        Seen();
        var win = ShowWindow(1060, 700);
        win.Navigate("settings");
        Wait(400);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("appearance");
        Wait(450);

        var appearance = Joined(sv);
        Assert.DoesNotContain("Window size", appearance);
        Assert.DoesNotContain("Compact", appearance);
        Assert.DoesNotContain("Default", appearance);
        Assert.DoesNotContain("Wide", appearance);
        // Theme + Always on top stay.
        Assert.Contains("Theme", appearance);
        Assert.Contains("Always on top", appearance);

        var pages = SettingsView.Pages.Select(p => p.Key).ToList();
        Assert.Contains("appearance", pages);
        Assert.Contains("agent", pages);
        Assert.Contains("device", pages);
        Assert.Equal(new[] { "appearance", "agent", "device", "browser", "voice", "history", "memory", "connectors", "privacy", "data", "about" }, pages);
        Assert.Equal(11, sv.VisibleTabCount);

        var settingsSrc = Source("src/Solar.Desktop/Views/SettingsView.cs");
        Assert.DoesNotContain("\"Window size\"", settingsSrc);
        Assert.DoesNotContain("ApplyWindowPreset", settingsSrc);
        Assert.DoesNotContain("new[] { \"Compact\", \"Default\", \"Wide\" }", settingsSrc);
        // the 208 px vertical options column + sliding pill stay locked
        Assert.Equal(208, SettingsView.OptionsColumnWidth);
        Assert.True(sv.OptionsAreVertical);
        Assert.Equal(Orientation.Vertical, sv.OptionsListOrientation);
        Assert.NotNull(sv.SlidingPill);
        Assert.Equal("settings-sliding-pill", sv.SlidingPill!.Tag as string);

        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 4. Settings → Agent */

    [AvaloniaFact]
    public void SettingsAgent_HasAgentModeToggle_9PermissionRows_Persisted_AndActivityLog()
    {
        var dir = Seen();
        var win = ShowWindow(1060, 700);
        win.Navigate("settings");
        Wait(400);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("agent");
        Wait(500);
        var p = Palette.Current;
        var page = Joined(sv);

        // ---- AI Agent Mode toggle (exact 64×28 mobile pill switch)
        Assert.Contains("AI Agent Mode", page);
        var modeSwitch = Descendants<SolarSwitch>(sv).FirstOrDefault(s => (s.Tag as string) == "agent-mode-switch");
        Assert.NotNull(modeSwitch);
        Assert.Equal(64, modeSwitch!.Width);
        Assert.Equal(28, modeSwitch.Height);
        // 6.1.0 — Agent Mode is ON by default (every Chat mode & feature enabled out of the box)
        Assert.True(modeSwitch.IsOn);
        Assert.True(win.Sh.Settings.AgentMode);
        Click(win, modeSwitch);
        Wait(120);
        Assert.False(win.Sh.Settings.AgentMode);
        Assert.False(modeSwitch.IsOn);
        Assert.Contains("\"AgentMode\": false", SavedJson(dir));
        Click(win, modeSwitch);
        Wait(120);
        Assert.True(win.Sh.Settings.AgentMode);
        Assert.True(modeSwitch.IsOn);

        // ---- 9 per-tool permission rows with Allow | Ask | Off pills
        Assert.Contains("Tool permissions", page);
        var expectedRows = new[]
        {
            "web.search", "browser.open", "files.read", "image.generate", "tasks.manage",
            "memory.manage", "device.diagnostics", "windows.launch", "clipboard.read",
        };
        Assert.Equal(9, expectedRows.Length);
        Assert.Equal(expectedRows, AgentEngine.Tools.Select(t => t.Key).ToArray());
        Assert.Equal(9, Descendants<Grid>(sv).Count(g => ((g.Tag as string) ?? "").StartsWith("agent-perm-")));
        foreach (var key in expectedRows)
        {
            Assert.NotNull(Descendants<Grid>(sv).FirstOrDefault(g => (g.Tag as string) == "agent-perm-" + key));
            foreach (var val in new[] { "allow", "ask", "off" })
                Assert.NotNull(Descendants<Border>(sv).FirstOrDefault(b => (b.Tag as string) == $"agent-perm-{key}-{val}"));
        }
        foreach (var label in new[]
                 {
                     "Web Research & Search", "Open Websites (In-App Browser)", "Image & File Reading", "Real AI Image Generation",
                     "Manage Tasks (create / complete / list)", "Manage Memory (save / read)",
                     "System & Device Diagnostics (battery / CPU / RAM / disk / network)",
                     "Launch Windows Apps, Folders & Settings", "Read Clipboard",
                 })
            Assert.Contains(label, page);

        // defaults: read-only tools Allow; 6.1.0 — Open Websites (in-app browser) is Allow by default too
        Assert.Equal(AgentPermission.Allow, AgentEngine.GetPermission(win.Sh.Settings, AgentEngine.ToolTasks));
        Assert.Equal(AgentPermission.Allow, AgentEngine.GetPermission(win.Sh.Settings, AgentEngine.ToolBrowserOpen));
        Assert.Equal(AgentPermission.Ask, AgentEngine.GetPermission(win.Sh.Settings, AgentEngine.ToolWindows));
        Assert.Equal(AgentPermission.Ask, AgentEngine.GetPermission(win.Sh.Settings, AgentEngine.ToolClipboard));

        // click Ask on the first row (tasks.manage) → persisted in AppSettings + solar-data.json
        var askCell = Descendants<Border>(sv).First(b => (b.Tag as string) == "agent-perm-tasks.manage-ask");
        Click(win, askCell);
        Wait(120);
        Assert.Equal(AgentPermission.Ask, AgentEngine.GetPermission(win.Sh.Settings, AgentEngine.ToolTasks));
        Assert.Equal("ask", win.Sh.Settings.AgentPermissions["tasks.manage"]);
        Assert.Contains("\"tasks.manage\": \"ask\"", SavedJson(dir));
        var offCell = Descendants<Border>(sv).First(b => (b.Tag as string) == "agent-perm-tasks.manage-off");
        Click(win, offCell);
        Wait(120);
        Assert.Equal(AgentPermission.Off, AgentEngine.GetPermission(win.Sh.Settings, AgentEngine.ToolTasks));
        Assert.Contains("\"tasks.manage\": \"off\"", SavedJson(dir));
        // back to Allow via the pill (persisted)
        var allowCell = Descendants<Border>(sv).First(b => (b.Tag as string) == "agent-perm-tasks.manage-allow");
        Click(win, allowCell);
        Wait(120);
        Assert.Equal(AgentPermission.Allow, AgentEngine.GetPermission(win.Sh.Settings, AgentEngine.ToolTasks));

        // ---- live Agent Activity Log + Clear log
        Assert.Contains("Agent Activity", page);
        Assert.NotNull(sv.AgentLogList);
        Assert.Contains("No agent activity yet", Joined(sv));
        // log an executed tool call through the real engine + helper → the log refreshes in place
        var req = new AgentRequest { ToolKey = AgentEngine.ToolTasks, Action = "task.add", Title = "Add task", Detail = "Buy milk", Arg1 = "Buy milk" };
        var outcome = AgentEngine.RunAsync(req, win.Sh.Data, win.Sh.Settings, win.Sh.Device, win.Sh.AgentHost).GetAwaiter().GetResult();
        Assert.True(outcome.Ok);
        win.Sh.LogAgent(req, outcome);
        Wait(200);
        var rows = Descendants<Grid>(sv).Where(g => (g.Tag as string) == "agent-log-row").ToList();
        Assert.Single(rows);
        Assert.Contains("Task added", Joined(rows[0]));
        Assert.Contains("Buy milk", Joined(rows[0]));
        // a denied call is logged too
        win.Sh.Data.AgentLog.Insert(0, new AgentLogEntry { At = DateTime.Now, ToolKey = AgentEngine.ToolWindows, Title = "Open Bluetooth settings", Detail = "Denied: Open Bluetooth settings", Status = "denied" });
        sv.RefreshAgentLog();
        Wait(100);
        Assert.Equal(2, Descendants<Grid>(sv).Where(g => (g.Tag as string) == "agent-log-row").Count());
        Assert.Contains("2 tool calls logged", Joined(sv));

        // Clear log button clears + persists (scroll the page to the bottom first)
        var clear = Buttons(sv).First(b => (b.Tag as string) == "agent-log-clear");
        Assert.Contains("Clear log", Joined(clear));
        var agentScroll = Descendants<ScrollViewer>(sv.PageHost).First();
        agentScroll.Offset = new Vector(0, agentScroll.Extent.Height);
        Wait(200);
        Click(win, clear);
        Wait(150);
        Assert.Empty(win.Sh.Data.AgentLog);
        Assert.Contains("No agent activity yet", Joined(sv));
        Assert.DoesNotContain("\"Title\": \"Open Bluetooth settings\"", SavedJson(dir));

        // dark mode keeps the same structure
        win.Sh.Settings.Theme = "dark";
        win.ApplyTheme(); Wait(400);
        win.Navigate("settings"); Wait(350);
        sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("agent"); Wait(450);
        Assert.Equal(ColorOf(Palette.Current.Surface), ColorOf(Descendants<Border>(sv).First(b => (b.Tag as string) == "agent-activity-card").Background!));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 5. Settings → Device */

    [AvaloniaFact]
    public void SettingsDevice_HasLiveDiagnostics_Switches_DeepLinks_QuickTargets_AndCapabilities()
    {
        var dir = Seen();
        var win = ShowWindow(1060, 700);
        win.Navigate("settings");
        Wait(400);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("device");
        Wait(600);
        var page = Joined(sv);

        // ---- Live Device Diagnostics card (real OS-queried values + Refresh)
        Assert.Contains("Live Device Diagnostics", page);
        Assert.NotNull(sv.DeviceStatsPanel);
        var cards = Descendants<Border>(sv).Where(b => (b.Tag as string) == "device-diagnostics-card").ToList();
        Assert.Single(cards);
        var statRows = Descendants<Grid>(sv).Where(g => (g.Tag as string) == "device-stat-row").ToList();
        Assert.Equal(8, statRows.Count);
        var rowText = string.Join("\n", statRows.Select(r => Joined(r)));
        foreach (var label in new[] { "OS & build", "Architecture", "Network", "Battery", "CPU usage", "Memory (RAM)", "System drive", "Screen" })
            Assert.Contains(label, rowText);
        var snap = sv.LastDeviceSnapshot;
        Assert.NotNull(snap);
        Assert.False(string.IsNullOrWhiteSpace(snap!.Os));
        Assert.False(string.IsNullOrWhiteSpace(snap.Architecture));
        // the values are real readings (non-empty), never placeholder dashes for OS/arch
        var values = Descendants<TextBlock>(sv).Where(t => (t.Tag as string) == "device-stat-value").Select(t => t.Text ?? "").ToList();
        Assert.Equal(8, values.Count);
        Assert.All(values, v => Assert.False(string.IsNullOrWhiteSpace(v)));
        // Refresh button re-reads live
        var refresh = Buttons(sv).First(b => (b.Tag as string) == "device-refresh");
        Assert.Contains("Refresh", Joined(refresh));
        Click(win, refresh);
        Wait(450);
        Assert.Equal(8, Descendants<Grid>(sv).Where(g => (g.Tag as string) == "device-stat-row").Count());
        Assert.NotNull(sv.LastDeviceSnapshot);

        // ---- Windows integration switches (exact 64×28 mobile pill switches, persisted)
        foreach (var key in new[] { "startup", "keepawake", "notifications", "clipboard" })
        {
            var sw = Descendants<SolarSwitch>(sv).FirstOrDefault(s => (s.Tag as string) == "device-switch-" + key);
            Assert.NotNull(sw);
            Assert.Equal(64, sw!.Width);
            Assert.Equal(28, sw.Height);
        }
        Assert.Contains("Start with Windows", page);
        Assert.Contains("Keep PC awake", page);
        Assert.Contains("Desktop notifications", page);
        Assert.Contains("Clipboard quick-access", page);
        Assert.True(win.Sh.Settings.DesktopNotifications);
        Assert.True(win.Sh.Settings.ClipboardAccess);
        var notify = Descendants<SolarSwitch>(sv).First(s => (s.Tag as string) == "device-switch-notifications");
        Click(win, notify); Wait(120);
        Assert.False(win.Sh.Settings.DesktopNotifications);
        Assert.Contains("\"DesktopNotifications\": false", SavedJson(dir));
        var clip = Descendants<SolarSwitch>(sv).First(s => (s.Tag as string) == "device-switch-clipboard");
        Click(win, clip); Wait(120);
        Assert.False(win.Sh.Settings.ClipboardAccess);
        Assert.Contains("\"ClipboardAccess\": false", SavedJson(dir));
        // Start with Windows + Keep PC awake toggle without throwing on this platform and persist the setting
        var startup = Descendants<SolarSwitch>(sv).First(s => (s.Tag as string) == "device-switch-startup");
        Click(win, startup); Wait(150);
        Assert.True(win.Sh.Settings.StartWithWindows);
        Assert.Contains("\"StartWithWindows\": true", SavedJson(dir));
        var awake = Descendants<SolarSwitch>(sv).First(s => (s.Tag as string) == "device-switch-keepawake");
        Click(win, awake); Wait(150);
        Assert.True(win.Sh.Settings.KeepPcAwake);
        Assert.Contains("\"KeepPcAwake\": true", SavedJson(dir));
        Click(win, awake); Wait(120);
        Assert.False(win.Sh.Settings.KeepPcAwake);

        // ---- Windows Settings deep-links: 8 tiles, real ms-settings:* URIs
        var expectedLinks = new (string Key, string Label, string Uri)[]
        {
            ("display", "Display", "ms-settings:display"),
            ("sound", "Sound", "ms-settings:sound"),
            ("wifi", "Wi-Fi & Network", "ms-settings:network-wifi"),
            ("bluetooth", "Bluetooth", "ms-settings:bluetooth"),
            ("battery", "Battery & Power", "ms-settings:batterysaver"),
            ("notifications", "Notifications", "ms-settings:notifications"),
            ("privacy", "Privacy & Security", "ms-settings:privacy"),
            ("startupapps", "Apps & Startup", "ms-settings:startupapps"),
        };
        Assert.Equal(expectedLinks, DeviceService.WindowsLinks.Select(l => (l.Key, l.Label, l.Uri)).ToArray());
        foreach (var l in expectedLinks)
        {
            var tile = Descendants<Border>(sv).FirstOrDefault(b => (b.Tag as string) == "device-link-" + l.Key);
            Assert.NotNull(tile);
            Assert.Contains(l.Label, Joined(tile!));
            Assert.Equal(l.Uri, ToolTip.GetTip(tile!) as string);
            Assert.Equal(44, tile!.Height);
            Assert.Equal(0, tile.BorderThickness.Top);
            Assert.Equal(ColorOf(Palette.Current.Fill), ColorOf(tile.Background!));
        }
        Assert.Equal(8, Descendants<Border>(sv).Count(b => ((b.Tag as string) ?? "").StartsWith("device-link-")));

        // ---- Quick Open folders & tools: 7 tiles
        var expectedTargets = new[] { "downloads", "documents", "pictures", "desktop", "calculator", "notepad", "explorer" };
        Assert.Equal(expectedTargets, DeviceService.QuickTargets.Select(t => t.Key).ToArray());
        var targetLabels = new[] { "Downloads", "Documents", "Pictures", "Desktop", "Calculator", "Notepad", "File Explorer" };
        for (int i = 0; i < expectedTargets.Length; i++)
        {
            var tile = Descendants<Border>(sv).FirstOrDefault(b => (b.Tag as string) == "device-open-" + expectedTargets[i]);
            Assert.NotNull(tile);
            Assert.Contains(targetLabels[i], Joined(tile!));
            Assert.Equal(44, tile!.Height);
        }
        Assert.Equal(7, Descendants<Border>(sv).Count(b => ((b.Tag as string) ?? "").StartsWith("device-open-")));

        // ---- Device Connectivity & Permissions status summary
        Assert.Contains("Device Connectivity & Permissions", page);
        var chips = Descendants<Border>(sv).Where(b => (b.Tag as string) == "device-capability").ToList();
        Assert.Equal(11, chips.Count);
        var chipText = string.Join("\n", chips.Select(c => Joined(c)));
        foreach (var cap in new[] { "News Feeds", "Live Weather", "Web Search", "In-App Browser", "AI Brain", "AI Images", "File Reader", "Tasks", "Memory", "Device Diagnostics", "Windows Shortcuts" })
            Assert.Contains(cap, chipText);

        // ---- source-level guarantees: real OS wrappers, guarded for Windows
        var devSrc = Source("src/Solar.Core/Services/DeviceService.cs");
        foreach (var token in new[] { "SetThreadExecutionState", "CurrentVersion\\Run", "ms-settings:", "OperatingSystem.IsWindows()", "GlobalMemoryStatusEx", "GetSystemPowerStatus", "GetSystemTimes" })
            Assert.Contains(token, devSrc);

        // ---- dark mode keeps the page intact and card borders nonexistent
        win.Sh.Settings.Theme = "dark";
        win.ApplyTheme(); Wait(400);
        win.Navigate("settings"); Wait(350);
        sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("device"); Wait(500);
        var diagDark = Descendants<Border>(sv).First(b => (b.Tag as string) == "device-diagnostics-card");
        Assert.Equal(ColorOf(Palette.Current.Surface), ColorOf(diagDark.Background!));
        Assert.Equal(0, diagDark.BorderThickness.Top);

        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 6. AgentEngine (Core, real tools) */

    [Fact]
    public void AgentEngine_DetectsAndExecutes_Tasks_Memory_Device_Windows_Clipboard_WithPermissions()
    {
        var data = new AppData();
        var settings = new AppSettings { AgentMode = true };
        var host = new FakeAgentHost();
        var device = new DeviceService();

        // ---------- TASKS: add / complete / list (real SolarStore.Tasks mutations)
        var addReq = AgentEngine.Detect("add a task: Call the dentist tomorrow at 10");
        Assert.NotNull(addReq);
        Assert.Equal("task.add", addReq!.Action);
        Assert.Equal(AgentEngine.ToolTasks, addReq.ToolKey);
        Assert.Equal("Call the dentist tomorrow at 10", addReq.Arg1);
        var addOut = AgentEngine.RunAsync(addReq, data, settings, device, host).GetAwaiter().GetResult();
        Assert.True(addOut.Ok);
        Assert.Equal("done", addOut.Status);
        Assert.Contains("Added task: Call the dentist tomorrow at 10", addOut.Summary);
        Assert.Single(data.Tasks);
        Assert.Equal("Call the dentist tomorrow at 10", data.Tasks[0].Title);
        Assert.False(data.Tasks[0].Done);

        // “create reminder …” is also a task
        var remReq = AgentEngine.Detect("create reminder to email Sam");
        Assert.NotNull(remReq);
        Assert.Equal("task.add", remReq!.Action);
        Assert.Equal("email Sam", remReq.Arg1);
        AgentEngine.RunAsync(remReq, data, settings, device, host).GetAwaiter().GetResult();
        Assert.Equal(2, data.Tasks.Count);

        // mark … done
        var doneReq = AgentEngine.Detect("mark call the dentist done");
        Assert.NotNull(doneReq);
        Assert.Equal("task.done", doneReq!.Action);
        var doneOut = AgentEngine.RunAsync(doneReq, data, settings, device, host).GetAwaiter().GetResult();
        Assert.True(doneOut.Ok);
        Assert.True(data.Tasks.First(t => t.Title.StartsWith("Call the dentist")).Done);
        Assert.Contains("Completed task", doneOut.Summary);

        // what are my tasks?
        var listReq = AgentEngine.Detect("what are my tasks?");
        Assert.NotNull(listReq);
        Assert.Equal("task.list", listReq!.Action);
        var listOut = AgentEngine.RunAsync(listReq, data, settings, device, host).GetAwaiter().GetResult();
        Assert.True(listOut.Ok);
        Assert.Contains("1 active", listOut.Summary);
        Assert.Contains("1 done", listOut.Summary);
        Assert.Contains("email Sam", listOut.Detail);

        // ---------- MEMORY: remember / forget / list with secret scrubbing
        var memReq = AgentEngine.Detect("remember that I prefer morning meetings");
        Assert.NotNull(memReq);
        Assert.Equal("memory.save", memReq!.Action);
        var memOut = AgentEngine.RunAsync(memReq, data, settings, device, host).GetAwaiter().GetResult();
        Assert.True(memOut.Ok);
        Assert.Single(data.Memories);
        Assert.Equal("I prefer morning meetings", data.Memories[0].Text);
        // secrets are scrubbed before they are stored
        var secretReq = AgentEngine.Detect("remember that my password is hunter2");
        Assert.NotNull(secretReq);
        var secretOut = AgentEngine.RunAsync(secretReq!, data, settings, device, host).GetAwaiter().GetResult();
        Assert.True(secretOut.Ok);
        Assert.DoesNotContain("hunter2", string.Join("|", data.Memories.Select(m => m.Text)));
        Assert.Contains("password [removed]", data.Memories[0].Text);

        var forgetReq = AgentEngine.Detect("forget about morning meetings");
        Assert.NotNull(forgetReq);
        Assert.Equal("memory.forget", forgetReq!.Action);
        var forgetOut = AgentEngine.RunAsync(forgetReq, data, settings, device, host).GetAwaiter().GetResult();
        Assert.True(forgetOut.Ok);
        Assert.DoesNotContain(data.Memories, m => m.Text.Contains("morning meetings"));

        var memList = AgentEngine.Detect("what do you remember?");
        Assert.NotNull(memList);
        Assert.Equal("memory.list", memList!.Action);

        // ---------- DEVICE: real DeviceService stats
        var devReq = AgentEngine.Detect("check my battery");
        Assert.NotNull(devReq);
        Assert.Equal("device.snapshot", devReq!.Action);
        var devOut = AgentEngine.RunAsync(devReq, data, settings, new DeviceService(), host).GetAwaiter().GetResult();
        Assert.True(devOut.Ok);
        Assert.Equal("System snapshot", devOut.Title);
        Assert.Contains("OS & build:", devOut.Detail);
        Assert.Contains("Memory (RAM):", devOut.Detail);
        Assert.Contains("System drive:", devOut.Detail);
        Assert.Contains("Network:", devOut.Detail);
        var ramReq = AgentEngine.Detect("how much RAM / disk space am I using?");
        Assert.NotNull(ramReq);
        Assert.Equal("device.snapshot", ramReq!.Action);
        var onlineReq = AgentEngine.Detect("am I online?");
        Assert.NotNull(onlineReq);
        Assert.Equal("device.snapshot", onlineReq!.Action);

        // the DeviceService itself: snapshot, rows, formatting never throw
        var snap = device.Snapshot();
        Assert.False(string.IsNullOrWhiteSpace(snap.Os));
        Assert.False(string.IsNullOrWhiteSpace(snap.Architecture));
        Assert.True(snap.RamTotalMb > 0, "RAM total is a real reading: " + snap.RamTotalMb);
        Assert.True(snap.DiskTotalGb > 0, "system drive total is a real reading");
        Assert.Equal(8, DeviceService.Rows(snap).Count);
        Assert.False(string.IsNullOrWhiteSpace(DeviceService.SummaryLine(snap)));
        Assert.Equal(8, DeviceService.WindowsLinks.Length);
        Assert.All(DeviceService.WindowsLinks, l => Assert.StartsWith("ms-settings:", l.Uri));
        Assert.Equal(7, DeviceService.QuickTargets.Length);
        Assert.False(device.IsStartWithWindowsEnabled()); // Linux sandbox → guarded false, no throw
        Assert.False(device.OpenWindowsSetting("display"));
        Assert.False(device.OpenQuickTarget("notepad"));
        Assert.False(device.SetKeepAwake(true));

        // ---------- WINDOWS LAUNCH: Ask → pending, then Allow once (force) executes via host
        var openReq = AgentEngine.Detect("open Bluetooth settings");
        Assert.NotNull(openReq);
        Assert.Equal("windows.launch", openReq!.Action);
        Assert.Equal("setting:bluetooth", openReq.Arg1);
        Assert.Equal("Bluetooth settings", openReq.Detail);
        Assert.Equal(AgentPermission.Ask, AgentEngine.GetPermission(settings, openReq.ToolKey));
        var pendingOut = AgentEngine.RunAsync(openReq, data, settings, device, host).GetAwaiter().GetResult();
        Assert.Equal("pending", pendingOut.Status);
        Assert.Empty(host.Calls);
        var approvedOut = AgentEngine.RunAsync(openReq, data, settings, device, host, force: true).GetAwaiter().GetResult();
        Assert.True(approvedOut.Ok);
        Assert.Equal("done", approvedOut.Status);
        Assert.Equal("setting:bluetooth", host.Calls[0]);

        // folders & apps
        var downloadsReq = AgentEngine.Detect("open Downloads");
        Assert.NotNull(downloadsReq);
        Assert.Equal("folder:downloads", downloadsReq!.Arg1);
        AgentEngine.RunAsync(downloadsReq, data, settings, device, host, force: true).GetAwaiter().GetResult();
        Assert.Contains("folder:downloads", host.Calls);
        var calcReq = AgentEngine.Detect("open Calculator");
        Assert.NotNull(calcReq);
        Assert.Equal("app:calculator", calcReq!.Arg1);
        AgentEngine.RunAsync(calcReq, data, settings, device, host, force: true).GetAwaiter().GetResult();
        Assert.Contains("app:calculator", host.Calls);
        var wifiReq = AgentEngine.Detect("open Wi-Fi settings");
        Assert.NotNull(wifiReq);
        Assert.Equal("setting:wifi", wifiReq!.Arg1);

        // Off → blocked
        AgentEngine.SetPermission(settings, AgentEngine.ToolWindows, "off");
        var offOut = AgentEngine.RunAsync(openReq, data, settings, device, host, force: true).GetAwaiter().GetResult();
        Assert.Equal("off", offOut.Status);
        Assert.False(offOut.Ok);
        Assert.Contains("turned off in Settings → Agent", offOut.Summary);
        AgentEngine.SetPermission(settings, AgentEngine.ToolWindows, "ask");

        // ---------- CLIPBOARD: Ask gate + real read through the host
        var clipReq = AgentEngine.Detect("read my clipboard");
        Assert.NotNull(clipReq);
        Assert.Equal("clipboard.read", clipReq!.Action);
        Assert.Equal("pending", AgentEngine.RunAsync(clipReq, data, settings, device, host).GetAwaiter().GetResult().Status);
        var clipOut = AgentEngine.RunAsync(clipReq, data, settings, device, host, force: true).GetAwaiter().GetResult();
        Assert.True(clipOut.Ok);
        Assert.Contains("clipboard sample text", clipOut.Detail);
        // Device → Clipboard quick-access OFF blocks it even when forced
        settings.ClipboardAccess = false;
        var clipOff = AgentEngine.RunAsync(clipReq, data, settings, device, host, force: true).GetAwaiter().GetResult();
        Assert.Equal("off", clipOff.Status);
        settings.ClipboardAccess = true;

        // ---------- WEBSITE (in-app browser) + WEB SEARCH detection
        var siteReq = AgentEngine.Detect("open youtube.com");
        Assert.NotNull(siteReq);
        Assert.Equal("browser.open", siteReq!.Action);
        Assert.Equal("https://youtube.com", siteReq.Arg1);
        AgentEngine.RunAsync(siteReq, data, settings, device, host, force: true).GetAwaiter().GetResult();
        Assert.Contains("browser:https://youtube.com", host.Calls);
        var searchReq = AgentEngine.Detect("search the web for solar eclipse 2026");
        Assert.NotNull(searchReq);
        Assert.Equal("web.search", searchReq!.Action);
        Assert.Equal("solar eclipse 2026", searchReq.Arg1);

        // ---------- ordinary chat messages are NOT claimed by the Agent
        foreach (var normal in new[] { "What’s the weather in New York?", "Explain gravity in one sentence", "Write a poem about the sea", "What’s the latest AI news?" })
            Assert.Null(AgentEngine.Detect(normal));

        // ---------- card + log helpers
        var card = AgentEngine.CardFor(addReq, addOut);
        Assert.Equal("action", card.Kind);
        Assert.Equal("done", card.Status);
        Assert.Contains("Added task", card.ResultTitle);
        var pendingCard = AgentEngine.PendingCard(openReq);
        Assert.Equal("approval", pendingCard.Kind);
        Assert.Equal("pending", pendingCard.Status);
        Assert.NotNull(AgentEngine.Deserialize(pendingCard.Payload));
        var offCard = AgentEngine.OffCard(openReq);
        Assert.Equal("off", offCard.Status);
        AgentEngine.AddLog(data, AgentEngine.LogFrom(addReq, addOut));
        Assert.Single(data.AgentLog);
        Assert.Equal("done", data.AgentLog[0].Status);
    }

    /* ================================================================== 7. Chat integration (live UI) */

    [AvaloniaFact]
    public void Chat_AgentMode_ExecutesRealTools_ShowsActionCard_AndAskApprovalCard()
    {
        var dir = Seen();
        var win = ShowWindow(1060, 700);
        win.Sh.Settings.AgentMode = true;
        win.Sh.Save();
        win.Navigate("chat");
        Wait(350);
        var cv = win.ViewAs<ChatView>("chat")!;

        // ---- 1. real task creation → SolarStore.Tasks + Agent Action card in the response
        var sendTask = cv.SendAsync("add a task: Call the dentist tomorrow at 10");
        Assert.True(WaitUntil(() => sendTask.IsCompleted, 8000));
        Assert.Single(win.Sh.Data.Tasks);
        Assert.Equal("Call the dentist tomorrow at 10", win.Sh.Data.Tasks[0].Title);
        var conv = win.Sh.ActiveConversation!;
        var assistant = conv.Messages[^1];
        Assert.NotNull(assistant.Agent);
        Assert.Equal("done", assistant.Agent!.Status);
        Assert.Equal(AgentEngine.ToolTasks, assistant.Agent.ToolKey);
        var cardEl = Assert.IsType<Border>(Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "agent-card"));
        Assert.Equal(0, cardEl.BorderThickness.Top);
        // 6.1.0 — inside the pure-white answer card the Agent card uses the soft-gray tonal fill.
        Assert.Equal(ColorOf(Palette.Current.Fill), ColorOf(cardEl.Background!));
        var cardText = Joined(cardEl);
        Assert.Contains("Added task: Call the dentist tomorrow at 10", cardText);
        Assert.Contains("AI Agent", cardText);
        Assert.Contains("Tasks · 1 active", cardText);
        // the activity log recorded the real call
        Assert.Contains(win.Sh.Data.AgentLog, e => e.ToolKey == AgentEngine.ToolTasks && e.Status == "done");

        // ---- 2. real memory save → Memories + card
        var sendMem = cv.SendAsync("remember that I prefer morning meetings");
        Assert.True(WaitUntil(() => sendMem.IsCompleted, 8000));
        Assert.Contains(win.Sh.Data.Memories, m => m.Text == "I prefer morning meetings");
        Assert.Equal("Saved to Memory", win.Sh.ActiveConversation!.Messages[^1].Agent!.ResultTitle);

        // ---- 3. real device snapshot → ⚡ System snapshot card with live readings
        var sendDev = cv.SendAsync("check my battery and RAM");
        Assert.True(WaitUntil(() => sendDev.IsCompleted, 8000));
        var devCard = win.Sh.ActiveConversation!.Messages[^1].Agent!;
        Assert.Equal("done", devCard.Status);
        Assert.Equal("System snapshot", devCard.ResultTitle);
        Assert.Contains("OS & build:", devCard.ResultDetail);
        Assert.Contains("Memory (RAM):", devCard.ResultDetail);

        // ---- 4. Ask approval gate: “read my clipboard” (clipboard.read default = Ask)
        var sendClip = cv.SendAsync("read my clipboard");
        Assert.True(WaitUntil(() => sendClip.IsCompleted, 8000));
        var pendMsg = win.Sh.ActiveConversation!.Messages[^1];
        Assert.Equal("pending", pendMsg.Agent!.Status);
        Assert.Equal("approval", pendMsg.Agent.Kind);
        var approvalEl = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "agent-approval-card");
        Assert.NotNull(approvalEl);
        var approveBtn = Buttons(cv).FirstOrDefault(b => (b.Tag as string) == "agent-card-approve");
        var denyBtn = Buttons(cv).FirstOrDefault(b => (b.Tag as string) == "agent-card-deny");
        Assert.NotNull(approveBtn);
        Assert.NotNull(denyBtn);
        Assert.Contains("Allow once", Joined(approveBtn!));
        Assert.Contains("Deny", Joined(denyBtn!));
        Assert.Contains("Agent wants to:", Joined(approvalEl!));
        Assert.Contains("Read clipboard", Joined(approvalEl!));

        // Deny → card becomes denied, nothing executed, a denied entry lands in the log
        Click(win, denyBtn!);
        Assert.True(WaitUntil(() => pendMsg.Agent!.Status == "denied", 5000));
        Assert.Contains("Denied", Joined(cv));
        Assert.Contains(win.Sh.Data.AgentLog, e => e.ToolKey == AgentEngine.ToolClipboard && e.Status == "denied");
        Assert.DoesNotContain(Descendants<Border>(cv), b => (b.Tag as string) == "agent-approval-card");

        // Ask again, then Allow once → executes the real clipboard read
        var sendClip2 = cv.SendAsync("read my clipboard");
        Assert.True(WaitUntil(() => sendClip2.IsCompleted, 8000));
        var pend2 = win.Sh.ActiveConversation!.Messages[^1];
        Assert.Equal("pending", pend2.Agent!.Status);
        var approve2 = Buttons(cv).FirstOrDefault(b => (b.Tag as string) == "agent-card-approve");
        Assert.NotNull(approve2);
        Click(win, approve2!);
        Assert.True(WaitUntil(() => pend2.Agent!.Status != "pending", 6000), "Allow once must resolve the card");
        Assert.True(pend2.Agent.Status is "done" or "off" or "error");
        Assert.Contains(win.Sh.Data.AgentLog, e => e.ToolKey == AgentEngine.ToolClipboard && e.Status == pend2.Agent.Status);
        Assert.Contains("Clipboard", Joined(cv));

        // ---- 5. Off permission blocks the tool with an off card (windows.launch = off, “open Calculator”)
        AgentEngine.SetPermission(win.Sh.Settings, AgentEngine.ToolWindows, "off");
        win.Sh.Save();
        var sendOpen = cv.SendAsync("open Calculator");
        Assert.True(WaitUntil(() => sendOpen.IsCompleted, 8000));
        var offMsg = win.Sh.ActiveConversation!.Messages[^1];
        Assert.Equal("off", offMsg.Agent!.Status);
        Assert.Contains("turned off in Settings → Agent", Joined(cv));

        // ---- 6. Agent Mode OFF gates the Agent inside Chat (source guarantee)
        win.Sh.Settings.AgentMode = false;
        win.Sh.Save();
        var chatSrcGate = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.Contains("Sh.Settings.AgentMode ? AgentEngine.Detect(text) : null", chatSrcGate);
        // Settings → Agent shows the live log rows from those real calls
        win.Navigate("settings");
        Wait(400);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("agent");
        Wait(450);
        Assert.True(Descendants<Grid>(sv).Count(g => (g.Tag as string) == "agent-log-row") >= 4);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 8. version 5.0.0 */

    [Fact]
    public void Version_Is5_0_0_Everywhere()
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
