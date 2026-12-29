using System.Runtime.InteropServices;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Input;
using Avalonia.Interactivity;
using Avalonia.Layout;
using Avalonia.Markup.Xaml;
using Avalonia.Media;
using Avalonia.Rendering;
using Avalonia.Threading;
using Avalonia.VisualTree;
using Solar.Core;
using Solar.Core.Data;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Theme;

namespace Solar.Desktop.Views;

public partial class MainWindow : Window
{
    public Shell Sh { get; private set; } = null!;
    private readonly Dictionary<string, WorkspaceView> _views = new();
    private WorkspaceView? _currentView;
    /// <summary>5.5.0 — spring-eased page-enter transition controller (motionin.design / libraries.dev).</summary>
    private readonly PageEnterController _pageTransitions = new();
    /// <summary>5.5.0 — page-enter controller (tests / harness): soft opacity + 10 px vertical settle on tab switch.</summary>
    public PageEnterController PageTransitions => _pageTransitions;
    private bool _locked;
    private BrowserWindow? _browserWindow;
    private CodingWindow? _codingWindow;
    private bool _snapHooked;
    private bool _maxButtonPressed;

    /// <summary>5.8.0 — the sidebar is LOCKED to a 64 px icon rail FLUSH against the left / top / bottom
    /// edges of the workspace: zero outer margin, zero frame (BorderThickness 0), zero corner radius,
    /// zero box shadow — it is stuck directly to the page background (NOT a floating pill box).
    /// 6.0.0 — the sidebar fog overlay was REMOVED completely: the rail is crisp and flat, matching
    /// the exact page background with zero fog, zero fade and zero divider.
    /// There is NO expand mode, NO header toggle button and NO sidebar keyboard shortcut.</summary>
    public const double SidebarWidth = 64;
    public const double SidebarRailWidth = 64;
    public const double SidebarCardWidth = 64;
    public const double SidebarCardRailWidth = 64;
    public const double SidebarMarginLeft = 0;
    public const double SidebarMarginTop = 0;
    public const double SidebarMarginRight = 0;
    public const double SidebarMarginBottom = 0;
    public const double SidebarCornerRadius = 0;
    /// <summary>5.2.0 — the exact horizontal centre (in design units) of the flush sidebar rail:
    /// 0 px left margin + 64 px rail / 2 = 32. The header “Solar” wordmark is centred on this X.</summary>
    public const double SidebarRailCenterX = SidebarMarginLeft + SidebarCardWidth / 2.0;
    /// <summary>4.9.0 — the ⋯ chat-option anchors live on the History page cards; kept so a click
    /// opens the floating menu at the exact button.</summary>
    private readonly Dictionary<string, Button> _chatMenuAnchors = new();
    /// <summary>4.7.0 — the path of the last chat saved through the ⋯ menu (Save / Export).</summary>
    public string LastChatExportPath { get; private set; } = "";

    /// <summary>4.6.0 — locked global interface scale (90%).</summary>
    public const double UiScale = AppInfo.UiScale;
    /// <summary>4.6.0 — height of the custom title bar in design units (inside the 90% layout scale).</summary>
    public const double TopBarHeight = 44;
    /// <summary>4.6.0 — the sidebar is built ONCE and updated in place (never duplicated).</summary>
    private sealed class NavRefs { public Border Row = null!; public Control Icon = null!; public TextBlock Label = null!; public string Key = ""; }
    private readonly Dictionary<string, NavRefs> _navRefs = new();
    private NavRefs? _settingsNavRef;
    /// <summary>4.6.0 — the icon-only Anonymous chat toggle that lives in the top header next to Minimize.</summary>
    public Button? AnonymousButton { get; private set; }
    /// <summary>5.2.0 — the “Solar” wordmark in the top header, centred above the sidebar rail.</summary>
    public TextBlock? BrandTitle { get; private set; }

    /// <summary>4.2.0 — the custom Solar Maximize/Restore button (its bounds drive the WM_NCHITTEST → HTMAXBUTTON Snap Layouts hit test).</summary>
    public Button? MaximizeButton { get; private set; }
    /// <summary>4.4.0 — Windows 11 Fluent caption buttons (Minimize · Maximize/Restore · Close).</summary>
    public Button? MinimizeButton { get; private set; }
    public Button? CloseButton { get; private set; }
    /// <summary>4.4.0 — authentic Windows 11 caption-button geometry (10×10 units, 1 px strokes).</summary>
    public const string Win11MinimizeGeometry = "M 0.5,5 L 9.5,5";
    public const string Win11MaximizeGeometry = "M 0.5,0.5 L 9.5,0.5 L 9.5,9.5 L 0.5,9.5 Z";
    public const string Win11RestoreGeometry = "M 2.5,0.5 L 9.5,0.5 L 9.5,7.5 L 2.5,7.5 Z M 0.5,2.5 L 0.5,9.5 L 7.5,9.5 L 7.5,7.5";
    public const string Win11CloseGeometry = "M 0.5,0.5 L 9.5,9.5 M 9.5,0.5 L 0.5,9.5";
    /// <summary>Windows 11 close-button hover: #C42B1C background + white ×.</summary>
    public static readonly Color Win11CloseHoverColor = Color.Parse("#C42B1C");
    /// <summary>Subtle translucent gray hover on Minimize / Maximize (light and dark).</summary>
    public static readonly Color Win11CaptionHoverLight = Color.FromArgb(0x14, 0x00, 0x00, 0x00);
    public static readonly Color Win11CaptionHoverDark = Color.FromArgb(0x1E, 0xFF, 0xFF, 0xFF);
    /// <summary>4.4.0 — default launch size: a comfortable small desktop window centered on screen.</summary>
    public const double DefaultWindowWidth = 1060;
    public const double DefaultWindowHeight = 700;
    public const double MinWindowWidth = 760;
    public const double MinWindowHeight = 520;
    /// <summary>True on Windows once the Win32 window-procedure hook for Snap Layouts is installed.</summary>
    public bool SnapLayoutHookInstalled => _snapHooked;

    /// <summary>Primary workspaces — Chat · Explore · Ideas · Tasks · History (plus Settings).
    /// 5.6.0 — Ideas returns to the sidebar rail as an Explore-style page (route "ideas").
    /// Ctrl+1…6 → Chat · Explore · Ideas · Tasks · History · Settings.</summary>
    public static readonly (string Key, string Label, string Icon)[] Workspaces =
    {
        ("chat", "Chat", "i-tabChat"), ("explore", "Explore", "i-tabNews"), ("ideas", "Ideas", "i-tabIdeas"),
        ("tasks", "Tasks", "i-tabTasks"), ("history", "History", "i-history"), ("settings", "Settings", "i-settings"),
    };

    public static readonly (string Key, string Label, string Icon)[] SidebarSections =
    {
        ("chat", "Chat", "i-tabChat"), ("explore", "Explore", "i-tabNews"), ("ideas", "Ideas", "i-tabIdeas"),
        ("tasks", "Tasks", "i-tabTasks"), ("history", "History", "i-history"),
    };

    /// <summary>5.1.0 — old route names that still resolve (News → Explore).</summary>
    public static string NormalizeRoute(string? ws)
    {
        var key = (ws ?? "").Trim().ToLowerInvariant();
        if (key == "news") return "explore";
        return key;
    }

    public MainWindow()
    {
        InitializeComponent();
        ApplyUiScale();
        // 4.6.0 — keyboard shortcuts are captured in the TUNNEL phase, so they fire no matter
        // which control (composer, search box, lists) currently has focus.
        AddHandler(KeyDownEvent, OnWindowKeyDownTunnel, RoutingStrategies.Tunnel);
        Sh = new Shell(this);
        ApplyWindowOptions();
        InstallSnapLayoutHook();
        BuildAll();
        Opened += (_, _) =>
        {
            // 4.5.1 — nothing in the Opened handler can crash Solar at startup.
            try
            {
                ApplyWin11Chrome();
                if (!string.IsNullOrEmpty(Sh.Settings.PinHash) && !string.IsNullOrEmpty(Sh.Settings.PinSalt)) ShowLockScreen();
            }
            catch (Exception ex) { CrashLog.Write("MainWindow.Opened", ex); }
        };
        // 5.4.0 — the native motion logo plays on EVERY launch (~1.4 s), then cross-fades into the
        // workspace: on first launch it hands over to the Welcome screen, otherwise straight to Chat.
        // 4.5.1 — a failing overlay must never stop Solar from opening.
        try
        {
            if (LaunchLogoOverlay.AutoPlay)
                StartLaunchLogo();
            else
                StartFirstLaunchWelcomeIfNeeded();
        }
        catch (Exception ex)
        {
            CrashLog.Write("MainWindow.StartLaunchSequence", ex);
            try { StartFirstLaunchWelcomeIfNeeded(); } catch (Exception ex2) { CrashLog.Write("MainWindow.StartFirstLaunchWelcomeIfNeeded", ex2); }
        }
        Closed += (_, _) =>
        {
            _closing = true;
            try { _launchLogo?.Dismiss(); } catch (Exception) { }
            // 5.3.0 — release the owned BrowserWindow, timers, cancellation and services.
            try { if (_browserWindow is not null) { var bw = _browserWindow; _browserWindow = null; bw.CloseFromOwner(); } } catch (Exception) { }
            // 6.0.0 — the owned Coding Studio window closes cleanly with Solar.
            try { if (_codingWindow is not null) { var cw = _codingWindow; _codingWindow = null; cw.CloseFromOwner(); } } catch (Exception) { }
            foreach (var v in _views.Values)
                if (v is ChatView cv) { try { cv.DisposeChat(); } catch (Exception) { } }
            try { Sh.Dispose(); } catch (Exception) { }
        };
        var maximizeStream = this.GetObservable(WindowStateProperty);
        maximizeStream.Subscribe(new AnonymousObserver<WindowState>(_ => { try { if (VisualRoot is not null) BuildTopBar(); } catch (Exception) { } }));
    }

    private sealed class AnonymousObserver<T> : IObserver<T>
    {
        private readonly Action<T> _next;
        public AnonymousObserver(Action<T> next) => _next = next;
        public void OnCompleted() { }
        public void OnError(Exception error) { }
        public void OnNext(T value) => _next(value);
    }

    /* ------------------------------------------------------------------ window */

    /// <summary>4.5.0 — the three real window presets (compact 960×640 · default 1060×700 · wide 1280×820).</summary>
    public static (double Width, double Height) PresetSize(string? key) => key switch
    {
        "compact" => (960.0, 640.0),
        "wide" => (1280.0, 820.0),
        _ => (DefaultWindowWidth, DefaultWindowHeight),
    };

    /// <summary>Clamps a requested window size to the primary work area (94% / 92%).</summary>
    private (double Width, double Height) ClampToWorkArea(double w, double h)
    {
        try
        {
            var screen = Screens.Primary ?? (Screens.All.Count > 0 ? Screens.All[0] : null);
            if (screen is not null)
            {
                double scale = screen.Scaling <= 0 ? 1.0 : screen.Scaling;
                double waW = screen.WorkingArea.Width / scale;
                double waH = screen.WorkingArea.Height / scale;
                if (waW > 0) w = Math.Min(w, Math.Max(MinWindowWidth, waW * 0.94));
                if (waH > 0) h = Math.Min(h, Math.Max(MinWindowHeight, waH * 0.92));
            }
        }
        catch (Exception) { }
        return (w, h);
    }

    /// <summary>4.5.0 — applies a window-size preset (Settings → Appearance). Default is the small
    /// centered 1060×700 window (not the old 1440×900 that overflowed).</summary>
    public void ApplyWindowPreset(string key)
    {
        var (w, h) = ClampToWorkArea(PresetSize(key).Width, PresetSize(key).Height);
        Width = w;
        Height = h;
    }

