using System.IO.Compression;
using System.Text;
using System.Text.Json;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Headless.XUnit;
using Avalonia.Threading;
using Solar.Core;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop;
using Solar.Desktop.Theme;
using Solar.Desktop.Views;
using Xunit;

namespace Solar.Tests;

/// <summary>
/// Solar 4.5.1 — startup-crash hotfix acceptance tests:
///  1. Hard startup safety net: any startup exception is written (full exception + stack + inner) to
///     %LOCALAPPDATA%\Solar\startup-crash.log (%TEMP%\Solar\startup-crash.log fallback) and a native
///     Win32 MessageBoxW shows the exact error + log path — Solar can never exit silently again.
///  2. Real payload integrity: every runtime/native asset declared in Solar.deps.json EXISTS in the
///     packaged payload.zip (no dangling pruned WinForms/WPF entries), Solar.exe apphost carries the
///     exact "Solar.dll" marker, runtimeconfig valid.
///  3. Legacy v3.0 → v4.4 store JSON (removed fields MicDevice / voice.micCloud, old weather snapshots,
///     broken image references) loads cleanly and opens MainWindow + every workspace + all 8 Settings
///     sub-pages + intro overlay + browser preview with ZERO exceptions.
///  4. The window-less self test (`Solar.exe --selftest` / SOLAR_SELFTEST=1) runs green.
///  5. Version 4.5.1 everywhere.
/// </summary>
public class V451Tests
{
    private static string Repo => TestEnv.Root;
    private static string Source(string rel) => File.ReadAllText(Path.Combine(Repo, rel));
    private static string Sha256(string path) => Convert.ToHexString(System.Security.Cryptography.SHA256.HashData(File.ReadAllBytes(path))).ToLowerInvariant();

    private static string Fresh(string tag = "v451")
    {
        var dir = TestEnv.TempDir(tag);
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        return dir;
    }

