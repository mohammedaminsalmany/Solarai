using System.Diagnostics;
using System.Reflection;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Shapes;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Markup.Xaml;
using Avalonia.Media;
using Avalonia.Platform.Storage;
using Avalonia.Threading;
using Solar.Core;
using Solar.Core.Installer;
using Solar.Setup;
using Path = System.IO.Path;
using Ellipse = Avalonia.Controls.Shapes.Ellipse;

namespace Solar.Setup.Views;

public enum SetupStep { Welcome, Options, Installing, Done }

/// <summary>
/// Solar's calm, minimal Windows setup wizard (4.1.0): Welcome → Options → Installing → Done.
/// Warm Solar copy only — no technical jargon. The Solar Motion Reel music autoplays in the
/// background with no card and no mute/stop control. Static Solar poses (no floating), a smooth
/// coral progress bar, and a real installer engine behind it (WScript.Shell Start Menu &amp;
/// Desktop shortcuts, verified and logged).
/// </summary>
public partial class SetupWindow : Window
{
    public SetupStep Step { get; private set; } = SetupStep.Welcome;
    public InstallOptions Options { get; set; } = new(InstallerCore.DefaultInstallDir());
    public InstallResult? Result { get; set; }

    /// <summary>Overridable for tests/screenshot harnesses (defaults to the embedded payload.zip).</summary>
    public Func<Stream>? PayloadProvider { get; set; }
    public InstallTarget? TargetOverride { get; set; }
    public bool AutoStartMusic { get; set; } = true;

    private readonly MusicPlayer _music = new();
    private readonly DispatcherTimer _shineTimer = new() { Interval = TimeSpan.FromMilliseconds(30) };
    private double _shinePhase;

    // options step controls
    private TextBox? _pathBox;
    private TextBlock? _pathError;
    private SetupSwitch? _cbDesktop, _cbStart, _cbLaunch;

    // installing step controls
    private Border? _progressFill;
    private Border? _progressShine;
    private Border? _progressTrack;
    private double _progressFraction;
    private double _displayFraction;

    // 5.4.0 — dedicated smooth progress animator: ~60 fps DispatcherTimer (16 ms), monotonic
    // display glide toward the real install-stage target, calm bounded max speed (no jumps).
    public const double ProgressTrackWidth = 500;
    public const int ProgressTickMs = 16;
    public const double ProgressHoldMs = 250;
    private readonly SmoothProgressAnimator _progress = new();
    private readonly DispatcherTimer _progressTimer = new() { Interval = TimeSpan.FromMilliseconds(ProgressTickMs) };
    private readonly System.Diagnostics.Stopwatch _progressClock = new();
    private TaskCompletionSource<bool> _progressDone = new(TaskCreationOptions.RunContinuationsAsynchronously);

    /// <summary>5.4.0 — the monotonic animator driving the installer bar (tests / harness).</summary>
    public SmoothProgressAnimator ProgressAnimator => _progress;
    /// <summary>5.4.0 — the real install-stage target (0..1).</summary>
    public double TargetProgress => _progress.Target;
    /// <summary>5.4.0 — the currently rendered fill (0..1); strictly non-decreasing during a run.</summary>
    public double DisplayProgress => _progress.Display;
    /// <summary>5.4.0 — the pixel width of the rendered fill inside the 500 px pill track.</summary>
    public double ProgressFillWidth => _progressFill?.Width ?? 0;

    public SetupWindow()
    {
        InitializeComponent();
        BuildHead();
        AddAmbient(); // 5.5.0 — subtle mesh + dot grain backdrop behind the whole wizard
        AddGlow();
        ShowStep(SetupStep.Welcome);
        Opened += (_, _) =>
        {
            if (AutoStartMusic)
            {
                try { _music.Start(); } catch (Exception) { }
            }
            _shineTimer.Tick += (_, _) => UpdateShine();
            _shineTimer.Start();
        };
        _progressTimer.Tick += (_, _) => OnProgressTick();
        Closed += (_, _) =>
        {
            _shineTimer.Stop();
            _progressTimer.Stop();
            _music.Dispose();
        };
        Head.PointerPressed += (_, e) =>
        {
            if (e.GetCurrentPoint(this).Properties.IsLeftButtonPressed && e.Source is not Button)
            {
                try { BeginMoveDrag(e); } catch (Exception) { }
            }
        };
    }