    private void ApplyWindowOptions()
    {
        // 4.4.0 — on first open Solar opens a sleek, comfortable SMALL desktop window centered on
        // the screen (1060×700, MinWidth 760 × MinHeight 520) instead of huge / maximized, and any
        // oversized legacy bounds are ignored and clamped to the primary screen's work area so
        // cards can never sink behind the display edges. Resizing and Snap Layouts stay enabled.
        var (w, h) = ClampToWorkArea(PresetSize(Sh.Settings.WindowSize).Width, PresetSize(Sh.Settings.WindowSize).Height);
        MinWidth = MinWindowWidth;
        MinHeight = MinWindowHeight;
        Width = w;
        Height = h;
        WindowStartupLocation = WindowStartupLocation.CenterScreen;
        Topmost = Sh.Settings.AlwaysOnTop;
        // macOS — keep the native traffic lights: the title bar stays extended into the client area
        // (44 px Solar top bar sits flush under it) but without Windows-style NoChrome chrome.
        if (OperatingSystem.IsMacOS()) ExtendClientAreaChromeHints = Avalonia.Platform.ExtendClientAreaChromeHints.PreferSystemChrome;
        // Linux — keep the desktop's own window-manager title bar: native SystemDecorations.Full with
        // the client-area extension OFF (the XAML sets it on for Windows) and full resize support.
        if (Platform.IsLinuxUi)
        {
            SystemDecorations = SystemDecorations.Full;
            ExtendClientAreaToDecorationsHint = false;
            ExtendClientAreaChromeHints = Avalonia.Platform.ExtendClientAreaChromeHints.Default;
            CanResize = true;
        }
        UpdateZoom();
    }

    /// <summary>4.6.0 — locks the ENTIRE interface (title bar, sidebar, every workspace, modals,
    /// browser and intro) to a crisp 90% layout scale. No zoom control exists any more and any
    /// legacy saved zoom value is ignored.</summary>
    public void ApplyUiScale()
    {
        if (UiScaleHost is null) return;
        UiScaleHost.LayoutTransform = new ScaleTransform(UiScale, UiScale);
        WorkspaceHost.RenderTransform = null;
        WorkspaceHost.RenderTransformOrigin = RelativePoint.TopLeft;
    }

    /// <summary>4.6.0 — kept for old call sites: the scale is fixed at 90%, never user-controlled.</summary>
    public void UpdateZoom() => ApplyUiScale();

    /// <summary>4.6.0 — the effective scale applied to the whole interface (always 0.90).</summary>
    public double CurrentUiScale => (UiScaleHost.LayoutTransform as ScaleTransform)?.ScaleX ?? UiScale;

    /* ------------------------------------------------------------------ build */

    public void BuildAll()
    {
        _views.Clear();
        _currentView = null;
        ApplyChrome();
        BuildTopBar();
        BuildSidebar();
        ApplySidebarState();
        Navigate(Sh.Workspace, force: true);
    }

    public void RebuildAll()
    {
        BuildAll();
    }

    public void ApplyTheme()
    {
        Palette.Set(Shell.ResolveDark(Sh.Settings.Theme));
        RebuildAll();
        // 5.3.0 — keep the owned BrowserWindow in sync with the new Light/Dark palette (DWM title bar too).
        try { _browserWindow?.ApplyTheme(); } catch (Exception ex) { CrashLog.Write("MainWindow.ApplyTheme.Browser", ex); }
        // 6.0.0 — the owned Coding Studio window follows the same Light/Dark theme.
        try { _codingWindow?.ApplyTheme(); } catch (Exception ex) { CrashLog.Write("MainWindow.ApplyTheme.Coding", ex); }
    }

    private void ApplyChrome()
    {
        // 5.8.0 — the sidebar is flush to the background (zero margin, frame, corners, shadow) and
        // takes the exact canvas colour of the active page + the soft fog edge (ApplySidebarSurface).
        ApplySidebarSurface();
    }

    /// <summary>5.8.0 — the exact canvas colour of the active page: PURE #FFFFFF on every page
    /// (including Chat) in Light; #0B0B0D on Chat and #0C0C0E on Explore · Ideas · Tasks · History ·
    /// Settings in Dark.</summary>
    public Color SidebarSurfaceColor => Sh.Workspace == "chat" ? Palette.Current.ChatCanvasC : Palette.Current.BgC;
    /// <summary>5.7.0 — the matching brush used by the sidebar rail, top bar, gutter and workspace host.</summary>
    public IBrush SidebarSurfaceBrush => Sh.Workspace == "chat" ? Palette.Current.ChatCanvas : Palette.Current.Bg;
    /// <summary>5.7.0 — alias for tests: the active page canvas colour.</summary>
    public Color ActivePageCanvasColor => SidebarSurfaceColor;
    /// <summary>5.8.0 — the active nav item's soft pill on the flush rail (p.Surface: #F3F3F5 Light /
    /// #1A1A1E Dark — clearly readable on both the pure-white and the dark rail).</summary>
    public IBrush SidebarActivePillBrush => Palette.Current.Surface;
    /// <summary>6.0.0 — the sidebar fog overlay was removed completely: no fog control exists.</summary>
    public Control? SidebarFogEdgeControl => null;
    /// <summary>6.0.0 — always false: the sidebar has zero fog effect (request #13843).</summary>
    public bool SidebarFogActive => false;
    /// <summary>6.0.0 — true: the sidebar fog edge overlay is gone from the live tree and the source.</summary>
    public bool SidebarFogRemoved => true;
    /// <summary>5.7.0 — true when the live sidebar rail Background equals the workspace page Background
    /// AND equals the active page's canvas colour (never a contrasting gray panel).</summary>
    public bool SidebarMatchesPageBackground
    {
        get
        {
            static bool TryColor(IBrush? b, out Color c)
            {
                if (b is ISolidColorBrush s) { c = s.Color; return true; }
                c = default;
                return false;
            }
            if (!TryColor(SidebarHost.Background, out var rail)) return false;
            if (!TryColor(WorkspaceHost.Background, out var page)) return false;
            if (!TryColor(RootGrid.Background, out var root)) return false;
            return rail == page && rail == root && rail == SidebarSurfaceColor;
        }
    }

    /// <summary>
    /// 5.8.0 — the sidebar rail is FLUSH against the left / top / bottom edges of the main workspace
    /// and shares the EXACT background colour of the page beside it (pure #FFFFFF everywhere in
    /// Light incl. Chat; #0B0B0D / #0C0C0E in Dark). No floating card gap, no outer margin, no border
    /// frame, no corner radius, no box shadow — stuck directly to the background.
    /// 6.0.0 — zero fog: the fog overlay is gone completely; the rail is crisp and flat.
    /// </summary>
    public void ApplySidebarSurface()
    {
        var p = Palette.Current;
        var canvas = SidebarSurfaceBrush;
        Background = canvas;
        RootGrid.Background = canvas;
        TopBarHost.Background = canvas;
        WorkspaceHost.Background = canvas;
        SidebarHost.Background = canvas;
        SidebarHost.BorderBrush = p.Transparent;
        SidebarHost.BorderThickness = new Thickness(0);
        SidebarHost.CornerRadius = new CornerRadius(0);
        SidebarHost.Margin = new Thickness(0);
        SidebarHost.BoxShadow = default;
        SidebarHost.ClipToBounds = false;
        if (TopBarHost.Child is Grid topGrid) topGrid.Background = canvas;
    }

    /* ------------------------------------------------------------------ top bar */

    public void BuildTopBar()
    {
        var p = Palette.Current;
        // 5.8.0 — column 0 is exactly as wide as the flush sidebar column (64 px), so centring the
        // “Solar” wordmark in it places the wordmark's centre at x = 32 — dead-on the horizontal
        // centre of the flush sidebar rail directly beneath it.
        // macOS — the first column is instead the inset reserved for the native traffic lights, the
        // “Solar” wordmark sits right beside them and the Windows 11 caption buttons are omitted.
        bool mac = Platform.IsMacUi;
        // Linux — the desktop window manager draws the title bar and its own caption buttons, so the
        // in-app Windows 11 Minimize/Maximize/Close buttons are not created (layout = Windows columns).
        bool linux = !mac && Platform.IsLinuxUi;
        // Windows: column 0 is exactly the flush sidebar rail width (64). macOS: column 0 is reserved for the
        // native traffic lights; the Windows literal stays intact for the 5.2.0 header-centring invariant.
        var topColumns = mac
            ? new ColumnDefinitions($"{Platform.MacTitleBarInset},*,Auto")
            : new ColumnDefinitions($"{SidebarWidth},*,Auto");
        var grid = new Grid { ColumnDefinitions = topColumns, Background = SidebarSurfaceBrush };
        TopBarHost.Background = SidebarSurfaceBrush;
        TopBarHost.Padding = new Thickness(0, 0, 8, 0);

        // left: 5.2.0 — the app name sits in the header right above the middle of the sidebar rail
        // (no sidebar toggle button any more): “Solar” centred over the rail · icon-only Anonymous
        // button + Windows 11 Min/Max/Close on the right.
        var brand = Ui.T("Solar", 16.5, p.Text, FontWeight.Bold, brand: true, wrap: false);
        brand.Tag = "header-brand";
        brand.HorizontalAlignment = HorizontalAlignment.Center;
        if (mac) brand.HorizontalAlignment = HorizontalAlignment.Left;   // macOS: beside the traffic lights
        brand.VerticalAlignment = VerticalAlignment.Center;
        BrandTitle = brand;
        Grid.SetColumn(brand, mac ? 1 : 0);
        grid.Children.Add(brand);
        // Headless macOS preview only (SOLAR_MAC_UI=1): faux traffic lights in the inset; a real Mac
        // shows the native NSWindow traffic lights there.
        if (mac && Win11Chrome.MacPreviewTrafficLights() is { } macLights)
        {
            Grid.SetColumn(macLights, 0);
            grid.Children.Add(macLights);
        }

        // right cluster: 4.6.0 — the icon-only Anonymous chat toggle sits right next to the
        // authentic Windows 11 title-bar controls (Minimize · Maximize/Restore · Close).
        var right = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 0, VerticalAlignment = VerticalAlignment.Center };
        var anonBtn = AnonymousHeaderBtn();
        AnonymousButton = anonBtn;
        right.Children.Add(anonBtn);
        if (!mac && !linux)
        {
            var minBtn = WinIconBtn("min", "Minimize", () => WindowState = WindowState.Minimized);
            MinimizeButton = minBtn;
            right.Children.Add(minBtn);
            bool max = WindowState == WindowState.Maximized;
            var maxBtn = WinIconBtn(max ? "restore" : "maximize", max ? "Restore" : "Maximize", ToggleMaximize);
            MaximizeButton = maxBtn;
            right.Children.Add(maxBtn);
            var closeBtn = WinIconBtn("close", "Close", Close, close: true);
            CloseButton = closeBtn;
            right.Children.Add(closeBtn);
        }
        else { MinimizeButton = null; MaximizeButton = null; CloseButton = null; }
        Grid.SetColumn(right, 2);
        grid.Children.Add(right);

