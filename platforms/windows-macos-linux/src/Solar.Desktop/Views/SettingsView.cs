using System.Globalization;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Platform.Storage;
using Avalonia.Threading;
using Solar.Core;
using Solar.Core.Services;
using Solar.Desktop.Services;
using Solar.Desktop.Theme;

namespace Solar.Desktop.Views;

/// <summary>Settings 4.8.0 — the options are a clean, FIXED VERTICAL list on the left (Appearance ·
/// Voice &amp; Audio · Chat History · Memory · Connectors · Privacy &amp; Security · Data &amp; Backup ·
/// About Solar). The list itself is stationary; the active soft pillow + coral bar is ONE shared
/// sliding indicator that glides smoothly between rows (motion-primitives.com AnimatedBackground),
/// and the page on the right fades in. Chat History lets Mohammed view, edit, delete and save
/// (Markdown/JSON/TXT) his saved conversations.</summary>
public sealed class SettingsView : WorkspaceView
{
    public override string Key => "settings";
    public override string Title => "Settings";

    public static readonly (string Key, string Label, string Icon)[] Pages =
    {
        ("appearance", "Appearance", "i-sun"),
        ("agent", "Agent", "i-bolt"),
        ("device", "Device", "i-devices"),
        ("browser", "Browser", "i-globe"),
        ("voice", "Voice & Audio", "i-sound"),
        ("history", "Chat History", "i-history"),
        ("memory", "Memory", "i-shield"),
        ("connectors", "Connectors", "i-plug"),
        ("privacy", "Privacy & Security", "i-lock"),
        ("data", "Data & Backup", "i-data"),
        ("about", "About Solar", "i-info"),
    };

    private readonly StackPanel _tabsRow = new() { Orientation = Orientation.Vertical, Spacing = 4 };
    private readonly Dictionary<string, (Border Host, TextBlock Label, List<Avalonia.Controls.Shapes.Path> Strokes)> _tabs = new();
    private SlidingPillLayer _slideLayer = null!;
    private Grid _optionsHost = null!;
    private bool _slidePlaced;
    private readonly Border _optionsBar;
    private readonly Border _titleHost;
    private readonly Border _pageHost = new();
    private readonly Dictionary<string, ScrollViewer> _built = new();
    private ScrollViewer? _pageScroll;
    private string _current = "appearance";

    // ---- 5.0.0 — Agent & Device page live parts ----
    private StackPanel? _agentLogList;
    private TextBlock? _agentLogCount;
    private StackPanel? _deviceStatList;
    private DeviceSnapshot? _lastDeviceSnapshot;
    private bool _deviceStatTimerPending;

    // ---- 5.3.0 — Browser page live parts + unified header fog ----
    private Border? _headerFog;
    private readonly HashSet<ScrollViewer> _fogAttached = new();
    private StackPanel? _browserLogList;
    private TextBlock? _browserLogCount;
    private TextBlock? _browserDomainFeedback;
    private TextBlock? _browserClearFeedback;
    private WrapPanel? _browserAllowList;
    private WrapPanel? _browserBlockList;
    private TextBox? _browserAllowInput;
    private TextBox? _browserBlockInput;

    /// <summary>5.3.0 — the live Browser Control Activity rows (Settings → Browser).</summary>
    public StackPanel? BrowserLogList => _browserLogList;
    /// <summary>5.3.0 — the unified header fog under the Settings header.</summary>
    public Control? HeaderFogControl => _headerFog;
    /// <summary>5.3.0 — the ScrollViewer of the currently open Settings page.</summary>
    public ScrollViewer? CurrentPageScroll => _pageScroll;

    /// <summary>5.0.0 — the live Agent Activity Log rows (Settings → Agent).</summary>
    public StackPanel? AgentLogList => _agentLogList;
    /// <summary>5.0.0 — the live Device Diagnostics stats panel (Settings → Device).</summary>
    public StackPanel? DeviceStatsPanel => _deviceStatList;
    /// <summary>5.0.0 — the last real device snapshot rendered by Settings → Device.</summary>
    public DeviceSnapshot? LastDeviceSnapshot => _lastDeviceSnapshot;

    /// <summary>4.7.0 — the fixed vertical options list (left column).</summary>
    public const double OptionsColumnWidth = 208;
    public bool OptionsAreVertical => _tabsRow.Orientation == Orientation.Vertical;
    public Orientation OptionsListOrientation => _tabsRow.Orientation;

    public string CurrentPage => _current;
    public bool PageHasConnectorsAndMemory => _current is "connectors" or "memory";
    public HistoryPanel? HistoryPanelInstance { get; private set; }

    /// <summary>The fixed horizontal options bar, sitting directly below the "Settings" title.</summary>
    public Control OptionsBar => _optionsBar;
    /// <summary>The "Settings" title block (title + subtitle).</summary>
    public Control SettingsTitle => _titleHost;
    /// <summary>The only animated part when switching tabs: the page content below the bar.</summary>
    public Control PageHost => _pageHost;
    public int VisibleTabCount => _tabsRow.Children.Count;

    public SettingsView(MainWindow win) : base(win)
    {
        var p = Palette.Current;
        _titleHost = new Border
        {
            Margin = new Thickness(20, 12, 20, 8),
            Tag = "settings-title",
            Child = Ui.Col(3,
                Ui.T("Settings", 24, p.Text, FontWeight.Bold, brand: true, wrap: false),
                Ui.T("Appearance, agent, device, browser, voice, chat history, memory, connectors, privacy, data and about.", 13, p.Sub, wrap: false)),
        };

        // 4.7.0 — Settings navigation is a clean, FIXED VERTICAL list on the left (no horizontal
        // tabs). It is built once, outside the page host, and never moves, slides or rebuilds:
        // switching categories only recolours the active row (soft pill + subtle coral indicator)
        // and fades the page on the right — zero shifting or jumping.
        _optionsBar = new Border
        {
            Padding = new Thickness(20, 0, 8, 8), Tag = "settings-options-bar",
            Width = OptionsColumnWidth, VerticalAlignment = VerticalAlignment.Top,
        };
        BuildOptionsBar();

        _pageHost = new Border { Margin = new Thickness(0, 0, 20, 0), Tag = "settings-page-host" };
        var body = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*") };
        Grid.SetColumn(_optionsBar, 0); body.Children.Add(_optionsBar);
        Grid.SetColumn(_pageHost, 1); body.Children.Add(_pageHost);
        // 5.3.0 — unified header fog directly under the Settings header, over the scrolling tab body
        _headerFog = Ui.HeaderFog(p.BgC, "header-fog-settings", 28);
        _headerFog.Margin = new Thickness(0, 0, 20, 0);
        Grid.SetColumn(_headerFog, 1);
        body.Children.Add(_headerFog);
        var root = new Grid { RowDefinitions = new RowDefinitions("Auto,*") };
        Grid.SetRow(_titleHost, 0); root.Children.Add(_titleHost);
        Grid.SetRow(body, 1); root.Children.Add(body);
        Content = root;
        OpenPage("appearance");
    }

