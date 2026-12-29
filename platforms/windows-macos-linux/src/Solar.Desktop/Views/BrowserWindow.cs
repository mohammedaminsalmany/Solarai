using System.Runtime.InteropServices;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Rendering;
using Avalonia.VisualTree;
using Solar.Core;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Theme;

namespace Solar.Desktop.Views;

/// <summary>
/// Solar 5.8.0 — the full-featured desktop Solar Browser window: a dedicated, resizable Windows 11
/// window OWNED by MainWindow (opened with <c>Show(mainWindow)</c>), so it stays grouped with Solar,
/// minimizes with Solar, closes with Solar and centers over it the first time. Authentic Windows 11
/// chrome: DWM rounded corners + drop shadow + dark/light title bar sync, 8-edge resize (CanResize,
/// MinWidth 680, MinHeight 480, default 1120×740), Fluent caption buttons (— / □ / × with #C42B1C
/// hover) and Snap Layouts via WM_NCHITTEST → HTMAXBUTTON (Win32Properties.AddWndProcHookCallback).
///
/// 5.7.0 browser capabilities (all persisted cleanly in solar-data.json, zero HTML/CSS/JS app chrome):
///   • Multi-tab strip: + New Tab, per-tab title / favicon monogram / loading dot / purple Private
///     badge, × close, active highlight, middle-click close, Ctrl+T / Ctrl+W / Ctrl+Tab / Ctrl+1..9.
///   • Private / Incognito tabs (distinct purple pill, skips saving history).
///   • Smart Omnibox with autocomplete from bookmarks + history, HTTPS site-security lock + site info
///     popover (Strict HTTPS, Safe browsing, Allow / Block domain synced with Settings → Browser),
///     Bookmark star (Ctrl+D), Zoom pill (50–200 %, Ctrl+plus / minus / 0), Browser Control dot + Stop.
///   • Bookmarks bar (Ctrl+Shift+B) with clickable pills and a rename/remove context menu.
///   • Browsing History panel (Ctrl+H), Downloads manager panel (Ctrl+J, WebView2 DownloadStarting
///     honouring the Settings → Browser Downloads policy), Find in Page bar (Ctrl+F), Print (Ctrl+P),
///     DevTools (F12), Fullscreen (F11), Copy URL, Open Externally and the overflow ⋯ browser menu.
///   • Calm native New Tab Start Page (quick search, bookmarks, recent sites).
/// </summary>
public sealed class BrowserWindow : Window
{
    public const double DefaultWindowWidth = 1120;
    public const double DefaultWindowHeight = 740;
    public const double MinWindowWidth = 680;
    public const double MinWindowHeight = 480;
    // 5.8.0 — clean UX bar rhythm: title bar 36 · tab strip 38 · toolbar 46 · bookmarks bar 34.
    public const double TitleBarHeight = 36;
    public const double TabStripHeight = 38;
    public const double ToolbarHeight = 46;
    public const double BookmarksBarHeight = 34;
    public const double TabChipMinWidth = 120;
    public const double TabChipMaxWidth = 220;
    public const double TabChipHeight = 34;
    public const double UiScale = AppInfo.UiScale;

    private readonly MainWindow _main;
    private Shell Sh => _main.Sh;
    private readonly LayoutTransformControl _scaleHost = new();
    private readonly Grid _root = new();
    private Border _titleBar = null!;
    private TextBlock _titleText = null!;
    private Button? _minBtn, _maxBtn, _closeBtn;
    private Border _tabStrip = null!;
    private StackPanel _tabsRow = null!;
    private Button? _newTabBtn;
    private Grid _contentHost = null!;
    private Grid _overlay = null!;
    private Canvas _overlayCanvas = null!;
    private Border _overlayBackdrop = null!;
    private Border? _browserMenuCard;
    private Border? _historyPanel;
    private Border? _downloadsPanel;
    private StackPanel? _historyList;
    private TextBlock? _historyCount;
    private TextBox? _historySearch;
    private StackPanel? _downloadsList;
    private TextBlock? _downloadsCount;
    private Win11Frame _win11Frame = null!;
    private bool _maxButtonPressed;
    private Grid _tabHost = null!;
    private Border _dockHost = null!;
    private Popup? _browserMenuPopup;

    private readonly List<BrowserTab> _tabs = new();
    private BrowserTab? _activeTab;

    /* ---- public surface (tests / harness) ---- */
    public BrowserView View => _activeTab!.View;
    public Border TitleBarControl => _titleBar;
    public Button? MinimizeButton => _minBtn;
    public Button? MaximizeButton => _maxBtn;
    public Button? CloseButton => _closeBtn;
    public TextBlock TitleText => _titleText;
    public Border TabStripControl => _tabStrip;
    public Button? NewTabButton => _newTabBtn;
    public IReadOnlyList<BrowserTab> Tabs => _tabs;
    public int TabCount => _tabs.Count;
    public int ActiveTabIndex => _activeTab is null ? -1 : _tabs.IndexOf(_activeTab);
    public BrowserTab? ActiveTab => _activeTab;
    public bool IsActiveTabPrivate => _activeTab?.IsPrivate == true;
    public bool SnapLayoutHookInstalled => _win11Frame?.Hooked == true;
    public bool MenuOpen => _browserMenuCard is not null;
    public Border? MenuContent => _browserMenuCard;
    public bool HistoryPanelOpen => _historyPanel is not null;
    public Border? HistoryPanelControl => _historyPanel;
    public bool DownloadsPanelOpen => _downloadsPanel is not null;
    public Border? DownloadsPanelControl => _downloadsPanel;
    public TextBox? HistorySearchBox => _historySearch;
    public StackPanel? HistoryListRows => _historyList;
    public StackPanel? DownloadsListRows => _downloadsList;
    public Grid OverlayLayer => _overlay;
    /// <summary>6.0.0 — the tab content column (left) and the non-overlapping dock column (right).
    /// History / Downloads dock here so they NEVER overlap the native WebView2 host.</summary>
    public Grid TabHost => _tabHost;
    public Border DockHost => _dockHost;
    public Popup? MenuPopup => _browserMenuPopup;
    /// <summary>6.0.0 — live WebView2-airspace audit: popups in separate PopupRoots + docked panels
    /// that never intersect the page host.</summary>
    public BrowserAirspace.AuditResult AirspaceReport => BrowserAirspace.Audit(this);
    public bool AirspaceOk => AirspaceReport.Ok;
    public bool FullScreenActive => WindowState == WindowState.FullScreen;
    public bool BookmarksBarVisible => View?.BookmarksBarVisible == true;
    public int ZoomPercent => View?.ZoomPercent ?? 100;
    public string LastDownloadAction { get; private set; } = "";

    public BrowserWindow(MainWindow main)
    {
        _main = main;
        var p = Palette.Current;
        Title = "Solar Browser";
        CanResize = true;
        MinWidth = MinWindowWidth;
        MinHeight = MinWindowHeight;
        SystemDecorations = SystemDecorations.Full;
        // Linux — keep the desktop's own window-manager title bar: native decorations, no client-area
        // extension, still resizable (no Windows 11 caption buttons in the title bar either).
        bool linuxChrome = !OperatingSystem.IsMacOS() && Platform.IsLinuxUi;
        ExtendClientAreaToDecorationsHint = !linuxChrome;
        // macOS — keep the native traffic lights; Windows keeps its custom Win11 NoChrome caption buttons.
        ExtendClientAreaChromeHints = OperatingSystem.IsMacOS()
            ? Avalonia.Platform.ExtendClientAreaChromeHints.PreferSystemChrome
            : (linuxChrome ? Avalonia.Platform.ExtendClientAreaChromeHints.Default : Avalonia.Platform.ExtendClientAreaChromeHints.NoChrome);
        ExtendClientAreaTitleBarHeightHint = -1;
        Background = p.Bg;
        FontFamily = Ui.BodyFont;
        WindowStartupLocation = WindowStartupLocation.CenterOwner;

        // ---- remembered size & position (Settings → Browser)
        var startup = ResolveStartupBounds(Sh.Settings);
        Width = startup.Width;
        Height = startup.Height;
        WindowStartupLocation = startup.Location;
        if (startup.Position is PixelPoint startPos) Position = startPos;

        _scaleHost.LayoutTransform = new ScaleTransform(UiScale, UiScale);
        _root.RowDefinitions = new RowDefinitions($"{TitleBarHeight},Auto,*");
        _root.Background = p.Bg;
        BuildTitleBar();
        BuildTabStrip();
        BuildContentLayer();
        InstallTitleBar();
        _scaleHost.Child = _root;
        Content = _scaleHost;

        // ---- first tab: calm New Tab start page until MainWindow opens a URL into .View
        NewTab(url: null, isPrivate: false);

        _win11Frame = new Win11Frame(this, () => _maxBtn, () => _titleBar, () => new Control?[] { _minBtn, _closeBtn }, ToggleMaximize);
        Opened += (_, _) =>
        {
            try
            {
                _win11Frame.Apply(Palette.Current.Dark);
                _win11Frame.Install();
                if (Sh.Settings.BrowserRememberBounds && Sh.Settings.BrowserWindowMaximized)
                    WindowState = WindowState.Maximized;
            }
            catch (Exception ex) { CrashLog.Write("BrowserWindow.Opened", ex); }
        };
        Closed += (_, _) =>
        {
            try { SaveBounds(); } catch (Exception) { }
            try { foreach (var t in _tabs) { try { t.View.OnHidden(); } catch (Exception) { } } } catch (Exception) { }
        };
        var stateStream = this.GetObservable(WindowStateProperty);
        stateStream.Subscribe(new WindowStateObserver(_ =>
        {
            try { if (VisualRoot is not null) { BuildTitleBar(); InstallTitleBar(); } } catch (Exception) { }
        }));
        UpdateTitleText();
    }

