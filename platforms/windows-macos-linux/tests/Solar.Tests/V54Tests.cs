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
using Solar.Core.Data;
using Solar.Core.Installer;
using Solar.Core.Models;
using Solar.Desktop.Services;
using Solar.Desktop.Theme;
using Solar.Desktop.Views;
using Solar.Setup.Views;
using Xunit;

namespace Solar.Tests;

/// <summary>
/// Solar 6.1.0 acceptance tests — Mohammed's 2026-12-28 requests ([#13521]):
///   “The history page should also have a layout similar to the exploration page. An attractive
///    motion logo is displayed when the software is run. The app installation process filling bar
///    fills up in a glitchy manner. It should fill up smoothly and slowly.”
/// Verified here:
///  1. HistoryView mirrors ExploreView's header architecture: “History” + concise subtitle on the
///     left, two round 42 × 42 icon-only soft-gray buttons (Search · Filter) on the right; the
///     search pill starts collapsed, expands & focuses, live-filters, and collapses on Escape / ×
///     / toggle; the filter button opens a borderless floating All · Pinned popup with a checkmark
///     on the active filter and a coral dot while filtered; header-fog-history stays active; cards
///     are borderless soft-gray equal-height Spotlight cards in a clean responsive grid.
///  2. LaunchLogoOverlay (pure compiled C#/Avalonia) renders cleanly in Light + Dark, animates
///     monotonically across t = 0.05 → 0.45 → 0.78 → 0.95 (ring sweep, glow, emblem, wordmark,
///     cross-fade), plays automatically on every launch and dismisses cleanly (IsVisible=false,
///     IsHitTestVisible=false) — first launch hands over to Welcome, later launches reveal Chat.
///  3. SmoothProgressAnimator + SetupWindow: strictly monotonic installer progress, bounded
///     per-tick delta (zero jumps/glitches), calm ≥ 4 s simulated full run, reaches 1.0 smoothly
///     before the Done screen.
///  4. Packaging: deps.json ↔ payload.zip 1:1 and RT_MANIFEST (1,597 B / 1,891 B) in both final PE
///     binaries and the carved payload.zip; version 6.1.0 everywhere.
/// </summary>
public class V54Tests
{
    private static string Seen()
    {
        var dir = TestEnv.TempDir("v54seen");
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
    private static Color ColorOf(IBrush b) => Assert.IsAssignableFrom<ISolidColorBrush>(b).Color;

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
            Thread.Sleep(20);
        }
        Dispatcher.UIThread.RunJobs();
        return cond();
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
        var pt = target.TranslatePoint(new Point(target.Bounds.Width / 2, target.Bounds.Height / 2), win);
        Assert.NotNull(pt);
        win.MouseMove(pt!.Value, RawInputModifiers.None);
        Wait(30);
        win.MouseDown(pt.Value, MouseButton.Left, RawInputModifiers.None);
        win.MouseUp(pt.Value, MouseButton.Left, RawInputModifiers.None);
        Wait(140);
    }

    private static Border FogOf(Visual view, string tag)
    {
        var fog = Descendants<Border>(view).FirstOrDefault(b => (b.Tag as string) == tag);
        Assert.True(fog is not null, $"missing fog {tag}");
        return fog!;
    }

    /* ================================================================== 1. History mirrors Explore */

    [AvaloniaFact]
    public void HistoryView_MirrorsExploreHeader_IconOnlySearchAndFilterPopup_HeaderFog_AndCleanGridLayout()
    {
        Seen();
        var win = ShowWindow();
        var now = new DateTime(2026, 12, 28, 12, 0, 0);
        var pinned = new Conversation { Id = "v54-pinned", Title = "Pinned Alpha", Pinned = true, UpdatedAt = now.AddMinutes(-40), CreatedAt = now.AddMinutes(-50) };
        pinned.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "hello pinned alpha", At = now.AddMinutes(-40) });
        pinned.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "reply alpha", At = now.AddMinutes(-39) });
        var newest = new Conversation { Id = "v54-new", Title = "Newest Bravo", UpdatedAt = now.AddMinutes(-5), CreatedAt = now.AddMinutes(-8) };
        newest.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "hello bravo", At = now.AddMinutes(-5) });
        var oldest = new Conversation { Id = "v54-old", Title = "Oldest Charlie", UpdatedAt = now.AddMinutes(-60), CreatedAt = now.AddMinutes(-70) };
        oldest.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "hello charlie", At = now.AddMinutes(-60) });
        oldest.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "reply charlie", At = now.AddMinutes(-59) });
        oldest.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "third", At = now.AddMinutes(-58) });
        win.Sh.Data.Conversations.Add(oldest);
        win.Sh.Data.Conversations.Add(newest);
        win.Sh.Data.Conversations.Add(pinned);
        // enough chats for the 2-column grid to overflow and scroll under the header fog
        for (int i = 0; i < 16; i++)
            win.Sh.Data.Conversations.Add(new Conversation { Id = "v54-bulk-" + i, Title = $"Bulk chat {i + 1}", UpdatedAt = now.AddMinutes(-10 - i), CreatedAt = now.AddMinutes(-20 - i) });

        win.Navigate("history");
        Wait(600);
        var hv = win.ViewAs<HistoryView>("history")!;
        hv.RefreshList();
        Wait(350);
        var p = Palette.Current;
        const int total = 19;

        // ---- header: “History” bold title + concise subtitle on the left (mirrors ExploreView)
        Assert.Contains("History", Joined(hv));
        Assert.Equal(HistoryView.HeaderSubtitle, hv.SubtitleText.Text);
        Assert.Equal("Search, pin and manage your conversations", hv.SubtitleText.Text);

        // ---- right: two round icon-only 42 × 42 soft-gray action buttons (zero text)
        var searchBtn = hv.SearchButton;
        var filterBtn = hv.FilterButton;
        Assert.Equal("history-search-btn", searchBtn.Tag as string);
        Assert.Equal("history-filter-btn", filterBtn.Tag as string);
        foreach (var b in new[] { searchBtn, filterBtn })
        {
            Assert.Equal(42, b.Width);
            Assert.Equal(42, b.Height);
            Assert.Equal(42, b.Bounds.Width, 1);
            Assert.Equal(42, b.Bounds.Height, 1);
            Assert.Equal(21, b.CornerRadius.TopLeft);
            Assert.Equal(ColorOf(p.Fill), ColorOf(b.Background!));
            Assert.Empty(Descendants<TextBlock>(b));
            Assert.NotEmpty(Descendants<Viewbox>(b));
        }
        // the action bar sits on the right, above the list, aligned with the header title
        var sb0 = searchBtn.TranslatePoint(new Point(0, 0), hv)!.Value;
        var fb0 = filterBtn.TranslatePoint(new Point(0, 0), hv)!.Value;
        Assert.True(sb0.Y == fb0.Y, "both action buttons share the same header row");
        Assert.True(fb0.X > sb0.X, "filter button sits to the right of the search button");
        var titleBox = Descendants<TextBlock>(hv).First(t => t.Text == "History");
        var titlePos = titleBox.TranslatePoint(new Point(0, 0), hv)!.Value;
        Assert.True(sb0.Y < titlePos.Y + titleBox.Bounds.Height + 12, "the action buttons live in the header row");
        // the coral filter dot only appears when a filter is active
        Assert.NotNull(hv.FilterDot);
        Assert.Equal("history-filter-dot", hv.FilterDot!.Tag as string);
        Assert.False(hv.FilterDot.IsVisible);

        // ---- search: collapsed by default → click expands & focuses compact pill → live filter
        Assert.False(hv.SearchExpanded);
        Assert.False(hv.SearchBox.IsVisible);
        Assert.Equal("history-search-box", hv.SearchBox.Tag as string);
        Assert.Equal("history-search-input", hv.SearchInput.Tag as string);
        Assert.Equal(HistoryView.SearchBoxWidth, hv.SearchBox.Width);
        Assert.False(hv.SearchInput.IsEffectivelyVisible);
        Assert.DoesNotContain(Descendants<TextBox>(hv), t => t.IsEffectivelyVisible);

        Click(win, searchBtn);
        Wait(280);
        Assert.True(hv.SearchExpanded);
        Assert.True(hv.SearchBox.IsVisible);
        Assert.True(hv.SearchInput.IsEffectivelyVisible);
        Assert.True(hv.SearchInput.IsFocused, "the expanded search input receives keyboard focus");
        Assert.True(hv.SearchBox.Bounds.Width >= 180, "compact search pill: " + hv.SearchBox.Bounds.Width);
        Assert.Equal(ColorOf(p.CoralSoft), ColorOf(searchBtn.Background!)); // active tint on the icon button

        hv.SearchInput.Text = "Alpha";
        Wait(200);
        Assert.Equal("Alpha", hv.SearchQuery);
        Assert.Equal(new[] { "v54-pinned" }, hv.VisibleChatIds.ToArray());
        Assert.Contains("1 of 19 shown", hv.CountText);
        hv.SearchInput.Text = "hello"; // also matches message content
        Wait(200);
        Assert.Equal(3, hv.ChatCardCount);
        hv.SearchInput.Text = "zzzz-no-such-chat";
        Wait(200);
        Assert.Equal(0, hv.ChatCardCount);
        var empty = Descendants<Border>(hv).FirstOrDefault(b => (b.Tag as string) == "history-empty") ?? (Control?)Descendants<StackPanel>(hv).FirstOrDefault(s => (s.Tag as string) == "history-empty");
        Assert.NotNull(empty);
        Assert.Contains("No chats match your search", Joined(empty!));

        // ---- Escape collapses the pill, clears the query and restores the whole list
        win.KeyPress(Key.Escape, RawInputModifiers.None);
        Wait(280);
        Assert.False(hv.SearchExpanded);
        Assert.False(hv.SearchBox.IsVisible);
        Assert.False(hv.SearchInput.IsEffectivelyVisible);
        Assert.Equal("", hv.SearchQuery);
        Assert.Equal("", hv.SearchInput.Text);
        Assert.Equal(total, hv.ChatCardCount);
        Assert.Equal(ColorOf(p.Fill), ColorOf(searchBtn.Background!));

        // ---- expand → filter → collapse by the × close button
        Click(win, searchBtn);
        Wait(280);
        hv.SearchInput.Text = "Bravo";
        Wait(200);
        Assert.Single(hv.VisibleChatIds);
        var closeBtn = Descendants<Button>(hv).First(b => (b.Tag as string) == "history-search-close");
        Assert.True(closeBtn.IsEffectivelyVisible);
        Click(win, closeBtn);
        Wait(280);
        Assert.False(hv.SearchExpanded);
        Assert.False(hv.SearchBox.IsVisible);
        Assert.Equal("", hv.SearchQuery);
        Assert.Equal(total, hv.ChatCardCount);

        // ---- expand → filter → click the search icon again collapses everything
        Click(win, searchBtn);
        Wait(280);
        hv.SearchInput.Text = "Charlie";
        Wait(200);
        Assert.Single(hv.VisibleChatIds);
        Click(win, searchBtn);
        Wait(280);
        Assert.False(hv.SearchExpanded);
        Assert.False(hv.SearchBox.IsVisible);
        Assert.Equal("", hv.SearchInput.Text);
        Assert.Equal(total, hv.ChatCardCount);

        // ---- Filter icon button → borderless floating popup (All · Pinned) with active checkmark
        Click(win, filterBtn);
        Wait(220);
        Assert.True(hv.FilterMenuOpen);
        Assert.True(win.MenuOpen);
        var menuRoot = win.MenuLayerContent!;
        Assert.NotNull(menuRoot.GetVisualDescendants().OfType<Border>().FirstOrDefault(b => (b.Tag as string) == "history-filter-menu"));
        var allItem = menuRoot.GetVisualDescendants().OfType<Border>().First(b => (b.Tag as string) == "history-filter-item-all");
        var pinnedItem = menuRoot.GetVisualDescendants().OfType<Border>().First(b => (b.Tag as string) == "history-filter-item-pinned");
        Assert.Contains("All", Joined(allItem));
        Assert.Contains("Pinned", Joined(pinnedItem));
        Assert.NotEmpty(Descendants<Viewbox>(allItem));   // active → checkmark
        Assert.Empty(Descendants<Viewbox>(pinnedItem));   // inactive → no checkmark

        // selecting Pinned switches the filter, closes the popup and lights the coral dot
        Click(win, pinnedItem);
        Wait(260);
        Assert.False(win.MenuOpen);
        Assert.False(hv.FilterMenuOpen);
        Assert.Equal(HistoryView.PinnedFilter, hv.SelectedFilter);
        Assert.True(hv.FilterDot!.IsVisible);
        Assert.Equal(new[] { "v54-pinned" }, hv.VisibleChatIds.ToArray());
        Assert.Contains("1 of 19 shown", hv.CountText);

        // opening again marks Pinned active; picking All restores everything and hides the dot
        Click(win, filterBtn);
        Wait(220);
        var menuRoot2 = win.MenuLayerContent!;
        var allItem2 = menuRoot2.GetVisualDescendants().OfType<Border>().First(b => (b.Tag as string) == "history-filter-item-all");
        var pinnedItem2 = menuRoot2.GetVisualDescendants().OfType<Border>().First(b => (b.Tag as string) == "history-filter-item-pinned");
        Assert.Empty(Descendants<Viewbox>(allItem2));
        Assert.NotEmpty(Descendants<Viewbox>(pinnedItem2));
        Click(win, allItem2);
        Wait(260);
        Assert.False(win.MenuOpen);
        Assert.Equal(HistoryView.AllFilter, hv.SelectedFilter);
        Assert.False(hv.FilterDot!.IsVisible);
        Assert.Equal(total, hv.ChatCardCount);

        // ---- header fog stays active, hidden at top and fading in on scroll (same as Explore)
        var fog = FogOf(hv, "header-fog-history");
        Assert.Same(hv.HeaderFogControl, fog);
        Assert.False(fog.IsHitTestVisible);
        var fogBrush = Assert.IsType<LinearGradientBrush>(fog.Background);
        Assert.Equal(255, fogBrush.GradientStops[0].Color.A); // solid at the header edge
        Assert.Equal(0, fogBrush.GradientStops[^1].Color.A);  // transparent below
        Assert.Equal(0, fog.Opacity, 2);
        hv.ListScroll.Offset = new Vector(0, 200);
        Wait(300);
        Assert.True(hv.ListScroll.Offset.Y > 50, "the grid scrolls: " + hv.ListScroll.Offset.Y);
        Assert.True(fog.Opacity > 0.9, "history header fog fades in while scrolling: " + fog.Opacity);
        hv.ListScroll.Offset = new Vector(0, 0);
        Wait(250);

        // ---- clean responsive card grid: borderless soft-gray equal-height Spotlight cards, 2 columns
        var grid = Descendants<UniformGrid>(hv).FirstOrDefault(g => (g.Tag as string) == "history-grid");
        Assert.NotNull(grid);
        Assert.Equal(2, grid!.Columns);
        var cards = Descendants<Border>(hv).Where(b => (b.Tag as string) == "history-card").ToList();
        Assert.Equal(total, cards.Count);
        Assert.All(cards, c => Assert.IsType<SpotlightBorder>(c));
        Assert.All(cards, c => Assert.Equal(0, c.BorderThickness.Top));
        Assert.All(cards, c => Assert.Equal(0, c.BorderThickness.Left));
        Assert.All(cards, c => Assert.Equal(HistoryView.CardHeight, c.Height));
        Assert.All(cards, c => Assert.Equal(20, c.CornerRadius.TopLeft));
        Assert.All(cards, c => Assert.Equal(16, c.Padding.Left));
        Assert.All(cards, c => Assert.Equal(12, c.Padding.Top));
        // pinned first, then newest first — equal-height cards flow row-wise across 2 columns
        var topText = Joined(cards[0]);
        Assert.Contains("Pinned Alpha", topText);
        Assert.Contains("2 messages", topText);
        Assert.Contains("updated", topText); // 6.1.0 — message-count + timestamp chips
        Assert.Contains("Pinned", topText);
        Assert.Contains("Newest Bravo", Joined(cards[1]));
        var c0 = cards[0].TranslatePoint(new Point(0, 0), hv)!.Value;
        var c1 = cards[1].TranslatePoint(new Point(0, 0), hv)!.Value;
        var c2 = cards[2].TranslatePoint(new Point(0, 0), hv)!.Value;
        Assert.True(c1.X > c0.X + 100, "second card sits in the right column");
        Assert.Equal(c0.Y, c1.Y, 1);
        Assert.True(c2.Y > c0.Y + HistoryView.CardHeight - 10, "third card starts the next grid row");
        Assert.Equal(c0.X, c2.X, 1);
        // every card carries its single ⋯ menu button (Pin/Unpin · Rename · Save / Export · Delete)
        foreach (var card in cards)
            Assert.Single(Buttons(card).Where(b => (b.Tag as string) == "chat-row-menu"));

        // ---- clicking a chat opens it in Chat WITHOUT reordering anything
        var orderBefore = hv.VisibleChatIds.ToArray();
        var pinnedUpdated = pinned.UpdatedAt;
        Click(win, cards[0]);
        Wait(450);
        Assert.Equal("chat", win.Sh.Workspace);
        Assert.Equal("v54-pinned", win.Sh.Data.ActiveChatId);
        Assert.Equal(pinnedUpdated, pinned.UpdatedAt);
        Assert.Equal(orderBefore, hv.VisibleChatIds.ToArray());

        // ---- borderless top/bottom fog edges kept; calm Explore-style shimmer skeletons
        win.Navigate("history");
        Wait(450);
        hv.RefreshList();
        Wait(250);
        Assert.Equal("history-fog-top", hv.FogTop.Tag as string);
        Assert.Equal("history-fog-bottom", hv.FogBottom.Tag as string);
        hv.ShowSkeletonPreview();
        Wait(120);
        Assert.True(hv.ShowingSkeleton);
        var skeletons = Descendants<ShimmerBorder>(hv).Where(b => (b.Tag as string) == "history-skeleton").ToList();
        Assert.Equal(HistoryView.SkeletonRows, skeletons.Count);
        Assert.All(skeletons, s => Assert.Equal(HistoryView.CardHeight, s.Height));
        Assert.All(skeletons, s => Assert.Equal(p.SurfaceC, ColorOf(s.Background!)));
        hv.RefreshList();
        Wait(200);
        Assert.False(hv.ShowingSkeleton);

        // ---- source guarantees: the same architecture as ExploreView, no old pill/chip layout
        var src = Source("src/Solar.Desktop/Views/HistoryView.cs");
        foreach (var needle in new[]
                 {
                     "history-search-btn", "history-search-box", "history-search-input", "history-search-close",
                     "history-filter-btn", "history-filter-menu", "history-filter-item-",
                     "history-filter-dot", "history-search-close", "\"k-filters_linear\"", "\"i-search\"", "\"i-check\"",
                     "ShowAnchoredMenu", "Ui.HeaderFog", "Ui.AttachHeaderFog", "header-fog-history", "UniformGrid",
                 })
            Assert.Contains(needle, src);
        Assert.DoesNotContain("history-sliding-pill", src);
        Assert.DoesNotContain("history-chip-", src);
        Assert.DoesNotContain("history-new-chat", src);
        // exact Explore geometry constants (42 × 42 · radius 21 · soft gray p.Fill · icon 19)
        Assert.Contains("_searchBtn.Width = 42", src);
        Assert.Contains("_searchBtn.Height = 42", src);
        Assert.Contains("_filterBtn.Width = 42", src);
        Assert.Contains("_filterBtn.Height = 42", src);
        Assert.Contains("radius: 21, bg: p.Fill", src);

        win.Close();
        Dispatcher.UIThread.RunJobs();
    }


    /* ================================================================== 2. launch motion logo */

    [AvaloniaFact]
    public void LaunchLogoOverlay_RendersLightAndDark_AnimatesMonotonically_AndDismissesCleanly()
    {
        var oldAuto = LaunchLogoOverlay.AutoPlay;
        LaunchLogoOverlay.AutoPlay = false;
        try
        {
            foreach (bool dark in new[] { false, true })
            {
                Palette.Set(dark);
                var overlay = new LaunchLogoOverlay();
                Assert.Equal("launch-logo-overlay", overlay.Tag as string);
                Assert.Equal(LaunchLogoOverlay.DefaultDurationMs, overlay.DurationMs);
                Assert.True(overlay.IsHitTestVisible);
                var host = new Window { Width = 900, Height = 600, Content = overlay };
                host.Show();
                Wait(160);
                Assert.True(overlay.Bounds.Width >= 800 && overlay.Bounds.Height >= 500, $"overlay fills the window: {overlay.Bounds.Width:0}×{overlay.Bounds.Height:0}");

                // ---- t = 0.05 → 0.45 → 0.78 → 0.95
                overlay.SetAnimationProgress(0.05); Wait(60);
                double sweep05 = overlay.RingSweep, glow05 = overlay.GlowProgress, glowOp05 = overlay.GlowOpacity, emblem05 = overlay.EmblemReveal, word05 = overlay.WordmarkReveal, op05 = overlay.OverlayOpacity;
                overlay.SetAnimationProgress(0.45); Wait(60);
                double sweep45 = overlay.RingSweep, glow45 = overlay.GlowProgress, glowOp45 = overlay.GlowOpacity, emblem45 = overlay.EmblemReveal, word45 = overlay.WordmarkReveal, op45 = overlay.OverlayOpacity;
                overlay.SetAnimationProgress(0.78); Wait(60);
                double sweep78 = overlay.RingSweep, glow78 = overlay.GlowProgress, glowOp78 = overlay.GlowOpacity, emblem78 = overlay.EmblemReveal, word78 = overlay.WordmarkReveal, op78 = overlay.OverlayOpacity, scale78 = overlay.EmblemScale;
                overlay.SetAnimationProgress(0.95); Wait(60);
                double sweep95 = overlay.RingSweep, glow95 = overlay.GlowProgress, glowOp95 = overlay.GlowOpacity, emblem95 = overlay.EmblemReveal, word95 = overlay.WordmarkReveal, op95 = overlay.OverlayOpacity;

                // monotonic progression: ring sweep, glow, emblem reveal, wordmark reveal never go back
                Assert.True(sweep05 < sweep45 && sweep45 < sweep78 && sweep78 <= sweep95 + 1e-9, $"ring sweep monotonic: {sweep05:0.###} → {sweep45:0.###} → {sweep78:0.###} → {sweep95:0.###}");
                Assert.True(glow05 < glow45 && glow45 < glow78 && glow78 <= glow95 + 1e-9, $"glow expands monotonically: {glow05:0.###} → {glow45:0.###} → {glow78:0.###} → {glow95:0.###}");
                Assert.True(glowOp05 <= glowOp45 && glowOp45 <= glowOp78 && glowOp78 <= glowOp95 + 1e-9);
                Assert.True(emblem05 < emblem45 && emblem45 < emblem78 && emblem78 <= emblem95 + 1e-9, $"emblem reveal monotonic: {emblem05:0.###} → {emblem45:0.###} → {emblem78:0.###} → {emblem95:0.###}");
                Assert.True(word05 < word45 && word45 < word78 && word78 <= word95 + 1e-9, $"wordmark reveal monotonic: {word05:0.###} → {word45:0.###} → {word78:0.###} → {word95:0.###}");
                // crisp settled frame: full ring, emblem scale 1.0, wordmark in place, still fully opaque
                Assert.Equal(1.0, sweep78, 3);
                Assert.Equal(1.0, emblem78, 3);
                Assert.Equal(1.0, scale78, 3);
                Assert.Equal(1.0, word78, 3);
                Assert.Equal(0, overlay.WordmarkOffsetY, 3);
                Assert.Equal(1.0, op05, 3);
                Assert.Equal(1.0, op45, 3);
                Assert.Equal(1.0, op78, 3);
                // cross-fade out at 0.95: partially transparent but not gone yet
                Assert.True(op95 < 0.5 && op95 > 0.0, $"cross-fade at 0.95: {op95:0.###}");
                Assert.Equal(0.95, overlay.AnimationProgress, 3);
                // subtle breathing ring shimmer advances deterministically with the timeline
                overlay.SetAnimationProgress(0.60); Wait(30);
                double phase1 = overlay.RingBreathPhase;
                overlay.SetAnimationProgress(0.80); Wait(30);
                double phase2 = overlay.RingBreathPhase;
                Assert.True(phase2 > phase1 && phase2 <= 1.0, $"breathing shimmer phase advances: {phase1:0.###} → {phase2:0.###}");

                // ---- renders cleanly in both themes through the deterministic frames (frames 0.50 · 0.78):
                //      the custom Render path runs without throwing, the palette backdrop matches the theme
                Assert.Equal(dark ? Color.Parse("#0C0C0E") : Color.Parse("#FFFFFF"), Palette.Current.BgC);
                overlay.SetAnimationProgress(0.50); Wait(90);
                Assert.Equal(0.50, overlay.AnimationProgress, 3);
                Assert.True(overlay.EmblemScale >= 0.99 && overlay.EmblemScale <= 1.0, "emblem nearly settled mid-reveal: " + overlay.EmblemScale);
                overlay.InvalidateVisual();
                overlay.SetAnimationProgress(0.78); Wait(90);
                Assert.Equal(0.78, overlay.AnimationProgress, 3);
                Assert.Equal(1.0, overlay.EmblemScale, 3);
                Assert.True(overlay.Bounds.Width >= 800 && overlay.Bounds.Height >= 500);
                overlay.InvalidateVisual();

                // ---- dismissal is clean: invisible, non-hit-testable, Finished raised exactly once
                overlay.SetAnimationProgress(1.0);
                int finished = 0;
                overlay.Finished += () => finished++;
                overlay.Dismiss();
                Wait(60);
                Assert.False(overlay.IsVisible);
                Assert.False(overlay.IsHitTestVisible);
                Assert.True(overlay.IsDismissed);
                Assert.False(overlay.IsPlaying);
                Assert.Equal(1, finished);
                Assert.False(overlay.HitTest(new Point(10, 10)));
                overlay.Dismiss(); // idempotent
                Assert.Equal(1, finished);
                host.Close();
                Dispatcher.UIThread.RunJobs();
            }
            Palette.Set(false);

            // ---- the real ~1.4 s playback runs automatically and finishes itself
            var live = new LaunchLogoOverlay();
            int liveFinished = 0;
            live.Finished += () => liveFinished++;
            var host2 = new Window { Width = 900, Height = 600, Content = live };
            host2.Show();
            Wait(120);
            live.Play();
            Wait(320);
            Assert.True(live.IsPlaying || live.IsDismissed);
            Assert.True(live.AnimationProgress > 0.05, "playback advances: " + live.AnimationProgress);
            Assert.True(WaitUntil(() => live.IsDismissed, 4000), "the ~1.4 s launch logo finishes on its own");
            Assert.Equal(1, liveFinished);
            Assert.False(live.IsVisible);
            Assert.False(live.IsHitTestVisible);
            Assert.Equal(1.0, live.AnimationProgress, 1); // timeline reached 1.0
            host2.Close();
            Dispatcher.UIThread.RunJobs();
        }
        finally
        {
            Palette.Set(false);
            LaunchLogoOverlay.AutoPlay = oldAuto;
        }
    }

    [AvaloniaFact]
    public void LaunchSequence_PlaysOnEveryLaunch_FirstLaunchHandsOverToWelcome_LaterLaunchRevealsChat()
    {
        var oldAuto = LaunchLogoOverlay.AutoPlay;
        LaunchLogoOverlay.AutoPlay = true;
        try
        {
            // ---- first launch: splash plays before Welcome, then hands straight over to it
            var dir = TestEnv.TempDir("v54first");
            Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
            NewsMedia.Reset();
            var win = new MainWindow();
            win.Show();
            Wait(220);
            Assert.True(win.LaunchLogoVisible, "the launch logo plays automatically on launch");
            Assert.NotNull(win.LaunchLogo);
            Assert.Equal(70, win.LaunchLogoHostLayer.ZIndex);
            Assert.Same(win.LaunchLogoHostLayer, win.LaunchLogo!.Parent);
            Assert.Equal("launch-logo-overlay", win.LaunchLogo.Tag as string);
            Assert.True(win.LaunchLogo.IsHitTestVisible);
            Assert.False(win.WelcomeVisible, "on first launch the splash plays BEFORE the Welcome screen");

            win.ShowLaunchLogoFrame(0.50);
            Wait(80);
            Assert.Equal(0.50, win.LaunchLogo!.AnimationProgress, 3);
            win.DismissLaunchLogo();
            Wait(320);
            Assert.False(win.LaunchLogoVisible);
            Assert.False(win.LaunchLogoHostLayer.IsVisible);
            Assert.False(win.LaunchLogo!.IsVisible);
            Assert.False(win.LaunchLogo!.IsHitTestVisible);
            Assert.True(win.WelcomeVisible, "after the splash the first-launch Welcome screen appears");
            win.DismissWelcome("close");
            Wait(550);
            win.Close();
            Dispatcher.UIThread.RunJobs();

            // ---- later launch: splash plays over the workspace, then reveals Chat directly
            Seen();
            var win2 = new MainWindow();
            win2.Show();
            Wait(250);
            Assert.True(win2.LaunchLogoVisible);
            Assert.NotNull(win2.LaunchLogo);
            Assert.True(win2.LaunchLogo!.IsPlaying, "the real timeline timer is running");
            Assert.False(win2.WelcomeVisible);
            Assert.Equal("chat", win2.CurrentView!.Key);
            Assert.True(win2.ShowLaunchLogoFrame(0.45) is { AnimationProgress: 0.45 });
            win2.DismissLaunchLogo();
            Wait(280);
            Assert.False(win2.LaunchLogoVisible);
            Assert.False(win2.LaunchLogoHostLayer.IsVisible);
            Assert.False(win2.LaunchLogo!.IsVisible);
            Assert.False(win2.LaunchLogo!.IsHitTestVisible);
            Assert.False(win2.WelcomeVisible);
            Assert.Equal("chat", win2.Sh.Workspace);
            win2.Close();
            Dispatcher.UIThread.RunJobs();

            // ---- source guarantees: layer is top-most (ZIndex 70), plays every launch via AutoPlay=true default
            var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
            Assert.Contains("LaunchLogoOverlay.AutoPlay", main);
            Assert.Contains("StartLaunchLogo()", main);
            Assert.Contains("public static bool AutoPlay { get; set; } = true", Source("src/Solar.Desktop/Views/LaunchLogoOverlay.cs"));
            Assert.Contains("ZIndex=\"70\"", Source("src/Solar.Desktop/Views/MainWindow.axaml"));
        }
        finally
        {
            LaunchLogoOverlay.AutoPlay = oldAuto;
        }
    }

    /* ================================================================== 3. smooth installer progress bar */

    [Fact]
    public void SmoothProgressAnimator_IsStrictlyMonotonic_BoundedPerTick_CalmDuration_AndNoJumps()
    {
        // ---- full 0 → 1 run at 60 fps: calm ≥ 4 s, strictly monotonic, bounded per-tick delta
        var a = new SmoothProgressAnimator();
        Assert.Equal(0, a.Display);
        Assert.Equal(0, a.Target);
        a.SetTarget(1.0);
        Assert.Equal(1.0, a.Target);
        // a lower stage value never pulls the target back
        a.SetTarget(0.2);
        Assert.Equal(1.0, a.Target);

        const double dt = 1.0 / 60.0;
        double last = a.Display;
        double maxStep = 0;
        int frames = 0;
        while (!a.IsComplete && frames < 60 * 30)
        {
            double d = a.Advance(dt);
            Assert.True(d >= last - 1e-12, $"progress must never move backwards: {last:0.######} → {d:0.######}");
            double step = d - last;
            Assert.True(step <= SmoothProgressAnimator.DefaultMaxSpeedPerSecond * dt + 1e-9, $"bounded per-tick delta: {step:0.######}");
            Assert.True(step <= 0.005, $"no per-frame jump at 60 fps: {step:0.######}");
            Assert.True(a.LastStep <= SmoothProgressAnimator.DefaultMaxSpeedPerSecond * dt + 1e-9);
            Assert.True(d <= a.Target + 1e-12, "never overshoots the target");
            maxStep = Math.Max(maxStep, step);
            last = d;
            frames++;
        }
        Assert.True(a.IsComplete, "reaches 1.0 smoothly");
        Assert.Equal(1.0, a.Display, 6);
        Assert.True(frames * dt >= 4.0, $"calm full run ≥ 4 s simulated: {frames * dt:0.00} s");
        Assert.True(frames * dt >= 4.5 && frames * dt <= 7.5, $"roughly 4.5–5.5 s visual fill: {frames * dt:0.00} s");
        Assert.True(maxStep <= 0.0035, $"silky per-frame delta: max {maxStep:0.######}");
        Assert.True(a.Steps >= 250, "moved on many 60 fps frames: " + a.Steps);

        // ---- stalled frame protection: a huge dt is clamped, never a visible jump
        var b = new SmoothProgressAnimator();
        b.SetTarget(1.0);
        b.Advance(5.0); // simulated 5-second freeze
        Assert.True(b.Display <= SmoothProgressAnimator.DefaultMaxSpeedPerSecond * SmoothProgressAnimator.MaxFrameSeconds + 1e-9,
            $"a stalled frame cannot jump the bar: {b.Display:0.####}");

        // ---- realistic fast-install stage updates (1 s of extraction updates, like the 221-file payload)
        var c = new SmoothProgressAnimator();
        double prev = 0;
        double maxStageStep = 0;
        int ticks = 0;
        for (int frame = 0; frame < 60 * 12 && !c.IsComplete; frame++)
        {
            double t = frame * dt;
            if (frame == 0) c.SetTarget(0.02);
            else if (frame <= 60) // extracting: 0.05 → 0.85 over the first second (raw jumps every 4 files)
            {
                int f = frame;
                int stage = Math.Min(55, f); // 55 updates in 1 s
                double frac = 0.05 + 0.80 * Math.Min(1.0, stage / 55.0);
                c.SetTarget(Math.Round(frac * 100) / 100.0); // discrete snapped stage targets
            }
            else if (frame == 61) c.SetTarget(0.88);
            else if (frame == 62) c.SetTarget(0.91);
            else if (frame == 63) c.SetTarget(0.94);
            else if (frame == 64) c.SetTarget(0.97);
            else if (frame == 65) c.SetTarget(1.0);
            double d = c.Advance(dt);
            Assert.True(d >= prev - 1e-12, "monotonic through real stage updates");
            double step = d - prev;
            Assert.True(step <= SmoothProgressAnimator.DefaultMaxSpeedPerSecond * dt + 1e-9, $"bounded per tick through stage updates: {step:0.######}");
            Assert.True(d <= c.Target + 1e-12);
            maxStageStep = Math.Max(maxStageStep, step);
            prev = d;
            ticks++;
        }
        Assert.True(c.IsComplete);
        Assert.Equal(1.0, c.Display, 6);
        double fastDuration = ticks * dt;
        Assert.True(fastDuration >= 4.0, $"even a 1-second extract fills calmly ≥ 4 s: {fastDuration:0.00} s");
        Assert.True(maxStageStep <= 0.0035, $"no glitchy jumps: max {maxStageStep:0.00000}");

        // ---- a slow real install (e.g. 20 s): display keeps creeping forward and finishes smoothly
        var dAnim = new SmoothProgressAnimator();
        double dPrev = 0;
        int dTicks = 0;
        for (int frame = 0; frame < 60 * 40 && !dAnim.IsComplete; frame++)
        {
            double t = frame * dt;
            if (t <= 20)
            {
                double frac = 0.02 + 0.90 * Math.Min(1.0, t / 20.0);
                dAnim.SetTarget(frac);
            }
            else dAnim.SetTarget(1.0);
            double d = dAnim.Advance(dt);
            Assert.True(d >= dPrev - 1e-12);
            Assert.True(d - dPrev <= SmoothProgressAnimator.DefaultMaxSpeedPerSecond * dt + 1e-9);
            dPrev = d;
            dTicks++;
        }
        Assert.True(dAnim.IsComplete);
        Assert.True(dTicks * dt >= 20.0, "a slow install stays smooth until the real work ends");
        Assert.True(dAnim.Display == 1.0);
    }

    [AvaloniaFact]
    public async Task SetupWindow_ProgressBar_GlidesSmoothlyAndSlowly_Reaches100BeforeDone_AndKeepsTinyPayloadInstall()
    {
        var src = Source("src/Solar.Setup/Views/SetupWindow.axaml.cs");
        Assert.Contains("SmoothProgressAnimator", src);
        Assert.Contains("ProgressTickMs = 16", src);
        Assert.Contains("DispatcherTimer", src);
        Assert.Contains("ProgressTrackWidth = 500", src);
        Assert.DoesNotContain("AnimateProgressTo", src); // no competing 260 ms SetupAnim ramps any more
        Assert.DoesNotContain("SetupAnim.Run(260", src);

        // ---- deterministic frame-by-frame simulation of the setup window's own fill bar
        var win = new SetupWindow { AutoStartMusic = false };
        win.Show();
        Wait(120);
        win.ShowInstallingPreview(0.0);
        Wait(100);
        Assert.Equal(SetupStep.Installing, win.Step);
        Assert.Equal(0, win.DisplayProgress, 3);
        Assert.Equal(0, win.ProgressFillWidth, 1);
        win.ProgressAnimator.SetTarget(1.0); // real install finished: target jumps to the end
        const double dt = 1.0 / 60.0;
        double last = win.DisplayProgress;
        double maxStep = 0;
        int frames = 0;
        while (!win.ProgressAnimator.IsComplete && frames < 60 * 15)
        {
            double d = win.AdvanceProgress(dt);
            Assert.True(d >= last - 1e-12, $"window bar never moves backwards: {last:0.#####} → {d:0.#####}");
            double step = d - last;
            Assert.True(step <= SmoothProgressAnimator.DefaultMaxSpeedPerSecond * dt + 1e-9, $"bounded per-tick delta: {step:0.#####}");
            Assert.Equal(500 * d, win.ProgressFillWidth, 2); // fill width tracks the monotonic display exactly
            maxStep = Math.Max(maxStep, step);
            last = d;
            frames++;
        }
        Assert.True(win.ProgressAnimator.IsComplete);
        Assert.Equal(1.0, win.DisplayProgress, 4);
        Assert.Equal(500, win.ProgressFillWidth, 2);
        Assert.True(frames * dt >= 4.0, $"calm simulated full run ≥ 4 s: {frames * dt:0.00} s");
        Assert.True(maxStep <= 0.0035, $"silky per-frame glide: {maxStep:0.#####}");
        Assert.Equal(SetupStep.Installing, win.Step); // Done only comes from the real install flow
        win.Close();
        Dispatcher.UIThread.RunJobs();

        // ---- real tiny-payload install: holds Installing with a calm ≥ 4.5 s glide, then Done
        var baseDir = TestEnv.TempDir("v54setup");
        var installDir = Path.Combine(baseDir, "Programs", "Solar");
        var target = new InstallTarget
        {
            DesktopDir = Path.Combine(baseDir, "Desktop"),
            StartMenuProgramsDir = Path.Combine(baseDir, "StartMenu", "Programs"),
            Registry = new RecordingRegistry(),
        };
        var real = new SetupWindow
        {
            AutoStartMusic = false,
            PayloadProvider = TestEnv.TinyPayload,
            TargetOverride = target,
            Options = new InstallOptions(installDir, true, true, true),
        };
        real.Show();
        Wait(120);
        real.ShowStep(SetupStep.Options);
        Wait(120);
        var samples = new List<double>();
        var sw = Stopwatch.StartNew();
        var installTask = real.StartInstallAsync();
        while (!installTask.IsCompleted && sw.ElapsedMilliseconds < 20000)
        {
            Dispatcher.UIThread.RunJobs();
            samples.Add(real.DisplayProgress);
            Thread.Sleep(15);
        }
        await installTask;
        sw.Stop();
        Assert.True(installTask.IsCompleted, "install finished");
        Assert.Equal(SetupStep.Done, real.Step);
        Assert.NotNull(real.Result);
        Assert.True(File.Exists(Path.Combine(installDir, "Solar.exe")));
        Assert.True(File.Exists(Path.Combine(target.StartMenuProgramsDir, "Solar.lnk")));
        Assert.False(Directory.Exists(Path.Combine(target.StartMenuProgramsDir, "Solar")));
        Assert.True(File.Exists(Path.Combine(target.DesktopDir, "Solar.lnk")));
        Assert.True(sw.ElapsedMilliseconds >= 4500, $"the bar fills smoothly and slowly (≥ 4.5 s) before Done: {sw.ElapsedMilliseconds} ms");
        Assert.True(samples.Count >= 40, "sampled many frames while installing: " + samples.Count);
        double maxSampleStep = 0;
        for (int i = 1; i < samples.Count; i++)
        {
            Assert.True(samples[i] >= samples[i - 1] - 1e-9, $"sampled display is monotonic: {samples[i - 1]:0.#####} → {samples[i]:0.#####}");
            maxSampleStep = Math.Max(maxSampleStep, samples[i] - samples[i - 1]);
        }
        Assert.True(maxSampleStep <= 0.03, $"no sampled frame jumps the bar: max sample delta {maxSampleStep:0.#####}");
        Assert.True(samples.Where(s => s > 0.02).All(s => s <= 1.0 + 1e-9));
        Assert.True(real.ProgressAnimator.IsComplete);
        Assert.Equal(1.0, real.DisplayProgress, 3);
        Assert.Equal(500, real.ProgressFillWidth, 1);
        // the Done screen only appeared after the animator reached 1.0
        Assert.True(real.TargetProgress >= 1.0 - 1e-9);
        real.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 4. packaging: deps ↔ payload 1:1 + RT_MANIFEST */

    [Fact]
    public void Packaging_PayloadMatchesPublishedFolder_1To1_DepsMatchesPayload_And_RtManifestInBothPeBinariesAndCarvedPayload()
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
    }

    /* ================================================================== 5. version 6.1.0 */

    [Fact]
    public void Version_Is5_4_0_Everywhere()
    {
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
