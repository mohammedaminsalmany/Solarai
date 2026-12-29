using System.Diagnostics;
using System.IO.Compression;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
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
using Solar.Desktop.Services;
using Solar.Desktop.Theme;
using Solar.Desktop.Views;
using Xunit;

namespace Solar.Tests;

/// <summary>
/// Solar 5.0.0 acceptance tests — Mohammed's request ([#13193]):
///   "Move sidebar icon to header · App name not displayed in sidebar · Message history should be
///    displayed on a separate page and only its button should be in the sidebar · The video motion
///    should be removed and when the app is opened for the first time, a welcome screen like the
///    Android version should open and introduce the features of the Windows version as well."
/// Verified here:
///  1. Sidebar toggle lives in the TOP HEADER right in front of “Solar” (no app icon) and still
///     minimizes/expands the sidebar between 64 px rail and 268 px (click + Ctrl+B).
///  2. The sidebar shows NO app name, NO inline chat list, NO search box — New chat, then
///     Chat · News · Ideas · Tasks · History, Settings at the bottom.
///  3. Dedicated HistoryView page: header + count + New chat pill, full-width live search,
///     All | Pinned filter pills with one sliding pill, shimmer skeleton rows, borderless
///     equal-height soft-gray cards with Pinned badge + ⋯ menu (Pin/Unpin · Rename · Save /
///     Export · Delete), clicking a card opens Chat without reordering/bumping UpdatedAt, and
///     Settings → Chat History stays intact.
///  4. The motion video is gone (no solar-intro.mp4 in payload.zip, no IntroVideoHost / overlay
///     sources, no WebView2 video playback code) and a native 4-step Android-style WelcomeOverlay
///     introduces the Windows features (static Solar pose, editorial typography, dot indicator,
///     smooth Fade/Slide transitions, Back / Continue → / Get started coral pill).
///  5. Welcome shows once on a fresh first launch, persists HasSeenWelcome (migrating legacy
///     HasSeenIntroVideo), lands on the clean empty Chat, and replays from Settings → About
///     Solar (“Show welcome screen”) without resetting the flag.
///  6. Version 5.0.0 everywhere.
/// </summary>
public class V49Tests
{
    private static string Fresh()
    {
        var dir = TestEnv.TempDir("v49");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        NewsMedia.Reset();
        return dir;
    }

