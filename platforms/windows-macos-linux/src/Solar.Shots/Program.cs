using System.Diagnostics;
using System.IO.Compression;
using System.Text.Json;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Headless;
using Avalonia.Input;
using Avalonia.Threading;
using Avalonia.VisualTree;
using Solar.Core;
using Solar.Core.Installer;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Services;
using Solar.Desktop.Theme;
using Solar.Desktop.Views;
using Solar.Setup.Views;

namespace Solar.Shots;

/// <summary>
/// Renders the compiled Solar 4.3.0 Avalonia windows to PNG through Avalonia.Headless + Skia.
/// Demo content is used so every screenshot is deterministic (live services power the real app).
/// News favicons and article thumbnails are prefetched live (then cached) via NewsMediaCache.
/// </summary>
public static class Program
{
    private static string _outDir = "";
    private static string _root = "";

    public static int Main(string[] args)
    {
        _root = Path.GetFullPath(Path.Combine(AppContext.BaseDirectory, "..", "..", "..", "..", ".."));
        if (!Directory.Exists(Path.Combine(_root, "src"))) _root = Directory.GetCurrentDirectory();
        _outDir = Path.GetFullPath(args.Length > 0 ? args[0] : Path.Combine(_root, "shots"));
        Directory.CreateDirectory(_outDir);
        var dataDir = Path.Combine(_root, "_tmp", "shotdata");
        if (Directory.Exists(dataDir)) Directory.Delete(dataDir, true);
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dataDir);
        NewsMedia.Reset();

        var now = new DateTime(2026, 12, 27, 2, 30, 0);
        var weather = ShotData.NewYorkWeather(now);
        ShotData.WriteStore(dataDir, weather, now);

        AppBuilder.Configure<Solar.Desktop.App>()
            .UseSkia()
            .UseHeadless(new AvaloniaHeadlessPlatformOptions { UseHeadlessDrawing = false })
            .SetupWithoutStarting();