    private void BuildHead()
    {
        HeadLeft.Children.Clear();
        HeadLeft.Children.Add(SetupUi.Mark(30));
        HeadLeft.Children.Add(SetupUi.T("Solar", 17, SetupUi.Text, FontWeight.Bold, brand: true, wrap: false));
        HeadLeft.Children.Add(SetupUi.T("/", 15, SetupUi.Faint, wrap: false));
        HeadLeft.Children.Add(SetupUi.T("Setup", 13.5, SetupUi.Sub, wrap: false));

        // 4.1.0 — no music pill, no mute/stop control anywhere: the music simply plays in the background.
        HeadRight.Children.Clear();
        var close = SetupUi.Btn(null, Close, icon: "k-close_square_linear", bg: SetupUi.Transparent, fg: SetupUi.Sub, padX: 0, padY: 0, radius: 10, size: 13, iconSize: 18);
        close.Width = 36; close.Height = 32;
        close.Tag = "k-close_square_linear";
        HeadRight.Children.Add(close);
    }

    /// <summary>5.5.0 — the shared AmbientSurface (mesh gradient + deterministic dot grain) painted
    /// behind the setup content: IsHitTestVisible = false, Light theme, zero animation, zero noise.</summary>
    public Solar.Setup.Theme.AmbientSurface AmbientBackdrop { get; private set; } = null!;

    private void AddAmbient()
    {
        AmbientBackdrop = new Solar.Setup.Theme.AmbientSurface
        {
            Tag = "setup-ambient-surface", UsePaletteTheme = false, DarkMode = false, Intensity = 1.0,
            HorizontalAlignment = HorizontalAlignment.Stretch, VerticalAlignment = VerticalAlignment.Stretch,
        };
        Grid.SetRowSpan(AmbientBackdrop, 2);
        Frame.Children.Insert(0, AmbientBackdrop);
    }

    private void AddGlow()
    {
        GlowCanvas.Children.Clear();
        var glow = new Ellipse
        {
            Width = 460, Height = 460, Opacity = 0.5,
            Fill = new RadialGradientBrush
            {
                GradientStops =
                {
                    new GradientStop(Color.FromArgb(110, 255, 109, 77), 0),
                    new GradientStop(Color.FromArgb(36, 255, 109, 77), 0.55),
                    new GradientStop(Color.FromArgb(0, 255, 109, 77), 1),
                },
            },
        };
        Canvas.SetLeft(glow, 600);
        Canvas.SetTop(glow, -190);
        GlowCanvas.Children.Add(glow);
        var glow2 = new Ellipse
        {
            Width = 380, Height = 380, Opacity = 0.42,
            Fill = new RadialGradientBrush
            {
                GradientStops =
                {
                    new GradientStop(Color.FromArgb(64, 255, 150, 120), 0),
                    new GradientStop(Color.FromArgb(0, 255, 150, 120), 1),
                },
            },
        };
        Canvas.SetLeft(glow2, 40);
        Canvas.SetTop(glow2, 360);
        GlowCanvas.Children.Add(glow2);
    }

    /* ------------------------------------------------------------------ steps */

    public void ShowStep(SetupStep step)
    {
        if (step != SetupStep.Installing) _progressTimer.Stop();
        Step = step;
        switch (step)
        {
            case SetupStep.Welcome: BuildWelcome(); break;
            case SetupStep.Options: BuildOptions(); break;
            case SetupStep.Installing: BuildInstalling(); break;
            case SetupStep.Done: BuildDone(); break;
        }
        if (BodyHost.Children.Count > 0 && BodyHost.Children[0] is Control root && AutoStartMusic) SetupAnim.FadeRise(root, 16, 300);
    }