    /// <summary>Builds the eight vertical option rows once (fixed left column). Their size and
    /// position never change on category switch. 4.8.0 — ONE shared sliding pill + coral bar glides
    /// behind the active row (motion-primitives.com AnimatedBackground).</summary>
    private void BuildOptionsBar()
    {
        _tabsRow.Children.Clear();
        _tabs.Clear();
        var p = Palette.Current;
        _slideLayer = new SlidingPillLayer(p.CoralSoft, 14, barBg: p.Coral, barWidth: 3, barHeight: 18, barInset: 10);
        _slideLayer.Pill.Tag = "settings-sliding-pill";
        _slideLayer.Bar!.Tag = "settings-tab-indicator";
        _optionsHost = new Grid { Tag = "settings-options-host" };
        _optionsHost.Children.Add(_slideLayer);
        _optionsHost.Children.Add(_tabsRow);
        _optionsBar.Child = _optionsHost;
        _tabsRow.SizeChanged += (_, _) => PlaceSlidingIndicator(false);
        foreach (var page in Pages)
        {
            var icon = Ui.Icon(page.Icon, 16, p.Sub);
            var strokes = new List<Avalonia.Controls.Shapes.Path>();
            if (icon is Viewbox { Child: Canvas canvas })
                foreach (var path in canvas.Children.OfType<Avalonia.Controls.Shapes.Path>()) strokes.Add(path);
            // 4.8.0 — transparent spacer keeps the icon/text indent where the 3 px bar rode in 4.7.0;
            // the bar itself now lives in the shared sliding indicator layer.
            var spacer = new Border { Width = 3, Height = 18, Background = p.Transparent, VerticalAlignment = VerticalAlignment.Center, Tag = "settings-row-spacer" };
            var label = Ui.T(page.Label, 13, p.Sub, FontWeight.Medium, wrap: false);
            var row = Ui.Row(10, spacer, icon, label);
            row.VerticalAlignment = VerticalAlignment.Center;
            var tab = new Border
            {
                Background = p.Transparent, CornerRadius = new CornerRadius(14), Padding = new Thickness(10, 9), Child = row,
                BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Tag = "settings-tab-" + page.Key,
                Cursor = new Cursor(StandardCursorType.Hand), VerticalAlignment = VerticalAlignment.Center,
                HorizontalAlignment = HorizontalAlignment.Stretch, Transitions = Ui.TintTransitions(),
            };
            ToolTip.SetTip(tab, page.Label);
            var key = page.Key;
            tab.PointerEntered += (_, _) => { if (_current != key) tab.Background = p.Fill; };
            tab.PointerExited += (_, _) => { if (_current != key) tab.Background = p.Transparent; };
            tab.PointerPressed += (_, e) => { if (e.GetCurrentPoint(tab).Properties.IsLeftButtonPressed) OpenPage(key); };
            _tabs[key] = (tab, label, strokes);
            _tabsRow.Children.Add(tab);
        }
        UpdateOptionsBar();
    }

    /// <summary>Recolours the vertical option rows in place — layout, size and position never change.
    /// 4.8.0 — the active soft pill + coral bar is the shared sliding indicator still gliding in.</summary>
    private void UpdateOptionsBar()
    {
        var p = Palette.Current;
        foreach (var page in Pages)
        {
            if (!_tabs.TryGetValue(page.Key, out var t)) continue;
            bool active = _current == page.Key;
            // 4.8.0 — the row itself stays transparent; the sliding pill layer paints the highlight.
            t.Host.Background = p.Transparent;
            t.Host.BorderThickness = new Thickness(0);
            t.Label.Foreground = active ? p.CoralText : p.Sub;
            t.Label.FontWeight = active ? FontWeight.SemiBold : FontWeight.Medium;
            foreach (var stroke in t.Strokes) stroke.Stroke = active ? p.CoralText : p.Sub;
        }
        if (_slideLayer is not null)
        {
            _slideLayer.Pill.Background = p.CoralSoft;
            if (_slideLayer.Bar is not null) _slideLayer.Bar.Background = p.Coral;
        }
    }

    /// <summary>4.8.0 — glides the shared sliding pill + coral bar to the active row's exact
    /// rectangle (eased ~240 ms). The 208 px column itself never moves or transforms.</summary>
    private void PlaceSlidingIndicator(bool animate)
    {
        if (_slideLayer is null || !_tabs.TryGetValue(_current, out var t)) return;
        if (t.Host.Bounds.Width <= 0 || t.Host.Bounds.Height <= 0) return;
        var pt = t.Host.TranslatePoint(new Point(0, 0), _slideLayer);
        if (pt is null) return;
        bool doAnimate = animate && _slidePlaced;
        _slideLayer.Place(pt.Value.X, pt.Value.Y, t.Host.Bounds.Width, t.Host.Bounds.Height, doAnimate, 240);
        _slidePlaced = true;
    }

    /// <summary>The shared coral indicator bar of the active vertical options row (4.8.0: one sliding bar).</summary>
    public Control TabIndicator => _slideLayer?.Bar ?? new Border();
    /// <summary>4.8.0 — the soft coral sliding pill behind the active row.</summary>
    public Control? SlidingPill => _slideLayer?.Pill;
    public bool SlidingPillInFlight => _slideLayer?.Sliding == true;
    public int SlidingPillSlides => _slideLayer?.SlideCount ?? 0;
    public double SlidingPillX => _slideLayer?.PillX ?? 0;
    public double SlidingPillY => _slideLayer?.PillY ?? 0;
    public double SlidingPillWidth => _slideLayer?.PillWidth ?? 0;
    public double SlidingPillHeight => _slideLayer?.PillHeight ?? 0;
    public double TabIndicatorX => _slideLayer is null ? 0 : _slideLayer.PillX + _slideLayer.BarInset;
    public double TabIndicatorWidth => 3;

    /// <summary>Opens a Settings sub-page. The title and the vertical options list stay rock-solid;
    /// only the shared sliding pill glides to the row and the page on the right fades in.</summary>
    public void OpenPage(string key)
    {
        if (!Pages.Any(p => p.Key == key)) key = "appearance";
        _current = key;
        UpdateOptionsBar();
        PlaceSlidingIndicator(true);
        // if the list has not been laid out yet (first open), place it as soon as layout settles
        Dispatcher.UIThread.Post(() => PlaceSlidingIndicator(true), DispatcherPriority.Loaded);
        if (!_built.TryGetValue(key, out var scroll))
        {
            // 4.6.0 — the page content stretches to the FULL workspace width (no left-corner card).
            scroll = new ScrollViewer
            {
                Content = new Border { Padding = new Thickness(0, 2, 4, 16), HorizontalAlignment = HorizontalAlignment.Stretch, Child = BuildPage(key) },
                HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
            };
            _built[key] = scroll;
        }
        else if (scroll.Parent is Decorator dec) dec.Child = null;
        else if (scroll.Parent is Panel pnl) pnl.Children.Remove(scroll);
        _pageScroll = scroll;
        _pageHost.Child = _pageScroll;
        if (_fogAttached.Add(scroll)) Ui.AttachHeaderFog(scroll, _headerFog);
        else if (_headerFog is not null) _headerFog.Opacity = Ui.FogOpacityFor(scroll.Offset.Y);
        // 4.6.0 — page jump fix: a new page always opens at the top, applied in the same frame,
        // with a pure in-place fade (no vertical slide, no late scroll restore).
        try { _pageScroll.Offset = new Vector(0, 0); } catch (Exception) { }
        if (_headerFog is not null) _headerFog.Opacity = 0;
        SolarAnimations.FadeIn(_pageHost, 180);
    }

    private Control BuildPage(string key) => key switch
    {
        "agent" => BuildAgentPage(),
        "device" => BuildDevicePage(),
        "browser" => BuildBrowserPage(),
        "voice" => BuildVoicePage(),
        "history" => HistoryPanelInstance = new HistoryPanel(this),
        "memory" => new MemoryPanel(this),
        "connectors" => new ConnectorsPanel(this),
        "privacy" => BuildPrivacyPage(),
        "data" => BuildDataPage(),
        "about" => BuildAboutPage(),
        _ => BuildAppearancePage(),
    };

    /* ------------------------------------------------------------------ helpers */

    private Border Section(string title, string? sub, params Control[] rows)
    {
        var p = Palette.Current;
        var col = Ui.Col(4, Ui.T(title, 15.5, p.Text, FontWeight.Bold, brand: true, wrap: false));
        if (!string.IsNullOrEmpty(sub)) col.Children.Add(Ui.T(sub!, 12, p.Sub, wrap: true));
        col.Children.Add(new Border { Height = 6 });
        for (int i = 0; i < rows.Length; i++)
        {
            col.Children.Add(rows[i]);
            if (i < rows.Length - 1) col.Children.Add(Ui.Divider(0.7));
        }
        return new Border { Background = p.Surface, CornerRadius = new CornerRadius(20), BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Padding = new Thickness(16, 12), Margin = new Thickness(0, 0, 0, 10), Child = col };
    }

