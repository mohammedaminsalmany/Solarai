using System.Diagnostics;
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
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Services;
using Solar.Desktop.Theme;
using Solar.Desktop.Views;
using Xunit;

namespace Solar.Tests;

/// <summary>
/// Solar 4.7.0 acceptance tests — Mohammed's polish request ([#13080]), all 8 items:
///  1. Header: no app icon, only the "Solar" name; sidebar top row = toggle button IN FRONT OF
///     the "Solar" name; the toggle MINIMIZES to a ~64 px icon rail (never 0 px) and back.
///  2. Sidebar chat rows: no inline Edit/Pin/Delete buttons — one three-dot (⋯) button that
///     opens a borderless floating options menu: Pin/Unpin · Rename · Save / Export · Delete.
///  3. Send button swaps to a Stop button (solid square icon) while AI is processing/streaming;
///     Stop cancels the CTS immediately, keeps partial text and returns to Send.
///  4. Settings options are a fixed VERTICAL left list (zero shifting, soft pill + coral bar).
///  5. Clicking a chat in the sidebar does NOT reorder or bump UpdatedAt — it stays in place.
///  6. Soft fog gradients on the sidebar chat list and directly above the Chat composer.
///  7. Borderless flat soft-gray cards & buttons — no gray outline frames, cards are gray.
///  8. All 4.6.0 wins preserved; version 4.7.0 everywhere.
/// </summary>
public class V47Tests
{
    private static string Fresh()
    {
        var dir = TestEnv.TempDir("v47");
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
    private static List<Button> Buttons(Visual root) => Descendants<Button>(root).ToList();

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
        win.MouseDown(pt!.Value, MouseButton.Left, RawInputModifiers.None);
        win.MouseUp(pt.Value, MouseButton.Left, RawInputModifiers.None);
        Wait(240);
    }

    private static Color ColorOf(IBrush b) => ((ISolidColorBrush)b).Color;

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

    /* ================================================================== 1. header + locked icon-rail sidebar (5.2.0) */