    private void UpdateShine()
    {
        if (_progressFill is null || _progressShine is null || _progressTrack is null) return;
        _shinePhase += 0.04;
        double trackW = _progressTrack.Bounds.Width;
        double fillW = _progressFill.Width;
        if (trackW <= 0 || fillW <= 0) return;
        double phase = (Math.Sin(_shinePhase) + 1) / 2;
        _progressShine.Opacity = 0.25 + 0.35 * phase;
    }

    /* ------------------------------------------------------------------ 1. Welcome */

    private void BuildWelcome()
    {
        var grid = new Grid { ColumnDefinitions = new ColumnDefinitions("440,*"), Margin = new Thickness(44, 8, 52, 40) };

        // left: Solar character with a soft coral glow
        var poseHost = new Grid { Width = 420, Height = 470, VerticalAlignment = VerticalAlignment.Center, HorizontalAlignment = HorizontalAlignment.Center };
        poseHost.Children.Add(new Ellipse
        {
            Width = 340, Height = 340, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center,
            Fill = new RadialGradientBrush
            {
                GradientStops =
                {
                    new GradientStop(Color.FromArgb(110, 255, 109, 77), 0),
                    new GradientStop(Color.FromArgb(34, 255, 109, 77), 0.6),
                    new GradientStop(Color.FromArgb(0, 255, 109, 77), 1),
                },
            },
        });
        poseHost.Children.Add(SetupUi.Pose("solar_pose_wave", 370, 340));
        Grid.SetColumn(poseHost, 0); grid.Children.Add(poseHost);

        var content = new StackPanel { Orientation = Orientation.Vertical, Spacing = 16, VerticalAlignment = VerticalAlignment.Center };
        content.Children.Add(SetupUi.T("Welcome to Solar", 42, SetupUi.Text, FontWeight.Bold, brand: true, wrap: false));
        content.Children.Add(SetupUi.T("Your calm AI assistant for Windows.", 16, SetupUi.Sub, lineHeight: 23));
        content.Children.Add(new Border { Height = 6 });
        var start = SetupUi.Btn("Get started", () => ShowStep(SetupStep.Options), primary: true, icon: "i-arrowUp", padX: 24, padY: 13, radius: 24, size: 14.5, iconSize: 18);
        start.HorizontalAlignment = HorizontalAlignment.Left;
        content.Children.Add(start);
        Grid.SetColumn(content, 1); grid.Children.Add(content);

        BodyHost.Children.Clear();
        BodyHost.Children.Add(grid);
    }

    /* ------------------------------------------------------------------ 2. Options */