    private Control RowControl(string title, string desc, Control right)
    {
        var p = Palette.Current;
        var grid = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), Margin = new Thickness(0, 6) };
        grid.Children.Add(Ui.Col(2, Ui.T(title, 13.5, p.Text, FontWeight.SemiBold, wrap: true), Ui.T(desc, 11.5, p.Sub, wrap: true)));
        right.VerticalAlignment = VerticalAlignment.Center;
        right.Margin = new Thickness(12, 0, 0, 0);
        Grid.SetColumn(right, 1); grid.Children.Add(right);
        return grid;
    }

    private Control Segmented(string[] options, int selected, Action<int> onPick, double fontSize = 12)
    {
        var p = Palette.Current;
        var host = new Border { Background = p.Fill, CornerRadius = new CornerRadius(17), Padding = new Thickness(3) };
        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 2 };
        var buttons = new List<Border>();
        for (int i = 0; i < options.Length; i++)
        {
            int idx = i;
            var tb = Ui.T(options[i], fontSize, i == selected ? p.Text : p.Sub, i == selected ? FontWeight.SemiBold : FontWeight.Normal, wrap: false);
            var cell = new Border { Background = i == selected ? p.Surface : p.Transparent, CornerRadius = new CornerRadius(14), Padding = new Thickness(14, 6), Child = tb, Cursor = new Avalonia.Input.Cursor(Avalonia.Input.StandardCursorType.Hand) };
            if (i == selected && !p.Dark) cell.BoxShadow = BoxShadows.Parse("0 2 8 0 #14000000");
            cell.PointerPressed += (_, _) =>
            {
                for (int j = 0; j < buttons.Count; j++)
                {
                    buttons[j].Background = j == idx ? p.Surface : p.Transparent;
                    if (buttons[j].Child is TextBlock t) { t.Foreground = j == idx ? p.Text : p.Sub; t.FontWeight = j == idx ? FontWeight.SemiBold : FontWeight.Normal; }
                }
                onPick(idx);
            };
            buttons.Add(cell);
            row.Children.Add(cell);
        }
        host.Child = row;
        return host;
    }

    /* ------------------------------------------------------------------ appearance */

    private Control BuildAppearancePage()
    {
        var p = Palette.Current;
        int themeIdx = Sh.Settings.Theme == "dark" ? 1 : Sh.Settings.Theme == "system" ? 2 : 0;
        var theme = Segmented(new[] { "Light", "Dark", "System" }, themeIdx, i =>
        {
            Sh.Settings.Theme = i == 0 ? "light" : i == 1 ? "dark" : "system";
            Sh.Save();
            Win.ApplyTheme();
        });

        var top = new SolarSwitch(Sh.Settings.AlwaysOnTop, v =>
        {
            Sh.Settings.AlwaysOnTop = v;
            Win.Topmost = v;
            Sh.Save();
            Win.RefreshTopBar();
            Win.Toast(v ? "Solar will stay above other windows" : "Always on top is off");
        });

        // 4.6.0 — the interface scale is locked at 90% everywhere and the zoom control is gone.
        // 5.0.0 — the old window-preset card was removed completely from Appearance.
        return Ui.Col(0,
            Section("Appearance", "A calm, spacious canvas — clean white in light, deep charcoal in dark. The interface is neatly scaled at 90%.",
                RowControl("Theme", "Light, Dark, or follow your Windows setting.", theme),
                RowControl("Always on top", "Keep Solar above other windows.", top)));
    }

    /* ------------------------------------------------------------------ voice & audio */

    private Control BuildVoicePage()
    {
        var p = Palette.Current;
        var neural = new SolarSwitch(Sh.Settings.VoiceNeural, v => { Sh.Settings.VoiceNeural = v; Sh.Save(); });

        var rateLabel = Ui.T($"{ParseRate():0.0}×", 12, p.Sub, wrap: false);
        var rate = new Slider { Minimum = 0.5, Maximum = 1.5, Value = Math.Clamp(ParseRate(), 0.5, 1.5), Width = 200, TickFrequency = 0.1, IsSnapToTickEnabled = true };
        rate.ValueChanged += (_, e) =>
        {
            Sh.Settings.VoiceRate = e.NewValue.ToString("0.0", CultureInfo.InvariantCulture);
            rateLabel.Text = $"{e.NewValue:0.0}×";
            Sh.Save();
        };
        var rateRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        rateRow.Children.Add(rate); rateRow.Children.Add(rateLabel);

        // 4.5.0 — voice-to-text input was removed completely (no input device picker, no input test).
        // Voice & Audio now covers read-aloud (TTS) only: natural voice, speed, Test voice, task sounds.
        var testRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        testRow.Children.Add(Ui.Btn("Test voice", () => _ = TestVoiceAsync(), icon: "i-sound", bg: p.Fill, fg: p.Text, padX: 12, padY: 8, radius: 16, size: 12));

        var sounds = new SolarSwitch(Sh.Settings.TaskSounds, v => { Sh.Settings.TaskSounds = v; Sh.Save(); Win.Toast(v ? "Task sounds on" : "Task sounds off"); });

        return Ui.Col(0,
            Section("Voice & Audio", "Hear replies read aloud with a natural English voice — choose the voice style and how fast it speaks.",
                RowControl("English Read-Aloud voice", "Use the natural neural voice for Read aloud when the Windows voice is off.", neural),
                RowControl("Speak rate", "Read-aloud speed.", rateRow),
                RowControl("Try it", "Check that your read-aloud voice speaks.", testRow),
                RowControl("Task sounds", "Subtle sounds on task actions — off by default.", sounds)));
    }

    private double ParseRate() => double.TryParse(Sh.Settings.VoiceRate, NumberStyles.Float, CultureInfo.InvariantCulture, out var r) ? r : 1.0;

    private async Task TestVoiceAsync()
    {
        const string line = "Hello, I’m Solar. This is how I sound on your PC.";
        if (Sh.Voice.SpeakLocal(line, Sh.Settings.VoiceSpeed, 100))
        {
            Win.Toast(OperatingSystem.IsWindows() ? "Speaking with your Windows voice" : (OperatingSystem.IsMacOS() ? "Speaking with your Mac voice" : "Speaking with your system voice"));
            return;
        }
        var res = await Sh.Ai.TtsAsync(line, 1.0);
        if (res.Ok && res.Clips is { Length: > 0 })
        {
            try { Sh.Voice.PlayMp3Clip(Convert.FromBase64String(res.Clips[0])); } catch (Exception) { }
            Win.Toast("Playing the Solar neural voice");
        }
        else Win.Toast("Read-aloud voice is unavailable right now");
    }

    /* ------------------------------------------------------------------ privacy & security */

    private Control BuildPrivacyPage()
    {
        var p = Palette.Current;
        bool hasPin = !string.IsNullOrEmpty(Sh.Settings.PinHash) && !string.IsNullOrEmpty(Sh.Settings.PinSalt);

        var anonSwitch = new SolarSwitch(Sh.Anonymous, _ => Sh.ToggleAnonymous());

        var pinButtons = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, VerticalAlignment = VerticalAlignment.Center };
        pinButtons.Children.Add(Ui.Btn(hasPin ? "Change PIN" : "Set PIN", () => SetPinFlow(hasPin), primary: !hasPin, icon: "i-lockKey", bg: hasPin ? p.Fill : p.Coral, fg: hasPin ? p.Text : p.OnCoral, padX: 12, padY: 8, radius: 16, size: 12));
        if (hasPin)
            pinButtons.Children.Add(Ui.Btn("Remove PIN", () => RemovePinFlow(), icon: "i-trash", bg: p.Fill, fg: p.Text, padX: 12, padY: 8, radius: 16, size: 12));
        pinButtons.Children.Add(Ui.Btn("Lock now", () => { if (hasPin) Win.ShowLockScreen(); else Win.Toast("Set a PIN first"); }, icon: "i-lock", bg: p.Fill, fg: p.Text, padX: 12, padY: 8, radius: 16, size: 12));

        var clearBtn = Ui.Btn("Clear All Data", () =>
        {
            Win.ConfirmModal("Clear all Solar data?", "Chats, tasks, memories, connectors and settings will be erased from this PC. This cannot be undone.", "Clear everything", () =>
            {
                Sh.Store.ClearAll();
                Sh.Settings.Theme = "light";
                Sh.Anonymous = false;
                Win.ApplyTheme();
                Win.Toast("All local Solar data cleared");
            });
        }, icon: "i-trash", bg: p.CoralSoft, fg: p.CoralText, padX: 14, padY: 9, radius: 18, size: 12.5);

        return Ui.Col(0,
            Section("Privacy & Security", "Private by default — everything stays on this PC; only live search and News reach the internet.",
                RowControl("Anonymous Mode", "Chats in Anonymous mode stay only in memory and are never written to disk.", anonSwitch),
                RowControl(hasPin ? "App Lock PIN is on" : "App Lock PIN is off", "Solar asks for your PIN when it opens. The PIN itself is never stored — only a salted SHA-256 hash.", pinButtons),
                RowControl("Clear All Data", "Erase chats, tasks, memories, connectors and settings from this PC.", clearBtn)));
    }

    private void SetPinFlow(bool change)
    {
        void AskNew()
        {
            Win.PromptModal("Choose a 4–8 digit PIN", "", pin =>
            {
                if (!AppLock.IsValidPin(pin)) { Win.Toast("A PIN must be 4 to 8 digits"); return; }
                var (hash, salt) = AppLock.CreatePin(pin);
                Sh.Settings.PinHash = hash;
                Sh.Settings.PinSalt = salt;
                Sh.Save();
                Win.Toast("App Lock PIN saved");
                OpenPage("privacy");
            }, placeholder: "••••", password: true);
        }
        if (!change) { AskNew(); return; }
        Win.PromptModal("Enter your current PIN", "", pin =>
        {
            if (!AppLock.VerifyPin(pin, Sh.Settings.PinHash, Sh.Settings.PinSalt)) { Win.Toast("That PIN is not correct"); return; }
            AskNew();
        }, placeholder: "••••", password: true);
    }

    private void RemovePinFlow()
    {
        Win.PromptModal("Enter your current PIN to remove it", "", pin =>
        {
            if (!AppLock.VerifyPin(pin, Sh.Settings.PinHash, Sh.Settings.PinSalt)) { Win.Toast("That PIN is not correct"); return; }
            Sh.Settings.PinHash = "";
            Sh.Settings.PinSalt = "";
            Sh.Save();
            Win.Toast("App Lock PIN removed");
            OpenPage("privacy");
        }, placeholder: "••••", password: true);
    }

    /* ------------------------------------------------------------------ data & backup */

    private Control BuildDataPage()
    {
        var p = Palette.Current;
        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        row.Children.Add(Ui.Btn("Export backup", () =>
        {
            try
            {
                var path = Sh.Store.ExportBackup();
                Win.Toast("Backup saved to " + path);
            }
            catch (Exception ex) { Win.Toast("Could not export: " + ex.Message); }
        }, icon: "i-download", bg: p.Fill, fg: p.Text, padX: 12, padY: 8, radius: 16, size: 12));
        row.Children.Add(Ui.Btn("Import backup", () => _ = ImportBackupAsync(), icon: "i-upload", bg: p.Fill, fg: p.Text, padX: 12, padY: 8, radius: 16, size: 12));
        return Ui.Col(0,
            Section("Data & Backup", "Everything Solar saves lives in one JSON file on this PC.",
                RowControl("Backup & restore", "Export a complete JSON backup, or restore it on this PC.", row),
                RowControl("Where your data lives", AppPaths.DataFile, Ui.TextChip("On this PC only", p.BlueSoft, p.Blue, 11))));
    }

    private async Task ImportBackupAsync()
    {
        try
        {
            var top = TopLevel.GetTopLevel(this);
            if (top?.StorageProvider is null) { Win.Toast("File picker is not available in this preview"); return; }
            var files = await top.StorageProvider.OpenFilePickerAsync(new FilePickerOpenOptions { AllowMultiple = false, Title = "Choose a Solar backup", FileTypeFilter = new[] { new FilePickerFileType("Solar backup") { Patterns = new[] { "*.json" } } } });
            if (files.Count == 0) return;
            await using var s = await files[0].OpenReadAsync();
            using var r = new StreamReader(s);
            var json = await r.ReadToEndAsync();
            if (Sh.Store.ImportBackup(json))
            {
                Win.ApplyTheme();
                Win.Toast("Backup restored");
            }
            else Win.Toast("That file is not a Solar backup");
        }
        catch (Exception ex) { Win.Toast("Could not import: " + ex.Message); }
    }

    /* ------------------------------------------------------------------ Agent (5.0.0) */

    private Control BuildAgentPage()
    {
        var p = Palette.Current;

        // ---- master switch: AI Agent Mode (exact 64×28 mobile pill switch)
        var modeSwitch = new SolarSwitch(Sh.Settings.AgentMode, v =>
        {
            Sh.Settings.AgentMode = v;
            Sh.Save();
            Win.Toast(v ? "AI Agent Mode is on" : "AI Agent Mode is off");
        });
        modeSwitch.Tag = "agent-mode-switch";
        var modeRow = RowControl("AI Agent Mode", "Let Solar run real tools from Chat: tasks, memory, device diagnostics, Windows folders, apps and settings, clipboard, websites and web search. Each tool follows its permission below.", modeSwitch);
        modeRow.Tag = "agent-mode-row";

        // ---- per-tool permissions: 9 rows, each Allow | Ask | Off (persisted in AppSettings)
        var perms = new StackPanel { Orientation = Orientation.Vertical, Spacing = 2, Tag = "agent-permissions" };
        for (int i = 0; i < AgentEngine.Tools.Length; i++)
        {
            var tool = AgentEngine.Tools[i];
            var current = AgentEngine.GetPermissionValue(Sh.Settings, tool.Key);
            var seg = PermissionSegment(tool.Key, current, val =>
            {
                AgentEngine.SetPermission(Sh.Settings, tool.Key, val);
                Sh.Save();
            });
            var row = RowControl(tool.Label, tool.Description, seg);
            row.Tag = "agent-perm-" + tool.Key;
            perms.Children.Add(row);
            if (i < AgentEngine.Tools.Length - 1) perms.Children.Add(Ui.Divider(0.7));
        }

        // ---- live Agent Activity Log + Clear log
        _agentLogList = new StackPanel { Orientation = Orientation.Vertical, Spacing = 4, Tag = "agent-log-list" };
        _agentLogCount = Ui.T("", 12, p.Sub, wrap: false);
        Ui.Tabular(_agentLogCount); // 5.5.0 — tabular numerals in Settings counters
        var clear = Ui.Btn("Clear log", () =>
        {
            Sh.Data.AgentLog.Clear();
            Sh.Save();
            RefreshAgentLog();
            Win.Toast("Agent activity log cleared");
        }, icon: "i-trash", bg: p.Fill, fg: p.Text, padX: 12, padY: 7, radius: 15, size: 12, iconSize: 14);
        clear.Tag = "agent-log-clear";
        var logHead = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), Margin = new Thickness(0, 0, 0, 4) };
        logHead.Children.Add(_agentLogCount);
        Grid.SetColumn(clear, 1);
        logHead.Children.Add(clear);

        var logSection = Section("Agent Activity", "Every executed or denied tool call, newest first.", logHead, _agentLogList);
        logSection.Tag = "agent-activity-card";

        RefreshAgentLog();

        return Ui.Col(0,
            Section("AI Agent", "A real agent for Windows — tool calls run against your tasks, memory, device and Windows itself.", modeRow),
            Section("Tool permissions", "Allow runs the tool immediately · Ask shows an Allow once / Deny card in Chat · Off blocks the tool.", perms),
            logSection);
    }

    /// <summary>5.0.0 — a crisp 3-pill permission control (Allow | Ask | Off) for one Agent tool.</summary>
    private Control PermissionSegment(string toolKey, string current, Action<string> onPick)
    {
        var p = Palette.Current;
        var host = new Border { Background = p.Fill, CornerRadius = new CornerRadius(16), Padding = new Thickness(3), VerticalAlignment = VerticalAlignment.Center };
        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 2 };
        var values = new[] { AgentEngine.PermAllow, AgentEngine.PermAsk, AgentEngine.PermOff };
        var cells = new List<Border>();
        var onBrush = p.Dark ? p.Fill2 : p.Bg;
        for (int i = 0; i < values.Length; i++)
        {
            var val = values[i];
            bool active = val == current;
            var tb = Ui.T(AgentEngine.PermissionLabel(val), 11.5, active ? p.Text : p.Sub, active ? FontWeight.SemiBold : FontWeight.Normal, wrap: false);
            var cell = new Border
            {
                Background = active ? onBrush : p.Transparent, CornerRadius = new CornerRadius(12), Padding = new Thickness(11, 5), Child = tb,
                Cursor = new Cursor(StandardCursorType.Hand), Tag = $"agent-perm-{toolKey}-{val}",
            };
            int idx = i;
            cell.PointerPressed += (_, e) =>
            {
                if (!e.GetCurrentPoint(cell).Properties.IsLeftButtonPressed) return;
                for (int j = 0; j < cells.Count; j++)
                {
                    cells[j].Background = j == idx ? onBrush : p.Transparent;
                    if (cells[j].Child is TextBlock t) { t.Foreground = j == idx ? p.Text : p.Sub; t.FontWeight = j == idx ? FontWeight.SemiBold : FontWeight.Normal; }
                }
                onPick(val);
            };
            cells.Add(cell);
            row.Children.Add(cell);
        }
        host.Child = row;
        return host;
    }

    /// <summary>5.0.0 — re-renders the live Agent Activity Log in place (called after every tool call).</summary>
    public void RefreshAgentLog()
    {
        if (_agentLogList is null) return;
        var p = Palette.Current;
        _agentLogList.Children.Clear();
        var log = Sh.Data.AgentLog ?? new List<Solar.Core.Models.AgentLogEntry>();
        if (_agentLogCount is not null) _agentLogCount.Text = log.Count == 0 ? "No activity yet" : $"{log.Count} tool call{(log.Count == 1 ? "" : "s")} logged";
        if (log.Count == 0)
        {
            var empty = Ui.T("No agent activity yet — turn on AI Agent Mode and try “add a task …” in Chat.", 12, p.Faint, wrap: true);
            empty.Margin = new Thickness(0, 4, 0, 4);
            empty.Tag = "agent-log-empty";
            _agentLogList.Children.Add(empty);
            return;
        }
        foreach (var e in log.Take(30))
        {
            var row = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto"), Tag = "agent-log-row" };
            string icon = e.Status switch { "done" => "i-check", "denied" or "off" => "i-close", "pending" => "i-clock", _ => "i-info" };
            var badge = new Border
            {
                Width = 26, Height = 26, CornerRadius = new CornerRadius(13), VerticalAlignment = VerticalAlignment.Center,
                Background = e.Status == "done" ? p.CoralSoft : p.Fill,
                Child = Ui.Icon(icon, 13, e.Status == "done" ? p.CoralText : p.Sub),
            };
            row.Children.Add(badge);
            var texts = Ui.Col(1,
                Ui.T(string.IsNullOrWhiteSpace(e.Title) ? AgentEngine.ToolLabel(e.ToolKey) : e.Title, 12.5, p.Text, FontWeight.SemiBold, wrap: false),
                Ui.T(TextUtil.Truncate(e.Detail ?? "", 110), 11.5, p.Sub, wrap: false));
            texts.Margin = new Thickness(9, 0, 8, 0);
            Grid.SetColumn(texts, 1);
            row.Children.Add(texts);
            var time = Ui.T($"{e.At:h:mm tt}", 11, p.Faint, wrap: false);
            time.VerticalAlignment = VerticalAlignment.Center;
            Grid.SetColumn(time, 2);
            row.Children.Add(time);
            _agentLogList.Children.Add(new Border { Padding = new Thickness(6, 5), Child = row, CornerRadius = new CornerRadius(12), Background = p.Transparent });
        }
    }

    /* ------------------------------------------------------------------ Device (5.0.0) */

    private Control BuildDevicePage()
    {
        var p = Palette.Current;
        var dev = Sh.Device;

        // ---- Live Device Diagnostics card (real OS-queried stats + Refresh)
        _deviceStatList = new StackPanel { Orientation = Orientation.Vertical, Spacing = 0, Tag = "device-stats" };
        var refresh = Ui.Btn("Refresh", () => RefreshDeviceDiagnostics(), icon: "i-refresh", bg: p.Fill, fg: p.Text, padX: 12, padY: 7, radius: 15, size: 12, iconSize: 14);
        refresh.Tag = "device-refresh";
        refresh.VerticalAlignment = VerticalAlignment.Center;
        var diagHead = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), Margin = new Thickness(0, 0, 0, 6) };
        diagHead.Children.Add(Ui.Col(2,
            Ui.T("Live Device Diagnostics", 15.5, p.Text, FontWeight.Bold, brand: true, wrap: false),
            Ui.T("Real readings from this PC — Windows OS & build, network, battery, CPU, RAM, system drive and screen.", 11.5, p.Sub, wrap: true)));
        Grid.SetColumn(refresh, 1);
        diagHead.Children.Add(refresh);
        var diagCard = new Border
        {
            Background = p.Surface, CornerRadius = new CornerRadius(20), BorderBrush = p.Transparent, BorderThickness = new Thickness(0),
            Padding = new Thickness(16, 12), Margin = new Thickness(0, 0, 0, 10), Tag = "device-diagnostics-card",
            Child = Ui.Col(4, diagHead, _deviceStatList),
        };

        // ---- Windows Integration switches (exact 64×28 mobile pill switches)
        var startup = new SolarSwitch(Sh.Settings.StartWithWindows, v =>
        {
            Sh.Settings.StartWithWindows = v;
            bool ok = dev.SetStartWithWindows(v);
            if (v && OperatingSystem.IsWindows() && !ok) Sh.Settings.StartWithWindows = false;
            Sh.Save();
            Win.Toast(!OperatingSystem.IsWindows() ? "Start with Windows is applied on Windows" : (v ? "Solar will start with Windows" : "Solar will not start with Windows"));
        });
        startup.Tag = "device-switch-startup";

        var awake = new SolarSwitch(Sh.Settings.KeepPcAwake, v =>
        {
            Sh.Settings.KeepPcAwake = v;
            bool ok = dev.SetKeepAwake(v);
            if (v && OperatingSystem.IsWindows() && !ok) Sh.Settings.KeepPcAwake = false;
            Sh.Save();
            Win.Toast(v ? "Solar will keep this PC awake" : "This PC can sleep normally");
        });
        awake.Tag = "device-switch-keepawake";

        var notify = new SolarSwitch(Sh.Settings.DesktopNotifications, v => { Sh.Settings.DesktopNotifications = v; Sh.Save(); });
        notify.Tag = "device-switch-notifications";

        var clip = new SolarSwitch(Sh.Settings.ClipboardAccess, v => { Sh.Settings.ClipboardAccess = v; Sh.Save(); });
        clip.Tag = "device-switch-clipboard";

        // ---- Windows Settings deep-links (ms-settings:*)
        var links = new UniformGrid { Columns = 4, Tag = "device-settings-links" };
        foreach (var l in DeviceService.WindowsLinks)
        {
            var key = l.Key;
            links.Children.Add(Tile("device-link-" + l.Key, l.Icon, l.Label, l.Uri, () =>
            {
                bool ok = dev.OpenWindowsSetting(key);
                Win.Toast(ok ? $"Opened Windows Settings · {DeviceService.LinkLabel(key)}" : $"{DeviceService.LinkLabel(key)} opens on Windows");
            }));
        }

        // ---- Quick Open folders & tools
        var quicks = new UniformGrid { Columns = 4, Tag = "device-quick-targets" };
        foreach (var q in DeviceService.QuickTargets)
        {
            var key = q.Key;
            quicks.Children.Add(Tile("device-open-" + q.Key, q.Icon, q.Label, "Open " + q.Label, () =>
            {
                bool ok = dev.OpenQuickTarget(key);
                Win.Toast(ok ? $"Opened {q.Label}" : $"{q.Label} opens on Windows");
            }));
        }

        // ---- Device Connectivity & Permissions status summary (real connected capabilities)
        var capabilities = new WrapPanel { Orientation = Orientation.Horizontal, Tag = "device-capabilities" };
        foreach (var (label, icon) in new[]
                 {
                     ("News Feeds", "i-tabNews"), ("Live Weather", "i-sun"), ("Web Search", "i-search"), ("In-App Browser", "i-globe"),
                     ("AI Brain", "i-wand"), ("AI Images", "i-gallery"), ("File Reader", "i-doc"), ("Tasks", "i-tabTasks"),
                     ("Memory", "i-shield"), ("Device Diagnostics", "i-devices"), ("Windows Shortcuts", "i-bolt"),
                 })
        {
            capabilities.Children.Add(CapabilityChip(label, icon));
        }

        RefreshDeviceDiagnostics();

        return Ui.Col(0,
            diagCard,
            Section("Windows integration", "Switches that connect Solar to Windows itself.",
                RowControl("Start with Windows", "Launch Solar automatically when you sign in (HKCU Run → “Solar”).", startup),
                RowControl("Keep PC awake", "Keep the PC and display awake while Solar is open (SetThreadExecutionState).", awake),
                RowControl("Desktop notifications", "Allow Windows desktop notifications from Solar.", notify),
                RowControl("Clipboard quick-access", "Allow the Agent’s Read Clipboard tool to read the clipboard when permitted.", clip)),
            Section("Windows Settings", "Open the exact Windows Settings page in one click (ms-settings: deep-links).", links),
            Section("Quick open folders & tools", "Downloads, Documents, Pictures, Desktop, Calculator, Notepad and File Explorer.", quicks),
            Section("Device Connectivity & Permissions", "Connected capabilities inside Solar right now.", capabilities));
    }

    /// <summary>5.0.0 — one equal-height soft-gray tile in Settings → Device (ms-settings link or quick launcher).</summary>
    private Border Tile(string tag, string icon, string label, string tip, Action click)
    {
        var p = Palette.Current;
        var content = Ui.Row(7, Ui.Icon(icon, 15, p.Sub), Ui.T(label, 12, p.Text, FontWeight.Medium, wrap: false));
        var tile = new Border
        {
            Tag = tag, Height = 44, CornerRadius = new CornerRadius(14), Background = p.Fill, Padding = new Thickness(11, 0),
            Child = content, BorderThickness = new Thickness(0), BorderBrush = p.Transparent, Margin = new Thickness(0, 0, 6, 6),
        };
        if (!string.IsNullOrEmpty(tip)) ToolTip.SetTip(tile, tip);
        Ui.OnClick(tile, click, p.Fill2);
        return tile;
    }

    private Control CapabilityChip(string label, string icon)
    {
        var p = Palette.Current;
        var row = Ui.Row(6, Ui.Icon(icon, 14, p.CoralText), Ui.T(label, 12, p.Text, FontWeight.Medium, wrap: false), Ui.Dot(p.Coral, 6));
        return new Border { Background = p.Fill, CornerRadius = new CornerRadius(14), Padding = new Thickness(10, 6), Margin = new Thickness(0, 0, 6, 6), Child = row, Tag = "device-capability" };
    }

    /// <summary>5.0.0 — reads a fresh live device snapshot and repaints the Diagnostics rows.</summary>
    public void RefreshDeviceDiagnostics()
    {
        if (_deviceStatList is null) return;
        DeviceSnapshot snap;
        try { snap = Sh.Device.Snapshot(); } catch (Exception) { snap = new DeviceSnapshot(); }
        RenderDeviceSnapshot(snap);
        // CPU usage is a delta between two counter reads — refresh once more shortly after.
        if (snap.CpuPercent is null && !_deviceStatTimerPending)
        {
            _deviceStatTimerPending = true;
            DispatcherTimer.RunOnce(() =>
            {
                _deviceStatTimerPending = false;
                try { RefreshDeviceDiagnostics(); } catch (Exception) { }
            }, TimeSpan.FromMilliseconds(260));
        }
    }

    private void RenderDeviceSnapshot(DeviceSnapshot snap)
    {
        if (_deviceStatList is null) return;
        var p = Palette.Current;
        _lastDeviceSnapshot = snap;
        _deviceStatList.Children.Clear();
        foreach (var (label, value) in DeviceService.Rows(snap))
        {
            var row = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), Tag = "device-stat-row", Margin = new Thickness(0, 4) };
            var l = Ui.T(label, 12.5, p.Sub, wrap: false);
            var v = Ui.T(value, 12.5, p.Text, FontWeight.SemiBold, wrap: false);
            v.HorizontalAlignment = HorizontalAlignment.Right;
            v.Tag = "device-stat-value";
            Grid.SetColumn(v, 1);
            row.Children.Add(l);
            row.Children.Add(v);
            _deviceStatList.Children.Add(row);
        }
    }

    /// <summary>5.0.0 — paints a specific snapshot into the Diagnostics card (screenshot harness / tests).</summary>
    public void ShowDeviceSnapshotPreview(DeviceSnapshot snap)
    {
        if (snap is null) return;
        RenderDeviceSnapshot(snap);
    }

    /* ------------------------------------------------------------------ Browser (5.3.0) */

    private Control BuildBrowserPage()
    {
        var p = Palette.Current;
        var s = Sh.Settings;

        // ---- Master card: Browser Control · Open links in Solar window · Remember window bounds
        var controlSw = new SolarSwitch(s.BrowserControlEnabled, v => { s.BrowserControlEnabled = v; Sh.Save(); });
        controlSw.Tag = "browser-control-switch";
        var inWindowSw = new SolarSwitch(s.BrowserOpenLinksInSolar, v => { s.BrowserOpenLinksInSolar = v; Sh.Save(); });
        inWindowSw.Tag = "browser-open-in-window-switch";
        var boundsSw = new SolarSwitch(s.BrowserRememberBounds, v => { s.BrowserRememberBounds = v; Sh.Save(); });
        boundsSw.Tag = "browser-remember-bounds-switch";
        var masterCard = Section("Browser Control",
            "Let Solar drive the Solar Browser window and choose how links open.",
            RowControl("Browser Control", "Solar can open URLs, navigate, read pages, search the web and follow steps in the Solar Browser window — each action follows the permissions below.", controlSw),
            RowControl("Open links in Solar Browser window", "Links from Chat, Explore and Tasks open in Solar’s own Windows 11 browser window. Turn off to use your default browser instead.", inWindowSw),
            RowControl("Remember browser window size & position", "Reopen the browser window exactly where you left it, at the same size.", boundsSw));
        masterCard.Tag = "browser-master-card";

        // ---- Security card: Strict HTTPS · Safe browsing · Clear browsing data (inline feedback)
        var httpsSw = new SolarSwitch(s.BrowserStrictHttps, v => { s.BrowserStrictHttps = v; Sh.Save(); });
        httpsSw.Tag = "browser-strict-https-switch";
        var safeSw = new SolarSwitch(s.BrowserSafeBrowsing, v => { s.BrowserSafeBrowsing = v; Sh.Save(); });
        safeSw.Tag = "browser-safe-browsing-switch";
        _browserClearFeedback = Ui.T("", 11.5, p.Sub, wrap: true);
        _browserClearFeedback.Tag = "browser-clear-feedback";
        _browserClearFeedback.IsVisible = false;
        var clearBtn = Ui.Btn("Clear browsing data", ClearBrowserData, icon: "i-trash", bg: p.CoralSoft, fg: p.CoralText, padX: 14, padY: 8, radius: 16, size: 12.5);
        clearBtn.Tag = "browser-clear-data";
        var clearRow = RowControl("Clear browsing data", "Removes cached browsing history, cookies and temporary page state. Chats, settings and the activity log stay untouched.", clearBtn);
        clearRow.Tag = "browser-clear-row";
        var securityCard = Section("Security",
            "Safety rails that apply to every page Solar opens or controls.",
            RowControl("Strict HTTPS only", "Block plain http:// pages — only secure HTTPS connections can open.", httpsSw),
            RowControl("Safe browsing protection", "Block addresses that look like phishing, malware or other suspicious sites.", safeSw),
            clearRow, _browserClearFeedback);
        securityCard.Tag = "browser-security-card";

        // ---- Permissions card: four Allow | Ask | Off segmented pills (no hover lift)
        var perms = new StackPanel { Orientation = Orientation.Vertical, Spacing = 2, Tag = "browser-permissions" };
        for (int i = 0; i < BrowserControlService.PermissionDefs.Length; i++)
        {
            var def = BrowserControlService.PermissionDefs[i];
            var current = BrowserControlService.GetPermissionValue(s, def.Key);
            var key = def.Key;
            var seg = BrowserPermissionSegment(key, current, val => { BrowserControlService.SetPermission(s, key, val); Sh.Save(); });
            var row = RowControl(def.Label, def.Description, seg);
            row.Tag = "browser-perm-" + def.Key;
            perms.Children.Add(row);
            if (i < BrowserControlService.PermissionDefs.Length - 1) perms.Children.Add(Ui.Divider(0.7));
        }
        var permCard = Section("Permissions", "Allow runs the action immediately · Ask shows an Allow once / Deny card in Chat · Off blocks it.", perms);
        permCard.Tag = "browser-permissions-card";

        // ---- Allowed / Blocked Domains card
        _browserDomainFeedback = Ui.T("", 11.5, p.CoralText, wrap: true);
        _browserDomainFeedback.Tag = "browser-domain-feedback";
        _browserDomainFeedback.IsVisible = false;
        _browserAllowInput = Ui.Input("Add an allowed domain — e.g. example.com", fontSize: 12.5);
        _browserAllowInput.Tag = "browser-allow-input";
        _browserAllowInput.KeyDown += (_, e) => { if (e.Key == Avalonia.Input.Key.Enter) { AddBrowserDomain(_browserAllowInput.Text ?? "", true); e.Handled = true; } };
        var allowAdd = Ui.Btn("Add", () => AddBrowserDomain(_browserAllowInput.Text ?? "", true), primary: true, icon: "i-plus", padX: 12, padY: 7, radius: 15, size: 12, iconSize: 14);
        allowAdd.Tag = "browser-allow-add";
        var allowRow = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        var allowShell = Ui.InputShell(_browserAllowInput, 16, 12, 2, p.Fill, p.Fill);
        allowRow.Children.Add(allowShell);
        Grid.SetColumn(allowAdd, 1); allowAdd.Margin = new Thickness(8, 0, 0, 0); allowRow.Children.Add(allowAdd);
        _browserAllowList = new WrapPanel { Orientation = Orientation.Horizontal, Tag = "browser-allow-list" };

        _browserBlockInput = Ui.Input("Add a blocked domain — e.g. example.com", fontSize: 12.5);
        _browserBlockInput.Tag = "browser-block-input";
        _browserBlockInput.KeyDown += (_, e) => { if (e.Key == Avalonia.Input.Key.Enter) { AddBrowserDomain(_browserBlockInput.Text ?? "", false); e.Handled = true; } };
        var blockAdd = Ui.Btn("Add", () => AddBrowserDomain(_browserBlockInput.Text ?? "", false), primary: true, icon: "i-plus", padX: 12, padY: 7, radius: 15, size: 12, iconSize: 14);
        blockAdd.Tag = "browser-block-add";
        var blockRow = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        var blockShell = Ui.InputShell(_browserBlockInput, 16, 12, 2, p.Fill, p.Fill);
        blockRow.Children.Add(blockShell);
        Grid.SetColumn(blockAdd, 1); blockAdd.Margin = new Thickness(8, 0, 0, 0); blockRow.Children.Add(blockAdd);
        _browserBlockList = new WrapPanel { Orientation = Orientation.Horizontal, Tag = "browser-block-list" };

        var domainsCol = Ui.Col(8,
            Ui.T("Allowed domains", 13.5, p.Text, FontWeight.SemiBold, wrap: false),
            Ui.T("When this list has entries, Solar’s Browser Control only opens and reads these domains.", 11.5, p.Sub, wrap: true),
            allowRow, _browserAllowList,
            Ui.Divider(0.7),
            Ui.T("Blocked domains", 13.5, p.Text, FontWeight.SemiBold, wrap: false),
            Ui.T("These domains can never open in Solar — for links, control actions and the address bar.", 11.5, p.Sub, wrap: true),
            blockRow, _browserBlockList, _browserDomainFeedback);
        var domainsCard = new Border
        {
            Background = p.Surface, CornerRadius = new CornerRadius(20), BorderBrush = p.Transparent, BorderThickness = new Thickness(0),
            Padding = new Thickness(16, 12), Margin = new Thickness(0, 0, 0, 10), Child = domainsCol, Tag = "browser-domains-card",
        };

        // ---- Browser Control Activity card (recent actions + Clear log)
        _browserLogList = new StackPanel { Orientation = Orientation.Vertical, Spacing = 4, Tag = "browser-log-list" };
        _browserLogCount = Ui.T("", 12, p.Sub, wrap: false);
        _browserLogCount.Tag = "browser-log-count";
        Ui.Tabular(_browserLogCount); // 5.5.0 — tabular numerals in Settings counters
        var clearLog = Ui.Btn("Clear log", () =>
        {
            BrowserControlService.ClearLog(Sh.Data);
            Sh.Save();
            RefreshBrowserLog();
        }, icon: "i-trash", bg: p.Fill, fg: p.Text, padX: 12, padY: 7, radius: 15, size: 12, iconSize: 14);
        clearLog.Tag = "browser-log-clear";
        var logHead = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), Margin = new Thickness(0, 0, 0, 4) };
        logHead.Children.Add(_browserLogCount);
        Grid.SetColumn(clearLog, 1);
        logHead.Children.Add(clearLog);
        var logSection = Section("Browser Control Activity", "Every Browser Control action and decision — newest first.", logHead, _browserLogList);
        logSection.Tag = "browser-activity-card";

        RenderBrowserDomains();
        RefreshBrowserLog();

        return Ui.Col(0, masterCard, securityCard, permCard, domainsCard, logSection);
    }

    /// <summary>5.3.0 — a crisp 3-pill Allow | Ask | Off control for one Browser permission (flat, no hover lift).</summary>
    private Control BrowserPermissionSegment(string key, string current, Action<string> onPick)
    {
        var p = Palette.Current;
        var host = new Border { Background = p.Fill, CornerRadius = new CornerRadius(16), Padding = new Thickness(3), VerticalAlignment = VerticalAlignment.Center, Tag = "browser-perm-seg-" + key };
        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 2 };
        var values = new[] { AgentEngine.PermAllow, AgentEngine.PermAsk, AgentEngine.PermOff };
        var cells = new List<Border>();
        var onBrush = p.Dark ? p.Fill2 : p.Bg;
        for (int i = 0; i < values.Length; i++)
        {
            var val = values[i];
            bool active = val == current;
            var tb = Ui.T(BrowserControlService.ModeLabel(val), 11.5, active ? p.Text : p.Sub, active ? FontWeight.SemiBold : FontWeight.Normal, wrap: false);
            var cell = new Border
            {
                Background = active ? onBrush : p.Transparent, CornerRadius = new CornerRadius(12), Padding = new Thickness(11, 5), Child = tb,
                Cursor = new Cursor(StandardCursorType.Hand), Tag = $"browser-perm-{key}-{val}",
            };
            int idx = i;
            cell.PointerPressed += (_, e) =>
            {
                if (!e.GetCurrentPoint(cell).Properties.IsLeftButtonPressed) return;
                for (int j = 0; j < cells.Count; j++)
                {
                    cells[j].Background = j == idx ? onBrush : p.Transparent;
                    if (cells[j].Child is TextBlock t) { t.Foreground = j == idx ? p.Text : p.Sub; t.FontWeight = j == idx ? FontWeight.SemiBold : FontWeight.Normal; }
                }
                onPick(val);
            };
            cells.Add(cell);
            row.Children.Add(cell);
        }
        host.Child = row;
        return host;
    }

    /// <summary>5.3.0 — adds a domain to the allowlist or blocklist with instant persistence.</summary>
    public bool AddBrowserDomain(string raw, bool allow)
    {
        var d = BrowserControlService.NormalizeDomain(raw);
        if (!BrowserControlService.IsValidDomain(d))
        {
            if (_browserDomainFeedback is not null)
            {
                _browserDomainFeedback.Text = "Enter a valid domain, like example.com";
                _browserDomainFeedback.IsVisible = true;
            }
            return false;
        }
        var s = Sh.Settings;
        s.BrowserAllowedDomains ??= new List<string>();
        s.BrowserBlockedDomains ??= new List<string>();
        var target = allow ? s.BrowserAllowedDomains : s.BrowserBlockedDomains;
        var other = allow ? s.BrowserBlockedDomains : s.BrowserAllowedDomains;
        if (!target.Any(x => string.Equals(BrowserControlService.NormalizeDomain(x), d, StringComparison.OrdinalIgnoreCase))) target.Add(d);
        other.RemoveAll(x => string.Equals(BrowserControlService.NormalizeDomain(x), d, StringComparison.OrdinalIgnoreCase));
        Sh.Save();
        if (allow && _browserAllowInput is not null) _browserAllowInput.Text = "";
        if (!allow && _browserBlockInput is not null) _browserBlockInput.Text = "";
        if (_browserDomainFeedback is not null) _browserDomainFeedback.IsVisible = false;
        RenderBrowserDomains();
        return true;
    }

    /// <summary>5.3.0 — removes a domain from the allowlist or blocklist with instant persistence.</summary>
    public bool RemoveBrowserDomain(string domain, bool allow)
    {
        var d = BrowserControlService.NormalizeDomain(domain);
        var s = Sh.Settings;
        var list = allow ? s.BrowserAllowedDomains : s.BrowserBlockedDomains;
        if (list is null) return false;
        int removed = list.RemoveAll(x => string.Equals(BrowserControlService.NormalizeDomain(x), d, StringComparison.OrdinalIgnoreCase));
        if (removed > 0) { Sh.Save(); RenderBrowserDomains(); }
        return removed > 0;
    }

    /// <summary>5.7.0 — re-renders the Allow / Block domain chips (called after the Browser site
    /// info popover toggled a domain, keeping Settings → Browser strictly in sync).</summary>
    public void RefreshBrowserDomains() => RenderBrowserDomains();

    private void RenderBrowserDomains()
    {
        var p = Palette.Current;
        if (_browserAllowList is not null) RenderDomainChips(_browserAllowList, Sh.Settings.BrowserAllowedDomains, true);
        if (_browserBlockList is not null) RenderDomainChips(_browserBlockList, Sh.Settings.BrowserBlockedDomains, false);
    }

    private void RenderDomainChips(WrapPanel host, List<string>? domains, bool allow)
    {
        var p = Palette.Current;
        host.Children.Clear();
        if (domains is null || domains.Count == 0)
        {
            var empty = Ui.T(allow ? "No allowed domains yet — all domains are allowed." : "No blocked domains yet.", 11.5, p.Faint, wrap: false);
            empty.Margin = new Thickness(0, 2, 0, 2);
            empty.Tag = allow ? "browser-allow-empty" : "browser-block-empty";
            host.Children.Add(empty);
            return;
        }
        foreach (var d in domains.ToList())
        {
            var domain = d;
            var close = Ui.IconBtn("i-close", () => RemoveBrowserDomain(domain, allow), 22, "Remove", p.Transparent, p.Sub, 11);
            close.Tag = (allow ? "browser-allow-remove-" : "browser-block-remove-") + domain;
            var chip = new Border
            {
                Background = p.Fill, CornerRadius = new CornerRadius(14), Padding = new Thickness(10, 3, 3, 3), Margin = new Thickness(0, 0, 6, 6),
                Child = Ui.Row(5, Ui.Icon("i-globe", 13, p.Sub), Ui.T(domain, 11.5, p.Text, FontWeight.Medium, wrap: false), close),
                Tag = (allow ? "browser-allow-chip-" : "browser-block-chip-") + domain,
            };
            host.Children.Add(chip);
        }
    }

    /// <summary>5.3.0 — Settings → Browser → Clear browsing data: clears cached history / cookies / temp state with inline feedback.</summary>
    private void ClearBrowserData()
    {
        int removed = BrowserControlService.ClearBrowsingData();
        try { Win.Browser?.ClearBrowsingState(); } catch (Exception) { }
        if (_browserClearFeedback is not null)
        {
            _browserClearFeedback.Text = removed > 0
                ? $"Browsing data cleared — cached history, cookies and temporary state removed ({removed} item{(removed == 1 ? "" : "s")})."
                : "Browsing data cleared — history, cookies and temporary state are empty.";
            _browserClearFeedback.IsVisible = true;
        }
    }

    /// <summary>5.3.0 — re-renders the live Browser Control Activity log in place.</summary>
    public void RefreshBrowserLog()
    {
        if (_browserLogList is null) return;
        var p = Palette.Current;
        _browserLogList.Children.Clear();
        var log = Sh.Data.BrowserLog ?? new List<Solar.Core.Models.BrowserLogEntry>();
        if (_browserLogCount is not null) _browserLogCount.Text = log.Count == 0 ? "No browser activity yet" : $"{log.Count} action{(log.Count == 1 ? "" : "s")} logged";
        if (log.Count == 0)
        {
            var empty = Ui.T("No browser activity yet — open a link or ask Solar to browse a page.", 12, p.Faint, wrap: true);
            empty.Margin = new Thickness(0, 4, 0, 4);
            empty.Tag = "browser-log-empty";
            _browserLogList.Children.Add(empty);
            return;
        }
        foreach (var e in log.Take(40))
        {
            string icon = e.Decision switch { BrowserControlService.Allowed => "i-check", BrowserControlService.Asked => "i-clock", BrowserControlService.Denied => "i-close", _ => "i-lock" };
            bool good = e.Decision == BrowserControlService.Allowed;
            var row = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto"), Tag = "browser-log-row" };
            var badge = new Border
            {
                Width = 26, Height = 26, CornerRadius = new CornerRadius(13), VerticalAlignment = VerticalAlignment.Center,
                Background = good ? p.CoralSoft : p.Fill,
                Child = Ui.Icon(icon, 13, good ? p.CoralText : p.Sub),
            };
            row.Children.Add(badge);
            var texts = Ui.Col(1,
                Ui.T(BrowserControlService.ActionLabel(e.Action), 12.5, p.Text, FontWeight.SemiBold, wrap: false),
                Ui.T(TextUtil.Truncate(string.IsNullOrWhiteSpace(e.Target) ? e.Detail : e.Target + (string.IsNullOrWhiteSpace(e.Detail) ? "" : " · " + e.Detail), 110), 11.5, p.Sub, wrap: false));
            texts.Margin = new Thickness(9, 0, 8, 0);
            Grid.SetColumn(texts, 1);
            row.Children.Add(texts);
            var right = Ui.Col(2,
                TextChip(e.Decision, DecisionBackground(p, e.Decision), DecisionForeground(p, e.Decision)),
                Ui.T($"{e.Timestamp:h:mm tt}", 10.5, p.Faint, wrap: false));
            right.HorizontalAlignment = HorizontalAlignment.Right;
            right.Tag = "browser-log-decision";
            Grid.SetColumn(right, 2);
            row.Children.Add(right);
            _browserLogList.Children.Add(new Border { Padding = new Thickness(6, 5), CornerRadius = new CornerRadius(12), Background = p.Transparent, Child = row, Tag = "browser-log-entry" });
        }
    }

    private static Border TextChip(string text, IBrush bg, IBrush fg)
    {
        var chip = Ui.TextChip(text, bg, fg, 10.5);
        chip.HorizontalAlignment = HorizontalAlignment.Right;
        chip.Tag = "browser-decision-chip";
        return chip;
    }

    private static IBrush DecisionBackground(Palette p, string decision) => decision switch
    {
        BrowserControlService.Allowed => p.UpSoft,
        BrowserControlService.Asked => p.AmberSoft,
        BrowserControlService.Denied => p.CoralSoft,
        _ => p.Fill,
    };

    private static IBrush DecisionForeground(Palette p, string decision) => decision switch
    {
        BrowserControlService.Allowed => p.Up,
        BrowserControlService.Asked => p.AmberText,
        BrowserControlService.Denied => p.CoralText,
        _ => p.Sub,
    };

    /* ------------------------------------------------------------------ about */

    private Control BuildAboutPage()
    {
        var p = Palette.Current;
        var row = Ui.Row(14,
            Ui.Mark(58),
            Ui.Col(3,
                Ui.T($"Solar {AppInfo.Version}", 17, p.Text, FontWeight.Bold, brand: true, wrap: false),
                Ui.T($"{AppInfo.Company} · {AppInfo.Location}", 13, p.Sub, wrap: false),
                Ui.T(AppInfo.Tagline, 12, p.Faint, wrap: true)));
        // 5.1.0 — the replay button (and its tour row) was removed from Settings → About Solar
        // completely. The first-launch 4-step WelcomeOverlay still runs once automatically for new
        // users (MainWindow.StartFirstLaunchWelcomeIfNeeded).
        // 5.5.0 — calm minimal brand card + footer strip (footer.design influence): a quiet closing
        // signature with crisp spacing and zero bloat.
        var footer = new TextBlock
        {
            Text = "Solar · Ranfeld R&D Group · Manhattan, New York", FontSize = 11.5, Foreground = p.Faint,
            FontFamily = Ui.BodyFont, LetterSpacing = 0.3, HorizontalAlignment = HorizontalAlignment.Center,
            Margin = new Thickness(0, 14, 0, 2), Tag = "about-brand-strip",
        };
        var footerRule = new Border
        {
            Height = 1, Background = p.Line, Opacity = 0.7, Margin = new Thickness(0, 14, 0, 0),
            HorizontalAlignment = HorizontalAlignment.Stretch, Tag = "about-brand-rule",
        };
        return Ui.Col(0, Section("About Solar", null, Ui.Col(0, row, footerRule, footer)));
    }
}
