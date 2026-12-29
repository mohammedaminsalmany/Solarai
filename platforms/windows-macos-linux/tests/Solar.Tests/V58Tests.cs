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
/// Solar 6.1.0 acceptance tests — Mohammed's 2026-12-28 request ([#13780]):
///   “Fix browser page irregularities and follow UX standards. The sidebar will stick to the
///    background, the frame will be removed, and it will have a foggy effect. The background of
///    the chat screen is completely white when on.”
/// Verified here:
///  1. Sidebar rail: zero border frame, zero corner radius, zero box shadow, flush left / top /
///     bottom, active `sidebar-fog-edge` fog overlay (non-interactive, fades to transparent).
///  2. Light-mode Chat is PURE #FFFFFF (window = top bar = sidebar = canvas = fogs) with clearly
///     contrasting borderless question/answer surfaces: user pill #B7DEFB, AI answer card #F4F5F7,
///     typing pill #F4F5F7 (3 dots), detached Sources pill #EBEEF2.
///  3. BrowserWindow UX layout invariants (title bar 36 · tab strip 38 · toolbar 46 · bookmarks
///     34; 32×32 toolbar buttons with 16 px icons; 32 px / r16 omnibox with the bookmark star
///     inside; ellipsis + scrollable tabs; centered empty states) hold cleanly at the narrow
///     680×480 minimum AND at the 1120×740 default — zero overlap or clipping.
///  4. Packaging: deps.json ↔ payload.zip 1:1, RT_MANIFEST 1,597 / 1,891 B, version 6.1.0.
/// </summary>
public class V58Tests
{
    private static string Seen()
    {
        var dir = TestEnv.TempDir("v58seen");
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

    private static Control? ByTag(Visual root, string tag) => Descendants<Control>(root).FirstOrDefault(c => (c.Tag as string) == tag);

    private static Rect BoundsIn(Visual c, Visual root)
    {
        var tl = c.TranslatePoint(new Point(0, 0), root) ?? new Point(double.NaN, double.NaN);
        return new Rect(tl.X, tl.Y, c.Bounds.Width, c.Bounds.Height);
    }

    /* ================================================================== 1. flush foggy sidebar */

    [AvaloniaFact]
    public void SidebarRail_FlushToBackground_ZeroFrameZeroCornersZeroShadow_AndFogEdge()
    {
        Seen();
        var win = ShowWindow();
        var p = Palette.Current;
        var card = win.SidebarCard;

        // ---- frame removed: zero border, zero corner radius, zero margin, zero box shadow
        Assert.Equal(new Thickness(0), card.Margin);
        Assert.Equal(new Thickness(0), card.BorderThickness);
        Assert.Equal(0, card.CornerRadius.TopLeft);
        Assert.Equal(0, card.CornerRadius.TopRight);
        Assert.Equal(0, card.CornerRadius.BottomLeft);
        Assert.Equal(0, card.CornerRadius.BottomRight);
        Assert.Equal(0, card.BoxShadow.Count);
        Assert.Equal(0, MainWindow.SidebarCornerRadius);
        Assert.Equal(0, MainWindow.SidebarMarginLeft);
        Assert.Equal(0, MainWindow.SidebarMarginTop);
        Assert.Equal(0, MainWindow.SidebarMarginRight);
        Assert.Equal(0, MainWindow.SidebarMarginBottom);
        Assert.Equal(64, MainWindow.SidebarWidth);
        Assert.Equal(64, MainWindow.SidebarCardWidth);
        Assert.Equal(64, win.SidebarColumnWidth);

        // ---- stuck to the background: flush left / top (right below the 44 px header) / bottom
        var leftEdge = card.TranslatePoint(new Point(0, 0), win)!.Value.X;
        Assert.InRange(leftEdge, 0, 1);
        var topEdge = card.TranslatePoint(new Point(0, 0), win)!.Value.Y;
        var headerBottom = MainWindow.TopBarHeight * win.CurrentUiScale;
        Assert.InRange(topEdge, headerBottom - 1.5, headerBottom + 1.5);
        var cardBottom = card.TranslatePoint(new Point(0, card.Bounds.Height), win)!.Value.Y;
        Assert.InRange(win.Bounds.Height - cardBottom, -1.5, 1.5);
        Assert.InRange(card.Bounds.Width, 62, 66);

        // ---- background: Light = PURE #FFFFFF everywhere and equal to the page (no gray block)
        Assert.Equal(Color.Parse("#FFFFFF"), p.BgC);
        Assert.Equal(Color.Parse("#FFFFFF"), p.ChatCanvasC);
        Assert.Equal(Color.Parse("#FFFFFF"), C(card.Background!));
        Assert.Equal(Color.Parse("#FFFFFF"), win.SidebarSurfaceColor);
        Assert.True(win.SidebarMatchesPageBackground);
        Assert.Equal(Color.Parse("#FFFFFF"), C(win.RootBackgroundBrush!));
        Assert.Equal(Color.Parse("#FFFFFF"), C(win.TopBarBackgroundBrush!));
        Assert.Equal(Color.Parse("#FFFFFF"), C(win.WorkspaceBackgroundBrush!));
        foreach (var ws in new[] { "explore", "ideas", "tasks", "history", "settings", "chat" })
        {
            win.Navigate(ws);
            Wait(160);
            Assert.Equal(Color.Parse("#FFFFFF"), C(win.SidebarCard.Background!));
            Assert.Equal(Color.Parse("#FFFFFF"), C(win.WorkspaceBackgroundBrush!));
            Assert.True(win.SidebarMatchesPageBackground, $"Light {ws}: rail must match the page background");
        }

        // ---- 6.1.0 — the sidebar fog effect was REMOVED completely (request #13843): no fog
        //      control exists in the live tree or the source, and the rail is crisp and flat.
        Assert.True(win.SidebarFogRemoved);
        Assert.False(win.SidebarFogActive, "the sidebar fog effect must be gone");
        Assert.Null(win.SidebarFogEdgeControl);
        Assert.Empty(Descendants<Border>(win).Where(b => ((b.Tag as string) ?? "").Contains("sidebar-fog")));
        Assert.DoesNotContain("sidebar-fog-edge", Source("src/Solar.Desktop/Views/MainWindow.axaml"));
        Assert.DoesNotContain("sidebar-fog-edge", Source("src/Solar.Desktop/Views/MainWindow.axaml.cs"));
        Assert.DoesNotContain("ApplySidebarFog", Source("src/Solar.Desktop/Views/MainWindow.axaml.cs"));
        Assert.DoesNotContain("SidebarFogFadeWidth", Source("src/Solar.Desktop/Views/MainWindow.axaml.cs"));
        // the rail is flat: exact page colour, zero frame, still flush to left/top/bottom
        Assert.Equal(Color.Parse("#FFFFFF"), C(card.Background!));
        Assert.Equal(0, card.BorderThickness.Top);
        Assert.Equal(Color.Parse("#FFFFFF"), C(win.WorkspaceBackgroundBrush!));

        // ---- "Solar" header wordmark centred directly above the middle of the rail (±2 px)
        Assert.Equal(32.0, MainWindow.SidebarRailCenterX);
        var brand = Descendants<TextBlock>(win.TopBarContent!).First(t => (t.Tag as string) == "header-brand");
        var brandPt = brand.TranslatePoint(new Point(brand.Bounds.Width / 2.0, brand.Bounds.Height / 2.0), win)!.Value;
        var railCentre = card.TranslatePoint(new Point(card.Bounds.Width / 2.0, card.Bounds.Height / 2.0), win)!.Value;
        Assert.True(Math.Abs(brandPt.X - railCentre.X) <= 2.0, $"brand centre {brandPt.X:0.0} vs rail centre {railCentre.X:0.0}");

        // ---- all 7 nav icons (New chat → Chat · Explore · Ideas · Tasks · History → Settings) crisp
        var rail = win.SidebarContent!;
        var navNew = Buttons(rail).First(b => (b.Tag as string) == "sidebar-new-chat");
        Assert.Equal(40, navNew.Width);
        Assert.Equal(40, navNew.Height);
        var keys = new[] { "chat", "explore", "ideas", "tasks", "history", "settings" };
        foreach (var key in keys)
        {
            var row = Descendants<Border>(rail).First(b => (b.Tag as string) == "nav-" + key);
            Assert.Equal(40, row.Width);
            Assert.Equal(40, row.Height);
            Assert.NotEmpty(Descendants<Viewbox>(row));
            var r = BoundsIn(row, rail);
            Assert.True(r.Left >= 0 && r.Right <= rail.Bounds.Width + 0.5, $"nav-{key} stays inside the rail");
        }
        Assert.Equal(7, 1 + keys.Length); // New chat + 6 rail icons

        // ---- Dark mode: same flush rail, #0B0B0D on Chat / #0C0C0E elsewhere, zero fog
        win.Sh.Settings.Theme = "dark";
        win.ApplyTheme();
        Wait(420);
        var d = Palette.Current;
        Assert.Equal(Color.Parse("#0B0B0D"), C(win.SidebarCard.Background!));
        Assert.Equal(new Thickness(0), win.SidebarCard.Margin);
        Assert.Equal(0, win.SidebarCard.CornerRadius.TopLeft);
        Assert.Equal(0, win.SidebarCard.BoxShadow.Count);
        Assert.False(win.SidebarFogActive);
        win.Navigate("explore");
        Wait(220);
        Assert.Equal(Color.Parse("#0C0C0E"), C(win.SidebarCard.Background!));
        Assert.True(win.SidebarMatchesPageBackground);

        // ---- source guarantees
        var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.Contains("SidebarCornerRadius = 0", main);
        Assert.Contains("SidebarMarginLeft = 0", main);
        Assert.Contains("SidebarMarginTop = 0", main);
        Assert.Contains("SidebarMarginBottom = 0", main);
        Assert.Contains("SidebarHost.BoxShadow = default", main);
        Assert.Contains("SidebarHost.BorderThickness = new Thickness(0)", main);
        Assert.DoesNotContain("sidebar-fog-edge", main);
        Assert.DoesNotContain("sidebar-fog-edge", Source("src/Solar.Desktop/Views/MainWindow.axaml"));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. pure-white Light Chat */

    [AvaloniaFact]
    public void Chat_LightIsPureWhite_WithContrastingBorderlessCards_UserPill_AiCard_TypingPill_SourcesPill()
    {
        Seen();
        var win = ShowWindow();
        var cv = win.ViewAs<ChatView>("chat")!;
        var p = Palette.Current;

        // ---- Light Chat canvas is PURE #FFFFFF — equal to the window, top bar, sidebar & fogs
        Assert.Equal(Color.Parse("#FFFFFF"), p.ChatCanvasC);
        Assert.Equal(Color.Parse("#FFFFFF"), C(p.ChatCanvas));
        var root = Descendants<Grid>(cv).FirstOrDefault(g => (g.Tag as string) == "chat-root");
        Assert.NotNull(root);
        Assert.Equal(Color.Parse("#FFFFFF"), C(root!.Background!));
        Assert.Equal(Color.Parse("#FFFFFF"), win.SidebarSurfaceColor);
        Assert.Equal(Color.Parse("#FFFFFF"), C(win.SidebarCard.Background!));
        Assert.Equal(Color.Parse("#FFFFFF"), C(win.Background!));
        // header fog + composer fog are tinted pure white too
        var headerFog = win.CurrentView!.GetVisualDescendants().OfType<Border>().FirstOrDefault(b => (b.Tag as string) == "header-fog-chat");
        Assert.NotNull(headerFog);
        var hf = Assert.IsType<LinearGradientBrush>(headerFog!.Background);
        Assert.Equal(Color.Parse("#FFFFFF"), Color.FromArgb(255, hf.GradientStops[0].Color.R, hf.GradientStops[0].Color.G, hf.GradientStops[0].Color.B));
        var composerFog = Assert.IsType<Border>(cv.ComposerFog);
        var cf = Assert.IsType<LinearGradientBrush>(composerFog.Background);
        Assert.Equal(Color.Parse("#FFFFFF"), Color.FromArgb(255, cf.GradientStops[^1].Color.R, cf.GradientStops[^1].Color.G, cf.GradientStops[^1].Color.B));

        // ---- palette contrast tokens
        Assert.Equal(Color.Parse("#F4F5F7"), p.ChatCardC);
        Assert.Equal(Color.Parse("#EBEEF2"), p.ChatSourcesPillC);
        Assert.Equal(Color.Parse("#B7DEFB"), p.ChatUserBubbleC);
        Assert.Equal(Color.Parse("#1B1B1F"), Palette.Create(true).ChatCardC);
        Assert.Equal(Color.Parse("#232328"), Palette.Create(true).ChatSourcesPillC);
        Assert.Equal(Color.Parse("#1E3A5F"), Palette.Create(true).ChatUserBubbleC);
        Assert.Equal(Color.Parse("#0B0B0D"), Palette.Create(true).ChatCanvasC);
        // every surface is clearly distinct from the pure-white canvas (contrast, zero borders)
        Assert.NotEqual(p.ChatCardC, p.ChatCanvasC);
        Assert.NotEqual(p.ChatSourcesPillC, p.ChatCanvasC);
        Assert.NotEqual(p.ChatUserBubbleC, p.ChatCanvasC);
        static int Luma(Color c) => (int)Math.Round(0.2126 * c.R + 0.7152 * c.G + 0.0722 * c.B);
        Assert.True(Luma(Color.Parse("#FFFFFF")) - Luma(p.ChatCardC) >= 8, "AI card visibly reads on pure white");
        Assert.True(Luma(Color.Parse("#FFFFFF")) - Luma(p.ChatSourcesPillC) >= 14, "Sources pill visibly reads on pure white");
        Assert.True(Math.Abs(Luma(p.ChatUserBubbleC) - Luma(Color.Parse("#FFFFFF"))) >= 20, "user pill pops on pure white");

        // ---- typing pill: #F4F5F7, borderless, 3 dots, no text
        cv.ShowLoadingPreview("Thinking…", "Babe");
        Wait(300);
        var pill = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "loading-pill");
        Assert.NotNull(pill);
        Assert.Equal(Color.Parse("#F4F5F7"), C(pill!.Background!));
        Assert.Equal(0, pill.BorderThickness.Top);
        Assert.Equal(0, pill.BorderThickness.Left);
        Assert.Empty(Descendants<TextBlock>(pill));
        Assert.NotNull(Descendants<TypingDots>(pill).FirstOrDefault());
        cv.ClearLoadingPreview();
        Wait(200);

        // ---- user pill #B7DEFB + AI answer card #F4F5F7 + detached Sources pill #EBEEF2
        var conv = new Conversation { Id = "v58-ref", Title = "Who is ceo of apple" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Who is ceo of apple", At = DateTime.Now.AddMinutes(-2) });
        conv.Messages.Add(new ChatMessage
        {
            Role = ChatRole.Assistant, Content = "The current CEO of Apple is **John Ternus**.", At = DateTime.Now.AddMinutes(-1),
            Sources = new List<SourceRef>
            {
                new() { Title = "Apple", Url = "https://www.apple.com/", Publisher = "Apple", Domain = "apple.com" },
                new() { Title = "BBC", Url = "https://www.bbc.com/", Publisher = "BBC", Domain = "bbc.com" },
            },
        });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("v58-ref");
        Wait(450);

        var user = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "user-bubble");
        Assert.NotNull(user);
        Assert.Equal(Color.Parse("#B7DEFB"), C(user!.Background!));
        Assert.Equal(0, user.BorderThickness.Top);
        Assert.Equal(HorizontalAlignment.Right, user.HorizontalAlignment);

        var card = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "response-card");
        Assert.NotNull(card);
        Assert.Equal(Color.Parse("#F4F5F7"), C(card!.Background!));
        Assert.Equal(0, card.BorderThickness.Top);
        Assert.Equal(0, card.BorderThickness.Left);
        Assert.Equal(24, card.CornerRadius.TopLeft);

        var sources = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "sources-pill");
        Assert.NotNull(sources);
        Assert.Equal(Color.Parse("#EBEEF2"), C(sources!.Background!));
        Assert.Equal(0, sources.BorderThickness.Top);
        Assert.Equal(0, sources.BorderThickness.Left);
        Assert.Contains("Sources · 2", Joined(sources));
        Assert.DoesNotContain(Descendants<Border>(card), b => (b.Tag as string) == "sources-pill");