    private static void Pump(int ms = 120)
    {
        var sw = System.Diagnostics.Stopwatch.StartNew();
        do { Dispatcher.UIThread.RunJobs(); Thread.Sleep(8); } while (sw.ElapsedMilliseconds < ms);
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 1. hard startup safety net */

    [Fact]
    public void StartupSafetyNet_WritesStartupCrashLog_WithFullStackAndInnerException_AndNativeMessageBox()
    {
        var dir = Fresh("v451-crash");
        try
        {
            // Paths: LocalAppData\Solar\startup-crash.log + %TEMP%\Solar\startup-crash.log fallback.
            Assert.EndsWith("startup-crash.log", CrashLog.StartupLogPath);
            Assert.EndsWith(Path.Combine("Solar", "startup-crash.log"), CrashLog.StartupLogFallbackPath);
            Assert.NotEqual(CrashLog.StartupLogPath, CrashLog.StartupLogFallbackPath);

            var inner = new ArgumentException("inner boom");
            Exception ex;
            try { throw new InvalidOperationException("outer boom", inner); } catch (Exception e) { ex = e; }
            var path = CrashLog.ReportStartupFailure("V451 test stage", ex, showAlert: false, extra: "extra context");
            Assert.False(string.IsNullOrEmpty(path));
            Assert.Equal(CrashLog.StartupLogPath, path);
            Assert.True(File.Exists(path));
            var text = File.ReadAllText(path);
            Assert.Contains("STARTUP FAILURE in V451 test stage", text);
            Assert.Contains("Solar " + AppInfo.Version, text);
            Assert.Contains("System.InvalidOperationException: outer boom", text);
            Assert.Contains("System.ArgumentException: inner boom", text);
            Assert.Contains("at ", text); // full stack trace
            Assert.Contains("extra context", text);
            // mirrored to crash.log too
            Assert.Contains("StartupFailure:V451 test stage", CrashLog.ReadTail(20000));

            // Human summary for the MessageBox includes the inner exception.
            var summary = CrashLog.DescribeError(ex);
            Assert.Contains("InvalidOperationException", summary);
            Assert.Contains("inner boom", summary);

            // Source guarantees: Program.Main wrapped, App MainWindow creation wrapped, MessageBoxW P/Invoke present.
            var program = Source("src/Solar.Desktop/Program.cs");
            Assert.Contains("CrashLog.InstallGlobalHandlers()", program);
            Assert.Contains("try", program);
            Assert.Contains("catch (Exception ex)", program);
            Assert.Contains("return ReportFatal(\"Program.Main\", ex);", program);
            Assert.Contains("CrashLog.ReportStartupFailure(stage, ex, showAlert: true", program);
            Assert.Contains("IsSelfTestMode", program);
            var app = Source("src/Solar.Desktop/App.axaml.cs");
            Assert.Contains("Program.ReportFatal(\"App.OnFrameworkInitializationCompleted", app);
            Assert.Contains("desktop.Shutdown(1)", app);
            var log = Source("src/Solar.Core/Services/CrashLog.cs");
            Assert.Contains("[DllImport(\"user32.dll\"", log);
            Assert.Contains("MessageBoxW", log);
            Assert.Contains("startup-crash.log", log);
            Assert.Contains("StartupLogFallbackPath", log);
            Assert.Contains("OperatingSystem.IsWindows()", log);
            var mainWin = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
            Assert.Contains("CrashLog.Write(\"MainWindow.Opened\"", mainWin);
            var chat = Source("src/Solar.Desktop/Views/ChatView.cs");
            Assert.Contains("CrashLog.Write(\"ChatView.RenderConversation\"", chat);
        }
        finally { try { CrashLog.Clear(); } catch (Exception) { } }
    }

    /* ================================================================== 2. payload / deps integrity */

    [Fact]
    public void PayloadZip_DepsIntegrity_EveryDeclaredAssemblyAndNativeLibExists_ApphostMarkerIntact()
    {
        var zipPath = Path.Combine(Repo, "src", "Solar.Setup", "payload.zip");
        Assert.True(File.Exists(zipPath), "missing payload.zip at " + zipPath);
        using var zip = ZipFile.OpenRead(zipPath);
        var names = zip.Entries.Select(e => e.FullName.Replace('\\', '/')).ToList();
        var set = new HashSet<string>(names, StringComparer.OrdinalIgnoreCase);
        Assert.True(names.Count >= 220, "payload should carry the full app (" + names.Count + " files)");

        string ReadText(string name)
        {
            var e = zip.Entries.FirstOrDefault(x => x.FullName.Replace('\\', '/') == name);
            Assert.NotNull(e);
            using var r = new StreamReader(e!.Open(), Encoding.UTF8);
            return r.ReadToEnd();
        }
        byte[] ReadBytes(string name)
        {
            var e = zip.Entries.FirstOrDefault(x => x.FullName.Replace('\\', '/') == name);
            Assert.NotNull(e);
            using var ms = new MemoryStream();
            e!.Open().CopyTo(ms);
            return ms.ToArray();
        }

        // --- deps.json: every runtime & native asset must exist in the payload.
        var depsText = ReadText("Solar.deps.json");
        using var doc = JsonDocument.Parse(depsText);
        var root = doc.RootElement;
        var targetName = root.GetProperty("runtimeTarget").GetProperty("name").GetString()!;
        Assert.Equal(".NETCoreApp,Version=v8.0/win-x64", targetName);
        var targets = root.GetProperty("targets").GetProperty(targetName);
        var libraries = root.GetProperty("libraries");
        var missing = new List<string>();
        var checkedAssets = 0;
        foreach (var lib in targets.EnumerateObject())
        {
            Assert.True(libraries.TryGetProperty(lib.Name, out _), "deps library without a matching targets entry: " + lib.Name);
            foreach (var kind in new[] { "runtime", "native" })
            {
                if (!lib.Value.TryGetProperty(kind, out var assets)) continue;
                foreach (var asset in assets.EnumerateObject())
                {
                    checkedAssets++;
                    var p = asset.Name.Replace('\\', '/');
                    var baseName = p.Contains('/') ? p[(p.LastIndexOf('/') + 1)..] : p;
                    // Published assets are flattened into the app root; native runtimes keep their runtimes/ path too.
                    if (!set.Contains(baseName) && !set.Contains(p)) missing.Add(lib.Name + " → " + p);
                }
            }
        }
        Assert.True(checkedAssets > 100, "expected a full deps graph, checked " + checkedAssets);
        Assert.True(missing.Count == 0, "deps.json assets missing from payload.zip:\n  " + string.Join("\n  ", missing));

        // --- every library in `libraries` has a target entry (no orphan declarations).
        foreach (var lib in libraries.EnumerateObject())
            Assert.True(targets.TryGetProperty(lib.Name, out _), "library declared in libraries but not in targets: " + lib.Name);

        // --- the 4.4/4.5 regression: pruned WebView2 WinForms/WPF wrappers must never be declared without existing.
        foreach (var wrapper in new[] { "Microsoft.Web.WebView2.WinForms.dll", "Microsoft.Web.WebView2.Wpf.dll" })
        {
            bool declared = depsText.Contains(wrapper);
            bool present = set.Contains(wrapper);
            Assert.True(declared == present, $"deps.json and payload disagree about {wrapper}: declared={declared}, present={present}");
        }
        // Both wrappers are shipped now (stock self-contained publish) → the graph is 100% consistent.
        Assert.True(set.Contains("Microsoft.Web.WebView2.WinForms.dll"));
        Assert.True(set.Contains("Microsoft.Web.WebView2.Wpf.dll"));
        Assert.True(set.Contains("Microsoft.Web.WebView2.Core.dll"));
        Assert.True(set.Contains("WebView2Loader.dll"));
        Assert.True(set.Contains("runtimes/win-x64/native/WebView2Loader.dll"));
        Assert.True(set.Contains("av_libglesv2.dll"));
        Assert.True(set.Contains("libSkiaSharp.dll"));
        Assert.True(set.Contains("libHarfBuzzSharp.dll"));
        Assert.True(set.Contains("System.Speech.dll"));
        Assert.True(set.Contains("coreclr.dll"));
        Assert.False(depsText.Contains("NAudio"), "NAudio must stay removed from the dependency graph");

        // --- Solar.exe apphost: valid PE32+ and still embeds the exact Solar.dll host marker.
        var exe = ReadBytes("Solar.exe");
        Assert.True(exe.Length > 100_000);
        Assert.Equal((byte)'M', exe[0]); Assert.Equal((byte)'Z', exe[1]);
        var marker = Encoding.ASCII.GetBytes("Solar.dll");
        Assert.True(exe.AsSpan().IndexOf(marker) > 0, "Solar.exe is missing the embedded Solar.dll apphost marker");
        var peOffset = BitConverter.ToInt32(exe, 0x3C);
        Assert.Equal((byte)'P', exe[peOffset]); Assert.Equal((byte)'E', exe[peOffset + 1]);
        Assert.Equal(0x8664, BitConverter.ToUInt16(exe, peOffset + 4)); // x64

        // --- runtimeconfig.json: self-contained net8.0 with the included framework.
        var rc = ReadText("Solar.runtimeconfig.json");
        using (var rdoc = JsonDocument.Parse(rc))
        {
            var opts = rdoc.RootElement.GetProperty("runtimeOptions");
            Assert.Equal("net8.0", opts.GetProperty("tfm").GetString());
            var frameworks = opts.GetProperty("includedFrameworks");
            Assert.Equal("Microsoft.NETCore.App", frameworks[0].GetProperty("name").GetString());
        }

        // --- version 4.5.1 inside the packaged graph, and core files present.
        Assert.Contains("Solar/6.1.0", depsText);
        Assert.Contains("Solar.Core/6.1.0", depsText);
        Assert.True(set.Contains("Solar.dll"));
        Assert.True(set.Contains("Solar.Core.dll"));
        // 5.0.0 — the intro video was removed: no movie travels in the payload.
        Assert.False(set.Contains("Assets/solar-intro.mp4"), "the 4.3–4.8 intro video must be gone from the payload");

        // --- zero HTML/CSS/JS UI files in the payload (100% native).
        Assert.DoesNotContain(names, n => n.EndsWith(".html", StringComparison.OrdinalIgnoreCase) || n.EndsWith(".css", StringComparison.OrdinalIgnoreCase) || n.EndsWith(".js", StringComparison.OrdinalIgnoreCase));

        // --- the published folder on disk carries the same key files byte-identically.
        var desktopDir = Path.Combine(Repo, "packaging", "desktop-win-x64");
        foreach (var f in new[] { "Solar.exe", "Solar.dll", "Solar.Core.dll", "Solar.deps.json", "Microsoft.Web.WebView2.WinForms.dll", "Microsoft.Web.WebView2.Wpf.dll" })
        {
            var disk = Path.Combine(desktopDir, f);
            Assert.True(File.Exists(disk), "published folder missing " + f);
            Assert.Equal(Sha256(disk), Convert.ToHexString(System.Security.Cryptography.SHA256.HashData(ReadBytes(f))).ToLowerInvariant());
        }
    }

    /* ================================================================== 3. legacy store JSON + full tab smoke */

    private static string WeatherSnapshotJson() => """
        {
          "PlaceName":"New York","Admin":"New York","Country":"United States","Lat":40.71,"Lon":-74.01,
          "Current":{"TempC":7.2,"FeelsC":5.0,"Humidity":63,"WindKmh":12.9,"WindDir":270,"PrecipMm":0,"Uv":1.4,"WeatherCode":2,"IsDay":true,"PressureHpa":1015,"LocalTime":"2026-12-27T13:25:00"},
          "Hours":[{"Time":"2026-12-27T13:00:00","TempC":7.2,"PrecipProb":0,"WindKmh":12.9,"WindDir":270,"Code":2,"IsDay":true},
                   {"Time":"2026-12-27T14:00:00","TempC":8.1,"PrecipProb":10,"WindKmh":13.5,"WindDir":285,"Code":1,"IsDay":true},
                   {"Time":"2026-12-27T15:00:00","TempC":9.0,"PrecipProb":20,"WindKmh":14.0,"WindDir":300,"Code":1,"IsDay":true}],
          "Days":[{"Date":"2026-12-27T00:00:00","MaxC":9.4,"MinC":2.2,"Code":2,"PrecipProb":30,"Uv":1.4,"Sunrise":"7:14 AM","Sunset":"4:31 PM"},
                  {"Date":"2026-12-28T00:00:00","MaxC":10.0,"MinC":2.2,"Code":1,"PrecipProb":25,"Uv":1.2,"Sunrise":"7:14 AM","Sunset":"4:32 PM"}],
          "Air":{"UsAqi":42,"Pm25":9.8,"Pm10":14.0,"Category":"Good"},"FetchedAt":"2026-12-27T13:25:00","Source":"Open-Meteo","Live":true
        }
        """;

    private static string LegacyBlob(string version, bool includeWeather, bool brokenImage)
    {
        var now = "2026-12-27T13:25:00";
        var messages = new List<string>
        {
            """{"Id":"m1","Role":0,"Content":"What's the weather in New York?","At":"2026-12-27T13:20:00","Offline":false,"Sources":[]}""",
            "{".PadRight(1) + "\"Id\":\"m2\",\"Role\":1,\"Content\":\"It is **7°C** in New York with partly cloudy skies.\",\"At\":\"" + now + "\",\"Offline\":false,\"Sources\":[{\"Title\":\"Open-Meteo\",\"Url\":\"https://open-meteo.com\",\"Publisher\":\"Open-Meteo\",\"Domain\":\"open-meteo.com\"}]" + (includeWeather ? ",\"Weather\":" + WeatherSnapshotJson() : "") + "}",
            """{"Id":"m3","Role":0,"Content":"Thank you","At":"2026-12-27T13:21:00","ReplyQuote":"It is 7°C","AttachmentName":"photo.png"}"""
        };
        if (brokenImage)
        {
            // a saved AI-image message whose file no longer exists / invalid data URL → must fall back, never crash
            messages.Add("""{"Id":"m4","Role":1,"Content":"Here is your image","At":"2026-12-27T13:22:00","ArtKind":"image","ArtMarkup":"file:C:\\\\Users\\\\nobody\\\\AppData\\\\Roaming\\\\Solar\\\\images\\\\gone.png","ArtPrompt":"a cat"}""");
            messages.Add("""{"Id":"m5","Role":1,"Content":"Another picture","At":"2026-12-27T13:23:00","ArtKind":"image","ArtMarkup":"data:image/png;base64,NOTVALIDBASE64!!!","ArtPrompt":"a dog"}""");
        }
        var conn = "{\"voice.micCloud\":true,\"browser.external\":true,\"chat.search\":true}";
        var settings = "{\"Theme\":\"light\",\"Zoom\":1.0,\"WindowSize\":\"default\",\"SidebarOpen\":true,\"WeatherUnits\":\"f\",\"HasSeenIntroVideo\":true";
        if (version != "3.0") settings += ",\"MicDevice\":\"Microphone (Realtek(R) Audio)\",\"VoiceRate\":\"1.0\",\"VoiceNeural\":true,\"DailyLimit\":1000";
        settings += "}";
        var tasks = version == "3.0" ? "[]" : "[{\"Id\":\"t1\",\"Title\":\"Old task\",\"Notes\":\"\",\"Priority\":2,\"Done\":false,\"CreatedAt\":\"" + now + "\"},{\"Id\":\"t2\",\"Title\":\"Done task\",\"Priority\":1,\"Done\":true,\"CreatedAt\":\"" + now + "\"}]";
        var memories = version == "3.0" ? "[]" : "[{\"Id\":\"mem1\",\"Text\":\"Lives in New York\",\"Source\":\"manual\",\"CreatedAt\":\"" + now + "\"}]";
        return "{"
            + "\"Settings\":" + settings + ","
            + "\"Conversations\":[{\"Id\":\"legacy-chat\",\"Title\":\"Weather in New York\",\"CreatedAt\":\"" + now + "\",\"UpdatedAt\":\"" + now + "\",\"Pinned\":true,\"Messages\":[" + string.Join(",", messages) + "]},"
            + "{\"Id\":\"legacy-2\",\"Title\":\"\",\"CreatedAt\":\"" + now + "\",\"UpdatedAt\":\"" + now + "\",\"Messages\":[{\"Id\":\"mm1\",\"Role\":1,\"Content\":\"orphan reply\"}]}],"
            + "\"ActiveChatId\":\"legacy-chat\","
            + "\"Tasks\":" + tasks + ","
            + "\"Memories\":" + memories + ","
            + "\"PinnedIdeas\":[\"i1\"],"
            + "\"Connectors\":" + conn + ","
            + "\"Usage\":{\"DayKey\":\"2026-12-27\",\"UnitsUsed\":12,\"Today\":[]},"
            + "\"RecentFiles\":[{\"Name\":\"old.pdf\",\"Path\":\"C:\\\\Users\\\\nobody\\\\old.pdf\",\"Kind\":\"PDF\",\"At\":\"" + now + "\",\"Size\":1234}],"
            + "\"LastNews\":[],"
            + (includeWeather ? "\"LastWeather\":" + WeatherSnapshotJson() + "," : "")
            + "\"LastBackupAt\":\"" + now + "\""
            + "}";
    }

    private static void OpenEverySurfaceWithZeroExceptions(string dataDir)
    {
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dataDir);
        var win = new MainWindow();
        win.Show();
        Pump(150);
        // every workspace tab
        foreach (var ws in new[] { "chat", "explore", "tasks", "history", "settings", "chat" })
        {
            win.Navigate(ws);
            Pump(80);
            Assert.NotNull(win.CurrentView);
            Assert.Equal(ws, win.CurrentView!.Key);
        }
        // all 8 Settings sub-pages
        win.Navigate("settings");
        Pump(100);
        var sv = win.ViewAs<SettingsView>("settings");
        Assert.NotNull(sv);
        foreach (var page in SettingsView.Pages)
        {
            sv!.OpenPage(page.Key);
            Pump(60);
            Assert.Equal(page.Key, sv.CurrentPage);
        }
        // 5.0.0 — Welcome screen overlay (replay, non-first-launch) + close
        win.ShowWelcome(firstLaunch: false);
        Pump(100);
        Assert.True(win.WelcomeVisible);
        win.DismissWelcome("close");
        Pump(320);
        Assert.False(win.WelcomeVisible);
        // chat again + focus ring + theme toggle round-trip
        win.Navigate("chat");
        Pump(80);
        var cv = win.ViewAs<ChatView>("chat");
        Assert.NotNull(cv);
        cv!.ApplyComposerFocus(true);
        Pump(60);
        cv.ApplyComposerFocus(false);
        win.Sh.Settings.Theme = "dark"; win.ApplyTheme(); Pump(120);
        win.Sh.Settings.Theme = "light"; win.ApplyTheme(); Pump(120);
        win.Close();
        Pump(120);
    }