    private void BuildOptions()
    {
        var col = SetupUi.Col(14);
        col.Children.Add(SetupUi.T("Choose where to install Solar", 36, SetupUi.Text, FontWeight.Bold, brand: true, wrap: false));

        // install location card
        _pathBox = new TextBox
        {
            Text = Options.InstallDir, FontSize = 13.5, FontFamily = SetupUi.BodyFont, Foreground = SetupUi.Text, Background = SetupUi.Transparent,
            BorderThickness = new Thickness(0), Padding = new Thickness(2, 7), CaretBrush = SetupUi.Text, VerticalContentAlignment = VerticalAlignment.Center,
        };
        _pathBox.Classes.Add("solar");
        _pathBox.TextChanged += (_, _) => { if (_pathError is not null) _pathError.Text = ""; };
        var browse = SetupUi.Btn("Browse", () => _ = BrowseAsync(), icon: "i-folder", bg: SetupUi.Fill, fg: SetupUi.Text, padX: 12, padY: 8, radius: 16, size: 12.5);
        var pathShell = new Border { Background = SetupUi.Fill, CornerRadius = new CornerRadius(16), Padding = new Thickness(10, 6), Margin = new Thickness(0, 6, 0, 0) };
        var pathGrid = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto") };
        pathGrid.Children.Add(SetupUi.Icon("i-folder", 17, SetupUi.Sub));
        _pathBox.Margin = new Thickness(8, 0, 8, 0);
        Grid.SetColumn(_pathBox, 1); pathGrid.Children.Add(_pathBox);
        Grid.SetColumn(browse, 2); pathGrid.Children.Add(browse);
        pathShell.Child = pathGrid;
        _pathError = SetupUi.T("", 11.5, SetupUi.CoralText, wrap: true);
        col.Children.Add(SetupUi.Col(2, pathShell, _pathError));

        // switches — simple labels only
        _cbDesktop = new SetupSwitch(Options.DesktopShortcut, v => Options = Options with { DesktopShortcut = v });
        _cbStart = new SetupSwitch(Options.StartMenuShortcut, v => Options = Options with { StartMenuShortcut = v });
        _cbLaunch = new SetupSwitch(Options.LaunchAfter, v => Options = Options with { LaunchAfter = v });
        col.Children.Add(OptionRow("i-widget", "Desktop shortcut", _cbDesktop));
        col.Children.Add(OptionRow("i-tabChat", "Start Menu icon", _cbStart));
        col.Children.Add(OptionRow("i-play", "Launch Solar when done", _cbLaunch));

        var nav = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), Margin = new Thickness(0, 10, 0, 0) };
        var btns = SetupUi.Row(8);
        var back = SetupUi.Btn("Back", () => ShowStep(SetupStep.Welcome), bg: SetupUi.Fill, fg: SetupUi.Text, padX: 18, padY: 12, radius: 22, size: 13.5);
        var install = SetupUi.Btn("Install Solar", () => _ = StartInstallAsync(), primary: true, icon: "i-download", padX: 24, padY: 12, radius: 22, size: 14, iconSize: 17);
        btns.Children.Add(back); btns.Children.Add(install);
        Grid.SetColumn(btns, 1); nav.Children.Add(btns);
        col.Children.Add(nav);

        var body = new Border { Child = col, Margin = new Thickness(56, 10, 56, 30) };
        BodyHost.Children.Clear();
        BodyHost.Children.Add(body);
    }

    private Control OptionRow(string icon, string title, Control sw)
    {
        var row = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto") };
        var ic = new Border { Width = 36, Height = 36, CornerRadius = new CornerRadius(12), Background = SetupUi.CoralSoft, Child = SetupUi.Icon(icon, 18, SetupUi.CoralText), VerticalAlignment = VerticalAlignment.Center };
        row.Children.Add(ic);
        var label = SetupUi.T(title, 14, SetupUi.Text, FontWeight.SemiBold, wrap: false);
        label.Margin = new Thickness(12, 0, 12, 0);
        label.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(label, 1); row.Children.Add(label);
        sw.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(sw, 2); row.Children.Add(sw);
        return new Border { Background = SetupUi.Surface, CornerRadius = new CornerRadius(18), BorderBrush = SetupUi.Line, BorderThickness = new Thickness(1), Padding = new Thickness(14, 11), Child = row };
    }

    private async Task BrowseAsync()
    {
        try
        {
            var top = TopLevel.GetTopLevel(this);
            if (top?.StorageProvider is null) return;
            var folders = await top.StorageProvider.OpenFolderPickerAsync(new FolderPickerOpenOptions { Title = "Choose where Solar is installed", AllowMultiple = false });
            if (folders.Count == 0) return;
            var picked = folders[0].TryGetLocalPath();
            if (string.IsNullOrEmpty(picked)) return;
            var leaf = Path.GetFileName(picked.TrimEnd('\\', '/'));
            var target = leaf.Equals("Solar", StringComparison.OrdinalIgnoreCase) ? picked : Path.Combine(picked, "Solar");
            if (_pathBox is not null) _pathBox.Text = target;
        }
        catch (Exception) { }
    }

    /* ------------------------------------------------------------------ 3. Installing */

    private void BuildInstalling()
    {
        var col = SetupUi.Col(14);
        col.HorizontalAlignment = HorizontalAlignment.Center;
        col.VerticalAlignment = VerticalAlignment.Center;
        col.Width = 560;

        var poseHost = new Grid { Height = 170, Width = 280, HorizontalAlignment = HorizontalAlignment.Center };
        poseHost.Children.Add(new Ellipse { Width = 190, Height = 190, Fill = new SolidColorBrush(Color.FromArgb(40, 255, 109, 77)), HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center });
        poseHost.Children.Add(SetupUi.Pose("solar_pose_walk", 170, 160));
        col.Children.Add(poseHost);
        var title = SetupUi.T("Installing Solar...", 32, SetupUi.Text, FontWeight.Bold, brand: true, wrap: false);
        title.HorizontalAlignment = HorizontalAlignment.Center;
        col.Children.Add(title);

        // smooth coral animated progress bar
        _progressTrack = new Border { Height = 12, Background = SetupUi.Fill, CornerRadius = new CornerRadius(6), Width = 500, ClipToBounds = true };
        _progressFill = new Border
        {
            Height = 12, CornerRadius = new CornerRadius(6), HorizontalAlignment = HorizontalAlignment.Left, Width = 0,
            Background = new LinearGradientBrush
            {
                StartPoint = new RelativePoint(0, 0.5, RelativeUnit.Relative), EndPoint = new RelativePoint(1, 0.5, RelativeUnit.Relative),
                GradientStops = { new GradientStop(Color.Parse("#FF8A70"), 0), new GradientStop(Color.Parse("#FF5A38"), 1) },
            },
        };
        _progressShine = new Border
        {
            Width = 90, Height = 12, CornerRadius = new CornerRadius(6), HorizontalAlignment = HorizontalAlignment.Right, Opacity = 0.4,
            Background = new LinearGradientBrush
            {
                StartPoint = new RelativePoint(0, 0.5, RelativeUnit.Relative), EndPoint = new RelativePoint(1, 0.5, RelativeUnit.Relative),
                GradientStops = { new GradientStop(Color.FromArgb(0, 255, 255, 255), 0), new GradientStop(Color.FromArgb(150, 255, 255, 255), 0.5), new GradientStop(Color.FromArgb(0, 255, 255, 255), 1) },
            },
        };
        _progressFill.Child = new Grid { Children = { _progressShine } };
        var bar = new Grid { Width = ProgressTrackWidth, Height = 12, Children = { _progressTrack, _progressFill }, HorizontalAlignment = HorizontalAlignment.Center, Margin = new Thickness(0, 6, 0, 0) };
        _displayFraction = 0;
        col.Children.Add(bar);

        BodyHost.Children.Clear();
        BodyHost.Children.Add(col);

        // 5.4.0 — fresh monotonic animator for this install run, driven at ~60 fps (16 ms).
        _progress.Reset();
        _progressDone = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
        _displayFraction = 0;
        ApplyDisplayProgress(0);
        _progressClock.Restart();
        _progressTimer.Start();
    }

    /// <summary>Real install stage progress → only moves the animator's target (monotonic).</summary>
    private void ApplyProgress(InstallProgress p)
    {
        _progressFraction = Math.Clamp(p.Fraction, 0, 1);
        _progress.SetTarget(_progressFraction);
    }

    private void OnProgressTick()
    {
        double dt = _progressClock.Elapsed.TotalSeconds;
        _progressClock.Restart();
        AdvanceProgress(dt);
    }

    /// <summary>
    /// 5.4.0 — advances the smooth progress bar by <paramref name="dtSeconds"/> of wall time
    /// (the 16 ms timer calls this with the measured frame delta; tests call it deterministically).
    /// The fill width is set directly from the monotonic display value — no transitions or
    /// competing animations, so every frame is silky smooth.
    /// </summary>
    public double AdvanceProgress(double dtSeconds)
    {
        _progress.Advance(dtSeconds);
        ApplyDisplayProgress(_progress.Display);
        if (_progress.IsComplete && !_progressDone.Task.IsCompleted)
        {
            _progressDone.TrySetResult(true);
            _progressTimer.Stop();
        }
        return _progress.Display;
    }

    private void ApplyDisplayProgress(double display)
    {
        _displayFraction = Math.Clamp(display, 0, 1);
        if (_progressFill is not null) _progressFill.Width = ProgressTrackWidth * _displayFraction;
    }

    /// <summary>Renders a deterministic mid-install state (used by the screenshot harness and tests).</summary>
    public void ShowInstallingPreview(double fraction, string? status = null, IEnumerable<string>? log = null)
    {
        ShowStep(SetupStep.Installing);
        _progressTimer.Stop();
        _progressFraction = fraction;
        _progress.SnapTo(fraction);
        ApplyDisplayProgress(_progress.Display);
    }

    private Stream OpenPayload()
    {
        if (PayloadProvider is not null) return PayloadProvider();
        var s = Assembly.GetExecutingAssembly().GetManifestResourceStream("Solar.Setup.payload.zip");
        if (s is null) throw new InstallerException("no-payload", "This build of the setup does not include the Solar payload.");
        return s;
    }

    public async Task StartInstallAsync()
    {
        if (Step != SetupStep.Options) return;
        var path = (_pathBox?.Text ?? Options.InstallDir).Trim().Trim('"');
        var (ok, err) = InstallerCore.ValidateInstallDir(path);
        if (!ok)
        {
            if (_pathError is not null) _pathError.Text = err ?? "Choose a valid folder.";
            return;
        }
        Options = Options with { InstallDir = path };
        ShowStep(SetupStep.Installing);
        var target = TargetOverride ?? new InstallTarget();
        try
        {
            var result = await Task.Run(() =>
            {
                using var payload = OpenPayload();
                return InstallerCore.Install(payload, Options, p => Dispatcher.UIThread.Post(() => ApplyProgress(p)), target, copyUninstaller: true, writeRegistry: true, createShortcuts: true);
            });
            Result = result;
            // write the shortcut log for diagnostics (never shown in the clean wizard UI)
            try
            {
                var logDir = Path.Combine(Path.GetTempPath(), "Solar");
                Directory.CreateDirectory(logDir);
                File.WriteAllLines(Path.Combine(logDir, "install-log.txt"), result.Log ?? new List<string>());
            }
            catch (Exception) { }
            // 5.4.0 — the work is done: complete the target, then let the smooth animator glide
            // calmly up to 100 % (never a jump), hold briefly at full, and only then show Done.
            _progress.SetTarget(1.0);
            if (!_progress.IsComplete)
            {
                if (!_progressTimer.IsEnabled) { _progressClock.Restart(); _progressTimer.Start(); }
                try { await _progressDone.Task; } catch (Exception) { }
            }
            await Task.Delay((int)ProgressHoldMs);
            ShowStep(SetupStep.Done);
        }
        catch (Exception ex)
        {
            _progressTimer.Stop();
            if (BodyHost.Children.Count > 0 && BodyHost.Children[0] is Control)
            {
                var col = SetupUi.Col(12);
                col.HorizontalAlignment = HorizontalAlignment.Center;
                col.VerticalAlignment = VerticalAlignment.Center;
                var msg = SetupUi.T("Solar could not finish installing", 24, SetupUi.Text, FontWeight.Bold, brand: true, wrap: false);
                msg.HorizontalAlignment = HorizontalAlignment.Center;
                col.Children.Add(msg);
                var detail = SetupUi.T(ex.Message, 13, SetupUi.CoralText, wrap: true);
                detail.MaxWidth = 480;
                col.Children.Add(detail);
                var back = SetupUi.Btn("Back to options", () => ShowStep(SetupStep.Options), bg: SetupUi.Fill, fg: SetupUi.Text, padX: 16, padY: 10, radius: 18, size: 13);
                back.HorizontalAlignment = HorizontalAlignment.Center;
                col.Children.Add(back);
                BodyHost.Children.Clear();
                BodyHost.Children.Add(col);
            }
        }
    }

    /* ------------------------------------------------------------------ 4. Done */

    private void BuildDone()
    {
        var col = SetupUi.Col(12);
        col.HorizontalAlignment = HorizontalAlignment.Center;
        col.VerticalAlignment = VerticalAlignment.Center;
        col.Width = 620;

        var poseHost = new Grid { Height = 190, Width = 300, HorizontalAlignment = HorizontalAlignment.Center };
        poseHost.Children.Add(new Ellipse
        {
            Width = 200, Height = 200, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center,
            Fill = new RadialGradientBrush
            {
                GradientStops = { new GradientStop(Color.FromArgb(110, 255, 109, 77), 0), new GradientStop(Color.FromArgb(0, 255, 109, 77), 1) },
            },
        });
        poseHost.Children.Add(SetupUi.Pose("solar_pose_jump", 200, 175));
        col.Children.Add(poseHost);
        var title = SetupUi.T("Solar is ready", 42, SetupUi.Text, FontWeight.Bold, brand: true, wrap: false);
        title.HorizontalAlignment = HorizontalAlignment.Center;
        col.Children.Add(title);
        var sub = SetupUi.T("Welcome aboard. Open Solar from your Start Menu whenever you need a hand.", 14, SetupUi.Sub, lineHeight: 21);
        sub.HorizontalAlignment = HorizontalAlignment.Center;
        sub.TextAlignment = TextAlignment.Center;
        sub.MaxWidth = 480;
        col.Children.Add(sub);

        var btnRow = SetupUi.Row(10);
        btnRow.HorizontalAlignment = HorizontalAlignment.Center;
        btnRow.Margin = new Thickness(0, 10, 0, 0);
        var launch = SetupUi.Btn("Launch Solar", LaunchSolar, primary: true, icon: "i-play", padX: 24, padY: 12, radius: 22, size: 14, iconSize: 17);
        var done = SetupUi.Btn("Done", Close, bg: SetupUi.Fill, fg: SetupUi.Text, padX: 22, padY: 12, radius: 22, size: 13.5);
        btnRow.Children.Add(launch); btnRow.Children.Add(done);
        col.Children.Add(btnRow);

        BodyHost.Children.Clear();
        BodyHost.Children.Add(col);
    }

    private void LaunchSolar()
    {
        var exe = Result?.ExePath ?? Path.Combine(Options.InstallDir, AppInfo.ExeName);
        try
        {
            if (OperatingSystem.IsWindows() && File.Exists(exe))
            {
                Process.Start(new ProcessStartInfo(exe) { UseShellExecute = true, WorkingDirectory = Path.GetDirectoryName(exe) });
                Close();
                return;
            }
            if (File.Exists(exe))
            {
                Process.Start(new ProcessStartInfo(exe) { UseShellExecute = true, WorkingDirectory = Path.GetDirectoryName(exe) ?? "" });
                Close();
                return;
            }
        }
        catch (Exception) { }
        var msg = SetupUi.T("Solar could not be started from here — open it from the Start Menu.", 12, SetupUi.CoralText, wrap: false);
        msg.HorizontalAlignment = HorizontalAlignment.Center;
        BodyHost.Children.Add(msg);
    }

    protected override void OnKeyDown(KeyEventArgs e)
    {
        if (e.Key == Key.Escape && Step != SetupStep.Installing)
        {
            if (Step == SetupStep.Options) ShowStep(SetupStep.Welcome);
            else Close();
            e.Handled = true;
        }
        base.OnKeyDown(e);
    }
}