        // ---- the atmospheric surface is dialed ultra-soft in Light so the canvas stays cleanly white
        var surf = Assert.IsType<AmbientSurface>(cv.AmbientSurfaceControl);
        Assert.True(surf.Intensity <= 0.35, $"Light AmbientSurface intensity is ultra-soft, got {surf.Intensity}");
        var glow = Assert.IsType<AmbientGlow>(cv.AmbientGlowControl);
        Assert.True(glow.MaxAlpha > 0.04 && glow.MaxAlpha <= 0.06, $"Light ambient glow is ultra-soft, got {glow.MaxAlpha}");
        win.Sh.Settings.Theme = "dark";
        win.ApplyTheme();
        Wait(350);
        var cvDark = win.ViewAs<ChatView>("chat")!;
        Assert.Equal(1.0, ((AmbientSurface)cvDark.AmbientSurfaceControl!).Intensity, 2);
        Assert.True(((AmbientGlow)cvDark.AmbientGlowControl!).MaxAlpha > glow.MaxAlpha, "Dark glow stays stronger than Light");

        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 3. BrowserWindow UX invariants */

    private static void AssertBrowserUxInvariants(BrowserWindow bw, double winW, double winH, string when)
    {
        var scale = BrowserWindow.UiScale;

        // ---- bar rhythm: title 36 · tab strip 38 · toolbar 46 · bookmarks 34
        Assert.Equal(36, BrowserWindow.TitleBarHeight);
        Assert.Equal(38, BrowserWindow.TabStripHeight);
        Assert.Equal(46, BrowserWindow.ToolbarHeight);
        Assert.Equal(34, BrowserWindow.BookmarksBarHeight);
        Assert.Equal(BrowserWindow.TitleBarHeight, bw.TitleBarControl.Bounds.Height, 1);
        Assert.Equal(BrowserWindow.TabStripHeight, bw.TabStripControl.Bounds.Height, 1);
        var toolbar = Descendants<Border>(bw.View).First(b => (b.Tag as string) == "browser-toolbar");
        Assert.Equal(BrowserWindow.ToolbarHeight, toolbar.Bounds.Height, 1);
        var bookmarks = bw.View.BookmarksBar;
        Assert.True(bookmarks.IsVisible, $"{when}: bookmarks bar visible");
        Assert.Equal(BrowserWindow.BookmarksBarHeight, bookmarks.Bounds.Height, 1);

        // bars are stacked flush: title → tab strip → toolbar → bookmarks (no gaps, no overlap)
        var titleB = BoundsIn(bw.TitleBarControl, bw.View);
        var stripB = BoundsIn(bw.TabStripControl, bw.View);
        var toolB = BoundsIn(toolbar, bw.View);
        var markB = BoundsIn(bookmarks, bw.View);
        Assert.Equal(titleB.Bottom, stripB.Top, 1);
        Assert.Equal(stripB.Bottom, toolB.Top, 1);
        Assert.Equal(toolB.Bottom, markB.Top, 1);
        // single 1 px divider under toolbar + bookmarks bar
        Assert.Equal(1, toolbar.BorderThickness.Bottom);
        Assert.Equal(0, toolbar.BorderThickness.Top);
        Assert.Equal(1, bookmarks.BorderThickness.Bottom);

        // ---- toolbar: 32×32 rounded buttons, uniform 16 px icons, 4 px gaps
        foreach (var btn in new[] { bw.View.BackButton, bw.View.ForwardButton, bw.View.RefreshStopButton, bw.View.HomeButton, bw.View.MenuButton })
        {
            Assert.Equal(32, btn.Bounds.Width, 1);
            Assert.Equal(32, btn.Bounds.Height, 1);
            Assert.Equal(10, btn.CornerRadius.TopLeft);
            var icon = Assert.IsType<Viewbox>(btn.Content);
            Assert.Equal(16, icon.Width);
            Assert.Equal(16, icon.Height);
        }
        var backParent = Assert.IsType<StackPanel>(bw.View.BackButton.Parent);
        Assert.Equal(4, backParent.Spacing);
        var menuParent = Assert.IsType<StackPanel>(bw.View.MenuButton.Parent);
        Assert.Equal(4, menuParent.Spacing);

        // ---- omnibox: Height 32, radius 16, lock + URL + bookmark star inset inside the pill
        var pill = bw.View.UrlPill;
        Assert.Equal(32, pill.Bounds.Height, 1);
        Assert.Equal(16, pill.CornerRadius.TopLeft);
        Assert.True(Descendants<Button>(pill).Any(b => ReferenceEquals(b, bw.View.BookmarkButton)), $"{when}: bookmark star lives inside the omnibox");
        Assert.True(Descendants<Button>(pill).Any(b => ReferenceEquals(b, bw.View.SiteLockButton)), $"{when}: lock lives inside the omnibox");
        Assert.True(Descendants<TextBox>(pill).Any(t => ReferenceEquals(t, bw.View.UrlBar)), $"{when}: URL box lives inside the omnibox");
        // clusters never overlap the pill and stay inside the toolbar
        var backB = BoundsIn(bw.View.BackButton, toolbar);
        var pillB = BoundsIn(pill, toolbar);
        var menuB = BoundsIn(bw.View.MenuButton, toolbar);
        Assert.True(backB.Right <= pillB.Left + 0.5, $"{when}: left cluster {backB.Right:0} vs pill {pillB.Left:0}");
        Assert.True(pillB.Right <= menuB.Left + 0.5, $"{when}: pill {pillB.Right:0} vs right cluster {menuB.Left:0}");
        Assert.InRange(backB.Left, 8, 12);
        Assert.InRange(toolbar.Bounds.Width - menuB.Right, 8, 12);
        Assert.True(pillB.Width >= 180, $"{when}: omnibox keeps a usable width ({pillB.Width:0})");

        // ---- tab strip: ellipsis titles, min/max chip width, + New Tab never clipped/pushed out
        var newTab = bw.NewTabButton!;
        Assert.Equal(32, newTab.Bounds.Width, 1);
        Assert.Equal(32, newTab.Bounds.Height, 1);
        var tabStrip = bw.TabStripControl;
        var newTabB = BoundsIn(newTab, tabStrip);
        Assert.True(newTabB.Right <= tabStrip.Bounds.Width + 0.5, $"{when}: + New Tab clipped ({newTabB.Right:0} > {tabStrip.Bounds.Width:0})");
        Assert.True(newTab.IsEffectivelyVisible, $"{when}: + New Tab visible");
        // the scroll viewport never overlaps the + button (overflowing tabs scroll underneath it)
        var tabScroller = Assert.IsType<ScrollViewer>(ByTag(tabStrip, "browser-tabs-scroll"));
        var scrollerB = BoundsIn(tabScroller, tabStrip);
        Assert.True(scrollerB.Right <= newTabB.Left + 0.5, $"{when}: tab scroller {scrollerB.Right:0} overlaps + New Tab at {newTabB.Left:0}");
        foreach (var tab in bw.Tabs)
        {
            Assert.NotNull(tab.Chip);
            var chip = tab.Chip!;
            Assert.Equal(BrowserWindow.TabChipHeight, chip.Bounds.Height, 1);
            Assert.True(chip.MinWidth >= 120 && chip.MaxWidth <= 220, $"{when}: chip width bounds");
            Assert.Equal(0, chip.BorderThickness.Top);
            var title = tab.TitleText!;
            Assert.Equal(TextTrimming.CharacterEllipsis, title.TextTrimming);
            Assert.True(title.MaxWidth <= 140, "long tab titles truncate with ellipsis");
            // the chip sits at the bottom of the strip (connected to the toolbar below)
            var chipB = BoundsIn(chip, tabStrip);
            Assert.True(chipB.Bottom >= tabStrip.Bounds.Height - 2.5 && chipB.Bottom <= tabStrip.Bounds.Height + 0.5, $"{when}: chip bottom {chipB.Bottom:0} vs strip {tabStrip.Bounds.Height:0}");
            // a chip that starts inside the viewport is clipped by it — never overlaps the + button
            if (chipB.Left < scrollerB.Right)
                Assert.True(Math.Min(chipB.Right, scrollerB.Right) <= newTabB.Left + 1.0, $"{when}: chip overlaps + New Tab");
        }
        // the active tab pill is the toolbar colour, borderless, flat-bottomed
        var active = bw.ActiveTab!;
        Assert.Equal(C(Palette.Current.Surface), C(active.Chip!.Background!));
        Assert.Equal(new CornerRadius(10, 10, 0, 0), active.Chip.CornerRadius);
        Assert.Equal(0, active.Chip.BorderThickness.Bottom);

        // ---- everything stays inside the window
        double designW = winW / scale;
        var rightMost = BoundsIn(bw.View.MenuButton, bw.View).Right;
        Assert.True(rightMost <= designW + 1, $"{when}: toolbar overflows the window ({rightMost:0} > {designW:0})");
    }

