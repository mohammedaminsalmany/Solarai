using System.Diagnostics;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Headless.XUnit;
using Avalonia.Threading;
using Avalonia.VisualTree;
using Solar.Core;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Services;
using Solar.Desktop.Views;
using Xunit;

namespace Solar.Tests;

/// <summary>
/// Solar 6.1.0 (macOS) acceptance tests — Mohammed's 2026-12-28 request ([#14067]):
/// “Give the app a .dmg with the ability to install it. If it's not possible, write for Mac in the
///  same language you wrote for Windows and have an installer.”
/// The macOS build is the same C# / .NET 8 + Avalonia 11 codebase compiled for osx-arm64 / osx-x64 with
/// OperatingSystem.IsMacOS() adaptations (never touching the Windows behaviour these tests share):
///  1. macOS data paths: ~/Library/Application Support/Solar (pure DataDirFor rule) — Linux keeps ~/.config/Solar.
///  2. macOS read-aloud: `say` / `afplay` wrappers with rate mapping and guards (no Linux/Windows regression).
///  3. macOS chrome: PreferSystemChrome hints on macOS, 88-unit traffic-light inset, no Win11 caption buttons,
///     resizable MainWindow / BrowserWindow / CodingWindow; SOLAR_MAC_UI=1 preview harness (faux lights only in shots).
///  4. macOS integration points: Coding Studio “Open in Default Browser”, browser open-in-default / Finder reveal,
///     macOS system theme (defaults read AppleInterfaceStyle), device quick-folders through `open`.
/// </summary>
public class V61MacTests
{
    private static string Seen()
    {
        var dir = TestEnv.TempDir("v61seen");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        Environment.SetEnvironmentVariable("SOLAR_PROJECTS_DIR", Path.Combine(dir, "Projects"));
        File.WriteAllText(Path.Combine(dir, "solar-data.json"), "{\n  \"Settings\": {\n    \"HasSeenWelcome\": true\n  }\n}\n");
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

    private static void Wait(int ms)
    {
        var sw = Stopwatch.StartNew();
        do { Dispatcher.UIThread.RunJobs(); Thread.Sleep(8); } while (sw.ElapsedMilliseconds < ms);
        Dispatcher.UIThread.RunJobs();
    }

    private static MainWindow ShowWindow(double width = 1120, double height = 740)
    {
        var win = new MainWindow { Width = width, Height = height };
        win.Show();
        Wait(450);
        return win;
    }

    private static void WithMacUi(Action body)
    {
        var old = Environment.GetEnvironmentVariable(Platform.MacUiEnv);
        Environment.SetEnvironmentVariable(Platform.MacUiEnv, "1");
        try { body(); }
        finally { Environment.SetEnvironmentVariable(Platform.MacUiEnv, old); }
    }

    /* ================================================================== 1. macOS data paths */

    [Fact]
    public void MacPaths_DataDirFor_ReturnsLibraryApplicationSupport_AndLinuxKeepsConfig()
    {
        var mac = AppPaths.DataDirFor(windows: false, mac: true, userProfile: "/Users/mohammed", appData: "/Users/mohammed/.config");
        Assert.Equal(Path.Combine("/Users/mohammed", "Library", "Application Support", "Solar"), mac);
        Assert.Contains("Library/Application Support/Solar", mac.Replace('\\', '/'));

        var linux = AppPaths.DataDirFor(windows: false, mac: false, userProfile: "/home/m", appData: "/home/m/.config");
        Assert.Equal(Path.Combine("/home/m", ".config", "Solar"), linux);

        var win = AppPaths.DataDirFor(windows: true, mac: false, userProfile: "C:\\Users\\m", appData: "C:\\Users\\m\\AppData\\Roaming");
        Assert.Equal(Path.Combine("C:\\Users\\m\\AppData\\Roaming", "Solar"), win);

        // Platform.IsMacNative is false on this Linux test host and the macOS flag is never simulated by the data path.
        if (!OperatingSystem.IsMacOS())
            Assert.False(Platform.IsMacNative);
        if (!OperatingSystem.IsMacOS() && !OperatingSystem.IsWindows() && string.IsNullOrEmpty(Environment.GetEnvironmentVariable("SOLAR_DATA_DIR")))
            Assert.EndsWith(Path.Combine(".config", "Solar"), AppPaths.DataDir);

        // Source proof: macOS branch present for DataDir, LocalAppData, Documents and the WebView2 folder fallback is non-Windows.
        var store = Source("src/Solar.Core/Services/Store.cs");
        Assert.Contains("OperatingSystem.IsMacOS()", store);
        Assert.Contains("\"Library\", \"Application Support\"", store);
        Assert.Contains("DataDirFor(OperatingSystem.IsWindows(), OperatingSystem.IsMacOS()", store);
        var browserControl = Source("src/Solar.Core/Services/BrowserControlService.cs");
        Assert.Contains("AppPaths.DataDir, \"WebView2\"", browserControl);
    }

    /* ================================================================== 2. macOS read-aloud (say / afplay) */

    [Fact]
    public void MacVoice_SayRateMapping_And_SayAfplayWrappers_AreGuarded()
    {
        Assert.Equal(190, VoiceEngine.SayWordsPerMinute(0));
        Assert.Equal(90, VoiceEngine.SayWordsPerMinute(-10));
        Assert.Equal(330, VoiceEngine.SayWordsPerMinute(10));
        Assert.Equal(90, VoiceEngine.SayWordsPerMinute(-50));   // clamped low
        Assert.Equal(330, VoiceEngine.SayWordsPerMinute(99));   // rate clamped to +10 → 330 wpm
        Assert.True(VoiceEngine.SayWordsPerMinute(3) > VoiceEngine.SayWordsPerMinute(0));

        var src = Source("src/Solar.Desktop/Services/VoiceEngine.cs");
        foreach (var token in new[]
                 {
                     "/usr/bin/say", "/usr/bin/afplay", "OperatingSystem.IsMacOS()", "SpeakSay", "PlayMp3Mac",
                     "PickMacVoice", "PreferredMacVoices", "SayWordsPerMinute", "MacShell.StartTool", "WaitForExit(1500)", "args.Add(\"-f\")",
                 })
            Assert.Contains(token, src);
        // Windows behaviour kept intact: System.Speech + winmm MCI path is still present and guarded.
        Assert.Contains("SpeechSynthesizer", src);
        Assert.Contains("mciSendString", src);
        Assert.Contains("if (!OperatingSystem.IsWindows()) return false;", src);

        // On this Linux test host neither Windows nor macOS speech is available: every call is a safe no-op.
        if (!OperatingSystem.IsWindows() && !OperatingSystem.IsMacOS())
        {
            using var voice = new VoiceEngine();
            Assert.False(voice.SpeakLocal("hello"));
            Assert.Empty(VoiceEngine.GetVoices());
            voice.PlayMp3Clip(new byte[] { 0x49, 0x44, 0x33 });   // must not throw
            voice.StopSpeaking();
        }
    }

    /* ================================================================== 3. macOS chrome */

    [Fact]
    public void MacChrome_Source_PreferSystemChrome_Insets_And_MacIntegrationPoints()
    {
        // MainWindow XAML keeps the Windows-extended client area (4.6.0 lock) — macOS hint switch is code-only.
        var xaml = Source("src/Solar.Desktop/Views/MainWindow.axaml");
        Assert.Contains("SystemDecorations=\"Full\"", xaml);
        Assert.Contains("ExtendClientAreaToDecorationsHint=\"True\"", xaml);
        Assert.Contains("ExtendClientAreaChromeHints=\"NoChrome\"", xaml);
        Assert.Contains("CanResize=\"True\"", xaml);

        var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.Contains("if (OperatingSystem.IsMacOS()) ExtendClientAreaChromeHints = Avalonia.Platform.ExtendClientAreaChromeHints.PreferSystemChrome;", main);
        Assert.Contains("Platform.IsMacUi", main);
        Assert.Contains("Platform.MacTitleBarInset", main);
        Assert.Contains("MinimizeButton = null; MaximizeButton = null; CloseButton = null;", main);

        foreach (var file in new[] { "src/Solar.Desktop/Views/BrowserWindow.cs", "src/Solar.Desktop/Views/CodingWindow.cs" })
        {
            var src = Source(file);
            Assert.Contains("ExtendClientAreaChromeHints = OperatingSystem.IsMacOS()", src);
            Assert.Contains("Avalonia.Platform.ExtendClientAreaChromeHints.PreferSystemChrome", src);
            Assert.Contains("Platform.MacTitleBarInset", src);
            Assert.Contains("Platform.IsMacUi", src);
            Assert.Contains("_minBtn = null; _maxBtn = null; _closeBtn = null;", src);
        }

        var chrome = Source("src/Solar.Desktop/Views/Win11Chrome.cs");
        Assert.Contains("MacPreviewTrafficLights", chrome);
        Assert.Contains("Platform.IsMacUiPreview", chrome);
        Assert.Contains("#FF5F57", chrome);

        // macOS integration points
        var coding = Source("src/Solar.Desktop/Views/CodingWindow.cs");
        Assert.Contains("Open in Default Browser", coding);
        Assert.Contains("coding-open-default-browser", coding);
        Assert.Contains("MacShell.OpenPathWithDefaultApp", coding);
        Assert.Contains("WebView2 is Windows-only on macOS", coding);
        var browserView = Source("src/Solar.Desktop/Views/BrowserView.cs");
        Assert.Contains("OperatingSystem.IsMacOS()", browserView);
        Assert.Contains("\"-R\"", browserView);
        var shell = Source("src/Solar.Desktop/Views/Shell.cs");
        Assert.Contains("MacShell.IsDarkAppearance", shell);
        var macShell = Source("src/Solar.Core/Services/MacShell.cs");
        foreach (var token in new[] { "/usr/bin/open", "/usr/bin/defaults", "AppleInterfaceStyle", "RevealInFinder", "OperatingSystem.IsMacOS()", "ArgumentList.Add", "StartTool" })
            Assert.Contains(token, macShell);
        var device = Source("src/Solar.Core/Services/DeviceService.cs");
        Assert.Contains("/usr/bin/open", device);
        Assert.Contains("/System/Applications/Calculator.app", device);
        var store = Source("src/Solar.Core/Services/Platform.cs");
        Assert.Contains("SOLAR_MAC_UI", store);
        Assert.Equal(88, Platform.MacTitleBarInset);
        Assert.Equal("SOLAR_MAC_UI", Platform.MacUiEnv);
    }

    [AvaloniaFact]
    public void MacUi_MainWindow_ShowsTrafficLightInset_NoWin11CaptionButtons_WindowsLayoutUntouched()
    {
        Seen();
        WithMacUi(() =>
        {
            Assert.True(Platform.IsMacUi);
            var win = ShowWindow();
            try
            {
                Assert.Null(win.MinimizeButton);
                Assert.Null(win.MaximizeButton);
                Assert.Null(win.CloseButton);
                Assert.NotNull(win.AnonymousButton);
                Assert.NotNull(win.BrandTitle);
                Assert.Equal("Solar", win.BrandTitle!.Text);
                // preview-only faux traffic lights (never drawn on a real Mac where they are native)
                Assert.NotNull(Descendants<Control>(win).FirstOrDefault(c => (c.Tag as string) == "mac-traffic-lights-preview"));
                var grid = (win.TopBarBackgroundControl as Border)?.Child as Grid;
                Assert.True(grid is not null, $"top={win.TopBarBackgroundControl?.GetType().Name} child={(win.TopBarBackgroundControl as Border)?.Child?.GetType().Name}");
                Assert.Equal(Platform.MacTitleBarInset, grid!.ColumnDefinitions[0].Width.Value);
            }
            finally { win.Close(); Wait(120); }
        });

        // Without the preview flag the layout is exactly the Windows one (Win11 caption buttons present).
        Assert.False(Platform.IsMacUi);
        var normal = ShowWindow();
        try
        {
            Assert.NotNull(normal.MinimizeButton);
            Assert.NotNull(normal.MaximizeButton);
            Assert.NotNull(normal.CloseButton);
            Assert.Null(Descendants<Control>(normal).FirstOrDefault(c => (c.Tag as string) == "mac-traffic-lights-preview"));
            var grid = (normal.TopBarBackgroundControl as Border)?.Child as Grid;
            Assert.NotNull(grid);
            Assert.Equal(MainWindow.SidebarWidth, grid!.ColumnDefinitions[0].Width.Value);
        }
        finally { normal.Close(); Wait(120); }
    }

    [AvaloniaFact]
    public void MacUi_BrowserAndCodingWindows_NoWin11CaptionButtons_TrafficLightInset_StillResizable()
    {
        Seen();
        WithMacUi(() =>
        {
            var win = ShowWindow();
            try
            {
                win.OpenBrowser("https://example.com/article");
                Wait(400);
                var bw = win.BrowserWindowInstance;
                Assert.NotNull(bw);
                Assert.True(bw!.CanResize);
                Assert.True(bw.ExtendClientAreaToDecorationsHint);
                Assert.Null(bw.MinimizeButton);
                Assert.Null(bw.MaximizeButton);
                Assert.Null(bw.CloseButton);
                var bwBarGrid = bw.TitleBarControl.Child as Grid;
                Assert.NotNull(bwBarGrid);
                Assert.Equal(Platform.MacTitleBarInset, bwBarGrid!.ColumnDefinitions[0].Width.Value);
                Assert.NotNull(Descendants<Control>(bw).FirstOrDefault(c => (c.Tag as string) == "mac-traffic-lights-preview"));
                win.CloseBrowser();
                Wait(200);

                var project = new CodingProject
                {
                    Id = "v61-mac-calc", Title = "Interactive Calculator", Prompt = "Build a calculator", Summary = "p",
                    Language = "HTML · CSS · JS", EntryFile = "index.html", CreatedAt = DateTime.Now, UpdatedAt = DateTime.Now,
                };
                project.Files.Add(new CodeFile { Name = "index.html", Content = "<!DOCTYPE html><html><head><title>Calc</title></head><body><h1>Calc</h1><button>1</button></body></html>", Language = "html", UpdatedAt = DateTime.Now });
                win.Sh.Data.Projects.Insert(0, project);
                win.Sh.Save();
                var cw = win.OpenCodingProject(project.Id);
                Assert.NotNull(cw);
                Wait(300);
                Assert.True(cw!.CanResize);
                Assert.Null(cw.MinimizeButton);
                Assert.Null(cw.MaximizeButton);
                Assert.Null(cw.CloseButton);
                var cwBarGrid = cw.TitleBarControl.Child as Grid;
                Assert.NotNull(cwBarGrid);
                Assert.Equal(Platform.MacTitleBarInset, cwBarGrid!.ColumnDefinitions[0].Width.Value);
                Assert.NotNull(Descendants<Control>(cw).FirstOrDefault(c => (c.Tag as string) == "mac-traffic-lights-preview"));
                // native preview fallback + console note on non-Windows (no WebView2 crash)
                Assert.False(cw.PreviewHostActive);
                Assert.True(cw.PreviewFallbackVisible);
                cw.CloseFromOwner();
                Wait(200);
            }
            finally { win.Close(); Wait(120); }
        });
    }
}