    [AvaloniaFact]
    public void Header_HasOnlySolarAndNoToggle_SidebarIsLockedToIconRailWithTooltips()
    {
        Fresh();
        var win = ShowWindow(1060, 700);

        // ---- top header (5.2.0): ONLY “Solar” on the left — the sidebar toggle button is removed.
        var top = win.TopBarContent!;
        Assert.Empty(Descendants<Image>(top));
        Assert.Equal("Solar", Joined(top).Trim());
        var headerBrand = Descendants<TextBlock>(top).FirstOrDefault(t => t.Text == "Solar");
        Assert.NotNull(headerBrand);
        Assert.Equal("header-brand", headerBrand!.Tag as string);
        Assert.DoesNotContain(Descendants<Button>(top), b => (b.Tag as string) == "k-sidebar_minimalistic_linear");
        Assert.NotNull(win.AnonymousButton);
        Assert.Equal("header-anonymous", win.AnonymousButton!.Tag as string);

        // ---- sidebar: permanently the floating 64 px icon rail — centered icons + tooltips, no text.
        var rail = win.SidebarContent!;
        Assert.Equal(MainWindow.SidebarRailWidth, win.SidebarColumnWidth);
        Assert.True(win.SidebarVisible);
        Assert.True(win.SidebarMinimized);
        Assert.DoesNotContain("Solar", Joined(rail));
        Assert.DoesNotContain(Descendants<TextBlock>(rail), t => (t.Tag as string) == "sidebar-brand");
        Assert.DoesNotContain(Descendants<StackPanel>(rail), sp => (sp.Tag as string) == "sidebar-header-row");
        Assert.DoesNotContain(Descendants<Button>(rail), b => (b.Tag as string) == "chat-row-menu");
        Assert.DoesNotContain(Descendants<TextBox>(rail), t => (t.Watermark as string) == "Search chats");

        var newChat = Descendants<Button>(rail).First(b => (b.Tag as string) == "sidebar-new-chat");
        Assert.Equal(40, newChat.Width);
        Assert.Equal(HorizontalAlignment.Center, newChat.HorizontalAlignment);
        Assert.Equal("New chat", ToolTip.GetTip(newChat) as string);
        foreach (var key in new[] { "chat", "explore", "tasks", "history", "settings" })
        {
            var row = Descendants<Border>(rail).First(b => (b.Tag as string) == "nav-" + key);
            Assert.Equal(40, row.Width);
            Assert.Equal(40, row.Height);
            Assert.Equal(HorizontalAlignment.Center, row.HorizontalAlignment);
            Assert.Empty(Descendants<TextBlock>(row));
            Assert.True(Descendants<Viewbox>(row).Count > 0, "nav icon present in the rail: " + key);
        }
        // tooltips name every rail button (Chat · Explore · Tasks · History · Settings)
        var tips = new[] { "chat", "explore", "tasks", "history", "settings" }
            .Select(k => ToolTip.GetTip(Descendants<Border>(rail).First(b => (b.Tag as string) == "nav-" + k)) as string).ToArray();
        Assert.Equal(new[] { "Chat", "Explore", "Tasks", "History", "Settings" }, tips);
        // rail is icon-only (no text labels) and stays ~64 px wide
        Assert.True(string.IsNullOrWhiteSpace(Joined(rail)), "rail should carry no text: " + Joined(rail));

        // order: New chat → Chat → Explore → Tasks → History → Settings (bottom)
        var navChat = Descendants<Border>(rail).First(b => (b.Tag as string) == "nav-chat");
        var navExplore = Descendants<Border>(rail).First(b => (b.Tag as string) == "nav-explore");
        var navHistory = Descendants<Border>(rail).First(b => (b.Tag as string) == "nav-history");
        var navSettings = Descendants<Border>(rail).First(b => (b.Tag as string) == "nav-settings");
        double YOf(Visual v) => v.TranslatePoint(new Point(0, 0), win)!.Value.Y;
        Assert.True(YOf(newChat) < YOf(navChat), "New chat sits above the nav rows");
        Assert.True(YOf(navChat) < YOf(navExplore), "Explore follows Chat in the nav list");
        Assert.True(YOf(navExplore) < YOf(navHistory), "History follows Explore");
        Assert.True(YOf(navHistory) < YOf(navSettings), "Settings sits at the bottom");

        // ---- source: no toggle in the top bar, no ToggleSidebar anywhere, no Ctrl+B.
        var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        var topBar = main.Substring(main.IndexOf("public void BuildTopBar()", StringComparison.Ordinal), main.IndexOf("private Button AnonymousHeaderBtn()", StringComparison.Ordinal) - main.IndexOf("public void BuildTopBar()", StringComparison.Ordinal));
        Assert.DoesNotContain("Ui.Mark", topBar);
        Assert.DoesNotContain("k-sidebar_minimalistic_linear", topBar);
        Assert.DoesNotContain("SidebarToggleButton", main);
        Assert.DoesNotContain("ToggleSidebar", main);
        Assert.DoesNotContain("Ctrl+B", main);
        Assert.Contains("SidebarCardRailWidth = 64", main);
        Assert.Contains("SidebarWidth = 64", main);
        var sideSrc = main.Substring(main.IndexOf("public void BuildSidebar()", StringComparison.Ordinal), main.IndexOf("public void UpdateSidebarActive()", StringComparison.Ordinal) - main.IndexOf("public void BuildSidebar()", StringComparison.Ordinal));
        Assert.DoesNotContain("sidebar-brand", sideSrc);
        Assert.DoesNotContain("sidebar-header-row", sideSrc);
        Assert.DoesNotContain("Search chats", sideSrc);
        Assert.DoesNotContain("chat-row-menu", sideSrc);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. three-dot chat menu */

    [AvaloniaFact]
    public void HistoryPage_ChatCards_HaveOneThreeDotMenu_WithPinRenameSaveExportDeleteOptions()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var now = DateTime.Now;
        win.Sh.Data.Conversations.Add(new Conversation { Id = "v47-c1", Title = "First chat", UpdatedAt = now.AddMinutes(-5), CreatedAt = now.AddMinutes(-6) });
        win.Sh.Data.Conversations.Add(new Conversation { Id = "v47-c2", Title = "Second chat", UpdatedAt = now.AddMinutes(-10), CreatedAt = now.AddMinutes(-11) });
        win.RefreshSidebarOnly();
        Wait(500);

        // 5.0.0 — the sidebar carries only the History button: zero chat rows, zero chat titles.
        var sidebar = win.SidebarContent!;
        Assert.Empty(Buttons(sidebar).Where(b => (b.Tag as string) == "chat-row-menu"));
        Assert.DoesNotContain("First chat", Joined(sidebar));
        Assert.DoesNotContain("Second chat", Joined(sidebar));

        // the dedicated History page shows one soft-gray card per saved chat, each with one ⋯ button.
        win.Navigate("history");
        Wait(500);
        var hv = win.ViewAs<HistoryView>("history")!;
        hv.RefreshList();
        Wait(400);
        var cards = Descendants<Border>(hv).Where(b => (b.Tag as string) == "history-card").ToList();
        Assert.Equal(2, cards.Count);
        var menuButtons = Buttons(hv).Where(b => (b.Tag as string) == "chat-row-menu").ToList();
        Assert.Equal(2, menuButtons.Count);
        Assert.All(menuButtons, b => Assert.True(b.Bounds.Width > 0 && b.Bounds.Height > 0));
        // no inline Pin/Rename/Delete buttons on the chat cards any more
        Assert.DoesNotContain(Buttons(hv), b => (b.Tag as string) is "i-pen" or "i-trash" or "i-bookmark");
        // the cards are borderless, soft gray and equal height
        Assert.All(cards, c => Assert.Equal(0, c.BorderThickness.Top));
        Assert.All(cards, c => Assert.Equal(HistoryView.CardHeight, c.Height));
        Assert.Single(cards.Select(c => c.Height).Distinct());
        var mainSrc = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.DoesNotContain("actions.Children.Add", mainSrc);
        Assert.Contains("chat-row-menu", mainSrc);

        // click the ⋯ button → a borderless floating menu with 4 options opens.
        var anchor = menuButtons[0];
        Click(win, anchor);
        Assert.True(win.ChatMenuOpen);
        var host = Assert.IsType<Canvas>(win.ChatMenuContent);
        var menu = Descendants<Border>(host).First(b => (b.Tag as string) == "chat-row-menu-popup");
        Assert.Equal(0, menu.BorderThickness.Top);
        Assert.Equal(0, menu.BorderThickness.Left);
        var menuText = Joined(menu);
        Assert.Contains("Pin", menuText);
        Assert.Contains("Rename", menuText);
        Assert.Contains("Save / Export", menuText);
        Assert.Contains("Delete", menuText);
        foreach (var tag in new[] { "chat-menu-pin", "chat-menu-rename", "chat-menu-save", "chat-menu-delete" })
            Assert.Contains(Descendants<Border>(menu), b => (b.Tag as string) == tag);
        // positioned right below the ⋯ button
        var menuLeft = Canvas.GetLeft(menu);
        var menuTop = Canvas.GetTop(menu);
        var anchorPt = anchor.TranslatePoint(new Point(0, 0), win)!.Value;
        Assert.True(menuTop >= anchorPt.Y - 4, $"menu top {menuTop:0} below anchor {anchorPt.Y:0}");
        Assert.True(menuLeft > 0 && menuLeft < 1000, $"menu left {menuLeft:0}");

        // Pin → pins the chat (menu label becomes Unpin next time) and closes the menu.
        var pin = Descendants<Border>(menu).First(b => (b.Tag as string) == "chat-menu-pin");
        Click(win, pin);
        Assert.False(win.ChatMenuOpen);
        Assert.True(win.Sh.Data.Conversations.First(c => c.Id == "v47-c1").Pinned);
        Wait(400);
        // pinned chat re-sorted to the top and its menu now offers Unpin
        var again = Buttons(hv).Where(b => (b.Tag as string) == "chat-row-menu").ToList().First();
        Click(win, again);
        Assert.True(win.ChatMenuOpen);
        Assert.Contains("Unpin", Joined(win.ChatMenuContent!));

        // Rename → opens the rename prompt modal.
        var rename = Descendants<Border>(win.ChatMenuContent!).First(b => (b.Tag as string) == "chat-menu-rename");
        Click(win, rename);
        Assert.False(win.ChatMenuOpen);
        Assert.True(win.ModalOpen);
        Assert.NotNull(win.ModalContent);
        Assert.Contains("Rename chat", Joined(win.ModalContent!));
        win.CloseModal();

        // Save / Export → writes the chat as Markdown and closes the menu.
        var c2Anchor = Buttons(hv).Where(b => (b.Tag as string) == "chat-row-menu").Last();
        Click(win, c2Anchor);
        var save = Descendants<Border>(win.ChatMenuContent!).First(b => (b.Tag as string) == "chat-menu-save");
        Click(win, save);
        Assert.False(win.ChatMenuOpen);
        Assert.False(string.IsNullOrEmpty(win.LastChatExportPath));
        Assert.True(File.Exists(win.LastChatExportPath), "exported chat file exists: " + win.LastChatExportPath);

        // Delete → removes the chat from the list.
        win.RefreshSidebarOnly();
        Wait(400);
        var firstAnchor = Buttons(hv).Where(b => (b.Tag as string) == "chat-row-menu").First();
        Click(win, firstAnchor);
        var del = Descendants<Border>(win.ChatMenuContent!).First(b => (b.Tag as string) == "chat-menu-delete");
        Click(win, del);
        Assert.False(win.ChatMenuOpen);
        Assert.Equal(1, win.Sh.Data.Conversations.Count);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 3. Send ↔ Stop button */

    [AvaloniaFact]
    public void SendButton_SwapsToStopWhileProcessing_AndStopCancelsStreamingKeepingPartialText()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var cv = win.ViewAs<ChatView>("chat")!;

        // idle → Send
        Assert.Equal("composer-send", cv.SendButton.Tag as string);
        Assert.Contains("Send", Joined(cv.SendButton));
        Assert.False(cv.StopButtonActive);

        // loading preview (thinking / searching / generating) → Stop with a crisp solid square icon
        cv.ShowLoadingPreview("Searching web…");
        Wait(150);
        Assert.True(cv.StopButtonActive);
        Assert.Equal("composer-stop", cv.SendButton.Tag as string);
        Assert.Contains("Stop", Joined(cv.SendButton));
        var stopIcon = Descendants<Border>(cv.SendButton).FirstOrDefault(b => (b.Tag as string) == "composer-stop-icon");
        Assert.NotNull(stopIcon);
        Assert.Equal(10, stopIcon!.Width);
        Assert.Equal(10, stopIcon.Height);
        Assert.Equal(ColorOf(Palette.Current.OnCoral), ColorOf(stopIcon.Background!));
        cv.ClearLoadingPreview();
        Wait(120);
        Assert.False(cv.StopButtonActive);
        Assert.Equal("composer-send", cv.SendButton.Tag as string);
        Assert.Contains("Send", Joined(cv.SendButton));

        // live streaming: cached weather snapshot → no network; slow token stream.
        var snap = SampleWeather();
        win.Sh.WeatherSnapshot = snap;
        win.Sh.Data.LastWeather = snap;
        win.Sh.Ai.StreamDelayMs = 60;
        try
        {
            var task = cv.SendAsync("What’s the weather in New York?");
            Wait(400);
            Assert.True(cv.IsBusy);
            Assert.True(cv.StopButtonActive, "Send must become Stop while AI is responding");
            Assert.Equal("composer-stop", cv.SendButton.Tag as string);

            // click Stop → cancels the active CancellationTokenSource immediately
            Click(win, cv.SendButton);
            Assert.True(cv.IsCancellationRequested);
            var sw = Stopwatch.StartNew();
            while (!task.IsCompleted && sw.ElapsedMilliseconds < 6000) Wait(50);
            Assert.True(task.IsCompleted, "SendAsync stops after Stop");
            Assert.False(cv.IsBusy);
            Assert.False(cv.StopButtonActive);
            Assert.Equal("composer-send", cv.SendButton.Tag as string);
            Assert.Contains("Send", Joined(cv.SendButton));

            // the partial text received so far is kept and marked cleanly stopped
            var conv = win.Sh.ActiveConversation!;
            var last = conv.Messages[^1];
            Assert.Contains("_(stopped)_", last.Content);
            var chatSrc = Source("src/Solar.Desktop/Views/ChatView.cs");
            Assert.Contains("public void StopGeneration()", chatSrc);
            Assert.Contains("_cts?.Cancel();", chatSrc);
            Assert.Contains("composer-stop", chatSrc);
            Assert.Contains("composer-stop-icon", chatSrc);
            Assert.Contains("ApplySendState(true)", chatSrc);
            Assert.Contains("ApplySendState(false)", chatSrc);
        }
        finally { win.Sh.Ai.StreamDelayMs = 0; }
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 4. vertical settings options */

    [AvaloniaFact]
    public void Settings_OptionsAreAFixedVerticalLeftList_LockedInPlace()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        win.Navigate("settings");
        Wait(400);
        var sv = win.ViewAs<SettingsView>("settings")!;
        Assert.True(sv.OptionsAreVertical);
        var bar = sv.OptionsBar;
        var tabs = Descendants<Border>(bar).Where(b => (b.Tag as string ?? "").StartsWith("settings-tab-") && (b.Tag as string) != "settings-tab-indicator").ToList();
        Assert.Equal(SettingsView.Pages.Length, tabs.Count);
        Assert.Equal(11, tabs.Count); // 5.3.0 — Browser added (Agent + Device in 5.0.0)
        // stacked vertically to the left of the page
        var barPt = bar.TranslatePoint(new Point(0, 0), win)!.Value;
        var pagePt = sv.PageHost.TranslatePoint(new Point(0, 0), win)!.Value;
        Assert.True(barPt.X < pagePt.X, "vertical options list sits on the left");
        var ys = tabs.Select(t => (t.TranslatePoint(new Point(0, 0), win) ?? new Point(0, 0)).Y).ToList();
        for (int i = 1; i < ys.Count; i++) Assert.True(ys[i] > ys[i - 1] + 10);
        // switching categories never moves the list; the shared sliding pill glides to the active row
        var positions = new List<double>();
        foreach (var key in new[] { "appearance", "voice", "history", "memory", "connectors", "privacy", "data", "about" })
        {
            sv.OpenPage(key);
            Wait(330);
            var p = bar.TranslatePoint(new Point(0, 0), win)!.Value;
            positions.Add(Math.Round(p.X, 1) * 1000 + Math.Round(p.Y, 1));
            var indicator = Assert.IsType<Border>(sv.TabIndicator);
            Assert.Same(Palette.Current.Coral, indicator.Background);
            Assert.Equal(3, indicator.Width);
            var row = Descendants<Border>(bar).First(b => (b.Tag as string) == "settings-tab-" + key);
            Assert.Equal(0, row.BorderThickness.Top);
            // 5.0.0 — the sliding pill (soft coral) rests on this row.
            var rowY = row.TranslatePoint(new Point(0, 0), bar)!.Value.Y;
            Assert.True(Math.Abs(sv.SlidingPillY - rowY) <= 1.5, $"sliding pill for {key}: {sv.SlidingPillY:0.0} vs row {rowY:0.0}");
            Assert.Equal(Colors.Transparent, ((ISolidColorBrush)row.Background!).Color);
        }
        Assert.Single(positions.Distinct());
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 5. clicked chat stays in place */

    [AvaloniaFact]
    public void ClickingAChatInHistory_KeepsItInPlace_NoReorder_NoUpdatedAtBump()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var now = DateTime.Now;
        var a = new Conversation { Id = "v47-a", Title = "Alpha chat", UpdatedAt = now.AddMinutes(-30), CreatedAt = now.AddMinutes(-40) };
        var b = new Conversation { Id = "v47-b", Title = "Bravo chat", UpdatedAt = now.AddMinutes(-10), CreatedAt = now.AddMinutes(-20) };
        var c = new Conversation { Id = "v47-c", Title = "Charlie chat", UpdatedAt = now.AddMinutes(-20), CreatedAt = now.AddMinutes(-25) };
        a.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "hello a", At = now.AddMinutes(-30) });
        b.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "hello b", At = now.AddMinutes(-10) });
        c.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "hello c", At = now.AddMinutes(-20) });
        win.Sh.Data.Conversations.Add(a);
        win.Sh.Data.Conversations.Add(b);
        win.Sh.Data.Conversations.Add(c);
        win.Navigate("history");
        Wait(500);
        var hv = win.ViewAs<HistoryView>("history")!;
        hv.RefreshList();
        Wait(400);

        List<string> HistoryOrder()
        {
            var titles = new[] { "Alpha chat", "Bravo chat", "Charlie chat" };
            return Descendants<TextBlock>(hv).Where(t => titles.Contains(t.Text))
                .OrderBy(t => (t.TranslatePoint(new Point(0, 0), win) ?? new Point(0, 0)).Y)
                .Select(t => t.Text!).ToList();
        }

        // initial order: pinned first, then newest UpdatedAt first → Bravo, Charlie, Alpha (stable)
        var before = HistoryOrder();
        Assert.Equal(new[] { "Bravo chat", "Charlie chat", "Alpha chat" }, before.ToArray());
        Assert.Equal(new[] { "v47-b", "v47-c", "v47-a" }, hv.VisibleChatIds.ToArray());
        var bUpdated = b.UpdatedAt;
        var aUpdated = a.UpdatedAt;
        var cUpdated = c.UpdatedAt;

        // open the LAST chat (Alpha) → it stays last; its UpdatedAt is NOT bumped.
        win.OpenConversation("v47-a");
        Wait(450);
        Assert.Equal(new[] { "v47-b", "v47-c", "v47-a" }, hv.VisibleChatIds.ToArray());
        Assert.Equal(aUpdated, a.UpdatedAt);
        Assert.Equal("v47-a", win.Sh.Data.ActiveChatId);

        // back on History: same order, and Alpha is highlighted (soft active surface)
        win.Navigate("history");
        Wait(450);
        hv.RefreshList();
        Wait(200);
        Assert.Equal(before, HistoryOrder().ToArray());
        var p = Palette.Current;
        Border CardOf(string title) => Descendants<Border>(hv).Where(b => (b.Tag as string) == "history-card").First(card => Texts(card).Any(t => t.Text == title));
        Assert.Equal(ColorOf(p.Fill2), ColorOf(CardOf("Alpha chat").Background!));
        Assert.Equal(ColorOf(p.Surface), ColorOf(CardOf("Bravo chat").Background!));

        // clicking a card with the mouse opens it in Chat — still keeping its place and UpdatedAt
        var charlieCard = CardOf("Charlie chat");
        Click(win, charlieCard);
        Wait(450);
        Assert.Equal("chat", win.Sh.Workspace);
        Assert.Equal("v47-c", win.Sh.Data.ActiveChatId);
        Assert.Equal(cUpdated, c.UpdatedAt);
        Assert.Equal(bUpdated, b.UpdatedAt);
        Assert.Equal(new[] { "v47-b", "v47-c", "v47-a" }, hv.VisibleChatIds.ToArray());

        // source: OpenConversation never bumps UpdatedAt or rebuilds the list on click.
        var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        var open = main.Substring(main.IndexOf("public void OpenConversation(", StringComparison.Ordinal), main.IndexOf("/* ------------------------------------------------------------------ navigation */", StringComparison.Ordinal) - main.IndexOf("public void OpenConversation(", StringComparison.Ordinal));
        Assert.DoesNotContain("UpdatedAt = DateTime.Now", open);
        Assert.DoesNotContain("RebuildHistoryList()", open);
        Assert.Contains("RefreshHistoryPage()", open);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 6. fog gradients */

    [AvaloniaFact]
    public void FogGradients_OnTheHistoryList_AndAboveTheComposer_InBothThemes()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var now = DateTime.Now;
        for (int i = 0; i < 6; i++)
            win.Sh.Data.Conversations.Add(new Conversation { Id = "v47-fog-" + i, Title = "Saved chat " + i, UpdatedAt = now.AddMinutes(-i * 5), CreatedAt = now.AddMinutes(-i * 5 - 1) });
        win.Navigate("history");
        Wait(500);
        var hv = win.ViewAs<HistoryView>("history")!;
        hv.RefreshList();
        Wait(250);

        // ---- Light: History list fog (top/bottom edges of the scrolling chat list — the sidebar list is gone)
        var sidebar = win.SidebarContent!;
        Assert.DoesNotContain(Descendants<Border>(sidebar), b => (b.Tag as string) == "sidebar-fog-top" || (b.Tag as string) == "sidebar-fog-bottom");
        var fogTop = hv.FogTop;
        var fogBottom = hv.FogBottom;
        Assert.Equal("history-fog-top", fogTop.Tag as string);
        Assert.Equal("history-fog-bottom", fogBottom.Tag as string);
        Assert.False(fogTop.IsHitTestVisible);
        Assert.False(fogBottom.IsHitTestVisible);
        var topBrush = Assert.IsType<LinearGradientBrush>(fogTop.Background);
        Assert.Equal(0, topBrush.GradientStops[0].Color.A);
        Assert.Equal(255, topBrush.GradientStops[^1].Color.A);
        Assert.Equal(ColorOf(Palette.Current.Bg), Color.FromArgb(255, topBrush.GradientStops[^1].Color.R, topBrush.GradientStops[^1].Color.G, topBrush.GradientStops[^1].Color.B));
        var botBrush = Assert.IsType<LinearGradientBrush>(fogBottom.Background);
        Assert.Equal(255, botBrush.GradientStops[0].Color.A);
        Assert.Equal(0, botBrush.GradientStops[^1].Color.A);
        // fog sits over the chat scroll area (not in the header)
        var scroll = hv.ListScroll;
        var fogPt = fogTop.TranslatePoint(new Point(0, 0), hv)!.Value;
        var scrollPt = scroll.TranslatePoint(new Point(0, 0), hv)!.Value;
        Assert.True(fogPt.Y >= scrollPt.Y - 2 && fogPt.Y <= scrollPt.Y + 20, $"fog top {fogPt.Y:0} vs scroll {scrollPt.Y:0}");
        Assert.True(fogPt.Y < 300, "fog is over the list, under the History header");

        // ---- Light: composer fog directly above the text submission field
        var cv = win.ViewAs<ChatView>("chat")!;
        var fog = Assert.IsType<Border>(cv.ComposerFog);
        Assert.Equal("composer-fog", fog.Tag as string);
        Assert.False(fog.IsHitTestVisible);
        var cBrush = Assert.IsType<LinearGradientBrush>(fog.Background);
        Assert.Equal(0, cBrush.GradientStops[0].Color.A);
        Assert.Equal(0xE6, cBrush.GradientStops[^1].Color.A);
        // 6.1.0 — the fog above the Chat composer matches the pure-white Chat canvas (#FFFFFF).
        Assert.Equal(Color.Parse("#FFFFFF"), Color.FromArgb(255, cBrush.GradientStops[^1].Color.R, cBrush.GradientStops[^1].Color.G, cBrush.GradientStops[^1].Color.B));
        win.Navigate("chat");
        Wait(350);
        var fogTopPt = fog.TranslatePoint(new Point(0, 0), win)!.Value;
        var shellPt = cv.ComposerShell.TranslatePoint(new Point(0, 0), win)!.Value;
        Assert.True(fogTopPt.Y < shellPt.Y && shellPt.Y - fogTopPt.Y < 80, $"composer fog should sit directly above the composer: {fogTopPt.Y:0} vs {shellPt.Y:0}");

        // ---- Dark: the same fogs use the dark palette (#E60C0C0E) — theme switch sits on Chat
        win.Sh.Settings.Theme = "dark";
        win.ApplyTheme();
        Wait(450);
        var cvDark = win.ViewAs<ChatView>("chat")!;
        var fogDark = Assert.IsType<Border>(cvDark.ComposerFog);
        var dBrush = Assert.IsType<LinearGradientBrush>(fogDark.Background);
        Assert.Equal(0xE6, dBrush.GradientStops[^1].Color.A);
        // 6.1.0 — dark Chat canvas is #0B0B0D, so the composer fog matches it.
        Assert.Equal(Color.Parse("#0B0B0D"), Color.FromArgb(255, dBrush.GradientStops[^1].Color.R, dBrush.GradientStops[^1].Color.G, dBrush.GradientStops[^1].Color.B));
        win.Navigate("history");
        Wait(450);
        var hvDark = win.ViewAs<HistoryView>("history")!;
        hvDark.RefreshList();
        Wait(200);
        Assert.Equal("history-fog-top", hvDark.FogTop.Tag as string);
        Assert.Equal("history-fog-bottom", hvDark.FogBottom.Tag as string);
        var dTop = Assert.IsType<LinearGradientBrush>(hvDark.FogTop.Background);
        Assert.Equal(Color.Parse("#0C0C0E"), Color.FromArgb(255, dTop.GradientStops[^1].Color.R, dTop.GradientStops[^1].Color.G, dTop.GradientStops[^1].Color.B));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 7. borderless soft-gray cards & buttons */

    [AvaloniaFact]
    public void CardsAndButtons_AreBorderlessFlatSoftGray_WithZeroOutlineFrames()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var p = Palette.Current;

        // palette: soft-gray card surface (light #F3F3F5, dark #1A1A1E)
        Assert.Equal(Color.Parse("#F3F3F5"), p.SurfaceC);
        Assert.Equal(Color.Parse("#F3F3F5"), ColorOf(p.Card));
        var dark = Palette.Create(true);
        Assert.Equal(Color.Parse("#1A1A1E"), dark.SurfaceC);
        Assert.Equal(Color.Parse("#1A1A1E"), ColorOf(dark.Card));

        // Chat response card: zero outline, gray fill, rounded corners
        var conv = new Conversation { Id = "v47-card", Title = "Card check" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Hello", At = DateTime.Now.AddMinutes(-1) });
        conv.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "A clean borderless soft-gray answer card.", At = DateTime.Now });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("v47-card");
        Wait(450);
        var cv = win.ViewAs<ChatView>("chat")!;
        // 6.1.0 — the Chat answer card is borderless soft gray (#F4F5F7 Light / #1B1B1F Dark) on the
        // pure-white Chat canvas, still with rounded corners.
        var card = Descendants<Border>(cv).First(b => (b.Tag as string) == "response-card");
        Assert.Equal(0, card.BorderThickness.Top);
        Assert.Equal(0, card.BorderThickness.Left);
        Assert.Equal(ColorOf(p.ChatCard), ColorOf(card.Background!));
        Assert.Equal(Color.Parse("#F4F5F7"), ColorOf(p.ChatCard));
        Assert.True(card.CornerRadius.TopLeft >= 20);
        // composer at rest: no gray outline either (transparent hairline; coral only on focus)
        Assert.Equal(0, ((ISolidColorBrush)cv.ComposerShell.BorderBrush!).Color.A);
        Assert.Equal(0, ((ISolidColorBrush)Palette.Current.Transparent).Color.A);

        // Settings section card: zero outline, gray fill
        win.Navigate("settings");
        Wait(400);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("appearance");
        Wait(350);
        var pageBorder = Descendants<ScrollViewer>(sv.PageHost).First().Content as Border;
        var sectionCard = Assert.IsType<Border>(((StackPanel)pageBorder!.Child!).Children[0]);
        Assert.Equal(0, sectionCard.BorderThickness.Top);
        Assert.Equal(ColorOf(p.Surface), ColorOf(sectionCard.Background!));

        // History card (the Ideas section was removed in 5.0.0): zero outline, gray fill
        win.Navigate("history");
        Wait(400);
        var hv = win.ViewAs<HistoryView>("history")!;
        win.Sh.Data.ActiveChatId = null; // no active highlight → plain surface fill
        hv.RefreshList();
        Wait(200);
        var hCard = Descendants<Border>(hv).First(b => (b.Tag as string) == "history-card");
        Assert.Equal(0, hCard.BorderThickness.Top);
        Assert.Equal(ColorOf(p.Surface), ColorOf(hCard.Background!));

        // standard buttons: zero border

        // modal cards: borderless
        win.PromptModal("Test modal", "x", _ => { });
        Wait(120);
        var modalCard = Descendants<Border>(win.ModalContent!).First(b => b.CornerRadius.TopLeft >= 30);
        Assert.Equal(0, modalCard.BorderThickness.Top);
        win.CloseModal();
        // standard buttons: zero border (every app button is created flat via Ui.Btn)
        Assert.Contains("BorderThickness = new Thickness(0)", Source("src/Solar.Desktop/Theme/Ui.cs"));
        Assert.DoesNotContain("BorderThickness = new Thickness(1)", Source("src/Solar.Desktop/Theme/Ui.cs"));

        // source: no 1 px p.Line frames around cards/buttons remain in the views
        foreach (var f in new[] { "ChatView.cs", "SettingsView.cs", "ExploreView.cs", "TasksView.cs", "HistoryPanel.cs", "SettingsPanels.cs", "BrowserView.cs" })
        {
            var src = Source("src/Solar.Desktop/Views/" + f);
            Assert.DoesNotContain("BorderBrush = p.Line, BorderThickness = new Thickness(1)", src, StringComparison.Ordinal);
        }
        Assert.Contains("BorderThickness = new Thickness(0)", Source("src/Solar.Desktop/Theme/Ui.cs"));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 8. preserved 4.6.0 wins + version */

    [AvaloniaFact]
    public void Preserved460Wins_AndVersion4_7_0Everywhere()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        // 90% locked scale
        Assert.Equal(0.90, win.CurrentUiScale, 3);
        Assert.Equal(0.90, AppInfo.UiScale, 3);
        // one sidebar instance, anonymous button beside minimize, Win11 glyphs intact
        Assert.Equal(1, win.SidebarElementCount);
        Assert.NotNull(win.AnonymousButton);
        Assert.NotNull(win.MinimizeButton);
        Assert.NotNull(win.MaximizeButton);
        Assert.NotNull(win.CloseButton);
        var anonCluster = Assert.IsType<StackPanel>(win.AnonymousButton!.Parent);
        Assert.Equal(anonCluster.Children.IndexOf(win.AnonymousButton) + 1, anonCluster.Children.IndexOf(win.MinimizeButton!));
        // keyboard shortcuts still work in the tunnel phase (Ctrl+K palette opens, Esc closes)
        Assert.True(win.TriggerShortcut(Key.K, KeyModifiers.Control));
        Assert.True(win.ModalOpen);
        Assert.True(win.TriggerShortcut(Key.Escape));
        Assert.False(win.ModalOpen);
        // skeleton still wired
        var cv = win.ViewAs<ChatView>("chat")!;
        cv.ShowLoadingPreview("Creating image…", "draw an image of a quiet morning", kind: "image");
        Wait(200);
        Assert.Contains(Descendants<Border>(cv), b => (b.Tag as string) == "image-skeleton");
        cv.ClearLoadingPreview();

        // version 4.7.0 everywhere
        Assert.Equal("6.1.0", AppInfo.Version);
        Assert.Equal("6.1.0.0", AppInfo.VersionQuad);
        Assert.Equal("Solar-Setup-6.1.0.exe", AppInfo.SetupName);
        Assert.Equal("Solar-Setup-6.1.0", Source("src/Solar.Setup/Solar.Setup.csproj").Split("<AssemblyName>")[1].Split("</AssemblyName>")[0]);
        Assert.Contains("<Version>6.1.0</Version>", Source("src/Solar.Desktop/Solar.Desktop.csproj"));
        Assert.Contains("<Version>6.1.0</Version>", Source("src/Solar.Core/Solar.Core.csproj"));
        Assert.Contains("avares://Solar-Setup-6.1.0/", Source("src/Solar.Setup/Views/SetupWindow.axaml"));
        Assert.Contains("6.1.0", Source("NOTES.md"));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }
}