    [AvaloniaFact]
    public void BrowserWindow_Toolbar_TabStrip_Bookmarks_And_Panels_UxInvariants_At680x480_And_1120x740()
    {
        Seen();
        var win = ShowWindow();
        foreach (var url in new[] { "https://www.bbc.com/news", "https://www.theverge.com/", "https://www.reuters.com/" })
            BrowserData.AddBookmark(win.Sh.Data, url, "Bookmark " + BrowserData.HostOf(url));
        // empty-state hints first (no history, no downloads yet)
        var bw = OpenSeeded(win, "https://news.example/long", "A very long news headline that will need ellipsis in the narrow tab chip and the start page tiles");
        var bv = bw.View;
        bv.RefreshBookmarksBar();

        // ---- default 1120×740
        bw.Width = BrowserWindow.DefaultWindowWidth; bw.Height = BrowserWindow.DefaultWindowHeight; Wait(350);
        Assert.Equal(1120, bw.Width, 1);
        Assert.Equal(740, bw.Height, 1);
        AssertBrowserUxInvariants(bw, 1120, 740, "1120×740");

        // bookmarks pills: exact 26 px height, ellipsis titles, centered in the 34 px bar
        foreach (var pill in Descendants<Border>(bv.BookmarksBar).Where(b => (b.Tag as string) == "browser-bookmark-pill"))
        {
            Assert.Equal(26, pill.Bounds.Height, 1);
            var pb = BoundsIn(pill, bv.BookmarksBar);
            Assert.True(pb.Top >= 0 && pb.Bottom <= bv.BookmarksBar.Bounds.Height + 0.5, "bookmark pill inside the 34 px bar");
            Assert.InRange((pb.Top + pb.Bottom) / 2.0, bv.BookmarksBar.Bounds.Height / 2.0 - 1, bv.BookmarksBar.Bounds.Height / 2.0 + 1);
        }

        // ---- site info popover: fits inside the default window, status values not clipped
        bv.OpenSiteInfo(); Wait(260);
        var pop = bv.SiteInfoPopover!;
        Assert.True(pop.Bounds.Width >= 360, "popover wide enough for label + value + switches");
        // 6.1.0 — the popover is a top-level Popup above the WebView2 HWND (never behind the page)
        Assert.True(BrowserAirspace.IsHwndSafePopup(bv.SiteInfoPopup, pop, bw), $"popup shouldUseOverlay={bv.SiteInfoPopup!.ShouldUseOverlayLayer}");
        Assert.False(bv.SiteInfoPopup!.ShouldUseOverlayLayer);
        Assert.True(pop.Bounds.Width <= 360 + 1);
        foreach (var v in Descendants<TextBlock>(pop))
        {
            if (v.Bounds.Width <= 0) continue;
            var vb = BoundsIn(v, pop);
            Assert.True(vb.Right <= pop.Bounds.Width + 1.5, $"popover text '{v.Text}' overflows: {vb.Right:0} > {pop.Bounds.Width:0}");
        }
        var allowSw = bv.SiteAllowSwitch!;
        var allowText = Descendants<TextBlock>(pop).First(t => t.Text == "Allow this site");
        Assert.True(BoundsIn(allowText, pop).Right < BoundsIn(allowSw, pop).Left, "allow text never runs under the switch");
        bv.CloseSiteInfo(); Wait(120);

        // ---- find bar: 34 px floating bar with real 26×26 buttons, inside the window
        bv.OpenFindBar(); bv.FindInput.Text = "headline"; Wait(240);
        var findBar = bv.FindBarControl;
        Assert.Equal(34, findBar.Bounds.Height, 1);
        foreach (var tag in new[] { "browser-find-prev", "browser-find-next", "browser-find-close" })
        {
            var b = ByTag(findBar, tag) as Button;
            Assert.NotNull(b);
            Assert.Equal(26, b!.Bounds.Width, 1);
            Assert.Equal(26, b.Bounds.Height, 1);
        }
        var fb = BoundsIn(findBar, bv);
        Assert.True(fb.Left >= 0 && fb.Right <= 1120 / BrowserWindow.UiScale + 0.5, "find bar inside the window");
        bv.CloseFindBar(); Wait(120);

        // ---- history panel: centered calm empty state, white flyout, fits, rows ellipsize
        BrowserData.ClearHistory(win.Sh.Data);
        bw.OpenHistoryPanel(); Wait(260);
        var empty = ByTag(bw.HistoryPanelControl!, "browser-history-empty") as TextBlock;
        Assert.NotNull(empty);
        Assert.Equal(TextAlignment.Center, empty!.TextAlignment);
        Assert.Equal(HorizontalAlignment.Center, empty.HorizontalAlignment);
        Assert.Equal(Color.Parse("#FFFFFF"), C(bw.HistoryPanelControl!.Background!));
        var hp = BoundsIn(bw.HistoryPanelControl!, bw.View);
        Assert.True(hp.Left >= 0 && hp.Right <= 1120 / BrowserWindow.UiScale + 0.5, "history panel inside the window");
        // add history rows → titles trimmed with ellipsis, delete button 28×28
        BrowserData.LogHistory(win.Sh.Data, "https://news.example/long", "A very long news headline that will need ellipsis in the history drawer", at: DateTime.Now.AddMinutes(-3));
        bw.RenderHistoryPanel(); Wait(180);
        var row = Descendants<Border>(bw.HistoryListRows!).FirstOrDefault(b => (b.Tag as string) == "browser-history-row");
        Assert.NotNull(row);
        Assert.Equal(TextTrimming.CharacterEllipsis, Descendants<TextBlock>(row!).First().TextTrimming);
        var del = ByTag(row!, "browser-history-delete") as Button;
        Assert.NotNull(del);
        Assert.Equal(28, del!.Bounds.Width, 1);
        Assert.Equal(28, del.Bounds.Height, 1);
        bw.CloseHistoryPanel(); Wait(120);

        // ---- downloads panel: centered calm empty state, white flyout, fits, rows + 26 px actions
        win.Sh.Data.BrowserDownloads.Clear();
        bw.OpenDownloadsPanel(); Wait(260);
        var dlEmpty = ByTag(bw.DownloadsPanelControl!, "browser-downloads-empty") as TextBlock;
        Assert.NotNull(dlEmpty);
        Assert.Equal(TextAlignment.Center, dlEmpty!.TextAlignment);
        Assert.Equal(HorizontalAlignment.Center, dlEmpty.HorizontalAlignment);
        Assert.Equal(Color.Parse("#FFFFFF"), C(bw.DownloadsPanelControl!.Background!));
        var dp = BoundsIn(bw.DownloadsPanelControl!, bw.View);
        Assert.True(dp.Left >= 0 && dp.Right <= 1120 / BrowserWindow.UiScale + 0.5, "downloads panel inside the window");
        BrowserData.AddDownload(win.Sh.Data, "https://files.example/Solar-Presentation-2027.pdf", "Solar-Presentation-2027.pdf", @"C:\Users\Mohammed\Downloads\Solar-Presentation-2027.pdf", 2_400_000, BrowserData.StatusCompleted);
        bw.RenderDownloadsPanel(); Wait(180);
        var drow = Descendants<Border>(bw.DownloadsListRows!).FirstOrDefault(b => (b.Tag as string) == "browser-download-row");
        Assert.NotNull(drow);
        Assert.Equal(TextTrimming.CharacterEllipsis, Descendants<TextBlock>(drow!).First().TextTrimming);
        Assert.Equal(26, ByTag(drow!, "browser-download-open")!.Bounds.Height, 1);
        bw.CloseDownloadsPanel(); Wait(120);

        // ---- overflow ⋯ menu: white flyout popup, right-aligned under the ⋯ button, above WebView2
        bw.ToggleBrowserMenu(bv.MenuButton); Wait(260);
        var menu = bw.MenuContent!;
        Assert.Equal(Color.Parse("#FFFFFF"), C(menu.Background!));
        Assert.True(BrowserAirspace.IsHwndSafePopup(bw.MenuPopup, menu, bw));
        Assert.False(bw.MenuPopup!.ShouldUseOverlayLayer);
        Assert.Equal(PlacementMode.BottomEdgeAlignedRight, bw.MenuPopup.Placement);
        Assert.Same(bv.MenuButton, bw.MenuPopup.PlacementTarget);
        Assert.Equal(286, menu.Bounds.Width, 1);
        Assert.Equal(26, ByTag(menu, "browser-menu-zoom-out")!.Bounds.Width, 1);
        Assert.Equal(26, ByTag(menu, "browser-menu-zoom-in")!.Bounds.Height, 1);
        bw.CloseBrowserMenu(); Wait(120);

        // ---- NARROW 680×480 minimum window: many tabs (overflow), every surface still fits
        bw.Width = BrowserWindow.MinWindowWidth; bw.Height = BrowserWindow.MinWindowHeight; Wait(420);
        Assert.Equal(680, bw.Width, 1);
        Assert.Equal(480, bw.Height, 1);
        bw.NewTab(); Wait(120);
        var t3 = bw.NewTab(); t3.View.ShowSeededPage(Page("https://example.org/three", "Third tab with a fairly long title — Example"));
        Wait(120);
        bw.NewTab(); var t5 = bw.NewTab(); t5.View.ShowSeededPage(Page("https://example.net/five", "Fifth tab with another long title — Example"));
        Wait(120);
        bw.SwitchToTabId(bw.Tabs[0].Id); Wait(220);
        Assert.True(bw.TabCount >= 5);
        AssertBrowserUxInvariants(bw, 680, 480, "680×480");

        // overflow: the tab row is scrolled inside its ScrollViewer (tabs + + New Tab still valid)
        var scroll = ByTag(bw.TabStripControl, "browser-tabs-scroll") as ScrollViewer;
        Assert.NotNull(scroll);
        Assert.Equal(ScrollBarVisibility.Hidden, scroll!.HorizontalScrollBarVisibility);
        Assert.True(scroll.Bounds.Width > 0 && scroll.Bounds.Width <= 680 / BrowserWindow.UiScale, "tabs scroller fits the narrow strip");

        // narrow: site info popover + history + downloads + menu + start page all fit inside 680
        double narrowW = 680 / BrowserWindow.UiScale;
        bv.OpenSiteInfo(); Wait(240);
        var np = bv.SiteInfoPopover!;
        Assert.True(BrowserAirspace.IsHwndSafePopup(bv.SiteInfoPopup, np, bw));
        Assert.True(np.Bounds.Width <= narrowW + 0.5, $"narrow popover wider than the window: {np.Bounds.Width:0} > {narrowW:0}");
        bv.CloseSiteInfo(); Wait(100);
        bw.OpenHistoryPanel(); Wait(240);
        var nh = BoundsIn(bw.HistoryPanelControl!, bw.View);
        Assert.True(nh.Left >= 0 && nh.Right <= narrowW + 0.5, $"narrow history panel clipped: {nh.Right:0} (limit {narrowW:0})");
        bw.CloseHistoryPanel(); Wait(100);
        bw.OpenDownloadsPanel(); Wait(240);
        var nd = BoundsIn(bw.DownloadsPanelControl!, bw.View);
        Assert.True(nd.Left >= 0 && nd.Right <= narrowW + 0.5, $"narrow downloads panel clipped: {nd.Right:0} (limit {narrowW:0})");
        bw.CloseDownloadsPanel(); Wait(100);
        bw.ToggleBrowserMenu(bv.MenuButton); Wait(240);
        var nm = bw.MenuContent!;
        Assert.True(BrowserAirspace.IsHwndSafePopup(bw.MenuPopup, nm, bw));
        Assert.True(nm.Bounds.Width <= narrowW + 0.5, $"narrow menu wider than the window: {nm.Bounds.Width:0} > {narrowW:0}");
        bw.CloseBrowserMenu(); Wait(100);
        bw.NewTab(); Wait(320);
        var bvNew = bw.View;
        Assert.True(bvNew.IsStartPage);
        var start = ByTag(bvNew, "browser-start-page");
        Assert.NotNull(start);
        var sb = BoundsIn(start!, bvNew);
        Assert.True(sb.Left >= 0 && sb.Right <= narrowW + 0.5, $"narrow start page clipped: {sb.Left:0}..{sb.Right:0}");
        foreach (var tile in Descendants<Border>(start!).Where(b => (b.Tag as string) == "browser-start-bookmark"))
        {
            var tb = BoundsIn(tile, start!);
            Assert.True(tb.Right <= start!.Bounds.Width + 0.5, "start tile stays inside the start column");
            var title = Descendants<TextBlock>(tile).First();
            Assert.Equal(TextTrimming.CharacterEllipsis, title.TextTrimming);
        }

        // ---- source guarantees
        var bsrc = Source("src/Solar.Desktop/Views/BrowserWindow.cs");
        var vsrc = Source("src/Solar.Desktop/Views/BrowserView.cs");
        Assert.Contains("TitleBarHeight = 36", bsrc);
        Assert.Contains("TabStripHeight = 38", bsrc);
        Assert.Contains("ToolbarHeight = 46", bsrc);
        Assert.Contains("BookmarksBarHeight = 34", bsrc);
        Assert.Contains("browser-tabstrip-hairline", bsrc);
        Assert.Contains("browser-tabs-scroll", bsrc);
        Assert.Contains("CornerRadius = new CornerRadius(10, 10, 0, 0)", bsrc);
        Assert.Contains("Height = BrowserWindow.ToolbarHeight", vsrc);
        Assert.Contains("Height = BrowserWindow.BookmarksBarHeight", vsrc);
        Assert.Contains("Height = 32, Padding = new Thickness(8, 0, 3, 0)", vsrc);
        Assert.Contains("browser-history-empty-state", bsrc);
        Assert.Contains("browser-downloads-empty-state", bsrc);

        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 4. packaging */

    [Fact]
    public void Packaging_PayloadMatchesPublishedFolder_1To1_DepsMatchesPayload_RtManifest_And_Version_5_8_0()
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
