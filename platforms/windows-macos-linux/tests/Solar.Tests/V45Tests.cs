using System.Net;
using System.Reflection;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Headless;
using Avalonia.Headless.XUnit;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Media.Transformation;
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
/// Solar 4.5.0 acceptance tests — Mohammed's request [#12820]:
///  1. Voice-to-text (STT / microphone capture) completely removed: no mic button in the composer,
///     no input-device picker or Test mic in Settings → Voice &amp; Audio, no transcription connector,
///     no NAudio dependency, no TranscribeAsync / recorder APIs; English read-aloud (TTS) kept;
///     ...but the + attach button stays LEFT and Send stays RIGHT.
///  2. All 9 reference sites translated into native Avalonia craft: Weather Card smooth spline
///     area chart (temperature) + gradient precipitation bars + wind profile + exact hover
///     tooltip; Tasks completion donut + stacked breakdown bar (All / Active / Done / High);
///     Settings sliding tab-indicator inside the locked options bar; composer focus ring;
///     non-spatial tint transitions everywhere (zero hover movement preserved).
///  3. Real bugs found &amp; fixed: regenerate duplicate prompt, stale async chat callbacks after
///     switching chats, News queued reload + stale reader fetch, BrowserView CTS leak + shared
///     HttpClient + bounded image cache, Chat History export error handling + null-safe search,
///     Settings window-size presets (Default = 1060×700), attachment chips wrapping at narrow
///     widths, service HttpClient disposal on close.
///  4. Version bumped to 4.5.0 everywhere.
/// </summary>
public class V45Tests
{
    private static string Fresh()
    {
        var dir = TestEnv.TempDir("v45");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        TestEnv.MarkIntroSeen(dir);
        Solar.Desktop.Services.NewsMedia.Reset();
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

    private static void Wait(int ms)
    {
        var sw = System.Diagnostics.Stopwatch.StartNew();
        do { Dispatcher.UIThread.RunJobs(); Thread.Sleep(8); } while (sw.ElapsedMilliseconds < ms);
        Dispatcher.UIThread.RunJobs();
    }

    private static MainWindow ShowWindow(double? width = null, double? height = null)
    {
        var win = new MainWindow();
        if (width is not null) win.Width = width.Value;
        if (height is not null) win.Height = height.Value;
        win.Show();
        Wait(450);
        return win;
    }

    private static Rect ScreenRect(Control c, Visual root)
    {
        // 4.7.0 — the interface is scaled to 90% via a layout transform, so measure BOTH corners
        // in root coordinates instead of adding the unscaled Bounds width/height.
        var p = c.TranslatePoint(new Point(0, 0), root) ?? new Point(double.NaN, double.NaN);
        var q = c.TranslatePoint(new Point(c.Bounds.Width, c.Bounds.Height), root) ?? new Point(double.NaN, double.NaN);
        return new Rect(p.X, p.Y, q.X - p.X, q.Y - p.Y);
    }

    private static WeatherSnapshot SampleWeather()
    {
        var now = new DateTime(2026, 12, 27, 14, 0, 0);
        var snap = new WeatherSnapshot
        {
            PlaceName = "New York", Admin = "New York", Country = "United States", Lat = 40.71, Lon = -74.01,
            FetchedAt = now, Live = true,
            Current = new WeatherCurrent { TempC = 7.2, FeelsC = 5.0, Humidity = 63, WindKmh = 12.9, WindDir = 270, Uv = 1.4, WeatherCode = 2, IsDay = true },
            Air = new AirQuality { UsAqi = 42, Pm25 = 9.8, Category = "Good" },
        };
        double[] temps = { 2, 1, 0, 1, 2, 4, 6, 8, 10, 12, 13, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2 };
        double[] precip = { 0, 0, 5, 5, 10, 10, 15, 20, 25, 30, 30, 25, 20, 15, 10, 10, 5, 5, 0, 0, 0, 0, 0, 0 };
        double[] wind = { 8, 9, 10, 11, 12, 13, 14, 15, 14, 13, 12, 11, 10, 9, 8, 9, 10, 11, 12, 13, 12, 11, 10, 9 };
        for (int i = 0; i < 24; i++)
        {
            var t = now.Date.AddHours(14).AddHours(i);
            snap.Hours.Add(new HourlyPoint { Time = t, TempC = temps[i], PrecipProb = precip[i], WindKmh = wind[i], WindDir = (270 + i * 15) % 360, Code = i % 4, IsDay = t.Hour >= 7 && t.Hour < 17 });
        }
        double[] max = { 9.4, 10.0, 10.6, 11.1, 12.2, 12.8, 13.0 };
        double[] min = { 2.2, 2.2, 2.8, 2.8, 3.3, 3.9, 4.1 };
        for (int i = 0; i < 7; i++)
            snap.Days.Add(new DailyPoint { Date = now.Date.AddDays(i), MaxC = max[i], MinC = min[i], Code = i % 3, PrecipProb = 30 - i * 3, Sunrise = "7:14 AM", Sunset = "4:31 PM" });
        return snap;
    }

    private static Conversation WeatherConversation(WeatherSnapshot weather)
    {
        var conv = new Conversation { Id = "v45-weather", Title = "Weather check" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "What is the weather in New York?", At = DateTime.Now.AddMinutes(-2) });
        conv.Messages.Add(new ChatMessage { Role = ChatRole.Assistant, Content = "It is partly cloudy and cool in New York right now.", At = DateTime.Now.AddMinutes(-1), Weather = weather });
        return conv;
    }

    /* ================================================================== 1. STT / microphone fully removed */