    [AvaloniaFact]
    public void LegacyStores_V30_To_V44_LoadCleanly_AndOpenEverySurface_WithZeroExceptions()
    {
        var cases = new (string Version, bool Weather, bool BrokenImage)[]
        {
            ("3.0", false, false),
            ("4.0", true, false),
            ("4.1", true, false),
            ("4.2", true, true),
            ("4.3", true, true),
            ("4.4", true, true),
        };
        foreach (var c in cases)
        {
            var dir = TestEnv.TempDir("v451-legacy-" + c.Version.Replace(".", ""));
            var blob = LegacyBlob(c.Version, c.Weather, c.BrokenImage);
            File.WriteAllText(Path.Combine(dir, "solar-data.json"), blob);
            // the store itself must load every legacy blob without dropping data
            var store = new SolarStore(Path.Combine(dir, "solar-data.json"));
            var data = store.Load();
            Assert.Equal(2, data.Conversations.Count);
            Assert.Equal("legacy-chat", data.ActiveChatId);
            Assert.Equal("f", data.Settings.WeatherUnits);
            Assert.True(data.Connectors.Count >= 43);
            Assert.True(data.Settings.HasSeenIntroVideo);
            // 5.0.0 — legacy HasSeenIntroVideo=true migrates into HasSeenWelcome=true.
            Assert.True(data.Settings.HasSeenWelcome);
            // and the real window + every tab/sub-page/overlay must open with zero exceptions
            OpenEverySurfaceWithZeroExceptions(dir);
        }
    }

