using System.Net;
using System.Net.Http;
using System.Text.Json;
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
using Solar.Core.Data;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Services;
using Solar.Desktop.Theme;
using Solar.Desktop.Views;
using Solar.Setup;
using Solar.Setup.Views;
using Xunit;

namespace Solar.Tests;

/// <summary>
/// Solar 4.1.0 acceptance tests — asserts every one of the 16 requested polish changes:
/// silent autoplay installer music, airy Chat header, Photo Studio removed, exact mobile pill
/// switches, clean sidebar header, rectangular composer, always-on automatic search, no dark-mode
/// button, static character (removed from Chat), no top search field, Solar sidebar toggle that
/// collapses to 0 px, no toast capsules, no suggestion cards, Settings → Chat History
/// (edit/delete/save), mobile News with favicons/thumbnails + 5 skeletons, and no AI avatars.
/// </summary>
public class V41UiTests
{
    private static string Fresh()
    {
        var dir = TestEnv.TempDir("v41ui");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        TestEnv.MarkIntroSeen(dir);
        NewsMedia.Reset();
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
                    else if (ic.Child is ContentControl ccc && ccc.Content is string cs) sb.Append(cs);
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

    private static List<Image> BitmapImages(Visual root)
    {
        var list = new List<Image>();
        void Walk(Visual v)
        {
            if (v is Image img && img.Source is Bitmap) list.Add(img);
            foreach (var c in v.GetVisualChildren()) Walk(c);
        }
        Walk(root);
        return list;
    }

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

    private static int CountSwitches(Visual root) => Descendants<SolarSwitch>(root).Count;

    private static void Wait(int ms)
    {
        var sw = System.Diagnostics.Stopwatch.StartNew();
        do { Dispatcher.UIThread.RunJobs(); Thread.Sleep(10); } while (sw.ElapsedMilliseconds < ms);
        Dispatcher.UIThread.RunJobs();
    }

    private static void WaitIdle() => Wait(450);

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

    private static string Source(string relative) => File.ReadAllText(Path.Combine(TestEnv.Root, relative));

    private static string Between(string text, string start, string end)
    {
        int a = text.IndexOf(start, StringComparison.Ordinal);
        Assert.True(a >= 0, $"marker not found: {start}");
        int b = text.IndexOf(end, a, StringComparison.Ordinal);
        Assert.True(b > a, $"marker not found: {end}");
        return text[a..b];
    }

    /* ================================================================== 1. installer music */

    [AvaloniaFact]
    public void SetupMusic_AutoplaysInTheBackground_WithZeroMusicCardOrMuteControls()
    {
        // default: autoplay is ON, the embedded track loops continuously, no mute capability exists
        var player = new MusicPlayer();
        Assert.Equal("Solar Motion Reel", player.TrackName);
        Assert.True(player.LoopsContinuously);
        Assert.True(MusicPlayer.MusicBytes() > 1_000_000);
        Assert.False(player.IsPlaying); // non-Windows sandbox is a silent no-op
        var playerSrc = Source("src/Solar.Setup/MusicPlayer.cs");
        Assert.DoesNotContain("ToggleMute", playerSrc);
        Assert.DoesNotContain("IsMuted", playerSrc);
        Assert.Contains("play {Alias} repeat", playerSrc);

        var win = new SetupWindow { AutoStartMusic = false };
        win.Show();
        Wait(200);
        Assert.True(win.AutoStartMusic == false); // overridable for tests only; default checked below
        var defaultWindow = new SetupWindow();
        Assert.True(defaultWindow.AutoStartMusic);
        defaultWindow.Close();

        var banned = new[] { "Solar Motion Reel", "Playing", "Muted", "Music", "volume", "mute", "stop music" };
        void NoMusicUi(string where)
        {
            var all = Joined(win);
            foreach (var b in banned) Assert.DoesNotContain(b, all, StringComparison.OrdinalIgnoreCase);
            // exactly one header button (the close control) — no music pill, no mute button
            Assert.DoesNotContain(Buttons(win), b => Texts(b).Any(t => t.Contains("Solar Motion", StringComparison.OrdinalIgnoreCase) || t.Contains("Playing", StringComparison.OrdinalIgnoreCase) || t.Contains("Muted", StringComparison.OrdinalIgnoreCase)));
            Assert.DoesNotContain(Buttons(win), b => (b.Tag as string) == "k-volume_loud_linear");
            _ = where;
        }

        win.ShowStep(SetupStep.Welcome); Wait(200); NoMusicUi("welcome");
        Assert.Contains("Welcome to Solar", Joined(win));
        win.ShowStep(SetupStep.Options); Wait(200); NoMusicUi("options");
        win.ShowInstallingPreview(0.4); Wait(200); NoMusicUi("installing");
        win.ShowStep(SetupStep.Done); Wait(200); NoMusicUi("done");

        var setupSrc = Source("src/Solar.Setup/Views/SetupWindow.axaml.cs");
        foreach (var bannedInSource in new[] { "MusicCard", "MusicPill", "ToggleMute", "IsMuted", "UpdateMuteUi", "UpdateEqualizer", "volume_loud", "\"Playing\"", "\"Muted\"" })
            Assert.DoesNotContain(bannedInSource, setupSrc);
        // music still starts automatically when the window opens
        Assert.Contains("_music.Start()", setupSrc);
        Assert.Contains("if (AutoStartMusic)", setupSrc);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. airy chat top */

    [AvaloniaFact]
    public void ChatTop_HasNoAppIconNameOrDeleteEditSaveButtons()
    {
        Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();
        var cv = win.ViewAs<ChatView>("chat")!;
        var header = cv.HeaderControl;

        Assert.Empty(Buttons(header)); // no pin / rename / delete / New chat buttons
        Assert.Empty(BitmapImages(header)); // no Solar app icon
        var headerText = Joined(header);
        Assert.DoesNotContain("Solar", headerText); // no app name
        Assert.DoesNotContain("New chat", headerText);
        Assert.DoesNotContain("Chat", headerText);

        // 6.1.0 — the top of the Chat screen is completely clean: no chat title, no status
        // notification capsule — only the conversation canvas under the header fog.
        var conv = new Conversation { Id = "hdr", Title = "Museum plan" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "hi", At = DateTime.Now });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("hdr");
        WaitIdle();
        var header2 = Joined(cv.HeaderControl);
        Assert.Equal("", header2); // no chat title at the top of Chat anymore
        Assert.False(cv.HeaderControl.IsVisible);
        Assert.DoesNotContain("Museum plan", Joined(cv));
        Assert.DoesNotContain("Anonymous chat", Joined(cv));
        Assert.Empty(Buttons(cv.HeaderControl));
        Assert.Empty(BitmapImages(cv.HeaderControl));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 3. Photo Studio gone */

    [AvaloniaFact]
    public void PhotoStudio_IsCompletelyRemoved_FromNavPaletteAndChat()
    {
        Fresh();
        Assert.DoesNotContain(MainWindow.Workspaces, w => w.Key == "photo" || w.Label.Contains("Photo"));
        Assert.DoesNotContain(MainWindow.SidebarSections, s => s.Key == "photo" || s.Label.Contains("Photo"));
        Assert.False(File.Exists(Path.Combine(TestEnv.Root, "src", "Solar.Desktop", "Views", "PhotoStudioView.cs")));
        Assert.False(File.Exists(Path.Combine(TestEnv.Root, "src", "Solar.Core", "Services", "PhotoEngine.cs")));
        Assert.DoesNotContain(SettingsView.Pages, p => p.Label.Contains("Photo", StringComparison.OrdinalIgnoreCase));

        var mainSrc = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.DoesNotContain("\"photo\"", mainSrc);
        Assert.DoesNotContain("OpenPhotoStudio", mainSrc);
        Assert.DoesNotContain("PhotoStudioView", mainSrc);
        var chatSrc = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.DoesNotContain("Edit photo", chatSrc);
        Assert.DoesNotContain("OpenPhotoStudio", chatSrc);
        Assert.DoesNotContain("i-palette", chatSrc);

        var win = new MainWindow();
        win.Show();
        WaitIdle();
        Assert.DoesNotContain("Photo Studio", Joined(win.SidebarContent!));
        Assert.DoesNotContain("Photo", Joined(win.SidebarContent!));
        // navigating to the removed route falls back to Chat, never a Photo screen
        win.Navigate("photo");
        Wait(150);
        Assert.Equal("chat", win.CurrentView!.Key);
        // command palette no longer offers Photo Studio
        win.ShowCommandPalette();
        Wait(150);
        Assert.DoesNotContain("Photo Studio", Joined(win));
        win.CloseModal();
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 4. exact mobile pill switches */

    [Fact]
    public void SwitchSpec_MatchesTheExactMobileFlatSwitch()
    {
        Assert.Equal(64, SwitchSpec.TrackWidth);
        Assert.Equal(28, SwitchSpec.TrackHeight);
        Assert.Equal(38.5, SwitchSpec.ThumbWidth);
        Assert.Equal(23.5, SwitchSpec.ThumbHeight);
        Assert.Equal(2.25, SwitchSpec.Rim);
        Assert.Equal(21, SwitchSpec.Travel);
        Assert.Equal(200, SwitchSpec.AnimMs);
        Assert.Equal("#0061D2", SwitchSpec.OnHex);
        Assert.Equal("#66676B", SwitchSpec.OffHex);
        Assert.Equal("#FFFFFF", SwitchSpec.ThumbHex);
        Assert.Equal("#66676B", SwitchSpec.TrackHex(0));
        Assert.Equal("#0061D2", SwitchSpec.TrackHex(1));
        Assert.Equal(2.25, SwitchSpec.ThumbX(0));
        Assert.Equal(23.25, SwitchSpec.ThumbX(1));
        // the Android app's FlatSwitch uses the same measured values
        var androidPath = "/workspace/build/darlex-kotlin/project/app/src/main/java/app/darlex/workspace/SwitchSpec.kt";
        if (File.Exists(androidPath))
        {
            var android = File.ReadAllText(androidPath);
            Assert.Contains("TRACK_WIDTH_DP = 64f", android);
            Assert.Contains("TRACK_HEIGHT_DP = 28f", android);
            Assert.Contains("THUMB_WIDTH_DP = 38.5f", android);
            Assert.Contains("THUMB_HEIGHT_DP = 23.5f", android);
            Assert.Contains("RIM_DP = 2.25f", android);
            Assert.Contains("ON_COLOR: Long = 0xFF0061D2L", android);
            Assert.Contains("OFF_COLOR: Long = 0xFF66676BL", android);
            Assert.Contains("ANIM_MS = 200", android);
        }
    }

    [AvaloniaFact]
    public void PillSwitches_MatchMobileSpec_InSettingsConnectorsAndInstallerOptions()
    {
        Fresh();
        var sw = new SolarSwitch(true);
        sw.Measure(new Size(300, 300));
        Assert.Equal(64, sw.DesiredSize.Width);
        Assert.Equal(28, sw.DesiredSize.Height);
        Assert.Equal(1, sw.Progress);
        sw.Set(false);
        Wait(320);
        Assert.Equal(0, sw.Progress, 3);
        var sw2 = new SolarSwitch(false);
        sw2.Set(true);
        Wait(320);
        Assert.Equal(1, sw2.Progress, 3);

        var setupSwitch = new SetupSwitch(true);
        setupSwitch.Measure(new Size(300, 300));
        Assert.Equal(64, setupSwitch.DesiredSize.Width);
        Assert.Equal(28, setupSwitch.DesiredSize.Height);

        var win = new MainWindow();
        win.Show();
        WaitIdle();
        // Settings → Connectors: all 43 switches are 64 × 28
        win.Navigate("settings");
        WaitIdle();
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("connectors");
        WaitIdle();
        var switches = Descendants<SolarSwitch>(win.CurrentView!);
        Assert.Equal(43, switches.Count);
        foreach (var s in switches)
        {
            Assert.Equal(64, s.Width);
            Assert.Equal(28, s.Height);
            Assert.Equal(64, s.Bounds.Width, 1);
            Assert.Equal(28, s.Bounds.Height, 1);
        }
        // Settings → Appearance (Always on top) + Privacy (Anonymous) also use the same control
        sv.OpenPage("appearance"); Wait(150);
        Assert.All(Descendants<SolarSwitch>(win.CurrentView!), s => Assert.Equal(64, s.Width));
        win.Close();
        Dispatcher.UIThread.RunJobs();

        // Installer Options: three 64 × 28 switches
        var setup = new SetupWindow { AutoStartMusic = false };
        setup.Show();
        Wait(150);
        setup.ShowStep(SetupStep.Options);
        Wait(250);
        var optSwitches = Descendants<SetupSwitch>(setup);
        Assert.Equal(3, optSwitches.Count);
        foreach (var s in optSwitches)
        {
            Assert.Equal(64, s.Width);
            Assert.Equal(28, s.Height);
            Assert.Equal(64, s.Bounds.Width, 1);
            Assert.Equal(28, s.Bounds.Height, 1);
        }
        setup.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 5. clean sidebar header */

    [AvaloniaFact]
    public void SidebarHeader_ShowsNoSectionName_NextToTheAppIconAndName()
    {
        Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();
        foreach (var ws in new[] { "chat", "explore", "tasks", "history", "settings" })
        {
            win.Navigate(ws);
            Wait(120);
            var topText = Joined(win.TopBarContent!).Trim();
            Assert.Contains("Solar", topText);
            var labels = MainWindow.Workspaces.Select(w => w.Label).ToArray();
            foreach (var label in labels)
                Assert.DoesNotContain(label, topText);
            Assert.DoesNotContain("/", topText);
        }
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 6. rectangular composer */

    [AvaloniaFact]
    public void ChatComposer_IsCompactRectangular_WithPlusOnTheLeft_AndSendOnTheRight_NoMic()
    {
        Fresh();
        var win = new MainWindow { Width = 1440, Height = 900 };
        win.Show();
        WaitIdle();
        var cv = win.ViewAs<ChatView>("chat")!;
        var shell = cv.ComposerShell;
        var input = cv.ComposerInput;

        // 6.1.0 — the composer is the rounded white card shell (CornerRadius 24) on the gray Chat canvas.
        Assert.Equal(24, shell.CornerRadius.TopLeft);
        Assert.True(shell.MinHeight >= 78, $"composer shell MinHeight {shell.MinHeight}");
        Assert.True(input.MinHeight >= 44, $"composer input MinHeight {input.MinHeight}");
        Assert.True(input.AcceptsReturn);
        Assert.Equal(TextWrapping.Wrap, input.TextWrapping);
        Assert.Equal(1, shell.BorderThickness.Top);
        // long: the composer fills the full 840 px readable column (820–860 px)
        Assert.InRange(cv.MaxColumnWidth, 820, 860);
        var wrap = Assert.IsType<Border>(shell.Parent);
        Assert.Equal(cv.MaxColumnWidth, wrap.MaxWidth);
        Assert.Equal(HorizontalAlignment.Center, wrap.HorizontalAlignment);
        Assert.Equal(HorizontalAlignment.Stretch, shell.HorizontalAlignment);
        // when the 1172 px workspace lays out, the composer row becomes the full 840 px wide
        cv.ApplyComposerWidth(1172);
        Assert.Equal(840, wrap.Width);
        // and it shrinks on narrow windows while still spanning the room it has
        cv.ApplyComposerWidth(900);
        Assert.Equal(840, wrap.Width);
        cv.ApplyComposerWidth(600);
        Assert.Equal(600, wrap.Width);
        cv.ApplyComposerWidth(1172);

        // 4.5.0 — the + attach button is on the LEFT of the bottom toolbar; the coral Send pill on
        // the RIGHT. Voice-to-text is removed: there is no mic button (exactly two controls).
        var shellButtons = Buttons(shell);
        Assert.Equal(2, shellButtons.Count);
        Assert.DoesNotContain(shellButtons, b => (b.Tag as string) == "composer-mic");
        var composerText = Joined(shell);
        Assert.DoesNotContain("Voice input", composerText, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("Microphone", composerText, StringComparison.OrdinalIgnoreCase);
        var plus = shellButtons.FirstOrDefault(b => (b.Tag as string) == "composer-attach");
        Assert.NotNull(plus);
        var send = shellButtons.FirstOrDefault(b => Texts(b).Any(t => t.Contains("Send")));
        Assert.NotNull(send);
        Assert.True(send!.CornerRadius.TopLeft >= 18, "send is a pill");
        var rightTools = Assert.IsType<StackPanel>(send.Parent);
        Assert.Equal(HorizontalAlignment.Right, rightTools.HorizontalAlignment);
        var bottomRow = Assert.IsType<Grid>(rightTools.Parent);
        Assert.Equal(1, Grid.GetRow(bottomRow)); // bottom row inside the rectangular box
        var leftTools = Assert.IsType<StackPanel>(plus!.Parent);
        Assert.Equal(HorizontalAlignment.Left, leftTools.HorizontalAlignment);
        Assert.Same(bottomRow, leftTools.Parent);
        Assert.Equal(0, Grid.GetColumn(leftTools));
        Assert.Equal(2, Grid.GetColumn(rightTools));
        var plusPos = plus.TranslatePoint(new Point(0, 0), shell)!.Value;
        var sendPos = send.TranslatePoint(new Point(0, 0), shell)!.Value;
        Assert.True(plusPos.X < sendPos.X, $"+ ({plusPos.X}) must sit left of Send ({sendPos.X})");
        Assert.True(plusPos.X < shell.Bounds.Width / 2, "+ must be on the left half of the composer");
        Assert.True(sendPos.X > shell.Bounds.Width / 2, "Send must be on the right half of the composer");
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 7. automatic search always on */

    [AvaloniaFact]
    public void AutomaticSearch_IsAlwaysOn_AndTheTogglePillIsRemoved()
    {
        Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();
        var cv = win.ViewAs<ChatView>("chat")!;
        Assert.True(cv.SearchEnabled);
        Assert.True(cv.AutoSearchAlwaysOn);
        Assert.True(win.Sh.Settings.SearchEnabled);
        Assert.DoesNotContain("Search", Texts(win.CurrentView!).Select(t => t.Trim()));
        Assert.DoesNotContain(Buttons(cv.ComposerShell), b => Texts(b).Any(t => t.Trim() == "Search"));
        var src = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.DoesNotContain("_searchOn", src);
        Assert.DoesNotContain("ToggleSearch", src);
        Assert.DoesNotContain("SetSearchEnabled", src);
        Assert.DoesNotContain("_searchPill", src);
        // 4.4.0 — the mobile Solar smart search gate replaces the unconditional search
        Assert.True(cv.SmartSearchGating);
        Assert.Contains("SearchEngine.ShouldAutoSearch(text, history)", src);
        Assert.Contains("SearchBrain.FormatWebSearchContext", src);
        Assert.DoesNotContain("bool autoSearch = !fromRegenerate;", src);
        Assert.DoesNotContain("Live search found these sources", src);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 8. no dark mode button */

    [AvaloniaFact]
    public void TopHeader_HasNoDarkModeButton_ThemeLivesInSettingsAppearance()
    {
        Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();
        var top = win.TopBarContent!;
        Assert.DoesNotContain(Buttons(top), b => (b.Tag as string) is "i-sun" or "i-moon");
        Assert.DoesNotContain(Buttons(top), b => ToolTip.GetTip(b) is string tip && tip.Contains("theme", StringComparison.OrdinalIgnoreCase));
        Assert.DoesNotContain("Dark theme", Joined(top));
        Assert.DoesNotContain("Light theme", Joined(top));

        var src = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        var topBar = Between(src, "public void BuildTopBar()", "private Button WinIconBtn(");
        Assert.DoesNotContain("ToggleTheme", topBar);
        Assert.DoesNotContain("i-moon", topBar);
        Assert.DoesNotContain("i-sun", topBar);

        // Theme stays cleanly inside Settings → Appearance
        win.Navigate("settings");
        WaitIdle();
        var appText = Joined(win.CurrentView!);
        Assert.Contains("Theme", appText);
        Assert.Contains("Light", appText);
        Assert.Contains("Dark", appText);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 9. static character, removed from chat */

    [AvaloniaFact]
    public void Character_IsStaticEverywhere_AndRemovedFromTheChatPage()
    {
        Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();
        var cv = win.ViewAs<ChatView>("chat")!;
        // Chat page: zero character images
        Assert.Empty(BitmapImages(cv));
        var chatSrc = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.DoesNotContain("Ui.Pose", chatSrc);
        Assert.DoesNotContain("solar_pose_", chatSrc);
        Assert.DoesNotContain("Ui.Mark", chatSrc);

        // the mark itself is a single static image — no eyelid layer, no transform, no timers
        var mark = Ui.Mark(40);
        var grid = Assert.IsType<Grid>(mark);
        Assert.Single(grid.Children);
        Assert.Null(mark.RenderTransform);
        var animSrc = Source("src/Solar.Desktop/Theme/SolarAnimations.cs");
        var createMark = Between(animSrc, "public static Control CreateMark", "public static void Tween");
        Assert.DoesNotContain("DispatcherTimer", createMark);
        Assert.DoesNotContain("blink", createMark, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("breath", createMark, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("ScaleTransform", createMark);
        Assert.DoesNotContain("Stopwatch", createMark);

        // installer poses stand firm too — no floating animation
        var setupSrc = Source("src/Solar.Setup/Views/SetupWindow.axaml.cs");
        Assert.DoesNotContain("FloatPose", setupSrc);
        Assert.DoesNotContain("_floatTimer", setupSrc);
        Assert.DoesNotContain("TranslateTransform", setupSrc);

        // wait a moment: the mark's transform stays null / no timers mutate it
        Wait(250);
        Assert.Null(mark.RenderTransform);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 10. no search field in top header */

    [AvaloniaFact]
    public void TopHeader_HasNoSearchField()
    {
        Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();
        var top = win.TopBarContent!;
        Assert.DoesNotContain("Search or jump to", Joined(top));
        Assert.DoesNotContain("Search", Joined(top));
        Assert.DoesNotContain(Buttons(top), b => (b.Tag as string) == "i-search");
        Assert.DoesNotContain(Descendants<TextBox>(top), _ => true); // no search input in the header
        Assert.DoesNotContain(Descendants<Border>(top), b => b.Cursor is not null && Joined(b).Contains("Search or jump to"));
        var src = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        var topBar = Between(src, "public void BuildTopBar()", "private Button WinIconBtn(");
        Assert.DoesNotContain("searchPill", topBar);
        Assert.DoesNotContain("Search or jump to", topBar);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 11. sidebar toggle */

    [AvaloniaFact]
    public void SidebarRail_IsPermanentlyMinimized_WithNoHeaderToggleButtonOrCtrlB()
    {
        Fresh();
        var win = new MainWindow { Width = 1440, Height = 900 };
        win.Show();
        WaitIdle();

        // 5.2.0 — the sidebar toggle button is gone from the top header: the header is only
        // “Solar” on the left + icon-only Anonymous + Windows 11 Min/Max/Close on the right.
        var top = win.TopBarContent!;
        Assert.DoesNotContain(Buttons(top), b => (b.Tag as string) == "k-sidebar_minimalistic_linear");
        Assert.Equal("Solar", Joined(top).Trim());
        var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.DoesNotContain("SidebarToggleButton", main);
        Assert.DoesNotContain("ToggleSidebar", main);
        var topBar = Between(main, "public void BuildTopBar()", "private Button AnonymousHeaderBtn()");
        Assert.DoesNotContain("k-sidebar_minimalistic_linear", topBar);
        Assert.DoesNotContain("Ctrl+B", main);

        // 6.1.0 — the sidebar is permanently the flush 64 px icon rail (64 px column, zero margin)
        Assert.True(win.SidebarVisible);
        Assert.Equal(MainWindow.SidebarRailWidth, win.SidebarColumnWidth);
        Assert.Equal(64, win.SidebarColumnWidth);
        Assert.True(win.SidebarMinimized);
        Assert.Equal("solar-sidebar", win.SidebarContent!.Tag as string);
        Assert.True(string.IsNullOrWhiteSpace(Joined(win.SidebarContent)), "the rail is icon-only: " + Joined(win.SidebarContent!));

        // Ctrl+B no longer toggles anything — the rail stays locked at 84 px.
        win.KeyPress(Key.B, RawInputModifiers.Control);
        Wait(250);
        Assert.Equal(MainWindow.SidebarRailWidth, win.SidebarColumnWidth);
        Assert.True(win.SidebarVisible);

        // workspaces still render while in the rail
        win.Navigate("explore");
        Wait(150);
        Assert.Equal("explore", win.CurrentView!.Key);
        Assert.Equal(MainWindow.SidebarRailWidth, win.SidebarColumnWidth);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 12. no toast capsules */

    [AvaloniaFact]
    public void ToastCapsules_AreRemoved_UiStaysCalmAndSilent()
    {
        Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();
        win.Toast("Capsule notification test");
        Wait(200);
        Assert.DoesNotContain("Capsule notification test", Joined(win));
        // even after triggering actions that used to toast, nothing floats onto the screen
        win.ToggleTheme();
        Wait(150);
        Assert.DoesNotContain("Capsule notification test", Joined(win));
        win.ToggleTheme();
        Wait(150);
        Assert.DoesNotContain("Capsule notification test", Joined(win));
        win.ClearToast();

        var xaml = Source("src/Solar.Desktop/Views/MainWindow.axaml");
        Assert.DoesNotContain("ToastHost", xaml);
        var src = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.DoesNotContain("ToastHost", src);
        Assert.DoesNotContain("_toastTimer", src);
        Assert.DoesNotContain("_toastHideTimer", src);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 13. no suggestion cards */

    [AvaloniaFact]
    public void ChatEmptyState_HasNoSuggestionCards_OnlyRotatingGreeting()
    {
        Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();
        var chatText = Joined(win.CurrentView!).Replace("\n", " ");
        foreach (var (title, _, _) in Greetings.QuickChips)
            Assert.DoesNotContain(title, chatText);
        // no starter suggestion chip borders: none of the old quick-chip queries are present either
        foreach (var (_, _, query) in Greetings.QuickChips)
            Assert.DoesNotContain(query, chatText);
        var src = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.DoesNotContain("QuickChips", src);
        // the empty state is the greeting text only
        var cv = win.ViewAs<ChatView>("chat")!;
        Assert.Empty(Buttons(cv.HeaderControl));
        Assert.Empty(BitmapImages(cv));
        var now = DateTime.Now;
        Assert.Contains(Enumerable.Range(0, 40).Select(i => Greetings.PickGreeting(now, false, i)).Distinct(), g => chatText.Contains(g));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 14. Settings → Chat History */

    [AvaloniaFact]
    public void Settings_ChatHistory_ViewsEditsDeletesAndSavesMessagesAndChats()
    {
        var dir = Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();
        var conv = new Conversation { Id = "hist-chat", Title = "Weekend in Boston", CreatedAt = DateTime.Now.AddHours(-2), UpdatedAt = DateTime.Now.AddHours(-1) };
        var m1 = new ChatMessage { Role = ChatRole.User, Content = "Plan a weekend in Boston", At = DateTime.Now.AddHours(-2) };
        var m2 = new ChatMessage { Role = ChatRole.Assistant, Content = "Visit the Public Garden and the waterfront.", At = DateTime.Now.AddHours(-1) };
        conv.Messages.Add(m1);
        conv.Messages.Add(m2);
        win.Sh.Data.Conversations.Insert(0, conv);
        win.Sh.Save();

        win.Navigate("settings");
        WaitIdle();
        var sv = win.ViewAs<SettingsView>("settings")!;
        Assert.Contains(SettingsView.Pages, p => p.Key == "history" && p.Label == "Chat History");
        sv.OpenPage("history");
        WaitIdle();
        var history = sv.HistoryPanelInstance;
        Assert.NotNull(history);
        Assert.Equal("history", sv.CurrentPage);

        var text = Joined(win);
        Assert.Contains("Chat History", Joined(win.CurrentView!)); // nav row + page
        Assert.Contains("Save all chats", text);
        Assert.Contains("Weekend in Boston", text);
        Assert.Contains("Plan a weekend in Boston", text);
        Assert.Contains("Visit the Public Garden", text);
        var buttonTexts = ButtonTexts(win.CurrentView!).ToList();
        Assert.Contains("Markdown", buttonTexts);
        Assert.Contains("JSON", buttonTexts);
        Assert.Contains("TXT", buttonTexts);

        // select the chat → per-chat save row and messages with Edit / Delete appear
        Assert.True(history!.Select("hist-chat"));
        Wait(200);
        text = Joined(win.CurrentView!);
        Assert.Contains("Save this chat", text);
        Assert.Contains("You", text);
        Assert.Contains("Solar", text);

        // edit a message → model + disk updated + UI refreshed
        Assert.True(history.EditMessage("hist-chat", m2.Id, "Edited: visit the Public Garden, then the waterfront."));
        Wait(150);
        Assert.Equal("Edited: visit the Public Garden, then the waterfront.", conv.Messages.First(x => x.Id == m2.Id).Content);
        Assert.Contains("Edited: visit the Public Garden", Joined(win.CurrentView!));
        Assert.Contains("Edited: visit the Public Garden", File.ReadAllText(Path.Combine(dir, "solar-data.json")));

        // rename the chat title
        Assert.True(history.Rename("hist-chat", "Boston weekend plan"));
        Wait(150);
        Assert.Equal("Boston weekend plan", conv.Title);
        Assert.Contains("Boston weekend plan", Joined(win.CurrentView!));
        Assert.Contains("Boston weekend plan", File.ReadAllText(Path.Combine(dir, "solar-data.json")));
        Assert.False(history.Rename("hist-chat", "   "));

        // save / export the chat as Markdown, JSON and TXT
        var outDir = TestEnv.TempDir("hist-export");
        var mdPath = history.ExportConversation("hist-chat", "md", outDir);
        var jsonPath = history.ExportConversation("hist-chat", "json", outDir);
        var txtPath = history.ExportConversation("hist-chat", "txt", outDir);
        Assert.True(File.Exists(mdPath));
        Assert.True(File.Exists(jsonPath));
        Assert.True(File.Exists(txtPath));
        Assert.Equal(txtPath, history.LastExportPath);
        var md = File.ReadAllText(mdPath);
        Assert.Contains("# Boston weekend plan", md);
        Assert.Contains("Edited: visit the Public Garden", md);
        Assert.Contains("**You**", md);
        var parsed = JsonSerializer.Deserialize<Conversation>(File.ReadAllText(jsonPath));
        Assert.NotNull(parsed);
        Assert.Equal("Boston weekend plan", parsed!.Title);
        Assert.Equal(2, parsed.Messages.Count);
        var txt = File.ReadAllText(txtPath);
        Assert.Contains("[You ·", txt);
        Assert.Contains("Edited: visit the Public Garden", txt);

        // save all chats
        var allMd = history.ExportAll("md", outDir);
        var allJson = history.ExportAll("json", outDir);
        var allTxt = history.ExportAll("txt", outDir);
        Assert.True(File.Exists(allMd) && File.Exists(allJson) && File.Exists(allTxt));
        Assert.Contains("Boston weekend plan", File.ReadAllText(allMd));

        // delete one message
        Assert.True(history.DeleteMessage("hist-chat", m1.Id));
        Wait(150);
        Assert.Single(conv.Messages);
        Assert.DoesNotContain("Plan a weekend in Boston", Joined(win.CurrentView!));
        Assert.DoesNotContain("Plan a weekend in Boston", File.ReadAllText(Path.Combine(dir, "solar-data.json")));

        // delete the whole chat
        Assert.True(history.DeleteConversation("hist-chat"));
        Wait(150);
        Assert.Empty(win.Sh.Data.Conversations);
        Assert.Contains("No saved chats yet", Joined(win.CurrentView!));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [Fact]
    public void ChatHistoryService_ExportsMarkdownJsonTxt_AndEditsMessagesInPlace()
    {
        var chat = new Conversation { Id = "c1", Title = "A/B test: notes & more", CreatedAt = DateTime.Now, UpdatedAt = DateTime.Now };
        var m1 = new ChatMessage { Role = ChatRole.User, Content = "Hello there", At = DateTime.Now };
        var m2 = new ChatMessage { Role = ChatRole.Assistant, Content = "General Kenobi", At = DateTime.Now };
        chat.Messages.Add(m1);
        chat.Messages.Add(m2);

        Assert.Equal("md", ChatHistoryService.NormalizeFormat(".Markdown"));
        Assert.Equal("json", ChatHistoryService.NormalizeFormat("JSON"));
        Assert.Equal("txt", ChatHistoryService.NormalizeFormat("text"));
        Assert.Equal("md", ChatHistoryService.NormalizeFormat("???"));
        var safe = ChatHistoryService.SafeFileName(chat.Title);
        Assert.DoesNotContain("/", safe);
        Assert.DoesNotContain(":", safe);
        Assert.DoesNotContain("&", safe);

        var tmp = TestEnv.TempDir("chathist");
        var md = ChatHistoryService.Export(chat, "md", tmp);
        var js = ChatHistoryService.Export(chat, "json", tmp);
        var tx = ChatHistoryService.Export(chat, "txt", tmp);
        Assert.Contains("Hello there", File.ReadAllText(md));
        Assert.Contains("General Kenobi", File.ReadAllText(js));
        Assert.Contains("General Kenobi", File.ReadAllText(tx));
        var allMd = ChatHistoryService.ExportAll(new[] { chat }, "md", tmp);
        var allJson = ChatHistoryService.ExportAll(new[] { chat }, "json", tmp);
        var allTxt = ChatHistoryService.ExportAll(new[] { chat }, "txt", tmp);
        Assert.Contains("# A/B test", File.ReadAllText(allMd));
        Assert.StartsWith("[", File.ReadAllText(allJson).Trim());
        Assert.Contains("[Solar ·", File.ReadAllText(allTxt));

        Assert.True(ChatHistoryService.EditMessage(chat, m1.Id, "Edited hello"));
        Assert.Equal("Edited hello", m1.Content);
        Assert.False(ChatHistoryService.EditMessage(chat, "missing", "x"));
        Assert.False(ChatHistoryService.EditMessage(chat, m1.Id, "   "));
        Assert.True(ChatHistoryService.DeleteMessage(chat, m2.Id));
        Assert.Single(chat.Messages);
        Assert.False(ChatHistoryService.DeleteMessage(chat, m2.Id));
        var list = new List<Conversation> { chat };
        Assert.True(ChatHistoryService.DeleteConversation(list, "c1"));
        Assert.Empty(list);
        Assert.False(ChatHistoryService.DeleteConversation(list, "c1"));
    }

    /* ================================================================== 15. Explore (5.2.0) */

    [AvaloniaFact]
    public void Explore_EditorialLayout_SearchIcon_CategoryMenu_WeatherMarketAndVerticalNewsRow()
    {
        Fresh();
        var win = new MainWindow { Width = 1440, Height = 900 };
        win.Show();
        WaitIdle();

        var now = DateTime.Now;
        var article = new NewsArticle
        {
            Id = "bbc-41", Publisher = "BBC", Title = "Global talks end with a climate finance framework",
            Summary = "Delegates from more than 190 countries backed a fund for adaptation projects.",
            Url = "https://www.bbc.com/news/climate-41", Category = "top", Region = "europe",
            Published = now.AddHours(-2), Domain = "bbc.com", FeedId = "bbc-news",
        };
        var article2 = new NewsArticle
        {
            Id = "verge-41", Publisher = "The Verge", Title = "Chipmakers unveil on-device AI for laptops",
            Summary = "New silicon promises private assistants that run without the cloud.",
            Url = "https://www.theverge.com/ai/on-device", Category = "technology", Region = "americas",
            Published = now.AddHours(-3), Domain = "theverge.com", FeedId = "the-verge",
        };
        var batch = new NewsBatch(new List<NewsArticle> { article, article2 }, 2, 1,
            new() { (new FeedDef("bbc-news", "BBC", "BBC", "bbc.com", "https://feeds.bbci.co.uk/news/rss.xml", "top", "europe", "GB", "en", true), 1) },
            now, true);
        var weather = new WeatherSnapshot
        {
            PlaceName = "New York", Admin = "New York", Country = "United States", FetchedAt = now, Live = true,
            Current = new WeatherCurrent { TempC = 7.2, FeelsC = 5.0, Humidity = 63, WindKmh = 12.9, WeatherCode = 2, IsDay = true, Uv = 1.4 },
            Days = { new DailyPoint { Date = now.Date, MaxC = 9.4, MinC = 2.2, Code = 2, PrecipProb = 25 } },
            Hours = { new HourlyPoint { Time = now, TempC = 7.2, PrecipProb = 5, WindKmh = 12.9 } },
        };
        var market = new MarketSnapshot
        {
            Live = true, FetchedAt = now, Source = MarketEngine.SourceName,
            Quotes =
            {
                new MarketQuote { Key = "sp500", Symbol = "^GSPC", Name = "S&P 500", Price = 7430.93, PreviousClose = 7378.44, Change = 52.49, ChangePercent = 0.71, Spark = new() { 7378.44, 7410.5, 7430.93 }, QuoteUrl = MarketEngine.QuotePageUrl("^GSPC") },
                new MarketQuote { Key = "btc", Symbol = "BTC-USD", Name = "Bitcoin", Price = 50233.69, PreviousClose = 49297.47, Change = 936.22, ChangePercent = 1.90, Spark = new() { 49297.47, 49800.0, 50233.69 }, QuoteUrl = MarketEngine.QuotePageUrl("BTC-USD") },
            },
        };
        win.Sh.SeededNews = batch;
        win.Sh.SeededWeather = weather;
        win.Sh.SeededMarkets = market;
        win.Navigate("explore");
        Wait(500);
        var ex = win.ViewAs<ExploreView>("explore")!;
        var view = win.CurrentView!;

        // ---- header: title “Explore”, search ICON button (collapsed pill by default), icon-only category button beside Refresh
        Assert.Contains("Explore", Joined(view));
        var searchBtn = Descendants<Button>(view).FirstOrDefault(b => (b.Tag as string) == "explore-search-btn");
        Assert.NotNull(searchBtn);
        Assert.Empty(Descendants<TextBlock>(searchBtn!)); // icon-only magnifier
        Assert.False(ex.SearchExpanded);
        Assert.All(Descendants<TextBox>(view), t => Assert.False(t.IsEffectivelyVisible)); // no visible search field by default
        var catBtn = Descendants<Button>(view).FirstOrDefault(b => (b.Tag as string) == "explore-category-btn");
        Assert.NotNull(catBtn);
        Assert.Empty(Descendants<TextBlock>(catBtn!)); // icon-only: zero category text on the button
        Assert.NotNull(Descendants<Button>(view).FirstOrDefault(b => (b.Tag as string) == "explore-refresh"));
        // no category chips anywhere in the header
        foreach (var (_, label) in NewsEngine.Categories)
            Assert.DoesNotContain(ButtonTexts(view), t => t == label);

        // clicking the icon-only category button opens the floating menu with all 8 categories + checkmark
        Click(win, catBtn!);
        Wait(300);
        Assert.True(ex.CategoryMenuOpen);
        foreach (var (key, label) in NewsEngine.Categories)
        {
            var item = win.MenuLayerContent!.GetVisualDescendants().OfType<Border>().FirstOrDefault(b => (b.Tag as string) == "explore-category-item-" + key);
            Assert.NotNull(item);
            Assert.Contains(label, Joined(item!));
        }
        var activeItem = win.MenuLayerContent!.GetVisualDescendants().OfType<Border>().First(b => (b.Tag as string) == "explore-category-item-top");
        Assert.NotEmpty(activeItem.GetVisualDescendants().OfType<Viewbox>()); // checkmark on the active category
        var culture = win.MenuLayerContent!.GetVisualDescendants().OfType<Border>().First(b => (b.Tag as string) == "explore-category-item-culture");
        Click(win, culture);
        Wait(200);
        Assert.Equal("culture", ex.ActiveCategory);
        Assert.False(ex.CategoryMenuOpen);
        ex.SelectCategory("top", reload: false);
        Wait(120);

        // ---- exact vertical order (5.2.0 — no Top Story hero): Weather → Market → horizontal row of vertical cards
        Assert.Empty(Descendants<Border>(view).Where(b => (b.Tag as string) == "explore-hero-card"));
        var weatherCard = Descendants<Border>(view).FirstOrDefault(b => (b.Tag as string) == "explore-weather-card");
        var marketCard = Descendants<Border>(view).FirstOrDefault(b => (b.Tag as string) == "explore-market-card");
        var row = Descendants<StackPanel>(view).FirstOrDefault(b => (b.Tag as string) == "explore-news-row");
        Assert.NotNull(weatherCard); Assert.NotNull(marketCard); Assert.NotNull(row);
        double YOf(Visual v) => v.TranslatePoint(new Point(0, 0), view)!.Value.Y;
        Assert.True(YOf(weatherCard!) < YOf(marketCard!), "Weather sits above the Stock Market");
        Assert.True(YOf(marketCard!) < YOf(row!), "Stock Market sits above the news row");

        // weather: the real WeatherCard with the PCHIP WeatherChart inside
        Assert.NotNull(ex.WeatherCardInstance);
        Assert.NotNull(ex.WeatherCardInstance!.Chart);
        Assert.Contains("Temperature", Joined(weatherCard!));

        // market: live quote tiles + sparkline
        var tiles = Descendants<Border>(view).Where(b => ((b.Tag as string) ?? "").StartsWith("market-tile-")).ToList();
        Assert.Equal(2, tiles.Count);
        Assert.Contains("7,430.93", Joined(tiles[0]));
        Assert.Contains("S&P 500", Joined(tiles[0]));
        Assert.NotEmpty(Descendants<SparklineChart>(tiles[0]));
        Assert.Contains("Bitcoin", Joined(tiles[1]));

        // news row: vertical rectangular portrait cards (220 × 278), one per article (5.2.0 — no hero split)
        var cards = Descendants<Border>(view).Where(b => (b.Tag as string) == "explore-news-card").ToList();
        Assert.Equal(2, cards.Count);
        Assert.Equal(ExploreView.VerticalCardWidth, cards[0].Bounds.Width, 1);
        Assert.Equal(ExploreView.VerticalCardHeight, cards[0].Bounds.Height, 1);
        Assert.Contains(article.Title, Joined(cards[0]));
        Assert.Contains(article2.Title, Joined(cards[1]));
        var headline = Descendants<TextBlock>(cards[0]).First(t => (t.Tag as string) == "explore-news-headline");
        Assert.Equal(3, headline.MaxLines);
        // the first card (the day's lead story) opens the official site in the In-App Browser
        var exScroll = Descendants<ScrollViewer>(ex).First(s => (s.Tag as string) == "explore-scroll");
        var scrollPt = headline.TranslatePoint(new Point(0, 0), (Visual)exScroll.Content!);
        if (scrollPt is not null) { exScroll.Offset = new Vector(0, Math.Max(0, scrollPt.Value.Y - 140)); Wait(350); }
        Click(win, headline);
        Wait(250);
        Assert.True(win.BrowserOpen);
        Assert.Equal(article.Url, win.Browser!.CurrentUrl);
        win.CloseBrowser();
        Wait(120);

        // ---- shimmer skeletons for Weather + Market + the vertical news row (no hero skeleton in 5.2.0)
        ex.ShowLoadingPreview();
        Wait(250);
        Assert.Empty(Descendants<Border>(view).Where(b => (b.Tag as string) == "explore-skeleton-hero"));
        Assert.NotNull(Descendants<Border>(view).FirstOrDefault(b => (b.Tag as string) == "explore-skeleton-weather"));
        Assert.NotNull(Descendants<Border>(view).FirstOrDefault(b => (b.Tag as string) == "explore-skeleton-market"));
        Assert.Equal(ExploreView.SkeletonNewsCardCount, Descendants<Border>(view).Count(b => (b.Tag as string) == "explore-skeleton-news-card"));

        // source-level reminders: favicons + cached media + shimmer are wired, no search box
        var src = Source("src/Solar.Desktop/Views/ExploreView.cs");
        Assert.Contains("NewsMediaCache.FaviconUrl", src);
        Assert.Contains("NewsMedia", src);
        Assert.Contains("explore-skeleton", src);
        Assert.DoesNotContain("Search worldwide", src);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [Fact]
    public async Task NewsMediaCache_DecodesAndFitsWithSkiaSharp_CachesToDiskAndMemory_AndFetchesFavicons()
    {
        var png = TestEnv.FixtureBytes("pic.png"); // 320 × 200
        var handler = new FakeHandler(_ => new HttpResponseMessage(HttpStatusCode.OK)
        {
            Content = new ByteArrayContent(png) { Headers = { ContentType = new System.Net.Http.Headers.MediaTypeHeaderValue("image/png") } },
        });
        var cacheDir = Path.Combine(TestEnv.TempDir("newsmedia"), "cache");
        var cache = new NewsMediaCache(handler, cacheDir);

        var url = "https://img.test/photo.png";
        var bytes = await cache.GetImageAsync(url, 64);
        Assert.NotNull(bytes);
        using (var bmp = SkiaSharp.SKBitmap.Decode(bytes))
        {
            Assert.NotNull(bmp);
            Assert.Equal(64, bmp!.Width);
            Assert.Equal(40, bmp.Height); // 320×200 fit inside 64 → 64×40
        }
        Assert.Equal(1, cache.NetworkHits);
        Assert.Equal(1, cache.MemoryCount);
        Assert.True(Directory.GetFiles(cacheDir).Length >= 1);
        Assert.Single(handler.Requests);

        // second call is served from memory (no new HTTP request)
        var again = await cache.GetImageAsync(url, 64);
        Assert.Equal(bytes, again);
        Assert.Single(handler.Requests);

        // a fresh cache instance with the same directory hits the disk cache
        var cache2 = new NewsMediaCache(handler, cacheDir);
        var fromDisk = await cache2.GetImageAsync(url, 64);
        Assert.Equal(bytes, fromDisk);
        Assert.Equal(1, cache2.DiskHits);
        Assert.Single(handler.Requests);

        // favicon URL is the 64 px source service; favicon fetched and capped to 64
        Assert.Equal("https://www.google.com/s2/favicons?domain=bbc.com&sz=64", NewsMediaCache.FaviconUrl("www.bbc.com"));
        var fav = await cache.GetFaviconAsync("bbc.com");
        Assert.NotNull(fav);
        using (var fb = SkiaSharp.SKBitmap.Decode(fav))
        {
            Assert.NotNull(fb);
            Assert.True(fb!.Width <= 64 && fb.Height <= 64);
        }
        Assert.Contains(handler.Requests, r => r.StartsWith("https://www.google.com/s2/favicons?domain=bbc.com&sz=64"));

        // safety + deterministic fallbacks
        Assert.Null(await cache.GetImageAsync("http://insecure.test/x.png", 64));
        Assert.Null(NewsMediaCache.DecodeAndFit(new byte[] { 1, 2, 3, 4 }, 64));
        Assert.Equal("B", NewsMediaCache.Monogram("www.bbc.com"));
        Assert.Equal(NewsMediaCache.MonogramHex("bbc.com"), NewsMediaCache.MonogramHex("www.BBC.com"));
        Assert.StartsWith("#", NewsMediaCache.MonogramHex("theguardian.com"));
        Assert.Equal("", NewsMediaCache.FaviconUrl(""));
    }

    [Fact]
    public void NewsCatalog_Has523Sources_AndGlobalFeedIsBalancedAcrossAllWorldRegions()
    {
        Assert.Equal(523, NewsCatalog.Feeds.Length);
        Assert.Equal(523, NewsCatalog.Feeds.Select(f => f.Id).Distinct().Count());

        var global = NewsEngine.SelectFeeds("top", "global");
        Assert.Equal(36, global.Count);
        // every world region that has top/world feeds is represented in one balanced batch
        Assert.All(NewsEngine.WorldRegions, r => Assert.Contains(global, f => f.Region == r));
        Assert.All(global, f => Assert.True(f.Category is "top" or "world"));
        var counts = global.GroupBy(f => f.Region).ToDictionary(g => g.Key, g => g.Count());
        // round-robin keeps the six regions balanced (global has only 3 top/world feeds; the rest are 5–8 each)
        foreach (var region in new[] { "europe", "americas", "mena", "apac", "africa" })
            Assert.InRange(counts[region], 5, 8);
        // the first six items are one from each region (true interleaving)
        Assert.Equal(6, global.Take(6).Select(f => f.Region).Distinct().Count());

        var euTech = NewsEngine.SelectFeeds("technology", "europe");
        Assert.NotEmpty(euTech);
        Assert.All(euTech, f => Assert.Equal("technology", f.Category));
        Assert.All(euTech, f => Assert.Equal("europe", f.Region));
    }

    /* ================================================================== 16. no AI avatars */

    [AvaloniaFact]
    public void ChatReplies_HaveNoAiAvatars_TypographyOnly()
    {
        Fresh();
        var win = new MainWindow();
        win.Show();
        WaitIdle();
        var conv = new Conversation { Id = "reply-chat", Title = "Greeting test" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Hello", At = DateTime.Now.AddMinutes(-1) });
        conv.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "Hello! How can I help you today?", At = DateTime.Now });
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("reply-chat");
        WaitIdle();
        var cv = win.ViewAs<ChatView>("chat")!;
        Assert.Empty(BitmapImages(cv)); // no avatar mark anywhere in the conversation
        var text = Joined(cv);
        Assert.Contains("Hello! How can I help you today?", text);
        // reply actions remain
        var buttons = ButtonTexts(cv);
        foreach (var action in new[] { "Reply", "Copy", "Read aloud", "Regenerate" }) Assert.Contains(action, buttons);

        var src = Source("src/Solar.Desktop/Views/ChatView.cs");
        var bubble = Between(src, "private Control BuildAssistantBubble", "private Control BuildSourcesCard");
        Assert.DoesNotContain("Ui.Mark", bubble);
        Assert.DoesNotContain("CreateMark", bubble);
        Assert.DoesNotContain("Grid.SetColumn(mark", bubble);
        Assert.DoesNotContain("<Image", bubble);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }
}
