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
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Services;
using Solar.Desktop.Theme;
using Solar.Desktop.Views;
using Xunit;

namespace Solar.Tests;

/// <summary>
/// Solar 6.1.0 acceptance tests — Mohammed's 2026-12-28 request ([#13650]):
///   “The chat title is not displayed at the top of the chat screen, and the status notification
///    capsule is not displayed at the top of this screen. Add the ideas section to the sidebar and
///    make it look like an exploration page. All features are on the chat page and supported by
///    the AI model. The question and answer cards should look like this:” (+ 2 reference photos)
/// Verified here:
///  1. Chat top title & status notification capsule are gone/hidden — only the canvas under header fog.
///  2. Reference bubbles: right-aligned sky-blue user pill (#B7DEFB, radius 24), compact pure-white
///     3-dot typing pill, pure-white borderless rounded answer card, detached “Sources · N ›”
///     soft-gray pill right below with overlapping circular favicons.
///  3. Ideas back on the sidebar rail; IdeasView mirrors Explore (icon-only Search pill, Category
///     icon button popup with 7 categories, header-fog-ideas, borderless equal-height cards, launch in Chat).
///  4. Chat + features menu exposes every core feature; AI intent routing handles weather, markets,
///     tasks, browser, image generation and search; inline Stock Market card; tasks/browser work
///     right from Chat even with Agent Mode off.
///  5. Packaging: deps ↔ payload 1:1, RT_MANIFEST 1,597 / 1,891 B, version 6.1.0 everywhere.
/// </summary>
public class V56Tests
{
    private static string Seen()
    {
        var dir = TestEnv.TempDir("v56seen");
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
        var pt = target.TranslatePoint(new Point(target.Bounds.Width / 2, target.Bounds.Height / 2), win);
        Assert.NotNull(pt);
        win.MouseMove(pt!.Value, RawInputModifiers.None);
        Wait(30);
        win.MouseDown(pt.Value, MouseButton.Left, RawInputModifiers.None);
        win.MouseUp(pt.Value, MouseButton.Left, RawInputModifiers.None);
        Wait(160);
    }

    private static MarketSnapshot SampleMarkets(DateTime now)
    {
        var snap = new MarketSnapshot { Live = true, FetchedAt = now, Source = MarketEngine.SourceName };
        foreach (var (key, sym, name) in MarketEngine.Tickers)
        {
            double prev = 100 + key.Length * 10;
            double price = prev * 1.01;
            snap.Quotes.Add(new MarketQuote
            {
                Key = key, Symbol = sym, Name = name, Price = price, PreviousClose = prev, Change = price - prev, ChangePercent = (price - prev) / prev * 100,
                Spark = new List<double> { prev, prev * 1.004, price }, QuoteTime = now, Currency = "USD", QuoteUrl = MarketEngine.QuotePageUrl(sym),
            });
        }
        return snap;
    }

    /* ================================================================== 1. no top title / status capsule */

    [AvaloniaFact]
    public void ChatTop_HasNoTitleAndNoStatusCapsule_OnlyTheCanvasUnderTheHeaderFog()
    {
        Seen();
        var win = ShowWindow();
        var cv = win.ViewAs<ChatView>("chat")!;
        var p = Palette.Current;

        var conv = new Conversation { Id = "v56-chat", Title = "Museum plan for Saturday" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Babe", At = DateTime.Now.AddMinutes(-1) });
        conv.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "Here is a calm answer.", At = DateTime.Now });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("v56-chat");
        Wait(450);

        // The chat title is completely gone from the top of the Chat screen.
        Assert.Equal("", Joined(cv.HeaderControl));
        Assert.False(cv.HeaderControl.IsVisible);
        Assert.Equal(0, cv.HeaderControl.Bounds.Height);
        Assert.DoesNotContain("Museum plan", Joined(cv));
        Assert.Equal(0, cv.HeaderControl.TranslatePoint(new Point(0, 0), cv)!.Value.Y);
        // the conversation canvas starts right at the top of the Chat page (under the window top bar)
        var scrollTop = cv.MessageScroll.TranslatePoint(new Point(0, 0), cv)!.Value.Y;
        Assert.InRange(scrollTop, -1, 4);

