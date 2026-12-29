using System.Text;
using Avalonia;
using Avalonia.Media;
using Solar.Core;
using Solar.Core.Data;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Theme;
using Solar.Desktop.Views;

namespace Solar.Desktop;

/// <summary>
/// Solar 4.5.1 — window-less self test (`Solar.exe --selftest` or SOLAR_SELFTEST=1).
/// Runs the non-UI parts of Solar's startup path for real — store load (including legacy 4.4-era
/// JSON), palette tokens, icon data, box shadows, the native weather chart math, asset presence —
/// writes the result to %LOCALAPPDATA%\Solar\selftest.log and exits 0 (green) or 1 (failure).
/// It never opens a window, so it is safe to run from a terminal or a script.
/// </summary>
public static class SelfTest
{
    public static string LogPath
    {
        get
        {
            try
            {
                var dir = Path.GetDirectoryName(CrashLog.LogPath) ?? Path.GetTempPath();
                return Path.Combine(dir, "selftest.log");
            }
            catch (Exception) { return Path.Combine(Path.GetTempPath(), "solar-selftest.log"); }
        }
    }

    public static int Run()
    {
        var log = new List<string>();
        int failed = 0;
        void Line(string s) { log.Add(s); try { Console.WriteLine(s); } catch (Exception) { } }
        void Check(string name, Action body)
        {
            try { body(); Line("  OK    " + name); }
            catch (Exception ex) { failed++; Line("  FAIL  " + name + " — " + ex.GetType().Name + ": " + ex.Message); Line(ex.ToString()); }
        }
        bool finished = false;
        try
        {
            Line("Solar " + AppInfo.Version + " self test · " + DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss"));
            Line("OS: " + System.Runtime.InteropServices.RuntimeInformation.OSDescription);
            Line("BaseDir: " + AppContext.BaseDirectory);
            Line("DataDir: " + AppPaths.DataDir);

            Check("AppInfo version/paths", () =>
            {
                if (string.IsNullOrEmpty(AppInfo.Version)) throw new Exception("version empty");
                if (!Path.IsPathRooted(AppPaths.DataDir)) throw new Exception("DataDir not rooted");
            });

            Check("Windows application manifest (supportedOS list + PerMonitorV2 DPI for NativeControlHost)", () =>
            {
                if (!OperatingSystem.IsWindows()) { Line("        (not Windows — RT_MANIFEST resource check skipped)"); return; }
                var manifest = Win32Manifest.TryReadOwnManifest();
                if (manifest is null) throw new Exception("the running executable has no RT_MANIFEST resource");
                if (!Win32Manifest.HasSupportedOs(manifest)) throw new Exception("RT_MANIFEST lacks the Windows 10/11 supportedOS GUID " + Win32Manifest.SupportedOsWin10);
                if (!Win32Manifest.HasDpiAndLongPath(manifest)) throw new Exception("RT_MANIFEST lacks PerMonitorV2 dpiAwareness / longPathAware");
            });

            Check("Data folder writable", () =>
            {
                Directory.CreateDirectory(AppPaths.DataDir);
                var probe = Path.Combine(AppPaths.DataDir, ".selftest-write.tmp");
                File.WriteAllText(probe, "ok");
                File.Delete(probe);
            });

            Check("Store load (current user data, read-only)", () =>
            {
                var store = new SolarStore();
                var data = store.Load();
                if (data is null) throw new Exception("store returned null");
                if (data.Settings is null) throw new Exception("settings null");
                if (data.Connectors is null || data.Connectors.Count < ConnectorsData.All.Length) throw new Exception("connectors not normalized");
            });

            Check("Legacy 4.4 JSON (removed MicDevice / voice.micCloud) loads cleanly", () =>
            {
                var tmp = Path.Combine(Path.GetTempPath(), "solar-selftest-" + Guid.NewGuid().ToString("N") + ".json");
                try
                {
                    File.WriteAllText(tmp, LegacyV44Json);
                    var store = new SolarStore(tmp);
                    var data = store.Load();
                    if (data.Conversations.Count == 0) throw new Exception("legacy conversations were dropped");
                    if (data.Settings.WeatherUnits != "f") throw new Exception("legacy settings not read");
                    if (!data.Connectors.ContainsKey("browser.external")) throw new Exception("legacy connector value was lost");
                    if (data.Connectors.Count < ConnectorsData.All.Length) throw new Exception("connectors incomplete");
                    foreach (var c in ConnectorsData.All) if (!data.Connectors.ContainsKey(c.Id)) throw new Exception("connector not normalized: " + c.Id);
                }
                finally { try { File.Delete(tmp); } catch (Exception) { } }
            });

            Check("Palette tokens + box shadows (light & dark)", () =>
            {
                foreach (var dark in new[] { false, true })
                {
                    var p = Palette.Create(dark);
                    if (p.Bg is null || p.Coral is null || p.FocusRing is null) throw new Exception("token null");
                    if (p.CardShadow.Count == 0) throw new Exception("CardShadow did not parse");
                    var focus = BoxShadows.Parse(dark ? "0 0 0 3 #55FF6D4D" : "0 0 0 3 #33FF6D4D, 0 6 22 0 #0D000000");
                    if (focus.Count == 0) throw new Exception("focus ring did not parse");
                }
                Palette.Set(false);
            });

            Check("Icon data (startup + chat + settings icons)", () =>
            {
                foreach (var id in new[] { "k-sidebar_minimalistic_linear", "i-chatPlus", "i-settings", "i-tabChat", "i-tabNews", "i-tabTasks", "i-history", "i-bolt", "i-devices", "i-search", "i-ghost", "i-plus", "i-arrowUp", "i-sound", "i-reply", "i-copy", "i-refresh", "i-link", "i-doc", "i-info", "i-wand" })
                    if (IconData.Get(id) is null) throw new Exception("missing icon " + id);
            });

            Check("Agent engine + Device service (real tool execution, no network)", () =>
            {
                var data = new Solar.Core.Models.AppData();
                var settings = new Solar.Core.Models.AppSettings { AgentMode = true };
                var req = Solar.Core.Services.AgentEngine.Detect("add a task: Solar selftest task");
                if (req is null) throw new Exception("AgentEngine did not detect a task request");
                var outcome = Solar.Core.Services.AgentEngine.RunAsync(req!, data, settings, null, null).GetAwaiter().GetResult();
                if (!outcome.Ok || data.Tasks.Count != 1) throw new Exception("AgentEngine task add failed: " + outcome.Summary);
                var mem = Solar.Core.Services.AgentEngine.Detect("remember that my passcode is 1234");
                if (mem is null) throw new Exception("AgentEngine did not detect a memory request");
                var memOut = Solar.Core.Services.AgentEngine.RunAsync(mem!, data, settings, null, null).GetAwaiter().GetResult();
                if (!memOut.Ok || data.Memories.Any(m => m.Text.Contains("1234"))) throw new Exception("memory secret scrubbing failed");
                var snap = new Solar.Core.Services.DeviceService().Snapshot();
                if (string.IsNullOrWhiteSpace(snap.Os) || Solar.Core.Services.DeviceService.Rows(snap).Count != 8) throw new Exception("device snapshot incomplete");
                if (Solar.Core.Services.AgentEngine.Tools.Length != 9) throw new Exception("agent tool list incomplete");
            });

            Check("Fonts parse", () =>
            {
                if (Ui.BodyFont is null || Ui.BrandFont is null) throw new Exception("font family null");
            });

            Check("Native weather chart math (spline + exact tooltips)", () =>
            {
                var now = new DateTime(2026, 12, 27, 14, 0, 0);
                var hours = new List<HourlyPoint>();
                for (int i = 0; i < 24; i++)
                {
                    var t = now.AddHours(i);
                    hours.Add(new HourlyPoint { Time = t, TempC = 2 + i * 0.5, PrecipProb = i * 4, WindKmh = 8 + i * 0.4, WindDir = (270 + i * 15) % 360, Code = i % 4, IsDay = t.Hour >= 7 && t.Hour < 17 });
                }
                var chart = new WeatherChart { Height = WeatherChart.DefaultHeight };
                chart.SetData(hours, fahrenheit: true, WeatherMetric.Temperature);
                if (chart.PointCount != 24) throw new Exception("chart points " + chart.PointCount);
                var tip = chart.TooltipFor(0);
                if (!tip.Contains("Now") || !tip.Contains("°F")) throw new Exception("unexpected temperature tooltip: " + tip);
                chart.SetMetric(WeatherMetric.Precipitation);
                if (!chart.TooltipFor(5).Contains("20%")) throw new Exception("unexpected precip tooltip: " + chart.TooltipFor(5));
                chart.SetMetric(WeatherMetric.Wind);
                if (!chart.TooltipFor(5).Contains("mph")) throw new Exception("unexpected wind tooltip: " + chart.TooltipFor(5));
                var slopes = WeatherChart.MonotoneSlopes(new double[] { 0, 1, 2, 3 }, new double[] { 1, 2, 2, 4 });
                if (slopes.Length != 4) throw new Exception("slopes length");
                var pts = WeatherChart.SampleSpline(new List<Point> { new(0, 0), new(10, 4), new(20, 2) }, 8);
                if (pts.Count != 17) throw new Exception("spline samples " + pts.Count);
                var rangeBar = new TempRangeBar { LowC = 2, HighC = 9, WeekMinC = 1, WeekMaxC = 10 };
                if (rangeBar.Height <= 0) throw new Exception("range bar");
                var ids = new BreakdownSegment("done", "Done", 1, Colors.Coral);
                var bar = new TasksBreakdownBar();
                bar.SetData(1, 1, 2, 1);
                if (bar.Total != 5 || ids.Count != 1) throw new Exception("breakdown bar");
            });

            Check("Bundled assets next to Solar.exe", () =>
            {
                var dir = AppContext.BaseDirectory;
                var required = new List<string> { "Solar.dll", "Solar.Core.dll" };
                // In the real published / installed layout the apphost (Solar.exe on Windows, Solar ELF on
                // Linux) sits beside the deps + runtimeconfig.
                if (File.Exists(Path.Combine(dir, "Solar.exe")) || (OperatingSystem.IsLinux() && File.Exists(Path.Combine(dir, "Solar"))))
                {
                    required.Add("Solar.deps.json");
                    required.Add("Solar.runtimeconfig.json");
                }
                foreach (var rel in required)
                {
                    var p = Path.Combine(dir, rel.Replace('/', Path.DirectorySeparatorChar));
                    if (!File.Exists(p)) throw new Exception("missing " + rel + " in " + dir);
                    if (new FileInfo(p).Length <= 0) throw new Exception("empty " + rel);
                }
            });

            Check("App data round-trip save (to a temp copy)", () =>
            {
                var tmpdir = Path.Combine(Path.GetTempPath(), "solar-selftest-" + Guid.NewGuid().ToString("N"));
                Directory.CreateDirectory(tmpdir);
                try
                {
                    var store = new SolarStore(Path.Combine(tmpdir, "solar-data.json"));
                    store.Load();
                    store.Data.Settings.WeatherUnits = "c";
                    store.Save();
                    var store2 = new SolarStore(store.FilePath);
                    var data2 = store2.Load();
                    if (data2.Settings.WeatherUnits != "c") throw new Exception("round-trip failed");
                }
                finally { try { Directory.Delete(tmpdir, true); } catch (Exception) { } }
            });

            finished = true;
            Line(failed == 0 ? "SELFTEST OK — all checks passed" : "SELFTEST FAILED — " + failed + " check(s) failed");
            return failed == 0 ? 0 : 1;
        }
        catch (Exception ex)
        {
            Line("SELFTEST CRASHED — " + ex.GetType().Name + ": " + ex.Message);
            Line(ex.ToString());
            return 1;
        }
        finally
        {
            try
            {
                var path = LogPath;
                var dir = Path.GetDirectoryName(path);
                if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
                var sb = new StringBuilder();
                sb.AppendLine("Solar " + AppInfo.Version + " selftest · " + DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss"));
                foreach (var l in log) sb.AppendLine(l);
                if (!finished) sb.AppendLine("SELFTEST ABORTED");
                File.AppendAllText(path, sb.ToString() + new string('-', 70) + Environment.NewLine, Encoding.UTF8);
            }
            catch (Exception) { }
        }
    }

    private static readonly string LegacyV44Json = """
    {
      "Settings": { "Theme": "light", "Zoom": 1.0, "WindowSize": "default", "SidebarOpen": true, "WeatherUnits": "f",
                    "HasSeenIntroVideo": true, "MicDevice": "Microphone (Realtek Audio)", "VoiceRate": "1.0" },
      "Conversations": [ { "Id": "legacy-1", "Title": "Old chat", "Pinned": false,
        "Messages": [ { "Id": "m1", "Role": 0, "Content": "hi" }, { "Id": "m2", "Role": 1, "Content": "Hello!" } ] } ],
      "ActiveChatId": "legacy-1",
      "Tasks": [ { "Id": "t1", "Title": "Old task", "Priority": 2, "Done": false } ],
      "Memories": [ { "Id": "mem1", "Text": "Lives in New York", "Source": "manual" } ],
      "PinnedIdeas": [ "i1" ],
      "Connectors": { "voice.micCloud": true, "browser.external": true },
      "Usage": { "DayKey": "2026-12-27", "UnitsUsed": 3 },
      "RecentFiles": [],
      "LastNews": []
    }
    """;
}