    [AvaloniaFact]
    public void StartupSmoke_FreshInstall_CreatesMainWindowAndEveryTab_NoExceptions_AndSelftestPasses()
    {
        var dir = Fresh("v451-smoke");
        TestEnv.MarkIntroSeen(dir);
        OpenEverySurfaceWithZeroExceptions(dir);

        // window-less self test used by `Solar.exe --selftest`
        var code = Solar.Desktop.SelfTest.Run();
        Assert.Equal(0, code);
        var log = File.ReadAllText(Solar.Desktop.SelfTest.LogPath);
        Assert.Contains("SELFTEST OK", log);
        Assert.Contains("Legacy 4.4 JSON", log);
        Assert.Contains("Native weather chart math", log);
    }

    [Fact]
    public void SelfTestMode_FlagAndEnv_AreRecognised_ByProgram()
    {
        Assert.True(Program.IsSelfTestMode(new[] { "--selftest" }));
        Assert.True(Program.IsSelfTestMode(new[] { "/selftest" }));
        Assert.False(Program.IsSelfTestMode(new[] { "--version" }));
        var old = Environment.GetEnvironmentVariable("SOLAR_SELFTEST");
        try
        {
            Environment.SetEnvironmentVariable("SOLAR_SELFTEST", "1");
            Assert.True(Program.IsSelfTestMode(Array.Empty<string>()));
            Environment.SetEnvironmentVariable("SOLAR_SELFTEST", null);
            Assert.False(Program.IsSelfTestMode(Array.Empty<string>()));
        }
        finally { Environment.SetEnvironmentVariable("SOLAR_SELFTEST", old); }
    }