    /// <summary>
    /// 5.3.0 — pure bounds resolution from Settings → Browser: remembered size (≥ minimums), saved
    /// position (→ Manual startup) when “Remember browser window size &amp; position” is on; otherwise
    /// the defaults (1120×740, centered over the owner).
    /// </summary>
    public static (double Width, double Height, WindowStartupLocation Location, PixelPoint? Position) ResolveStartupBounds(AppSettings? st)
    {
        double w = DefaultWindowWidth, h = DefaultWindowHeight;
        var loc = WindowStartupLocation.CenterOwner;
        PixelPoint? pos = null;
        if (st?.BrowserRememberBounds == true)
        {
            if (!double.IsNaN(st.BrowserWindowWidth) && st.BrowserWindowWidth >= MinWindowWidth) w = st.BrowserWindowWidth;
            if (!double.IsNaN(st.BrowserWindowHeight) && st.BrowserWindowHeight >= MinWindowHeight) h = st.BrowserWindowHeight;
            if (st.BrowserWindowX is double x && st.BrowserWindowY is double y && !double.IsNaN(x) && !double.IsNaN(y))
            {
                loc = WindowStartupLocation.Manual;
                pos = new PixelPoint((int)Math.Round(x), (int)Math.Round(y));
            }
        }
        return (w, h, loc, pos);
    }

    private sealed class WindowStateObserver : IObserver<WindowState>
    {
        private readonly Action<WindowState> _next;
        public WindowStateObserver(Action<WindowState> next) => _next = next;
        public void OnCompleted() { }
        public void OnError(Exception error) { }
        public void OnNext(WindowState value) => _next(value);
    }

    /* ------------------------------------------------------------------ title bar */

    private void InstallTitleBar()
    {
        var old = _root.Children.OfType<Border>().FirstOrDefault(b => (b.Tag as string) == "browser-titlebar");
        if (old is not null) _root.Children.Remove(old);
        Grid.SetRow(_titleBar, 0);
        _root.Children.Insert(0, _titleBar);
    }

    /// <summary>Builds the custom Windows 11 title bar: Solar Browser brand · page title · caption buttons
    /// (on macOS: the native traffic lights sit in the left inset and the Win11 caption buttons are omitted).</summary>
    public void BuildTitleBar()
    {
        var p = Palette.Current;
        bool mac = Platform.IsMacUi;
        bool linux = !mac && Platform.IsLinuxUi;
        // macOS: column 0 is the traffic-light inset (native lights on a real Mac; preview faux lights in
        // the headless shot harness), brand in column 1, page title in column 2, no Win11 caption buttons.
        // Linux: same columns as Windows; the desktop window manager draws Minimize/Maximize/Close.
        var bar = new Border { Background = p.Bg, Height = TitleBarHeight, Padding = new Thickness(mac ? 0 : 14, 0, 0, 0), Tag = "browser-titlebar" };
        var grid = new Grid { ColumnDefinitions = new ColumnDefinitions(mac ? $"{Platform.MacTitleBarInset},Auto,*,Auto" : "Auto,*,Auto") };
        if (mac && Win11Chrome.MacPreviewTrafficLights(14, 11, 7) is { } macLights)
        {
            Grid.SetColumn(macLights, 0);
            grid.Children.Add(macLights);
        }
        var brandRow = new StackPanel
        {
            Orientation = Orientation.Horizontal, Spacing = 8, VerticalAlignment = VerticalAlignment.Center,
            Children = { Ui.Mark(18), Ui.T("Solar Browser", 12.5, p.Text, FontWeight.Bold, brand: true, wrap: false) },
        };
        Grid.SetColumn(brandRow, mac ? 1 : 0);
        grid.Children.Add(brandRow);
        _titleText = Ui.T("", 11.5, p.Sub, wrap: false);
        _titleText.Margin = new Thickness(14, 0, 14, 0);
        _titleText.VerticalAlignment = VerticalAlignment.Center;
        _titleText.MinWidth = 0;
        _titleText.TextTrimming = TextTrimming.CharacterEllipsis;
        _titleText.Tag = "browser-window-title";
        Grid.SetColumn(_titleText, mac ? 2 : 1);
        grid.Children.Add(_titleText);

        if (!mac && !linux)
        {
            var right = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 0, VerticalAlignment = VerticalAlignment.Center };
            _minBtn = WinCaptionBtn("min", "Minimize", "browser-win11-min", () => WindowState = WindowState.Minimized);
            right.Children.Add(_minBtn);
            bool max = WindowState == WindowState.Maximized;
            _maxBtn = WinCaptionBtn(max ? "restore" : "maximize", max ? "Restore" : "Maximize", "browser-win11-max", ToggleMaximize);
            right.Children.Add(_maxBtn);
            _closeBtn = WinCaptionBtn("close", "Close", "browser-win11-close", Close, close: true);
            right.Children.Add(_closeBtn);
            Grid.SetColumn(right, mac ? 3 : 2);
            grid.Children.Add(right);
        }
        else { _minBtn = null; _maxBtn = null; _closeBtn = null; }
        bar.Child = grid;

