using System.Diagnostics;
using System.IO.Compression;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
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
/// Solar 6.1.0 acceptance tests — Mohammed's 2026-12-28 request ([#13695]):
///   “The browser has all the features of a real browser. The sidebar should be the same
///    background color and not gray.”
/// Verified here:
///  1. Sidebar rail background EQUALS the active page background — #F0F0F0 on Chat, #FFFFFF on
///     Explore / Ideas / Tasks / History / Settings (Light) and #0B0B0D / #0C0C0E (Dark), never the
///     old gray #F3F3F5 / #1A1A1E panel; hairline silhouette; “Solar” still centred over the rail.
///  2. Multi-tab strip: + New Tab, per-tab title / favicon / loading dot / Private badge, × close,
///     switch, Ctrl+T / Ctrl+W / Ctrl+Tab / Ctrl+Shift+Tab / Ctrl+1..9, Private tabs skip history,
///     closing the last tab closes the window.
///  3. Omnibox suggestions (bookmarks + history), HTTPS site-security lock + site info popover with
///     Allow / Block domain switches synced with Settings → Browser, Bookmark star (Ctrl+D), zoom
///     pill 50–200 % (Ctrl+plus / minus / 0), Browser Control dot + Stop.
///  4. Bookmarks bar (Ctrl+Shift+B) pills + rename / remove context menu, History panel (Ctrl+H)
///     log / search / delete / clear (private tabs skipped), Downloads panel (Ctrl+J) with the
///     Settings → Browser Downloads permission policy, Find in Page bar (Ctrl+F).
///  5. Overflow ⋯ browser menu with every command + Print (Ctrl+P), DevTools (F12), Fullscreen
///     (F11), Copy URL, Open Externally, Browser Settings.
///  6. Calm native New Tab Start Page (quick search, bookmarks, recent sites), Private tab purple
///     indicator, zoom synced to WebView2 ZoomFactor + the native reader scale.
///  7. Packaging: deps.json ↔ payload.zip 1:1, RT_MANIFEST 1,597 / 1,891 B, version 6.1.0.
/// </summary>
public class V57Tests
{
    private static string Seen()
    {
        var dir = TestEnv.TempDir("v57seen");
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
    private static Color C(IBrush b) => ((ISolidColorBrush)b).Color;

    private static void Wait(int ms)
    {
        var sw = Stopwatch.StartNew();
        do { Dispatcher.UIThread.RunJobs(); Thread.Sleep(8); } while (sw.ElapsedMilliseconds < ms);
        Dispatcher.UIThread.RunJobs();
    }

    private static MainWindow ShowWindow(double width = 1060, double height = 700)
    {
        var win = new MainWindow { Width = width, Height = height };
        win.Show();
        Wait(450);
        return win;
    }

    private static void Click(Window win, Visual target)
    {
        // 6.1.0 — floating browser cards live in their own top-level PopupRoot; route the headless
        // pointer input through that root when the target is not inside the owner window.
        var top = TopLevel.GetTopLevel(target);
        var inputRoot = top ?? win;
        var pt = target.TranslatePoint(new Point(target.Bounds.Width / 2, target.Bounds.Height / 2), inputRoot);
        Assert.NotNull(pt);
        inputRoot.MouseMove(pt!.Value, RawInputModifiers.None);
        Wait(30);
        inputRoot.MouseDown(pt.Value, MouseButton.Left, RawInputModifiers.None);
        inputRoot.MouseUp(pt.Value, MouseButton.Left, RawInputModifiers.None);
        Wait(180);
    }

    private static BrowserPage Page(string url, string title, params string[] paragraphs)
    {
        var page = new BrowserPage { Url = url, FinalUrl = url, Title = title, Live = true, FetchedAt = DateTime.Now, Bytes = 4096 };
        foreach (var para in paragraphs) page.Blocks.Add(new BrowserBlock { Kind = "paragraph", Text = para });
        if (paragraphs.Length == 0) page.Blocks.Add(new BrowserBlock { Kind = "paragraph", Text = title + " body text." });
        return page;
    }

    private static BrowserWindow OpenSeeded(MainWindow win, string url, string title, params string[] paragraphs)
    {
        win.OpenBrowserPreview(Page(url, title, paragraphs));
        Wait(450);
        return win.BrowserWindowInstance!;
    }

    /* ================================================================== 1. sidebar matches the page background */

    [AvaloniaFact]
    public void SidebarRail_MatchesTheActivePageBackground_LightAndDark_NotGray()
    {
        Seen();
        var win = ShowWindow();
        var p = Palette.Current;
        var card = win.SidebarCard;

        // ---- 6.1.0 — Light Chat is PURE WHITE #FFFFFF everywhere: the rail matches the canvas,
        //      flush against the edges with zero frame / corners / shadow (not a floating box).
        Assert.Equal(Color.Parse("#FFFFFF"), p.BgC);
        Assert.Equal(Color.Parse("#F3F3F5"), p.SurfaceC);
        Assert.Equal(Color.Parse("#FFFFFF"), p.ChatCanvasC);
        Assert.Equal(Color.Parse("#FFFFFF"), C(card.Background!));
        Assert.NotEqual(Color.Parse("#F3F3F5"), C(card.Background!));
        Assert.Equal(Color.Parse("#FFFFFF"), win.SidebarSurfaceColor);
        Assert.Equal(Color.Parse("#FFFFFF"), win.ActivePageCanvasColor);
        Assert.True(win.SidebarMatchesPageBackground, "Chat: sidebar background must equal the page background");
        Assert.Equal(Color.Parse("#FFFFFF"), C(win.RootBackgroundBrush!));
        Assert.Equal(Color.Parse("#FFFFFF"), C(win.TopBarBackgroundBrush!));
        Assert.Equal(Color.Parse("#FFFFFF"), C(win.WorkspaceBackgroundBrush!));
        // flush rail: 0 px corners, 0 border, 0 margin, 0 shadow, 64 px wide, fog edge active
        Assert.Equal(0, card.CornerRadius.TopLeft);
        Assert.Equal(0, card.BorderThickness.Top);
        Assert.Equal(0, card.Margin.Left);
        Assert.Equal(0, card.Margin.Top);
        Assert.Equal(0, card.Margin.Bottom);
        Assert.Equal(0, card.BoxShadow.Count);
        Assert.InRange(card.Bounds.Width, 62, 66);
        Assert.False(win.SidebarFogActive); // 6.1.0 — sidebar fog removed
        // “Solar” wordmark still centred right above the middle of the rail (±2 px)
        var brand = Descendants<TextBlock>(win.TopBarContent!).First(t => (t.Tag as string) == "header-brand");
        var titlePt = brand.TranslatePoint(new Point(brand.Bounds.Width / 2.0, brand.Bounds.Height / 2.0), win);
        var sidePt = card.TranslatePoint(new Point(card.Bounds.Width / 2.0, card.Bounds.Height / 2.0), win);
        Assert.True(Math.Abs(titlePt!.Value.X - sidePt!.Value.X) <= 2.0, $"brand centre {titlePt.Value.X:0.0} vs rail centre {sidePt.Value.X:0.0}");

        // ---- Light · Explore / Ideas / Tasks / History / Settings: rail = #FFFFFF pure white page
        foreach (var ws in new[] { "explore", "ideas", "tasks", "history", "settings" })
        {
            win.Navigate(ws);
            Wait(220);
            Assert.Equal(Color.Parse("#FFFFFF"), win.SidebarSurfaceColor);
            Assert.Equal(Color.Parse("#FFFFFF"), C(win.SidebarCard.Background!));
            Assert.Equal(C(win.SidebarCard.Background!), C(win.WorkspaceBackgroundBrush!));
            Assert.Equal(C(win.SidebarCard.Background!), C(win.TopBarBackgroundBrush!));
            Assert.NotEqual(Color.Parse("#F3F3F5"), C(win.SidebarCard.Background!));
            Assert.True(win.SidebarMatchesPageBackground, $"Light {ws}: sidebar background must equal the page background");
        }
        win.Navigate("chat");
        Wait(220);
        Assert.Equal(Color.Parse("#FFFFFF"), C(win.SidebarCard.Background!));
        Assert.True(win.SidebarMatchesPageBackground);
        // the active nav row is crisp and legible on the rail
        var navChat = Descendants<Border>(win.SidebarContent!).First(b => (b.Tag as string) == "nav-chat");
        Assert.True(navChat.Bounds.Width >= 39 && navChat.Bounds.Height >= 39);
        Assert.NotEmpty(Descendants<Viewbox>(navChat));

        // ---- Dark: Chat #0B0B0D · Explore/Ideas/Tasks/History/Settings #0C0C0E (never #1A1A1E gray)
        win.Sh.Settings.Theme = "dark";
        win.ApplyTheme();
        Wait(320);
        var d = Palette.Current;
        Assert.Equal(Color.Parse("#0C0C0E"), d.BgC);
        Assert.Equal(Color.Parse("#0B0B0D"), d.ChatCanvasC);
        Assert.Equal(Color.Parse("#1A1A1E"), d.SurfaceC);
        Assert.Equal(Color.Parse("#0B0B0D"), C(win.SidebarCard.Background!));
        Assert.NotEqual(Color.Parse("#1A1A1E"), C(win.SidebarCard.Background!));
        Assert.True(win.SidebarMatchesPageBackground, "Dark Chat: sidebar background must equal the page background");
        foreach (var ws in new[] { "explore", "ideas", "tasks", "history", "settings" })
        {
            win.Navigate(ws);
            Wait(180);
            Assert.Equal(Color.Parse("#0C0C0E"), win.SidebarSurfaceColor);
            Assert.Equal(Color.Parse("#0C0C0E"), C(win.SidebarCard.Background!));
            Assert.NotEqual(Color.Parse("#1A1A1E"), C(win.SidebarCard.Background!));
            Assert.True(win.SidebarMatchesPageBackground, $"Dark {ws}: sidebar background must equal the page background");
        }
        win.Navigate("chat");
        Wait(180);
        Assert.Equal(Color.Parse("#0B0B0D"), C(win.SidebarCard.Background!));
        Assert.True(win.SidebarMatchesPageBackground);

        // ---- source guarantees
        var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.Contains("ApplySidebarSurface", main);
        Assert.Contains("SidebarSurfaceBrush", main);
        Assert.Contains("SidebarMatchesPageBackground", main);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. multi-tab strip + private tabs + shortcuts */

    [AvaloniaFact]
    public void BrowserWindow_MultiTabStrip_NewTab_Switch_Close_PrivateTab_AndShortcuts()
    {
        var dir = Seen();
        var win = ShowWindow();
        var bw = OpenSeeded(win, "https://example.com/one", "Page One");

        // ---- tab strip chrome
        Assert.Equal("browser-tab-strip", bw.TabStripControl.Tag as string);
        Assert.NotNull(bw.NewTabButton);
        Assert.Equal("browser-new-tab-btn", bw.NewTabButton!.Tag as string);
        Assert.Equal(1, bw.TabCount);
        Assert.Equal(0, bw.ActiveTabIndex);
        Assert.Same(bw, bw.ActiveTab!.View.HostWindow);
        var chip0 = Descendants<Border>(bw.TabStripControl).First(b => (b.Tag as string) == "browser-tab");
        Assert.Contains(Descendants<TextBlock>(chip0), t => (t.Tag as string) == "browser-tab-title" && t.Text == "Page One");
        Assert.NotNull(Descendants<Border>(chip0).FirstOrDefault(b => (b.Tag as string) == "browser-tab-favicon"));
        Assert.NotNull(Descendants<Border>(chip0).FirstOrDefault(b => (b.Tag as string) == "browser-tab-loading-dot"));
        Assert.NotNull(Descendants<Border>(chip0).FirstOrDefault(b => (b.Tag as string) == "browser-tab-private-badge"));
        Assert.NotNull(Buttons(chip0).FirstOrDefault(b => (b.Tag as string) == "browser-tab-close"));

        // ---- Ctrl+T opens a new tab on the calm Solar New Tab start page
        Assert.True(bw.TriggerShortcut(Key.T, KeyModifiers.Control));
        Wait(350);
        Assert.Equal(2, bw.TabCount);
        Assert.Equal(1, bw.ActiveTabIndex);
        Assert.True(bw.View.IsStartPage);
        Assert.NotNull(bw.View.StartPageControl);
        Assert.NotNull(bw.View.StartSearchBox);
        Assert.Equal("browser-tab", bw.ActiveTab!.Chip.Tag as string);
        Assert.Contains("New Tab", bw.ActiveTab.Title);

        // ---- open a second page in tab 2 (seeded, deterministic) → tab title + history
        bw.View.ShowSeededPage(Page("https://example.org/two", "Page Two"));
        Wait(300);
        Assert.Equal("Page Two", bw.ActiveTab!.Title);
        Assert.Contains("Page Two", bw.Title);
        Assert.Equal(2, (Descendants<Border>(bw.TabStripControl).Count(b => (b.Tag as string) == "browser-tab")));

        // ---- switching: Ctrl+Shift+Tab → tab 0; Ctrl+Tab → tab 1; Ctrl+1 / Ctrl+2
        Assert.True(bw.TriggerShortcut(Key.Tab, KeyModifiers.Control | KeyModifiers.Shift));
        Wait(200);
        Assert.Equal(0, bw.ActiveTabIndex);
        Assert.True(bw.ActiveTab!.View.IsVisible);
        Assert.False(bw.Tabs[1].View.IsVisible);
        Assert.Contains("https://example.com/one", bw.ActiveTab.View.CurrentAddress);
        Assert.True(bw.TriggerShortcut(Key.Tab, KeyModifiers.Control));
        Wait(200);
        Assert.Equal(1, bw.ActiveTabIndex);
        Assert.True(bw.TriggerShortcut(Key.D1, KeyModifiers.Control));
        Wait(200);
        Assert.Equal(0, bw.ActiveTabIndex);
        Assert.True(bw.TriggerShortcut(Key.D2, KeyModifiers.Control));
        Wait(200);
        Assert.Equal(1, bw.ActiveTabIndex);

        // ---- middle-click close (source guarantee) + × close button on the tab chip
        var bvwSrc = Source("src/Solar.Desktop/Views/BrowserWindow.cs");
        Assert.Contains("IsMiddleButtonPressed", bvwSrc);
        var closeBtn1 = Buttons(bw.Tabs[1].Chip).First(b => (b.Tag as string) == "browser-tab-close");
        Click(bw, closeBtn1);
        Wait(320);
        Assert.Equal(1, bw.TabCount);
        Assert.Equal(0, bw.ActiveTabIndex);

        // ---- Private tab: distinct purple pill, private badge, history is NEVER saved
        var privateTab = bw.NewPrivateTab();
        Wait(350);
        Assert.Equal(2, bw.TabCount);
        Assert.True(bw.IsActiveTabPrivate);
        Assert.True(bw.View.IsPrivateTab);
        Assert.True(bw.View.PrivatePill.IsVisible);
        Assert.Equal("browser-private-pill", bw.View.PrivatePill.Tag as string);
        Assert.Equal(Color.Parse("#6B4EFF"), Palette.Current.PrivateC);
        Assert.Equal(Color.Parse("#EFEAFF"), C(bw.View.PrivatePill.Background!));
        Assert.True(bw.ActiveTab!.PrivateBadge.IsVisible);
        Assert.Equal("browser-tab-private-badge", bw.ActiveTab.PrivateBadge.Tag as string);
        var privateBefore = win.Sh.Data.BrowserHistory.Count;
        bw.View.ShowSeededPage(Page("https://private.example/secret", "Private Page"));
        Wait(320);
        Assert.Equal(privateBefore, win.Sh.Data.BrowserHistory.Count);
        Assert.DoesNotContain(win.Sh.Data.BrowserHistory, h => h.Url.Contains("private.example"));
        var saved = File.ReadAllText(Path.Combine(dir, "solar-data.json"));
        Assert.DoesNotContain("private.example", saved);

        // ---- Ctrl+W closes the active tab (private one) and returns to the normal tab
        Assert.True(bw.TriggerShortcut(Key.W, KeyModifiers.Control));
        Wait(320);
        Assert.Equal(1, bw.TabCount);
        Assert.False(bw.IsActiveTabPrivate);
        Assert.False(bw.View.IsPrivateTab);

        // ---- closing the LAST tab cleanly closes the browser window
        win.OpenBrowserPreview(Page("https://example.com/last", "Last Tab"));
        Wait(300);
        var single = win.BrowserWindowInstance!;
        Assert.Equal(1, single.TabCount);
        Assert.True(single.TriggerShortcut(Key.W, KeyModifiers.Control));
        Wait(350);
        Assert.False(win.BrowserOpen);
        Assert.Null(win.BrowserWindowInstance);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 3. omnibox, site security, star, zoom */

    [AvaloniaFact]
    public void BrowserWindow_OmniboxSuggestions_SiteSecurityPopover_BookmarkStar_Zoom_AndControlDot()
    {
        var dir = Seen();
        var win = ShowWindow();
        var bw = OpenSeeded(win, "https://www.example.com/article", "Example Article");
        var bv = bw.View;
        var p = Palette.Current;

        // ---- address toolbar: omnibox with the HTTPS site-security lock button
        Assert.Equal("https://www.example.com/article", bv.UrlBar.Text);
        Assert.Equal("browser-site-lock", bv.SiteLockButton.Tag as string);
        Assert.Equal("browser-address-bar", bv.UrlBar.Tag as string);

        // ---- bookmark star (Ctrl+D): empty → filled coral → removed
        Assert.False(bv.IsCurrentBookmarked);
        Assert.False(BrowserData.IsBookmarked(win.Sh.Data, "https://www.example.com/article"));
        Assert.True(bv.ToggleBookmark());
        Wait(160);
        Assert.True(bv.IsCurrentBookmarked);
        Assert.Single(win.Sh.Data.BrowserBookmarks);
        Assert.Equal("Example Article", win.Sh.Data.BrowserBookmarks[0].Title);
        var starPaths = Descendants<Avalonia.Controls.Shapes.Path>(bv.BookmarkButton).ToList();
        Assert.NotEmpty(starPaths);
        Assert.All(starPaths, sp => Assert.Equal(C(p.Coral), C(sp.Stroke!))); // filled coral when bookmarked
        Assert.Contains("\"BrowserBookmarks\"", File.ReadAllText(Path.Combine(dir, "solar-data.json")));
        Assert.True(bw.TriggerShortcut(Key.D, KeyModifiers.Control)); // Ctrl+D toggles off
        Wait(160);
        Assert.False(bv.IsCurrentBookmarked);
        Assert.Empty(win.Sh.Data.BrowserBookmarks);
        Assert.True(bw.TriggerShortcut(Key.D, KeyModifiers.Control)); // and back on
        Wait(160);
        Assert.True(bv.IsCurrentBookmarked);

        // ---- smart Omnibox autocomplete: matching bookmarks + history suggestions
        bv.UrlBar.Text = "exam";
        Wait(260);
        Assert.True(bv.SuggestionsOpen);
        var card = bv.SuggestionCard;
        Assert.NotNull(card);
        var rows = Descendants<Border>(card!).Where(b => (b.Tag as string) == "browser-suggestion-row").ToList();
        Assert.NotEmpty(rows);
        Assert.Contains(bv.OmniboxSuggestions, s => s.Kind == "bookmark" && s.Url.Contains("example.com/article"));
        Assert.Contains(bv.OmniboxSuggestions, s => s.Kind == "history");
        // selecting the bookmark suggestion navigates the tab to it and closes the dropdown
        int bmIdx = bv.OmniboxSuggestions.ToList().FindIndex(s => s.Kind == "bookmark");
        Assert.True(bmIdx >= 0);
        bv.SelectSuggestion(bmIdx);
        Wait(250);
        Assert.False(bv.SuggestionsOpen);
        Assert.Equal("https://www.example.com/article", bv.UrlBar.Text);

        // ---- HTTPS site-security popover: status + Allow / Block domain synced with Settings → Browser
        win.OpenSettingsPage("browser");
        Wait(420);
        var sv = win.ViewAs<SettingsView>("settings")!;
        Assert.Equal("browser", sv.CurrentPage);
        bw.View.OpenSiteInfo();
        Wait(220);
        Assert.True(bw.View.SiteInfoOpen);
        var pop = bw.View.SiteInfoPopover;
        Assert.NotNull(pop);
        var info = Joined(pop!);
        Assert.Contains("www.example.com", info);
        Assert.Contains("Connection is secure", info);
        Assert.Contains("HTTPS", info);
        Assert.Contains("Strict HTTPS", info);
        Assert.Contains("Safe browsing", info);
        Assert.Contains("Allow this site", info);
        Assert.Contains("Block domain", info);
        Assert.NotNull(bw.View.SiteAllowSwitch);
        Assert.Equal("browser-site-allow-switch", bw.View.SiteAllowSwitch!.Tag as string);
        Assert.NotNull(bw.View.SiteBlockSwitch);
        Assert.Equal("browser-site-block-switch", bw.View.SiteBlockSwitch!.Tag as string);

        // Allow this site → Settings → Browser allow list updates live
        Assert.True(bw.View.ToggleAllowSite());
        Wait(220);
        Assert.True(bw.View.IsCurrentSiteAllowed);
        Assert.Contains("example.com", win.Sh.Settings.BrowserAllowedDomains);
        Assert.DoesNotContain("example.com", win.Sh.Settings.BrowserBlockedDomains);
        Assert.Contains("example.com", Joined(sv));
        // Block domain → moved to the block list (allow removed) — both surfaces stay in sync
        Assert.True(bw.View.ToggleBlockSite());
        Wait(220);
        Assert.True(bw.View.IsCurrentSiteBlocked);
        Assert.Contains("example.com", win.Sh.Settings.BrowserBlockedDomains);
        Assert.DoesNotContain("example.com", win.Sh.Settings.BrowserAllowedDomains);
        Assert.Contains("example.com", Joined(sv));
        // unblock → allow again → unallow: lists clean again
        Assert.True(bw.View.ToggleBlockSite());
        Wait(140);
        Assert.False(bw.View.IsCurrentSiteBlocked);
        Assert.True(bw.View.ToggleAllowSite());
        Wait(140);
        Assert.True(bw.View.IsCurrentSiteAllowed);
        Assert.Contains("example.com", win.Sh.Settings.BrowserAllowedDomains);
        Assert.True(bw.View.ToggleAllowSite());
        Wait(140);
        Assert.False(bw.View.IsCurrentSiteAllowed);
        Assert.Empty(win.Sh.Settings.BrowserBlockedDomains);
        Assert.Empty(win.Sh.Settings.BrowserAllowedDomains);
        bw.View.CloseSiteInfo();
        Wait(120);
        Assert.False(bw.View.SiteInfoOpen);

        // ---- zoom pill: 50–200 %, Ctrl+plus / Ctrl+minus / Ctrl+0, persisted + synced to surfaces
        Assert.Equal(100, bw.View.ZoomPercent);
        Assert.False(bw.View.ZoomPill.IsVisible);
        Assert.Equal("browser-zoom-pill", bw.View.ZoomPill.Tag as string);
        Assert.Equal("browser-zoom-label", bw.View.ZoomLabel.Tag as string);
        Assert.True(bw.TriggerShortcut(Key.OemPlus, KeyModifiers.Control));
        Wait(120);
        Assert.Equal(110, bw.View.ZoomPercent);
        Assert.Equal("110%", bw.View.ZoomLabel.Text);
        Assert.True(bw.View.ZoomPill.IsVisible);
        Assert.Equal(1.10, bw.View.AppliedWebZoomFactor, 2);
        Assert.Equal(1.10, bw.View.NativeZoomScale, 2);
        Assert.Equal(110, win.Sh.Settings.BrowserZoomPercent);
        Assert.Contains("\"BrowserZoomPercent\": 110", File.ReadAllText(Path.Combine(dir, "solar-data.json")));
        Assert.True(bw.TriggerShortcut(Key.OemMinus, KeyModifiers.Control));
        Wait(100);
        Assert.Equal(100, bw.View.ZoomPercent);
        Assert.False(bw.View.ZoomPill.IsVisible);
        Assert.True(bw.TriggerShortcut(Key.OemMinus, KeyModifiers.Control));
        Wait(100);
        Assert.Equal(90, bw.View.ZoomPercent);
        Assert.True(bw.TriggerShortcut(Key.D0, KeyModifiers.Control));
        Wait(100);
        Assert.Equal(100, bw.View.ZoomPercent);
        Assert.Equal(200, bw.View.SetZoomPercent(250));
        Assert.Equal(50, bw.View.SetZoomPercent(10));
        Assert.Equal("50%", bw.View.ZoomLabel.Text);
        bw.View.ResetZoom();
        Wait(100);
        Assert.Equal(100, bw.View.ZoomPercent);

        // ---- Browser Control dot + Stop button live indicator (kept from 5.3.0)
        Assert.NotNull(bv.ControlStatusPill);
        Assert.NotNull(bv.ControlDot);
        Assert.False(bv.ControlStatusVisible);
        bv.SetControlled(true);
        Assert.True(bv.ControlStatusVisible);
        bv.StopControl();
        Assert.False(bv.ControlStatusVisible);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 4. bookmarks bar, history, downloads, find */

    [AvaloniaFact]
    public void BrowserWindow_BookmarksBar_HistoryPanel_DownloadsManager_AndFindBar()
    {
        var dir = Seen();
        var win = ShowWindow();
        var bw = OpenSeeded(win, "https://alpha.example/a", "Alpha News");
        var bv = bw.View;
        var p = Palette.Current;

        // ---- Bookmarks bar: visible by default, zero seeded junk — subtle hint until a bookmark exists
        Assert.True(bv.BookmarksBarVisible);
        Assert.Equal("browser-bookmarks-bar", bv.BookmarksBar.Tag as string);
        Assert.Equal(0, win.Sh.Data.BrowserBookmarks.Count);
        Assert.NotNull(Descendants<TextBlock>(bv.BookmarksBar).FirstOrDefault(t => (t.Tag as string) == "browser-bookmarks-empty-hint"));
        // add a bookmark → clean clickable pill with monogram favicon + title
        Assert.True(bv.ToggleBookmark());
        Wait(200);
        var pill = Descendants<Border>(bv.BookmarksBar).FirstOrDefault(b => (b.Tag as string) == "browser-bookmark-pill");
        Assert.NotNull(pill);
        Assert.Contains("Alpha News", Joined(pill!));
        Assert.NotNull(Descendants<Border>(pill!).FirstOrDefault(b => (b.Tag as string) == "browser-bookmark-favicon"));
        var bmId = win.Sh.Data.BrowserBookmarks[0].Id;

        // right-click / context menu → Rename → Save
        bv.OpenBookmarkContext(bmId);
        Wait(220);
        Assert.True(bv.BookmarkContextOpen);
        var ctx = bv.BookmarkContextCard;
        Assert.NotNull(ctx);
        var renameRow = Descendants<Border>(ctx!).FirstOrDefault(b => (b.Tag as string) == "bookmark-menu-rename");
        Assert.NotNull(renameRow);
        Click(bw, renameRow!);
        Wait(240);
        Assert.True(bv.BookmarkRenameOpen);
        Assert.NotNull(bv.BookmarkRenameInput);
        Assert.Equal("Alpha News", bv.BookmarkRenameInput!.Text);
        bv.BookmarkRenameInput.Text = "Renamed News";
        var saveRow = Descendants<Button>(bv.BookmarkRenameCard!).FirstOrDefault(b => (b.Tag as string) == "browser-bookmark-rename-save");
        Assert.NotNull(saveRow);
        Click(bw, saveRow!);
        Wait(240);
        Assert.Equal("Renamed News", win.Sh.Data.BrowserBookmarks[0].Title);
        Assert.Contains("Renamed News", Joined(bv.BookmarksBar));
        Assert.True(bv.RenameBookmark(bmId, "Renamed Again"));
        Wait(120);
        Assert.Contains("Renamed Again", Joined(bv.BookmarksBar));

        // remove through the context menu
        bv.OpenBookmarkContext(bmId);
        Wait(180);
        var ctx2 = bv.BookmarkContextCard;
        Assert.NotNull(ctx2);
        var removeRow = Descendants<Border>(ctx2!).FirstOrDefault(b => (b.Tag as string) == "bookmark-menu-remove");
        Assert.NotNull(removeRow);
        Click(bw, removeRow!);
        Wait(200);
        Assert.Empty(win.Sh.Data.BrowserBookmarks);
        Assert.NotNull(Descendants<TextBlock>(bv.BookmarksBar).FirstOrDefault(t => (t.Tag as string) == "browser-bookmarks-empty-hint"));

        // Ctrl+Shift+B toggles the bookmarks bar (persisted in solar-data.json)
        Assert.True(bw.TriggerShortcut(Key.B, KeyModifiers.Control | KeyModifiers.Shift));
        Wait(140);
        Assert.False(bv.BookmarksBarVisible);
        Assert.False(win.Sh.Settings.BrowserBookmarksBarVisible);
        Assert.Contains("\"BrowserBookmarksBarVisible\": false", File.ReadAllText(Path.Combine(dir, "solar-data.json")));
        Assert.True(bw.TriggerShortcut(Key.B, KeyModifiers.Control | KeyModifiers.Shift));
        Wait(140);
        Assert.True(bv.BookmarksBarVisible);

        // ---- History panel (Ctrl+H): auto-logged non-private visits only, searchable, delete, clear
        bv.ShowSeededPage(Page("https://beta.example/b", "Beta Sports"));
        Wait(260);
        var privateTab = bw.NewPrivateTab();
        Wait(260);
        bw.View.ShowSeededPage(Page("https://gamma.example/secret", "Gamma Secret"));
        Wait(260);
        bw.SwitchTab(0);
        Wait(220);
        Assert.Equal(2, win.Sh.Data.BrowserHistory.Count);
        Assert.Equal("Beta Sports", win.Sh.Data.BrowserHistory[0].Title);
        Assert.Equal("Alpha News", win.Sh.Data.BrowserHistory[1].Title);
        Assert.DoesNotContain(win.Sh.Data.BrowserHistory, h => h.Url.Contains("gamma.example"));
        Assert.True(bw.TriggerShortcut(Key.H, KeyModifiers.Control));
        Wait(320);
        Assert.True(bw.HistoryPanelOpen);
        var panel = Descendants<Border>(bw).FirstOrDefault(b => (b.Tag as string) == "browser-history-panel");
        Assert.NotNull(panel);
        Assert.Contains("History", Joined(panel!));
        Assert.NotNull(bw.HistorySearchBox);
        Assert.Equal("browser-history-search", bw.HistorySearchBox!.Tag as string);
        var hrows = bw.HistoryListRows!.Children.OfType<Border>().Where(b => (b.Tag as string) == "browser-history-row").ToList();
        Assert.Equal(2, hrows.Count);
        Assert.Contains("Beta Sports", Joined(hrows[0]));
        Assert.Contains("Alpha News", Joined(hrows[1]));
        Assert.DoesNotContain("Gamma", Joined(panel!));
        Assert.All(hrows, r => Assert.NotNull(Buttons(r).FirstOrDefault(b => (b.Tag as string) == "browser-history-delete")));
        Assert.NotNull(Buttons(panel!).FirstOrDefault(b => (b.Tag as string) == "browser-history-clear"));
        // live search filters the rows
        bw.SetHistorySearch("alpha");
        Wait(220);
        Assert.Single(bw.HistoryListRows!.Children.OfType<Border>().Where(b => (b.Tag as string) == "browser-history-row"));
        Assert.Contains("Alpha News", Joined(panel!));
        Assert.DoesNotContain("Beta Sports", Joined(panel!));
        bw.SetHistorySearch("");
        Wait(220);
        Assert.Equal(2, bw.HistoryListRows!.Children.OfType<Border>().Count(b => (b.Tag as string) == "browser-history-row"));
        // delete a single entry
        var betaId = win.Sh.Data.BrowserHistory.First(h => h.Title == "Beta Sports").Id;
        Assert.True(bw.DeleteHistoryEntry(betaId));
        Wait(180);
        Assert.Single(win.Sh.Data.BrowserHistory);
        Assert.Equal(1, bw.HistoryListRows!.Children.OfType<Border>().Count(b => (b.Tag as string) == "browser-history-row"));
        // click a row opens it in the active tab (panel closes)
        var alphaEntry = win.Sh.Data.BrowserHistory[0];
        bw.OpenHistoryEntry(alphaEntry);
        bw.View.Stop(); // no real network in tests — cancel the fetch, the address bar is already updated
        Wait(220);
        Assert.False(bw.HistoryPanelOpen);
        Assert.StartsWith("https://alpha.example/a", bw.View.UrlBar.Text);
        // reopen and clear history
        bw.OpenHistoryPanel();
        Wait(220);
        Assert.True(bw.HistoryPanelOpen);
        Assert.Equal(1, bw.ClearHistory());
        Wait(180);
        Assert.Empty(win.Sh.Data.BrowserHistory);
        Assert.True(bw.HistoryPanelOpen); // still open, now empty
        Assert.Contains("No history", Joined(bw.HistoryPanelControl!));
        bw.TriggerShortcut(Key.Escape);
        Wait(140);
        Assert.False(bw.HistoryPanelOpen);

        // ---- Downloads manager (Ctrl+J): policy + rows + open/folder/remove/clear + Ask card
        // Downloads permission policy: Allow | Ask (default) | Off + Strict HTTPS / blocklist / safe browsing
        var s = win.Sh.Settings;
        Assert.Equal("ask", BrowserControlService.GetPermissionValue(s, BrowserControlService.PermDownloads));
        var dlUrl = "https://files.example/solar-notes.zip";
        Assert.Equal(BrowserData.DownloadAsk, BrowserData.DownloadDecision(s, dlUrl, "solar-notes.zip", approved: false));
        Assert.Equal(BrowserData.DownloadAllow, BrowserData.DownloadDecision(s, dlUrl, "solar-notes.zip", approved: true));
        Assert.Contains("approval", BrowserData.DownloadDecisionReason(s, dlUrl, "solar-notes.zip"));
        Assert.Equal(BrowserData.DownloadBlocked, BrowserData.DownloadDecision(s, "http://files.example/x.zip", "x.zip"));
        Assert.Contains("Strict HTTPS", BrowserData.DownloadDecisionReason(s, "http://files.example/x.zip", "x.zip"));
        BrowserControlService.SetPermission(s, BrowserControlService.PermDownloads, "off");
        Assert.Equal(BrowserData.DownloadBlocked, BrowserData.DownloadDecision(s, dlUrl, "solar-notes.zip", approved: true));
        Assert.Contains("turned off", BrowserData.DownloadDecisionReason(s, dlUrl, "solar-notes.zip"));
        BrowserControlService.SetPermission(s, BrowserControlService.PermDownloads, "allow");
        Assert.Equal(BrowserData.DownloadAllow, BrowserData.DownloadDecision(s, dlUrl, "solar-notes.zip"));
        BrowserControlService.SetPermission(s, BrowserControlService.PermDownloads, "ask");

        Assert.True(bw.TriggerShortcut(Key.J, KeyModifiers.Control));
        Wait(280);
        Assert.True(bw.DownloadsPanelOpen);
        var dpanel = Descendants<Border>(bw).FirstOrDefault(b => (b.Tag as string) == "browser-downloads-panel");
        Assert.NotNull(dpanel);
        Assert.Contains("Downloads", Joined(dpanel!));
        Assert.NotNull(Descendants<TextBlock>(dpanel!).FirstOrDefault(t => (t.Tag as string) == "browser-downloads-empty"));

        // WebView2 DownloadStarting → row appears with filename / URL / progress / status
        bw.View.HandleDownloadEvent(new WebDownloadItem { Id = "web-dl-1", Url = dlUrl, FileName = "solar-notes.zip", FilePath = "/tmp/solar-notes.zip", TotalBytes = 2000, ReceivedBytes = 500 });
        Wait(200);
        var item = Assert.Single(win.Sh.Data.BrowserDownloads);
        Assert.Equal("solar-notes.zip", item.FileName);
        Assert.Equal(dlUrl, item.Url);
        Assert.Equal(BrowserData.StatusDownloading, item.Status);
        Assert.Equal(25, item.ProgressPercent, 1);
        bw.RenderDownloadsPanel();
        Wait(140);
        var drow = bw.DownloadsListRows!.Children.OfType<Border>().FirstOrDefault(b => (b.Tag as string) == "browser-download-row");
        Assert.NotNull(drow);
        Assert.Contains("solar-notes.zip", Joined(drow!));
        Assert.Contains("Downloading", Joined(drow!));
        Assert.Contains("25%", Joined(drow!));
        var prog = Descendants<Border>(drow!).FirstOrDefault(b => (b.Tag as string) == "browser-download-progress");
        Assert.NotNull(prog);
        Assert.Equal(55, prog!.Width, 0.5); // 220 × 25 %
        Assert.NotNull(Buttons(drow!).FirstOrDefault(b => (b.Tag as string) == "browser-download-open"));
        Assert.NotNull(Buttons(drow!).FirstOrDefault(b => (b.Tag as string) == "browser-download-folder"));
        Assert.NotNull(Buttons(drow!).FirstOrDefault(b => (b.Tag as string) == "browser-download-remove"));

        // progress → completed (100 %) then Open / Folder / Remove actions
        bw.View.HandleDownloadEvent(new WebDownloadItem { Id = "web-dl-1", Url = dlUrl, FileName = "solar-notes.zip", FilePath = "/tmp/solar-notes.zip", TotalBytes = 2000, ReceivedBytes = 2000, Completed = true });
        Wait(160);
        Assert.Equal(BrowserData.StatusCompleted, win.Sh.Data.BrowserDownloads[0].Status);
        bw.RenderDownloadsPanel();
        Wait(120);
        Assert.Contains("Completed", Joined(bw.DownloadsListRows!.Children.OfType<Border>().First()));
        bw.OpenDownloadFile(item);
        Assert.Equal("open:/tmp/solar-notes.zip", bw.LastDownloadAction);
        bw.OpenDownloadFolder(item);
        Assert.Equal("folder:/tmp/solar-notes.zip", bw.LastDownloadAction);
        Assert.True(bw.RemoveDownload(item.Id));
        Wait(120);
        Assert.Empty(win.Sh.Data.BrowserDownloads);

        // Ask flow (Downloads permission = Ask): Allow / Deny card
        bw.View.HandleDownloadEvent(new WebDownloadItem { Ask = true, Url = dlUrl, FileName = "approved.zip" });
        Wait(180);
        Assert.True(bw.View.DownloadAskPending);
        Assert.Equal("browser-download-ask-card", bw.View.DownloadAskCard.Tag as string);
        Assert.NotNull(Descendants<Button>(bw.View.DownloadAskCard).FirstOrDefault(b => (b.Tag as string) == "browser-download-allow"));
        Assert.NotNull(Descendants<Button>(bw.View.DownloadAskCard).FirstOrDefault(b => (b.Tag as string) == "browser-download-deny"));
        bw.View.AllowPendingDownload();
        Wait(120);
        Assert.False(bw.View.DownloadAskPending);
        bw.View.HandleDownloadEvent(new WebDownloadItem { Ask = true, Url = dlUrl, FileName = "denied.zip" });
        Wait(120);
        bw.View.DenyPendingDownload();
        Wait(160);
        Assert.False(bw.View.DownloadAskPending);
        var denied = win.Sh.Data.BrowserDownloads.FirstOrDefault(d => d.FileName == "denied.zip");
        Assert.NotNull(denied);
        Assert.Equal(BrowserData.StatusCanceled, denied!.Status);
        Assert.Equal("Denied", denied.Error);

        // Clear completed (remove the earlier downloading/canceled rows first)
        foreach (var old in win.Sh.Data.BrowserDownloads.ToList()) bw.RemoveDownload(old.Id);
        Wait(120);
        bw.View.RecordDownload(dlUrl, "one.zip", "/tmp/one.zip", 100, 100, BrowserData.StatusCompleted);
        bw.View.RecordDownload(dlUrl, "two.zip", "/tmp/two.zip", 100, 100, BrowserData.StatusCompleted);
        Wait(160);
        Assert.True(bw.ClearCompletedDownloads() >= 2);
        Assert.Empty(win.Sh.Data.BrowserDownloads);
        bw.TriggerShortcut(Key.Escape);
        Wait(120);
        Assert.False(bw.DownloadsPanelOpen);

        // ---- Find in Page bar (Ctrl+F)
        bw.View.ShowSeededPage(Page("https://reader.example/sample", "Sample Reader Page",
            "Alpha paragraph text. Beta target word here. Gamma target again."));
        Wait(260);
        Assert.True(bw.TriggerShortcut(Key.F, KeyModifiers.Control));
        Wait(240);
        Assert.True(bw.View.FindBarVisible);
        Assert.Equal("browser-find-bar", bw.View.FindBarControl.Tag as string);
        Assert.Equal("browser-find-input", bw.View.FindInput.Tag as string);
        Assert.Equal("browser-find-count", bw.View.FindCountLabel.Tag as string);
        bw.View.FindInput.Text = "target";
        Wait(260);
        Assert.Equal("target", bw.View.FindQuery);
        Assert.Equal(2, bw.View.FindMatchCount);
        Assert.Equal(1, bw.View.FindActiveMatch);
        Assert.Equal("1/2", bw.View.FindCountLabel.Text);
        bw.View.FindNext();
        Wait(120);
        Assert.Equal(2, bw.View.FindActiveMatch);
        Assert.Equal("2/2", bw.View.FindCountLabel.Text);
        bw.View.FindPrevious();
        Wait(120);
        Assert.Equal(1, bw.View.FindActiveMatch);
        bw.View.FindInput.Text = "zzz-nothing";
        Wait(200);
        Assert.Equal(0, bw.View.FindMatchCount);
        Assert.Equal("No results", bw.View.FindCountLabel.Text);
        bw.View.FindInput.Text = "target";
        Wait(200);
        bw.TriggerShortcut(Key.Escape);
        Wait(120);
        Assert.False(bw.View.FindBarVisible);
        Assert.True(win.BrowserOpen); // Escape closed the find bar only, not the window

        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 5. overflow ⋯ menu + print/devtools/fullscreen/copy/external/settings */

    [AvaloniaFact]
    public void BrowserWindow_OverflowMenu_ExposesAllBrowserCommands_Print_DevTools_Fullscreen_Copy_External_Settings()
    {
        Seen();
        var win = ShowWindow();
        var bw = OpenSeeded(win, "https://example.com/menu", "Menu Page");
        var bv = bw.View;

        Assert.Equal("browser-menu-btn", bv.MenuButton.Tag as string);
        Assert.False(bw.MenuOpen);
        bw.ToggleBrowserMenu(bv.MenuButton);
        Wait(300);
        Assert.True(bw.MenuOpen);
        var menu = bw.MenuContent!;
        Assert.Equal("browser-menu", menu.Tag as string);
        var tags = Descendants<Control>(menu).Select(b => b.Tag as string).Where(t => t != null && t.StartsWith("browser-menu-")).Distinct().ToList();
        foreach (var expected in new[]
                 {
                     "browser-menu-new-tab", "browser-menu-new-private-tab", "browser-menu-bookmarks-bar", "browser-menu-history",
                     "browser-menu-downloads", "browser-menu-find", "browser-menu-print", "browser-menu-zoom-out",
                     "browser-menu-zoom-reset", "browser-menu-zoom-in", "browser-menu-fullscreen", "browser-menu-copy-url",
                     "browser-menu-open-external", "browser-menu-devtools", "browser-menu-settings",
                 })
            Assert.Contains(expected, tags);
        var labels = Joined(menu);
        foreach (var label in new[] { "New Tab", "New Private Tab", "Bookmarks Bar", "History", "Downloads", "Find in Page", "Print", "Zoom", "100%", "Fullscreen", "Copy URL", "Open Externally", "DevTools", "Browser Settings" })
            Assert.Contains(label, labels);

        // menu zoom + / − and reset update the live zoom
        var zoomIn = Descendants<Button>(menu).First(b => (b.Tag as string) == "browser-menu-zoom-in");
        Click(bw, zoomIn);
        Wait(260);
        Assert.Equal(110, bw.View.ZoomPercent);
        Assert.True(bw.MenuOpen); // menu stays open, rebuilt with the new zoom value
        Assert.Contains("110%", Joined(bw.MenuContent!));
        var zoomReset = Descendants<Border>(bw.MenuContent!).First(b => (b.Tag as string) == "browser-menu-zoom-reset");
        Click(bw, zoomReset);
        Wait(260);
        Assert.Equal(100, bw.View.ZoomPercent);
        // New Tab from the menu
        var newTabRow = Descendants<Border>(bw.MenuContent!).First(b => (b.Tag as string) == "browser-menu-new-tab");
        Click(bw, newTabRow);
        Wait(320);
        Assert.False(bw.MenuOpen);
        Assert.Equal(2, bw.TabCount);
        bw.SwitchTab(0);
        Wait(200);

        // Print (Ctrl+P) · DevTools (F12) · Fullscreen (F11) · Copy URL · Open Externally
        Assert.True(bw.TriggerShortcut(Key.P, KeyModifiers.Control));
        Wait(100);
        Assert.Equal(1, bw.View.PrintRequestCount);
        Assert.True(bw.TriggerShortcut(Key.F12));
        Wait(100);
        Assert.Equal(1, bw.View.DevToolsRequestCount);
        Assert.True(bw.TriggerShortcut(Key.F11));
        Wait(160);
        Assert.Equal(WindowState.FullScreen, bw.WindowState);
        Assert.True(bw.FullScreenActive);
        Assert.True(bw.TriggerShortcut(Key.F11));
        Wait(160);
        Assert.Equal(WindowState.Normal, bw.WindowState);

        bw.ToggleBrowserMenu(bw.View.MenuButton);
        Wait(220);
        var copyRow = Descendants<Border>(bw.MenuContent!).First(b => (b.Tag as string) == "browser-menu-copy-url");
        Click(bw, copyRow);
        Wait(180);
        Assert.Equal(1, bw.View.CopyUrlCount);
        Assert.Equal("https://example.com/menu", bw.View.LastCopiedUrl);
        bw.View.OpenExternal();
        Assert.Equal(1, bw.View.OpenExternalCount);
        bw.ToggleBrowserMenu(bw.View.MenuButton);
        Wait(220);
        var devRow = Descendants<Border>(bw.MenuContent!).First(b => (b.Tag as string) == "browser-menu-devtools");
        Click(bw, devRow);
        Wait(160);
        Assert.Equal(2, bw.View.DevToolsRequestCount);

        // Browser Settings → Settings → Browser page of the main window
        bw.ToggleBrowserMenu(bw.View.MenuButton);
        Wait(240);
        var settingsRow = Descendants<Border>(bw.MenuContent!).First(b => (b.Tag as string) == "browser-menu-settings");
        Click(bw, settingsRow);
        Wait(520);
        Assert.False(bw.MenuOpen);
        Assert.Equal("settings", win.Sh.Workspace);
        var sv = win.ViewAs<SettingsView>("settings")!;
        Assert.Equal("browser", sv.CurrentPage);

        // Escape closes the menu without closing the window
        bw.ToggleBrowserMenu(bw.View.MenuButton);
        Wait(220);
        Assert.True(bw.MenuOpen);
        Assert.True(bw.TriggerShortcut(Key.Escape));
        Wait(160);
        Assert.False(bw.MenuOpen);
        Assert.True(win.BrowserOpen);

        // source guarantees: WebView2 hooks + real-browser shortcuts
        var bvw = Source("src/Solar.Desktop/Views/BrowserView.cs");
        foreach (var token in new[] { "OpenFindBar", "PrintPage", "OpenDevTools", "CopyUrl", "OpenExternal", "SiteInfoOpen", "browser-site-info-popover", "browser-omnibox-suggestions", "browser-zoom-pill", "browser-bookmark-btn", "browser-menu-btn", "browser-start-page", "browser-find-bar", "browser-private-pill" })
            Assert.Contains(token, bvw);
        var wv = Source("src/Solar.Desktop/Views/WebView2Host.cs");
        foreach (var token in new[] { "core.DownloadStarting", "OnDownloadStarting", "AreDevToolsEnabled = true", "ShowPrintUI", "OpenDevToolsWindow", "AcceleratorKeyPressed", "NewWindowRequested", "ZoomFactor" })
            Assert.Contains(token, wv);
        var bws = Source("src/Solar.Desktop/Views/BrowserWindow.cs");
        foreach (var token in new[] { "browser-tab-strip", "browser-new-tab-btn", "browser-menu-history", "browser-menu-downloads", "browser-menu-find", "browser-menu-devtools", "browser-menu-settings", "IsMiddleButtonPressed", "Key.F12", "Key.F11", "Key.OemPlus", "Key.OemMinus", "browser-history-panel", "browser-downloads-panel" })
            Assert.Contains(token, bws);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 6. New Tab start page + private start page */

    [AvaloniaFact]
    public void BrowserWindow_NewTabStartPage_QuickSearch_Bookmarks_RecentSites_AndPrivateStartPage()
    {
        Seen();
        var win = ShowWindow();
        var bw = OpenSeeded(win, "https://example.com/start", "Start Sample");

        // seed one bookmark + two recent visits for the start page
        BrowserData.AddBookmark(win.Sh.Data, "https://news.example/", "News Daily");
        BrowserData.AddBookmark(win.Sh.Data, "https://docs.example/guide", "Docs Guide");
        BrowserData.LogHistory(win.Sh.Data, "https://recent.example/page", "Recent Site", at: DateTime.Now);
        bw.View.RefreshBookmarksBar();

        var tab = bw.NewTab();
        Wait(380);
        Assert.True(tab.View.IsStartPage);
        Assert.True(bw.View.IsStartPage);
        var sp = bw.View.StartPageControl;
        Assert.NotNull(sp);
        Assert.Equal("browser-start-page", sp!.Tag as string);
        var joined = Joined(sp);
        Assert.Contains("Solar New Tab", joined);
        Assert.Contains("Bookmarks", joined);
        Assert.Contains("Recent sites", joined);
        Assert.Contains("News Daily", joined);
        Assert.Contains("Docs Guide", joined);
        Assert.Contains("Recent Site", joined);
        var search = bw.View.StartSearchBox;
        Assert.NotNull(search);
        Assert.Equal("browser-start-search", search!.Tag as string);
        Assert.NotNull(Descendants<WrapPanel>(sp).FirstOrDefault(b => (b.Tag as string) == "browser-start-bookmarks"));
        Assert.NotNull(Descendants<WrapPanel>(sp).FirstOrDefault(b => (b.Tag as string) == "browser-start-recent"));
        // tiles are clickable shortcut borders
        var tiles = Descendants<Border>(sp).Where(b => (b.Tag as string) == "browser-start-bookmark").ToList();
        Assert.Equal(2, tiles.Count);
        Assert.NotEmpty(Descendants<Border>(sp).Where(b => (b.Tag as string) == "browser-start-recent-site"));
        // quick search box navigates on Enter
        search.Text = "https://search.example/query";
        search.RaiseEvent(new KeyEventArgs { RoutedEvent = InputElement.KeyDownEvent, Key = Key.Enter });
        bw.View.Stop(); // no real network in tests
        Wait(220);
        Assert.False(bw.View.IsStartPage);
        Assert.StartsWith("https://search.example/query", bw.View.UrlBar.Text);
        Assert.Null(bw.View.StartPageControl);

        // Home (no configured home URL) returns to the calm New Tab start page
        Assert.Equal("browser-home-btn", bw.View.HomeButton.Tag as string);
        bw.View.GoHome();
        Wait(320);
        Assert.True(bw.View.IsStartPage);
        Assert.NotNull(bw.View.StartPageControl);

        // Private tab start page: purple pill + private note, recent sites hidden, no history saved
        var ptab = bw.NewPrivateTab();
        Wait(340);
        var psp = bw.View.StartPageControl;
        Assert.NotNull(psp);
        Assert.Contains("Private tab", Joined(psp!));
        Assert.NotNull(Descendants<Border>(psp!).FirstOrDefault(b => (b.Tag as string) == "browser-start-private-pill"));
        Assert.Null(Descendants<WrapPanel>(psp!).FirstOrDefault(b => (b.Tag as string) == "browser-start-recent"));
        Assert.True(bw.View.PrivatePill.IsVisible);
        var before = win.Sh.Data.BrowserHistory.Count;
        bw.View.OpenOfficial("https://example.com/private-visit");
        bw.View.Stop(); // no real network in tests
        Wait(200);
        Assert.Equal(before, win.Sh.Data.BrowserHistory.Count);

        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 7. packaging + version 6.1.0 */

    [Fact]
    public void Packaging_PayloadMatchesPublishedFolder_1To1_DepsMatchesPayload_RtManifest_And_Version_5_7_0()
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

        // ---- version 6.1.0 everywhere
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