    /* ================================================================== 4. defensive weather card + versions */

    [AvaloniaFact]
    public void WeatherCard_ToleratesLegacyNullSnapshot_AndVersionIs451()
    {
        Fresh("v451-weather");
        // null lists (old / partial snapshots) must never throw
        var snap = new WeatherSnapshot { Days = null!, Hours = null!, Current = null! };
        var card = new WeatherCard(snap, fahrenheit: false, compact: false);
        Assert.NotNull(card);
        var win = new MainWindow();
        win.Show();
        win.Navigate("settings");
        Pump(100);
        win.Close();
        Pump(80);

        Assert.Equal("6.1.0", AppInfo.Version);
        Assert.Equal("6.1.0.0", AppInfo.VersionQuad);
        Assert.Equal("Solar-Setup-6.1.0.exe", AppInfo.SetupName);
        Assert.Contains("<Version>6.1.0</Version>", Source("src/Solar.Desktop/Solar.Desktop.csproj"));
        Assert.Contains("<Version>6.1.0</Version>", Source("src/Solar.Core/Solar.Core.csproj"));
        Assert.Contains("<AssemblyName>Solar-Setup-6.1.0</AssemblyName>", Source("src/Solar.Setup/Solar.Setup.csproj"));
        Assert.Contains("4.5.1", Source("NOTES.md"));
    }
}
