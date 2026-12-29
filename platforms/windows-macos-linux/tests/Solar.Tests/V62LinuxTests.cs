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
/// Solar 6.1.0 (Linux) acceptance tests — Mohammed's 2026-12-29 request ([#14183]): “Now build the
/// Linux version.”  The Linux build is the exact same C# / .NET 8 + Avalonia 11.3.24 codebase
/// published self-contained for linux-x64, with every Linux behaviour gated so Windows and macOS
/// stay identical:
///  1. XDG data paths: ~/.config/Solar (or $XDG_CONFIG_HOME/Solar) — pure DataDirFor rule.
///  2. LinuxShell (Core): xdg-open external browser / files / folders, gsettings + GTK_THEME Dark
///     Mode, espeak-ng / espeak / spd-say read-aloud, ffplay / mpv / cvlc MP3 playback — no shell,
///     every call guarded, safe no-ops when a tool is missing.
///  3. Linux chrome: native SystemDecorations.Full with client-area extension OFF (desktop window
///     manager title bar), CanResize = true, no Windows 11 caption buttons — for MainWindow,
///     BrowserWindow and CodingWindow; SOLAR_LINUX_UI=1 preview harness; SOLAR_WIN_UI=1 (set by
///     TestBoot) keeps the Windows-layout assertions of the 268 earlier tests green.
///  4. Linux integration: Coding Studio “Open in Default Browser” (xdg-open) + native preview
///     fallback + console note; browser native reader + Open Externally; read-aloud; OS pretty name.
/// </summary>
public class V62LinuxTests
{
    private static string Seen()
    {
        var dir = TestEnv.TempDir("v62seen");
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

    /// <summary>Runs the body with the real Linux chrome active (SOLAR_LINUX_UI=1, SOLAR_WIN_UI off),
    /// restoring the test-suite Windows-chrome simulation afterwards.</summary>
    private static void WithLinuxUi(Action body)
    {
        var oldWin = Environment.GetEnvironmentVariable(Platform.WinUiEnv);
        var oldLinux = Environment.GetEnvironmentVariable(Platform.LinuxUiEnv);
        Environment.SetEnvironmentVariable(Platform.WinUiEnv, null);
        Environment.SetEnvironmentVariable(Platform.LinuxUiEnv, "1");
        try { body(); }
        finally
        {
            Environment.SetEnvironmentVariable(Platform.WinUiEnv, oldWin);
            Environment.SetEnvironmentVariable(Platform.LinuxUiEnv, oldLinux);
        }
    }

    /* ================================================================== 1. XDG paths */

    [Fact]
    public void LinuxPaths_XdgDataDir_Rules_And_LinuxPlatformFlags()
    {
        // Pure rule: ~/.config/Solar by default, $XDG_CONFIG_HOME/Solar when the variable is set.
        var classic = AppPaths.DataDirFor(windows: false, mac: false, userProfile: "/home/m", appData: "/home/m/.config");
        Assert.Equal(Path.Combine("/home/m", ".config", "Solar"), classic);
        var xdg = AppPaths.DataDirFor(windows: false, mac: false, userProfile: "/home/m", appData: "/home/m/.config", xdgConfigHome: "/home/m/.xdg");
        Assert.Equal(Path.Combine("/home/m/.xdg", "Solar"), xdg);
        // Windows + macOS branches untouched.
        Assert.Equal(Path.Combine("C:\\Users\\m\\AppData\\Roaming", "Solar"),
            AppPaths.DataDirFor(windows: true, mac: false, userProfile: "C:\\Users\\m", appData: "C:\\Users\\m\\AppData\\Roaming"));
        Assert.Equal(Path.Combine("/Users/m", "Library", "Application Support", "Solar"),
            AppPaths.DataDirFor(windows: false, mac: true, userProfile: "/Users/m", appData: "/Users/m/.config"));

        // Platform flags: this test host is Linux; TestBoot simulated the Windows chrome (SOLAR_WIN_UI=1).
        if (OperatingSystem.IsLinux())
        {
            Assert.True(Platform.IsLinuxNative);
            Assert.False(Platform.IsMacNative);
            Assert.False(Platform.IsLinuxUi);           // SOLAR_WIN_UI=1 set by TestBoot keeps legacy tests on Windows chrome
            Assert.False(Platform.HasNativeTitleBar);
            WithLinuxUi(() =>
            {
                Assert.True(Platform.IsLinuxUi);        // SOLAR_LINUX_UI=1 preview / real Linux app
                Assert.True(Platform.HasNativeTitleBar);
                Assert.False(Platform.IsMacUi);
            });
            // Without either flag the real Linux default is the Linux chrome.
            var oldWin = Environment.GetEnvironmentVariable(Platform.WinUiEnv);
            var oldLinux = Environment.GetEnvironmentVariable(Platform.LinuxUiEnv);
            try
            {
                Environment.SetEnvironmentVariable(Platform.WinUiEnv, null);
                Environment.SetEnvironmentVariable(Platform.LinuxUiEnv, null);
                Assert.True(Platform.IsLinuxUi);
            }
            finally
            {
                Environment.SetEnvironmentVariable(Platform.WinUiEnv, oldWin);
                Environment.SetEnvironmentVariable(Platform.LinuxUiEnv, oldLinux);
            }
        }

        Assert.Equal("SOLAR_LINUX_UI", Platform.LinuxUiEnv);
        Assert.Equal("SOLAR_WIN_UI", Platform.WinUiEnv);
        var store = Source("src/Solar.Core/Services/Store.cs");
        Assert.Contains("XDG_CONFIG_HOME", store);
        Assert.Contains("xdgConfigHome", store);
        Assert.Contains("\".config\"", store);
        Assert.True(File.Exists(Path.Combine(TestEnv.Root, "src", "Solar.Core", "Services", "LinuxShell.cs")));
    }

    /* ================================================================== 2. LinuxShell helpers */

    [Fact]
    public void LinuxShell_XdgOpen_DarkMode_Tts_Wiring_And_PureArgumentBuilders()
    {
        var src = Source("src/Solar.Core/Services/LinuxShell.cs");
        foreach (var token in new[]
                 {
                     "xdg-open", "gsettings", "color-scheme", "prefer-dark", "gtk-theme", "GTK_THEME",
                     "espeak-ng", "espeak", "spd-say", "ffplay", "mpv", "cvlc",
                     "OperatingSystem.IsLinux()", "ArgumentList.Add", "StartTool", "RevealInFolder", "OsPrettyName",
                 })
            Assert.Contains(token, src);

        // Pure, host-independent argument builders.
        Assert.Equal(175, LinuxShell.EspeakWordsPerMinute(0));
        Assert.Equal(80, LinuxShell.EspeakWordsPerMinute(-10));
        Assert.Equal(315, LinuxShell.EspeakWordsPerMinute(10));
        Assert.Equal(80, LinuxShell.EspeakWordsPerMinute(-99));
        Assert.Equal(315, LinuxShell.EspeakWordsPerMinute(99));
        Assert.True(LinuxShell.EspeakWordsPerMinute(4) > LinuxShell.EspeakWordsPerMinute(0));

        var espeak = LinuxShell.TtsArguments("/usr/bin/espeak-ng", "Hello Solar", 0, 100);
        Assert.Equal(new[] { "-v", "en", "-s", "175", "-a", "200", "Hello Solar" }, espeak);
        var espeakQuiet = LinuxShell.TtsArguments("/usr/bin/espeak", "Hi", -5, 30);
        Assert.Contains("-s", espeakQuiet);
        Assert.Equal("105", espeakQuiet[Array.IndexOf(espeakQuiet, "-s") + 1]);
        Assert.Equal("60", espeakQuiet[Array.IndexOf(espeakQuiet, "-a") + 1]);
        var spd = LinuxShell.TtsArguments("/usr/bin/spd-say", "Hi", 2, 100);
        Assert.Equal(new[] { "-l", "en", "-r", "20", "Hi" }, spd);

        var ffplay = LinuxShell.Mp3Arguments("/usr/bin/ffplay", "/tmp/a.mp3");
        Assert.Equal(new[] { "-nodisp", "-autoexit", "-loglevel", "quiet", "/tmp/a.mp3" }, ffplay);
        var mpv = LinuxShell.Mp3Arguments("/usr/bin/mpv", "/tmp/a.mp3");
        Assert.Equal(new[] { "--no-video", "--really-quiet", "/tmp/a.mp3" }, mpv);
        var vlc = LinuxShell.Mp3Arguments("/usr/bin/cvlc", "/tmp/a.mp3");
        Assert.Equal(new[] { "--intf", "dummy", "--play-and-exit", "/tmp/a.mp3" }, vlc);

        // Tool resolution never throws and is honest about missing tools.
        Assert.Null(LinuxShell.ResolveTool("/definitely/not/here/xdg-open"));
        Assert.Null(LinuxShell.ResolveTool(""));
        if (OperatingSystem.IsLinux())
        {
            Assert.NotNull(LinuxShell.ResolveTool("sh"));
            Assert.False(LinuxShell.OpenUrl("not-a-url"));
            Assert.False(LinuxShell.OpenUrl("file:///etc/hostname"));
            Assert.False(LinuxShell.OpenPathWithDefaultApp(""));
            Assert.False(LinuxShell.RevealInFolder(""));
        }
        else
        {
            Assert.False(LinuxShell.OpenUrl("https://example.com"));   // no-op off Linux
        }
        var pretty = LinuxShell.OsPrettyName();
        Assert.True(pretty is null || pretty.Length > 0);
    }

    [Fact]
    public void LinuxVoice_EspeakSpdSay_Guarded_And_SafeNoops_Without_Tools()
    {
        var src = Source("src/Solar.Desktop/Services/VoiceEngine.cs");
        foreach (var token in new[]
                 {
                     "OperatingSystem.IsLinux()", "SpeakLinux", "PlayMp3Linux", "LinuxVoices",
                     "LinuxShell.ResolveTtsTool", "LinuxShell.TtsArguments", "LinuxShell.Mp3Arguments",
                     "_linuxSpeakProc", "_linuxPlayProc",
                 })
            Assert.Contains(token, src);
        // Windows + macOS paths untouched.
        Assert.Contains("SpeechSynthesizer", src);
        Assert.Contains("mciSendString", src);
        Assert.Contains("MacShell.StartTool", src);
        Assert.Contains("if (!OperatingSystem.IsWindows()) return false;", src);

        if (OperatingSystem.IsLinux())
        {
            var hasTool = LinuxShell.ResolveTtsTool() is not null;
            using var voice = new VoiceEngine();
            if (!hasTool)
            {
                Assert.False(voice.SpeakLocal("hello"));
                Assert.Empty(VoiceEngine.GetVoices());
                Assert.Null(LinuxShell.TtsEngineLabel());
            }
            else
            {
                Assert.Contains("English", string.Join(" ", VoiceEngine.GetVoices()));
            }
            voice.PlayMp3Clip(new byte[] { 0x49, 0x44, 0x33 });   // must never throw, even with no player
            voice.StopSpeaking();
        }
    }

    /* ================================================================== 3. native Linux chrome */

    [Fact]
    public void LinuxChrome_Source_NativeDecorations_NoWin11CaptionButtons_XdgIntegrationPoints()
    {
        // MainWindow: native WM title bar on Linux (XAML keeps the Windows extended client area).
        var xaml = Source("src/Solar.Desktop/Views/MainWindow.axaml");
        Assert.Contains("SystemDecorations=\"Full\"", xaml);
        Assert.Contains("CanResize=\"True\"", xaml);
        var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.Contains("if (Platform.IsLinuxUi)", main);
        Assert.Contains("SystemDecorations = SystemDecorations.Full;", main);
        Assert.Contains("ExtendClientAreaToDecorationsHint = false;", main);
        Assert.Contains("ExtendClientAreaChromeHints = Avalonia.Platform.ExtendClientAreaChromeHints.Default;", main);
        Assert.Contains("CanResize = true;", main);
        Assert.Contains("bool linux = !mac && Platform.IsLinuxUi;", main);
        Assert.Contains("if (!mac && !linux)", main);
        Assert.Contains("OperatingSystem.IsLinux()", main);   // OpenBrowser / OpenBrowserOfficial → default browser

        // BrowserWindow + CodingWindow: same native Linux chrome, resizable, no caption buttons.
        foreach (var file in new[] { "src/Solar.Desktop/Views/BrowserWindow.cs", "src/Solar.Desktop/Views/CodingWindow.cs" })
        {
            var src = Source(file);
            Assert.Contains("bool linuxChrome = !OperatingSystem.IsMacOS() && Platform.IsLinuxUi;", src);
            Assert.Contains("ExtendClientAreaToDecorationsHint = !linuxChrome;", src);
            Assert.Contains("bool linux = !mac && Platform.IsLinuxUi;", src);
            Assert.Contains("if (!mac && !linux)", src);
            Assert.Contains("CanResize = true;", src);
            Assert.Contains("_minBtn = null; _maxBtn = null; _closeBtn = null;", src);
        }

        // Coding Studio on Linux: Open in Default Browser (xdg-open), native preview fallback + console note.
        var coding = Source("src/Solar.Desktop/Views/CodingWindow.cs");
        Assert.Contains("Open in Default Browser", coding);
        Assert.Contains("coding-open-default-browser", coding);
        Assert.Contains("LinuxShell.OpenPathWithDefaultApp", coding);
        Assert.Contains("WebView2 is Windows-only on {osName}", coding);
        Assert.Contains("WebView2 is Windows-only on Linux", coding);

        // Browser on Linux: native reader + Open Externally / downloaded files / reveal via LinuxShell.
        var browserView = Source("src/Solar.Desktop/Views/BrowserView.cs");
        Assert.Contains("LinuxShell.OpenUrl(u.ToString())", browserView);
        Assert.Contains("LinuxShell.OpenPathWithDefaultApp(path)", browserView);
        Assert.Contains("LinuxShell.RevealInFolder(path)", browserView);
        Assert.Contains("OperatingSystem.IsLinux()", browserView);

        // System theme follows the Linux desktop.
        var shell = Source("src/Solar.Desktop/Views/Shell.cs");
        Assert.Contains("LinuxShell.IsDarkAppearance", shell);

        // Device service: Linux pretty OS name + quick folders via xdg-open.
        var device = Source("src/Solar.Core/Services/DeviceService.cs");
        Assert.Contains("LinuxShell.OsPrettyName", device);
        Assert.Contains("gnome-calculator", device);
        Assert.Contains("gnome-text-editor", device);

        // Crash log on macOS/Linux goes directly into the Solar data folder (no doubled \"Solar/Solar\").
        var crash = Source("src/Solar.Core/Services/CrashLog.cs");
        Assert.Contains("never double the name", crash);
    }

    [AvaloniaFact]
    public void LinuxUi_MainWindow_NativeChrome_NoCaptionButtons_And_WindowsSimKeepsChrome()
    {
        Seen();
        WithLinuxUi(() =>
        {
            Assert.True(Platform.IsLinuxUi);
            Assert.True(Platform.HasNativeTitleBar);
            var win = ShowWindow();
            try
            {
                // Native desktop title bar: no client-area extension, full decorations, resizable.
                Assert.False(win.ExtendClientAreaToDecorationsHint);
                Assert.Equal(Avalonia.Platform.ExtendClientAreaChromeHints.Default, win.ExtendClientAreaChromeHints);
                Assert.Equal(SystemDecorations.Full, win.SystemDecorations);
                Assert.True(win.CanResize);
                Assert.Equal(MainWindow.MinWindowWidth, win.MinWidth);
                Assert.Equal(MainWindow.MinWindowHeight, win.MinHeight);

                // No Windows 11 caption buttons and no macOS preview lights; Anonymous + brand stay.
                Assert.Null(win.MinimizeButton);
                Assert.Null(win.MaximizeButton);
                Assert.Null(win.CloseButton);
                Assert.NotNull(win.AnonymousButton);
                Assert.NotNull(win.BrandTitle);
                Assert.Equal("Solar", win.BrandTitle!.Text);
                Assert.Null(Descendants<Control>(win).FirstOrDefault(c => (c.Tag as string) == "mac-traffic-lights-preview"));
                var grid = (win.TopBarBackgroundControl as Border)?.Child as Grid;
                Assert.NotNull(grid);
                Assert.Equal(MainWindow.SidebarWidth, grid!.ColumnDefinitions[0].Width.Value);
            }
            finally { win.Close(); Wait(120); }
        });

        // Back under the test-suite Windows simulation: exactly the Windows 11 caption-button layout.
        Assert.False(Platform.IsLinuxUi);
        var normal = ShowWindow();
        try
        {
            Assert.True(normal.ExtendClientAreaToDecorationsHint);
            Assert.NotNull(normal.MinimizeButton);
            Assert.NotNull(normal.MaximizeButton);
            Assert.NotNull(normal.CloseButton);
        }
        finally { normal.Close(); Wait(120); }
    }

    [AvaloniaFact]
    public void LinuxUi_BrowserAndCodingWindows_NativeChrome_Resizable_NoWebView2_DefaultBrowserButton()
    {
        Seen();
        WithLinuxUi(() =>
        {
            var win = ShowWindow();
            try
            {
                // ---- Solar Browser window: native Linux chrome, native reader (no WebView2).
                win.OpenBrowser("https://example.com/article");
                Wait(400);
                var bw = win.BrowserWindowInstance;
                Assert.NotNull(bw);
                Assert.True(bw!.CanResize);
                Assert.False(bw.ExtendClientAreaToDecorationsHint);
                Assert.Equal(Avalonia.Platform.ExtendClientAreaChromeHints.Default, bw.ExtendClientAreaChromeHints);
                Assert.Equal(SystemDecorations.Full, bw.SystemDecorations);
                Assert.Null(bw.MinimizeButton);
                Assert.Null(bw.MaximizeButton);
                Assert.Null(bw.CloseButton);
                var bwBarGrid = bw.TitleBarControl.Child as Grid;
                Assert.NotNull(bwBarGrid);
                Assert.Equal(3, bwBarGrid!.ColumnDefinitions.Count);
                Assert.True(bwBarGrid.ColumnDefinitions[0].Width.IsAuto);   // no 88-unit macOS inset
                Assert.Equal("native", bw.View.EngineMode);
                Assert.False(BrowserView.WebView2HostSupportedHere);
                win.CloseBrowser();
                Wait(200);

                // ---- Coding Studio window: native Linux chrome, native preview fallback + default-browser button.
                var project = new CodingProject
                {
                    Id = "v62-linux-calc", Title = "Interactive Calculator", Prompt = "Build a calculator", Summary = "p",
                    Language = "HTML · CSS · JS", EntryFile = "index.html", CreatedAt = DateTime.Now, UpdatedAt = DateTime.Now,
                };
                project.Files.Add(new CodeFile { Name = "index.html", Content = "<!DOCTYPE html><html><head><title>Calc</title></head><body><h1>Calc</h1><button>1</button></body></html>", Language = "html", UpdatedAt = DateTime.Now });
                win.Sh.Data.Projects.Insert(0, project);
                win.Sh.Save();
                var cw = win.OpenCodingProject(project.Id);
                Assert.NotNull(cw);
                Wait(400);
                Assert.True(cw!.CanResize);
                Assert.False(cw.ExtendClientAreaToDecorationsHint);
                Assert.Equal(Avalonia.Platform.ExtendClientAreaChromeHints.Default, cw.ExtendClientAreaChromeHints);
                Assert.Equal(SystemDecorations.Full, cw.SystemDecorations);
                Assert.Null(cw.MinimizeButton);
                Assert.Null(cw.MaximizeButton);
                Assert.Null(cw.CloseButton);
                var cwBarGrid = cw.TitleBarControl.Child as Grid;
                Assert.NotNull(cwBarGrid);
                Assert.True(cwBarGrid!.ColumnDefinitions[0].Width.IsAuto);
                Assert.False(cw.PreviewHostActive);
                Assert.True(cw.PreviewFallbackVisible);
                Assert.Contains(Descendants<Button>(cw), b => (b.Tag as string) == "coding-open-default-browser");
                Assert.Contains(cw.ConsoleLines, l => l.Contains("WebView2 is Windows-only on Linux", StringComparison.OrdinalIgnoreCase));
                Assert.Contains(cw.ConsoleLines, l => l.Contains("Open in Default Browser", StringComparison.OrdinalIgnoreCase));
                cw.CloseFromOwner();
                Wait(200);
            }
            finally { win.Close(); Wait(120); }
        });
    }

    [Fact]
    public void NoWin32Leaks_EveryDllImportLivesInAWindowsGuardedFile_AndLinuxShellNeverUsesAShell()
    {
        var roots = new[] { Path.Combine(TestEnv.Root, "src", "Solar.Core"), Path.Combine(TestEnv.Root, "src", "Solar.Desktop") };
        var allowedDlls = new HashSet<string>(StringComparer.OrdinalIgnoreCase) { "user32.dll", "dwmapi.dll", "kernel32.dll", "shell32.dll", "winmm.dll" };
        int files = 0, imports = 0;
        foreach (var root in roots)
        foreach (var f in Directory.EnumerateFiles(root, "*.cs", SearchOption.AllDirectories))
        {
            if (f.Contains($"{Path.DirectorySeparatorChar}obj{Path.DirectorySeparatorChar}") || f.Contains($"{Path.DirectorySeparatorChar}bin{Path.DirectorySeparatorChar}")) continue;
            var src = File.ReadAllText(f);
            if (!src.Contains("[DllImport(")) continue;
            files++;
            Assert.Contains("OperatingSystem.IsWindows()", src);
            foreach (System.Text.RegularExpressions.Match m in System.Text.RegularExpressions.Regex.Matches(src, "\\[DllImport\\(\"([^\"]+)\""))
            {
                imports++;
                Assert.Contains(m.Groups[1].Value, allowedDlls);
            }
        }
        Assert.True(files >= 8, "expected the Windows P/Invoke files, got " + files);
        Assert.True(imports >= 25, "expected the Windows P/Invokes, got " + imports);

        // Linux helpers live in Core, start tools with ArgumentList only (no shell string), and never
        // use UseShellExecute=true; no Process.Start was added to Solar.Desktop (V42 asserts that globally).
        var linuxShell = Source("src/Solar.Core/Services/LinuxShell.cs");
        Assert.DoesNotContain("UseShellExecute = true", linuxShell);
        Assert.Contains("UseShellExecute = false", linuxShell);
        Assert.Contains("ArgumentList.Add", linuxShell);
        Assert.DoesNotContain("/bin/sh", linuxShell);
    }

    /* ================================================================== 4. Dark Mode + misc */

    [Fact]
    public void LinuxDarkMode_GtkThemeEnv_And_SettingsResolver_StaySafe()
    {
        if (!OperatingSystem.IsLinux()) return;
        var oldGtk = Environment.GetEnvironmentVariable("GTK_THEME");
        try
        {
            // Settings explicit choices always win.
            Assert.True(Shell.ResolveDark("dark"));
            Assert.False(Shell.ResolveDark("light"));
            // Without gsettings installed the GTK_THEME environment variable decides.
            if (LinuxShell.ResolveTool("gsettings") is null)
            {
                Environment.SetEnvironmentVariable("GTK_THEME", "Adwaita-dark");
                Assert.True(LinuxShell.IsDarkAppearance());
                Assert.True(Shell.ResolveDark("system"));
                Environment.SetEnvironmentVariable("GTK_THEME", "Adwaita");
                Assert.False(LinuxShell.IsDarkAppearance());
                Assert.False(Shell.ResolveDark("system"));
                Environment.SetEnvironmentVariable("GTK_THEME", null);
                Assert.False(LinuxShell.IsDarkAppearance());
            }
            else
            {
                // With gsettings present the call is still safe and boolean.
                _ = LinuxShell.IsDarkAppearance();
            }
        }
        finally { Environment.SetEnvironmentVariable("GTK_THEME", oldGtk); }
    }

    [Fact]
    public void LinuxVersion_And_SelfTest_BundledAssetsRule()
    {
        Assert.Equal("6.1.0", AppInfo.Version);
        Assert.Equal("6.1.0.0", AppInfo.VersionQuad);
        var selfTest = Source("src/Solar.Desktop/SelfTest.cs");
        Assert.Contains("File.Exists(Path.Combine(dir, \"Solar\"))", selfTest);
        Assert.Contains("Solar.deps.json", selfTest);
        var editor = Source("src/Solar.Desktop/Views/SettingsView.cs");
        Assert.Contains("Speaking with your system voice", editor);
        Assert.Contains("Win.Topmost = v;", editor);
    }
}