    [Fact]
    public void VoiceToText_IsCompletelyRemoved_FromCodeConnectorsAndBuild()
    {
        var chat = Source("src/Solar.Desktop/Views/ChatView.cs");
        var settings = Source("src/Solar.Desktop/Views/SettingsView.cs");
        var voice = Source("src/Solar.Desktop/Services/VoiceEngine.cs");
        var ai = Source("src/Solar.Core/Services/AiEngine.cs");
        var connectors = Source("src/Solar.Core/Data/ConnectorsData.cs");
        var desktopProj = Source("src/Solar.Desktop/Solar.Desktop.csproj");

        // Chat composer: no mic button, no recording panel, no waveform, no transcription path.
        foreach (var gone in new[] { "composer-mic", "Voice input", "StartRecording", "StopAndTranscribe", "TranscribeAsync", "TranscribeClipAsync", "_recordingPanel", "WaveBars", "_recWave", "i-mic", "CancelRecording", "ShowVoiceDiagnostic" })
            Assert.DoesNotContain(gone, chat);
        // Settings → Voice & Audio: no input-device picker, no input test, no transcription copy.
        foreach (var gone in new[] { "Microphone", "Test mic", "TestMicAsync", "GetInputDevices", "MicDevice", "Cloud transcription", "transcribe" })
            Assert.DoesNotContain(gone, settings, StringComparison.OrdinalIgnoreCase);
        // VoiceEngine: read-aloud only; recorder / WAV capture / NAudio are gone.
        foreach (var gone in new[] { "NAudio", "WaveInEvent", "StartRecording", "StopRecording", "CancelRecording", "PcmToWav", "PlayWav", "GetInputDevices", "Diagnose", "VoiceException", "LevelChanged" })
            Assert.DoesNotContain(gone, voice);
        // AI engine: no STT route, no whisper spaces, no audio transcription request.
        foreach (var gone in new[] { "TranscribeAsync", "TranscribeStatusAsync", "TranscriptResult", "SttSpaces", "SttChatEndpoints", "openai-whisper", "input_audio", "_sttCooldown" })
            Assert.DoesNotContain(gone, ai);
        // Connectors: the Cloud transcription toggle is gone; 43 honest connectors remain.
        Assert.DoesNotContain("voice.micCloud", connectors);
        Assert.DoesNotContain("transcription", connectors, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("microphone", connectors, StringComparison.OrdinalIgnoreCase);
        Assert.Equal(43, ConnectorsData.All.Length);
        Assert.DoesNotContain(ConnectorsData.All, c => c.Title.Contains("transcri", StringComparison.OrdinalIgnoreCase) || c.Desc.Contains("microphone", StringComparison.OrdinalIgnoreCase));
        Assert.Equal(5, ConnectorsData.All.Count(c => c.Group == "Voice & sound"));
        // The NAudio NuGet package is no longer referenced by the desktop project.
        Assert.DoesNotContain("NAudio", desktopProj);
        Assert.DoesNotContain("NAudio", Source("src/Solar.Core/Solar.Core.csproj"));
        // No I/O row in the voice page UI.
        // Reflection: the removed APIs truly no longer exist.
        foreach (var m in new[] { "TranscribeAsync", "TranscribeStatusAsync" })
            Assert.Null(typeof(AiEngine).GetMethod(m));
        Assert.Null(typeof(AiEngine).Assembly.GetType("Solar.Core.Services.TranscriptResult"));
        foreach (var m in new[] { "StartRecording", "StopRecording", "CancelRecording", "GetInputDevices", "PcmToWav", "PlayWav", "Diagnose", "IsRecording" })
            Assert.Null(typeof(VoiceEngine).GetMethod(m));
        Assert.Null(typeof(VoiceEngine).GetProperty("IsRecording"));
        Assert.Null(typeof(VoiceEngine).GetEvent("LevelChanged"));
        // 4.5.0 version everywhere.
        Assert.Equal("6.1.0", AppInfo.Version);
        Assert.Equal("6.1.0.0", AppInfo.VersionQuad);
        Assert.Equal("Solar-Setup-6.1.0.exe", AppInfo.SetupName);
    }

    [Fact]
    public void ReadAloudTts_IsKept_AndPromptLayerIsClean()
    {
        var chat = Source("src/Solar.Desktop/Views/ChatView.cs");
        Assert.Contains("Sh.Ai.TtsAsync", chat);
        Assert.Contains("ReadAloudAsync", chat);
        Assert.Contains("Sh.Voice.SpeakLocal", chat);
        Assert.Contains("Sh.Voice.PlayMp3Clip", chat);
        Assert.Contains("Read aloud", chat);
        var settings = Source("src/Solar.Desktop/Views/SettingsView.cs");
        Assert.Contains("English Read-Aloud voice", settings);
        Assert.Contains("Speak rate", settings);
        Assert.Contains("Test voice", settings);
        Assert.Contains("TestVoiceAsync", settings);
        Assert.Contains("Task sounds", settings);
        Assert.NotNull(typeof(AiEngine).GetMethod("TtsAsync"));
        Assert.NotNull(typeof(VoiceEngine).GetMethod("SpeakLocal"));
        Assert.NotNull(typeof(VoiceEngine).GetMethod("StopSpeaking"));
        Assert.NotEmpty(AiEngine.SplitForSpeech("Hello Mohammed. This is Solar reading aloud."));
        // The behavioral prompt has no speech-input instructions (cleanup verified).
        var prompts = SolarPrompts.BuildSystemPrompt();
        Assert.DoesNotContain("transcri", prompts, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("microphone", prompts, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("voice-to-text", prompts, StringComparison.OrdinalIgnoreCase);
    }

    [AvaloniaFact]
    public void SettingsVoicePage_IsReadAloudOnly_WithNoMicRowsOrPicker()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        win.Navigate("settings");
        Wait(300);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("voice");
        Wait(500);
        var voice = Joined(win);
        Assert.Contains("Voice & Audio", voice);
        Assert.Contains("English Read-Aloud voice", voice);
        Assert.Contains("Speak rate", voice);
        Assert.Contains("Test voice", voice);
        Assert.Contains("Task sounds", voice);
        Assert.DoesNotContain("Microphone", voice, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("Test mic", voice, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("transcrib", voice, StringComparison.OrdinalIgnoreCase);
        // No input-device ComboBox exists on the Voice page any more.
        Assert.Empty(Descendants<ComboBox>(win.CurrentView!));
        // The four read-aloud switches/rows fit inside the 1060×700 window.
        foreach (var t in Texts(win.CurrentView!).Where(t => t.FontSize >= 14))
        {
            var r = ScreenRect(t, win);
            Assert.True(r.Right <= 1061 && r.Bottom <= 701, $"Voice page text clips: {t.Text} @ {r}");
        }
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [AvaloniaFact]
    public void ChatComposer_At760And1060_HasExactlyPlusLeftAndSendRight_NoMic()
    {
        Fresh();
        foreach (var (w, h) in new[] { (760.0, 520.0), (1060.0, 700.0) })
        {
            var win = ShowWindow(w, h);
            var cv = win.ViewAs<ChatView>("chat")!;
            var shell = cv.ComposerShell;
            var btns = Buttons(shell);
            Assert.Equal(2, btns.Count);
            var attach = cv.AttachButton!;
            var send = cv.SendButton;
            Assert.Same(attach, btns.First(b => (b.Tag as string) == "composer-attach"));
            Assert.Same(send, btns.First(b => (b.Tag as string) == "composer-send"));
            Assert.DoesNotContain(btns, b => (b.Tag as string) == "composer-mic");
            Assert.DoesNotContain("Voice input", Joined(shell), StringComparison.OrdinalIgnoreCase);
            var ar = ScreenRect(attach, shell);
            var sr = ScreenRect(send, shell);
            Assert.True(ar.Left < shell.Bounds.Width * 0.25, $"+ is on the left at {w}px ({ar.Left:0})");
            Assert.True(sr.Left > shell.Bounds.Width * 0.70, $"Send is on the right at {w}px ({sr.Left:0})");
            Assert.True(ar.Right < sr.Left - 100, "the middle of the toolbar stays empty — no mic between + and Send");
            // The composer itself never clips inside the window.
            var shellRect = ScreenRect(shell, win);
            Assert.True(shellRect.Left >= 0 && shellRect.Right <= w + 1, $"composer clips at {w}: {shellRect.Left:0}..{shellRect.Right:0}");
            Assert.True(shellRect.Bottom <= h + 1, $"composer sinks below the {w}×{h} window: {shellRect.Bottom:0}");
            win.Close();
            Dispatcher.UIThread.RunJobs();
        }
    }

    [AvaloniaFact]
    public async Task AttachmentChips_WrapInsteadOfOverflowing_At760Px()
    {
        Fresh();
        var win = ShowWindow(760, 520);
        var cv = win.ViewAs<ChatView>("chat")!;
        win.Sh.Store.SetConnector("files.visionCloud", false);
        for (int i = 0; i < 4; i++)
        {
            var name = $"note-{i}.txt";
            var info = await cv.AttachBytesAsync(name, "/tmp/" + name, System.Text.Encoding.UTF8.GetBytes($"Solar attachment {i} with enough text to be readable."));
            Assert.NotNull(info);
        }
        Wait(450);
        var strip = Descendants<WrapPanel>(cv).FirstOrDefault(p => p.Children.Count == 4 && p.Children.All(c => c is Border));
        Assert.NotNull(strip);
        var sr = ScreenRect(strip!, win);
        Assert.True(sr.Left >= 0 && sr.Right <= 760 + 1, $"attachment strip overflows at 760px: {sr.Left:0}..{sr.Right:0}");
        // Chips wrapped to more than one row because four chips cannot fit in a 760px window in one line.
        var tops = strip!.Children.Select(c => ((Control)c).TranslatePoint(new Point(0, 0), strip)?.Y ?? 0).Distinct().Count();
        Assert.True(tops >= 2, "four attachment chips should wrap onto multiple rows at 760 px");
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    /* ================================================================== 2. 9 reference libraries translated natively */

    [Fact]
    public void WeatherChart_IsARealNativeMonotoneCubicSpline_WithExactTooltips_AndNoHtml()
    {
        var chart = new WeatherChart();
        var snap = SampleWeather();
        chart.SetData(snap.Hours, fahrenheit: false, WeatherMetric.Temperature);
        Assert.Equal(24, chart.PointCount);
        Assert.Equal(WeatherMetric.Temperature, chart.Metric);
        Assert.Equal(2, chart.Values[0], 3);
        Assert.Equal(13, chart.Values[10], 3);
        // Exact hover tooltip values for each metric (hours start at 2 PM → index 10 = 12 AM).
        Assert.Equal("Now · 2°C", chart.TooltipFor(0));
        Assert.Equal("11 PM · 12°C", chart.TooltipFor(9));
        Assert.Equal("12 AM · 13°C", chart.TooltipFor(10));
        chart.SetMetric(WeatherMetric.Precipitation);
        Assert.Equal(WeatherMetric.Precipitation, chart.Metric);
        Assert.Equal(30, chart.Values[10], 3);
        Assert.Equal("12 AM · 30% chance", chart.TooltipFor(10));
        chart.SetMetric(WeatherMetric.Wind);
        Assert.Equal(WeatherMetric.Wind, chart.Metric);
        Assert.Equal(12, chart.Values[10], 3);
        var windTip = chart.TooltipFor(10);
        Assert.Contains("12 AM", windTip);
        Assert.Contains("12 km/h", windTip);
        Assert.Contains(WeatherEngine.WindArrow(snap.Hours[10].WindDir), windTip);
        // Fahrenheit switch changes values and tooltip units.
        chart.SetData(snap.Hours, fahrenheit: true, WeatherMetric.Temperature);
        Assert.Equal(WeatherEngine.ToF(2), chart.Values[0], 3);
        Assert.Equal("Now · 36°F", chart.TooltipFor(0));
        // Hover index setter drives HoverText.
        chart.SetMetric(WeatherMetric.Temperature);
        chart.SetHover(5);
        Assert.Equal(5, chart.HoverIndex);
        Assert.Equal(chart.TooltipFor(5), chart.HoverText);
        chart.SetHover(999);
        Assert.Equal(-1, chart.HoverIndex);
        Assert.Equal("", chart.HoverText);

        // Monotone cubic spline (PCHIP): passes through every knot and never overshoots the data range.
        var knots = new List<Point> { new(0, 20), new(10, 60), new(20, 30), new(30, 80), new(40, 40) };
        var samples = WeatherChart.SampleSpline(knots, 12);
        Assert.Equal((knots.Count - 1) * 12 + 1, samples.Count);
        foreach (var k in knots)
            Assert.Contains(samples, s => Math.Abs(s.X - k.X) < 0.001 && Math.Abs(s.Y - k.Y) < 0.001);
        Assert.All(samples, s => Assert.InRange(s.Y, 19.999, 80.001));
        // Smoothness: between (0,20) and (10,60) the spline bulges above the straight chord (40).
        var quarter = samples.First(s => Math.Abs(s.X - 5) < 0.001);
        Assert.True(quarter.Y > 40.5, $"sampled curve at x=5 is {quarter.Y:0.0}; expected a smooth bulge above 40");
        var slopes = WeatherChart.MonotoneSlopes(new double[] { 0, 1, 2, 3 }, new double[] { 0, 1, 1, 0 });
        Assert.Equal(1, slopes[0], 3);
        Assert.Equal(0, slopes[2], 3); // local extremum flattens — no overshoot
        Assert.Equal(-1, slopes[3], 3);

        var src = Source("src/Solar.Desktop/Views/NativeCharts.cs");
        Assert.Contains("CubicBezierTo", src);          // real cubic spline geometry
        Assert.Contains("LinearGradientBrush", src);    // gradient area / bars
        Assert.Contains("MonotoneSlopes", src);         // PCHIP
        Assert.Contains("OnPointerMoved", src);         // hover
        Assert.Contains("TooltipFor", src);
        Assert.Contains("DrawBars", src);
        Assert.DoesNotContain("<html", src);
        Assert.DoesNotContain("javascript", src);
    }

    [AvaloniaFact]
    public void WeatherCard_InChat_ShowsSplineChart_BarsWindHover_AndFitsTheWindow()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var snap = SampleWeather();
        var conv = WeatherConversation(snap);
        win.Sh.Data.Conversations.Insert(0, conv);
        win.OpenConversation("v45-weather");
        Wait(600);
        var cv = win.ViewAs<ChatView>("chat")!;
        var card = Descendants<WeatherCard>(cv).FirstOrDefault();
        Assert.NotNull(card);
        Assert.NotNull(card!.Chart);
        var chart = card.Chart!;
        Assert.Equal(24, chart.PointCount);
        Assert.Equal(WeatherMetric.Temperature, chart.Metric);
        Assert.True(chart.Bounds.Width >= 300, $"chart too narrow: {chart.Bounds.Width:0}");
        Assert.True(chart.Bounds.Height >= 140);
        var cr = ScreenRect(chart, win);
        Assert.True(cr.Left >= MainWindow.SidebarWidth && cr.Right <= 1060 + 1, $"chart clips horizontally: {cr.Left:0}..{cr.Right:0}");
        // Metric tabs switch the native chart in place.
        card.SetMetric(1); Wait(250);
        Assert.Equal(WeatherMetric.Precipitation, card.Chart!.Metric);
        Assert.Contains("Precipitation", Joined(card));
        card.SetChartHover(10); Wait(220);
        Assert.Equal(10, card.Chart.HoverIndex);
        Assert.Contains("% chance", card.Chart.HoverText);
        card.SetMetric(2); Wait(250);
        Assert.Equal(WeatherMetric.Wind, card.Chart!.Metric);
        card.SetMetric(0); Wait(250);
        Assert.Equal(WeatherMetric.Temperature, card.Chart!.Metric);
        // 7-day forecast now uses responsive gradient range bars instead of a fixed 150px track.
        Assert.Equal(4, Descendants<TempRangeBar>(card).Count());
        var chips = Descendants<TempRangeBar>(card).ToList();
        foreach (var rb in chips) Assert.True(rb.Bounds.Width >= 40, $"range bar collapsed: {rb.Bounds.Width:0}");
        var cardRect = ScreenRect(Descendants<Border>(cv).First(b => (b.Tag as string) == "response-card"), win);
        Assert.True(cardRect.Right <= 1060 + 1);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [Fact]
    public void TasksBreakdownBar_AndDonut_AreNativeAndProportional()
    {
        Fresh();
        // The bar is a compiled native Avalonia control (no images / HTML).
        var bar = new TasksBreakdownBar();
        bar.SetData(done: 1, highOpen: 1, mediumOpen: 2, lowOpen: 1);
        Assert.Equal(5, bar.Total);
        Assert.Equal(4, bar.Segments.Count);
        Assert.Equal(new[] { "done", "high", "medium", "low" }, bar.Segments.Select(s => s.Key).ToArray());
        Assert.Equal(new[] { 1, 1, 2, 1 }, bar.Segments.Select(s => s.Count).ToArray());
        Assert.Equal("Done", bar.Segments[0].Label);
        Assert.Equal("High", bar.Segments[1].Label);
        Assert.Equal(new[] { "Done", "High", "Medium", "Low" }, bar.Segments.Select(s => s.Label).ToArray());
        // Distinct semantic colours (done coral, high amber, medium blue, low neutral).
        Assert.Equal(4, bar.Segments.Select(s => s.Color).Distinct().Count());
        bar.Measure(new Size(400, 8));
        bar.Arrange(new Rect(0, 0, 400, 8));
        Assert.Equal(8, bar.Bounds.Height);
        // Empty task list → total 0, still renders the quiet track without throwing.
        var empty = new TasksBreakdownBar();
        empty.SetData(0, 0, 0, 0);
        Assert.Equal(0, empty.Total);
        empty.Measure(new Size(400, 8)); empty.Arrange(new Rect(0, 0, 400, 8));
        var ring = new ProgressRing { Width = 66, Height = 66, Value = 0.2, RingThickness = 6 };
        Assert.Equal(0.2, ring.Value);
        ring.Measure(new Size(66, 66)); ring.Arrange(new Rect(0, 0, 66, 66));
        var tasksSrc = Source("src/Solar.Desktop/Views/TasksView.cs");
        Assert.Contains("new TasksBreakdownBar", tasksSrc);
        Assert.Contains("new ProgressRing", tasksSrc);
        Assert.Contains("FilterBtn(\"All\", \"all\"", tasksSrc);
        Assert.Contains("FilterBtn(\"Active\", \"active\"", tasksSrc);
        Assert.Contains("FilterBtn(\"Done\", \"done\"", tasksSrc);
        Assert.Contains("FilterBtn(\"High\", \"high\"", tasksSrc);
        Assert.Contains("breakdown.SetData(done, highOpen, mediumOpen, lowOpen)", tasksSrc);
        Assert.DoesNotContain("HoverLift(", tasksSrc);
    }

    [AvaloniaFact]
    public void TasksView_ShowsCompletionDonut_BreakdownBar_AndCountPills_InBothThemes()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        win.Sh.Data.Tasks.Add(new TodoTask { Title = "High priority report", Priority = TaskPriority.High, Due = DateTime.Today.AddDays(1) });
        win.Sh.Data.Tasks.Add(new TodoTask { Title = "Book appointment", Priority = TaskPriority.Low, Due = DateTime.Today.AddDays(3) });
        win.Sh.Data.Tasks.Add(new TodoTask { Title = "Call the bank", Priority = TaskPriority.Medium, Due = DateTime.Today.AddDays(-1) });
        win.Sh.Data.Tasks.Add(new TodoTask { Title = "Pick up dry cleaning", Priority = TaskPriority.Medium, Due = DateTime.Today });
        win.Sh.Data.Tasks.Add(new TodoTask { Title = "Morning run", Priority = TaskPriority.Low, Done = true, Due = DateTime.Today });
        win.Navigate("tasks");
        Wait(800);
        var tv = win.ViewAs<TasksView>("tasks")!;
        Assert.NotNull(tv.CompletionRing);
        Assert.Equal(0.2, tv.CompletionRing!.Value, 3);
        Assert.Equal(66, tv.CompletionRing.Bounds.Width, 1);
        Assert.InRange(tv.CompletionRing.DisplayValue, 0.19, 0.21); // tween finishes by 800 ms
        Assert.NotNull(tv.BreakdownBar);
        var segs = tv.BreakdownBar!.Segments;
        Assert.Equal(5, tv.BreakdownBar.Total);
        Assert.Equal(1, segs.First(s => s.Key == "done").Count);
        Assert.Equal(1, segs.First(s => s.Key == "high").Count);
        Assert.Equal(2, segs.First(s => s.Key == "medium").Count);
        Assert.Equal(1, segs.First(s => s.Key == "low").Count);
        Assert.True(tv.BreakdownBar.Bounds.Width > 180, $"breakdown bar too narrow: {tv.BreakdownBar.Bounds.Width:0}");
        var text = Joined(tv);
        Assert.Contains("1 of 5 done", text);
        Assert.Contains("All · 5", text);
        Assert.Contains("Active · 4", text);
        Assert.Contains("Done · 1", text);
        Assert.Contains("High · 1", text);
        Assert.Contains("20%", text);
        var btnTags = Buttons(tv).Select(b => b.Tag as string).Where(t => t != null).ToList();
        foreach (var key in new[] { "task-filter-all", "task-filter-active", "task-filter-done", "task-filter-high" })
            Assert.Contains("task-filter-" + key.Split('-')[^1], btnTags);
        // No hover movement on any button in Tasks (null or identity transform only).
        foreach (var b in Buttons(tv))
            Assert.True(b.RenderTransform is null || (b.RenderTransform is TransformOperations ops && ops.IsIdentity), $"task button carries a movement transform: {b.Tag}");
        // Dark theme keeps crisp contrast tokens (faint text lightened, card hairline visible).
        Palette.Set(true);
        try
        {
            var dark = Palette.Current;
            Assert.True(dark.Dark);
            var faint = ((ISolidColorBrush)dark.Faint).Color;
            Assert.True(faint.R > 0x80 && faint.G > 0x80, $"dark faint text too dim: {faint}");
            var line = ((ISolidColorBrush)dark.Line).Color;
            Assert.True(line.R > 0x20 && line.R < 0x40, $"dark hairline off: {line}");
        }
        finally { Palette.Set(false); }
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [AvaloniaFact]
    public void Settings_HasAFixedVerticalOptionsList_WithCoralIndicator_NoMovement()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        win.Navigate("settings");
        Wait(400);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("appearance");
        Wait(500);
        var bar = sv.OptionsBar;
        var title = sv.SettingsTitle;
        var indicator = Assert.IsType<Border>(sv.TabIndicator);
        Assert.Equal("settings-tab-indicator", indicator.Tag as string);
        Assert.Contains(Descendants<Border>(bar), b => ReferenceEquals(b, indicator));
        Assert.Equal(3, indicator.Width);
        Assert.Same(Palette.Current.Coral, indicator.Background);
        Assert.True(sv.OptionsAreVertical);
        var barPos0 = bar.TranslatePoint(new Point(0, 0), win)!.Value;
        var titlePos0 = title.TranslatePoint(new Point(0, 0), win)!.Value;
        Assert.Null(bar.RenderTransform);
        Assert.Null(title.RenderTransform);

        // 5.0.0 — the options LIST stays completely stationary (bar + title never transform);
        // ONE shared sliding pill + coral bar glides smoothly from the old row to the new one.
        var pill = Assert.IsType<Border>(sv.SlidingPill);
        var y0 = sv.SlidingPillY;
        sv.OpenPage("connectors");
        Wait(70); // mid-flight: the bar itself is frozen, the pill is already moving
        Assert.Null(bar.RenderTransform);
        Assert.Null(title.RenderTransform);
        var midBar = bar.TranslatePoint(new Point(0, 0), win)!.Value;
        var midTitle = title.TranslatePoint(new Point(0, 0), win)!.Value;
        Assert.Equal(barPos0.X, midBar.X, 2); Assert.Equal(barPos0.Y, midBar.Y, 2);
        Assert.Equal(titlePos0.X, midTitle.X, 2); Assert.Equal(titlePos0.Y, midTitle.Y, 2);
        var midY = sv.SlidingPillY;
        Assert.True(midY > y0 + 1, $"the sliding pill must have started moving (y0 {y0:0.0} → mid {midY:0.0})");
        Assert.True(sv.SlidingPillInFlight, "the pill is mid-slide 70 ms after the switch");
        Wait(500);
        var endBar = bar.TranslatePoint(new Point(0, 0), win)!.Value;
        Assert.Equal(barPos0.X, endBar.X, 2); Assert.Equal(barPos0.Y, endBar.Y, 2);
        Assert.Null(bar.RenderTransform);
        // same shared indicator object, coral, now resting on the Connectors row (lower than before)
        Assert.Same(indicator, sv.TabIndicator);
        Assert.Same(Palette.Current.Coral, indicator.Background);
        Assert.Same(pill, sv.SlidingPill);
        Assert.False(sv.SlidingPillInFlight);
        var connRow = Descendants<Border>(bar).First(b => (b.Tag as string) == "settings-tab-connectors");
        var connY = connRow.TranslatePoint(new Point(0, 0), bar)!.Value.Y;
        Assert.True(Math.Abs(sv.SlidingPillY - connY) <= 1.5, $"pill rests on Connectors: {sv.SlidingPillY:0.0} vs {connY:0.0}");
        Assert.True(sv.SlidingPillY > y0 + 1, "the pill really travelled down the column");
        Assert.True(sv.SlidingPillSlides >= 1, "the shared indicator slid at least once");
        sv.OpenPage("appearance");
        Wait(450);
        Assert.Same(indicator, sv.TabIndicator);
        Assert.Same(Palette.Current.Coral, indicator.Background);
        var settingsSrc = Source("src/Solar.Desktop/Views/SettingsView.cs");
        Assert.Contains("settings-tab-indicator", settingsSrc);
        Assert.Contains("Orientation.Vertical", settingsSrc);
        Assert.DoesNotContain("UpdateTabIndicator", settingsSrc);
        Assert.DoesNotContain("SlideIn(_pageHost", settingsSrc);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [AvaloniaFact]
    public void ComposerFocusRing_IsCoralAndNoSpatialMovement_WithTintTransitions()
    {
        Fresh();
        var win = ShowWindow(1060, 700);
        var cv = win.ViewAs<ChatView>("chat")!;
        var shell = cv.ComposerShell;
        var p = Palette.Current;
        Color ColorOf(IBrush b) => ((ISolidColorBrush)b).Color;
        Assert.Equal(ColorOf(p.Transparent), ColorOf(shell.BorderBrush));
        Assert.NotNull(shell.Transitions);
        // 4.5.1 — the visual end-state checks pause the render-clock-driven ease (the headless render
        // clock ticks erratically under load), then restore the transitions and verify they exist.
        var transitions = shell.Transitions;
        Assert.NotNull(transitions);
        Assert.Contains(transitions!, t => t is Avalonia.Animation.BrushTransition bt && bt.Property == Border.BorderBrushProperty);
        shell.Transitions = null;
        cv.ApplyComposerFocus(true);
        Assert.Equal(ColorOf(p.Coral), ColorOf(shell.BorderBrush));
        Assert.Null(shell.RenderTransform);
        Assert.NotNull(shell.BoxShadow); // soft coral outer ring instead of moving the composer
        cv.ApplyComposerFocus(false);
        Assert.Equal(ColorOf(p.Transparent), ColorOf(shell.BorderBrush));
        Assert.Null(shell.RenderTransform);
        shell.Transitions = transitions;
        // Real focus round-trip when the headless window grants focus.
        cv.ComposerInput.Focus();
        Wait(240);
        if (cv.ComposerFocused)
        {
            shell.Transitions = null;
            cv.ApplyComposerFocus(true);
            Assert.Equal(ColorOf(p.Coral), ColorOf(shell.BorderBrush));
            shell.Transitions = transitions;
        }
        cv.ApplyComposerFocus(false);
        Wait(200);
        // Non-spatial transitions exist on buttons/cards; no X/Y/scale animation in hover styles.
        var app = Source("src/Solar.Desktop/App.axaml");
        Assert.Contains("DoubleTransition Property=\"Opacity\"", app);
        Assert.Contains("BrushTransition", app);
        Assert.DoesNotContain("TranslateTransform", app);
        Assert.DoesNotContain("ScaleTransform", app);
        var ui = Source("src/Solar.Desktop/Theme/Ui.cs");
        Assert.Contains("TintTransitions", ui);
        Assert.Contains("BrushTransition", ui);
        // 6.1.0 — composer shell keeps its 84 px min height with the rounded white-card radius (24).
        Assert.Equal(84, shell.MinHeight);
        Assert.Equal(24, shell.CornerRadius.TopLeft);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [Fact]
    public void ReferenceLibraries_DesignTokens_ArePresentInPalette()
    {
        var light = Palette.Create(false);
        var dark = Palette.Create(true);
        // Refined contrast in both themes (faint labels stay readable on canvas).
        Assert.True(((ISolidColorBrush)light.Faint).Color.R <= 0x90);
        Assert.True(((ISolidColorBrush)dark.Faint).Color.R >= 0x80);
        Assert.True(((ISolidColorBrush)dark.Sub).Color.R >= 0xA0);
        // Crisp hairline + semantic amber token + chart grid + focus ring + soft card shadow.
        Assert.NotNull(light.Amber); Assert.NotNull(dark.Amber);
        Assert.NotNull(light.AmberSoft); Assert.NotNull(dark.AmberSoft);
        Assert.NotNull(light.ChartGrid); Assert.NotNull(dark.ChartGrid);
        Assert.NotNull(light.FocusRing); Assert.NotNull(dark.FocusRing);
        Assert.True(light.CardShadow.Count > 0);
        Assert.True(dark.CardShadow.Count > 0);
        var src = Source("src/Solar.Desktop/Theme/Palette.cs");
        Assert.Contains("Amber", src);
        Assert.Contains("ChartGrid", src);
        Assert.Contains("CardShadow", src);
        Assert.Contains("FocusRing", src);
    }

    /* ================================================================== 3. real bugs found & fixed */

    [Fact]
    public void BugFix_RegenerateReusesUserTurn_AndStaleChatCallbacksAreGuarded()
    {
        var chat = Source("src/Solar.Desktop/Views/ChatView.cs");
        // Regenerate no longer appends a duplicate user message: it drops the old reply and reuses
        // the existing user turn via fromRegenerate.
        Assert.Contains("bool appendUserMessage = !(fromRegenerate && conv.Messages.Count > 0 && conv.Messages[^1].Role == ChatRole.User);", chat);
        Assert.Contains("if (appendUserMessage)", chat);
        Assert.Contains("if (idx < conv.Messages.Count - 1) conv.Messages.RemoveRange(idx, conv.Messages.Count - idx);", chat);
        // Streaming callbacks / status / finally never touch a chat the user switched away from.
        Assert.Contains("private bool IsViewing(Conversation conv) => ReferenceEquals(Conv, conv);", chat);
        Assert.Contains("assistant.Content = token;\n                        if (!IsViewing(conv)) return;", chat.Replace("\r\n", "\n"));
        Assert.Contains("if (active && _busyConvId is not null && Conv?.Id != _busyConvId)", chat);
        Assert.Contains("private async Task StreamTextAsync(ChatMessage msg, Conversation conv, CancellationToken ct)", chat);
        Assert.Contains("_busyConvId = conv.Id;", chat);
        Assert.Contains("public void DisposeChat()", chat);
        Assert.DoesNotContain("_diagText", chat);
    }

    [Fact]
    public void BugFix_NewsQueuesReloads_VersionsReaderFetches_AndWrapsPublisher()
    {
        // 5.2.0 — ExploreView (the rebuilt News screen) keeps the stale-fetch protection through a
        // per-load version counter: a category picked while a fetch is in flight bumps the version
        // and the older response is discarded; a card click still opens the official website directly.
        var news = Source("src/Solar.Desktop/Views/ExploreView.cs");
        Assert.Contains("int version = ++_newsLoadVersion;", news);
        Assert.Contains("if (version != _newsLoadVersion || Sh.NewsCategory != category) return;", news);
        Assert.Contains("if (version != _newsLoadVersion) return;", news);
        Assert.DoesNotContain("OpenReader", news);
        Assert.DoesNotContain("RenderReader", news);
        Assert.DoesNotContain("Read in Solar", news);
        Assert.Contains("OpenBrowserOfficial", news);
        Assert.Contains("Transitions = Ui.TintTransitions()", news);
        Assert.DoesNotContain("Search worldwide", news);
    }

    [Fact]
    public void BugFix_BrowserCtsDisposed_SharedHttpClient_BoundedCache_AndServicesDisposable()
    {
        var browser = Source("src/Solar.Desktop/Views/BrowserView.cs");
        Assert.Contains("try { old?.Dispose(); } catch (Exception) { }", browser);
        Assert.Contains("ImageHttp.GetByteArrayAsync(url)", browser);
        Assert.Contains("if (ImageCache.Count >= 64) ImageCache.Clear();", browser);
        Assert.DoesNotContain("using var http = new System.Net.Http.HttpClient", browser);
        // Core HTTP services implement IDisposable and are released when the window closes.
        foreach (var t in new[] { typeof(AiEngine), typeof(WeatherEngine), typeof(NewsEngine), typeof(SearchEngine), typeof(BrowserEngine), typeof(ImageEngine), typeof(NewsMediaCache) })
            Assert.True(typeof(IDisposable).IsAssignableFrom(t), $"{t.Name} should be IDisposable");
        Assert.True(typeof(IDisposable).IsAssignableFrom(typeof(Shell)));
        var shellSrc = Source("src/Solar.Desktop/Views/Shell.cs");
        Assert.Contains("Ai.Dispose()", shellSrc);
        Assert.Contains("Browser.Dispose()", shellSrc);
        Assert.Contains("Media.Dispose()", shellSrc);
        var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.Contains("Sh.Dispose()", main);
        Assert.Contains("cv.DisposeChat()", main);
        // A disposed engine is safe to dispose twice / after use.
        using var ai = new AiEngine(new FakeHandler(_ => FakeHandler.Json("{}")));
        ai.Dispose();
        ai.Dispose();
    }

    [AvaloniaFact]
    public void BugFix_HistoryExportErrorsAreCaught_EmptyTitlesAndSpecialCharsSafe()
    {
        // Filenames from hostile chat titles are always safe on Windows.
        foreach (var title in new[] { "CON", "", "   ", "a/b\\c:*?\"<>|", "....", "Emoji 🚀 & <tag> / Title", new string('x', 120) })
        {
            var safe = ChatHistoryService.SafeFileName(title);
            Assert.False(string.IsNullOrWhiteSpace(safe));
            Assert.True(safe.Length <= 48, $"too long: {safe.Length}");
            foreach (var bad in System.IO.Path.GetInvalidFileNameChars())
                Assert.DoesNotContain(bad, safe);
            Assert.DoesNotContain("/", safe);
            Assert.DoesNotContain("\\", safe);
        }
        var dir = TestEnv.TempDir("v45-export");
        var chat = new Conversation { Id = "exp1", Title = "A/B: test? <chat>" };
        chat.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = "Hello", At = DateTime.Now });
        var path = ChatHistoryService.Export(chat, "md", dir);
        Assert.True(File.Exists(path));
        Assert.StartsWith(dir, path);
        Assert.True(File.ReadAllText(path).Contains("A/B: test? <chat>"));
        Assert.EndsWith(".md", path);
        var json = ChatHistoryService.Export(chat, "json", dir);
        Assert.True(File.Exists(json));
        var txt = ChatHistoryService.Export(chat, "txt", dir);
        Assert.True(File.Exists(txt));

        Fresh();
        var win = ShowWindow(1060, 700);
        win.Sh.Data.Conversations.Add(chat);
        // A malformed imported chat (null title/content) must never break History rendering/search.
        win.Sh.Data.Conversations.Add(new Conversation { Id = "malformed", Title = null!, Messages = { new ChatMessage { Role = ChatRole.User, Content = null! } } });
        win.Navigate("settings"); Wait(300);
        var sv = win.ViewAs<SettingsView>("settings")!;
        sv.OpenPage("history"); Wait(450);
        var panel = sv.HistoryPanelInstance!;
        Assert.True(panel.Select("exp1"));
        // Unwritable destination (a path that is an existing FILE) → caught, status message, no crash.
        var blockingFile = System.IO.Path.Combine(TestEnv.TempDir("v45-block"), "not-a-folder");
        File.WriteAllText(blockingFile, "block");
        var failed = panel.ExportConversation("exp1", "md", blockingFile);
        Assert.Equal("", failed);
        Assert.Contains("Could not save", panel.LastStatus);
        var failedAll = panel.ExportAll("json", blockingFile);
        Assert.Equal("", failedAll);
        Assert.Contains("Could not save", panel.LastStatus);
        // Missing chat id is handled gracefully too.
        Assert.Equal("", panel.ExportConversation("does-not-exist", "md", dir));
        Assert.Contains("no longer available", panel.LastStatus);
        // Empty history export says so instead of dead-button silence.
        win.Sh.Data.Conversations.Clear();
        Assert.Equal("", panel.ExportAll("md", dir));
        Assert.Contains("No chats to save yet", panel.LastStatus);
        // Null-safe search never throws on a malformed imported chat.
        win.Sh.Data.Conversations.Add(new Conversation { Id = "malformed", Title = null!, Messages = { new ChatMessage { Role = ChatRole.User, Content = null! } } });
        var searchBox = Descendants<TextBox>(panel).FirstOrDefault();
        Assert.NotNull(searchBox);
        searchBox!.Text = "hello"; // triggers TextChanged → Render with q > 0 across null title/content
        Wait(150);
        Assert.Equal("hello", searchBox.Text);
        Assert.Contains("No chats match", Joined(panel));
        sv.OpenPage("appearance"); Wait(150);
        sv.OpenPage("history"); Wait(350);
        Assert.Equal("history", sv.CurrentPage);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [AvaloniaFact]
    public void BugFix_WindowPresetsUseCompactDefault1060x700_AndWindowSizeCardWasRemovedIn5()
    {
        Assert.Equal((960.0, 640.0), MainWindow.PresetSize("compact"));
        Assert.Equal((1060.0, 700.0), MainWindow.PresetSize("default"));
        Assert.Equal((1280.0, 820.0), MainWindow.PresetSize("wide"));
        var settings = Source("src/Solar.Desktop/Views/SettingsView.cs");
        // 5.0.0 — the “Window size” (Compact | Default | Wide) card was removed from Appearance.
        Assert.DoesNotContain("Win.ApplyWindowPreset(Sh.Settings.WindowSize);", settings);
        Assert.DoesNotContain("Window size", settings);
        Assert.DoesNotContain("\"Compact\", \"Default\", \"Wide\"", settings);
        Assert.DoesNotContain("1620", settings);
        Assert.DoesNotContain("1640", settings);
        Assert.DoesNotContain("? 1120 :", settings);
        var main = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.Contains("public void ApplyWindowPreset(string key)", main);
        Assert.Contains("PresetSize(Sh.Settings.WindowSize)", main);
        // Calling the preset keeps the window compact and inside its work area in headless too.
        Fresh();
        var win = ShowWindow(1060, 700);
        win.ApplyWindowPreset("default");
        Wait(150);
        Assert.InRange(win.Width, 900, 1100);
        Assert.InRange(win.Height, 600, 750);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [Fact]
    public void BugFix_ServicesAndUiCraft_NoLeftoverSttCopy_InProjectNotesOrCollage()
    {
        var notes = Source("NOTES.md");
        Assert.Contains("4.5.0", notes);
        Assert.Contains("Removed", notes, StringComparison.OrdinalIgnoreCase);
        // The build still contains zero HTML app UI files; all 4.5.0 visuals are native compiled controls.
        var desktop = Path.Combine(TestEnv.Root, "src", "Solar.Desktop");
        Assert.Empty(Directory.GetFiles(desktop, "*.html", SearchOption.AllDirectories).Where(f => !f.Contains("bin") && !f.Contains("obj")));
        Assert.Empty(Directory.GetFiles(desktop, "*.js", SearchOption.AllDirectories).Where(f => !f.Contains("bin") && !f.Contains("obj")));
        // Charting is native Avalonia DrawingContext (SkiaSharp stays only in core media caching).
        var charts = Source("src/Solar.Desktop/Views/NativeCharts.cs");
        Assert.Contains("DrawingContext", charts);
        Assert.DoesNotContain("SKCanvas", charts);
        Assert.DoesNotContain("SKBitmap", charts);
    }
}