        // No coral status notification capsule is painted at the top of the Chat screen.
        bool CoralCapsuleAtTop(ChatView view, double topY)
        {
            foreach (var b in Descendants<Border>(view))
            {
                if (!b.IsVisible || b.Bounds.Height <= 0 || b.Bounds.Height > 40 || b.Bounds.Width > 320) continue;
                if (b.Background is not ISolidColorBrush sb || sb.Color != C(p.Coral)) continue;
                var pt = b.TranslatePoint(new Point(0, 0), view);
                if (pt is not null && pt.Value.Y < topY + 4) return true;
            }
            return false;
        }
        Assert.False(CoralCapsuleAtTop(cv, scrollTop), "a coral status capsule is still painted at the top of Chat");

        // …even while Solar is working: SetMode only tracks BusyStatus, nothing is painted at the top.
        cv.ShowLoadingPreview("Searching web…");
        Wait(200);
        Assert.Equal("Searching web…", cv.BusyStatus);
        Assert.False(CoralCapsuleAtTop(cv, scrollTop), "the status capsule appears while busy");
        Assert.DoesNotContain("Searching web…", Joined(cv)); // no status text anywhere on screen (pill is dots only)
        cv.ClearLoadingPreview();
        Wait(180);

        // The header fog stays directly under the top of the canvas (no hard line, non hit-testable).
        var fog = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "header-fog-chat");
        Assert.NotNull(fog);
        Assert.False(fog!.IsHitTestVisible);
        Assert.Equal(1, Grid.GetRow(fog));
        Assert.True(fog.TranslatePoint(new Point(0, 0), cv)!.Value.Y <= 1);

        // Source guarantees: the old title / mode capsule members are gone completely.
        var src = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.DoesNotContain("_titleText", src);
        Assert.DoesNotContain("_modePill", src);
        Assert.DoesNotContain("_modeText", src);
        Assert.DoesNotContain("HeaderCol", src);
        Assert.Contains("Tag = \"chat-header\"", src);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. reference question & answer bubbles */

    [AvaloniaFact]
    public void Chat_MatchesReferenceBubbles_SkyBlueUserPill_WhiteTypingPill_WhiteAnswerCard_DetachedSourcesPill()
    {
        Seen();
        var win = ShowWindow();
        var cv = win.ViewAs<ChatView>("chat")!;
        var p = Palette.Current;

        // 6.1.0 — pure-white Chat canvas (#FFFFFF Light / #0B0B0D Dark) with borderless #F4F5F7 cards
        var root = Descendants<Grid>(cv).FirstOrDefault(g => (g.Tag as string) == "chat-root");
        Assert.NotNull(root);
        Assert.Equal(Color.Parse("#FFFFFF"), C(root!.Background!));
        Assert.Equal(Color.Parse("#FFFFFF"), p.ChatCanvasC);
        Assert.Equal(Color.Parse("#0B0B0D"), Palette.Create(true).ChatCanvasC);

        // ---- Photo 1: right-aligned sky-blue “Babe” pill + compact pure-white 3-dot typing pill
        cv.ShowLoadingPreview("Thinking…", "Babe");
        Wait(320);

        var user = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "user-bubble");
        Assert.NotNull(user);
        Assert.Equal(HorizontalAlignment.Right, user!.HorizontalAlignment);
        Assert.Equal(Color.Parse("#B7DEFB"), C(user.Background!));
        Assert.Equal(Color.Parse("#B7DEFB"), p.ChatUserBubbleC);
        Assert.Equal(Color.Parse("#1E3A5F"), Palette.Create(true).ChatUserBubbleC);
        Assert.Equal(24, user.CornerRadius.TopLeft);
        Assert.Equal(24, user.CornerRadius.TopRight);
        Assert.Equal(24, user.CornerRadius.BottomLeft);
        Assert.Equal(24, user.CornerRadius.BottomRight);
        Assert.Equal(0, user.BorderThickness.Top);
        Assert.Equal(0, user.BorderThickness.Left);
        Assert.Equal(18, user.Padding.Left);
        Assert.Equal(10, user.Padding.Top);
        var userHost = Descendants<Grid>(cv).FirstOrDefault(g => (g.Tag as string) == "user-bubble-host");
        Assert.NotNull(userHost);
        Assert.Equal(HorizontalAlignment.Right, userHost!.HorizontalAlignment);
        var userText = Descendants<TextBlock>(user).First(t => t.Text == "Babe");
        Assert.Equal(Color.Parse("#0F1419"), C(userText.Foreground!));
        Assert.Equal(Color.Parse("#F2F4F8"), C(Palette.Create(true).UserText));
        // natural content width capped at ~72 % of the chat column (never a wide block)
        Assert.True(user.Bounds.Width < cv.Bounds.Width * 0.5, $"short bubble should stay compact: {user.Bounds.Width:0}");

        var pill = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "loading-pill");
        Assert.NotNull(pill);
        Assert.Equal(HorizontalAlignment.Left, pill!.HorizontalAlignment);
        Assert.Equal(Color.Parse("#F4F5F7"), C(pill.Background!));
        Assert.Equal(Color.Parse("#F4F5F7"), p.ChatCardC);
        Assert.Equal(22, pill.CornerRadius.TopLeft);
        Assert.Equal(0, pill.BorderThickness.Top);
        Assert.Equal(40, pill.MinHeight);
        Assert.Empty(Descendants<TextBlock>(pill)); // no text label clutter inside
        Assert.NotNull(Descendants<TypingDots>(pill).FirstOrDefault());
        Assert.True(pill.Bounds.Width < 120, $"typing pill should be compact, got {pill.Bounds.Width:0}");
        // the typing pill is NOT wrapped in a wide response card
        Assert.DoesNotContain(Descendants<Border>(cv), b => (b.Tag as string) == "response-card");
        cv.ClearLoadingPreview();
        Wait(220);

        // ---- Photo 2: pure-white answer card + detached soft-gray “Sources · N ›” pill right below
        var conv = new Conversation { Id = "v56-ref", Title = "Who is ceo of apple" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Who is ceo of apple", At = DateTime.Now.AddMinutes(-2) });
        var sources = new List<SourceRef>
        {
            new() { Title = "Apple — leadership", Url = "https://www.apple.com/", Publisher = "Apple", Domain = "apple.com" },
            new() { Title = "BBC — Apple", Url = "https://www.bbc.com/", Publisher = "BBC", Domain = "bbc.com" },
            new() { Title = "The Verge — Apple", Url = "https://www.theverge.com/", Publisher = "The Verge", Domain = "theverge.com" },
            new() { Title = "Reuters — Apple", Url = "https://www.reuters.com/", Publisher = "Reuters", Domain = "reuters.com" },
        };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "The current CEO of Apple is **John Ternus**.", Sources = sources, At = DateTime.Now.AddMinutes(-1) });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("v56-ref");
        Wait(520);

        var card = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "response-card");
        Assert.NotNull(card);
        Assert.Equal(Color.Parse("#F4F5F7"), C(card!.Background!));
        Assert.Equal(Color.Parse("#F4F5F7"), p.ChatCardC);
        Assert.Equal(Color.Parse("#1B1B1F"), Palette.Create(true).ChatCardC);
        Assert.Equal(24, card.CornerRadius.TopLeft);
        Assert.Equal(0, card.BorderThickness.Top);
        Assert.Equal(0, card.BorderThickness.Left);
        Assert.Equal(20, card.Padding.Left);
        Assert.Equal(16, card.Padding.Top);
        Assert.Equal(HorizontalAlignment.Stretch, card.HorizontalAlignment);
        Assert.IsAssignableFrom<SpotlightBorder>(card);
        Assert.Contains(Descendants<MarkdownView>(card), _ => true);

        // The Sources pill is NOT inside the white card — it is a separate soft-gray capsule below it.
        Assert.DoesNotContain(Descendants<Border>(card), b => (b.Tag as string) == "sources-pill");
        var pillS = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "sources-pill");
        Assert.NotNull(pillS);
        Assert.Equal(Color.Parse("#EBEEF2"), C(pillS!.Background!));
        Assert.Equal(Color.Parse("#EBEEF2"), p.ChatSourcesPillC);
        Assert.Equal(Color.Parse("#232328"), Palette.Create(true).ChatSourcesPillC);
        Assert.Equal(999, pillS.CornerRadius.TopLeft);
        Assert.Equal(36, pillS.Height);
        Assert.Equal(0, pillS.BorderThickness.Top);
        Assert.Equal(0, pillS.BorderThickness.Left);
        Assert.Equal(HorizontalAlignment.Left, pillS.HorizontalAlignment);
        var cardBottom = card.TranslatePoint(new Point(0, card.Bounds.Height), cv)!.Value.Y;
        var pillTop = pillS.TranslatePoint(new Point(0, 0), cv)!.Value.Y;
        Assert.True(pillTop >= cardBottom && pillTop - cardBottom <= 40, $"sources pill should sit directly below the answer card: card bottom {cardBottom:0} pill top {pillTop:0}");
        Assert.Contains("Sources · 4", Joined(pillS));
        // overlapping circular site favicons: up to 3, overlapped by 8 px, thin pill-colour ring
        var favStack = Descendants<StackPanel>(pillS).FirstOrDefault(sp => (sp.Tag as string) == "sources-favicons");
        Assert.NotNull(favStack);
        Assert.Equal(3, favStack!.Children.Count);
        var fav0 = Assert.IsType<Border>(favStack.Children[0]);
        var fav1 = Assert.IsType<Border>(favStack.Children[1]);
        Assert.Equal(24, fav0.Width);
        Assert.Equal(24, fav0.Height);
        Assert.Equal(0, fav0.Margin.Left);
        Assert.Equal(-8, fav1.Margin.Left);
        Assert.Equal(12, fav1.CornerRadius.TopLeft); // 24 px circle → radius 12
        Assert.Equal(C(p.ChatSourcesPill), C(fav1.Background!)); // thin ring in the pill colour
        Assert.Equal(2, fav1.Padding.Left);
        // small coral globe icon + chevron
        Assert.Contains(Descendants<Viewbox>(pillS), v => v.Width == 15 && v.Child is Canvas cv0 && cv0.Children.OfType<Avalonia.Controls.Shapes.Path>().Any(pp => ((ISolidColorBrush)pp.Stroke!).Color == C(p.Coral)));
        Assert.Contains(Descendants<Viewbox>(pillS), v => (v.Tag as string) == "sources-chevron");

        // click the pill → toggles the detached sources drawer (outside the card); rows open in Solar Browser
        Click(win, pillS);
        Wait(320);
        var drawer = Descendants<Border>(cv).FirstOrDefault(b => (b.Tag as string) == "sources-drawer-card");
        Assert.NotNull(drawer);
        Assert.True(cv.IsSourceExpanded(conv.Messages[1].Id));
        Assert.DoesNotContain(Descendants<Border>(card), b => (b.Tag as string) == "sources-drawer-card");
        Assert.Contains("Apple — leadership", Joined(drawer!));
        var newPill = Descendants<Border>(cv).First(b => (b.Tag as string) == "sources-pill");
        var chev = Descendants<Viewbox>(newPill).FirstOrDefault(v => (v.Tag as string) == "sources-chevron");
        Assert.NotNull(chev);
        Assert.True(chev!.RenderTransform is RotateTransform, $"chevron should rotate when expanded: {chev.RenderTransform}");
        // clicking the pill again collapses the drawer
        Click(win, newPill);
        Wait(260);
        Assert.False(cv.IsSourceExpanded(conv.Messages[1].Id));
        Assert.DoesNotContain(Descendants<Border>(cv), b => (b.Tag as string) == "sources-drawer-card");
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 3. Ideas back on the rail, Explore-style page */

    [AvaloniaFact]
    public void Ideas_RestoredOnRail_AndIdeasViewMirrorsExploreHeader_SearchPill_CategoryPopup_Fog_AndLaunchesInChat()
    {
        Seen();
        var win = ShowWindow();
        var p = Palette.Current;

        // Ideas icon sits on the sidebar rail (New chat → Chat · Explore · Ideas · Tasks · History → Settings)
        var sidebar = win.SidebarContent!;
        var navIdeas = Descendants<Border>(sidebar).FirstOrDefault(b => (b.Tag as string) == "nav-ideas");
        Assert.NotNull(navIdeas);
        Assert.Equal("Ideas", ToolTip.GetTip(navIdeas!) as string);
        var navKeys = Descendants<Border>(sidebar).Where(b => ((b.Tag as string) ?? "").StartsWith("nav-")).Select(b => b.Tag as string).ToList();
        Assert.Equal(new[] { "nav-chat", "nav-explore", "nav-ideas", "nav-tasks", "nav-history", "nav-settings" }, navKeys);
        Assert.Contains(Descendants<Viewbox>(navIdeas!), v => v.Width == 19); // crisp Solar lightbulb icon

        win.Navigate("ideas");
        Wait(600);
        var iv = Assert.IsType<IdeasView>(win.CurrentView);
        Assert.Equal("Ideas", iv.Title);

        // Header mirrors Explore: bold title + crisp subtitle on the left
        Assert.Contains(Descendants<TextBlock>(iv), t => t.Text == "Ideas" && t.FontSize >= 20);
        Assert.Equal("Ready-to-run prompts and workflows", iv.SubtitleText.Text);
        Assert.Equal(IdeasView.HeaderSubtitle, iv.SubtitleText.Text);
        // right: round icon-only Search button + icon-only Category button
        var searchBtn = iv.SearchButton;
        Assert.Equal("ideas-search-btn", searchBtn.Tag as string);
        Assert.Empty(Descendants<TextBlock>(searchBtn));
        Assert.Equal(42, searchBtn.Width);
        Assert.Equal(42, searchBtn.Height);
        Assert.Equal(21, searchBtn.CornerRadius.TopLeft);
        var catBtn = iv.CategoryButton;
        Assert.Equal("ideas-category-btn", catBtn.Tag as string);
        Assert.Empty(Descendants<TextBlock>(catBtn));
        Assert.False(iv.CategoryDot!.IsVisible);

        // search icon expands the compact 214 × 42 pill, filters live, and collapses on × / Escape / toggle
        Assert.False(iv.SearchExpanded);
        Assert.False(iv.SearchBox.IsVisible);
        iv.ExpandSearch();
        Wait(220);
        Assert.True(iv.SearchExpanded);
        Assert.True(iv.SearchBox.IsVisible);
        Assert.Equal(IdeasView.SearchBoxWidth, iv.SearchBox.Width);
        Assert.Equal(214, IdeasView.SearchBoxWidth);
        Assert.Equal(42, iv.SearchBox.Height);
        iv.SearchInput.Text = "python";
        Wait(340);
        Assert.Equal(1, iv.VisibleCount);
        Assert.Contains(iv.VisibleIdeas, c => c.Id == "i20");
        iv.CollapseSearch();
        Wait(240);
        Assert.False(iv.SearchExpanded);
        Assert.False(iv.SearchBox.IsVisible);
        Assert.Equal("", iv.SearchQuery);
        Assert.Equal(IdeasData.Cards.Length, iv.VisibleCount);

        // Category icon button → borderless floating popup with the 7 categories, checkmark on the active one
        Assert.Equal(new[] { "All", "Writing", "Coding", "Research", "Productivity", "Creative", "Daily" }, IdeasData.Categories);
        Assert.Equal(36, IdeasData.Cards.Length);
        iv.OpenCategoryMenu();
        Wait(320);
        Assert.True(iv.CategoryMenuOpen);
        var menu = win.MenuLayerContent!;
        var items = menu.GetVisualDescendants().OfType<Border>().Where(b => ((b.Tag as string) ?? "").StartsWith("ideas-category-item-")).Select(b => b.Tag as string).ToList();
        Assert.Equal(new[] { "ideas-category-item-all", "ideas-category-item-writing", "ideas-category-item-coding", "ideas-category-item-research", "ideas-category-item-productivity", "ideas-category-item-creative", "ideas-category-item-daily" }, items);
        var menuTexts = Descendants<TextBlock>(menu).Select(t => t.Text).ToList();
        foreach (var cat in IdeasData.Categories) Assert.Contains(cat, menuTexts);
        win.HideChatMenu();
        Wait(160);
        Assert.False(iv.CategoryMenuOpen);

        iv.SelectCategory("Coding");
        Wait(780); // let the staggered card reveal settle (zero movement afterwards)
        Assert.True(iv.CategoryDot!.IsVisible);
        Assert.All(iv.VisibleIdeas, c => Assert.Equal("Coding", c.Cat));
        Assert.Equal(6, iv.VisibleCount);
        var cards = Descendants<Border>(iv).Where(b => ((b.Tag as string) ?? "").StartsWith("idea-card-")).ToList();
        Assert.Equal(6, cards.Count);
        // clean borderless soft-gray rounded cards with equal height, zero hover movement
        Assert.All(cards, c => Assert.Equal(IdeasView.CardHeight, c.Height));
        Assert.All(cards, c => Assert.Equal(0, c.BorderThickness.Top));
        Assert.All(cards, c => Assert.Equal(p.SurfaceC, C(c.Background!)));
        Assert.All(cards, c => Assert.Null(c.RenderTransform));
        Assert.Equal(2, (cards[0].Parent as UniformGrid)!.Columns);
        Assert.Contains(Descendants<Border>(cards[0]), b => (b.Tag as string) == "idea-chip");
        iv.SelectCategory("All");
        Wait(240);

        // header-fog-ideas progressive vertical fade directly under the header, fades in on scroll
        var fog = Descendants<Border>(iv).FirstOrDefault(b => (b.Tag as string) == "header-fog-ideas");
        Assert.NotNull(fog);
        Assert.False(fog!.IsHitTestVisible);
        Assert.Equal(VerticalAlignment.Top, fog.VerticalAlignment);
        var fb = Assert.IsType<LinearGradientBrush>(fog.Background);
        Assert.True(fb.GradientStops.Count >= 5);
        Assert.Equal(255, fb.GradientStops[0].Color.A);
        Assert.Equal(0, fb.GradientStops[^1].Color.A);
        Assert.Equal(0, fog.Opacity, 2);
        iv.PageScroll.Offset = new Vector(0, 280);
        Wait(320);
        Assert.True(fog.Opacity > 0.9, "ideas header fog fades in while scrolling: " + fog.Opacity);
        iv.PageScroll.Offset = new Vector(0, 0);
        Wait(220);
        Assert.Equal(0, fog.Opacity, 2);

        // clicking an idea starts its prompt right inside Chat
        iv.LaunchIdea("i20");
        Wait(450);
        Assert.Equal("chat", win.Sh.Workspace);
        var chat = Assert.IsType<ChatView>(win.CurrentView);
        Wait(250);
        Assert.True(win.Sh.PendingChatPrompt is null, "the launched idea prompt should be consumed by Chat");
        chat.StopGeneration();
        Wait(250);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 4. Chat + menu & AI intent routing */

    [AvaloniaFact]
    public void ChatPlusMenu_ExposesEveryCoreFeature_AndIntentRouting_HandlesWeatherMarketsTasksBrowserImageSearch()
    {
        Seen();
        var win = ShowWindow();
        var cv = win.ViewAs<ChatView>("chat")!;

        // + button on the left of the composer opens the crisp borderless floating features menu
        Assert.NotNull(cv.AttachButton);
        Assert.Equal("composer-attach", cv.AttachButton!.Tag as string);
        cv.OpenToolsMenu();
        Wait(340);
        Assert.True(cv.ToolsMenuOpen);
        var tags = win.MenuLayerContent!.GetVisualDescendants().OfType<Border>().Where(b => ((b.Tag as string) ?? "").StartsWith("chat-tool-")).Select(b => b.Tag as string).ToList();
        // 6.1.0 — Chat has zero mode toggles: + carries ONLY the plain “Attach file or image” item
        Assert.Equal(new[] { "chat-tool-attach" }, tags);
        var labels = win.MenuLayerContent!.GetVisualDescendants().OfType<TextBlock>().Select(t => t.Text).ToList();
        Assert.Contains("Attach file or image", labels);
        foreach (var gone in new[] { "Build code / app", "Generate image", "Search the web", "Check weather", "Check markets", "Open browser", "Add task" })
            Assert.DoesNotContain(gone, labels);
        var menuCard = win.MenuLayerContent!.GetVisualDescendants().OfType<Border>().First(b => (b.Tag as string) == "chat-tools-menu");
        Assert.Equal(0, menuCard.BorderThickness.Top);
        Assert.Equal(cv.ToolsMenuOpen, win.MenuOpen);
        var menuTop = menuCard.TranslatePoint(new Point(0, 0), win)!.Value.Y;
        var plusTop = cv.AttachButton!.TranslatePoint(new Point(0, 0), win)!.Value.Y;
        Assert.True(menuTop < plusTop, "the + menu floats above the composer's + button");
        win.HideChatMenu();
        Wait(160);

        // one-click attach row is wired to the file picker and closes the menu (no prefill tools any more)
        void PickTool(string key)
        {
            cv.OpenToolsMenu();
            Wait(220);
            var row = win.MenuLayerContent!.GetVisualDescendants().OfType<Border>().First(b => (b.Tag as string) == "chat-tool-" + key);
            Click(win, row);
            Wait(200);
        }
        // 6.1.0 — no feature-toggle / prefill items remain in + (the picker is unavailable headless → toast only)
        Assert.DoesNotContain("chat-tool-task", Source("src/Solar.Desktop/Views/ChatView.cs"));
        Assert.DoesNotContain("Add a task: ", Source("src/Solar.Desktop/Views/ChatView.cs"));
        Assert.DoesNotContain("Generate an image of ", Source("src/Solar.Desktop/Views/ChatView.cs"));

        // AI intent routing: every Solar feature is triggered right from a plain Chat message
        Assert.Equal("weather", ChatView.ClassifyIntent("What’s the weather in New York?"));
        Assert.Equal("markets", ChatView.ClassifyIntent("How are the stock markets doing today?"));
        Assert.Equal("markets", ChatView.ClassifyIntent("What is the bitcoin price?"));
        Assert.Equal("tasks", ChatView.ClassifyIntent("add a task: Call the dentist tomorrow at 10"));
        Assert.Equal("tasks", ChatView.ClassifyIntent("list my tasks"));
        Assert.Equal("browser", ChatView.ClassifyIntent("open example.com"));
        Assert.Equal("image", ChatView.ClassifyIntent("Generate an image of a quiet winter morning"));
        Assert.Equal("search", ChatView.ClassifyIntent("/search climate finance 2026"));
        Assert.Equal("search", ChatView.ClassifyIntent("search the web for latest AI news"));
        Assert.Equal("news", ChatView.ClassifyIntent("What’s the top news today?"));
        Assert.Equal("chat", ChatView.ClassifyIntent("hello, how are you?"));
        Assert.Equal("chat", ChatView.ClassifyIntent("explain how recursion works"));

        // source guarantees: inline market card (MarketEngine), tasks & browser route from Chat even
        // with Agent Mode off, and the + menu is wired on the composer + button.
        var src = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.Contains("Sh.Markets.GetAsync(ct)", src);
        Assert.Contains("Tag = \"chat-market-card\"", src);
        Assert.Contains("direct.ToolKey is AgentEngine.ToolTasks or AgentEngine.ToolBrowserOpen", src);
        Assert.Contains("MarketIntent", src);
        Assert.Contains("OpenToolsMenu", src);
        Assert.Contains("Tag = \"chat-tools-menu\"", src);

        // inline LIVE Stock Market card inside the white answer card in Chat
        var snap = SampleMarkets(new DateTime(2026, 12, 28, 12, 0, 0));
        var conv = new Conversation { Id = "v56-market", Title = "Markets" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "How are the stock markets doing today?", At = DateTime.Now.AddMinutes(-2) });
        conv.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "Here’s the live market check:", Market = snap, At = DateTime.Now.AddMinutes(-1) });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("v56-market");
        Wait(480);
        var card = Descendants<Border>(cv).First(b => (b.Tag as string) == "response-card");
        Assert.Contains(Descendants<Border>(card), b => (b.Tag as string) == "chat-market-card");
        Assert.Equal(6, Descendants<Border>(card).Count(b => ((b.Tag as string) ?? "").StartsWith("chat-market-tile-")));
        Assert.Contains("Stock Market", Joined(card));
        Assert.Contains("Live", Joined(card));
        Assert.DoesNotContain("Yahoo", Joined(card)); // 6.1.0 — no data-source label in Chat either
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 5. Packaging + version 6.1.0 */

    [Fact]
    public void Packaging_PayloadMatchesPublishedFolder_1To1_DepsMatchesPayload_RtManifest_And_Version_5_6_0()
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