        try
        {
            Run(now, weather);
        }
        catch (Exception ex)
        {
            Console.Error.WriteLine("SHOTS FAILED: " + ex);
            return 1;
        }
        Console.WriteLine("Shots written to " + _outDir);
        return 0;
    }

    private static void Run(DateTime now, WeatherSnapshot weather)
    {
        // 5.4.0 — the launch splash is captured deterministically frame by frame below.
        LaunchLogoOverlay.AutoPlay = false;
        // 4.4.0 — the real default launch size: 1060×700 centered (no explicit Width/Height set).
        var win = new MainWindow();
        win.Show();
        Pump(650);

        // 5.4.0 — attractive native motion logo splash (pure compiled C#/Avalonia): deterministic
        // timeline frames — start (0.20), mid-sweep (0.50) and settled (0.78) in Light.
        win.ShowLaunchLogoFrame(0.20); Pump(160);
        Capture(win, "50_launch_logo_t020_light");
        win.ShowLaunchLogoFrame(0.50); Pump(160);
        Capture(win, "51_launch_logo_t050_light");
        win.ShowLaunchLogoFrame(0.78); Pump(160);
        Capture(win, "52_launch_logo_t078_light");
        win.ShowLaunchLogoFrame(0.95); Pump(160);
        Capture(win, "52b_launch_logo_t095_fade_light");
        win.DismissLaunchLogo(); Pump(160);

        // Prefetch real source favicons + article thumbnails into memory/disk (SkiaSharp cached)
        PrefetchNewsMedia(now);

        // fresh Chat view after startup so its entrance animation is captured mid-run
        win.Navigate("chat", force: true);
        Pump(700);

        // 0. 4.9.0 — native Android-style Welcome screen (4 steps: static Solar pose, calm editorial
        //    typography, dot indicator, Back / Continue → / Get started coral pill). No video.
        win.ShowWelcome(firstLaunch: false);
        Pump(650);
        var welcome = win.Welcome!;
        for (int i = 0; i < welcome.PageCount; i++)
        {
            welcome.GoTo(i, animate: false);
            Pump(260);
            Capture(win, $"00_welcome_{i + 1}_{welcome.PageId.Replace('-', '_')}_light");
        }
        win.DismissWelcome("close");
        Pump(500);

        // 1. Chat · Light — clean empty state: rotating greeting only, rectangular composer,
        //    no character, no suggestion cards, no header icon/name/actions (+ attach on the LEFT)
        // 4.8.0 — ambient breathing coral glow behind the empty canvas (deterministic phase)
        if (win.ViewAs<ChatView>("chat") is { } cvHome && cvHome.AmbientGlowControl is AmbientGlow homeGlow) homeGlow.SetPhase(0.38);
        Pump(80);
        Capture(win, "01_chat_light");

        // 1a. 4.8.0 — staggered blur-fade greeting mid-entrance (reactbits.dev BlurText) over the glow
        if (win.ViewAs<ChatView>("chat") is { } cvGreet)
        {
            cvGreet.ReplayGreetingAnimation();
            Pump(125);
            Capture(win, "01a_chat_greeting_blur_light");
            Pump(900);
        }

        // 1c. 4.8.0 — composer focus beam (libraries.dev Border Beam — coral) while the input is focused
        if (win.ViewAs<ChatView>("chat") is { } cvFocus)
        {
            cvFocus.ApplyComposerFocus(true);
            Pump(300);
            Capture(win, "01c_chat_focus_beam_light");
            cvFocus.ApplyComposerFocus(false);
            Pump(320);
        }

        // 1b. 4.4.0 — mobile-style loading pill INSIDE the response card (animated dots + live status)
        if (win.ViewAs<ChatView>("chat") is { } cvLoad)
        {
            cvLoad.ShowLoadingPreview("Searching web…");
            Pump(450);
            Capture(win, "01b_chat_loading_light");
            cvLoad.ClearLoadingPreview();
            Pump(200);
        }

        // ================================================================== 5.6.0 reference bubbles
        // 57. Right-aligned sky-blue user pill (“Babe”) + left-aligned compact pure-white 3-dot
        //     typing pill on the soft-gray #F0F0F0 Chat canvas (matches reference photo 1).
        if (win.ViewAs<ChatView>("chat") is { } cvRef)
        {
            cvRef.ShowLoadingPreview("Thinking…", "Babe");
            Pump(620);
            Capture(win, "57_chat_reference_loading_light");
            cvRef.ClearLoadingPreview();
            Pump(240);
        }
        // 58. Reference answer card: pure-white rounded answer card (#FFFFFF, 0 border, radius 24)
        //     + detached soft-gray “Sources · 12 ›” pill right below with overlapping favicons.
        win.Sh.Data.Conversations.Insert(0, BuildReferenceAnswerConversation(now));
        win.OpenConversation("ref-answer"); Pump(700);
        Capture(win, "58_chat_reference_answer_light");
        // 59. Sources pill clicked → the drawer list opens below the pill; each row opens in Solar Browser.
        if (win.ViewAs<ChatView>("chat") is { } cvRefSrc && win.Sh.ActiveConversation is { } refConv)
        {
            var lastMsg = refConv.Messages.LastOrDefault();
            if (lastMsg is not null) cvRefSrc.ExpandSources(lastMsg.Id);
            Pump(420);
            cvRefSrc.ScrollMessagesTo(520);
            Pump(360);
            Capture(win, "59_chat_sources_drawer_light");
            cvRefSrc.ScrollMessagesTo(0);
            Pump(200);
        }
        // 60. + features menu open (Attach file or image · Generate image · Search the web ·
        //     Check weather · Check markets · Open browser · Add task).
        win.OpenConversation("hello"); Pump(520);
        if (win.ViewAs<ChatView>("chat") is { } cvTools)
        {
            cvTools.OpenToolsMenu(); Pump(420);
            Capture(win, "60_chat_tools_menu_light");
            win.HideChatMenu(); Pump(160);
        }
        // 99–104. 6.0.0 — Coding Studio: Coding card in progress (ONLY the card, animated dots), finished
        //          card with Open pill → owned Windows 11 CodingWindow (Split, Mobile preview, Find, Preview).
        CaptureCodingShots(win, dark: false, now);
        win.Navigate("chat"); Pump(360);
        // 62–66. 5.6.0 — Ideas returns to the sidebar rail as an Explore-style page.
        win.Navigate("ideas"); Pump(720);
        Capture(win, "62_ideas_light");
        var ivRef = win.ViewAs<IdeasView>("ideas")!;
        ivRef.ExpandSearch(); Pump(360);
        ivRef.SearchInput.Text = "plan"; Pump(460);
        Capture(win, "63_ideas_search_light");
        ivRef.CollapseSearch(); Pump(340);
        ivRef.OpenCategoryMenu(); Pump(400);
        Capture(win, "64_ideas_category_menu_light");
        win.HideChatMenu(); Pump(160);
        ivRef.SelectCategory("Coding"); Pump(420);
        Capture(win, "65_ideas_coding_light");
        ivRef.PageScroll.Offset = new Vector(0, 280); Pump(320);
        Capture(win, "66_ideas_fog_light");
        ivRef.PageScroll.Offset = new Vector(0, 0); Pump(220);
        ivRef.SelectCategory("All"); Pump(240);
        win.Navigate("chat"); Pump(420);

        // 2. Conversation (typography-only replies, no AI avatar) + expanded Sources · N
        win.OpenConversation("hello"); Pump(450);
        // 2a. 4.9.0 — dedicated History page (sidebar keeps only its History button): shimmer
        //     skeleton cards → equal-height soft-gray cards with Pinned badge and ⋯ menu → Pinned filter.
        win.Navigate("history"); Pump(500);
        var hv = win.ViewAs<HistoryView>("history")!;
        hv.ShowSkeletonPreview(); Pump(320);
        Capture(win, "03a_history_skeleton_light");
        hv.RefreshList(); Pump(420);
        Capture(win, "03b_history_light");
        // 5.4.0 — Explore-style header: search icon → compact pill expands & live-filters
        hv.ExpandSearch(); Pump(300);
        hv.SearchInput.Text = "hello"; Pump(360);
        Capture(win, "03f_history_search_expanded_light");
        hv.CollapseSearch(); Pump(300);
        // 5.4.0 — Filter icon → borderless floating All · Pinned popup with checkmark on active
        hv.OpenFilterMenu(); Pump(140);
        Pump(200); // let the floating popup paint cleanly before capture
        Capture(win, "03g_history_filter_menu_light");
        win.HideChatMenu(); Pump(150);
        if (win.OpenChatRowMenu("hello"))
        {
            Pump(350);
            Capture(win, "03c_history_menu_light");
            win.HideChatMenu();
            Pump(150);
        }
        hv.SelectFilter("pinned"); Pump(320);
        Capture(win, "03e_history_pinned_light");
        hv.OpenFilterMenu(); Pump(320);
        Capture(win, "03h_history_filter_menu_pinned_light");
        win.HideChatMenu(); Pump(150);
        hv.SelectFilter("all"); Pump(320);
        win.OpenConversation("hello"); Pump(450);
        if (win.CurrentView is ChatView cv1 && win.Sh.ActiveConversation is { } helloConv)
        {
            var assistant = helloConv.Messages.LastOrDefault();
            if (assistant is not null) cv1.ExpandSources(assistant.Id);
        }
        Pump(450);

        // 3. 5.1.0 — the sidebar is LOCKED to the floating 64 px icon rail (no header toggle, no Ctrl+B):
        //    capture the rail-only Chat with a conversation (header = “Solar” only).
        Capture(win, "02_chat_rail_light");
        Capture(win, "03_chat_conversation_light");

        // 3b. 5.6.0 — refined code-block header (language pill + Copy→Copied check morph)
        if (win.ViewAs<ChatView>("chat") is { } cvCode)
        {
            var copyBtn = cvCode.GetVisualDescendants().OfType<Button>().FirstOrDefault(b => (b.Tag as string) == "code-copy-btn");
            if (copyBtn is not null)
            {
                var cpt = copyBtn.TranslatePoint(new Point(copyBtn.Bounds.Width / 2, copyBtn.Bounds.Height / 2), win);
                if (cpt is not null)
                {
                    win.MouseMove(cpt.Value, RawInputModifiers.None);
                    win.MouseDown(cpt.Value, MouseButton.Left, RawInputModifiers.None);
                    win.MouseUp(cpt.Value, MouseButton.Left, RawInputModifiers.None);
                    Pump(240);
                    Capture(win, "56_markdown_code_copied_light");
                    Pump(1500); // let the green check morph back to Copy before the next shot
                }
            }
        }

        // 4. Advanced Search Sources · 5 expanded (automatic search always on)
        win.Sh.Data.Conversations.Insert(0, ShotData.SearchChat(now));
        win.OpenConversation("search-chat"); Pump(450);
        if (win.CurrentView is ChatView cv2 && win.Sh.ActiveConversation is { } searchConv)
        {
            var assistant = searchConv.Messages.LastOrDefault();
            if (assistant is not null) cv2.ExpandSources(assistant.Id);
        }
        Pump(450);
        Capture(win, "04_chat_sources_light");

        // 5. Inline Weather Card — 4.5.0 native smooth spline chart + hover tooltip + bars/wind
        win.OpenConversation("weather-chat"); Pump(450);
        win.ViewAs<ChatView>("chat")?.ScrollToTop(); Pump(350);
        Capture(win, "05_chat_weather_light");
        var weatherCard = win.ViewAs<ChatView>("chat")?.GetVisualDescendants().OfType<WeatherCard>().FirstOrDefault();
        if (weatherCard?.Chart is not null)
        {
            weatherCard.SetChartHover(11); Pump(280);
            Capture(win, "05a_weather_temp_hover_light");
            weatherCard.SetChartHover(-1);
            weatherCard.SetMetric(1); Pump(90);
            Capture(win, "05e_weather_sliding_mid_light");
            Pump(300);
            Capture(win, "05c_weather_precip_light");
            weatherCard.SetMetric(2); weatherCard.SetChartHover(14); Pump(320);
            Capture(win, "05d_weather_wind_light");
            weatherCard.SetChartHover(-1);
            weatherCard.SetMetric(0); Pump(250);
        }

        // 5b. Chat with a REAL AI-generated image (1024×1024 PNG from the live image engine)
        win.OpenConversation("image-chat"); Pump(750);
        Capture(win, "05b_chat_ai_image_light");

        // 5c. 5.0.0 — Chat with real Agent Action cards (task · memory · system snapshot) and a
        //     pending Allow once / Deny approval card (permission = Ask).
        win.Sh.Data.Conversations.Insert(0, BuildAgentConversation(now));
        win.OpenConversation("agent-chat"); Pump(550);
        Capture(win, "26_chat_agent_cards_light");
        // top of the same conversation: ✓ Added task / ✓ Saved to Memory Agent Action cards
        win.ViewAs<ChatView>("chat")?.ScrollToTop(); Pump(350);
        Capture(win, "26b_chat_agent_cards_top_light");

        // 6. Chat with image attachment read live in the composer + image bubble
        var picBytes = File.ReadAllBytes(Path.Combine(_root, "fixtures", "pic.png"));
        var picAnalysis = FileVisionEngine.AnalyzeAsync("pic.png", picBytes, null, false).GetAwaiter().GetResult();
        var attachConv = new Conversation { Id = "attach-chat", Title = "What is in this photo?", CreatedAt = now.AddMinutes(-20), UpdatedAt = now.AddMinutes(-19) };
        attachConv.Messages.Add(new ChatMessage
        {
            Role = ChatRole.User, Content = "What is in this photo? Describe it and suggest a caption.", At = now.AddMinutes(-20),
            AttachmentName = "pic.png", AttachmentSummary = picAnalysis.Summary, AttachmentDataUrl = picAnalysis.DataUrl,
        });
        attachConv.Messages.Add(new ChatMessage
        {
            Role = ChatRole.Assistant, At = now.AddMinutes(-19),
            Content = $"This is a warm illustration of the **Solar character** — a rounded dark head with white half-moon eyes and a small smile on a coral-and-cream background.\n\n**Image details**\n- Dimensions: {picAnalysis.Width}×{picAnalysis.Height} px\n- Dominant colors: {string.Join(", ", picAnalysis.Colors.Take(5))}\n\n**Suggested caption:** “Hello from Solar — calm, curious and always ready to help.”",
        });
        win.Sh.Data.Conversations.Insert(0, attachConv);
        win.OpenConversation("attach-chat"); Pump(600);
        if (win.CurrentView is ChatView cvAttach)
        {
            win.Sh.Store.SetConnector("files.visionCloud", false);
            cvAttach.AttachBytesAsync("pic.png", Path.Combine(_root, "fixtures", "pic.png"), picBytes).GetAwaiter().GetResult();
        }
        Pump(450);
        Capture(win, "06_chat_attached_light");

        // 7. Anonymous mode
        win.Sh.ToggleAnonymous(); Pump(450);
        win.Navigate("chat"); Pump(550);
        Capture(win, "07_chat_anonymous_light");
        win.Sh.ToggleAnonymous(); Pump(450);

        // 8. 5.2.0 — Explore · Light: Live Weather Card → Live Stock Market Card (REAL live quotes
        //    from MarketEngine + native sparklines) → horizontal row of vertical rectangular news
        //    cards. The Top Story hero card is removed. Search is an icon that expands a compact
        //    pill; the 8 categories live inside ONE icon-only button that opens a floating menu.
        var articles = ShotData.SampleArticles(now);
        var batch = ShotData.MakeBatch(now, articles);
        var liveMarkets = FetchLiveMarkets();
        var liveFx = FetchLiveFx(now);
        // 61. 5.6.0 — inline live Stock Market card right inside Chat (MarketEngine).
        win.Sh.Data.Conversations.Insert(0, BuildMarketConversation(now, liveMarkets));
        win.OpenConversation("ref-market"); Pump(620);
        Capture(win, "61_chat_market_light");
        win.Sh.SeededNews = batch;
        win.Sh.SeededWeather = weather;
        win.Sh.SeededMarkets = liveMarkets;
        win.Sh.SeededFx = liveFx;
        win.Navigate("explore"); Pump(950);
        Capture(win, "08_explore_top_light");
        var exv = win.ViewAs<ExploreView>("explore")!;
        var exScroll = exv.GetVisualDescendants().OfType<ScrollViewer>().FirstOrDefault(sv => (sv.Tag as string) == "explore-scroll");
        // 6.0.0 — Currency Prices card scrolled into view (live FX rates + sparklines + change pills)
        CaptureFxShot(win, exv, exScroll, "08i_explore_fx_light");
        // 5.2.0 — search icon expands a compact search pill; typing filters the news row live
        exv.ExpandSearch(); Pump(380);
        exv.SearchInput.Text = "climate"; Pump(520);
        Capture(win, "08b_explore_search_expanded_light");
        if (exScroll is not null)
        {
            exScroll.Offset = new Vector(0, Math.Max(0, exScroll.Extent.Height - exScroll.Viewport.Height));
            Pump(360);
            Capture(win, "08c_explore_search_results_light");
            exScroll.Offset = new Vector(0, 0);
            Pump(300);
        }
        exv.CollapseSearch(); Pump(380);
        // scrolled down: vertical-rectangle news row fully visible
        if (exScroll is not null)
        {
            exScroll.Offset = new Vector(0, Math.Max(0, exScroll.Extent.Height - exScroll.Viewport.Height));
            Pump(350);
            Capture(win, "08d_explore_bottom_light");
            exScroll.Offset = new Vector(0, 380);
            Pump(300);
            Capture(win, "08e_explore_markets_news_light");
            exScroll.Offset = new Vector(0, 0);
            Pump(300);
        }
        // icon-only category button → borderless floating menu with checkmark on the active category
        exv.OpenCategoryMenu(); Pump(350);
        Capture(win, "08f_explore_category_menu_light");
        var cultureItem = exv.GetVisualDescendants().OfType<Border>().FirstOrDefault(b => (b.Tag as string) == "explore-category-item-culture");
        if (cultureItem is null && win.MenuLayerContent is not null)
            cultureItem = win.MenuLayerContent.GetVisualDescendants().OfType<Border>().FirstOrDefault(b => (b.Tag as string) == "explore-category-item-culture");
        win.HideChatMenu(); Pump(150);
        exv.SelectCategory("business", reload: false); Pump(150);
        exv.OpenCategoryMenu(); Pump(350);
        Capture(win, "08g_explore_category_menu_business_light");
        win.HideChatMenu(); Pump(120);
        // seeded fixture filtered to Business → the news row refreshes to the Business story
        if (exScroll is not null)
        {
            exScroll.Offset = new Vector(0, Math.Max(0, exScroll.Extent.Height - exScroll.Viewport.Height));
            Pump(360);
            Capture(win, "08h_explore_business_filter_light");
        }
        else Capture(win, "08h_explore_business_filter_light");
        exv.SelectCategory("top", reload: false); Pump(120);
        if (exScroll is not null) { exScroll.Offset = new Vector(0, 0); Pump(250); }

        // 9. Explore loading — shimmer skeletons for Weather + Market + vertical news row
        exv.ShowLoadingPreview(); Pump(340);
        Capture(win, "09_explore_skeleton_light");
        exv.SeedAll(batch, weather, liveMarkets, liveFx); Pump(650);

        // 10. Settings sub-pages — 4.7.0: the options are a FIXED VERTICAL list on the left of the
        //     page. Measure title + options-list Y across ALL categories (before, mid-transition and
        //     after) and write the proof to settings-bar-lock.json.
        win.Navigate("settings"); Pump(500);
        var sv = win.ViewAs<SettingsView>("settings")!;
        var lockRows = new List<(string Tab, double TitleY, double BarY, double MidTitleY, double MidBarY, double MidBarX, bool MidTransform)>();
        foreach (var tab in new[] { "appearance", "agent", "device", "browser", "voice", "history", "connectors", "memory", "privacy", "data", "about" })
        {
            sv.OpenPage(tab);
            Pump(70); // mid-transition: neither the bar nor the title may move
            var midTitle = sv.SettingsTitle.TranslatePoint(new Point(0, 0), win) ?? new Point(double.NaN, double.NaN);
            var midBar = sv.OptionsBar.TranslatePoint(new Point(0, 0), win) ?? new Point(double.NaN, double.NaN);
            bool midTransform = sv.OptionsBar.RenderTransform is not null || sv.SettingsTitle.RenderTransform is not null;
            Pump(480);
            var title = sv.SettingsTitle.TranslatePoint(new Point(0, 0), win) ?? new Point(double.NaN, double.NaN);
            var bar = sv.OptionsBar.TranslatePoint(new Point(0, 0), win) ?? new Point(double.NaN, double.NaN);
            lockRows.Add((tab, title.Y, bar.Y, midTitle.Y, midBar.Y, midBar.X, midTransform));
            Console.WriteLine($"[settings-lock] {tab,-11} title=({title.X:0.#},{title.Y:0.#}) mid=({midTitle.X:0.#},{midTitle.Y:0.#})  optionsBar=({bar.X:0.#},{bar.Y:0.#}) mid=({midBar.X:0.#},{midBar.Y:0.#}) animatedTitleBar={midTransform}");
        }
        bool sameTitle = lockRows.Select(r => (r.TitleY, r.MidTitleY)).Distinct().Count() == 1;
        bool sameBar = lockRows.Select(r => (r.BarY, r.MidBarY, r.MidBarX)).Distinct().Count() == 1;
        bool noBarAnimation = lockRows.All(r => !r.MidTransform);
        File.WriteAllText(Path.Combine(_outDir, "settings-bar-lock.json"), JsonSerializer.Serialize(new
        {
            identicalTitleY = sameTitle, identicalOptionsBarY = sameBar, optionsBarNeverAnimated = noBarAnimation,
            barDirectlyBelowTitle = lockRows.All(r => r.BarY > r.TitleY && r.BarY - r.TitleY < 100),
            rows = lockRows.Select(r => new { r.Tab, r.TitleY, r.BarY, r.MidTitleY, r.MidBarY, r.MidBarX, r.MidTransform }),
        }, new JsonSerializerOptions { WriteIndented = true }));
        Console.WriteLine($"[settings-lock] identicalTitleY={sameTitle} identicalOptionsBarY={sameBar} optionsBarNeverAnimated={noBarAnimation}");

        // 4.8.0 — the shared sliding pill + coral bar mid-glide down the 208 px column
        sv.OpenPage("appearance"); Pump(450);
        sv.OpenPage("about"); Pump(85);
        Capture(win, "10b_settings_sliding_mid_light");
        Pump(420);

        sv.OpenPage("appearance"); Pump(450);
        Capture(win, "10_settings_appearance_light");
        // 5.0.0 — Settings → Agent (AI Agent Mode toggle, 9 Allow/Ask/Off tool permission rows, live log)
        SeedAgentLog(win);
        sv.OpenPage("agent"); Pump(480);
        Capture(win, "10c_settings_agent_light");
        // 5.0.0 — Settings → Device (live diagnostics, Windows integration switches, ms-settings
        // deep-links, quick folders & tools, connected capabilities) — demo Windows readings.
        sv.OpenPage("device"); Pump(480);
        sv.ShowDeviceSnapshotPreview(DemoDeviceSnapshot()); Pump(120);
        Capture(win, "10d_settings_device_light");
        // scroll the Device page to show the ms-settings deep-links, quick tools and capabilities
        var deviceScroll = sv.PageHost.GetVisualDescendants().OfType<ScrollViewer>().FirstOrDefault();
        if (deviceScroll is not null)
        {
            deviceScroll.Offset = new Vector(0, 560);
            Pump(260);
            Capture(win, "10e_settings_device_tiles_light");
        }
        // 5.3.0 — Settings → Browser: master switches · security · Allow|Ask|Off pills · domains · activity
        SeedBrowserLog(win, now);
        sv.OpenPage("browser"); Pump(520);
        Capture(win, "10f_settings_browser_light");
        if (sv.CurrentPageScroll is { } browserScroll)
        {
            browserScroll.Offset = new Vector(0, 250); Pump(320);
            Capture(win, "10g_settings_browser_scrolled_light"); // header-fog-settings visible over scrolled cards
            browserScroll.Offset = new Vector(0, Math.Max(0, browserScroll.Extent.Height - browserScroll.Viewport.Height)); Pump(340);
            Capture(win, "10h_settings_browser_activity_light");
            browserScroll.Offset = new Vector(0, 0); Pump(220);
        }
        sv.OpenPage("history"); Pump(420);
        if (sv.HistoryPanelInstance is { } history)
        {
            history.Select("hello");
            Pump(420);
        }
        Capture(win, "11_settings_history_light");
        sv.OpenPage("connectors"); Pump(480);
        Capture(win, "12_settings_connectors_light");
        sv.OpenPage("memory"); Pump(480);
        Capture(win, "13_settings_memory_light");
        sv.OpenPage("voice"); Pump(480);
        Capture(win, "14_settings_voice_light");
        sv.OpenPage("about"); Pump(480);
        Capture(win, "21_settings_about_light");

        // 11. Tasks, built-in browser (the Ideas section was removed in 5.0.0)
        // 5.6.0 — capture the spring-eased page-enter transition mid-flight (Explore → Tasks)
        win.Navigate("explore"); Pump(420);
        win.Navigate("tasks");
        Pump(70);
        Capture(win, "55_page_enter_mid_tasks_light");
        Pump(620);
        Capture(win, "16_tasks_light");

        // 16b. 4.8.0 — animate-ui Checkbox "draw": the checkmark mid-stroke when a task completes
        if (win.ViewAs<TasksView>("tasks") is { } tvCheck)
        {
            var openCheck = tvCheck.Checks.FirstOrDefault(c => !c.IsDone);
            if (openCheck is not null)
            {
                var cpt = openCheck.TranslatePoint(new Point(openCheck.Bounds.Width / 2, openCheck.Bounds.Height / 2), win);
                if (cpt is not null)
                {
                    win.MouseMove(cpt.Value, RawInputModifiers.None);
                    win.MouseDown(cpt.Value, MouseButton.Left, RawInputModifiers.None);
                    win.MouseUp(cpt.Value, MouseButton.Left, RawInputModifiers.None);
                    Pump(95);
                    Capture(win, "16b_tasks_checkmark_mid_light");
                    Pump(420);
                }
            }
        }
        // 17. 5.3.0 — the dedicated owned Windows 11 BrowserWindow (standalone, resizable, light)
        win.OpenBrowserPreview(ShotData.SampleBrowserPage()); Pump(750);
        var browserWin = win.BrowserWindowInstance!;
        Capture(browserWin, "17_browser_window_light");
        browserWin.Width = 1280; browserWin.Height = 760; Pump(450);
        Capture(browserWin, "17b_browser_window_resized_light");
        browserWin.Width = 1120; browserWin.Height = 740; Pump(350);
        win.CloseBrowser(); Pump(150);

        // 73–81 + 90–93. 5.7.0 — full desktop browser chrome (tabs · bookmarks · history · downloads ·
        // find · menu · start page · private tab) + seamless matching sidebar backgrounds (Light).
        Capture570BrowserShots(win, dark: false);
        Capture580NarrowBrowserShots(win);
        Capture570SidebarShots(win, dark: false);

        // 30–34. 5.3.0 — header fog on every page (add scrollable demo rows so the fog fades in)
        AddScrollableDemoRows(win, now);
        win.OpenConversation("hello"); Pump(450);
        if (win.CurrentView is ChatView cvFog) { cvFog.ScrollMessagesTo(260); Pump(360); }
        Capture(win, "30_fog_chat_light");
        win.Navigate("explore"); Pump(900);
        var exFogView = win.ViewAs<ExploreView>("explore")!;
        exFogView.PageScroll.Offset = new Vector(0, 240); Pump(380);
        Capture(win, "31_fog_explore_light");
        exFogView.PageScroll.Offset = new Vector(0, 0); Pump(220);
        win.Navigate("tasks", force: true); Pump(700);
        var tvFog = win.ViewAs<TasksView>("tasks")!;
        tvFog.PageScroll.Offset = new Vector(0, 220); Pump(380);
        Capture(win, "32_fog_tasks_light");
        win.Navigate("history", force: true); Pump(750);
        var hvFog = win.ViewAs<HistoryView>("history")!;
        hvFog.RefreshList(); Pump(450);
        hvFog.ListScroll.Offset = new Vector(0, 180); Pump(380);
        Capture(win, "33_fog_history_light");
        win.Navigate("settings"); Pump(450);
        win.OpenSettingsPage("browser"); Pump(520);
        var svFog = win.ViewAs<SettingsView>("settings")!;
        if (svFog.CurrentPageScroll is { } fogScroll)
        {
            fogScroll.Offset = new Vector(0, 210); Pump(360);
            Capture(win, "34_fog_settings_light");
            fogScroll.Offset = new Vector(0, 0); Pump(200);
        }

        // 12. Dark theme — Welcome (2 steps) + History + Chat conversation, News, Settings → Connectors
        win.Sh.Settings.Theme = "dark";
        win.ApplyTheme(); Pump(400);
        win.ShowWelcome(firstLaunch: false); Pump(450);
        win.Welcome!.GoTo(1, animate: false); Pump(260);
        Capture(win, "00b_welcome_2_built_for_windows_dark");
        win.Welcome!.GoTo(3, animate: false); Pump(260);
        Capture(win, "00c_welcome_4_private_yours_dark");
        win.DismissWelcome("close"); Pump(450);
        win.Navigate("history"); Pump(480);
        var hvDark = win.ViewAs<HistoryView>("history")!;
        hvDark.RefreshList(); Pump(320);
        Capture(win, "18d_history_dark");
        hvDark.ExpandSearch(); Pump(300);
        hvDark.SearchInput.Text = "hello"; Pump(360);
        Capture(win, "18f_history_search_expanded_dark");
        hvDark.CollapseSearch(); Pump(300);
        hvDark.OpenFilterMenu(); Pump(320);
        Capture(win, "18g_history_filter_menu_dark");
        win.HideChatMenu(); Pump(150);
        // 5.4.0 — launch motion logo in Dark at mid-sweep (0.50)
        win.ShowLaunchLogoFrame(0.50); Pump(180);
        Capture(win, "53_launch_logo_t050_dark");
        win.ShowLaunchLogoFrame(0.78); Pump(180);
        Capture(win, "54_launch_logo_t078_dark");
        win.DismissLaunchLogo(); Pump(150);
        win.OpenConversation("hello"); Pump(450);
        if (win.CurrentView is ChatView cv3 && win.Sh.ActiveConversation is { } darkConv)
        {
            var assistant = darkConv.Messages.LastOrDefault();
            if (assistant is not null) cv3.ExpandSources(assistant.Id);
        }
        Pump(450);
        Capture(win, "18_chat_dark");
        // 18b. 4.4.0 — mobile-style loading card inside the response card (dark)
        if (win.CurrentView is ChatView cvLoadDark)
        {
            cvLoadDark.ShowLoadingPreview("Thinking…");
            Pump(450);
            Capture(win, "18b_chat_loading_dark");
            cvLoadDark.ClearLoadingPreview();
            Pump(200);
            win.OpenConversation("hello"); Pump(450);
        }
        // 5.6.0 — Chat reference bubbles + Ideas page in Dark.
        if (win.ViewAs<ChatView>("chat") is { } cvRefDark)
        {
            cvRefDark.ShowLoadingPreview("Thinking…", "Babe");
            Pump(560);
            Capture(win, "67_chat_reference_loading_dark");
            cvRefDark.ClearLoadingPreview();
            Pump(240);
        }
        win.OpenConversation("ref-answer"); Pump(620);
        Capture(win, "68_chat_reference_answer_dark");
        if (win.ViewAs<ChatView>("chat") is { } cvToolsDark)
        {
            cvToolsDark.OpenToolsMenu(); Pump(420);
            Capture(win, "69_chat_tools_menu_dark");
            win.HideChatMenu(); Pump(160);
        }
        // 105–108. 6.0.0 — Coding Studio in Dark: Coding card (coding → Open) + CodingWindow Split + Mobile.
        CaptureCodingShots(win, dark: true, now);
        win.Navigate("chat"); Pump(360);
        win.Navigate("ideas"); Pump(720);
        Capture(win, "70_ideas_dark");
        var ivDark = win.ViewAs<IdeasView>("ideas")!;
        ivDark.ExpandSearch(); Pump(360);
        ivDark.SearchInput.Text = "plan"; Pump(460);
        Capture(win, "71_ideas_search_dark");
        ivDark.CollapseSearch(); Pump(340);
        ivDark.OpenCategoryMenu(); Pump(400);
        Capture(win, "72_ideas_category_menu_dark");
        win.HideChatMenu(); Pump(160);
        win.Navigate("chat"); Pump(360);
        win.OpenConversation("hello"); Pump(360);
        win.Navigate("explore"); Pump(950);
        Capture(win, "19_explore_top_dark");
        var exvDark = win.ViewAs<ExploreView>("explore")!;
        var exScrollDark = exvDark.GetVisualDescendants().OfType<ScrollViewer>().FirstOrDefault(sv => (sv.Tag as string) == "explore-scroll");
        // 6.0.0 — Currency Prices card (Dark)
        CaptureFxShot(win, exvDark, exScrollDark, "19f_explore_fx_dark");
        if (exScrollDark is not null)
        {
            exScrollDark.Offset = new Vector(0, Math.Max(0, exScrollDark.Extent.Height - exScrollDark.Viewport.Height));
            Pump(350);
            Capture(win, "19b_explore_bottom_dark");
            exScrollDark.Offset = new Vector(0, 0);
            Pump(250);
        }
        exvDark.OpenCategoryMenu(); Pump(350);
        Capture(win, "19c_explore_category_menu_dark");
        win.HideChatMenu(); Pump(150);
        exvDark.ExpandSearch(); Pump(380);
        exvDark.SearchInput.Text = "climate"; Pump(520);
        Capture(win, "19d_explore_search_expanded_dark");
        if (exScrollDark is not null)
        {
            exScrollDark.Offset = new Vector(0, Math.Max(0, exScrollDark.Extent.Height - exScrollDark.Viewport.Height));
            Pump(360);
            Capture(win, "19e_explore_search_results_dark");
            exScrollDark.Offset = new Vector(0, 0);
            Pump(280);
        }
        exvDark.CollapseSearch(); Pump(300);

        // 5.3.0 — dark header fog: Chat · Explore · Tasks · History
        win.OpenConversation("hello"); Pump(450);
        if (win.CurrentView is ChatView cvFogDark) { cvFogDark.ScrollMessagesTo(260); Pump(360); }
        Capture(win, "40_fog_chat_dark");
        win.Navigate("explore"); Pump(900);
        var exFogDark = win.ViewAs<ExploreView>("explore")!;
        exFogDark.PageScroll.Offset = new Vector(0, 240); Pump(380);
        Capture(win, "41_fog_explore_dark");
        exFogDark.PageScroll.Offset = new Vector(0, 0); Pump(220);
        win.Navigate("tasks", force: true); Pump(700);
        var tvFogDark = win.ViewAs<TasksView>("tasks")!;
        tvFogDark.PageScroll.Offset = new Vector(0, 220); Pump(380);
        Capture(win, "42_fog_tasks_dark");
        win.Navigate("history", force: true); Pump(750);
        var hvFogDark = win.ViewAs<HistoryView>("history")!;
        hvFogDark.RefreshList(); Pump(450);
        hvFogDark.ListScroll.Offset = new Vector(0, 180); Pump(380);
        Capture(win, "43_fog_history_dark");

        // 5.3.0 — standalone Windows 11 BrowserWindow in Dark
        win.OpenBrowserPreview(ShotData.SampleBrowserPage()); Pump(750);
        var browserWinDark = win.BrowserWindowInstance!;
        Capture(browserWinDark, "17c_browser_window_dark");
        browserWinDark.Width = 900; browserWinDark.Height = 600; Pump(420);
        Capture(browserWinDark, "17d_browser_window_resized_dark");
        win.CloseBrowser(); Pump(150);

        // 82–89 + 94–97. 5.7.0 — full desktop browser chrome + seamless matching sidebar backgrounds (Dark).
        Capture570BrowserShots(win, dark: true);
        Capture570SidebarShots(win, dark: true);

        win.Navigate("settings"); Pump(350);
        win.OpenSettingsPage("connectors"); Pump(550);
        Capture(win, "20_settings_dark");
        // 4.5.0 — dark verification shots: Voice & Audio (read-aloud only), Tasks charts, Weather chart
        win.OpenSettingsPage("voice"); Pump(500);
        Capture(win, "20b_settings_voice_dark");
        // 5.0.0 — Settings → Agent and Settings → Device in Dark
        win.OpenSettingsPage("agent"); Pump(480);
        Capture(win, "20d_settings_agent_dark");
        win.OpenSettingsPage("device"); Pump(480);
        win.ViewAs<SettingsView>("settings")?.ShowDeviceSnapshotPreview(DemoDeviceSnapshot()); Pump(120);
        Capture(win, "20e_settings_device_dark");
        // 5.3.0 — Settings → Browser in Dark (full view + scrolled header fog)
        win.OpenSettingsPage("browser"); Pump(520);
        Capture(win, "20f_settings_browser_dark");
        var svDarkBrowser = win.ViewAs<SettingsView>("settings");
        if (svDarkBrowser?.CurrentPageScroll is { } darkBrowserScroll)
        {
            darkBrowserScroll.Offset = new Vector(0, 250); Pump(340);
            Capture(win, "20g_settings_browser_fog_dark");
            darkBrowserScroll.Offset = new Vector(0, 0); Pump(220);
        }
        // 5.0.0 — Agent Action cards in Dark
        win.OpenConversation("agent-chat"); Pump(520);
        Capture(win, "18e_chat_agent_cards_dark");
        win.Navigate("tasks"); Pump(700);
        Capture(win, "20c_tasks_dark");
        win.OpenConversation("weather-chat"); Pump(500);
        win.ViewAs<ChatView>("chat")?.ScrollToTop(); Pump(350);
        Capture(win, "18c_weather_dark");

        // 22. 4.4.0 — the same app at 1440×900 (larger desktop) for comparison: Chat, News, Settings
        win.Sh.Settings.Theme = "light";
        win.ApplyTheme(); Pump(300);
        win.Width = 1440; win.Height = 900;
        Pump(600);
        win.OpenConversation("hello"); Pump(550);
        if (win.CurrentView is ChatView cvBig && win.Sh.ActiveConversation is { } bigConv)
        {
            var assistant = bigConv.Messages.LastOrDefault();
            if (assistant is not null) cvBig.ExpandSources(assistant.Id);
        }
        Pump(450);
        Capture(win, "22_chat_conversation_1440_light");
        win.Navigate("explore"); Pump(950);
        Capture(win, "23_explore_1440_light");
        win.Navigate("settings"); Pump(400);
        win.OpenSettingsPage("appearance"); Pump(500);
        Capture(win, "24_settings_1440_light");

        // back to light for the setup wizard shots
        win.Sh.Settings.Theme = "light";
        win.ApplyTheme(); Pump(200);
        win.Close(); Pump(150);

        CaptureSetup(now);
    }

    /// <summary>5.7.0 — a small seeded page for the extra browser tabs (no network fetch).</summary>
    private static BrowserPage ShotBrowserPage(string url, string title, string bodyHtml)
    {
        var html = "<html><head><title>" + title + "</title></head><body>" + bodyHtml + "</body></html>";
        var page = BrowserEngine.ParseHtml(html, url);
        page.FinalUrl = url;
        page.Url = url;
        page.Live = true;
        page.Bytes = html.Length;
        page.FetchedAt = new DateTime(2026, 12, 28, 16, 0, 0);
        return page;
    }

    /// <summary>5.7.0 — fresh screenshots of the full desktop Solar Browser (tabs · bookmarks bar ·
    /// site info popover · find bar · history panel · downloads panel · ⋯ menu · start page · private).</summary>
    private static void Capture570BrowserShots(MainWindow win, bool dark)
    {
        var sfx = dark ? "dark" : "light";
        if (!win.Sh.Data.BrowserBookmarks.Any(b => b.Url.Contains("theverge.com")))
        {
            BrowserData.AddBookmark(win.Sh.Data, "https://www.bbc.com/news", "BBC News — World");
            BrowserData.AddBookmark(win.Sh.Data, "https://www.theverge.com/", "The Verge — Tech");
            BrowserData.AddBookmark(win.Sh.Data, "https://www.reuters.com/", "Reuters — Business");
            BrowserData.AddBookmark(win.Sh.Data, "https://www.wikipedia.org/wiki/Climate_finance", "Climate finance — Wikipedia");
        }
        if (!win.Sh.Data.BrowserHistory.Any(h => h.Url.Contains("reuters.com/business/climate-framework-2026")))
        {
            var t0 = new DateTime(2026, 12, 28, 15, 40, 0);
            BrowserData.LogHistory(win.Sh.Data, "https://www.reuters.com/business/climate-framework-2026", "Climate framework clears final hurdle — Reuters", at: t0.AddMinutes(-42));
            BrowserData.LogHistory(win.Sh.Data, "https://www.theverge.com/tech/solar-windows-browser", "Solar for Windows 5.8 — The Verge", at: t0.AddMinutes(-31));
            BrowserData.LogHistory(win.Sh.Data, "https://www.wikipedia.org/wiki/Climate_finance", "Climate finance — Wikipedia", at: t0.AddMinutes(-18));
            BrowserData.LogHistory(win.Sh.Data, "https://www.bbc.com/news/articles/climate-framework", "Global talks end with a new climate finance framework — BBC News", at: t0.AddMinutes(-6));
        }
        if (!win.Sh.Data.BrowserDownloads.Any())
        {
            BrowserData.AddDownload(win.Sh.Data, "https://www.reuters.com/files/Solar-Presentation-2027.pdf", "Solar-Presentation-2027.pdf", @"C:\Users\Mohammed\Downloads\Solar-Presentation-2027.pdf", 2_400_000, BrowserData.StatusCompleted);
            var dl = BrowserData.AddDownload(win.Sh.Data, "https://www.bbc.com/files/Climate-Report-2026.pdf", "Climate-Report-2026.pdf", @"C:\Users\Mohammed\Downloads\Climate-Report-2026.pdf", 5_000_000, BrowserData.StatusDownloading);
            if (dl is not null) BrowserData.UpdateDownload(win.Sh.Data, dl.Id, 3_200_000, 5_000_000);
            BrowserData.AddDownload(win.Sh.Data, "https://files.example/archive-old.zip", "archive-old.zip", "", 0, BrowserData.StatusCanceled, "Denied");
        }

        win.OpenBrowserPreview(ShotData.SampleBrowserPage()); Pump(650);
        var bw = win.BrowserWindowInstance!;
        // always capture the browser at its new 1120×740 default (even after the resized dark shots)
        bw.Width = BrowserWindow.DefaultWindowWidth; bw.Height = BrowserWindow.DefaultWindowHeight; Pump(260);
        bw.View.RefreshBookmarksBar();

        // three tabs: the BBC climate article (active) · The Verge (seeded) · a purple Private tab
        var t2 = bw.NewTab();
        t2.View.ShowSeededPage(ShotBrowserPage("https://www.theverge.com/tech/solar-windows-browser", "Solar for Windows 5.8: a browser built into your AI workspace — The Verge",
            "<h1>Solar for Windows 5.8: a browser built into your AI workspace</h1><p>The new Solar Browser window adds tabs, bookmarks, history, downloads and a find bar — all in native Windows 11 chrome.</p><p>Private tabs keep a purple indicator and never touch your browsing history.</p><h2>A calmer way to browse</h2><p>Bookmarks, history and downloads live in your own solar-data.json, on your PC.</p>"));
        Pump(300);
        var t3 = bw.NewPrivateTab();
        t3.View.ShowSeededPage(ShotBrowserPage("https://search.example/private", "Private research", "<h1>Private research</h1><p>Pages visited in this tab are not saved to history.</p>"));
        Pump(300);
        bw.SwitchTab(0); Pump(340);
        Capture(bw, (dark ? "82" : "73") + "_browser_multitab_bookmarks_" + sfx);

        bw.View.OpenSiteInfo(); Pump(380);
        Capture(bw, (dark ? "83" : "74") + "_browser_site_info_" + sfx);
        bw.View.CloseSiteInfo(); Pump(160);

        bw.View.OpenFindBar(); bw.View.FindInput.Text = "climate"; Pump(380);
        Capture(bw, (dark ? "86" : "75") + "_browser_find_bar_" + sfx);
        bw.View.CloseFindBar(); Pump(160);

        bw.OpenHistoryPanel(); Pump(400);
        Capture(bw, (dark ? "84" : "76") + "_browser_history_panel_" + sfx);
        bw.SetHistorySearch("climate"); Pump(340);
        Capture(bw, (dark ? "84b" : "76b") + "_browser_history_search_" + sfx);
        bw.CloseHistoryPanel(); Pump(160);

        bw.OpenDownloadsPanel(); Pump(400);
        Capture(bw, (dark ? "85" : "78") + "_browser_downloads_panel_" + sfx);
        bw.CloseDownloadsPanel(); Pump(160);

        bw.ToggleBrowserMenu(bw.View.MenuButton); Pump(400);
        Capture(bw, (dark ? "89" : "79") + "_browser_menu_" + sfx);
        bw.CloseBrowserMenu(); Pump(160);

        bw.NewTab(); Pump(440);
        Capture(bw, (dark ? "87" : "80") + "_browser_start_page_" + sfx);

        bw.NewPrivateTab(); Pump(400);
        Capture(bw, (dark ? "88" : "81") + "_browser_private_tab_" + sfx);

        win.CloseBrowser(); Pump(180);
    }

    /// <summary>5.8.0 — the Solar Browser at its NARROW 680×480 minimum window: multi-tab strip
    /// with ellipsis titles and a visible + button, toolbar, bookmarks bar, site popover, history
    /// panel, overflow menu and start page — zero clipping or crowding.</summary>
    private static void Capture580NarrowBrowserShots(MainWindow win)
    {
        win.OpenBrowserPreview(ShotData.SampleBrowserPage()); Pump(600);
        var bw = win.BrowserWindowInstance!;
        bw.Width = BrowserWindow.MinWindowWidth; bw.Height = BrowserWindow.MinWindowHeight; Pump(420);
        var t2 = bw.NewTab();
        t2.View.ShowSeededPage(ShotBrowserPage("https://www.theverge.com/tech/solar-windows-browser", "Solar for Windows 5.8: a browser built into your AI workspace — The Verge",
            "<h1>Solar for Windows 5.8: a browser built into your AI workspace</h1><p>The Solar Browser window adds tabs, bookmarks, history, downloads and a find bar — all in native Windows 11 chrome.</p>"));
        Pump(260);
        var t3 = bw.NewPrivateTab();
        t3.View.ShowSeededPage(ShotBrowserPage("https://search.example/private", "Private research", "<h1>Private research</h1><p>Pages visited in this tab are not saved to history.</p>"));
        Pump(260);
        bw.SwitchTab(0); Pump(340); Pump(160);
        Capture(bw, "98_browser_narrow_680_light");
        bw.View.OpenSiteInfo(); Pump(380);
        Capture(bw, "98b_browser_narrow_680_site_info_light");
        bw.View.CloseSiteInfo(); Pump(160);
        bw.OpenHistoryPanel(); Pump(380);
        Capture(bw, "98c_browser_narrow_680_history_light");
        bw.CloseHistoryPanel(); Pump(160);
        bw.ToggleBrowserMenu(bw.View.MenuButton); Pump(380);
        Capture(bw, "98d_browser_narrow_680_menu_light");
        bw.CloseBrowserMenu(); Pump(160);
        bw.NewTab(); Pump(420);
        Capture(bw, "98e_browser_narrow_680_start_light");
        win.CloseBrowser(); Pump(180);
    }

    /// <summary>5.7.0 — Chat · Explore · Ideas · History showing the sidebar rail sharing the exact
    /// background colour of the active page (Light: #F0F0F0 / #FFFFFF · Dark: #0B0B0D / #0C0C0E).</summary>
    private static void Capture570SidebarShots(MainWindow win, bool dark)
    {
        if (dark)
        {
            win.Navigate("chat"); Pump(420); Capture(win, "94_sidebar_match_chat_dark");
            win.Navigate("explore"); Pump(900); Capture(win, "95_sidebar_match_explore_dark");
            win.Navigate("ideas"); Pump(640); Capture(win, "96_sidebar_match_ideas_dark");
            win.Navigate("history"); Pump(540); Capture(win, "97_sidebar_match_history_dark");
            win.Navigate("chat"); Pump(300);
        }
        else
        {
            win.Navigate("chat"); Pump(420); Capture(win, "90_sidebar_match_chat_light");
            win.Navigate("explore"); Pump(900); Capture(win, "91_sidebar_match_explore_light");
            win.Navigate("ideas"); Pump(640); Capture(win, "92_sidebar_match_ideas_light");
            win.Navigate("history"); Pump(540); Capture(win, "93_sidebar_match_history_light");
            win.Navigate("chat"); Pump(300);
        }
    }

    /// <summary>5.6.0 — the 2026-12-28 reference Q&amp;A: sky-blue question pill, pure-white answer card
    /// and the detached “Sources · 12 ›” soft-gray pill with overlapping circular favicons.</summary>
    private static Conversation BuildReferenceAnswerConversation(DateTime now)
    {
        var conv = new Conversation { Id = "ref-answer", Title = "Who is ceo of apple", CreatedAt = now.AddMinutes(-6), UpdatedAt = now.AddMinutes(-5) };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Who is ceo of apple", At = now.AddMinutes(-6) });
        var domains = new (string Domain, string Publisher)[]
        {
            ("apple.com", "Apple"), ("bbc.com", "BBC"), ("theverge.com", "The Verge"), ("reuters.com", "Reuters"),
            ("cbsnews.com", "CBS News"), ("theguardian.com", "The Guardian"), ("nytimes.com", "The New York Times"), ("cnbc.com", "CNBC"),
            ("bloomberg.com", "Bloomberg"), ("wsj.com", "The Wall Street Journal"), ("techcrunch.com", "TechCrunch"), ("ft.com", "Financial Times"),
        };
        var sources = domains.Select(d => new SourceRef
        {
            Title = d.Publisher + " — Apple names new chief executive", Url = "https://www." + d.Domain + "/", Publisher = d.Publisher, Domain = d.Domain,
        }).ToList();
        conv.Messages.Add(new ChatMessage
        {
            Role = ChatRole.Assistant, At = now.AddMinutes(-5),
            Content = "The current CEO of Apple is **John Ternus**, who took over the role on September 1, 2026. He was previously Apple's senior vice president of hardware engineering, and the transition was announced in April 2026, with Tim Cook becoming executive chairman.",
            Sources = sources,
        });
        return conv;
    }

    /// <summary>5.6.0 — live Stock Market card inline in Chat (MarketEngine snapshot).</summary>
    private static Conversation BuildMarketConversation(DateTime now, MarketSnapshot snap)
    {
        var conv = new Conversation { Id = "ref-market", Title = "How are the stock markets doing today?", CreatedAt = now.AddMinutes(-4), UpdatedAt = now.AddMinutes(-3) };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "How are the stock markets doing today?", At = now.AddMinutes(-4) });
        var sb = new System.Text.StringBuilder("Here’s the live market check — " + snap.Source + ":");
        foreach (var q in snap.Quotes)
            sb.Append($"\n\n- **{q.Name}** ({q.Symbol}) · {MarketEngine.PriceText(q.Price)} · {(q.Change >= 0 ? "▲" : "▼")} {MarketEngine.ChangePercentText(q.ChangePercent)}");
        conv.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = sb.ToString(), Market = snap, At = now.AddMinutes(-3) });
        return conv;
    }

    private static Conversation BuildAgentConversation(DateTime now)
    {
        var conv = new Conversation { Id = "agent-chat", Title = "Agent tools", CreatedAt = now.AddMinutes(-12), UpdatedAt = now.AddMinutes(-9) };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "add a task: Call the dentist tomorrow at 10", At = now.AddMinutes(-12) });
        conv.Messages.Add(new ChatMessage
        {
            Role = ChatRole.Assistant, At = now.AddMinutes(-12),
            Agent = new AgentCard
            {
                Kind = "action", ToolKey = AgentEngine.ToolTasks, Action = "task.add", Title = "Add task", Detail = "Call the dentist tomorrow at 10",
                Status = "done", ResultTitle = "Added task: Call the dentist tomorrow at 10", ResultDetail = "Tasks · 3 active · 1 done", At = now.AddMinutes(-12),
            },
        });
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "remember that I prefer morning meetings", At = now.AddMinutes(-11) });
        conv.Messages.Add(new ChatMessage
        {
            Role = ChatRole.Assistant, At = now.AddMinutes(-11),
            Agent = new AgentCard
            {
                Kind = "action", ToolKey = AgentEngine.ToolMemory, Action = "memory.save", Title = "Save to Memory", Detail = "I prefer morning meetings",
                Status = "done", ResultTitle = "Saved to Memory", ResultDetail = "I prefer morning meetings", At = now.AddMinutes(-11),
            },
        });
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "check my battery and RAM", At = now.AddMinutes(-10) });
        conv.Messages.Add(new ChatMessage
        {
            Role = ChatRole.Assistant, At = now.AddMinutes(-10),
            Agent = new AgentCard
            {
                Kind = "action", ToolKey = AgentEngine.ToolDevice, Action = "device.snapshot", Title = "System snapshot", Detail = "all",
                Status = "done", ResultTitle = "System snapshot",
                ResultDetail = "Windows 11 Pro · 25H2 · 62% RAM · 41.2 GB free · Online\nOS & build: Windows 11 Pro · 25H2 · build 26200.1234\nArchitecture: X64\nNetwork: Online · Wi-Fi\nBattery: 82% · charging\nCPU usage: 14%\nMemory (RAM): 9.6 GB of 15.7 GB · 62%\nSystem drive: 41.2 GB free of 118.0 GB\nScreen: 1920 × 1080",
                At = now.AddMinutes(-10),
            },
        });
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "open Bluetooth settings", At = now.AddMinutes(-9) });
        conv.Messages.Add(new ChatMessage
        {
            Role = ChatRole.Assistant, At = now.AddMinutes(-9),
            Agent = new AgentCard
            {
                Kind = "approval", ToolKey = AgentEngine.ToolWindows, Action = "windows.launch", Title = "Open Bluetooth settings", Detail = "Bluetooth settings",
                Status = "pending",
                Payload = AgentEngine.Serialize(new AgentRequest { ToolKey = AgentEngine.ToolWindows, Action = "windows.launch", Title = "Open Bluetooth settings", Detail = "Bluetooth settings", Arg1 = "setting:bluetooth", Arg2 = "bluetooth" }),
                At = now.AddMinutes(-9),
            },
        });
        return conv;
    }

    private static void SeedBrowserLog(MainWindow win, DateTime now)
    {
        win.Sh.Data.BrowserLog.Clear();
        BrowserControlService.AddLog(win.Sh.Data, BrowserControlService.ActOpenUrl, "https://www.wikipedia.org/wiki/Climate_finance", BrowserControlService.Allowed, "Opened in Solar Browser");
        BrowserControlService.AddLog(win.Sh.Data, BrowserControlService.ActReadPage, "https://www.wikipedia.org/wiki/Climate_finance", BrowserControlService.Asked, "Read page content needs your approval.");
        BrowserControlService.AddLog(win.Sh.Data, BrowserControlService.ActExtractSummary, "https://www.wikipedia.org/wiki/Climate_finance", BrowserControlService.Allowed, "Summary of 4,812 chars");
        BrowserControlService.AddLog(win.Sh.Data, BrowserControlService.ActReadLinks, "https://www.wikipedia.org/wiki/Climate_finance", BrowserControlService.Allowed, "12 links found");
        BrowserControlService.AddLog(win.Sh.Data, BrowserControlService.ActOpenUrl, "http://plain-site.example", BrowserControlService.Blocked, "Strict HTTPS is on — only HTTPS pages can open.");
        BrowserControlService.AddLog(win.Sh.Data, BrowserControlService.ActSearchWeb, "climate finance 2026", BrowserControlService.Allowed, "Searching the web in Solar Browser");
        win.RefreshBrowserActivity();
    }

    /// <summary>5.3.0 — extra demo tasks & chats only for the header-fog screenshots (scrollable pages).</summary>
    private static void AddScrollableDemoRows(MainWindow win, DateTime now)
    {
        for (int i = 0; i < 10; i++)
            win.Sh.Data.Tasks.Add(new TodoTask { Title = $"Follow up on project item {i + 1}", Priority = i % 3 == 0 ? TaskPriority.High : TaskPriority.Medium, Due = now.Date.AddDays(i + 1), CreatedAt = now.AddMinutes(-20 - i) });
        for (int i = 0; i < 8; i++)
        {
            var c = new Conversation { Id = "fog-demo-" + i, Title = $"Planning note {i + 1}", CreatedAt = now.AddHours(-2 - i), UpdatedAt = now.AddHours(-2 - i) };
            c.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "A quick planning question.", At = now.AddHours(-2 - i) });
            c.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "Here is a short plan to get started.", At = now.AddHours(-2 - i) });
            win.Sh.Data.Conversations.Add(c);
        }
    }

    private static void SeedAgentLog(MainWindow win)
    {
        var now = new DateTime(2026, 12, 27, 2, 30, 0);
        win.Sh.Data.AgentLog.Insert(0, new AgentLogEntry { At = now.AddMinutes(-9), ToolKey = AgentEngine.ToolWindows, Title = "Open Bluetooth settings", Detail = "Waiting for your approval", Status = "pending" });
        win.Sh.Data.AgentLog.Insert(0, new AgentLogEntry { At = now.AddMinutes(-10), ToolKey = AgentEngine.ToolDevice, Title = "System snapshot", Detail = "Windows 11 Pro · 62% RAM · 41.2 GB free · Online", Status = "done" });
        win.Sh.Data.AgentLog.Insert(0, new AgentLogEntry { At = now.AddMinutes(-11), ToolKey = AgentEngine.ToolMemory, Title = "Saved to Memory", Detail = "I prefer morning meetings", Status = "done" });
        win.Sh.Data.AgentLog.Insert(0, new AgentLogEntry { At = now.AddMinutes(-12), ToolKey = AgentEngine.ToolTasks, Title = "Task added", Detail = "Added task: Call the dentist tomorrow at 10", Status = "done" });
    }

    private static DeviceSnapshot DemoDeviceSnapshot() => new()
    {
        Os = "Windows 11 Pro · 25H2", OsVersion = "26200.1234", Architecture = "X64", Online = true, NetworkInterface = "Wi-Fi",
        BatteryPercent = 82, BatteryCharging = true, CpuPercent = 14, RamTotalMb = 16077, RamUsedMb = 9968,
        DiskTotalGb = 118.0, DiskFreeGb = 41.2, ScreenWidth = 1920, ScreenHeight = 1080,
    };

    private static void PrefetchNewsMedia(DateTime now)
    {
        try
        {
            int favOk = 0, imgOk = 0;
            var tasks = new List<Task>();
            foreach (var domain in ShotData.SampleDomains)
            {
                var d = domain;
                tasks.Add(Task.Run(async () =>
                {
                    try
                    {
                        var url = NewsMediaCache.FaviconUrl(d);
                        var b = await NewsMedia.LoadAsync(url, 64);
                        if (b is not null) System.Threading.Interlocked.Increment(ref favOk);
                        else
                        {
                            // direct site favicon fallback
                            var fb = NewsMediaCache.FaviconFallbackUrl(d);
                            var b2 = await NewsMedia.LoadAsync(fb, 64);
                            if (b2 is not null) System.Threading.Interlocked.Increment(ref favOk);
                        }
                    }
                    catch (Exception) { }
                }));
            }
            foreach (var a in ShotData.SampleArticles(now))
            {
                var url = a.ImageUrl;
                if (string.IsNullOrEmpty(url)) continue;
                tasks.Add(Task.Run(async () =>
                {
                    try
                    {
                        var b = await NewsMedia.LoadAsync(url!, 160);
                        if (b is not null) System.Threading.Interlocked.Increment(ref imgOk);
                    }
                    catch (Exception) { }
                }));
            }
            var sw = Stopwatch.StartNew();
            Task.WaitAll(tasks.ToArray(), TimeSpan.FromSeconds(40));
            Console.WriteLine($"[media] prefetched favicons={favOk}/{ShotData.SampleDomains.Length} thumbnails={imgOk} in {sw.ElapsedMilliseconds} ms");
        }
        catch (Exception ex)
        {
            Console.WriteLine("[media] prefetch skipped: " + ex.Message);
        }
    }

    private static void CaptureSetup(DateTime now)
    {
        var setup = new SetupWindow { AutoStartMusic = false };
        setup.Show(); Pump(500);
        setup.ShowStep(SetupStep.Welcome); Pump(550);
        Capture(setup, "s1_setup_welcome");

        setup.Options = setup.Options with { InstallDir = @"C:\Users\Mohammed\AppData\Local\Programs\Solar" };
        setup.ShowStep(SetupStep.Options); Pump(550);
        Capture(setup, "s2_setup_options");

        setup.ShowInstallingPreview(0.25); Pump(550);
        Capture(setup, "s3a_setup_installing_25");
        setup.ShowInstallingPreview(0.60); Pump(550);
        Capture(setup, "s3_setup_installing");
        setup.ShowInstallingPreview(0.90); Pump(550);
        Capture(setup, "s3c_setup_installing_90");

        // real install of a tiny demo payload into a temp folder → Done screen
        var baseDir = Path.Combine(_root, "_tmp", "shot-install");
        if (Directory.Exists(baseDir)) Directory.Delete(baseDir, true);
        var installDir = Path.Combine(baseDir, "Programs", "Solar");
        var target = new InstallTarget { DesktopDir = Path.Combine(baseDir, "Desktop"), StartMenuProgramsDir = Path.Combine(baseDir, "StartMenu", "Programs") };
        using var payload = BuildDemoPayload();
        var result = InstallerCore.Install(payload, new InstallOptions(installDir, true, true, true), null, target);
        setup.Result = result;
        setup.ShowStep(SetupStep.Done); Pump(550);
        Capture(setup, "s4_setup_done");
        setup.Close(); Pump(120);
    }

    /// <summary>6.0.0 — scrolls the Explore page so the Currency Prices card sits comfortably in view and captures it.</summary>
    private static void CaptureFxShot(MainWindow win, ExploreView exv, ScrollViewer? exScroll, string shotName)
    {
        try
        {
            var fxCard = exv.GetVisualDescendants().OfType<Border>().FirstOrDefault(b => (b.Tag as string) == "explore-fx-card");
            if (exScroll is not null && fxCard is not null && exScroll.Content is Visual content)
            {
                var pt = fxCard.TranslatePoint(new Point(0, 0), content);
                exScroll.Offset = new Vector(0, Math.Max(0, (pt?.Y ?? 0) - 130));
                Pump(420);
                Capture(win, shotName);
                exScroll.Offset = new Vector(0, 0);
                Pump(260);
            }
            else Capture(win, shotName);
        }
        catch (Exception ex) { Console.WriteLine("[fx-shot] failed: " + ex.Message); }
    }

    /// <summary>6.0.0 — live-probes the real FX feeds (Yahoo Finance → Frankfurter → Open ExchangeRate)
    /// from this sandbox for the Explore Currency Prices shot; falls back to the deterministic fixture
    /// only when the network is unreachable, printing the probe log so the run proves real rates.</summary>
    private static FxSnapshot FetchLiveFx(DateTime now)
    {
        try
        {
            using var engine = new MarketEngine();
            var task = Task.Run(() => engine.GetFxAsync());
            if (task.Wait(TimeSpan.FromSeconds(40)) && task.Result.Ok)
            {
                var snap = task.Result;
                Console.WriteLine($"[fx-probe] LIVE={snap.Live} source={snap.Source} quotes={snap.Quotes.Count} fetchedAt={snap.FetchedAt:o}");
                foreach (var q in snap.Quotes)
                    Console.WriteLine($"[fx-probe]   {q.Key,-7} {q.Symbol,-8} {q.Name,-8} price={q.Price:0.#####} prev={q.PreviousClose:0.#####} chg={q.ChangePercent:+0.00;-0.00}% spark={q.Spark.Count} src={q.Source} @ {q.QuoteTime:o}");
                return snap;
            }
            Console.WriteLine("[fx-probe] live FX fetch returned no quotes — using offline fixture" + (task.IsCompleted ? " (error: " + task.Result.Error + ")" : " (timed out)"));
        }
        catch (Exception ex)
        {
            Console.WriteLine("[fx-probe] live FX fetch failed: " + ex.Message);
        }
        return ShotData.SampleFx(now);
    }

    /// <summary>5.1.0/5.2.0 — live-probes the real MarketEngine from this sandbox for the Explore shot
    /// (Yahoo Finance chart API). Falls back to the deterministic ShotData fixture only when the
    /// network is unreachable, and prints the live probe so the run log proves real quotes.</summary>
    private static MarketSnapshot FetchLiveMarkets()
    {
        try
        {
            using var engine = new MarketEngine();
            // Task.Run keeps the async HttpClient continuations OFF the Avalonia UI dispatcher
            // (a synchronous Wait on the UI thread would deadlock until the timeout).
            var task = Task.Run(() => engine.GetAsync());
            if (task.Wait(TimeSpan.FromSeconds(30)) && task.Result.Ok)
            {
                var snap = task.Result;
                Console.WriteLine($"[market-probe] LIVE={snap.Live} source={snap.Source} quotes={snap.Quotes.Count} fetchedAt={snap.FetchedAt:o}");
                foreach (var q in snap.Quotes)
                    Console.WriteLine($"[market-probe]   {q.Key,-7} {q.Symbol,-8} {q.Name,-10} price={q.Price:0.##} prev={q.PreviousClose:0.##} chg={q.ChangePercent:+0.00;-0.00}% spark={q.Spark.Count} pts @ {q.QuoteTime:o}");
                return snap;
            }
            Console.WriteLine("[market-probe] live fetch returned no quotes — using demo fixture" + (task.IsCompleted ? " (error: " + task.Result.Error + ")" : " (timed out)"));
        }
        catch (Exception ex)
        {
            Console.WriteLine("[market-probe] live fetch failed: " + ex.Message);
        }
        return ShotData.SampleMarkets(new DateTime(2026, 12, 27, 14, 30, 0));
    }

    public static MemoryStream BuildDemoPayload()
    {
        var ms = new MemoryStream();
        using (var zip = new ZipArchive(ms, ZipArchiveMode.Create, leaveOpen: true))
        {
            void Add(string name, string text)
            {
                var e = zip.CreateEntry(name, CompressionLevel.Optimal);
                using var w = new StreamWriter(e.Open());
                w.Write(text);
            }
            Add("Solar.exe", "MZ demo payload placeholder for the screenshot harness");
            Add("Solar.dll", "demo");
            Add("Solar.Core.dll", "demo");
            Add("Assets/icon.png", "demo");
            Add("README.txt", "Solar 6.0.0 — demo payload");
        }
        ms.Position = 0;
        return ms;
    }

    /// <summary>6.0.0 — fresh Coding Studio screenshots (Light + Dark): the Chat Coding card while
    /// coding (“Coding…” + animated dots, no raw code), the finished card with the coral Open pill, and
    /// the owned CodingWindow (Split view, Mobile preview, Find/Replace bar, Preview view).</summary>
    private static void CaptureCodingShots(MainWindow win, bool dark, DateTime now)
    {
        string sfx = dark ? "dark" : "light";
        var project = win.Sh.Data.Projects.FirstOrDefault(p => p.Id == "shot-calc");
        if (project is null)
        {
            project = ShotData.SampleCodingProject(now);
            win.Sh.Data.Projects.Insert(0, project);
        }
        try { CodingEngine.SaveProject(project); } catch (Exception) { }

        // 1) Coding in progress: ONLY the sleek “Coding…” card
        var progress = new Conversation { Id = "shot-coding-progress", Title = "Build a calculator app", CreatedAt = now.AddMinutes(-1), UpdatedAt = now };
        progress.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Build a calculator app with HTML, CSS and JavaScript", At = now.AddMinutes(-1) });
        progress.Messages.Add(new ChatMessage
        {
            Role = ChatRole.Assistant, Content = "", At = now, CodeStatus = "coding", CodeTitle = project.Title, CodeSummary = "Writing app.js…",
        });
        win.Sh.Data.Conversations.RemoveAll(c => c.Id == progress.Id);
        win.Sh.Data.Conversations.Insert(0, progress);
        win.Navigate("chat"); Pump(300);
        win.OpenConversation(progress.Id); Pump(520);
        Capture(win, (dark ? "105" : "99") + "_chat_coding_card_coding_" + sfx);

        // 2) Coding finished: the same card flips to title · chips · summary · coral Open pill
        var done = new Conversation { Id = "shot-coding-done", Title = "Build a calculator app", CreatedAt = now.AddMinutes(-2), UpdatedAt = now };
        done.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Build a calculator app with HTML, CSS and JavaScript", At = now.AddMinutes(-2) });
        done.Messages.Add(new ChatMessage
        {
            Role = ChatRole.Assistant, Content = "", At = now, CodeStatus = "done", CodeProjectId = project.Id, CodeTitle = project.Title,
            CodeSummary = project.Summary, CodeChips = CodingEngine.Chips(project),
        });
        win.Sh.Data.Conversations.RemoveAll(c => c.Id == done.Id);
        win.Sh.Data.Conversations.Insert(0, done);
        win.OpenConversation(done.Id); Pump(520);
        Capture(win, (dark ? "106" : "100") + "_chat_coding_card_open_" + sfx);

        // 3) The owned CodingWindow
        var cw = win.OpenCodingProject(project.Id);
        if (cw is null) return;
        Pump(620);
        cw.ShowView("split"); cw.SetDevice("desktop"); Pump(480);
        Capture(cw, (dark ? "107" : "101") + "_coding_window_split_" + sfx);
        cw.ShowView("split"); cw.SetDevice("mobile"); Pump(360);
        Capture(cw, (dark ? "108" : "102") + "_coding_window_mobile_" + sfx);
        if (!dark)
        {
            cw.SetDevice("desktop"); cw.ShowView("split"); Pump(200);
            cw.ShowFindBar("display"); Pump(280);
            Capture(cw, "103_coding_window_find_light");
            cw.CloseFindBar(); Pump(160);
            cw.ShowView("preview"); cw.SetDevice("desktop"); Pump(340);
            Capture(cw, "104_coding_window_preview_light");
            cw.ShowView("split"); cw.SetDevice("desktop"); Pump(200);
        }
        try { cw.Close(); } catch (Exception) { }
        Pump(320);
    }

    private static void Pump(int ms = 150)
    {
        var sw = Stopwatch.StartNew();
        do
        {
            Dispatcher.UIThread.RunJobs();
            Thread.Sleep(10);
        } while (sw.ElapsedMilliseconds < ms);
        Dispatcher.UIThread.RunJobs();
    }

    private static void Capture(Window win, string name)
    {
        try
        {
            var path = Path.Combine(_outDir, name + ".png");
            var frame = win.CaptureRenderedFrame();
            if (frame is null) { Console.Error.WriteLine($"No frame for {name}"); return; }
            frame.Save(path);
            Console.WriteLine($"  {name}.png  {frame.PixelSize.Width}x{frame.PixelSize.Height}");
        }
        catch (Exception ex)
        {
            Console.Error.WriteLine($"Capture {name} failed: {ex.Message}");
        }
    }
}