        TopBarHost.Child = grid;
        TopBarHost.PointerPressed += (_, e) =>
        {
            if (e.Source is Visual v && v.FindAncestorOfType<Button>() is not null) return;
            if (e.GetCurrentPoint(this).Properties.IsLeftButtonPressed && e.ClickCount == 2) { ToggleMaximize(); return; }
            if (e.GetCurrentPoint(this).Properties.IsLeftButtonPressed && e.Source is not Button && e.Source is not TextBox)
            {
                try { BeginMoveDrag(e); } catch (Exception) { }
            }
        };
    }

    /// <summary>
    /// 4.6.0 — the icon-only Anonymous chat button in the top header (next to Minimize): a Solar
    /// ghost/incognito vector with the tooltip “Anonymous chat”; it glows coral (#FF6D4D) when on.
    /// </summary>
    private Button AnonymousHeaderBtn()
    {
        var p = Palette.Current;
        var b = new Button
        {
            Width = 40,
            Height = 32,
            Padding = new Thickness(0),
            Background = p.Transparent,
            BorderThickness = new Thickness(0),
            CornerRadius = new CornerRadius(8),
            Cursor = new Cursor(StandardCursorType.Hand),
            Content = Ui.Icon("i-ghost", 17, Sh.Anonymous ? p.Coral : p.Text),
            HorizontalContentAlignment = HorizontalAlignment.Center,
            VerticalContentAlignment = VerticalAlignment.Center,
            Tag = "header-anonymous",
            Margin = new Thickness(0, 0, 4, 0),
        };
        b.Classes.Add("solar");
        b.Classes.Add("caption");
        ToolTip.SetTip(b, Sh.Anonymous ? "Anonymous chat · on" : "Anonymous chat");
        void Refresh()
        {
            var q = Palette.Current;
            b.Background = Sh.Anonymous ? q.CoralSoft : q.Transparent;
            b.Content = Ui.Icon("i-ghost", 17, Sh.Anonymous ? q.Coral : q.Text);
            ToolTip.SetTip(b, Sh.Anonymous ? "Anonymous chat · on" : "Anonymous chat");
        }
        b.PointerEntered += (_, _) => { if (!Sh.Anonymous) b.Background = new SolidColorBrush(p.Dark ? Win11CaptionHoverDark : Win11CaptionHoverLight); };
        b.PointerExited += (_, _) => Refresh();
        b.Click += (_, _) => Sh.ToggleAnonymous();
        Refresh();
        return b;
    }

    /// <summary>
    /// 4.4.0 — authentic Windows 11 caption buttons (Segoe Fluent Icons geometry, 10×10 box, 1 px
    /// strokes): Minimize is a horizontal line —, Maximize a crisp rounded-corner 10×10 square □,
    /// Restore overlapping double squares, Close a diagonal ×. Hover is a subtle translucent gray
    /// on Minimize/Maximize and classic #C42B1C red with a white × on Close. The Maximize/Restore
    /// button stays <see cref="MaximizeButton"/> so the Snap Layouts hit-test (WM_NCHITTEST →
    /// HTMAXBUTTON) keeps working unchanged.
    /// </summary>
    private Button WinIconBtn(string kind, string tip, Action click, bool close = false)
    {
        var p = Palette.Current;
        var b = new Button
        {
            Width = 46,
            Height = 32,
            Padding = new Thickness(0),
            Background = p.Transparent,
            BorderThickness = new Thickness(0),
            CornerRadius = new CornerRadius(0),
            Cursor = new Cursor(StandardCursorType.Arrow),
            Content = Win11Glyph(kind, p.Text),
            HorizontalContentAlignment = HorizontalAlignment.Center,
            VerticalContentAlignment = VerticalAlignment.Center,
        };
        b.Classes.Add("solar");
        b.Classes.Add("caption");
        b.Tag = "win11-" + kind;
        ToolTip.SetTip(b, tip);
        IBrush hoverBg = close
            ? new SolidColorBrush(Win11CloseHoverColor)
            : new SolidColorBrush(p.Dark ? Win11CaptionHoverDark : Win11CaptionHoverLight);
        IBrush hoverFg = close ? Brushes.White : p.Text;
        b.PointerEntered += (_, _) => { b.Background = hoverBg; b.Content = Win11Glyph(kind, hoverFg); };
        b.PointerExited += (_, _) => { b.Background = p.Transparent; b.Content = Win11Glyph(kind, p.Text); };
        b.Click += (_, _) => click();
        return b;
    }

    /// <summary>Windows 11 Fluent caption glyph: a razor-sharp 1 px stroked 10×10 vector path.</summary>
    public static Control Win11Glyph(string kind, IBrush color)
    {
        string data = kind switch
        {
            "min" => Win11MinimizeGeometry,
            "maximize" => Win11MaximizeGeometry,
            "restore" => Win11RestoreGeometry,
            _ => Win11CloseGeometry,
        };
        var path = new Avalonia.Controls.Shapes.Path
        {
            Data = Geometry.Parse(data),
            Stroke = color,
            StrokeThickness = 1,
            StrokeLineCap = PenLineCap.Flat,
            StrokeJoin = PenLineJoin.Miter,
            Fill = null,
            Stretch = Stretch.None,
            Width = 10,
            Height = 10,
            HorizontalAlignment = HorizontalAlignment.Center,
            VerticalAlignment = VerticalAlignment.Center,
            Tag = data,
        };
        return new Viewbox { Width = 10, Height = 10, Stretch = Stretch.None, Child = path, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center, Tag = "win11-glyph-" + kind };
    }

    public Control? SidebarContent => SidebarHost.Child;
    /// <summary>5.8.0 — the flush sidebar rail itself (zero margin / frame / corners / shadow, matching page canvas + fog edge).</summary>
    public Border SidebarCard => SidebarHost;
    /// <summary>5.7.0 — background hosts + brushes for tests/diagnostics (all follow the active page canvas).</summary>
    public Control RootBackgroundControl => RootGrid;
    public Control TopBarBackgroundControl => TopBarHost;
    public Control WorkspaceBackgroundControl => WorkspaceHost;
    public IBrush? RootBackgroundBrush => RootGrid.Background;
    public IBrush? TopBarBackgroundBrush => TopBarHost.Background;
    public IBrush? WorkspaceBackgroundBrush => WorkspaceHost.Background;
    public Control? TopBarContent => TopBarHost.Child;
    /// <summary>5.3.0 — the owned Windows 11 BrowserWindow currently open (null when closed).</summary>
    public BrowserWindow? BrowserWindowInstance => _browserWindow;
    public bool BrowserOpen => _browserWindow is not null && _browserWindow.IsVisible;

    /// <summary>6.0.0 — the owned Windows 11 Coding Studio window currently open (null when closed).</summary>
    public CodingWindow? CodingWindowInstance => _codingWindow;
    public bool CodingOpen => _codingWindow is not null && _codingWindow.IsVisible;

    /// <summary>6.0.0 — opens (or reuses) the owned Windows 11 CodingWindow for a Coding Studio project:
    /// Show(this) → owned by Solar, centered over it, DWM rounded corners, Fluent captions, Snap Layouts.
    /// Called by the coral Open pill on the Chat Coding card (and the shot harness / tests).</summary>
    public CodingWindow? OpenCodingProject(string? projectId)
    {
        try
        {
            if (string.IsNullOrWhiteSpace(projectId)) return null;
            var project = Sh.Data.Projects.FirstOrDefault(p => p.Id == projectId);
            if (project is null) { Toast("That project is no longer available"); return null; }
            if (_codingWindow is not null)
            {
                try
                {
                    if (_codingWindow.IsVisible)
                    {
                        _codingWindow.LoadProject(project);
                        _codingWindow.Activate();
                        return _codingWindow;
                    }
                }
                catch (Exception) { }
            }
            var cw = new CodingWindow(this, project);
            cw.Closed += (_, _) => { if (ReferenceEquals(_codingWindow, cw)) _codingWindow = null; };
            _codingWindow = cw;
            try
            {
                cw.Show(this);
            }
            catch (Exception)
            {
                try { cw.Show(); }
                catch (Exception) { if (ReferenceEquals(_codingWindow, cw)) _codingWindow = null; throw; }
            }
            return cw;
        }
        catch (Exception ex)
        {
            CrashLog.Write("MainWindow.OpenCodingProject", ex);
            return null;
        }
    }
    public double SidebarColumnWidth => BodyGrid.ColumnDefinitions[0].Width.Value;
    public bool SidebarVisible => SidebarHost.IsVisible;

    public void RefreshSidebarOnly()
    {
        // 4.9.0 — the chat list lives on the dedicated History page (the sidebar carries only its button).
        RefreshHistoryPage();
    }

    /// <summary>4.9.0 — asks the History page to re-render its chat cards (if it has been built).</summary>
    public void RefreshHistoryPage()
    {
        if (_views.TryGetValue("history", out var v) && v is HistoryView hv) hv.RefreshList();
    }

    /// <summary>5.0.0 — asks Settings → Agent to re-render its live Agent Activity Log.</summary>
    public void RefreshAgentActivity()
    {
        if (_views.TryGetValue("settings", out var v) && v is SettingsView sv) sv.RefreshAgentLog();
    }

    /// <summary>5.3.0 — asks Settings → Browser to re-render its live Browser Control Activity log.</summary>
    public void RefreshBrowserActivity()
    {
        if (_views.TryGetValue("settings", out var v) && v is SettingsView sv) sv.RefreshBrowserLog();
    }

    /// <summary>5.7.0 — asks Settings → Browser to re-render its Allow / Block domain chips after the
    /// Browser site info popover changed them (keeps the two surfaces strictly in sync).</summary>
    public void RefreshBrowserSettingsDomains()
    {
        if (_views.TryGetValue("settings", out var v) && v is SettingsView sv) sv.RefreshBrowserDomains();
    }

    /// <summary>5.1.0 — the sidebar is locked to the 64 px rail; it can never expand or close.</summary>
    public bool SidebarMinimized => true;

    private void ApplySidebarState()
    {
        // 5.8.0 — always the flush 64 px rail (edge-to-edge, zero margin/frame/shadow).
        BodyGrid.ColumnDefinitions[0].Width = new GridLength(SidebarWidth);
        SidebarHost.IsVisible = true;
        SidebarHost.Opacity = 1;
    }

    public void ToggleTheme()
    {
        Sh.Settings.Theme = Palette.Current.Dark ? "light" : "dark";
        Sh.Save();
        ApplyTheme();
    }

    public void ToggleMaximize()
    {
        WindowState = WindowState == WindowState.Maximized ? WindowState.Normal : WindowState.Maximized;
        BuildTopBar();
    }

    /* ------------------------------------------------------------------ sidebar */

    public void BuildSidebar()
    {
        var p = Palette.Current;
        SidebarHost.Background = SidebarSurfaceBrush;
        _navRefs.Clear();
        _settingsNavRef = null;
        // 5.8.0 — the sidebar is ALWAYS the flush 64 px icon rail: centered icons with tooltips only
        // (New chat · Chat · Explore · Ideas · Tasks · History · Settings), no text labels, no brand
        // header, no inline chat list. There is no expanded state any more.
        var grid = new Grid
        {
            RowDefinitions = new RowDefinitions("Auto,Auto,*,Auto"),
            Margin = new Thickness(6, 10, 6, 10),
            Tag = "solar-sidebar",
        };

        // New chat — a centered coral circle in the rail.
        var newBtn = Ui.Btn(null, NewChatClicked, primary: true, icon: "i-chatPlus", padX: 0, padY: 0, radius: 20, iconSize: 19);
        newBtn.Width = 40; newBtn.Height = 40;
        newBtn.HorizontalAlignment = HorizontalAlignment.Center;
        newBtn.Margin = new Thickness(0, 0, 0, 8);
        ToolTip.SetTip(newBtn, "New chat");
        newBtn.Tag = "sidebar-new-chat";
        Grid.SetRow(newBtn, 0); grid.Children.Add(newBtn);

        // Navigation: Chat · Explore · Tasks · History (built once; recoloured in place by UpdateSidebarActive)
        var nav = new StackPanel { Orientation = Orientation.Vertical, Spacing = 4 };
        foreach (var w in SidebarSections)
        {
            var icon = Ui.Icon(w.Icon, 19, p.Sub);
            var item = new Border
            {
                Background = p.Transparent, CornerRadius = new CornerRadius(14), Width = 40, Height = 40,
                HorizontalAlignment = HorizontalAlignment.Center, Child = icon,
                BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Tag = "nav-" + w.Key,
            };
            ToolTip.SetTip(item, w.Label);
            var key = w.Key;
            Ui.OnClick(item, () => Navigate(key), p.Fill);
            _navRefs[key] = new NavRefs { Row = item, Icon = icon, Label = Ui.T("", 10, p.Sub), Key = key };
            nav.Children.Add(item);
        }
        Grid.SetRow(nav, 1);
        grid.Children.Add(nav);

        // Bottom: Settings only — the Anonymous chat toggle lives in the top header.
        var bottom = new StackPanel { Orientation = Orientation.Vertical, Spacing = 4, Margin = new Thickness(0, 10, 0, 0) };
        var setIcon = Ui.Icon("i-settings", 19, p.Sub);
        var setBtn = new Border
        {
            Background = p.Transparent, CornerRadius = new CornerRadius(14), Width = 40, Height = 40,
            HorizontalAlignment = HorizontalAlignment.Center, Child = setIcon,
            BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Tag = "nav-settings",
        };
        ToolTip.SetTip(setBtn, "Settings");
        Ui.OnClick(setBtn, () => Navigate("settings"), p.Fill);
        _settingsNavRef = new NavRefs { Row = setBtn, Icon = setIcon, Label = Ui.T("", 10, p.Sub), Key = "settings" };
        bottom.Children.Add(setBtn);
        Grid.SetRow(bottom, 3);
        grid.Children.Add(bottom);

        SidebarHost.Child = grid;
        UpdateSidebarActive();
    }

    /// <summary>4.6.0 — recolours the existing sidebar rows in place (no rebuild → no flicker, no scroll jump, no duplicate sidebar).</summary>
    public void UpdateSidebarActive()
    {
        var p = Palette.Current;
        foreach (var kv in _navRefs)
        {
            var r = kv.Value;
            bool active = Sh.Workspace == r.Key;
            // 4.7.0 — flat, borderless active pill (no outline frame, no shadow).
            r.Row.Background = active ? SidebarActivePillBrush : p.Transparent;
            r.Row.BorderBrush = p.Transparent;
            r.Row.BorderThickness = new Thickness(0);
            r.Row.BoxShadow = default;
            r.Label.Foreground = active ? p.Text : p.Sub;
            r.Label.FontWeight = active ? FontWeight.SemiBold : FontWeight.Normal;
            RecolorIcon(r.Icon, active ? p.Text : p.Sub);
        }
        if (_settingsNavRef is { } sr)
        {
            bool active = Sh.Workspace == "settings";
            sr.Row.Background = active ? SidebarActivePillBrush : p.Transparent;
            sr.Row.BorderBrush = p.Transparent;
            sr.Row.BorderThickness = new Thickness(0);
            sr.Label.Foreground = active ? p.Text : p.Sub;
            sr.Label.FontWeight = active ? FontWeight.SemiBold : FontWeight.Normal;
            RecolorIcon(sr.Icon, active ? p.Text : p.Sub);
        }
    }

    private static void RecolorIcon(Control icon, IBrush color)
    {
        if (icon is Viewbox { Child: Canvas canvas })
            foreach (var path in canvas.Children.OfType<Avalonia.Controls.Shapes.Path>())
                path.Stroke = color;
    }

    /// <summary>4.6.0 — how many sidebar elements exist in the live visual tree (must always be exactly 1).</summary>
    public int SidebarElementCount
    {
        get
        {
            int n = 0;
            void Walk(Visual v)
            {
                if (v is Control c && (c.Tag as string) == "solar-sidebar") n++;
                foreach (var ch in v.GetVisualChildren()) Walk(ch);
            }
            Walk(this);
            return n;
        }
    }

    /// <summary>4.9.0 — the History page registers each card’s ⋯ button so the floating menu opens at it.</summary>
    public void SetChatMenuAnchor(string chatId, Button anchor) => _chatMenuAnchors[chatId] = anchor;
    public void ClearChatMenuAnchors() => _chatMenuAnchors.Clear();

    /// <summary>4.7.0 — true while the borderless floating chat-options menu is open.</summary>
    public bool ChatMenuOpen => MenuLayer.IsVisible;
    /// <summary>4.7.0 — the floating chat-options menu currently open (Tag "chat-row-menu-popup"), or null.</summary>
    public Control? ChatMenuContent => MenuLayer.IsVisible && MenuLayer.Children.Count > 0 ? MenuLayer.Children[0] : null;

    public void HideChatMenu()
    {
        MenuLayer.IsVisible = false;
        MenuLayer.Children.Clear();
    }

    /// <summary>5.1.0 — true while any floating menu (chat ⋯ menu or Explore category menu) is open.</summary>
    public bool MenuOpen => MenuLayer.IsVisible;
    /// <summary>5.1.0 — the floating menu layer content (canvas holding the backdrop + menu card).</summary>
    public Control? MenuLayerContent => MenuLayer.IsVisible && MenuLayer.Children.Count > 0 ? MenuLayer.Children[0] : null;

    /// <summary>5.1.0 — opens a borderless floating menu anchored under a button. Used by the
    /// Explore page's icon-only category button (reuses the same top-most MenuLayer as the chat
    /// options menu). Clicking the transparent backdrop dismisses it.</summary>
    public void ShowAnchoredMenu(Control anchor, Control menu, double width)
    {
        var canvas = new Canvas();
        var backdrop = new Border { Background = Brushes.Transparent, Width = RootGrid.Bounds.Width, Height = RootGrid.Bounds.Height, Tag = "anchored-menu-backdrop" };
        backdrop.PointerPressed += (_, e) => { HideChatMenu(); e.Handled = true; };
        canvas.Children.Add(backdrop);
        canvas.Children.Add(menu);
        double x = 12, y = 80;
        if (anchor is not null)
        {
            var pt = anchor.TranslatePoint(new Point(0, 0), RootGrid);
            if (pt is not null)
            {
                double maxX = Math.Max(8, RootGrid.Bounds.Width - width - 8);
                x = Math.Clamp(pt.Value.X + anchor.Bounds.Width - width, 8, maxX);
                y = Math.Clamp(pt.Value.Y + anchor.Bounds.Height + 6, 8, Math.Max(8, RootGrid.Bounds.Height - 260));
            }
        }
        Canvas.SetLeft(menu, x);
        Canvas.SetTop(menu, y);
        MenuLayer.Children.Clear();
        MenuLayer.Children.Add(canvas);
        MenuLayer.IsVisible = true;
    }

    /// <summary>5.6.0 — opens a borderless floating menu ABOVE an anchor (used by the Chat composer’s
    /// + features menu, which sits at the bottom-left of the Chat page). The menu is right-aligned
    /// to the anchor’s left edge and floated just above it; the transparent backdrop dismisses it.</summary>
    public void ShowAnchoredMenuAbove(Control anchor, Control menu, double width, double height)
    {
        var canvas = new Canvas();
        var backdrop = new Border { Background = Brushes.Transparent, Width = RootGrid.Bounds.Width, Height = RootGrid.Bounds.Height, Tag = "anchored-menu-backdrop" };
        backdrop.PointerPressed += (_, e) => { HideChatMenu(); e.Handled = true; };
        canvas.Children.Add(backdrop);
        canvas.Children.Add(menu);
        double x = 12, y = 80;
        if (anchor is not null)
        {
            var pt = anchor.TranslatePoint(new Point(0, 0), RootGrid);
            if (pt is not null)
            {
                double maxX = Math.Max(8, RootGrid.Bounds.Width - width - 8);
                x = Math.Clamp(pt.Value.X, 8, maxX);
                y = Math.Max(8, pt.Value.Y - height - 8);
            }
        }
        Canvas.SetLeft(menu, x);
        Canvas.SetTop(menu, y);
        MenuLayer.Children.Clear();
        MenuLayer.Children.Add(canvas);
        MenuLayer.IsVisible = true;
    }

    /// <summary>Opens the ⋯ options menu for a sidebar chat row by chat id (screenshot harness / tests).</summary>
    public bool OpenChatRowMenu(string chatId)
    {
        var c = Sh.Data.Conversations.FirstOrDefault(x => x.Id == chatId);
        if (c is null || !_chatMenuAnchors.TryGetValue(chatId, out var anchor)) return false;
        ShowChatRowMenu(c, anchor);
        return true;
    }

    /// <summary>Opens the ⋯ options menu for a sidebar chat row at its three-dot button.
    /// The menu is a crisp, borderless floating card: Pin / Unpin · Rename · Save / Export · Delete.</summary>
    public void ShowChatRowMenu(Conversation c, Control anchor)
    {
        if (c is null) return;
        var p = Palette.Current;
        var items = new List<(string Key, string Label, string Icon, Action Run, bool Danger)>
        {
            ("pin", c.Pinned ? "Unpin" : "Pin", c.Pinned ? "i-bookmarkBold" : "i-bookmark", () => { c.Pinned = !c.Pinned; Sh.Save(); HideChatMenu(); RefreshHistoryPage(); }, false),
            ("rename", "Rename", "i-pen", () => { HideChatMenu(); PromptModal("Rename chat", c.Title, name => { if (!string.IsNullOrWhiteSpace(name)) { c.Title = name.Trim(); Sh.Save(); RefreshHistoryPage(); RefreshChatHeader(); } }); }, false),
            ("save", "Save / Export", "i-download", () => { HideChatMenu(); ExportChat(c); }, false),
            ("delete", "Delete", "i-trash", () => { HideChatMenu(); Sh.Data.Conversations.Remove(c); if (Sh.Data.ActiveChatId == c.Id) Sh.Data.ActiveChatId = null; Sh.Save(); RefreshHistoryPage(); RefreshChatHeader(); Toast("Chat deleted"); }, true),
        };
        var col = new StackPanel { Orientation = Orientation.Vertical, Spacing = 2 };
        foreach (var it in items)
        {
            var row = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*") };
            row.Children.Add(Ui.Icon(it.Icon, 15, it.Danger ? p.CoralText : p.Sub));
            var lbl = Ui.T(it.Label, 12.5, it.Danger ? p.CoralText : p.Text, FontWeight.Medium, wrap: false);
            lbl.Margin = new Thickness(10, 0, 0, 0);
            Grid.SetColumn(lbl, 1); row.Children.Add(lbl);
            var mi = new Border { CornerRadius = new CornerRadius(10), Padding = new Thickness(10, 7), Background = p.Transparent, Child = row, BorderThickness = new Thickness(0), Tag = "chat-menu-" + it.Key };
            var run = it.Run;
            Ui.OnClick(mi, run, p.Fill);
            col.Children.Add(mi);
        }
        var menu = new Border
        {
            Width = 186, Background = p.Surface, CornerRadius = new CornerRadius(16), Padding = new Thickness(6),
            BorderThickness = new Thickness(0), BorderBrush = p.Transparent, Child = col, Tag = "chat-row-menu-popup",
            BoxShadow = p.Dark ? BoxShadows.Parse("0 12 40 0 #66000000") : BoxShadows.Parse("0 16 44 0 #1A000000"),
        };
        var canvas = new Canvas();
        var backdrop = new Border { Background = Brushes.Transparent, Width = RootGrid.Bounds.Width, Height = RootGrid.Bounds.Height, Tag = "chat-menu-backdrop" };
        backdrop.PointerPressed += (_, e) => { HideChatMenu(); e.Handled = true; };
        canvas.Children.Add(backdrop);
        canvas.Children.Add(menu);
        double x = 12, y = 80;
        if (anchor is not null)
        {
            var pt = anchor.TranslatePoint(new Point(0, 0), RootGrid);
            if (pt is not null)
            {
                double maxX = Math.Max(8, RootGrid.Bounds.Width - 186 - 8);
                x = Math.Clamp(pt.Value.X + anchor.Bounds.Width - 186, 8, maxX);
                y = Math.Clamp(pt.Value.Y + anchor.Bounds.Height + 4, 8, Math.Max(8, RootGrid.Bounds.Height - 190));
            }
        }
        Canvas.SetLeft(menu, x);
        Canvas.SetTop(menu, y);
        MenuLayer.Children.Clear();
        MenuLayer.Children.Add(canvas);
        MenuLayer.IsVisible = true;
    }

    /// <summary>4.7.0 — “Save / Export” from the sidebar ⋯ menu: writes the chat as Markdown to Documents.</summary>
    public string ExportChat(Conversation c)
    {
        try
        {
            var path = ChatHistoryService.Export(c, "md", AppPaths.Documents);
            LastChatExportPath = path;
            Toast("Saved to " + path);
            return path;
        }
        catch (Exception ex)
        {
            Toast("Could not save this chat: " + ex.Message);
            return "";
        }
    }

    private void RefreshChatHeader()
    {
        if (_views.TryGetValue("chat", out var v) && v is ChatView cv) cv.ReloadConversation();
    }

    public void NewChatClicked()
    {
        Sh.NewChat();
        Navigate("chat");
        if (_views.TryGetValue("chat", out var v) && v is ChatView cv) cv.ReloadConversation();
        RefreshHistoryPage();
        Toast(Sh.Anonymous ? "Anonymous chat cleared" : "New chat ready");
    }

    public void OpenConversation(string id)
    {
        if (Sh.Anonymous) { Toast("Turn off Anonymous mode to open saved chats"); return; }
        Sh.Data.ActiveChatId = id;
        // 4.7.0 — opening a chat NEVER bumps UpdatedAt and never re-sorts the History page:
        // the clicked chat stays exactly where it is; only its highlight changes.
        Sh.Save();
        Navigate("chat");
        if (_views.TryGetValue("chat", out var cv) && cv is ChatView chatView) chatView.ReloadConversation();
        RefreshHistoryPage();
        RefreshTopBar();
    }

    /* ------------------------------------------------------------------ navigation */

    public void Navigate(string ws, bool force = false)
    {
        if (MenuLayer.IsVisible) HideChatMenu();
        // 5.1.0 — News became Explore: route "explore" (the legacy "news" route / saved workspace is
        // an alias that resolves to Explore). History is a full workspace page of its own.
        ws = NormalizeRoute(ws);
        if (!Workspaces.Any(w => w.Key == ws) && !SidebarSections.Any(w => w.Key == ws)) ws = "chat";
        bool changed = Sh.Workspace != ws;
        Sh.Workspace = ws;
        // 5.7.0 — the sidebar rail, gutter, top bar and workspace host follow the active page canvas.
        ApplySidebarSurface();
        if (!_views.TryGetValue(ws, out var view) || force)
        {
            view = ws switch
            {
                "chat" => new ChatView(this),
                "explore" => new ExploreView(this),
                "ideas" => new IdeasView(this),
                "tasks" => new TasksView(this),
                "history" => new HistoryView(this),
                "settings" => new SettingsView(this),
                _ => new ChatView(this),
            };
            _views[ws] = view;
        }
        _currentView = view;
        WorkspaceHost.Child = view;
        // 5.5.0 — crisp spring-eased page-enter (critically-damped spring curve, 340 ms): soft
        // opacity 0 → 1 + subtle 10 px vertical settle on tab switch, never jittery; the transform
        // is removed once settled so the page stays completely static. No hover movement anywhere.
        _pageTransitions.Play(view, ws);
        RefreshTopBar();
        UpdateSidebarActive();
        view.OnShown();
    }

    public WorkspaceView? CurrentView => _currentView;

    public T? ViewAs<T>(string key) where T : WorkspaceView
        => _views.TryGetValue(key, out var v) ? v as T : null;

    public void RefreshTopBar()
    {
        BuildTopBar();
    }

    // The right-side inspector, status bar and usage card were removed in 4.0.0 (clean Android-beauty layout, no quota).
    public void RefreshInspector() { }
    public void OpenInspector() { }
    public void RefreshUsageCard() { }
    public void RefreshStatus() { }

    public void OpenSettingsPage(string pageKey)
    {
        if (!_views.TryGetValue("settings", out var v) || v is not SettingsView sv)
        {
            Navigate("settings");
            sv = _views["settings"] as SettingsView;
        }
        if (Sh.Workspace != "settings") Navigate("settings");
        sv?.OpenPage(pageKey);
    }

    /* ------------------------------------------------------------------ launch motion logo splash (5.4.0) */

    private LaunchLogoOverlay? _launchLogo;
    private bool _closing;

    /// <summary>5.4.0 — the launch motion logo overlay instance (null when AutoPlay skipped it).</summary>
    public LaunchLogoOverlay? LaunchLogo => _launchLogo;
    /// <summary>5.4.0 — bound in XAML: the top-most layer hosting the launch splash.</summary>
    public Grid LaunchLogoHostLayer => LaunchLogoLayer;
    /// <summary>5.4.0 — true while the launch splash is covering the window.</summary>
    public bool LaunchLogoVisible => LaunchLogoLayer.IsVisible && LaunchLogoLayer.Children.Count > 0 && _launchLogo is { IsDismissed: false };

    /// <summary>
    /// 5.4.0 — shows the native launch motion logo on its top-most layer. With <paramref name="paused"/>
    /// true the timeline is not started (deterministic frame capture via <see cref="ShowLaunchLogoFrame"/>).
    /// </summary>
    public void StartLaunchLogo(bool paused = false)
    {
        try
        {
            var overlay = new LaunchLogoOverlay();
            _launchLogo = overlay;
            overlay.Finished += OnLaunchLogoFinished;
            LaunchLogoLayer.Background = Brushes.Transparent;
            LaunchLogoLayer.Children.Clear();
            LaunchLogoLayer.Children.Add(overlay);
            LaunchLogoLayer.IsVisible = true;
            LaunchLogoLayer.IsHitTestVisible = true;
            if (!paused) overlay.Play();
        }
        catch (Exception ex) { CrashLog.Write("MainWindow.StartLaunchLogo", ex); }
    }

    /// <summary>5.4.0 — deterministic frame hook for tests / screenshots: t ∈ [0..1].</summary>
    public LaunchLogoOverlay? ShowLaunchLogoFrame(double t)
    {
        if (_launchLogo is null || LaunchLogoLayer.Children.Count == 0 || _launchLogo.IsDismissed) StartLaunchLogo(paused: true);
        if (_launchLogo is null) return null;
        _launchLogo.Pause(); // deterministic frame: the real-time timer must not overwrite the requested t
        LaunchLogoLayer.IsVisible = true;
        _launchLogo.SetAnimationProgress(t);
        return _launchLogo;
    }

    /// <summary>5.4.0 — dismisses the splash now (isVisible=false, isHitTestVisible=false, then hand over).</summary>
    public void DismissLaunchLogo() => _launchLogo?.Dismiss();

    private void OnLaunchLogoFinished()
    {
        if (_closing) return;
        try
        {
            LaunchLogoLayer.IsVisible = false;
            LaunchLogoLayer.IsHitTestVisible = false;
            LaunchLogoLayer.Children.Clear();
        }
        catch (Exception ex) { CrashLog.Write("MainWindow.OnLaunchLogoFinished", ex); }
        // First launch: the splash hands over directly into the Welcome screen. Later launches
        // simply reveal the workspace (Chat) that was already behind the fading splash.
        try { StartFirstLaunchWelcomeIfNeeded(); }
        catch (Exception ex) { CrashLog.Write("MainWindow.StartFirstLaunchWelcomeIfNeeded", ex); }
    }

    /* ------------------------------------------------------------------ first-launch Welcome screen (4.9.0) */

    private WelcomeOverlay? _welcomeOverlay;

    /// <summary>The Welcome overlay currently on screen (null when not showing).</summary>
    public WelcomeOverlay? Welcome => _welcomeOverlay;
    /// <summary>True while the first-launch / replay Welcome screen covers the window.</summary>
    public bool WelcomeVisible => WelcomeLayer.IsVisible && _welcomeOverlay is not null;
    /// <summary>Bound in XAML: the top-most layer that hosts the Welcome screen overlay.</summary>
    public Grid WelcomeHostLayer => WelcomeLayer;
    public string? LastWelcomeDismissReason { get; private set; }

    /// <summary>Shows the Welcome screen automatically only on the first launch (HasSeenWelcome == false).</summary>
    private void StartFirstLaunchWelcomeIfNeeded()
    {
        if (Sh.Settings.HasSeenWelcome) return;
        if (_welcomeOverlay is not null) return;
        ShowWelcome(firstLaunch: true);
    }

    /// <summary>Shows the edge-to-edge native Android-style Welcome screen (4 steps: Meet Solar →
    /// Built for Windows 11 → Smart, fast &amp; real → Private &amp; yours).</summary>
    public void ShowWelcome(bool firstLaunch)
    {
        if (_welcomeOverlay is not null) return;
        try
        {
            var p = Palette.Current;
            var overlay = new WelcomeOverlay(this, firstLaunch);
            overlay.DismissRequested += OnWelcomeDismissRequested;
            _welcomeOverlay = overlay;
            WelcomeLayer.Background = overlay.Background;
            WelcomeLayer.Opacity = 1;
            WelcomeLayer.Children.Clear();
            WelcomeLayer.Children.Add(overlay);
            WelcomeLayer.IsVisible = true;
            SolarAnimations.FadeIn(WelcomeLayer, 260);
        }
        catch (Exception ex)
        {
            // 4.5.2 — building the welcome overlay must never throw out of MainWindow's
            // construction or out of Settings → Show welcome screen.
            CrashLog.Write("MainWindow.ShowWelcome", ex);
            try { _welcomeOverlay = null; WelcomeLayer.Children.Clear(); WelcomeLayer.IsVisible = false; WelcomeLayer.Opacity = 1; } catch (Exception) { }
        }
    }

    /// <summary>Settings → About Solar: shows the Welcome screen on demand without touching app data.</summary>
    public void ReplayWelcome() => ShowWelcome(firstLaunch: false);

    /// <summary>Dismisses the Welcome screen immediately (Get started / Close); used by tests and the shot harness.</summary>
    public void DismissWelcome(string reason = "get-started") => _welcomeOverlay?.RequestDismiss(reason);

    private void OnWelcomeDismissRequested(string reason)
    {
        var overlay = _welcomeOverlay;
        if (overlay is null) return;
        LastWelcomeDismissReason = reason;
        bool first = overlay.FirstLaunch;
        if (first && !Sh.Settings.HasSeenWelcome)
        {
            Sh.Settings.HasSeenWelcome = true;
            Sh.Save();
        }
        void Finish()
        {
            if (!ReferenceEquals(_welcomeOverlay, overlay)) return;
            overlay.MarkClosed();
            _welcomeOverlay = null;
            WelcomeLayer.IsVisible = false;
            WelcomeLayer.Children.Clear();
            WelcomeLayer.Opacity = 1;
            if (!first) return;
            // First launch lands on the clean, empty Chat screen.
            Sh.NewChat();
            Navigate("chat");
            if (_views.TryGetValue("chat", out var v) && v is ChatView cv) cv.ReloadConversation();
            RefreshHistoryPage();
        }
        if (SolarAnimations.Enabled) SolarAnimations.FadeOut(WelcomeLayer, 240, Finish);
        else Finish();
    }

    /* ------------------------------------------------------------------ dedicated owned BrowserWindow (5.3.0) */

    /// <summary>5.3.0 — the active BrowserView inside the owned BrowserWindow (null while closed).</summary>
    public BrowserView? Browser => _browserWindow?.View;

    /// <summary>Creates (or reuses) the owned Windows 11 BrowserWindow: Show(this) → stays grouped with Solar,
    /// centers over it, minimizes/closes with it. Never spawns duplicates.</summary>
    private BrowserWindow EnsureBrowserWindow()
    {
        if (_browserWindow is not null)
        {
            try { if (_browserWindow.IsVisible) { _browserWindow.Activate(); return _browserWindow; } } catch (Exception) { }
        }
        var bw = new BrowserWindow(this);
        bw.Closed += (_, _) => { if (ReferenceEquals(_browserWindow, bw)) _browserWindow = null; };
        _browserWindow = bw;
        try
        {
            bw.Show(this);
        }
        catch (Exception)
        {
            try { bw.Show(); }
            catch (Exception) { if (ReferenceEquals(_browserWindow, bw)) _browserWindow = null; throw; }
        }
        return bw;
    }

    /// <summary>6.0.0 — opens a Coding Studio project's bundled single-file preview in the Solar
    /// Browser window (new tab). On Windows WebView2 renders the real page from the file:// URI;
    /// elsewhere the native reader shows the preview outline.</summary>
    public void OpenCodingPreviewInBrowser(CodingProject project)
    {
        _ = OpenCodingPreviewInBrowserAsync(project);
    }

    private async Task OpenCodingPreviewInBrowserAsync(CodingProject project)
    {
        try
        {
            if (project is null) return;
            // 6.0.0 — bundle, outline and preview.html disk write run on a background thread.
            var snapshot = CodingEngine.Snapshot(project);
            var (path, title, text) = await Task.Run(() =>
            {
                var html = CodingEngine.BuildPreviewHtml(snapshot);
                var dir = CodingEngine.ProjectDir(snapshot.Id);
                Directory.CreateDirectory(dir);
                var p = Path.Combine(dir, "preview.html");
                File.WriteAllText(p, html, new System.Text.UTF8Encoding(false));
                var outline = CodingEngine.PreviewOutline(snapshot);
                return (p, snapshot.Title + " — Preview", outline.Title + "\n" + string.Join("\n", outline.Outline) + "\n" + outline.Stats);
            });
            var bw = EnsureBrowserWindow();
            bw.OpenLocalPreview(path, title, text);
        }
        catch (Exception ex) { CrashLog.Write("MainWindow.OpenCodingPreviewInBrowser", ex); }
    }

    /// <summary>5.3.0 — opens a URL in the owned BrowserWindow, enforcing Settings → Browser policy
    /// (Strict HTTPS, safe browsing, blocklist/allowlist, Open URLs Off). Ask is bypassed for a direct
    /// user click. When “Open links in Solar Browser window” is off on Windows, opens the default browser instead.</summary>
    public void OpenBrowser(string url)
    {
        try
        {
            var raw = (url ?? "").Trim();
            var policy = BrowserControlService.CheckUrl(Sh.Settings, raw, BrowserControlService.PermOpenLinks, force: true);
            if (policy.IsBlocked)
            {
                Sh.LogBrowser(BrowserControlService.ActOpenUrl, policy.Url.Length > 0 ? policy.Url : raw, BrowserControlService.Blocked, policy.Reason);
                EnsureBrowserWindow().View.ShowBlockedPage(policy.Url.Length > 0 ? policy.Url : raw, policy.Reason);
                return;
            }
            var target = policy.Url;
            if (!Sh.Settings.BrowserOpenLinksInSolar && (OperatingSystem.IsWindows() || OperatingSystem.IsMacOS() || OperatingSystem.IsLinux()))
            {
                BrowserView.OpenExternalUrl(target);
                return;
            }
            EnsureBrowserWindow().View.Open(target);
        }
        catch (Exception ex)
        {
            // 4.5.2 — a browser window that cannot be built must never crash Solar.
            CrashLog.Write("MainWindow.OpenBrowser", ex);
        }
    }

    /// <summary>4.6.0 — opens an official website link directly in the Solar BrowserWindow (News cards,
    /// chat sources) with no intermediate prompt, panel or summary text.</summary>
    public void OpenBrowserOfficial(string url)
    {
        try
        {
            var raw = (url ?? "").Trim();
            var policy = BrowserControlService.CheckUrl(Sh.Settings, raw, BrowserControlService.PermOpenLinks, force: true);
            if (policy.IsBlocked)
            {
                Sh.LogBrowser(BrowserControlService.ActOpenUrl, policy.Url.Length > 0 ? policy.Url : raw, BrowserControlService.Blocked, policy.Reason);
                EnsureBrowserWindow().View.ShowBlockedPage(policy.Url.Length > 0 ? policy.Url : raw, policy.Reason);
                return;
            }
            var target = policy.Url;
            if (!Sh.Settings.BrowserOpenLinksInSolar && (OperatingSystem.IsWindows() || OperatingSystem.IsMacOS() || OperatingSystem.IsLinux()))
            {
                BrowserView.OpenExternalUrl(target);
                return;
            }
            EnsureBrowserWindow().View.OpenOfficial(target);
        }
        catch (Exception ex)
        {
            CrashLog.Write("MainWindow.OpenBrowserOfficial", ex);
        }
    }

    /// <summary>5.3.0 — opens a URL on behalf of the Browser Control System / AI Agent (policy already
    /// enforced by BrowserControlService; opens directly in the Solar Browser window without the manual
    /// address-bar confirmation prompt).</summary>
    public void OpenBrowserFromControl(string url)
    {
        try
        {
            var raw = (url ?? "").Trim();
            var policy = BrowserControlService.CheckUrl(Sh.Settings, raw, BrowserControlService.PermOpenLinks, force: true);
            if (policy.IsBlocked)
            {
                Sh.LogBrowser(BrowserControlService.ActOpenUrl, policy.Url.Length > 0 ? policy.Url : raw, BrowserControlService.Blocked, policy.Reason);
                EnsureBrowserWindow().View.ShowBlockedPage(policy.Url.Length > 0 ? policy.Url : raw, policy.Reason);
                return;
            }
            EnsureBrowserWindow().View.OpenOfficial(policy.Url);
        }
        catch (Exception ex) { CrashLog.Write("MainWindow.OpenBrowserFromControl", ex); }
    }

    /// <summary>Opens the Solar BrowserWindow with an already-parsed page (screenshot harness and tests).</summary>
    public void OpenBrowserPreview(BrowserPage page)
    {
        var bw = EnsureBrowserWindow();
        bw.View.ResetForNew();
        bw.View.ShowSeededPage(page);
    }

    public void CloseBrowser()
    {
        var bw = _browserWindow;
        _browserWindow = null;
        if (bw is null) { try { BrowserLayer.IsVisible = false; } catch (Exception) { } return; }
        try { bw.View.OnHidden(); } catch (Exception) { }
        try { bw.Close(); } catch (Exception) { }
        try { BrowserLayer.IsVisible = false; } catch (Exception) { }
    }

    /* ------------------------------------------------------------------ Windows 11 Snap Layouts */

    /// <summary>
    /// 4.2.0 — installs the Win32 window-procedure hook once, on Windows only:
    ///  • WM_NCHITTEST → HTMAXBUTTON when the cursor is over Solar's custom Maximize/Restore button,
    ///    so Windows 11 natively shows the Snap Layouts flyout on hover and routes the click to us.
    ///  • WM_NCLBUTTONDOWN / WM_NCLBUTTONUP (HTMAXBUTTON) → toggle Maximize/Restore smoothly.
    ///  • WM_GETMINMAXINFO → clamp the maximized bounds to the monitor work area so Solar never
    ///    covers the Windows taskbar or clips off a screen edge (multi-monitor and DPI aware).
    /// </summary>
    private void InstallSnapLayoutHook()
    {
        if (!OperatingSystem.IsWindows() || _snapHooked) return;
        try
        {
            Win32Properties.AddWndProcHookCallback(this, SnapWndProc);
            _snapHooked = true;
        }
        catch (Exception) { }
    }

    /// <summary>The Maximize/Restore button's rectangle in Windows screen pixels (null when not laid out yet).</summary>
    public SnapRect? MaxButtonScreenRect()
    {
        var btn = MaximizeButton;
        if (btn is null || !btn.IsVisible || btn.Bounds.Width <= 0 || btn.Bounds.Height <= 0) return null;
        var tl = btn.TranslatePoint(new Point(0, 0), this);
        var br = btn.TranslatePoint(new Point(btn.Bounds.Width, btn.Bounds.Height), this);
        if (tl is null || br is null) return null;
        try
        {
            if (this is IRenderRoot root)
            {
                var p1 = root.PointToScreen(tl.Value);
                var p2 = root.PointToScreen(br.Value);
                return new SnapRect(p1.X, p1.Y, p2.X, p2.Y);
            }
        }
        catch (Exception) { }
        return null;
    }

    /// <summary>Win32 window-procedure hook wired through Win32Properties.AddWndProcHookCallback.</summary>
    private IntPtr SnapWndProc(IntPtr hWnd, uint msg, IntPtr wParam, IntPtr lParam, ref bool handled)
    {
        try
        {
            switch (msg)
            {
                case SnapLayout.WM_NCHITTEST:
                {
                    // 4.6.0 — the full Windows 11 non-client hit test: the 8 resize edges, the
                    // maximize/restore button (HTMAXBUTTON → Snap Layouts flyout), the interactive
                    // caption buttons (HTCLIENT) and the draggable title-bar strip (HTCAPTION).
                    if (WindowState == WindowState.FullScreen) break;
                    var winRect = WindowScreenRect(hWnd);
                    if (!winRect.IsValid) break;
                    var maxRect = MaxButtonScreenRect() ?? default;
                    var captionRect = ScreenRectOf(TopBarHost) ?? default;
                    var clientRects = new List<SnapRect>(4);
                    foreach (var b in new[] { AnonymousButton, MinimizeButton, CloseButton })
                    {
                        var r = ScreenRectOf(b);
                        if (r is not null) clientRects.Add(r.Value);
                    }
                    int hit = SnapLayout.NcHitTest(lParam.ToInt64(), winRect, maxRect, captionRect, clientRects,
                        OperatingSystem.IsWindows(), WindowState == WindowState.FullScreen, WindowState == WindowState.Maximized, CanResize);
                    if (hit != 0)
                    {
                        handled = true;
                        return (IntPtr)hit;
                    }
                    break;
                }
                case SnapLayout.WM_NCLBUTTONDOWN:
                {
                    if (wParam.ToInt64() == SnapLayout.HTMAXBUTTON)
                    {
                        _maxButtonPressed = true;
                        handled = true;
                        return IntPtr.Zero;
                    }
                    break;
                }
                case SnapLayout.WM_NCLBUTTONUP:
                {
                    if (wParam.ToInt64() == SnapLayout.HTMAXBUTTON)
                    {
                        bool pressed = _maxButtonPressed;
                        _maxButtonPressed = false;
                        handled = true;
                        if (pressed) ToggleMaximize();
                        return IntPtr.Zero;
                    }
                    break;
                }
                case SnapLayout.WM_NCLBUTTONDBLCLK:
                {
                    // The first down/up pair already toggled Maximize/Restore — swallow the double-click part.
                    if (wParam.ToInt64() == SnapLayout.HTMAXBUTTON) { handled = true; return IntPtr.Zero; }
                    break;
                }
                case SnapLayout.WM_GETMINMAXINFO:
                {
                    if (ApplyMaximizedWorkArea(hWnd, lParam)) handled = true;
                    break;
                }
            }
        }
        catch (Exception) { }
        return IntPtr.Zero;
    }

    /// <summary>4.6.0 — a control's on-screen rectangle in physical pixels (null when not laid out).</summary>
    private SnapRect? ScreenRectOf(Control? c)
    {
        if (c is null || !c.IsVisible || c.Bounds.Width <= 0 || c.Bounds.Height <= 0) return null;
        var tl = c.TranslatePoint(new Point(0, 0), this);
        var br = c.TranslatePoint(new Point(c.Bounds.Width, c.Bounds.Height), this);
        if (tl is null || br is null) return null;
        try
        {
            if (this is IRenderRoot root)
            {
                var p1 = root.PointToScreen(tl.Value);
                var p2 = root.PointToScreen(br.Value);
                return new SnapRect(Math.Min(p1.X, p2.X), Math.Min(p1.Y, p2.Y), Math.Max(p1.X, p2.X), Math.Max(p1.Y, p2.Y));
            }
        }
        catch (Exception) { }
        return null;
    }

    /// <summary>4.6.0 — the real Win32 window rectangle in physical screen pixels (for WM_NCHITTEST).</summary>
    private static SnapRect WindowScreenRect(IntPtr hWnd)
    {
        if (!OperatingSystem.IsWindows() || hWnd == IntPtr.Zero) return default;
        try
        {
            if (GetWindowRect(hWnd, out var r)) return new SnapRect(r.Left, r.Top, r.Right, r.Bottom);
        }
        catch (Exception) { }
        return default;
    }

    /* ------------------------------------------------------------------ Windows 11 DWM frame (4.6.0) */

    /// <summary>
    /// 4.6.0 — Microsoft-supported Windows 11 frame integration through DWM: rounded window corners
    /// (DWMWA_WINDOW_CORNER_PREFERENCE = 2), the native drop shadow / non-client rendering, the
    /// immersive dark/light border, and a standard WS_THICKFRAME | WS_CAPTION window style so
    /// Aero Snap, Win+Arrow, Alt+Tab, taskbar minimize/restore and all 8 resize edges work natively.
    /// Safe no-op on other platforms and guarded against older Windows builds.
    /// </summary>
    private void ApplyWin11Chrome()
    {
        if (!OperatingSystem.IsWindows()) return;
        try
        {
            var hwnd = TryGetPlatformHandle()?.Handle ?? IntPtr.Zero;
            if (hwnd == IntPtr.Zero) return;
            int pref = 2; // DWMWCP_ROUND
            _ = DwmSetWindowAttribute(hwnd, 33 /* DWMWA_WINDOW_CORNER_PREFERENCE */, ref pref, sizeof(int));
            int dark = Palette.Current.Dark ? 1 : 0;
            _ = DwmSetWindowAttribute(hwnd, 20 /* DWMWA_USE_IMMERSIVE_DARK_MODE */, ref dark, sizeof(int));
            int ncr = 1; // DWMNCRP_ENABLED — keep the native drop shadow
            _ = DwmSetWindowAttribute(hwnd, 2 /* DWMWA_NCRENDERING_POLICY */, ref ncr, sizeof(int));
            // Make sure the window really carries the standard resizable frame (never WS_POPUP).
            long style = GetWindowLongPtrW(hwnd, GWL_STYLE).ToInt64();
            long want = (style | WS_CAPTION | WS_THICKFRAME | WS_SYSMENU | WS_MINIMIZEBOX | WS_MAXIMIZEBOX) & ~(long)WS_POPUP;
            if (want != style)
            {
                _ = SetWindowLongPtrW(hwnd, GWL_STYLE, new IntPtr(want));
                _ = SetWindowPos(hwnd, IntPtr.Zero, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_FRAMECHANGED | SWP_NOACTIVATE);
            }
        }
        catch (Exception) { }
    }

    private const int GWL_STYLE = -16;
    private const long WS_POPUP = 0x80000000L;
    private const long WS_THICKFRAME = 0x00040000L;
    private const long WS_CAPTION = 0x00C00000L;
    private const long WS_SYSMENU = 0x00080000L;
    private const long WS_MINIMIZEBOX = 0x00020000L;
    private const long WS_MAXIMIZEBOX = 0x00010000L;
    private const uint SWP_NOSIZE = 0x0001, SWP_NOMOVE = 0x0002, SWP_NOZORDER = 0x0004, SWP_NOACTIVATE = 0x0010, SWP_FRAMECHANGED = 0x0020;

    [DllImport("user32.dll")] private static extern bool GetWindowRect(IntPtr hWnd, out RECT lpRect);
    [DllImport("dwmapi.dll")] private static extern int DwmSetWindowAttribute(IntPtr hwnd, int attribute, ref int value, int size);
    [DllImport("user32.dll", EntryPoint = "GetWindowLongPtrW")] private static extern IntPtr GetWindowLongPtrW(IntPtr hWnd, int nIndex);
    [DllImport("user32.dll", EntryPoint = "SetWindowLongPtrW")] private static extern IntPtr SetWindowLongPtrW(IntPtr hWnd, int nIndex, IntPtr dwNewLong);
    [DllImport("user32.dll")] private static extern bool SetWindowPos(IntPtr hWnd, IntPtr hWndInsertAfter, int X, int Y, int cx, int cy, uint uFlags);

    /// <summary>Writes ptMaxPosition / ptMaxSize from the monitor's work area (SnapLayout.MaximizedBounds).</summary>
    private static bool ApplyMaximizedWorkArea(IntPtr hWnd, IntPtr lParam)
    {
        if (!OperatingSystem.IsWindows() || hWnd == IntPtr.Zero || lParam == IntPtr.Zero) return false;
        var monitor = MonitorFromWindow(hWnd, MONITOR_DEFAULTTONEAREST);
        if (monitor == IntPtr.Zero) return false;
        var info = new MONITORINFO { cbSize = Marshal.SizeOf<MONITORINFO>() };
        if (!GetMonitorInfoW(monitor, ref info)) return false;
        var monitorRect = new SnapRect(info.rcMonitor.Left, info.rcMonitor.Top, info.rcMonitor.Right, info.rcMonitor.Bottom);
        var workRect = new SnapRect(info.rcWork.Left, info.rcWork.Top, info.rcWork.Right, info.rcWork.Bottom);
        var (x, y, w, h) = SnapLayout.MaximizedBounds(monitorRect, workRect);
        if (w <= 0 || h <= 0) return false;
        var mmi = Marshal.PtrToStructure<MINMAXINFO>(lParam);
        mmi.ptMaxPosition.X = x;
        mmi.ptMaxPosition.Y = y;
        mmi.ptMaxSize.X = w;
        mmi.ptMaxSize.Y = h;
        Marshal.StructureToPtr(mmi, lParam, false);
        return true;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct POINT { public int X; public int Y; }

    [StructLayout(LayoutKind.Sequential)]
    private struct RECT { public int Left; public int Top; public int Right; public int Bottom; }

    [StructLayout(LayoutKind.Sequential)]
    private struct MINMAXINFO
    {
        public POINT ptReserved;
        public POINT ptMaxSize;
        public POINT ptMaxPosition;
        public POINT ptMinTrackSize;
        public POINT ptMaxTrackSize;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct MONITORINFO
    {
        public int cbSize;
        public RECT rcMonitor;
        public RECT rcWork;
        public uint dwFlags;
    }

    private const uint MONITOR_DEFAULTTONEAREST = 0x00000002;

    [DllImport("user32.dll")]
    private static extern IntPtr MonitorFromWindow(IntPtr hwnd, uint dwFlags);

    [DllImport("user32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    private static extern bool GetMonitorInfoW(IntPtr hMonitor, ref MONITORINFO lpmi);

    /* ------------------------------------------------------------------ modal layer */

    public void ShowModal(Control content, double width = 620, double? height = null, bool sheet = false, bool dismissable = true)
    {
        if (MenuLayer.IsVisible) HideChatMenu();
        var p = Palette.Current;
        ModalLayer.IsVisible = true;
        ModalLayer.Children.Clear();
        var root = new Grid();
        var backdrop = new Border { Background = sheet ? new SolidColorBrush(Color.FromArgb(60, 0, 0, 0)) : p.Backdrop };
        if (dismissable)
        {
            backdrop.PointerPressed += (_, e) =>
            {
                if (e.Source == backdrop) CloseModal();
            };
        }
        root.Children.Add(backdrop);
        SolarAnimations.FadeIn(backdrop, 180);
        var card = new Border
        {
            Background = p.Surface,
            CornerRadius = new CornerRadius(34),
            Width = width,
            Padding = new Thickness(24),
            HorizontalAlignment = HorizontalAlignment.Center,
            VerticalAlignment = sheet ? VerticalAlignment.Bottom : VerticalAlignment.Center,
            Margin = sheet ? new Thickness(0, 0, 0, 24) : new Thickness(0),
            // 4.7.0 — borderless floating card (no gray outline frame).
            BorderBrush = p.Transparent,
            BorderThickness = new Thickness(0),
            BoxShadow = BoxShadows.Parse(p.Dark ? "0 18 60 0 #66000000" : "0 24 70 0 #1F000000"),
        };
        if (height is not null)
        {
            card.MaxHeight = height.Value;
            card.Child = new ScrollViewer { Content = content, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled };
        }
        else card.Child = content;
        root.Children.Add(card);
        ModalLayer.Children.Add(root);
        SolarAnimations.PopIn(card, 300);
    }

    public void CloseModal()
    {
        ModalLayer.IsVisible = false;
        ModalLayer.Children.Clear();
    }

    public bool ModalOpen => ModalLayer.IsVisible;
    /// <summary>The current modal root (tests / diagnostics).</summary>
    public Control? ModalContent => ModalLayer.IsVisible && ModalLayer.Children.Count > 0 ? ModalLayer.Children[0] : null;

    /// <summary>4.1.0 — the floating capsule toast banners were removed: the UI stays calm and silent.</summary>
    public void ClearToast()
    {
    }

    /// <summary>Kept as a silent no-op so no call site can ever pop a capsule notification again.</summary>
    public void Toast(string message)
    {
    }

    /* ------------------------------------------------------------------ command palette */

    public void ShowCommandPalette()
    {
        var p = Palette.Current;
        var actions = new List<(string Title, string Sub, string Icon, Action Run)>();
        foreach (var w in Workspaces)
            actions.Add((w.Label, $"Go to {w.Label}", w.Icon, () => Navigate(w.Key)));
        actions.Add(("New chat", "Start a fresh conversation", "i-chatPlus", NewChatClicked));
        actions.Add(("Open a link", "Browse a web page inside Solar", "i-globe", () => PromptModal("Open a link", "", url => { if (!string.IsNullOrWhiteSpace(url)) OpenBrowser(url); }, placeholder: "example.com")));
        actions.Add(("Toggle Anonymous mode", "Private chat — nothing saved", "i-ghost", Sh.ToggleAnonymous));
        actions.Add(("Switch theme", "Light ↔ Dark", p.Dark ? "i-sun" : "i-moon", ToggleTheme));
        actions.Add(("New task", "Add a task in Tasks", "i-tabTasks", () => { Navigate("tasks"); if (_views["tasks"] is TasksView tv) tv.FocusNewTask(); }));
        actions.Add(("Chat History", "View, edit, delete or save saved chats", "i-history", () => { Navigate("settings"); OpenSettingsPage("history"); }));
        actions.Add(("Lock Solar", "Show the App Lock PIN screen", "i-lock", () => { CloseModal(); if (!string.IsNullOrEmpty(Sh.Settings.PinHash)) ShowLockScreen(); else { Navigate("settings"); OpenSettingsPage("privacy"); } }));

        var search = Ui.Input("Search or jump to…");
        search.FontSize = 15;
        var listPanel = new StackPanel { Orientation = Orientation.Vertical, Spacing = 2 };
        var col = Ui.Col(12);
        col.Children.Add(Ui.T("Command palette", 13, p.Sub, FontWeight.SemiBold, wrap: false));
        var sg = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*") };
        sg.Children.Add(Ui.Icon("i-search", 17, p.Sub));
        search.Margin = new Thickness(8, 0, 0, 0);
        Grid.SetColumn(search, 1); sg.Children.Add(search);
        var shell = Ui.InputShell(sg, radius: 18, padX: 14, padY: 4, bg: p.Fill, border: p.Fill);
        col.Children.Add(shell);
        var sv = new ScrollViewer { Content = listPanel, MaxHeight = 380, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled };
        col.Children.Add(sv);

        void Render()
        {
            var q = (search.Text ?? "").Trim();
            listPanel.Children.Clear();
            var filtered = actions.Where(a => q.Length == 0 || (a.Title + " " + a.Sub).Contains(q, StringComparison.OrdinalIgnoreCase)).Take(12).ToList();
            if (filtered.Count == 0) { var e = Ui.T("No matching commands", 13, p.Faint); e.Margin = new Thickness(8, 10); listPanel.Children.Add(e); return; }
            foreach (var a in filtered)
            {
                var row = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*") };
                var icBox = new Border { Background = p.Fill, CornerRadius = new CornerRadius(12), Width = 34, Height = 34, Child = Ui.Icon(a.Icon, 17, p.Text) };
                row.Children.Add(icBox);
                var texts = Ui.Col(1, Ui.T(a.Title, 13.5, p.Text, FontWeight.SemiBold, wrap: false), Ui.T(a.Sub, 11.5, p.Faint, wrap: false));
                texts.Margin = new Thickness(10, 0, 0, 0);
                Grid.SetColumn(texts, 1); row.Children.Add(texts);
                var item = new Border { CornerRadius = new CornerRadius(16), Padding = new Thickness(8), Child = row };
                var act = a.Run;
                Ui.OnClick(item, () => { CloseModal(); act(); }, p.Fill);
                listPanel.Children.Add(item);
            }
        }
        search.TextChanged += (_, _) => Render();
        search.KeyDown += (_, e) =>
        {
            if (e.Key == Key.Enter)
            {
                var q = (search.Text ?? "").Trim();
                var first = actions.FirstOrDefault(a => q.Length == 0 || (a.Title + " " + a.Sub).Contains(q, StringComparison.OrdinalIgnoreCase));
                if (first.Run is not null) { CloseModal(); first.Run(); }
                e.Handled = true;
            }
        };
        Render();
        ShowModal(col, width: 540);
        Dispatcher.UIThread.Post(() => { try { search.Focus(); } catch (Exception) { } }, DispatcherPriority.Input);
    }

    /* ------------------------------------------------------------------ history overlay */

    public void ShowHistoryOverlay()
    {
        var p = Palette.Current;
        var col = Ui.Col(12);
        var head = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        head.Children.Add(Ui.T("Chat history", 22, p.Text, FontWeight.Bold, brand: true, wrap: false));
        var add = Ui.Btn("New chat", () => { CloseModal(); NewChatClicked(); }, primary: true, icon: "i-chatPlus", padX: 14, padY: 8, radius: 18, size: 12.5);
        Grid.SetColumn(add, 1); head.Children.Add(add);
        col.Children.Add(head);
        var search = Ui.Input("Search chats");
        var shell = Ui.InputShell(search, radius: 18, padX: 14, padY: 4, bg: p.Fill, border: p.Fill);
        col.Children.Add(shell);
        var list = new StackPanel { Orientation = Orientation.Vertical, Spacing = 6 };
        void Render()
        {
            list.Children.Clear();
            var q = (search.Text ?? "").Trim();
            var chats = Sh.Data.Conversations.OrderByDescending(c => c.Pinned).ThenByDescending(c => c.UpdatedAt)
                .Where(c => q.Length == 0 || (c.Title ?? "").Contains(q, StringComparison.OrdinalIgnoreCase)).ToList();
            if (chats.Count == 0) { var e = Ui.T("No saved chats yet.", 13, p.Faint); e.Margin = new Thickness(6, 8); list.Children.Add(e); return; }
            foreach (var c in chats)
            {
                var row = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
                var texts = Ui.Col(2,
                    Ui.T(c.Title, 13.5, p.Text, FontWeight.SemiBold, wrap: false),
                    Ui.T(TextUtil.TimeAgo(c.UpdatedAt), 11.5, p.Faint, wrap: false));
                row.Children.Add(texts);
                var btns = Ui.Row(4);
                var id = c.Id;
                btns.Children.Add(Ui.IconBtn("i-bookmark", () => { c.Pinned = !c.Pinned; Sh.Save(); Render(); RefreshSidebarSafe(); }, 30, bg: p.Fill, fg: c.Pinned ? p.CoralText : p.Sub, iconSize: 15));
                btns.Children.Add(Ui.IconBtn("i-pen", () => PromptModal("Rename chat", c.Title, name => { c.Title = string.IsNullOrWhiteSpace(name) ? c.Title : name.Trim(); Sh.Save(); Render(); RefreshSidebarSafe(); }), 30, bg: p.Fill, fg: p.Sub, iconSize: 15));
                btns.Children.Add(Ui.IconBtn("i-trash", () => { Sh.Data.Conversations.Remove(c); if (Sh.Data.ActiveChatId == c.Id) Sh.Data.ActiveChatId = null; Sh.Save(); Render(); RefreshSidebarSafe(); Toast("Chat deleted"); }, 30, bg: p.Fill, fg: p.Sub, iconSize: 15));
                Grid.SetColumn(btns, 1); row.Children.Add(btns);
                var item = Ui.Card(row, 16, 12, p.Surface, p.Transparent, 0);
                item.Cursor = new Cursor(StandardCursorType.Hand);
                item.PointerPressed += (_, e) =>
                {
                    if (e.Source is Visual v && v.FindAncestorOfType<Button>() is not null) return;
                    CloseModal(); OpenConversation(id);
                };
                list.Children.Add(item);
            }
        }
        search.TextChanged += (_, _) => Render();
        Render();
        col.Children.Add(new ScrollViewer { Content = list, MaxHeight = 460, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled });
        ShowModal(col, width: 640);
    }

    private void RefreshSidebarSafe()
    {
        RefreshHistoryPage();
    }

    /// <summary>Floating rounded prompt modal (rename, add memory, etc.).</summary>
    public void PromptModal(string title, string initial, Action<string> onOk, string placeholder = "", bool password = false)
    {
        var p = Palette.Current;
        var input = Ui.Input(placeholder, initial, acceptReturns: false);
        if (password) input.PasswordChar = '●';
        var col = Ui.Col(14);
        col.Children.Add(Ui.T(title, 21, p.Text, FontWeight.Bold, brand: true));
        var shell = Ui.InputShell(input, 18, 14, 4, p.Fill, p.Fill);
        col.Children.Add(shell);
        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, HorizontalAlignment = HorizontalAlignment.Right };
        row.Children.Add(Ui.Btn("Cancel", CloseModal, bg: p.Fill, fg: p.Text));
        row.Children.Add(Ui.Btn("Save", () => { var v = input.Text ?? ""; CloseModal(); onOk(v); }, primary: true));
        col.Children.Add(row);
        input.KeyDown += (_, e) =>
        {
            if (e.Key == Key.Enter) { var v = input.Text ?? ""; CloseModal(); onOk(v); e.Handled = true; }
        };
        ShowModal(col, width: 440);
        Dispatcher.UIThread.Post(() => { try { input.Focus(); } catch (Exception) { } }, DispatcherPriority.Input);
    }

    public void ConfirmModal(string title, string body, string confirmLabel, Action onConfirm)
    {
        var p = Palette.Current;
        var col = Ui.Col(14);
        col.Children.Add(Ui.T(title, 21, p.Text, FontWeight.Bold, brand: true));
        col.Children.Add(Ui.T(body, 13, p.Sub, lineHeight: 19));
        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, HorizontalAlignment = HorizontalAlignment.Right };
        row.Children.Add(Ui.Btn("Cancel", CloseModal, bg: p.Fill, fg: p.Text));
        row.Children.Add(Ui.Btn(confirmLabel, () => { CloseModal(); onConfirm(); }, primary: true));
        col.Children.Add(row);
        ShowModal(col, width: 460);
    }

    /* ------------------------------------------------------------------ App Lock */

    public void ShowLockScreen()
    {
        _locked = true;
        var p = Palette.Current;
        var input = Ui.Input("Enter PIN");
        input.PasswordChar = '●';
        input.FontSize = 20;
        input.HorizontalContentAlignment = HorizontalAlignment.Center;
        var err = Ui.T("", 12, p.CoralText, wrap: false);
        err.HorizontalAlignment = HorizontalAlignment.Center;
        var col = Ui.Col(14);
        var mark = Ui.Mark(64);
        mark.HorizontalAlignment = HorizontalAlignment.Center;
        col.Children.Add(mark);
        var ttl = Ui.T("Solar is locked", 24, p.Text, FontWeight.Bold, brand: true, wrap: false);
        ttl.HorizontalAlignment = HorizontalAlignment.Center;
        col.Children.Add(ttl);
        var sub = Ui.T("Enter your App Lock PIN to continue.", 13, p.Sub, wrap: false);
        sub.HorizontalAlignment = HorizontalAlignment.Center;
        col.Children.Add(sub);
        var shell = Ui.InputShell(input, 18, 14, 6, p.Fill, p.Fill);
        col.Children.Add(shell);
        col.Children.Add(err);
        void TryUnlock()
        {
            var pin = input.Text ?? "";
            if (AppLock.VerifyPin(pin, Sh.Settings.PinHash, Sh.Settings.PinSalt))
            {
                _locked = false;
                CloseModal();
            }
            else
            {
                err.Text = "That PIN is not correct. Try again.";
                input.Text = "";
            }
        }
        input.KeyDown += (_, e) => { if (e.Key == Key.Enter) { TryUnlock(); e.Handled = true; } };
        var unlock = Ui.Btn("Unlock", TryUnlock, primary: true, icon: "i-lockKey", padX: 26, padY: 12);
        unlock.HorizontalAlignment = HorizontalAlignment.Center;
        col.Children.Add(unlock);
        ShowModal(col, width: 400, dismissable: false);
        Dispatcher.UIThread.Post(() => { try { input.Focus(); } catch (Exception) { } }, DispatcherPriority.Input);
    }

    /* ------------------------------------------------------------------ keyboard (4.6.0) */

    /// <summary>Every global shortcut Solar understands. Documented for the intro reel, the
    /// command palette and tests.</summary>
    public static readonly (string Keys, string Action)[] Shortcuts =
    {
        ("Ctrl+K", "Command palette"),
        ("Ctrl+N", "New chat"),
        ("Ctrl+,", "Open Settings"),
        ("Ctrl+Shift+A", "Anonymous chat on/off"),
        ("Ctrl+1 … Ctrl+6", "Chat · Explore · Ideas · Tasks · History · Settings"),
        ("F11", "Full screen"),
        ("Esc", "Close the palette, modal or browser"),
    };

    private void OnWindowKeyDownTunnel(object? sender, KeyEventArgs e) => HandleKeyDown(e);

    protected override void OnKeyDown(KeyEventArgs e)
    {
        if (!e.Handled) HandleKeyDown(e);
        base.OnKeyDown(e);
    }

    /// <summary>
    /// 4.6.0 — single shared keyboard handler. Runs in the TUNNEL phase from the window root, so
    /// shortcuts fire even while the composer, a search field or a list has focus. Plain typing is
    /// never hijacked (only modifier combinations, F11 and Escape are handled).
    /// </summary>
    public bool HandleKeyDown(KeyEventArgs e)
    {
        if (e.Handled) return false;
        bool ctrl = e.KeyModifiers.HasFlag(KeyModifiers.Control) || e.KeyModifiers.HasFlag(KeyModifiers.Meta);
        bool shift = e.KeyModifiers.HasFlag(KeyModifiers.Shift);
        if (e.Key == Key.Escape)
        {
            if (WelcomeVisible)
            {
                // First launch: no Skip (Android rule) — Escape only closes a replay from Settings.
                if (_welcomeOverlay is { IsReplay: true }) DismissWelcome("close");
                e.Handled = true;
                return true;
            }
            if (MenuLayer.IsVisible) { HideChatMenu(); e.Handled = true; return true; }
            if (BrowserOpen && !ModalOpen) { CloseBrowser(); e.Handled = true; return true; }
            if (ModalOpen && !_locked) { CloseModal(); e.Handled = true; return true; }
            return false;
        }
        if (e.Key == Key.F11)
        {
            WindowState = WindowState == WindowState.FullScreen ? WindowState.Normal : WindowState.FullScreen;
            e.Handled = true;
            return true;
        }
        if (!ctrl) return false; // plain typing belongs to the focused control
        if (e.Key == Key.K)
        {
            if (!_locked) ShowCommandPalette();
            e.Handled = true;
            return true;
        }
        if (e.Key == Key.N)
        {
            if (!_locked) NewChatClicked();
            e.Handled = true;
            return true;
        }
        if (e.Key == Key.OemComma)
        {
            if (!_locked) Navigate("settings");
            e.Handled = true;
            return true;
        }
        if (e.Key == Key.A && shift)
        {
            if (!_locked) Sh.ToggleAnonymous();
            e.Handled = true;
            return true;
        }
        int idx = -1;
        if (!shift && e.Key is >= Key.D1 and <= Key.D9) idx = (int)(e.Key - Key.D1);
        else if (!shift && e.Key is >= Key.NumPad1 and <= Key.NumPad9) idx = (int)(e.Key - Key.NumPad1);
        if (idx >= 0)
        {
            if (idx < Workspaces.Length && !_locked) Navigate(Workspaces[idx].Key);
            e.Handled = true;
            return true;
        }
        return false;
    }

    /// <summary>Convenience used by tests and the intro/reel harness: invokes a shortcut by key + modifiers.</summary>
    public bool TriggerShortcut(Key key, KeyModifiers modifiers = KeyModifiers.None)
    {
        var args = new KeyEventArgs { RoutedEvent = InputElement.KeyDownEvent, Key = key, KeyModifiers = modifiers };
        return HandleKeyDown(args);
    }
}