        bar.PointerPressed += (_, e) =>
        {
            if (e.Source is Visual v && v.FindAncestorOfType<Button>() is not null) return;
            if (e.GetCurrentPoint(this).Properties.IsLeftButtonPressed && e.ClickCount == 2) { ToggleMaximize(); return; }
            if (e.GetCurrentPoint(this).Properties.IsLeftButtonPressed && e.Source is not Button)
            {
                try { BeginMoveDrag(e); } catch (Exception) { }
            }
        };
        _titleBar = bar;
    }

    /// <summary>Authentic Windows 11 Fluent caption button (10×10 1 px glyph, subtle gray hover, #C42B1C close hover).</summary>
    private Button WinCaptionBtn(string kind, string tip, string tag, Action click, bool close = false)
    {
        var p = Palette.Current;
        var b = new Button
        {
            Width = 46, Height = 32, Padding = new Thickness(0), Background = p.Transparent, BorderThickness = new Thickness(0),
            CornerRadius = new CornerRadius(0), Cursor = new Cursor(StandardCursorType.Arrow), Content = MainWindow.Win11Glyph(kind, p.Text),
            HorizontalContentAlignment = HorizontalAlignment.Center, VerticalContentAlignment = VerticalAlignment.Center, Tag = tag,
        };
        b.Classes.Add("solar");
        b.Classes.Add("caption");
        ToolTip.SetTip(b, tip);
        IBrush hoverBg = close
            ? new SolidColorBrush(MainWindow.Win11CloseHoverColor)
            : new SolidColorBrush(p.Dark ? MainWindow.Win11CaptionHoverDark : MainWindow.Win11CaptionHoverLight);
        IBrush hoverFg = close ? Brushes.White : p.Text;
        b.PointerEntered += (_, _) => { b.Background = hoverBg; b.Content = MainWindow.Win11Glyph(kind, hoverFg); };
        b.PointerExited += (_, _) => { b.Background = p.Transparent; b.Content = MainWindow.Win11Glyph(kind, p.Text); };
        b.Click += (_, _) => click();
        return b;
    }

    public void ToggleMaximize()
    {
        WindowState = WindowState == WindowState.Maximized ? WindowState.Normal : WindowState.Maximized;
        BuildTitleBar();
        InstallTitleBar();
    }

    /* ------------------------------------------------------------------ multi-tab strip */

    private void BuildTabStrip()
    {
        var p = Palette.Current;
        var old = _root.Children.OfType<Border>().FirstOrDefault(b => (b.Tag as string) == "browser-tab-strip");
        if (old is not null) _root.Children.Remove(old);
        _tabsRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 4, VerticalAlignment = VerticalAlignment.Bottom, Tag = "browser-tabs-row" };

        // 5.8.0 — the tab strip scrolls horizontally when tabs overflow so the + button is never
        // pushed out or clipped (even at the 680 px minimum window width).
        var scroll = new ScrollViewer
        {
            Content = _tabsRow, HorizontalScrollBarVisibility = ScrollBarVisibility.Hidden, VerticalScrollBarVisibility = ScrollBarVisibility.Disabled,
            VerticalAlignment = VerticalAlignment.Stretch, VerticalContentAlignment = VerticalAlignment.Bottom,
            Tag = "browser-tabs-scroll",
        };

        _newTabBtn = Ui.IconBtn("i-plus", () => NewTab(), 32, "New tab (Ctrl+T)", p.Transparent, p.Text, 16);
        _newTabBtn.Tag = "browser-new-tab-btn";
        _newTabBtn.Width = 32; _newTabBtn.Height = 32;
        _newTabBtn.CornerRadius = new CornerRadius(10);
        _newTabBtn.VerticalAlignment = VerticalAlignment.Center;
        ToolTip.SetTip(_newTabBtn, "New tab (Ctrl+T)");

        // single subtle 1 px hairline along the bottom of the strip (painted first, so the active
        // tab pill covers it and flows straight into the toolbar below — no double borders).
        var hairline = new Border { Height = 1, Background = p.Line, VerticalAlignment = VerticalAlignment.Bottom, HorizontalAlignment = HorizontalAlignment.Stretch, IsHitTestVisible = false, Tag = "browser-tabstrip-hairline" };

        var grid = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        grid.Children.Add(hairline);
        Grid.SetColumnSpan(hairline, 2);
        grid.Children.Add(scroll);
        Grid.SetColumn(_newTabBtn, 1);
        _newTabBtn.Margin = new Thickness(4, 0, 6, 0);
        grid.Children.Add(_newTabBtn);

        var strip = new Border
        {
            Background = p.Bg, Height = TabStripHeight, Padding = new Thickness(8, 0, 0, 0), Child = grid, Tag = "browser-tab-strip",
        };
        strip.PointerPressed += (_, e) =>
        {
            if (e.Source is Visual v && (v.FindAncestorOfType<Button>() is not null || (v.FindAncestorOfType<Border>()?.Tag as string) == "browser-tab")) return;
            if (e.GetCurrentPoint(this).Properties.IsLeftButtonPressed && e.ClickCount == 2) { ToggleMaximize(); return; }
            if (e.GetCurrentPoint(this).Properties.IsLeftButtonPressed)
            {
                try { BeginMoveDrag(e); } catch (Exception) { }
            }
        };
        _tabStrip = strip;
        Grid.SetRow(_tabStrip, 1);
        _root.Children.Add(_tabStrip);
        RebuildTabChips();
    }

    private void RebuildTabChips()
    {
        if (_tabsRow is null) return;
        _tabsRow.Children.Clear();
        foreach (var t in _tabs)
        {
            t.Chip = BuildTabChip(t);
            _tabsRow.Children.Add(t.Chip);
            UpdateTabChip(t);
        }
    }

    private Border BuildTabChip(BrowserTab tab)
    {
        var p = Palette.Current;
        tab.FaviconText = Ui.T(tab.FaviconLetter, 9.5, tab.IsPrivate ? p.PrivateText : p.CoralText, FontWeight.Bold, wrap: false);
        tab.FaviconBox = new Border
        {
            Width = 18, Height = 18, CornerRadius = new CornerRadius(6), Background = tab.IsPrivate ? p.PrivateSoft : p.CoralSoft,
            Child = tab.FaviconText, VerticalAlignment = VerticalAlignment.Center, Tag = "browser-tab-favicon",
        };
        tab.TitleText = Ui.T(tab.Title, 12, p.Text, FontWeight.Medium, wrap: false);
        tab.TitleText.MaxWidth = 132;
        tab.TitleText.TextTrimming = TextTrimming.CharacterEllipsis;
        tab.TitleText.VerticalAlignment = VerticalAlignment.Center;
        tab.TitleText.Tag = "browser-tab-title";

        tab.LoadingDot = new Border
        {
            Width = 7, Height = 7, CornerRadius = new CornerRadius(4), Background = p.Coral, VerticalAlignment = VerticalAlignment.Center,
            IsVisible = tab.View?.IsLoading == true, Tag = "browser-tab-loading-dot",
        };
        tab.PrivateBadge = new Border
        {
            Background = p.PrivateSoft, CornerRadius = new CornerRadius(999), Padding = new Thickness(6, 2), VerticalAlignment = VerticalAlignment.Center,
            Child = Ui.Row(3, Ui.Icon("i-ghost", 10, p.PrivateText), Ui.T("Private", 8.5, p.PrivateText, FontWeight.SemiBold, wrap: false)),
            IsVisible = tab.IsPrivate, Tag = "browser-tab-private-badge",
        };

        var closeBtn = Ui.IconBtn("i-close", () => CloseTab(tab), 22, "Close tab", p.Transparent, p.Sub, 11);
        closeBtn.Tag = "browser-tab-close";
        closeBtn.Width = 22; closeBtn.Height = 22;
        closeBtn.CornerRadius = new CornerRadius(7);
        ToolTip.SetTip(closeBtn, "Close tab");
        tab.CloseButton = closeBtn;

        var chip = new Border
        {
            Height = TabChipHeight, MinWidth = TabChipMinWidth, MaxWidth = TabChipMaxWidth,
            CornerRadius = new CornerRadius(10, 10, 0, 0), Padding = new Thickness(10, 0, 4, 0), VerticalAlignment = VerticalAlignment.Bottom,
            Tag = "browser-tab", Cursor = new Cursor(StandardCursorType.Hand), Transitions = Ui.TintTransitions(),
            Child = Ui.Row(6, tab.FaviconBox, tab.TitleText, tab.LoadingDot, tab.PrivateBadge, closeBtn),
        };
        chip.PointerPressed += (_, e) =>
        {
            if (e.Source is Visual v && v.FindAncestorOfType<Button>() is not null) return;
            var props = e.GetCurrentPoint(chip).Properties;
            if (props.IsMiddleButtonPressed) { e.Handled = true; CloseTab(tab); return; }
            if (props.IsLeftButtonPressed) { e.Handled = true; SwitchTab(tab); }
        };
        return chip;
    }

    private void UpdateTabChip(BrowserTab tab)
    {
        if (tab.Chip is null) return;
        var p = Palette.Current;
        bool active = ReferenceEquals(tab, _activeTab);
        tab.IsActive = active;
        // 5.8.0 — borderless active-tab pill in the toolbar colour, flat bottom so it connects
        // smoothly to the toolbar below (the strip hairline runs underneath it).
        tab.Chip.Background = active ? p.Surface : p.Transparent;
        tab.Chip.BorderBrush = p.Transparent;
        tab.Chip.BorderThickness = new Thickness(0);
        if (tab.TitleText is not null)
        {
            tab.TitleText.Text = tab.Title;
            tab.TitleText.Foreground = active ? p.Text : p.Sub;
            tab.TitleText.FontWeight = active ? FontWeight.SemiBold : FontWeight.Normal;
        }
        if (tab.FaviconBox is not null && tab.FaviconText is not null)
        {
            tab.FaviconText.Text = tab.FaviconLetter;
            tab.FaviconBox.Background = tab.IsPrivate ? p.PrivateSoft : p.CoralSoft;
            tab.FaviconText.Foreground = tab.IsPrivate ? p.PrivateText : (active ? p.CoralText : p.Sub);
        }
        if (tab.LoadingDot is not null)
        {
            tab.LoadingDot.IsVisible = tab.View?.IsLoading == true;
            tab.LoadingDot.Background = p.Coral;
        }
        if (tab.PrivateBadge is not null)
        {
            tab.PrivateBadge.IsVisible = tab.IsPrivate;
            tab.PrivateBadge.Background = p.PrivateSoft;
        }
    }

    private string ComputeTabTitle(BrowserTab tab)
    {
        if (tab.View is null) return tab.IsPrivate ? "Private tab" : "New Tab";
        if (tab.View.IsStartPage) return tab.IsPrivate ? "Private tab" : "New Tab";
        var title = tab.View.ActiveTitle;
        if (!string.IsNullOrWhiteSpace(title)) return title.Trim();
        var addr = tab.View.AddressBarText.Length > 0 ? tab.View.AddressBarText : tab.View.CurrentAddress;
        if (BrowserData.IsWebUrl(addr))
        {
            var host = BrowserData.HostOf(addr);
            if (host.Length > 0) return host;
        }
        return tab.IsPrivate ? "Private tab" : "New Tab";
    }

    private void OnViewMetaChanged(BrowserTab tab)
    {
        try
        {
            if (!_tabs.Contains(tab)) return;
            var addr = tab.View.AddressBarText.Length > 0 ? tab.View.AddressBarText : tab.View.CurrentAddress;
            tab.Title = ComputeTabTitle(tab);
            tab.FaviconLetter = BrowserData.IsWebUrl(addr) ? BrowserData.Monogram(addr) : (tab.IsPrivate ? "P" : "S");
            UpdateTabChip(tab);
            if (ReferenceEquals(tab, _activeTab)) UpdateTitleText();
            // 5.7.0 — auto-log non-private navigations (URL · title · timestamp); private tabs are skipped.
            if (!tab.IsPrivate && !tab.View.IsStartPage && BrowserData.IsWebUrl(addr))
            {
                var title = tab.View.ActiveTitle;
                if (string.IsNullOrWhiteSpace(title)) title = tab.Title;
                if (BrowserData.LogHistory(Sh.Data, addr, title, isPrivate: false) is not null)
                {
                    Sh.Save();
                    if (HistoryPanelOpen) RenderHistoryPanel();
                }
            }
        }
        catch (Exception ex) { CrashLog.Write("BrowserWindow.OnViewMetaChanged", ex); }
    }

    private void OnViewLoadingChanged(BrowserTab tab, bool loading)
    {
        if (!_tabs.Contains(tab)) return;
        UpdateTabChip(tab);
        if (ReferenceEquals(tab, _activeTab)) UpdateTitleText();
    }

    /// <summary>Opens a new tab (optionally at a URL; optionally a Private tab).</summary>
    public BrowserTab NewTab(string? url = null, bool isPrivate = false)
    {
        var view = new BrowserView(_main, standalone: true) { HostWindow = this };
        view.SetPrivate(isPrivate);
        view.SetZoomPercent(BrowserData.ClampZoom(Sh.Settings.BrowserZoomPercent), persist: false);
        var tab = new BrowserTab { IsPrivate = isPrivate, View = view, Title = isPrivate ? "Private tab" : "New Tab" };
        var captured = tab;
        view.MetaChanged += () => OnViewMetaChanged(captured);
        view.LoadingChanged += on => OnViewLoadingChanged(captured, on);
        view.DownloadsChanged += () => { if (DownloadsPanelOpen) RenderDownloadsPanel(); };

        _tabs.Add(tab);
        Grid.SetRow(view, 0);
        _tabHost.Children.Add(view);
        view.IsVisible = false;

        tab.Title = url is null ? (isPrivate ? "Private tab" : "New Tab") : ComputeTitleForUrl(url);
        tab.FaviconLetter = url is not null && BrowserData.IsWebUrl(url) ? BrowserData.Monogram(url) : (isPrivate ? "P" : "S");
        tab.Chip = BuildTabChip(tab);
        _tabsRow.Children.Add(tab.Chip);

        ActivateTab(tab);
        if (url is null) view.ShowStartPage(); else view.OpenOfficial(url);
        UpdateTabChip(tab);
        UpdateTitleText();
        return tab;
    }

    /// <summary>Opens a new Private / Incognito tab (distinct purple pill, history is never saved).</summary>
    public BrowserTab NewPrivateTab(string? url = null) => NewTab(url, isPrivate: true);

    /// <summary>6.0.0 — opens a local Coding Studio preview file in a new Solar Browser tab.</summary>
    public BrowserTab OpenLocalPreview(string filePath, string title, string outlineText)
    {
        var tab = NewTab(url: null, isPrivate: false);
        tab.Title = title;
        try { tab.View.OpenLocalPreview(filePath, title, outlineText ?? ""); } catch (Exception ex) { CrashLog.Write("BrowserWindow.OpenLocalPreview", ex); }
        UpdateTabChip(tab);
        UpdateTitleText();
        return tab;
    }

    /// <summary>Opens a URL in a new tab (target=_blank links, Ctrl+click) inheriting the private state of the active tab.</summary>
    public BrowserTab OpenUrlInNewTab(string url) => NewTab(url, isPrivate: _activeTab?.IsPrivate ?? false);

    private static string ComputeTitleForUrl(string url)
    {
        var host = BrowserData.HostOf(url);
        return host.Length > 0 ? host : url;
    }

    private void ActivateTab(BrowserTab tab)
    {
        if (!_tabs.Contains(tab)) return;
        var prev = _activeTab;
        if (prev is not null && !ReferenceEquals(prev, tab))
        {
            prev.View.IsVisible = false;
            try { prev.View.CloseOverlays(); } catch (Exception) { }
        }
        _activeTab = tab;
        foreach (var t in _tabs)
        {
            t.View.IsVisible = ReferenceEquals(t, tab);
            UpdateTabChip(t);
        }
        try { tab.View.OnShown(); } catch (Exception) { }
        UpdateTitleText();
    }

    public void SwitchTab(BrowserTab? tab)
    {
        if (tab is null || !_tabs.Contains(tab) || ReferenceEquals(tab, _activeTab)) return;
        CloseBrowserMenu();
        ActivateTab(tab);
    }

    public void SwitchTab(int index)
    {
        if (index < 0 || index >= _tabs.Count) return;
        SwitchTab(_tabs[index]);
    }

    public void SwitchToTabId(string id)
    {
        var tab = _tabs.FirstOrDefault(t => t.Id == id);
        if (tab is not null) SwitchTab(tab);
    }

    public void NextTab()
    {
        if (_tabs.Count <= 1) return;
        int i = ActiveTabIndex;
        SwitchTab((i + 1) % _tabs.Count);
    }

    public void PreviousTab()
    {
        if (_tabs.Count <= 1) return;
        int i = ActiveTabIndex;
        SwitchTab((i - 1 + _tabs.Count) % _tabs.Count);
    }

    /// <summary>Closes a tab; closing the LAST tab closes the browser window cleanly.</summary>
    public void CloseTab(BrowserTab tab)
    {
        if (!_tabs.Contains(tab)) return;
        if (_tabs.Count == 1)
        {
            Close();
            return;
        }
        int idx = _tabs.IndexOf(tab);
        bool wasActive = ReferenceEquals(tab, _activeTab);
        _tabs.RemoveAt(idx);
        try { tab.View.OnHidden(); } catch (Exception) { }
        try { _tabHost.Children.Remove(tab.View); } catch (Exception) { }
        try { _tabsRow.Children.Remove(tab.Chip); } catch (Exception) { }
        if (wasActive)
        {
            _activeTab = null;
            ActivateTab(_tabs[Math.Min(idx, _tabs.Count - 1)]);
        }
        else
        {
            foreach (var t in _tabs) UpdateTabChip(t);
        }
        UpdateTitleText();
    }

    public void CloseTab(int index)
    {
        if (index >= 0 && index < _tabs.Count) CloseTab(_tabs[index]);
    }

    public void CloseActiveTab()
    {
        if (_activeTab is not null) CloseTab(_activeTab);
    }

    private void UpdateTitleText()
    {
        try
        {
            var t = _activeTab;
            string line = "";
            if (t is not null)
            {
                var addr = t.View.AddressBarText.Length > 0 ? t.View.AddressBarText : t.View.CurrentAddress;
                var domain = BrowserEngine.DomainOf(addr);
                var title = t.View.ActiveTitle;
                if (t.View.IsStartPage) line = t.IsPrivate ? "Private tab" : "New Tab";
                else if (!string.IsNullOrWhiteSpace(title)) line = domain.Length > 0 ? $"{title} — {domain}" : title;
                else if (!string.IsNullOrWhiteSpace(addr)) line = addr;
            }
            if (_titleText is not null) _titleText.Text = line;
            Title = string.IsNullOrWhiteSpace(line) ? "Solar Browser" : $"{line} — Solar Browser";
        }
        catch (Exception) { }
    }

    /* ------------------------------------------------------------------ content + overlay layers */

    private void BuildContentLayer()
    {
        var p = Palette.Current;
        _contentHost = new Grid { Tag = "browser-content-host", Background = p.Bg, ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        Grid.SetRow(_contentHost, 2);
        _root.Children.Add(_contentHost);
        // 6.0.0 — airspace fix: tab pages (WebView2) live in column 0; History / Downloads dock in
        // column 1 and literally shrink the page instead of floating on top of the native HWND.
        _tabHost = new Grid { Tag = "browser-tab-host" };
        _contentHost.Children.Add(_tabHost);
        _dockHost = new Border
        {
            Background = FlyoutBg, BorderBrush = p.Line, BorderThickness = new Thickness(1, 0, 0, 0),
            IsVisible = false, Tag = "browser-dock-host",
        };
        Grid.SetColumn(_dockHost, 1);
        _contentHost.Children.Add(_dockHost);

        _overlayBackdrop = new Border { Background = Brushes.Transparent, Tag = "browser-overlay-backdrop" };
        _overlayCanvas = new Canvas { Tag = "browser-overlay-canvas" };
        _overlay = new Grid { Tag = "browser-overlay", ZIndex = 30, IsVisible = false };
        _overlay.Children.Add(_overlayCanvas);
        Grid.SetRow(_overlay, 2);
        _root.Children.Add(_overlay);
    }

    private void UpdateOverlayVisibility()
    {
        // 6.0.0 — all floating browser cards are real top-level Popups (above WebView2); the
        // in-window overlay layer is permanently empty and never covers the native page host.
        _overlay.IsVisible = false;
        _overlay.Children.Remove(_overlayBackdrop);
    }

    /// <summary>6.0.0 — shows a floating browser card in a real top-level Avalonia <see cref="Popup"/>
    /// (its own PopupRoot HWND on Windows, always above the WebView2 child HWND).</summary>
    private Popup ShowPopupCard(Border card, Control target, PlacementMode placement, double horizontalOffset, double verticalOffset, Action onClosed)
    {
        var popup = new Popup
        {
            Child = card, PlacementTarget = target, Placement = placement,
            HorizontalOffset = horizontalOffset, VerticalOffset = verticalOffset,
            IsLightDismissEnabled = true, WindowManagerAddShadowHint = false, ShouldUseOverlayLayer = false,
        };
        popup.Closed += (_, _) => { try { onClosed?.Invoke(); } catch (Exception) { } };
        if (!_root.Children.Contains(popup)) _root.Children.Add(popup);
        popup.IsOpen = true;
        return popup;
    }

    /* ------------------------------------------------------------------ overflow ⋯ browser menu */

    private Border MenuRow(string icon, string label, string? hint, string tag, Action run, bool danger = false, string? labelTag = null)
    {
        var p = Palette.Current;
        var lbl = Ui.T(label, 12.5, danger ? p.CoralText : p.Text, FontWeight.Medium, wrap: false);
        if (labelTag is not null) lbl.Tag = labelTag;
        var right = hint is null ? null : Ui.T(hint, 10.5, p.Faint, wrap: false);
        var grid = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto") };
        grid.Children.Add(Ui.Icon(icon, 15, danger ? p.CoralText : p.Sub));
        lbl.Margin = new Thickness(10, 0, 0, 0);
        Grid.SetColumn(lbl, 1); grid.Children.Add(lbl);
        if (right is not null) { Grid.SetColumn(right, 2); grid.Children.Add(right); }
        var row = new Border
        {
            CornerRadius = new CornerRadius(10), Padding = new Thickness(10, 7), Background = p.Transparent, Tag = tag, Child = grid, Cursor = new Cursor(StandardCursorType.Hand),
        };
        Ui.OnClick(row, () => { CloseBrowserMenu(); run(); }, p.Fill);
        return row;
    }

    /// <summary>5.8.0 — crisp sized round icon button (explicit 32×32 / 28×28 / 26×26 hit-target).</summary>
    private static Button RoundBtn(string icon, Action click, double size, string tip, IBrush bg, IBrush fg, double iconSize)
    {
        var b = Ui.IconBtn(icon, click, size, tip, bg, fg, iconSize);
        b.Width = size;
        b.Height = size;
        b.CornerRadius = new CornerRadius(size / 2.0);
        return b;
    }

    /// <summary>5.8.0 — floating flyout surface: pure white in Light (crisp on any page), #1A1A1E in Dark.</summary>
    private static IBrush FlyoutBg => Palette.Current.Dark ? Palette.Current.Surface : Palette.Current.Bg;

    /// <summary>Toggles the overflow ⋯ browser menu (browser-menu-btn).</summary>
    public void ToggleBrowserMenu(Control? anchor = null)
    {
        if (MenuOpen) { CloseBrowserMenu(); return; }
        OpenBrowserMenu(anchor);
    }

    /// <summary>Opens the borderless floating overflow ⋯ browser menu with every browser command.</summary>
    public void OpenBrowserMenu(Control? anchor = null)
    {
        ClosePanels();
        CloseBrowserMenu();
        var p = Palette.Current;
        var col = new StackPanel { Orientation = Orientation.Vertical, Spacing = 2 };
        col.Children.Add(MenuRow("i-plus", "New Tab", "Ctrl+T", "browser-menu-new-tab", () => NewTab()));
        col.Children.Add(MenuRow("i-ghost", "New Private Tab", "Ctrl+Shift+N", "browser-menu-new-private-tab", () => NewPrivateTab()));
        col.Children.Add(Ui.Divider(0.7));
        bool barOn = Sh.Settings.BrowserBookmarksBarVisible;
        col.Children.Add(MenuRow("i-bookmark", barOn ? "Hide Bookmarks Bar" : "Show Bookmarks Bar", "Ctrl+Shift+B", "browser-menu-bookmarks-bar", () => ToggleBookmarksBar()));
        col.Children.Add(MenuRow("i-history", "History", "Ctrl+H", "browser-menu-history", OpenHistoryPanel));
        col.Children.Add(MenuRow("i-download", "Downloads", "Ctrl+J", "browser-menu-downloads", OpenDownloadsPanel));
        col.Children.Add(MenuRow("i-search", "Find in Page", "Ctrl+F", "browser-menu-find", () => View.OpenFindBar()));
        col.Children.Add(MenuRow("i-doc", "Print", "Ctrl+P", "browser-menu-print", () => View.PrintPage()));
        col.Children.Add(Ui.Divider(0.7));

        // Zoom row: − [100%] +
        var zoomValue = Ui.T(View.ZoomPercent + "%", 12, p.Text, FontWeight.SemiBold, wrap: false);
        zoomValue.Tag = "browser-menu-zoom-value";
        Ui.Tabular(zoomValue);
        zoomValue.HorizontalAlignment = HorizontalAlignment.Center;
        zoomValue.Width = 46;
        zoomValue.TextAlignment = TextAlignment.Center;
        var zoomReset = new Border
        {
            CornerRadius = new CornerRadius(8), Padding = new Thickness(2, 4), Background = p.Transparent, Child = zoomValue,
            Tag = "browser-menu-zoom-reset", Cursor = new Cursor(StandardCursorType.Hand),
        };
        Ui.OnClick(zoomReset, () => { View.ResetZoom(); CloseBrowserMenu(); OpenBrowserMenu(anchor); }, p.Fill2);
        var minus = RoundBtn("i-minus", () => { View.ZoomOut(); CloseBrowserMenu(); OpenBrowserMenu(anchor); }, 26, "Zoom out (Ctrl+minus)", p.Fill, p.Text, 14);
        minus.Tag = "browser-menu-zoom-out";
        var plus = RoundBtn("i-plus", () => { View.ZoomIn(); CloseBrowserMenu(); OpenBrowserMenu(anchor); }, 26, "Zoom in (Ctrl+plus)", p.Fill, p.Text, 14);
        plus.Tag = "browser-menu-zoom-in";
        var zoomGrid = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto,Auto,Auto") };
        var zl = Ui.T("Zoom", 12.5, p.Text, FontWeight.Medium, wrap: false);
        zoomGrid.Children.Add(zl);
        Grid.SetColumn(zoomReset, 2); zoomGrid.Children.Add(zoomReset);
        Grid.SetColumn(minus, 3); minus.Margin = new Thickness(0, 0, 4, 0); zoomGrid.Children.Add(minus);
        Grid.SetColumn(plus, 4); zoomGrid.Children.Add(plus);
        var zoomRow = new Border { CornerRadius = new CornerRadius(10), Padding = new Thickness(10, 4), Tag = "browser-menu-zoom-row", Child = zoomGrid };
        col.Children.Add(zoomRow);

        col.Children.Add(MenuRow("i-square", FullScreenActive ? "Exit Fullscreen" : "Fullscreen", "F11", "browser-menu-fullscreen", ToggleFullScreen));
        col.Children.Add(Ui.Divider(0.7));
        col.Children.Add(MenuRow("i-copy", "Copy URL", null, "browser-menu-copy-url", () => View.CopyUrl()));
        col.Children.Add(MenuRow("i-share", "Open Externally", null, "browser-menu-open-external", () => View.OpenExternal()));
        col.Children.Add(MenuRow("i-code", "DevTools", "F12", "browser-menu-devtools", () => View.OpenDevTools()));
        col.Children.Add(Ui.Divider(0.7));
        col.Children.Add(MenuRow("i-settings", "Browser Settings", null, "browser-menu-settings", OpenSettings));

        var card = new Border
        {
            Width = 286, Background = FlyoutBg, CornerRadius = new CornerRadius(16), Padding = new Thickness(6), BorderThickness = new Thickness(0),
            BoxShadow = p.Dark ? BoxShadows.Parse("0 14 44 0 #70000000") : BoxShadows.Parse("0 16 40 0 #1F000000"), Child = col, Tag = "browser-menu",
        };
        _browserMenuCard = card;
        var anchorCtrl = anchor ?? View.MenuButton;
        if (anchorCtrl is not null)
            _browserMenuPopup = ShowPopupCard(card, anchorCtrl, PlacementMode.BottomEdgeAlignedRight, 0, 6, () =>
            {
                if (ReferenceEquals(_browserMenuCard, card)) { _browserMenuCard = null; _browserMenuPopup = null; UpdateOverlayVisibility(); }
            });
    }

    public void CloseBrowserMenu()
    {
        var popup = _browserMenuPopup;
        _browserMenuPopup = null;
        _browserMenuCard = null;
        if (popup is not null)
        {
            try { popup.IsOpen = false; } catch (Exception) { }
            try { _root.Children.Remove(popup); } catch (Exception) { }
        }
        UpdateOverlayVisibility();
    }

    public void ClosePanels()
    {
        CloseHistoryPanel();
        CloseDownloadsPanel();
    }

    public void ToggleFullScreen()
    {
        WindowState = WindowState == WindowState.FullScreen ? WindowState.Normal : WindowState.FullScreen;
        UpdateTitleText();
    }

    /// <summary>“Browser Settings” in the ⋯ menu → MainWindow Settings → Browser (the domain lists stay synced).</summary>
    public void OpenSettings()
    {
        try
        {
            _main.OpenSettingsPage("browser");
            _main.Activate();
        }
        catch (Exception ex) { CrashLog.Write("BrowserWindow.OpenSettings", ex); }
    }

    /* ------------------------------------------------------------------ History panel (Ctrl+H) */

    /// <summary>Opens the searchable browsing-history drawer inside the BrowserWindow (Ctrl+H).</summary>
    public void OpenHistoryPanel()
    {
        if (HistoryPanelOpen) return;
        CloseBrowserMenu();
        CloseDownloadsPanel();
        var p = Palette.Current;

        _historySearch = Ui.Input("Search history", "", fontSize: 12.5);
        _historySearch.Tag = "browser-history-search";
        _historySearch.TextChanged += (_, _) => RenderHistoryPanel();
        _historyCount = Ui.T("", 11.5, p.Faint, wrap: false);
        _historyCount.Tag = "browser-history-count";
        _historyList = new StackPanel { Orientation = Orientation.Vertical, Spacing = 4, Tag = "browser-history-list" };

        var closeBtn = RoundBtn("i-close", CloseHistoryPanel, 30, "Close history", p.Fill, p.Sub, 13);
        closeBtn.Tag = "browser-history-close";
        var head = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        head.Children.Add(Ui.Col(0,
            Ui.T("History", 16, p.Text, FontWeight.Bold, brand: true, wrap: false),
            Ui.T("Pages you visit outside private tabs", 11, p.Faint, wrap: false)));
        Grid.SetColumn(closeBtn, 1); head.Children.Add(closeBtn);

        var searchShell = Ui.InputShell(new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*"), Children = { Ui.Icon("i-search", 14, p.Sub), _historySearch } }, 14, 12, 4, p.Fill, p.Fill);
        if (searchShell.Child is Grid sg) Grid.SetColumn(_historySearch, 1);
        _historySearch.Margin = new Thickness(6, 0, 0, 0);

        var clearBtn = Ui.Btn("Clear history", () => ClearHistory(), icon: "i-trash", bg: p.CoralSoft, fg: p.CoralText, padX: 12, padY: 7, radius: 14, size: 12);
        clearBtn.Tag = "browser-history-clear";
        clearBtn.HorizontalAlignment = HorizontalAlignment.Left;

        var grid = new Grid { RowDefinitions = new RowDefinitions("Auto,Auto,Auto,*,Auto") };
        Grid.SetRow(head, 0); grid.Children.Add(head);
        Grid.SetRow(_historyCount, 1); _historyCount.Margin = new Thickness(2, 8, 0, 6); grid.Children.Add(_historyCount);
        Grid.SetRow(searchShell, 2); grid.Children.Add(searchShell);
        _historyList.Margin = new Thickness(0, 4, 2, 0);
        var historyScroll = new ScrollViewer { Content = _historyList, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, Padding = new Thickness(0) };
        Grid.SetRow(historyScroll, 3); grid.Children.Add(historyScroll);
        Grid.SetRow(clearBtn, 4); clearBtn.Margin = new Thickness(0, 10, 0, 0); grid.Children.Add(clearBtn);

        _historyPanel = new Border
        {
            Width = 400, Background = FlyoutBg, CornerRadius = new CornerRadius(18), Padding = new Thickness(16),
            Margin = new Thickness(8), VerticalAlignment = VerticalAlignment.Stretch,
            BoxShadow = p.Dark ? BoxShadows.Parse("0 14 44 0 #70000000") : BoxShadows.Parse("0 16 40 0 #1F000000"),
            Child = grid, Tag = "browser-history-panel",
        };
        // 6.0.0 — History docks in its own column beside the page (never over WebView2).
        _dockHost.Child = _historyPanel;
        _dockHost.IsVisible = true;
        UpdateOverlayVisibility();
        RenderHistoryPanel();
    }

    public void CloseHistoryPanel()
    {
        if (_historyPanel is not null)
        {
            if (ReferenceEquals(_dockHost?.Child, _historyPanel)) _dockHost!.Child = null;
            _historyPanel = null;
        }
        if (_dockHost is not null)
        {
            _dockHost.IsVisible = _downloadsPanel is not null;
            if (_downloadsPanel is not null && !ReferenceEquals(_dockHost.Child, _downloadsPanel)) _dockHost.Child = _downloadsPanel;
        }
        _historyList = null;
        _historyCount = null;
        _historySearch = null;
        UpdateOverlayVisibility();
    }

    public string HistorySearchText => _historySearch?.Text ?? "";

    public void SetHistorySearch(string query)
    {
        if (_historySearch is not null) _historySearch.Text = query ?? "";
    }

    public void RenderHistoryPanel()
    {
        if (_historyList is null) return;
        var p = Palette.Current;
        _historyList.Children.Clear();
        var query = _historySearch?.Text ?? "";
        var rows = BrowserData.SearchHistory(Sh.Data, query, 200);
        if (_historyCount is not null)
            _historyCount.Text = rows.Count == 0 ? "No history yet" : $"{rows.Count} page{(rows.Count == 1 ? "" : "s")} in history";
        if (rows.Count == 0)
        {
            // 5.8.0 — calm, centered empty state.
            var empty = Ui.T(query.Trim().Length > 0 ? "No history matches your search." : "Pages you visit appear here — private tabs are never saved.", 12, p.Faint, wrap: true);
            empty.Tag = "browser-history-empty";
            empty.TextAlignment = TextAlignment.Center;
            empty.HorizontalAlignment = HorizontalAlignment.Center;
            empty.MaxWidth = 280;
            empty.Margin = new Thickness(0, 6, 0, 0);
            var emptyCol = new StackPanel
            {
                Orientation = Orientation.Vertical, Spacing = 10, HorizontalAlignment = HorizontalAlignment.Center,
                Margin = new Thickness(0, 48, 0, 0), Tag = "browser-history-empty-state",
                Children = { new Border { Width = 44, Height = 44, CornerRadius = new CornerRadius(22), Background = p.Fill, HorizontalAlignment = HorizontalAlignment.Center, Child = Ui.Icon(query.Trim().Length > 0 ? "i-search" : "i-history", 20, p.Faint) }, empty },
            };
            _historyList.Children.Add(emptyCol);
            return;
        }
        foreach (var h in rows)
        {
            var entry = h;
            var title = Ui.T(BrowserData.CleanTitle(entry.Url, entry.Title), 12.5, p.Text, FontWeight.SemiBold, wrap: false);
            title.TextTrimming = TextTrimming.CharacterEllipsis;
            var sub = Ui.T($"{BrowserData.HostOf(entry.Url)} · {entry.VisitedAt:MMM d, h:mm tt}", 10.5, p.Faint, wrap: false);
            sub.TextTrimming = TextTrimming.CharacterEllipsis;
            var texts = Ui.Col(0, title, sub);
            var del = RoundBtn("i-close", () => DeleteHistoryEntry(entry.Id), 28, "Delete from history", p.Transparent, p.Sub, 12);
            del.Tag = "browser-history-delete";
            del.VerticalAlignment = VerticalAlignment.Center;
            ToolTip.SetTip(del, "Delete from history");
            var row = new Border
            {
                CornerRadius = new CornerRadius(12), Padding = new Thickness(9, 6), Background = p.Transparent, Tag = "browser-history-row",
                Cursor = new Cursor(StandardCursorType.Hand), Transitions = Ui.TintTransitions(),
                Child = new Grid
                {
                    ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto"),
                    Children =
                    {
                        new Border { Width = 28, Height = 28, CornerRadius = new CornerRadius(9), Background = p.Fill, Child = Ui.Icon("i-history", 14, p.Sub), VerticalAlignment = VerticalAlignment.Center },
                        WithColumn(texts, 1),
                        WithColumn(del, 2),
                    },
                },
            };
            texts.Margin = new Thickness(9, 0, 8, 0);
            row.PointerEntered += (_, _) => row.Background = p.Fill;
            row.PointerExited += (_, _) => row.Background = p.Transparent;
            row.PointerPressed += (_, e) =>
            {
                if (e.Source is Visual v && v.FindAncestorOfType<Button>() is not null) return;
                if (e.GetCurrentPoint(row).Properties.IsLeftButtonPressed) { e.Handled = true; OpenHistoryEntry(entry); }
            };
            _historyList.Children.Add(row);
        }
    }

    private static T WithColumn<T>(T control, int column) where T : Control
    {
        Grid.SetColumn(control, column);
        return control;
    }

    public void OpenHistoryEntry(BrowserHistoryEntry entry)
    {
        if (entry is null) return;
        CloseHistoryPanel();
        if (_activeTab is not null) _activeTab.View.OpenOfficial(entry.Url);
    }

    public bool DeleteHistoryEntry(string id)
    {
        bool ok = BrowserData.DeleteHistory(Sh.Data, id);
        if (ok) { Sh.Save(); RenderHistoryPanel(); }
        return ok;
    }

    public int ClearHistory()
    {
        int n = BrowserData.ClearHistory(Sh.Data);
        Sh.Save();
        RenderHistoryPanel();
        return n;
    }

    /* ------------------------------------------------------------------ Downloads panel (Ctrl+J) */

    /// <summary>Opens the Downloads manager drawer inside the BrowserWindow (Ctrl+J).</summary>
    public void OpenDownloadsPanel()
    {
        if (DownloadsPanelOpen) return;
        CloseBrowserMenu();
        CloseHistoryPanel();
        var p = Palette.Current;
        _downloadsCount = Ui.T("", 11.5, p.Faint, wrap: false);
        _downloadsCount.Tag = "browser-downloads-count";
        _downloadsList = new StackPanel { Orientation = Orientation.Vertical, Spacing = 4, Tag = "browser-downloads-list" };

        var closeBtn = RoundBtn("i-close", CloseDownloadsPanel, 30, "Close downloads", p.Fill, p.Sub, 13);
        closeBtn.Tag = "browser-downloads-close";
        var head = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        head.Children.Add(Ui.Col(0,
            Ui.T("Downloads", 16, p.Text, FontWeight.Bold, brand: true, wrap: false),
            Ui.T("Files saved from Solar Browser", 11, p.Faint, wrap: false)));
        Grid.SetColumn(closeBtn, 1); head.Children.Add(closeBtn);

        var clearBtn = Ui.Btn("Clear completed", () => ClearCompletedDownloads(), icon: "i-trash", bg: p.Fill, fg: p.Text, padX: 12, padY: 7, radius: 14, size: 12);
        clearBtn.Tag = "browser-downloads-clear-completed";
        clearBtn.HorizontalAlignment = HorizontalAlignment.Left;

        var grid = new Grid { RowDefinitions = new RowDefinitions("Auto,Auto,*,Auto") };
        Grid.SetRow(head, 0); grid.Children.Add(head);
        Grid.SetRow(_downloadsCount, 1); _downloadsCount.Margin = new Thickness(2, 8, 0, 6); grid.Children.Add(_downloadsCount);
        _downloadsList.Margin = new Thickness(0, 2, 2, 0);
        var scroll = new ScrollViewer { Content = _downloadsList, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, VerticalScrollBarVisibility = ScrollBarVisibility.Auto };
        Grid.SetRow(scroll, 2); grid.Children.Add(scroll);
        Grid.SetRow(clearBtn, 3); clearBtn.Margin = new Thickness(0, 10, 0, 0); grid.Children.Add(clearBtn);

        _downloadsPanel = new Border
        {
            Width = 400, Background = FlyoutBg, CornerRadius = new CornerRadius(18), Padding = new Thickness(16),
            Margin = new Thickness(8), VerticalAlignment = VerticalAlignment.Stretch,
            BoxShadow = p.Dark ? BoxShadows.Parse("0 14 44 0 #70000000") : BoxShadows.Parse("0 16 40 0 #1F000000"),
            Child = grid, Tag = "browser-downloads-panel",
        };
        // 6.0.0 — Downloads docks in its own column beside the page (never over WebView2).
        _dockHost.Child = _downloadsPanel;
        _dockHost.IsVisible = true;
        UpdateOverlayVisibility();
        RenderDownloadsPanel();
    }

    public void CloseDownloadsPanel()
    {
        if (_downloadsPanel is not null)
        {
            if (ReferenceEquals(_dockHost?.Child, _downloadsPanel)) _dockHost!.Child = null;
            _downloadsPanel = null;
        }
        if (_dockHost is not null)
        {
            _dockHost.IsVisible = _historyPanel is not null;
            if (_historyPanel is not null && !ReferenceEquals(_dockHost.Child, _historyPanel)) _dockHost.Child = _historyPanel;
        }
        _downloadsList = null;
        _downloadsCount = null;
        UpdateOverlayVisibility();
    }

    private static string DownloadStatusText(BrowserDownloadItem d) => d.Status switch
    {
        BrowserData.StatusCompleted => "Completed",
        BrowserData.StatusCanceled => "Canceled",
        BrowserData.StatusFailed => string.IsNullOrWhiteSpace(d.Error) ? "Failed" : "Failed · " + d.Error,
        _ => d.TotalBytes > 0 ? $"Downloading · {d.ProgressPercent:0}%" : "Downloading",
    };

    public void RenderDownloadsPanel()
    {
        if (_downloadsList is null) return;
        var p = Palette.Current;
        _downloadsList.Children.Clear();
        var items = Sh.Data.BrowserDownloads ?? new List<BrowserDownloadItem>();
        if (_downloadsCount is not null)
            _downloadsCount.Text = items.Count == 0 ? "No downloads yet" : $"{items.Count} download{(items.Count == 1 ? "" : "s")}";
        if (items.Count == 0)
        {
            // 5.8.0 — calm, centered empty state.
            var empty = Ui.T("Files you download from Solar Browser appear here.", 12, p.Faint, wrap: true);
            empty.Tag = "browser-downloads-empty";
            empty.TextAlignment = TextAlignment.Center;
            empty.HorizontalAlignment = HorizontalAlignment.Center;
            empty.MaxWidth = 270;
            empty.Margin = new Thickness(0, 6, 0, 0);
            var emptyCol = new StackPanel
            {
                Orientation = Orientation.Vertical, Spacing = 10, HorizontalAlignment = HorizontalAlignment.Center,
                Margin = new Thickness(0, 48, 0, 0), Tag = "browser-downloads-empty-state",
                Children = { new Border { Width = 44, Height = 44, CornerRadius = new CornerRadius(22), Background = p.Fill, HorizontalAlignment = HorizontalAlignment.Center, Child = Ui.Icon("i-download", 20, p.Faint) }, empty },
            };
            _downloadsList.Children.Add(emptyCol);
            return;
        }
        foreach (var item in items)
        {
            var d = item;
            var pct = d.ProgressPercent;
            var fill = new Border
            {
                Height = 4, CornerRadius = new CornerRadius(2), HorizontalAlignment = HorizontalAlignment.Left, Width = Math.Max(0, 220 * pct / 100.0),
                Background = d.Status == BrowserData.StatusCompleted ? p.Up : d.Status == BrowserData.StatusFailed ? p.Down : p.Coral,
                Tag = "browser-download-progress",
            };
            var track = new Border { Height = 4, CornerRadius = new CornerRadius(2), Background = p.Fill2, Width = 220, HorizontalAlignment = HorizontalAlignment.Left, Child = fill, ClipToBounds = true };
            var status = Ui.T(DownloadStatusText(d), 10.5, d.Status == BrowserData.StatusCompleted ? p.Up : d.Status == BrowserData.StatusFailed ? p.Down : p.Sub, FontWeight.Medium, wrap: false);
            status.Tag = "browser-download-status";
            var host = BrowserData.HostOf(d.Url);
            var sub = Ui.T(host.Length > 0 ? host : d.Url, 10.5, p.Faint, wrap: false);

            var openBtn = Ui.Btn("Open", () => OpenDownloadFile(d), padX: 9, padY: 4, radius: 10, size: 10.5, bg: p.Fill, fg: p.Text);
            openBtn.Tag = "browser-download-open";
            var folderBtn = Ui.Btn("Folder", () => OpenDownloadFolder(d), padX: 9, padY: 4, radius: 10, size: 10.5, bg: p.Fill, fg: p.Text);
            folderBtn.Tag = "browser-download-folder";
            var removeBtn = Ui.Btn("Remove", () => RemoveDownload(d.Id), padX: 9, padY: 4, radius: 10, size: 10.5, bg: p.Transparent, fg: p.CoralText);
            removeBtn.Tag = "browser-download-remove";

            var fnText = Ui.T(d.FileName, 12.5, p.Text, FontWeight.SemiBold, wrap: false);
            fnText.TextTrimming = TextTrimming.CharacterEllipsis;
            sub.TextTrimming = TextTrimming.CharacterEllipsis;
            foreach (var b in new[] { openBtn, folderBtn, removeBtn }) b.MinHeight = 26;
            var body = Ui.Col(4,
                fnText,
                sub,
                status,
                track,
                new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6, Margin = new Thickness(0, 2, 0, 0), Children = { openBtn, folderBtn, removeBtn } });
            var row = new Border
            {
                CornerRadius = new CornerRadius(12), Padding = new Thickness(9, 8), Background = p.Fill, Tag = "browser-download-row",
                Child = new Grid
                {
                    ColumnDefinitions = new ColumnDefinitions("Auto,*"),
                    Children =
                    {
                        new Border { Width = 30, Height = 30, CornerRadius = new CornerRadius(9), Background = p.CoralSoft, Child = Ui.Icon("i-download", 15, p.CoralText), VerticalAlignment = VerticalAlignment.Top },
                        WithColumn(body, 1),
                    },
                },
            };
            (row.Child as Grid)!.Children[0].SetValue(Grid.RowProperty, 0);
            body.Margin = new Thickness(9, 0, 0, 0);
            _downloadsList.Children.Add(row);
        }
    }

    public void OpenDownloadFile(BrowserDownloadItem d)
    {
        LastDownloadAction = "open:" + (d?.Path ?? "");
        try { if (d is not null) BrowserView.OpenLocalFile(d.Path); }
        catch (Exception ex) { CrashLog.Write("BrowserWindow.OpenDownloadFile", ex); }
    }

    public void OpenDownloadFolder(BrowserDownloadItem d)
    {
        LastDownloadAction = "folder:" + (d?.Path ?? "");
        try { if (d is not null) BrowserView.RevealInFolder(d.Path); }
        catch (Exception ex) { CrashLog.Write("BrowserWindow.OpenDownloadFolder", ex); }
    }

    public bool RemoveDownload(string id)
    {
        bool ok = BrowserData.RemoveDownload(Sh.Data, id);
        if (ok) { Sh.Save(); RenderDownloadsPanel(); }
        return ok;
    }

    public int ClearCompletedDownloads()
    {
        int n = BrowserData.ClearCompletedDownloads(Sh.Data);
        Sh.Save();
        RenderDownloadsPanel();
        return n;
    }

    /* ------------------------------------------------------------------ toolbar delegations */

    public bool ToggleBookmarksBar()
    {
        bool visible = View.ToggleBookmarksBar();
        foreach (var t in _tabs) t.View.RefreshBookmarksBar();
        return visible;
    }

    public void SetBookmarksBarVisible(bool visible)
    {
        foreach (var t in _tabs) t.View.SetBookmarksBarVisible(visible);
    }

    public void ZoomIn() => View.ZoomIn();
    public void ZoomOut() => View.ZoomOut();
    public void ResetZoom() => View.ResetZoom();
    public int SetZoomPercent(int percent) => View.SetZoomPercent(percent);
    public bool ToggleBookmark() => View.ToggleBookmark();

    /* ------------------------------------------------------------------ theme */

    private sealed class TabSnapshot
    {
        public BrowserTab Tab = null!;
        public bool IsPrivate;
        public bool IsStartPage;
        public BrowserPage? Page;
        public bool HadWeb;
        public string Address = "";
        public int ZoomPercent;
    }

    /// <summary>Re-colours the window, title bar, tab strip, toolbar and every tab for the current Light/Dark theme.</summary>
    public void ApplyTheme()
    {
        try
        {
            var p = Palette.Current;
            Background = p.Bg;
            _root.Background = p.Bg;

            var snaps = _tabs.Select(t => new TabSnapshot
            {
                Tab = t, IsPrivate = t.IsPrivate, IsStartPage = t.View.IsStartPage, Page = t.View.Page,
                HadWeb = t.View.UsingWebView2, Address = t.View.AddressBarText.Length > 0 ? t.View.AddressBarText : t.View.CurrentAddress,
                ZoomPercent = t.View.ZoomPercent,
            }).ToList();
            int activeIdx = _activeTab is null ? 0 : Math.Max(0, _tabs.IndexOf(_activeTab));
            CloseBrowserMenu();
            ClosePanels();
            _tabHost.Children.Clear();
            _tabsRow = null!;
            foreach (var snap in snaps)
            {
                var tab = snap.Tab;
                var view = new BrowserView(_main, standalone: true) { HostWindow = this };
                view.SetPrivate(snap.IsPrivate);
                view.SetZoomPercent(snap.ZoomPercent, persist: false);
                view.MetaChanged += () => OnViewMetaChanged(tab);
                view.LoadingChanged += on => OnViewLoadingChanged(tab, on);
                view.DownloadsChanged += () => { if (DownloadsPanelOpen) RenderDownloadsPanel(); };
                tab.View = view;
                Grid.SetRow(view, 0);
                _tabHost.Children.Add(view);
                view.IsVisible = false;
                if (snap.IsStartPage) view.ShowStartPage();
                else if (snap.Page is not null && !snap.HadWeb) { view.ResetForNew(); view.ShowSeededPage(snap.Page); }
                else if (!string.IsNullOrWhiteSpace(snap.Address)) view.OpenOfficial(snap.Address);
                else view.ShowStartPage();
            }
            BuildTitleBar();
            BuildTabStrip();
            InstallTitleBar();
            _activeTab = _tabs.Count > 0 ? _tabs[Math.Clamp(activeIdx, 0, _tabs.Count - 1)] : null;
            if (_activeTab is not null) ActivateTab(_activeTab);
            SyncDwmTheme();
            UpdateTitleText();
        }
        catch (Exception ex) { CrashLog.Write("BrowserWindow.ApplyTheme", ex); }
    }

    private void SyncDwmTheme()
    {
        try { _win11Frame?.SyncTheme(Palette.Current.Dark); } catch (Exception) { }
    }

    /// <summary>Remember the browser window's size, position and maximized state (Settings → Browser).</summary>
    public void SaveBounds()
    {
        var st = Sh.Settings;
        if (!st.BrowserRememberBounds) return;
        try
        {
            st.BrowserWindowMaximized = WindowState == WindowState.Maximized;
            if (WindowState == WindowState.Normal)
            {
                if (!double.IsNaN(Width) && Width >= MinWindowWidth) st.BrowserWindowWidth = Width;
                if (!double.IsNaN(Height) && Height >= MinWindowHeight) st.BrowserWindowHeight = Height;
                st.BrowserWindowX = Position.X;
                st.BrowserWindowY = Position.Y;
            }
            if (!Sh.Anonymous) Sh.Save();
        }
        catch (Exception) { }
    }

    /// <summary>Closes without saving bounds (used when Solar itself is exiting).</summary>
    public void CloseFromOwner()
    {
        try { Close(); } catch (Exception) { }
    }

    /* ------------------------------------------------------------------ keyboard shortcuts */

    protected override void OnKeyDown(KeyEventArgs e)
    {
        if (!e.Handled && HandleKeyDown(e)) return;
        base.OnKeyDown(e);
    }

    /// <summary>
    /// 5.7.0 — every real desktop browser shortcut: Ctrl+T / Ctrl+W / Ctrl+Tab / Ctrl+Shift+Tab /
    /// Ctrl+1..9 · Ctrl+D bookmark · Ctrl+Shift+B bookmarks bar · Ctrl+H history · Ctrl+J downloads ·
    /// Ctrl+F find · Ctrl+P print · Ctrl+plus / minus / 0 zoom · F11 fullscreen · F12 DevTools ·
    /// Ctrl+Shift+N new private tab · Escape closes menus/panels/find then the window.
    /// </summary>
    public bool HandleKeyDown(KeyEventArgs e)
    {
        bool ctrl = e.KeyModifiers.HasFlag(KeyModifiers.Control) || e.KeyModifiers.HasFlag(KeyModifiers.Meta);
        bool shift = e.KeyModifiers.HasFlag(KeyModifiers.Shift);

        if (e.Key == Key.Escape)
        {
            if (MenuOpen) { CloseBrowserMenu(); e.Handled = true; return true; }
            if (HistoryPanelOpen) { CloseHistoryPanel(); e.Handled = true; return true; }
            if (DownloadsPanelOpen) { CloseDownloadsPanel(); e.Handled = true; return true; }
            if (View is { FindBarVisible: true }) { View.CloseFindBar(); e.Handled = true; return true; }
            if (View is { SiteInfoOpen: true } or { SuggestionsOpen: true } or { BookmarkContextOpen: true } or { BookmarkRenameOpen: true }) { View.CloseOverlays(); e.Handled = true; return true; }
            Close();
            e.Handled = true;
            return true;
        }
        if (e.Key == Key.F11 && !ctrl) { ToggleFullScreen(); e.Handled = true; return true; }
        if (e.Key == Key.F12) { View.OpenDevTools(); e.Handled = true; return true; }
        if (!ctrl) return false;

        switch (e.Key)
        {
            case Key.T:
                NewTab();
                e.Handled = true;
                return true;
            case Key.N when shift:
                NewPrivateTab();
                e.Handled = true;
                return true;
            case Key.W:
                CloseActiveTab();
                e.Handled = true;
                return true;
            case Key.Tab:
                if (shift) PreviousTab(); else NextTab();
                e.Handled = true;
                return true;
            case Key.D:
                ToggleBookmark();
                e.Handled = true;
                return true;
            case Key.B when shift:
                ToggleBookmarksBar();
                e.Handled = true;
                return true;
            case Key.H:
                OpenHistoryPanel();
                e.Handled = true;
                return true;
            case Key.J:
                OpenDownloadsPanel();
                e.Handled = true;
                return true;
            case Key.F:
                View.OpenFindBar();
                e.Handled = true;
                return true;
            case Key.P:
                View.PrintPage();
                e.Handled = true;
                return true;
            case Key.OemPlus:
            case Key.Add:
                View.ZoomIn();
                e.Handled = true;
                return true;
            case Key.OemMinus:
            case Key.Subtract:
                View.ZoomOut();
                e.Handled = true;
                return true;
            case Key.D0:
            case Key.NumPad0:
                View.ResetZoom();
                e.Handled = true;
                return true;
            case Key.D1: case Key.D2: case Key.D3: case Key.D4: case Key.D5:
            case Key.D6: case Key.D7: case Key.D8: case Key.D9:
            {
                if (shift) return false;
                int idx = e.Key - Key.D1;
                if (idx == 8) SwitchTab(_tabs.Count - 1);
                else if (idx < _tabs.Count) SwitchTab(idx);
                e.Handled = true;
                return true;
            }
        }
        return false;
    }

    /// <summary>Convenience used by tests and the shot harness: invokes a shortcut by key + modifiers.</summary>
    public bool TriggerShortcut(Key key, KeyModifiers modifiers = KeyModifiers.None)
    {
        var args = new KeyEventArgs { RoutedEvent = InputElement.KeyDownEvent, Key = key, KeyModifiers = modifiers };
        return HandleKeyDown(args);
    }

    /// <summary>Windows virtual-key bridge for accelerators pressed while WebView2 has focus.</summary>
    public bool HandleAcceleratorVirtualKey(int vk, bool ctrl, bool shift, bool alt)
    {
        var (key, ok) = MapVirtualKey(vk);
        if (!ok) return false;
        var mods = KeyModifiers.None;
        if (ctrl) mods |= KeyModifiers.Control;
        if (shift) mods |= KeyModifiers.Shift;
        if (alt) mods |= KeyModifiers.Alt;
        var args = new KeyEventArgs { RoutedEvent = InputElement.KeyDownEvent, Key = key, KeyModifiers = mods };
        return HandleKeyDown(args);
    }

    private static (Key Key, bool Ok) MapVirtualKey(int vk) => vk switch
    {
        0x09 => (Key.Tab, true), 0x1B => (Key.Escape, true),
        0x30 => (Key.D0, true), 0x31 => (Key.D1, true), 0x32 => (Key.D2, true), 0x33 => (Key.D3, true),
        0x34 => (Key.D4, true), 0x35 => (Key.D5, true), 0x36 => (Key.D6, true), 0x37 => (Key.D7, true),
        0x38 => (Key.D8, true), 0x39 => (Key.D9, true),
        0x41 => (Key.A, true), 0x42 => (Key.B, true), 0x44 => (Key.D, true), 0x46 => (Key.F, true),
        0x48 => (Key.H, true), 0x4A => (Key.J, true), 0x4E => (Key.N, true), 0x50 => (Key.P, true),
        0x54 => (Key.T, true), 0x57 => (Key.W, true),
        0x60 => (Key.NumPad0, true), 0x6B => (Key.Add, true), 0x6D => (Key.Subtract, true),
        0x7A => (Key.F11, true), 0x7B => (Key.F12, true),
        0xBB => (Key.OemPlus, true), 0xBD => (Key.OemMinus, true),
        _ => (Key.None, false),
    };

}