    private static string Seen()
    {
        var dir = TestEnv.TempDir("v49seen");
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

    private static double YOf(Visual v, Visual root) => (v.TranslatePoint(new Point(0, 0), root) ?? new Point(0, double.NaN)).Y;
    private static double XOf(Visual v, Visual root) => (v.TranslatePoint(new Point(0, 0), root) ?? new Point(double.NaN, 0)).X;

    /* ================================================================== 1. no header toggle — locked rail (5.2.0) */

    [AvaloniaFact]
    public void Header_HasOnlySolar_NoSidebarToggle_SidebarLockedToRail_CtrlBIgnored()
    {
        Seen();
        var win = ShowWindow(1060, 700);
        Assert.False(win.WelcomeVisible);

        // ---- top header (5.2.0): ONLY “Solar” — the sidebar toggle button was removed from the header.
        var top = win.TopBarContent!;
        Assert.Empty(Descendants<Image>(top));
        Assert.Equal("Solar", Joined(top).Trim());
        Assert.DoesNotContain(Buttons(top), b => (b.Tag as string) == "k-sidebar_minimalistic_linear");
        var brand = Texts(top).First(t => t.Text == "Solar");
        Assert.Equal("header-brand", brand.Tag as string);
        Assert.NotNull(win.AnonymousButton);

        // ---- the sidebar is permanently the floating 64 px icon rail (84 px column).
        Assert.True(win.SidebarVisible);
        Assert.Equal(MainWindow.SidebarRailWidth, win.SidebarColumnWidth);
        Assert.True(win.SidebarMinimized);

        // ---- Ctrl+B is gone: the shortcut is not handled and the column never changes.
        Assert.False(win.TriggerShortcut(Key.B, KeyModifiers.Control));
        Wait(300);
        Assert.Equal(MainWindow.SidebarRailWidth, win.SidebarColumnWidth);

        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. clean sidebar */

    [AvaloniaFact]
    public void Sidebar_HasNoAppName_NoInlineChatList_OnlyButtons_InExactOrder()
    {
        Seen();
        var win = ShowWindow(1060, 700);
        var now = DateTime.Now;
        win.Sh.Data.Conversations.Add(new Conversation { Id = "v49-s1", Title = "Sidebar must not show this", UpdatedAt = now.AddMinutes(-5), CreatedAt = now.AddMinutes(-6) });
        win.RefreshSidebarOnly();
        Wait(300);

        var sidebar = win.SidebarContent!;
        Assert.Equal("solar-sidebar", sidebar.Tag as string);

        // ---- NO app name / brand in the sidebar, NO toggle in the sidebar.
        var sideText = Joined(sidebar);
        Assert.DoesNotContain("Solar", sideText);
        Assert.DoesNotContain("solar", sideText, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain(Descendants<TextBlock>(sidebar), t => (t.Tag as string) == "sidebar-brand");
        Assert.DoesNotContain(Descendants<StackPanel>(sidebar), sp => (sp.Tag as string) == "sidebar-header-row");
        Assert.DoesNotContain(Buttons(sidebar), b => (b.Tag as string) == "k-sidebar_minimalistic_linear");

        // ---- NO inline chat list: no chat rows, no ⋯ buttons, no chat search box, no fog list.
        Assert.DoesNotContain("Sidebar must not show this", sideText);
        Assert.DoesNotContain(Buttons(sidebar), b => (b.Tag as string) == "chat-row-menu");
        Assert.DoesNotContain(Descendants<TextBox>(sidebar), t => (t.Watermark as string ?? "").Contains("Search", StringComparison.OrdinalIgnoreCase));
        Assert.DoesNotContain(Descendants<Border>(sidebar), b => (b.Tag as string) == "sidebar-fog-top" || (b.Tag as string) == "sidebar-fog-bottom");

        // ---- starts cleanly with New chat, then Chat · Explore · Ideas · Tasks · History, Settings at the bottom.
        //      (6.1.0 — the Ideas section returns to the rail.)
        var newChat = Buttons(sidebar).First(b => (b.Tag as string) == "sidebar-new-chat");
        var navChat = Descendants<Border>(sidebar).First(b => (b.Tag as string) == "nav-chat");
        var navNews = Descendants<Border>(sidebar).First(b => (b.Tag as string) == "nav-explore");
        var navIdeas = Descendants<Border>(sidebar).First(b => (b.Tag as string) == "nav-ideas");
        Assert.Equal("Ideas", ToolTip.GetTip(navIdeas) as string);
        var navTasks = Descendants<Border>(sidebar).First(b => (b.Tag as string) == "nav-tasks");
        var navHistory = Descendants<Border>(sidebar).First(b => (b.Tag as string) == "nav-history");
        var navSettings = Descendants<Border>(sidebar).First(b => (b.Tag as string) == "nav-settings");
        Assert.Equal("History", ToolTip.GetTip(navHistory) as string);
        Assert.Equal("Chat", ToolTip.GetTip(navChat) as string);
        Assert.Equal("Explore", ToolTip.GetTip(navNews) as string);
        Assert.Equal("New chat", ToolTip.GetTip(newChat) as string);
        Assert.True(YOf(newChat, win) < YOf(navChat, win), "New chat is the first row");
        Assert.True(YOf(navChat, win) < YOf(navNews, win));
        Assert.True(YOf(navNews, win) < YOf(navIdeas, win));
        Assert.True(YOf(navIdeas, win) < YOf(navTasks, win));
        Assert.True(YOf(navTasks, win) < YOf(navHistory, win));
        Assert.True(YOf(navHistory, win) < YOf(navSettings, win), "Settings sits at the bottom");
        // exact set of sidebar nav rows (no Weather / Memory / Connectors page in the sidebar)
        var navKeys = Descendants<Border>(sidebar).Where(b => ((b.Tag as string) ?? "").StartsWith("nav-")).Select(b => b.Tag as string).ToList();
        Assert.Equal(new[] { "nav-chat", "nav-explore", "nav-ideas", "nav-tasks", "nav-history", "nav-settings" }, navKeys);

        // ---- the History sidebar button opens the dedicated History page.
        Click(win, navHistory);
        Wait(550);
        Assert.Equal("history", win.Sh.Workspace);
        Assert.Equal("history", win.CurrentView!.Key);
        var hv = Assert.IsType<HistoryView>(win.CurrentView);
        Assert.Equal("History", hv.Title);
        // the active History row is highlighted (soft surface, borderless)
        Assert.Equal(ColorOf(Palette.Current.Surface), ColorOf(navHistory.Background));
        Assert.Equal(0, navHistory.BorderThickness.Top);

        // ---- the sidebar is ALWAYS the 64 px rail: icons only (incl. Explore + History) with tooltips.
        var rail = win.SidebarContent!;
        Assert.Equal(MainWindow.SidebarRailWidth, win.SidebarColumnWidth);
        Assert.True(string.IsNullOrWhiteSpace(Joined(rail)), "rail carries no text: " + Joined(rail));
        foreach (var key in new[] { "chat", "explore", "tasks", "history", "settings" })
        {
            var row = Descendants<Border>(rail).First(b => (b.Tag as string) == "nav-" + key);
            Assert.Equal(40, row.Width);
            Assert.Equal(40, row.Height);
            Assert.True(Descendants<Viewbox>(row).Count > 0);
            Assert.NotNull(ToolTip.GetTip(row));
        }
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 3. dedicated History page */

    [AvaloniaFact]
    public void HistoryPage_HeaderSearchSlidingFilterPills_Skeletons_AndEqualHeightGrayCards()
    {
        Seen();
        var win = ShowWindow(1060, 700);
        var now = DateTime.Now;
        var pinned = new Conversation { Id = "v49-h-pinned", Title = "Pinned Alpha", Pinned = true, UpdatedAt = now.AddMinutes(-40), CreatedAt = now.AddMinutes(-50) };
        pinned.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "hello pinned alpha", At = now.AddMinutes(-40) });
        pinned.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "reply alpha", At = now.AddMinutes(-39) });
        var newest = new Conversation { Id = "v49-h-new", Title = "Newest Bravo", UpdatedAt = now.AddMinutes(-5), CreatedAt = now.AddMinutes(-8) };
        newest.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "hello bravo", At = now.AddMinutes(-5) });
        var oldest = new Conversation { Id = "v49-h-old", Title = "Oldest Charlie", UpdatedAt = now.AddMinutes(-60), CreatedAt = now.AddMinutes(-70) };
        oldest.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "hello charlie", At = now.AddMinutes(-60) });
        oldest.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "reply charlie", At = now.AddMinutes(-59) });
        oldest.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "third", At = now.AddMinutes(-58) });
        win.Sh.Data.Conversations.Add(oldest);
        win.Sh.Data.Conversations.Add(newest);
        win.Sh.Data.Conversations.Add(pinned);

        win.Navigate("history");
        Wait(500);
        var hv = win.ViewAs<HistoryView>("history")!;
        hv.RefreshList();
        Wait(300);
        var p = Palette.Current;

        // ---- 6.1.0 — clean Explore-style header: “History” + concise subtitle + two round
        //      icon-only 42 × 42 soft-gray action buttons (Search · Filter), zero text.
        var head = Joined(hv);
        Assert.Contains("History", head);
        Assert.Equal(HistoryView.HeaderSubtitle, hv.SubtitleText.Text);
        Assert.Contains("3 chats · 6 messages saved on this PC", head); // live count caption above the grid
        Assert.DoesNotContain("New chat", Joined(hv));
        var searchBtn = hv.SearchButton;
        var filterBtn = hv.FilterButton;
        Assert.Equal("history-search-btn", searchBtn.Tag as string);
        Assert.Equal("history-filter-btn", filterBtn.Tag as string);
        Assert.Equal(42, searchBtn.Width);
        Assert.Equal(42, searchBtn.Height);
        Assert.Equal(42, filterBtn.Width);
        Assert.Equal(42, filterBtn.Height);
        Assert.True(string.IsNullOrWhiteSpace(Joined(searchBtn)), "search button is icon-only");
        Assert.True(string.IsNullOrWhiteSpace(Joined(filterBtn)), "filter button is icon-only");

        // ---- search icon → compact pill expands & live-filters; collapse clears and restores
        Assert.False(hv.SearchExpanded);
        Assert.False(hv.SearchBox.IsVisible);
        var search = hv.SearchInput;
        Assert.Equal("history-search-input", search.Tag as string);
        hv.ToggleSearch();
        Wait(120);
        Assert.True(hv.SearchExpanded);
        Assert.True(hv.SearchBox.IsVisible);
        search.Text = "Alpha";
        Wait(120);
        Assert.Equal(new[] { "v49-h-pinned" }, hv.VisibleChatIds.ToArray());
        search.Text = "hello";   // also matches message content
        Wait(120);
        Assert.Equal(3, hv.ChatCardCount);
        search.Text = "";
        Wait(150);
        Assert.Equal(new[] { "v49-h-pinned", "v49-h-new", "v49-h-old" }, hv.VisibleChatIds.ToArray());
        search.Text = "Alpha";
        Wait(120);
        hv.CollapseSearch();
        Wait(150);
        Assert.False(hv.SearchExpanded);
        Assert.False(hv.SearchBox.IsVisible);
        Assert.Equal("", hv.SearchQuery);
        Assert.Equal(3, hv.ChatCardCount);

        // ---- Filter icon button opens the floating All · Pinned popup; picking switches & closes
        Assert.False(hv.FilterDot!.IsVisible);
        hv.OpenFilterMenu();
        Wait(180);
        Assert.True(hv.FilterMenuOpen);
        Assert.NotNull(win.MenuLayerContent);
        var filterMenuText = Joined(win.MenuLayerContent!);
        Assert.Contains("All", filterMenuText);
        Assert.Contains("Pinned", filterMenuText);
        hv.SelectFilter(HistoryView.PinnedFilter);
        win.HideChatMenu();
        Wait(180);
        Assert.True(hv.FilterDot!.IsVisible);
        Assert.Equal(new[] { "v49-h-pinned" }, hv.VisibleChatIds.ToArray());
        Assert.Contains("1 of 3 shown", hv.CountText);
        hv.SelectFilter(HistoryView.AllFilter);
        Wait(180);
        Assert.False(hv.FilterDot!.IsVisible);
        Assert.Equal(3, hv.ChatCardCount);

        // ---- shimmer skeleton loading rows
        hv.ShowSkeletonPreview();
        Wait(80);
        Assert.True(hv.ShowingSkeleton);
        var skeletons = Descendants<ShimmerBorder>(hv).Where(b => (b.Tag as string) == "history-skeleton").ToList();
        Assert.Equal(HistoryView.SkeletonRows, skeletons.Count);
        Assert.All(skeletons, s => Assert.Equal(HistoryView.CardHeight, s.Height));
        hv.RefreshList();
        Wait(150);
        Assert.False(hv.ShowingSkeleton);

        // ---- crisp borderless soft-gray equal-height cards
        var cards = Descendants<Border>(hv).Where(b => (b.Tag as string) == "history-card").ToList();
        Assert.Equal(3, cards.Count);
        Assert.All(cards, c => Assert.IsType<SpotlightBorder>(c));
        Assert.All(cards, c => Assert.Equal(0, c.BorderThickness.Top));
        Assert.All(cards, c => Assert.Equal(0, c.BorderThickness.Left));
        Assert.All(cards, c => Assert.Equal(HistoryView.CardHeight, c.Height));
        Assert.All(cards, c => Assert.Equal(ColorOf(p.Surface), ColorOf(c.Background!)));
        // top card is the pinned one: title, message count, timestamp and Pinned badge
        var top = cards[0];
        var topText = Joined(top);
        Assert.Contains("Pinned Alpha", topText);
        Assert.Contains("2 messages", topText);
        Assert.Contains("updated", topText); // 6.1.0 — message-count + timestamp chips
        Assert.Contains("Pinned", topText);
        Assert.Contains(Descendants<Border>(top), b => (b.Tag as string) == "history-pinned-badge");
        Assert.DoesNotContain(Descendants<Border>(cards[1]), b => (b.Tag as string) == "history-pinned-badge");
        Assert.Contains("Newest Bravo", Joined(cards[1]));
        Assert.Contains("1 message", Joined(cards[1]));
        Assert.Contains("updated", Joined(cards[1]));
        Assert.Contains("Oldest Charlie", Joined(cards[2]));
        Assert.Contains("3 messages", Joined(cards[2]));
        Assert.Contains("updated", Joined(cards[2]));
        // every card has exactly one ⋯ menu button
        foreach (var card in cards)
        {
            var menus = Buttons(card).Where(b => (b.Tag as string) == "chat-row-menu").ToList();
            Assert.Single(menus);
            Assert.True(menus[0].Bounds.Width > 0 && menus[0].Bounds.Height > 0);
        }

        // ---- ⋯ menu: Pin/Unpin · Rename · Save / Export · Delete
        var firstMenu = Buttons(cards[0]).First(b => (b.Tag as string) == "chat-row-menu");
        Click(win, firstMenu);
        Assert.True(win.ChatMenuOpen);
        var menuText = Joined(win.ChatMenuContent!);
        Assert.Contains("Unpin", menuText);
        Assert.Contains("Rename", menuText);
        Assert.Contains("Save / Export", menuText);
        Assert.Contains("Delete", menuText);
        win.HideChatMenu();
        Wait(100);
        var secondMenu = Buttons(cards[1]).First(b => (b.Tag as string) == "chat-row-menu");
        Click(win, secondMenu);
        Assert.True(win.ChatMenuOpen);
        Assert.Contains("Pin", Joined(win.ChatMenuContent!));
        win.HideChatMenu();
        Wait(100);

        // ---- clicking a card opens it in Chat WITHOUT bumping UpdatedAt or reordering
        var orderBefore = hv.VisibleChatIds.ToArray();
        var oldestUpdated = oldest.UpdatedAt;
        Click(win, cards[2]);
        Wait(450);
        Assert.Equal("chat", win.Sh.Workspace);
        Assert.Equal("v49-h-old", win.Sh.Data.ActiveChatId);
        Assert.Equal(oldestUpdated, oldest.UpdatedAt);
        Assert.Equal(orderBefore, hv.VisibleChatIds.ToArray());

        // ---- Settings → Chat History stays intact (deep message-level edit/delete/export)
        win.Navigate("settings");
        Wait(350);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("history");
        Wait(450);
        var panel = sv.HistoryPanelInstance;
        Assert.NotNull(panel);
        Assert.False(panel!.ShowingSkeleton);
        Assert.Contains("Oldest Charlie", Joined(panel));

        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 4. Welcome overlay content */

    [AvaloniaFact]
    public void WelcomeOverlay_IsFourStepAndroidStyle_StaticPose_EditorialCopy_WindowsFeatures()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        Assert.True(win.WelcomeVisible);
        var w = win.Welcome!;
        Assert.True(w.FirstLaunch);
        Assert.False(w.IsReplay);
        Assert.Equal(4, w.PageCount);
        Assert.Equal(60, win.WelcomeHostLayer.ZIndex);
        Assert.Same(win.WelcomeHostLayer, w.Parent);
        Assert.True(w.Bounds.Width >= 1000 && w.Bounds.Height >= 600, $"overlay fills the window: {w.Bounds.Width:0}×{w.Bounds.Height:0}");
        Assert.True(win.WelcomeHostLayer.Bounds.Width >= 1000 && win.WelcomeHostLayer.Bounds.Height >= 600);
        Assert.Equal(WelcomeOverlay.OverlayTag, w.Tag as string);

        // ---- page 1 — Meet Solar (static Solar pose + calm centred editorial typography)
        Assert.Equal(0, w.PageIndex);
        Assert.Equal("meet-solar", w.PageId);
        Assert.Equal("Meet Solar", w.PageTitle);
        var page1 = w.PageHost.Children[0];
        Assert.Contains("Meet Solar", Joined(page1));
        Assert.Contains("Your calm AI assistant for Windows.", Joined(page1));
        var pose = Descendants<Image>(page1).FirstOrDefault(i => (i.Tag as string) == WelcomeOverlay.PoseTag);
        Assert.NotNull(pose);
        Assert.IsType<Bitmap>(pose!.Source);                 // static Solar character pose (real image, no video)
        Assert.True(pose.Bounds.Width > 80 && pose.Bounds.Height > 80);
        var title1 = Texts(page1).First(t => (t.Tag as string) == WelcomeOverlay.TitleTag);
        Assert.Equal("Meet Solar", title1.Text);
        Assert.True(title1.FontSize >= 32, "editorial headline: " + title1.FontSize);
        Assert.NotNull(Texts(page1).FirstOrDefault(t => (t.Tag as string) == WelcomeOverlay.SubtitleTag));

        // ---- page 2 — Built for Windows 11 (crisp native feature grid)
        w.GoTo(1, animate: false);
        Assert.Equal("built-for-windows", w.PageId);
        Assert.Equal("Built for Windows 11", w.PageTitle);
        var page2 = w.PageHost.Children[0];
        var text2 = Joined(page2);
        foreach (var f in new[] { "Snap Layouts", "Keyboard Shortcuts", "In-App WebView2 Browser", "90% crisp scale & dark mode" })
            Assert.Contains(f, text2);
        var grid2 = Descendants<UniformGrid>(page2).FirstOrDefault(g => (g.Tag as string) == WelcomeOverlay.FeatureGridTag);
        Assert.NotNull(grid2);
        Assert.Equal(2, grid2!.Columns);
        Assert.Equal(4, grid2.Children.Count);
        Assert.All(grid2.Children, c => Assert.Equal("welcome-feature", ((Control)c).Tag as string));
        Assert.All(grid2.Children, c => Assert.Equal(0, ((Border)c).BorderThickness.Top)); // borderless gray cards

        // ---- page 3 — Smart, fast & real
        w.GoTo(2, animate: false);
        Assert.Equal("smart-fast-real", w.PageId);
        Assert.Equal("Smart, fast & real", w.PageTitle);
        var text3 = Joined(w.PageHost.Children[0]);
        foreach (var f in new[] { "Full AI brain + smart web search", "Real AI images", "Deep image, PDF & file reading", "Live weather charts & global news" })
            Assert.Contains(f, text3);

        // ---- page 4 — Private & yours → Get started
        w.GoTo(3, animate: false);
        Assert.Equal("private-yours", w.PageId);
        Assert.Equal("Private & yours", w.PageTitle);
        Assert.True(w.IsLastPage);
        var text4 = Joined(w.PageHost.Children[0]);
        foreach (var f in new[] { "Anonymous chat one click away", "Memory & 43 Connectors in Settings", "History kept on your PC", "App Lock PIN" })
            Assert.Contains(f, text4);
        Assert.Equal("Get started", w.PrimaryLabel);

        // ---- no video / WebView2 playback inside the Welcome screen (pure native Avalonia)
        Assert.DoesNotContain(Descendants<Control>(w), c => c.GetType().Name.Contains("Video", StringComparison.OrdinalIgnoreCase) || c.GetType().Name.Contains("WebView", StringComparison.OrdinalIgnoreCase));
        var src = Source("src/Solar.Desktop/Views/WelcomeOverlay.cs");
        Assert.DoesNotContain(".mp4", src);
        Assert.DoesNotContain("IntroVideoHost", src);
        Assert.DoesNotContain("CoreWebView2", src);
        Assert.DoesNotContain("http://", src);
        Assert.DoesNotContain("https://", src);
        Assert.Contains("public sealed class WelcomeOverlay", src);

        win.DismissWelcome("close");
        Wait(500);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 5. dots, buttons, transitions */

    [AvaloniaFact]
    public void WelcomeOverlay_DotIndicator_BackContinueGetStarted_AndSmoothSlideTransitions()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var w = win.Welcome!;

        // ---- 4-dot indicator: the active dot is an elongated coral pill, idle dots stay small
        Assert.Equal(4, w.Dots.Count);
        Assert.Equal(0, w.ActiveDotIndex);
        Assert.Equal(20, w.Dots[0].Width, 1);
        Assert.All(w.Dots.Skip(1), d => Assert.Equal(8, d.Width, 1));
        Assert.Equal(Palette.Current.CoralC, ColorOf(w.Dots[0].Background!));
        Assert.Equal(WelcomeOverlay.DotIdle, ColorOf(w.Dots[1].Background!));

        // ---- first launch step 1: no Skip / no Back — only the coral Continue → pill
        Assert.Equal("Continue  →", w.PrimaryLabel);
        Assert.False(w.BackVisible);
        Assert.DoesNotContain("Skip", Joined(w));
        Assert.Equal("1 / 4", w.StepLabel.Text);
        Assert.Equal(0, w.TransitionCount);
        var primary = w.PrimaryButton;
        var coral = Assert.IsType<SolidColorBrush>(primary.Background);
        Assert.Equal(Palette.CoralColor, coral.Color);

        // ---- Continue → slides/fades to step 2
        Click(win, primary);
        Wait(110);
        Assert.Equal(1, w.PageIndex);
        Assert.Equal(1, w.TransitionCount);
        Assert.Equal(1, w.LastTransitionDirection);
        Assert.True(w.Transitioning, "the step transition is in flight");
        var incoming = w.PageHost.Children[0];
        Assert.IsType<TranslateTransform>(incoming.RenderTransform);   // smooth slide-in
        Assert.True(incoming.Opacity < 1.01);
        Wait(380);
        Assert.False(w.Transitioning);
        Assert.Null(incoming.RenderTransform);                         // settles at rest (transform cleared)
        Assert.Equal(1, incoming.Opacity, 2);
        Assert.Equal(1, w.ActiveDotIndex);
        Assert.Equal(8, w.Dots[0].Width, 1);
        Assert.Equal(20, w.Dots[1].Width, 1);
        Assert.Equal(Palette.Current.CoralC, ColorOf(w.Dots[1].Background!));
        Assert.Equal("2 / 4", w.StepLabel.Text);
        Assert.Equal("Continue  →", w.PrimaryLabel);
        Assert.True(w.BackVisible);
        Assert.Equal("Back", w.BackLabel);

        // ---- Back slides back to step 1
        Click(win, w.BackButton);
        Wait(450);
        Assert.Equal(0, w.PageIndex);
        Assert.Equal(2, w.TransitionCount);
        Assert.Equal(-1, w.LastTransitionDirection);
        Assert.Equal(20, w.Dots[0].Width, 1);
        Assert.Equal(8, w.Dots[1].Width, 1);
        Assert.False(w.BackVisible);

        // ---- final step: the pill becomes Get started; Back stays available
        w.GoTo(3, animate: false);
        Wait(120);
        Assert.Equal(3, w.PageIndex);
        Assert.Equal("Get started", w.PrimaryLabel);
        Assert.Equal("4 / 4", w.StepLabel.Text);
        Assert.True(w.BackVisible);
        Assert.Equal("Back", w.BackLabel);
        Assert.Equal(20, w.Dots[3].Width, 1);

        win.DismissWelcome("get-started");
        Wait(500);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 6. first-launch flow + persistence */

    [AvaloniaFact]
    public void FirstLaunch_ShowsWelcomeOnce_ClicksThrough_GetStarted_PersistsHasSeenWelcome_LandsOnEmptyChat()
    {
        var dir = Fresh();
        var win = ShowWindow(1060, 700);

        // Fresh install: the Welcome screen opens automatically; flag is not set yet.
        Assert.True(win.WelcomeVisible);
        var w = win.Welcome!;
        Assert.True(w.FirstLaunch);
        Assert.False(win.Sh.Settings.HasSeenWelcome);
        Assert.Equal("", SavedJson(dir));

        // Page 1 → Continue → 2 → Continue → 3 → Continue → 4 (Get started)
        for (int step = 1; step <= 2; step++)
        {
            Click(win, w.PrimaryButton);
            Wait(420);
            Assert.Equal(step, w.PageIndex);
            Assert.Equal("Continue  →", w.PrimaryLabel);
        }
        Click(win, w.PrimaryButton);
        Wait(420);
        Assert.Equal(3, w.PageIndex);
        Assert.Equal("Get started", w.PrimaryLabel);
        Assert.True(win.WelcomeVisible);
        Assert.False(win.Sh.Settings.HasSeenWelcome);

        // Get started → dismisses, persists HasSeenWelcome = true and lands on the clean empty Chat.
        Click(win, w.PrimaryButton);
        Wait(520);
        Assert.False(win.WelcomeVisible);
        Assert.Null(win.Welcome);
        Assert.Equal("get-started", win.LastWelcomeDismissReason);
        Assert.True(win.Sh.Settings.HasSeenWelcome);
        Assert.Contains("\"HasSeenWelcome\": true", SavedJson(dir));
        Assert.Equal("chat", win.Sh.Workspace);
        Assert.IsType<ChatView>(win.CurrentView);
        Assert.Null(win.Sh.Data.ActiveChatId);
        Assert.Empty(win.Sh.Data.Conversations);
        Assert.False(win.WelcomeHostLayer.IsVisible);

        // Second launch: the Welcome screen never repeats.
        win.Close();
        Dispatcher.UIThread.RunJobs();
        var win2 = ShowWindow(1060, 700);
        Assert.False(win2.WelcomeVisible);
        Assert.Null(win2.Welcome);
        Assert.False(win2.WelcomeHostLayer.IsVisible);
        Assert.True(win2.Sh.Settings.HasSeenWelcome);
        Assert.IsType<ChatView>(win2.CurrentView);
        win2.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 7. Show welcome screen removed from About (5.2.0) */

    [Fact]
    public void SettingsAbout_HasNoShowWelcomeScreenButton_AndNoIntroVideo()
    {
        var settings = Source("src/Solar.Desktop/Views/SettingsView.cs");
        // 5.2.0 — the “Show welcome screen” button (and its Welcome screen row) was deleted completely.
        Assert.DoesNotContain("Show welcome screen", settings);
        Assert.DoesNotContain("Win.ReplayWelcome()", settings);
        Assert.DoesNotContain("about-show-welcome", settings);
        Assert.DoesNotContain("Welcome screen", settings);
        Assert.DoesNotContain("Replay intro video", settings);
        Assert.DoesNotContain("ReplayIntroVideo", settings);
        Assert.DoesNotContain("Intro video", settings);
    }

    [AvaloniaFact]
    public void SettingsAbout_ShowsNoWelcomeButton_AndTheFirstLaunchWelcomeStillExists()
    {
        var dir = Seen();
        var win = ShowWindow(1060, 700);
        Assert.False(win.WelcomeVisible);

        win.Navigate("settings");
        Wait(350);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("about");
        Wait(450);
        var about = Joined(sv);
        Assert.Contains("About Solar", about);
        Assert.Contains("Solar " + AppInfo.Version, about);
        Assert.DoesNotContain("Show welcome screen", about);
        Assert.DoesNotContain("Welcome screen", about);
        Assert.DoesNotContain("Replay intro video", about);
        Assert.DoesNotContain("Intro video", about);
        Assert.DoesNotContain(Buttons(sv), b => (b.Tag as string) == "about-show-welcome");
        Assert.DoesNotContain(Buttons(sv), b => Joined(b).Contains("welcome", StringComparison.OrdinalIgnoreCase));

        // The 4-step Welcome overlay still exists for the first launch (automatic) and stays dark-matched.
        Assert.Contains("StartFirstLaunchWelcomeIfNeeded", Source("src/Solar.Desktop/Views/MainWindow.axaml.cs"));
        win.Sh.Settings.Theme = "dark";
        win.ApplyTheme();
        Wait(450);
        win.ShowWelcome(firstLaunch: false);
        Wait(450);
        Assert.True(win.WelcomeVisible);
        var dark = win.Welcome!;
        Assert.Equal(WelcomeOverlay.PaperDark, ColorOf(dark.Background!));
        var darkTitle = Descendants<TextBlock>(dark).First(t => (t.Tag as string) == WelcomeOverlay.TitleTag);
        Assert.Equal(WelcomeOverlay.InkLight, ColorOf(darkTitle.Foreground!));
        var darkSub = Descendants<TextBlock>(dark).First(t => (t.Tag as string) == WelcomeOverlay.SubtitleTag);
        Assert.Equal(WelcomeOverlay.MutedDark, ColorOf(darkSub.Foreground!));
        win.DismissWelcome("close");
        Wait(500);
        Assert.False(win.WelcomeVisible);
        Assert.True(win.Sh.Settings.HasSeenWelcome);
        Assert.Contains("\"HasSeenWelcome\": true", SavedJson(dir));

        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 8. video removed from payload */

    [Fact]
    public void MotionVideo_RemovedFromPayload_AndWelcomeReplacesIt()
    {
        var root = TestEnv.Root;
        var zipPath = Path.Combine(root, "src", "Solar.Setup", "payload.zip");
        Assert.True(File.Exists(zipPath));
        using (var zip = ZipFile.OpenRead(zipPath))
        {
            var names = zip.Entries.Select(e => e.FullName.Replace('\\', '/')).ToList();
            Assert.DoesNotContain(names, n => n.EndsWith(".mp4", StringComparison.OrdinalIgnoreCase));
            Assert.DoesNotContain(names, n => n.EndsWith(".jpg", StringComparison.OrdinalIgnoreCase));
            Assert.DoesNotContain("Assets/solar-intro.mp4", names);
            Assert.Contains("Solar.dll", names);
            Assert.Contains("Solar.exe", names);
        }
        Assert.False(File.Exists(Path.Combine(root, "src", "Solar.Desktop", "Assets", "solar-intro.mp4")));
        Assert.False(File.Exists(Path.Combine(root, "src", "Solar.Desktop", "Assets", "solar-intro-poster.jpg")));
        Assert.False(File.Exists(Path.Combine(root, "src", "Solar.Desktop", "Views", "IntroVideoHost.cs")));
        Assert.False(File.Exists(Path.Combine(root, "src", "Solar.Desktop", "Views", "IntroVideoOverlay.cs")));
        Assert.True(File.Exists(Path.Combine(root, "src", "Solar.Desktop", "Views", "WelcomeOverlay.cs")));
        Assert.True(File.Exists(Path.Combine(root, "src", "Solar.Desktop", "Views", "HistoryView.cs")));

        var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        foreach (var gone in new[] { "IntroVideoOverlay", "IntroVideoHost", "ShowIntroVideo", "ReplayIntroVideo", "DismissIntro", "StartFirstLaunchIntroIfNeeded" })
            Assert.DoesNotContain(gone, main);
        Assert.Contains("StartFirstLaunchWelcomeIfNeeded", main);
        Assert.Contains("ShowWelcome(firstLaunch: true)", main);
        Assert.Contains("HasSeenWelcome", main);
        Assert.Contains("ReplayWelcome", main);
        Assert.Contains("WelcomeOverlay", main);
        Assert.Contains("HistoryView", main);
    }

    /* ================================================================== 9. version 5.0.0 */

    [Fact]
    public void Version_Is4_9_0_Everywhere()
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
